(() => {
  "use strict";

  const STORAGE_TOKEN = "wakeme_v2_token";
  const STORAGE_THEME = "wakeme_v2_theme";

  const state = {
    token: localStorage.getItem(STORAGE_TOKEN) || "",
    user: null,
    addresses: [],
    audioFiles: [],
    selectedMode: "BUS",
    selectedAudioType: "default",
    userLocation: null, // { lat, lon, accuracy }
    selectedPin: null, // { lat, lon }
    monitoring: false,
    watchId: null,
    simTimer: null,
    lastGeoSummary: null,
    initialDistanceMeters: null,
    triggeredIds: new Set(),
    alarmActive: false,
    alarmAudioCtx: null,
    alarmOscTimer: null,
    previewPlaying: false,
    radarState: { ratio: 1, mode: "idle" },
    searchAbort: null,
    searchDebounce: null,
  };

  const $ = (id) => document.getElementById(id);

  // -------------------------------------------------------------------------
  // Toast helper
  // -------------------------------------------------------------------------
  let toastTimer = null;
  function showToast(message) {
    const el = $("toast");
    el.textContent = message;
    el.classList.remove("hidden");
    clearTimeout(toastTimer);
    toastTimer = setTimeout(() => el.classList.add("hidden"), 3400);
  }

  function formatDistance(meters) {
    if (meters == null || !Number.isFinite(meters)) return "--";
    if (meters < 1000) return `${Math.round(meters)} m`;
    return `${(meters / 1000).toFixed(2)} km`;
  }

  function formatEta(seconds) {
    if (seconds == null || !Number.isFinite(seconds)) return "--";
    if (seconds < 60) return `${Math.max(1, Math.round(seconds))}s`;
    const mins = Math.round(seconds / 60);
    if (mins < 60) return `${mins} min`;
    const h = Math.floor(mins / 60);
    const m = mins % 60;
    return `${h}h ${m}m`;
  }

  // -------------------------------------------------------------------------
  // API helper
  // -------------------------------------------------------------------------
  async function api(path, options = {}) {
    const headers = Object.assign({}, options.headers || {});
    if (state.token) headers["Authorization"] = `Bearer ${state.token}`;
    if (options.body && !(options.body instanceof FormData) && !headers["Content-Type"]) {
      headers["Content-Type"] = "application/json";
    }
    const res = await fetch(path, { ...options, headers });
    const data = await res.json().catch(() => ({}));
    if (!res.ok) {
      throw new Error(data.detail || data.error || `Request failed (${res.status})`);
    }
    return data;
  }

  // -------------------------------------------------------------------------
  // Theme Toggle
  // -------------------------------------------------------------------------
  function applyTheme(theme) {
    document.body.classList.toggle("theme-light", theme === "light");
    document.body.classList.toggle("theme-dark", theme !== "light");
    localStorage.setItem(STORAGE_THEME, theme);
    $("theme-toggle-btn").textContent = theme === "light" ? "Night" : "Day";
  }
  applyTheme(localStorage.getItem(STORAGE_THEME) || "dark");
  $("theme-toggle-btn").addEventListener("click", () => {
    applyTheme(document.body.classList.contains("theme-light") ? "dark" : "light");
  });

  // -------------------------------------------------------------------------
  // Three.js Ambient Starfield + 3D Radar Visualizer
  // -------------------------------------------------------------------------
  function initBackgroundThree() {
    if (!window.THREE) return;
    const canvas = $("bg-canvas");
    const renderer = new THREE.WebGLRenderer({ canvas, alpha: true, antialias: true });
    const scene = new THREE.Scene();
    const camera = new THREE.PerspectiveCamera(60, window.innerWidth / window.innerHeight, 1, 1000);
    camera.position.z = 260;

    const count = 420;
    const positions = new Float32Array(count * 3);
    for (let i = 0; i < count; i++) {
      positions[i * 3] = (Math.random() - 0.5) * 700;
      positions[i * 3 + 1] = (Math.random() - 0.5) * 460;
      positions[i * 3 + 2] = (Math.random() - 0.5) * 420;
    }
    const geo = new THREE.BufferGeometry();
    geo.setAttribute("position", new THREE.BufferAttribute(positions, 3));
    const mat = new THREE.PointsMaterial({ color: 0x38bdf8, size: 1.8, transparent: true, opacity: 0.55 });
    const points = new THREE.Points(geo, mat);
    scene.add(points);

    function resize() {
      const w = window.innerWidth;
      const h = window.innerHeight;
      renderer.setSize(w, h, false);
      renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 2));
      camera.aspect = w / h;
      camera.updateProjectionMatrix();
    }
    resize();
    window.addEventListener("resize", resize);

    function animate() {
      requestAnimationFrame(animate);
      points.rotation.y += 0.0005;
      points.rotation.x += 0.0002;
      renderer.render(scene, camera);
    }
    animate();
  }

  function initRadarThree() {
    if (!window.THREE) return;
    const canvas = $("radar-canvas");
    const size = 230;
    const renderer = new THREE.WebGLRenderer({ canvas, alpha: true, antialias: true });
    renderer.setSize(size, size, false);
    renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 2));

    const scene = new THREE.Scene();
    const camera = new THREE.PerspectiveCamera(45, 1, 0.1, 100);
    camera.position.set(0, 6.2, 6.6);
    camera.lookAt(0, 0, 0);

    const grid = new THREE.PolarGridHelper(3.4, 8, 4, 48, 0x38bdf8, 0x334155);
    scene.add(grid);

    const wakeRingGeo = new THREE.RingGeometry(1.1, 1.24, 64);
    const wakeRingMat = new THREE.MeshBasicMaterial({ color: 0x38bdf8, side: THREE.DoubleSide, transparent: true, opacity: 0.8 });
    const wakeRing = new THREE.Mesh(wakeRingGeo, wakeRingMat);
    wakeRing.rotation.x = -Math.PI / 2;
    scene.add(wakeRing);

    const sweepGeo = new THREE.RingGeometry(0.1, 3.35, 32, 1, 0, Math.PI / 6);
    const sweepMat = new THREE.MeshBasicMaterial({ color: 0x38bdf8, side: THREE.DoubleSide, transparent: true, opacity: 0.2 });
    const sweep = new THREE.Mesh(sweepGeo, sweepMat);
    sweep.rotation.x = -Math.PI / 2;
    scene.add(sweep);

    const beaconGeo = new THREE.SphereGeometry(0.24, 24, 24);
    const beaconMat = new THREE.MeshBasicMaterial({ color: 0x38bdf8 });
    const beacon = new THREE.Mesh(beaconGeo, beaconMat);
    beacon.position.y = 0.25;
    scene.add(beacon);

    const userGeo = new THREE.SphereGeometry(0.18, 20, 20);
    const userMat = new THREE.MeshBasicMaterial({ color: 0x34d399 });
    const userOrb = new THREE.Mesh(userGeo, userMat);
    userOrb.position.set(2.4, 0.25, 0);
    scene.add(userOrb);

    let t = 0;
    function animate() {
      requestAnimationFrame(animate);
      t += 0.025;
      sweep.rotation.z -= 0.022;
      grid.rotation.y += 0.002;

      const mode = state.radarState.mode;
      const colorHex = mode === "inside" ? 0xfb7185 : mode === "approaching" ? 0xf59e0b : mode === "far" ? 0x38bdf8 : 0x64748b;
      wakeRingMat.color.setHex(colorHex);
      sweepMat.color.setHex(colorHex);
      beaconMat.color.setHex(colorHex);

      const pulse = 1 + Math.sin(t * (mode === "inside" ? 6 : 2.2)) * (mode === "inside" ? 0.14 : 0.05);
      wakeRing.scale.set(pulse, pulse, 1);

      const distR = mode === "idle" ? 2.6 : Math.max(0.2, Math.min(3.1, state.radarState.ratio * 3.1));
      userOrb.position.set(Math.cos(t * 0.5) * distR, 0.25, Math.sin(t * 0.5) * distR);
      userOrb.visible = mode !== "idle";

      renderer.render(scene, camera);
    }
    animate();
  }

  // -------------------------------------------------------------------------
  // Interactive Leaflet OpenStreetMap
  // -------------------------------------------------------------------------
  let map = null;
  let destMarker = null;
  let radiusCircle = null;
  let userMarker = null;
  let userAccuracyCircle = null;

  function initMap() {
    map = L.map("leaflet-map", { zoomControl: true }).setView([20.5937, 78.9629], 5);
    L.tileLayer("https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png", {
      attribution: "&copy; OpenStreetMap contributors",
      maxZoom: 19,
    }).addTo(map);

    map.on("click", async (e) => {
      const { lat, lng } = e.latlng;
      setPin(lat, lng, true);
      try {
        const rev = await api(`/api/places/reverse?lat=${lat}&lon=${lng}`);
        $("place-search-input").value = rev.address || `${lat.toFixed(5)}, ${lng.toFixed(5)}`;
        if (!$("label-input").value.trim()) {
          $("label-input").value = rev.name || "Saved Stop";
        }
      } catch (_) {}
    });
  }

  function setPin(lat, lon, pan = true) {
    const r = Number($("radius-slider").value) || 500;
    state.selectedPin = { lat, lon };
    $("lat-input").value = lat.toFixed(6);
    $("lon-input").value = lon.toFixed(6);
    $("map-coords-readout").textContent = `${lat.toFixed(5)}, ${lon.toFixed(5)}`;

    if (destMarker) {
      destMarker.setLatLng([lat, lon]);
    } else {
      destMarker = L.marker([lat, lon]).addTo(map).bindPopup("Destination Wake Zone");
    }

    if (radiusCircle) {
      radiusCircle.setLatLng([lat, lon]).setRadius(r);
    } else {
      radiusCircle = L.circle([lat, lon], {
        radius: r,
        color: "#38bdf8",
        fillColor: "#38bdf8",
        fillOpacity: 0.16,
        weight: 2,
      }).addTo(map);
    }

    if (pan && map) {
      const zoom = r <= 300 ? 15 : r <= 800 ? 14 : r <= 2000 ? 13 : 12;
      map.setView([lat, lon], Math.max(map.getZoom(), zoom), { animate: true });
    }
  }

  function updateUserMarker(lat, lon, accuracy) {
    state.userLocation = { lat, lon, accuracy: accuracy || 25 };
    $("metric-accuracy").textContent = `±${Math.round(accuracy || 25)} m`;
    const pill = $("pill-gps");
    pill.textContent = `GPS ±${Math.round(accuracy || 25)}m`;
    pill.className = "pill pill-ok";

    if (userMarker) {
      userMarker.setLatLng([lat, lon]);
    } else {
      userMarker = L.circleMarker([lat, lon], {
        radius: 8,
        color: "#ffffff",
        weight: 2,
        fillColor: "#0ea5e9",
        fillOpacity: 1,
      }).addTo(map).bindPopup("Your Location");
    }

    if (userAccuracyCircle) {
      userAccuracyCircle.setLatLng([lat, lon]).setRadius(accuracy || 25);
    } else {
      userAccuracyCircle = L.circle([lat, lon], {
        radius: accuracy || 25,
        color: "#0ea5e9",
        fillColor: "#0ea5e9",
        fillOpacity: 0.1,
        weight: 1,
      }).addTo(map);
    }
  }

  // -------------------------------------------------------------------------
  // High-Reliability GPS Locate (high accuracy -> automatic relaxed fallback)
  // -------------------------------------------------------------------------
  function locateGps(centerOnMap = true) {
    if (!navigator.geolocation) {
      showToast("Geolocation is not supported in this browser. Click the map to pick a spot.");
      return;
    }
    const pill = $("pill-gps");
    pill.textContent = "Locating…";
    pill.className = "pill pill-warn";

    const onSuccess = (pos) => {
      const { latitude, longitude, accuracy } = pos.coords;
      updateUserMarker(latitude, longitude, accuracy);
      if (centerOnMap) {
        map.setView([latitude, longitude], 15, { animate: true });
      }
      if (!state.selectedPin) {
        $("map-coords-readout").textContent = `GPS: ${latitude.toFixed(5)}, ${longitude.toFixed(5)}`;
      }
      showToast(`Located (±${Math.round(accuracy)} m)`);
      evaluateArmedDestinations();
    };

    const onFallbackFail = (err) => {
      pill.textContent = "GPS Unavailable";
      pill.className = "pill pill-err";
      const hint = err.code === 1
        ? "Location permission denied. Allow location in browser settings."
        : "Could not get GPS indoors. Click anywhere on the map or use Simulate.";
      showToast(hint);
    };

    navigator.geolocation.getCurrentPosition(
      onSuccess,
      () => {
        // Retry with relaxed accuracy (uses Wi-Fi/cell triangulation indoors)
        navigator.geolocation.getCurrentPosition(onSuccess, onFallbackFail, {
          enableHighAccuracy: false,
          timeout: 8000,
          maximumAge: 60000,
        });
      },
      { enableHighAccuracy: true, timeout: 6000, maximumAge: 10000 }
    );
  }

  function startMonitoring() {
    if (!navigator.geolocation) {
      showToast("Browser GPS unavailable. Use Simulate to preview arrival alerts.");
      return;
    }
    state.monitoring = true;
    $("monitor-toggle-btn").textContent = "Stop Monitoring";
    $("monitor-toggle-btn").classList.remove("btn-primary");
    $("monitor-toggle-btn").classList.add("btn-secondary");
    $("pill-gps").textContent = "Monitoring…";
    $("pill-gps").className = "pill pill-ok";

    locateGps(false);
    state.watchId = navigator.geolocation.watchPosition(
      (pos) => {
        updateUserMarker(pos.coords.latitude, pos.coords.longitude, pos.coords.accuracy);
        evaluateArmedDestinations();
      },
      () => {
        $("checker-status-text").textContent = "Waiting for GPS signal (try moving near a window or use Simulate).";
      },
      { enableHighAccuracy: true, maximumAge: 5000, timeout: 12000 }
    );
  }

  function stopMonitoring() {
    state.monitoring = false;
    if (state.watchId != null) {
      navigator.geolocation.clearWatch(state.watchId);
      state.watchId = null;
    }
    if (state.simTimer != null) {
      clearInterval(state.simTimer);
      state.simTimer = null;
    }
    $("monitor-toggle-btn").textContent = "Start Monitoring";
    $("monitor-toggle-btn").classList.add("btn-primary");
    $("monitor-toggle-btn").classList.remove("btn-secondary");
    $("simulate-btn").textContent = "Simulate";
  }

  function toggleSimulation() {
    if (state.simTimer != null) {
      clearInterval(state.simTimer);
      state.simTimer = null;
      $("simulate-btn").textContent = "Simulate";
      showToast("Simulation stopped");
      return;
    }
    const target = state.addresses.find((a) => a.isArmed) || (state.selectedPin ? {
      id: "__preview__",
      name: $("label-input").value.trim() || "Selected Pin",
      latitude: state.selectedPin.lat,
      longitude: state.selectedPin.lon,
      radiusMeters: Number($("radius-slider").value) || 500,
      transportMode: state.selectedMode,
      audioType: state.selectedAudioType,
      audioFileId: $("uploaded-audio-select").value || null,
      spotifyTrackName: $("spotify-track-name").value || null,
      spotifyUrl: $("spotify-track-url").value || null,
    } : null);

    if (!target) {
      showToast("Pick a destination on the map or save an armed address first.");
      return;
    }
    state.triggeredIds.delete(target.id);
    const startOffset = 0.018; // ~2 km away
    let step = 0;
    const totalSteps = 12;
    $("simulate-btn").textContent = "Stop Sim";
    showToast(`Simulating approach to ${target.name}…`);

    const tick = async () => {
      const progress = step / totalSteps;
      const lat = target.latitude + startOffset * (1 - progress);
      const lon = target.longitude + startOffset * 0.5 * (1 - progress);
      updateUserMarker(lat, lon, 12);
      map.panTo([lat, lon], { animate: true });
      await evaluateArmedDestinations(target);
      step++;
      if (step > totalSteps) {
        clearInterval(state.simTimer);
        state.simTimer = null;
        $("simulate-btn").textContent = "Simulate";
      }
    };
    tick();
    state.simTimer = setInterval(tick, 1400);
  }

  // -------------------------------------------------------------------------
  // Geo Evaluation via Backend -> Java 17 GeoWakeEngine
  // -------------------------------------------------------------------------
  async function evaluateArmedDestinations(overrideTarget = null) {
    if (!state.userLocation) return;
    const armed = overrideTarget ? [overrideTarget] : state.addresses.filter((a) => a.isArmed);
    $("metric-armed").textContent = String(state.addresses.filter((a) => a.isArmed).length);

    if (!armed.length) {
      state.radarState = { ratio: 1, mode: "idle" };
      $("checker-status-badge").textContent = "IDLE";
      $("checker-status-badge").className = "status-chip status-idle";
      $("checker-distance").textContent = "--";
      $("checker-target-name").textContent = "No armed destination";
      $("metric-eta").textContent = "--";
      $("progress-fill").style.width = "0%";
      $("progress-label").textContent = "0%";
      return;
    }

    try {
      const res = await api("/api/geo/batch", {
        method: "POST",
        body: JSON.stringify({
          userLat: state.userLocation.lat,
          userLon: state.userLocation.lon,
          accuracyMeters: state.userLocation.accuracy || 25,
          targets: armed.map((a) => ({
            id: a.id,
            targetLat: a.latitude,
            targetLon: a.longitude,
            radiusMeters: a.radiusMeters,
            transportMode: a.transportMode,
          })),
        }),
      });

      $("metric-engine").textContent = res.engine === "java-17-geowake" ? "Java 17" : "Python";
      const nearestResult = (res.results || []).find((r) => r.id === res.nearestId) || res.results?.[0];
      if (!nearestResult) return;

      const nearestAddr = armed.find((a) => a.id === nearestResult.id) || armed[0];
      const dist = nearestResult.distanceMeters;
      const rad = nearestResult.radiusMeters;

      if (state.initialDistanceMeters == null || dist > state.initialDistanceMeters) {
        state.initialDistanceMeters = Math.max(dist, rad * 3);
      }
      const pct = Math.max(0, Math.min(100, Math.round((1 - Math.max(0, dist - rad) / Math.max(1, state.initialDistanceMeters - rad)) * 100)));

      $("checker-distance").textContent = formatDistance(dist);
      $("checker-target-name").textContent = nearestAddr.name;
      $("metric-eta").textContent = formatEta(nearestResult.etaSeconds);
      $("progress-fill").style.width = `${pct}%`;
      $("progress-label").textContent = `${pct}%`;

      const badge = $("checker-status-badge");
      if (nearestResult.status === "INSIDE_RADIUS") {
        badge.textContent = "ARRIVED";
        badge.className = "status-chip status-inside";
        $("checker-status-text").textContent = `Inside ${formatDistance(rad)} wake zone of ${nearestAddr.name}!`;
        state.radarState = { ratio: 0.08, mode: "inside" };
      } else if (nearestResult.status === "APPROACHING") {
        badge.textContent = "APPROACHING";
        badge.className = "status-chip status-approaching";
        $("checker-status-text").textContent = `Getting close to ${nearestAddr.name} — get ready!`;
        state.radarState = { ratio: Math.min(0.6, dist / (rad * 3.5)), mode: "approaching" };
      } else {
        badge.textContent = "MONITORING";
        badge.className = "status-chip status-far";
        $("checker-status-text").textContent = `Tracking toward ${nearestAddr.name} (${formatDistance(rad)} radius).`;
        state.radarState = { ratio: Math.min(1, dist / Math.max(rad * 4, 2500)), mode: "far" };
      }

      // Live per-card distance readout
      (res.results || []).forEach((r) => {
        const tag = document.querySelector(`[data-dist-id="${r.id}"]`);
        if (tag) tag.textContent = `${formatDistance(r.distanceMeters)} away`;
      });

      // Trigger arrival alarm
      for (const r of res.results || []) {
        if (r.shouldWake && !state.triggeredIds.has(r.id)) {
          state.triggeredIds.add(r.id);
          const hit = armed.find((a) => a.id === r.id);
          if (hit) {
            triggerAlarm({
              title: `Arriving: ${hit.name}`,
              subtitle: `Within ${formatDistance(r.distanceMeters)} of your saved destination`,
              audioType: hit.audioType,
              audioFileId: hit.audioFileId,
              audioFileName: hit.audioFileName,
              spotifyTrackName: hit.spotifyTrackName,
              spotifyUrl: hit.spotifyUrl,
            });
            break;
          }
        }
      }
    } catch (err) {
      showToast(`Geo check error: ${err.message}`);
    }
  }

  // -------------------------------------------------------------------------
  // Alarm Sound (Uploaded song, Web Audio chime fallback, Spotify link) + STOP
  // -------------------------------------------------------------------------
  function startChimeFallback() {
    stopChimeFallback();
    try {
      const ctx = new (window.AudioContext || window.webkitAudioContext)();
      state.alarmAudioCtx = ctx;
      const beep = () => {
        if (!state.alarmActive) return;
        const osc = ctx.createOscillator();
        const gain = ctx.createGain();
        osc.type = "triangle";
        osc.frequency.setValueAtTime(784, ctx.currentTime);
        osc.frequency.setValueAtTime(988, ctx.currentTime + 0.18);
        gain.gain.setValueAtTime(0.001, ctx.currentTime);
        gain.gain.exponentialRampToValueAtTime(0.28, ctx.currentTime + 0.04);
        gain.gain.exponentialRampToValueAtTime(0.001, ctx.currentTime + 0.45);
        osc.connect(gain);
        gain.connect(ctx.destination);
        osc.start();
        osc.stop(ctx.currentTime + 0.48);
      };
      beep();
      state.alarmOscTimer = setInterval(beep, 900);
    } catch (_) {}
  }

  function stopChimeFallback() {
    if (state.alarmOscTimer) {
      clearInterval(state.alarmOscTimer);
      state.alarmOscTimer = null;
    }
    if (state.alarmAudioCtx) {
      state.alarmAudioCtx.close().catch(() => {});
      state.alarmAudioCtx = null;
    }
  }

  function triggerAlarm(opts) {
    stopAlarm(); // reset any previous alarm cleanly
    state.alarmActive = true;
    $("alarm-modal-title").textContent = opts.title || "You're Arriving!";
    $("alarm-modal-subtitle").textContent = opts.subtitle || "Wake zone reached";
    $("top-stop-title").textContent = opts.title || "Alarm ringing";
    $("top-stop-subtitle").textContent = opts.subtitle || "";

    $("alarm-modal").classList.remove("hidden");
    $("top-stop-bar").classList.remove("hidden");
    $("checker-stop-btn").classList.remove("hidden");

    const badge = $("alarm-song-badge");
    const spotifyBtn = $("alarm-open-spotify");
    badge.classList.add("hidden");
    spotifyBtn.classList.add("hidden");

    const player = $("alarm-audio-player");
    if (opts.audioType === "upload" && opts.audioFileId) {
      player.src = `/api/audio/${opts.audioFileId}`;
      player.loop = true;
      player.play().catch(() => startChimeFallback());
      badge.textContent = `Playing: ${opts.audioFileName || "Uploaded song"}`;
      badge.classList.remove("hidden");
    } else if (opts.audioType === "spotify" && opts.spotifyUrl) {
      startChimeFallback();
      badge.textContent = `Spotify: ${opts.spotifyTrackName || "Saved song"}`;
      badge.classList.remove("hidden");
      spotifyBtn.href = opts.spotifyUrl;
      spotifyBtn.classList.remove("hidden");
    } else {
      startChimeFallback();
    }

    if ("Notification" in window && Notification.permission === "granted") {
      try {
        new Notification(opts.title || "WakeMe Alarm", { body: opts.subtitle || "Arriving soon!" });
      } catch (_) {}
    }
  }

  function stopAlarm() {
    state.alarmActive = false;
    state.previewPlaying = false;
    stopChimeFallback();
    const player = $("alarm-audio-player");
    player.pause();
    player.currentTime = 0;
    $("alarm-modal").classList.add("hidden");
    $("top-stop-bar").classList.add("hidden");
    $("checker-stop-btn").classList.add("hidden");
    $("preview-audio-btn").textContent = "Preview";
  }

  function snoozeAlarm() {
    const title = $("alarm-modal-title").textContent;
    const subtitle = $("alarm-modal-subtitle").textContent;
    stopAlarm();
    showToast("Snoozed for 5 minutes");
    setTimeout(() => {
      triggerAlarm({ title: `Snooze complete: ${title}`, subtitle });
    }, 5 * 60 * 1000);
  }

  $("alarm-stop-btn").addEventListener("click", () => { stopAlarm(); showToast("Alarm stopped"); });
  $("top-stop-btn").addEventListener("click", () => { stopAlarm(); showToast("Alarm stopped"); });
  $("checker-stop-btn").addEventListener("click", () => { stopAlarm(); showToast("Alarm stopped"); });
  $("alarm-snooze-btn").addEventListener("click", snoozeAlarm);
  $("top-snooze-btn").addEventListener("click", snoozeAlarm);

  $("test-alarm-btn").addEventListener("click", () => {
    const fileId = $("uploaded-audio-select").value || null;
    const fileObj = state.audioFiles.find((f) => f.id === fileId);
    triggerAlarm({
      title: "WakeMe Test Alarm",
      subtitle: "Click STOP ALARM anytime to silence.",
      audioType: state.selectedAudioType,
      audioFileId: fileId,
      audioFileName: fileObj?.originalName,
      spotifyTrackName: $("spotify-track-name").value || null,
      spotifyUrl: $("spotify-track-url").value || null,
    });
  });

  // -------------------------------------------------------------------------
  // Autocomplete Place Search
  // -------------------------------------------------------------------------
  const searchInput = $("place-search-input");
  const suggestionsEl = $("suggestions-list");

  searchInput.addEventListener("input", () => {
    const q = searchInput.value.trim();
    clearTimeout(state.searchDebounce);
    if (q.length < 2) {
      suggestionsEl.classList.add("hidden");
      $("search-spinner").classList.add("hidden");
      $("search-hint").textContent = "Suggestions appear as you type (Photon + OpenStreetMap).";
      return;
    }
    state.searchDebounce = setTimeout(async () => {
      if (state.searchAbort) state.searchAbort.abort();
      state.searchAbort = new AbortController();
      $("search-spinner").classList.remove("hidden");
      try {
        const res = await fetch(`/api/places/search?q=${encodeURIComponent(q)}&limit=6`, {
          signal: state.searchAbort.signal,
        });
        const data = await res.json();
        const list = data.suggestions || [];
        suggestionsEl.innerHTML = "";
        if (!list.length) {
          suggestionsEl.classList.add("hidden");
          $("search-hint").textContent = "No matching places found — try a nearby city or click the map.";
          return;
        }
        list.forEach((s) => {
          const btn = document.createElement("button");
          btn.type = "button";
          btn.className = "suggestion-item";
          btn.innerHTML = `<span class="suggestion-title">${escapeHtml(s.title)}</span><span class="suggestion-sub">${escapeHtml(s.subtitle || s.label)}</span>`;
          btn.addEventListener("click", () => {
            searchInput.value = s.label;
            if (!$("label-input").value.trim()) $("label-input").value = s.title;
            setPin(s.lat, s.lon, true);
            suggestionsEl.classList.add("hidden");
            $("search-hint").textContent = `Selected via ${s.source}. Adjust wake radius below.`;
          });
          suggestionsEl.appendChild(btn);
        });
        suggestionsEl.classList.remove("hidden");
        $("search-hint").textContent = `Showing ${list.length} suggestions — click one to pin it.`;
      } catch (err) {
        if (err.name !== "AbortError") {
          $("search-hint").textContent = "Search unavailable right now — click the map directly.";
        }
      } finally {
        $("search-spinner").classList.add("hidden");
      }
    }, 280);
  });

  document.addEventListener("click", (e) => {
    if (!e.target.closest(".autocomplete-wrap")) {
      suggestionsEl.classList.add("hidden");
    }
  });

  // -------------------------------------------------------------------------
  // Radius slider, mode pills, audio tabs, uploads & Spotify search
  // -------------------------------------------------------------------------
  $("radius-slider").addEventListener("input", () => {
    const r = Number($("radius-slider").value);
    $("radius-value").textContent = formatDistance(r);
    if (radiusCircle) radiusCircle.setRadius(r);
  });

  $("lat-input").addEventListener("change", syncPinFromInputs);
  $("lon-input").addEventListener("change", syncPinFromInputs);
  function syncPinFromInputs() {
    const lat = parseFloat($("lat-input").value);
    const lon = parseFloat($("lon-input").value);
    if (Number.isFinite(lat) && Number.isFinite(lon) && lat >= -90 && lat <= 90 && lon >= -180 && lon <= 180) {
      setPin(lat, lon, true);
    }
  }

  document.querySelectorAll(".mode-pill").forEach((btn) => {
    btn.addEventListener("click", () => {
      document.querySelectorAll(".mode-pill").forEach((b) => b.classList.remove("active"));
      btn.classList.add("active");
      state.selectedMode = btn.dataset.mode;
    });
  });

  document.querySelectorAll(".audio-tab").forEach((btn) => {
    btn.addEventListener("click", () => {
      document.querySelectorAll(".audio-tab").forEach((b) => b.classList.remove("active"));
      btn.classList.add("active");
      state.selectedAudioType = btn.dataset.audio;
      $("audio-panel-upload").classList.toggle("hidden", state.selectedAudioType !== "upload");
      $("audio-panel-spotify").classList.toggle("hidden", state.selectedAudioType !== "spotify");
    });
  });

  $("audio-file-input").addEventListener("change", async (e) => {
    const file = e.target.files?.[0];
    if (!file) return;
    if (!state.token) {
      openAuthModal();
      showToast("Please sign in first to upload songs to your account.");
      return;
    }
    $("upload-status").textContent = `Uploading ${file.name}…`;
    const form = new FormData();
    form.append("file", file);
    try {
      const res = await api("/api/audio/upload", { method: "POST", body: form });
      await loadAudioFiles();
      $("uploaded-audio-select").value = res.audio.id;
      $("upload-status").textContent = `Ready: ${res.audio.originalName}`;
      showToast(`Uploaded ${res.audio.originalName}`);
    } catch (err) {
      $("upload-status").textContent = err.message;
      showToast(err.message);
    }
  });

  $("preview-audio-btn").addEventListener("click", () => {
    const player = $("alarm-audio-player");
    if (state.previewPlaying) {
      stopAlarm();
      return;
    }
    const id = $("uploaded-audio-select").value;
    if (!id) {
      showToast("Upload or select an audio file first.");
      return;
    }
    player.src = `/api/audio/${id}`;
    player.loop = true;
    player.play().then(() => {
      state.previewPlaying = true;
      $("preview-audio-btn").textContent = "Stop";
      $("top-stop-title").textContent = "Previewing uploaded song";
      $("top-stop-subtitle").textContent = "";
      $("top-stop-bar").classList.remove("hidden");
    }).catch(() => showToast("Browser blocked playback — click again."));
  });

  $("spotify-search-btn").addEventListener("click", async () => {
    const q = $("spotify-query-input").value.trim();
    if (!q) return;
    if (q.startsWith("https://open.spotify.com/")) {
      setSpotifyTrack("Spotify Track", q);
      return;
    }
    try {
      const res = await api(`/api/spotify/search?q=${encodeURIComponent(q)}`);
      const wrap = $("spotify-results");
      wrap.innerHTML = "";
      (res.tracks || []).forEach((t) => {
        const b = document.createElement("button");
        b.type = "button";
        b.className = "spotify-item";
        b.textContent = t.label;
        b.addEventListener("click", () => {
          setSpotifyTrack(t.label, t.spotifyUrl);
          wrap.classList.add("hidden");
        });
        wrap.appendChild(b);
      });
      wrap.classList.remove("hidden");
    } catch (err) {
      showToast(err.message);
    }
  });

  function setSpotifyTrack(name, url) {
    $("spotify-track-name").value = name;
    $("spotify-track-url").value = url || "";
    $("spotify-selected").textContent = `Selected: ${name}`;
    $("spotify-selected").classList.remove("hidden");
  }

  // -------------------------------------------------------------------------
  // Save / Edit / Arm / Delete Saved Addresses (MongoDB Atlas)
  // -------------------------------------------------------------------------
  function resetForm() {
    $("editing-id").value = "";
    $("form-title").textContent = "Save Address";
    $("save-address-btn").textContent = "Save & Arm Address";
    $("form-reset-btn").classList.add("hidden");
    $("address-form").reset();
    $("radius-slider").value = "500";
    $("radius-value").textContent = "500 m";
    $("spotify-track-name").value = "";
    $("spotify-track-url").value = "";
    $("spotify-selected").classList.add("hidden");
    $("spotify-results").classList.add("hidden");
  }
  $("form-reset-btn").addEventListener("click", resetForm);

  $("address-form").addEventListener("submit", async (e) => {
    e.preventDefault();
    if (!state.token) {
      openAuthModal();
      showToast("Please sign in to save addresses to MongoDB Atlas.");
      return;
    }
    const editingId = $("editing-id").value;
    const fileId = $("uploaded-audio-select").value || null;
    const fileObj = state.audioFiles.find((f) => f.id === fileId);
    const payload = {
      name: $("label-input").value.trim(),
      address: $("place-search-input").value.trim(),
      latitude: parseFloat($("lat-input").value),
      longitude: parseFloat($("lon-input").value),
      radiusMeters: Number($("radius-slider").value) || 500,
      transportMode: state.selectedMode,
      audioType: state.selectedAudioType,
      audioFileId: state.selectedAudioType === "upload" ? fileId : null,
      audioFileName: state.selectedAudioType === "upload" ? fileObj?.originalName || null : null,
      spotifyTrackName: state.selectedAudioType === "spotify" ? ($("spotify-track-name").value || $("spotify-query-input").value.trim() || null) : null,
      spotifyUrl: state.selectedAudioType === "spotify" ? ($("spotify-track-url").value || null) : null,
      isArmed: true,
    };

    try {
      if (editingId) {
        await api(`/api/addresses/${editingId}`, { method: "PUT", body: JSON.stringify(payload) });
        showToast(`Updated ${payload.name}`);
      } else {
        await api("/api/addresses", { method: "POST", body: JSON.stringify(payload) });
        showToast(`Saved ${payload.name} to MongoDB`);
      }
      resetForm();
      await loadAddresses();
      evaluateArmedDestinations();
    } catch (err) {
      showToast(err.message);
    }
  });

  function renderAddresses() {
    const list = $("saved-list");
    $("saved-count").textContent = String(state.addresses.length);
    $("metric-armed").textContent = String(state.addresses.filter((a) => a.isArmed).length);

    if (!state.token) {
      list.innerHTML = `<div class="empty-state">Sign in to save and sync your destinations in MongoDB Atlas.</div>`;
      return;
    }
    if (!state.addresses.length) {
      list.innerHTML = `<div class="empty-state">No saved addresses yet. Search a place or click the map above!</div>`;
      return;
    }

    list.innerHTML = "";
    state.addresses.forEach((a) => {
      const card = document.createElement("div");
      card.className = `saved-item${a.isArmed ? " armed" : ""}`;
      const audioLabel = a.audioType === "upload" && a.audioFileName
        ? `Song: ${a.audioFileName}`
        : a.audioType === "spotify" && a.spotifyTrackName
        ? `Spotify: ${a.spotifyTrackName}`
        : "Default chime";

      card.innerHTML = `
        <div class="saved-item-top">
          <div>
            <h3 class="saved-title">${escapeHtml(a.name)}</h3>
            <p class="saved-address">${escapeHtml(a.address || `${a.latitude.toFixed(4)}, ${a.longitude.toFixed(4)}`)}</p>
          </div>
          <label class="switch" title="Arm or pause destination">
            <input type="checkbox" ${a.isArmed ? "checked" : ""} data-toggle-id="${a.id}" />
            <span class="slider"></span>
          </label>
        </div>
        <div class="saved-meta">
          <span class="saved-tag">${formatDistance(a.radiusMeters)} radius</span>
          <span class="saved-tag">${escapeHtml(a.transportMode)}</span>
          <span class="saved-tag">${escapeHtml(audioLabel)}</span>
          <span class="saved-tag live" data-dist-id="${a.id}">${a.isArmed ? "Armed" : "Paused"}</span>
        </div>
        <div class="saved-actions">
          <button type="button" class="btn-ghost-sm" data-view-id="${a.id}">View on map</button>
          <button type="button" class="btn-ghost-sm" data-edit-id="${a.id}">Edit</button>
          <button type="button" class="btn-danger-ghost" data-del-id="${a.id}">Delete</button>
        </div>
      `;

      card.querySelector("[data-toggle-id]").addEventListener("change", async (e) => {
        try {
          await api(`/api/addresses/${a.id}/arm`, {
            method: "PATCH",
            body: JSON.stringify({ isArmed: e.target.checked }),
          });
          if (e.target.checked) state.triggeredIds.delete(a.id);
          await loadAddresses();
          evaluateArmedDestinations();
        } catch (err) {
          showToast(err.message);
        }
      });

      card.querySelector("[data-view-id]").addEventListener("click", () => {
        setPin(a.latitude, a.longitude, true);
        if (radiusCircle) radiusCircle.setRadius(a.radiusMeters);
      });

      card.querySelector("[data-edit-id]").addEventListener("click", () => {
        $("editing-id").value = a.id;
        $("form-title").textContent = `Edit: ${a.name}`;
        $("save-address-btn").textContent = "Save Changes";
        $("form-reset-btn").classList.remove("hidden");
        $("label-input").value = a.name;
        $("place-search-input").value = a.address || "";
        $("radius-slider").value = String(a.radiusMeters);
        $("radius-value").textContent = formatDistance(a.radiusMeters);
        setPin(a.latitude, a.longitude, true);

        document.querySelectorAll(".mode-pill").forEach((b) => {
          b.classList.toggle("active", b.dataset.mode === a.transportMode);
        });
        state.selectedMode = a.transportMode;

        document.querySelectorAll(".audio-tab").forEach((b) => {
          b.classList.toggle("active", b.dataset.audio === (a.audioType || "default"));
        });
        state.selectedAudioType = a.audioType || "default";
        $("audio-panel-upload").classList.toggle("hidden", state.selectedAudioType !== "upload");
        $("audio-panel-spotify").classList.toggle("hidden", state.selectedAudioType !== "spotify");
        if (a.audioFileId) $("uploaded-audio-select").value = a.audioFileId;
        if (a.spotifyTrackName) setSpotifyTrack(a.spotifyTrackName, a.spotifyUrl);
        window.scrollTo({ top: 0, behavior: "smooth" });
      });

      card.querySelector("[data-del-id]").addEventListener("click", async () => {
        if (!confirm(`Delete saved address "${a.name}"?`)) return;
        try {
          await api(`/api/addresses/${a.id}`, { method: "DELETE" });
          showToast(`Deleted ${a.name}`);
          await loadAddresses();
          evaluateArmedDestinations();
        } catch (err) {
          showToast(err.message);
        }
      });

      list.appendChild(card);
    });
  }

  async function loadAddresses() {
    if (!state.token) return;
    try {
      const res = await api("/api/addresses");
      state.addresses = res.addresses || [];
      renderAddresses();
    } catch (err) {
      if (String(err.message).includes("Session")) signOut();
    }
  }

  async function loadAudioFiles() {
    if (!state.token) return;
    try {
      const res = await api("/api/audio");
      state.audioFiles = res.files || [];
      const sel = $("uploaded-audio-select");
      const current = sel.value;
      sel.innerHTML = `<option value="">Select uploaded song…</option>`;
      state.audioFiles.forEach((f) => {
        const opt = document.createElement("option");
        opt.value = f.id;
        opt.textContent = `${f.originalName} (${(f.sizeBytes / 1024 / 1024).toFixed(1)} MB)`;
        sel.appendChild(opt);
      });
      if (current) sel.value = current;
    } catch (_) {}
  }

  // -------------------------------------------------------------------------
  // Auth Modal (MongoDB users collection)
  // -------------------------------------------------------------------------
  let authMode = "login";
  function openAuthModal() {
    $("auth-error").classList.add("hidden");
    $("auth-modal").classList.remove("hidden");
  }
  function closeAuthModal() {
    $("auth-modal").classList.add("hidden");
  }
  $("open-auth-btn").addEventListener("click", openAuthModal);
  $("close-auth-btn").addEventListener("click", closeAuthModal);

  document.querySelectorAll(".auth-tab").forEach((btn) => {
    btn.addEventListener("click", () => {
      document.querySelectorAll(".auth-tab").forEach((b) => b.classList.remove("active"));
      btn.classList.add("active");
      authMode = btn.dataset.mode;
      const isReg = authMode === "register";
      $("auth-title").textContent = isReg ? "Create WakeMe Account" : "Sign In to WakeMe";
      $("auth-submit-btn").textContent = isReg ? "Create Account" : "Sign In";
      $("auth-name-field").classList.toggle("hidden", !isReg);
      $("auth-error").classList.add("hidden");
    });
  });

  $("auth-form").addEventListener("submit", async (e) => {
    e.preventDefault();
    const errEl = $("auth-error");
    errEl.classList.add("hidden");
    const email = $("auth-email-input").value.trim();
    const password = $("auth-password-input").value;
    const name = $("auth-name-input").value.trim();
    try {
      const path = authMode === "register" ? "/api/auth/register" : "/api/auth/login";
      const body = authMode === "register" ? { name: name || email.split("@")[0], email, password } : { email, password };
      const res = await api(path, { method: "POST", body: JSON.stringify(body) });
      state.token = res.token;
      state.user = res.user;
      localStorage.setItem(STORAGE_TOKEN, state.token);
      updateUserUi();
      closeAuthModal();
      showToast(`Welcome, ${state.user.name}!`);
      await Promise.all([loadAddresses(), loadAudioFiles()]);
    } catch (err) {
      errEl.textContent = err.message;
      errEl.classList.remove("hidden");
    }
  });

  function signOut() {
    state.token = "";
    state.user = null;
    state.addresses = [];
    localStorage.removeItem(STORAGE_TOKEN);
    updateUserUi();
    renderAddresses();
    showToast("Signed out");
  }
  $("logout-btn").addEventListener("click", signOut);

  function updateUserUi() {
    const signedIn = Boolean(state.user);
    $("user-chip").classList.toggle("hidden", !signedIn);
    $("open-auth-btn").classList.toggle("hidden", signedIn);
    if (signedIn) $("user-name").textContent = state.user.name;
  }

  // -------------------------------------------------------------------------
  // Wire controls & health check
  // -------------------------------------------------------------------------
  $("locate-gps-btn").addEventListener("click", () => locateGps(true));
  $("map-center-gps-btn").addEventListener("click", () => locateGps(true));
  $("monitor-toggle-btn").addEventListener("click", () => {
    if (state.monitoring) stopMonitoring();
    else startMonitoring();
  });
  $("simulate-btn").addEventListener("click", toggleSimulation);

  async function refreshHealth() {
    try {
      const h = await api("/api/health");
      const m = $("pill-mongo");
      if (h.mongodb?.connected) {
        m.textContent = "MongoDB Live";
        m.className = "pill pill-ok";
      } else {
        m.textContent = "MongoDB Offline";
        m.className = "pill pill-err";
        m.title = h.mongodb?.error || "Not connected";
      }
      const j = $("pill-java");
      if (h.javaGeoEngine?.connected) {
        j.textContent = "Java 17 Geo";
        j.className = "pill pill-ok";
      } else {
        j.textContent = "Python Geo";
        j.className = "pill pill-warn";
      }
    } catch (_) {
      $("pill-mongo").textContent = "Backend Offline";
      $("pill-mongo").className = "pill pill-err";
    }
  }

  function escapeHtml(str) {
    return String(str || "").replace(/[&<>"']/g, (c) => ({
      "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;",
    }[c]));
  }

  // Boot
  initBackgroundThree();
  initRadarThree();
  initMap();
  refreshHealth();
  setInterval(refreshHealth, 15000);

  if (state.token) {
    api("/api/auth/me")
      .then((res) => {
        state.user = res.user;
        updateUserUi();
        return Promise.all([loadAddresses(), loadAudioFiles()]);
      })
      .catch(() => signOut());
  }
})();
