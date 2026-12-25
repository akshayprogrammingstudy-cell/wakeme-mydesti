(() => {
  "use strict";

  const TOKEN_KEY = "wakeme_token";
  const THEME_KEY = "wakeme_theme";
  const RECENTS_KEY = "wakeme_recents";
  const LOCAL_STOPS_KEY = "wakeme_local_stops";
  const DEFAULTS_KEY = "wakeme_defaults";

  const DEST_TYPES = [
    "Train station", "Bus stop", "Metro station", "Airport",
    "School / college", "Workplace", "Hospital / clinic",
    "Home", "Shopping / mall", "Landmark", "Other"
  ];

  const TRANSPORT_MODES = [
    { key: "WALKING", label: "Walk", radius: 250 },
    { key: "CYCLING", label: "Cycle", radius: 400 },
    { key: "CAR", label: "Car", radius: 750 },
    { key: "BUS", label: "Bus", radius: 1000 },
    { key: "TRAIN", label: "Train / Metro", radius: 1500 },
    { key: "OTHER", label: "Other", radius: 500 },
  ];

  const $ = (id) => document.getElementById(id);

  const state = {
    token: localStorage.getItem(TOKEN_KEY) || "",
    user: null,
    stops: [],
    recents: loadJson(RECENTS_KEY, []),
    audioFiles: [],
    defaults: loadJson(DEFAULTS_KEY, { radius: 500, snooze: 10 }),
    filter: "all",
    activeTab: "home",
    userLoc: null,
    userAddress: "",
    monitoring: false,
    watchId: null,
    simTimer: null,
    triggeredIds: new Set(),
    pendingShortcutLabel: null,
    // Config sheet state (coordinates kept strictly internal — never shown in UI!)
    cfg: null,
    // Alarm state
    alarmActive: false,
    audioCtx: null,
    beepTimer: null,
    mathExpected: 0,
    shakeCount: 0,
    previewPlaying: false,
    pendingDeleteStop: null,
    searchAbort: null,
    searchTimer: null,
    radarMode: "idle",
  };

  function loadJson(key, fallback) {
    try { return JSON.parse(localStorage.getItem(key) || "null") ?? fallback; } catch { return fallback; }
  }
  function saveJson(key, val) {
    try { localStorage.setItem(key, JSON.stringify(val)); } catch {}
  }

  function showToast(msg) {
    const t = $("toast");
    t.textContent = msg;
    t.classList.remove("hidden");
    clearTimeout(showToast._timer);
    showToast._timer = setTimeout(() => t.classList.add("hidden"), 3000);
  }

  function formatDist(m) {
    if (m == null || !Number.isFinite(m)) return "--";
    return m < 1000 ? `${Math.round(m)} m` : `${(m / 1000).toFixed(2)} km`;
  }

  function formatEta(s) {
    if (s == null || !Number.isFinite(s)) return "";
    if (s < 60) return `${Math.max(1, Math.round(s))}s away`;
    const mins = Math.round(s / 60);
    return mins < 60 ? `${mins} min` : `${Math.floor(mins / 60)}h ${mins % 60}m`;
  }

  function escapeHtml(str) {
    return String(str || "").replace(/[&<>"']/g, (c) => ({
      "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;"
    }[c]));
  }

  function suggestDestType(text) {
    const t = String(text || "").toLowerCase();
    const has = (...words) => words.some((w) => new RegExp(`\\b${w}\\b`).test(t));
    if (has("metro", "subway", "underground")) return "Metro station";
    if (has("train", "railway", "rail", "junction", "central")) return "Train station";
    if (has("bus", "stand", "depot")) return "Bus stop";
    if (has("airport", "terminal", "flight")) return "Airport";
    if (has("school", "college", "university", "campus", "iit", "vit")) return "School / college";
    if (has("office", "work", "tech park", "it park")) return "Workplace";
    if (has("hospital", "clinic", "medical")) return "Hospital / clinic";
    if (has("home", "house", "apartment", "flat", "nagar")) return "Home";
    if (has("mall", "market", "shopping", "plaza")) return "Shopping / mall";
    if (has("temple", "park", "museum", "beach", "lake", "fort")) return "Landmark";
    return null;
  }

  function typeIcon(typeOrText) {
    const t = String(typeOrText || "").toLowerCase();
    if (t.includes("metro")) return "🚇";
    if (t.includes("train") || t.includes("rail")) return "🚆";
    if (t.includes("bus")) return "🚌";
    if (t.includes("airport")) return "✈️";
    if (t.includes("school") || t.includes("college")) return "🎓";
    if (t.includes("work") || t.includes("office")) return "💼";
    if (t.includes("hospital")) return "🏥";
    if (t.includes("home")) return "🏠";
    if (t.includes("mall") || t.includes("shop")) return "🛍️";
    if (t.includes("landmark") || t.includes("temple") || t.includes("park")) return "📍";
    return "🕒";
  }

  async function api(path, opts = {}) {
    const headers = Object.assign({}, opts.headers || {});
    if (state.token) headers["Authorization"] = `Bearer ${state.token}`;
    if (opts.body && !(opts.body instanceof FormData) && !headers["Content-Type"]) {
      headers["Content-Type"] = "application/json";
    }
    const res = await fetch(path, { ...opts, headers });
    const data = await res.json().catch(() => ({}));
    if (!res.ok) throw new Error(data.detail || data.error || `Error ${res.status}`);
    return data;
  }

  // -------------------------------------------------------------------------
  // Theme (Day default, Night toggle)
  // -------------------------------------------------------------------------
  function applyTheme(theme) {
    const dark = theme === "dark";
    document.body.classList.toggle("theme-dark", dark);
    document.body.classList.toggle("theme-light", !dark);
    $("theme-btn").textContent = dark ? "Day" : "Night";
    $("settings-dark-toggle").checked = dark;
    localStorage.setItem(THEME_KEY, theme);
  }
  applyTheme(localStorage.getItem(THEME_KEY) || "light");
  $("theme-btn").addEventListener("click", () => {
    applyTheme(document.body.classList.contains("theme-dark") ? "light" : "dark");
  });
  $("settings-dark-toggle").addEventListener("change", (e) => {
    applyTheme(e.target.checked ? "dark" : "light");
  });

  // -------------------------------------------------------------------------
  // Subtle Three.js 3D Beacon / Radar badges
  // -------------------------------------------------------------------------
  function initThreeBadge(canvasId, size) {
    if (!window.THREE) return;
    const canvas = $(canvasId);
    if (!canvas) return;
    const renderer = new THREE.WebGLRenderer({ canvas, alpha: true, antialias: true });
    renderer.setSize(size, size, false);
    const scene = new THREE.Scene();
    const camera = new THREE.PerspectiveCamera(45, 1, 0.1, 100);
    camera.position.set(0, 2.4, 3.2);
    camera.lookAt(0, 0, 0);

    const ringGeo = new THREE.RingGeometry(0.75, 1.05, 32);
    const ringMat = new THREE.MeshBasicMaterial({ color: 0x0b57d0, side: THREE.DoubleSide, transparent: true, opacity: 0.85 });
    const ring = new THREE.Mesh(ringGeo, ringMat);
    ring.rotation.x = -Math.PI / 2;
    scene.add(ring);

    const coreGeo = new THREE.SphereGeometry(0.38, 16, 16);
    const coreMat = new THREE.MeshBasicMaterial({ color: 0x38bdf8 });
    const core = new THREE.Mesh(coreGeo, coreMat);
    scene.add(core);

    let t = 0;
    (function animate() {
      requestAnimationFrame(animate);
      t += 0.05;
      const color = state.radarMode === "inside" ? 0xdc2626 : state.radarMode === "approaching" ? 0xd97706 : 0x0b57d0;
      ringMat.color.setHex(color);
      coreMat.color.setHex(state.radarMode === "inside" ? 0xfb7185 : 0x38bdf8);
      const s = 1 + Math.sin(t) * 0.22;
      ring.scale.set(s, s, 1);
      core.position.y = Math.sin(t * 1.2) * 0.12;
      renderer.render(scene, camera);
    })();
  }

  // -------------------------------------------------------------------------
  // Full-screen Leaflet Map (OpenStreetMap — no lat/lon shown anywhere!)
  // -------------------------------------------------------------------------
  let map, userMarker, userCircle, targetMarker, targetCircle, routeLine, routeFallbackLine;
  let lastRouteKey = "";
  function initMap() {
    map = L.map("leaflet-map", { zoomControl: false }).setView([13.0827, 80.2707], 12);
    L.tileLayer("https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png", {
      attribution: "&copy; OpenStreetMap",
      maxZoom: 19,
    }).addTo(map);

    map.on("click", async (e) => {
      const { lat, lng } = e.latlng;
      previewPin(lat, lng, 500, true);
      try {
        const rev = await api(`/api/places/reverse?lat=${lat}&lon=${lng}`);
        openConfigSheet({
          name: state.pendingShortcutLabel || rev.name || "Selected Stop",
          address: rev.address || "Pinned location",
          latitude: lat,
          longitude: lng,
          destinationType: state.pendingShortcutLabel === "Home" ? "Home"
            : state.pendingShortcutLabel === "Work" ? "Workplace"
            : suggestDestType(rev.address || rev.name) || "Other",
        });
        clearPendingShortcut();
      } catch {
        openConfigSheet({
          name: state.pendingShortcutLabel || "Selected Stop",
          address: "Pinned location",
          latitude: lat,
          longitude: lng,
          destinationType: state.pendingShortcutLabel === "Home" ? "Home"
            : state.pendingShortcutLabel === "Work" ? "Workplace" : "Other",
        });
        clearPendingShortcut();
      }
    });
  }

  function clearRouteLine() {
    if (routeLine) { map.removeLayer(routeLine); routeLine = null; }
    if (routeFallbackLine) { map.removeLayer(routeFallbackLine); routeFallbackLine = null; }
    lastRouteKey = "";
  }

  async function drawRouteLine(fromLat, fromLon, toLat, toLon) {
    if (!map) return;
    const directPts = [[fromLat, fromLon], [toLat, toLon]];
    if (routeFallbackLine) {
      routeFallbackLine.setLatLngs(directPts);
    } else {
      routeFallbackLine = L.polyline(directPts, {
        color: "#0b57d0",
        weight: 4,
        opacity: 0.55,
        dashArray: "8 8",
      }).addTo(map);
    }

    const key = `${fromLat.toFixed(3)},${fromLon.toFixed(3)}->${toLat.toFixed(3)},${toLon.toFixed(3)}`;
    if (key === lastRouteKey) return;
    lastRouteKey = key;

    try {
      const url = `https://router.project-osrm.org/route/v1/driving/${fromLon},${fromLat};${toLon},${toLat}?overview=full&geometries=geojson`;
      const res = await fetch(url);
      if (!res.ok) return;
      const data = await res.json();
      const coords = data?.routes?.[0]?.geometry?.coordinates;
      if (!coords || !coords.length) return;
      const latLngs = coords.map((c) => [c[1], c[0]]);
      if (routeLine) {
        routeLine.setLatLngs(latLngs);
      } else {
        routeLine = L.polyline(latLngs, {
          color: "#0b57d0",
          weight: 5,
          opacity: 0.9,
        }).addTo(map);
      }
      if (routeFallbackLine) {
        map.removeLayer(routeFallbackLine);
        routeFallbackLine = null;
      }
    } catch {
      // Keep clean dashed direct line fallback if OSRM is unavailable.
    }
  }

  function previewPin(lat, lon, radius, pan = true) {
    if (targetMarker) targetMarker.setLatLng([lat, lon]);
    else targetMarker = L.marker([lat, lon]).addTo(map);
    if (targetCircle) targetCircle.setLatLng([lat, lon]).setRadius(radius);
    else targetCircle = L.circle([lat, lon], { radius, color: "#0b57d0", fillColor: "#0b57d0", fillOpacity: 0.14, weight: 2 }).addTo(map);
    if (pan) map.setView([lat, lon], Math.max(map.getZoom(), radius <= 400 ? 15 : 14), { animate: true });
  }

  function updateUserDot(lat, lon, acc) {
    state.userLoc = { lat, lon, accuracy: acc || 25 };
    $("stat-gps").textContent = `Active (±${Math.round(acc || 25)}m)`;
    $("stat-gps").className = "stat-ok";
    if (userMarker) userMarker.setLatLng([lat, lon]);
    else userMarker = L.circleMarker([lat, lon], { radius: 8, color: "#fff", weight: 3, fillColor: "#0b57d0", fillOpacity: 1 }).addTo(map);
    if (userCircle) userCircle.setLatLng([lat, lon]).setRadius(Math.min(acc || 25, 250));
    else userCircle = L.circle([lat, lon], { radius: Math.min(acc || 25, 250), color: "#0b57d0", fillOpacity: 0.08, weight: 1 }).addTo(map);
  }

  async function locateMyGps(center = true, openSheetIfRequested = false) {
    if (!navigator.geolocation) {
      $("location-pill-text").textContent = "Tap map to pick a stop";
      showToast("GPS unavailable in this browser — tap the map instead.");
      return;
    }
    $("location-pill-text").textContent = "Finding GPS…";
    const onPos = async (pos) => {
      const { latitude, longitude, accuracy } = pos.coords;
      updateUserDot(latitude, longitude, accuracy);
      $("location-pill-text").textContent = `Your location (±${Math.round(accuracy || 25)}m)`;
      if (center) map.setView([latitude, longitude], 15, { animate: true });
      if (openSheetIfRequested) {
        let addr = "Current GPS location";
        let placeName = state.pendingShortcutLabel || "Current Spot";
        try {
          const rev = await api(`/api/places/reverse?lat=${latitude}&lon=${longitude}`);
          addr = rev.address || addr;
          if (!state.pendingShortcutLabel && rev.name) placeName = rev.name;
        } catch {}
        openConfigSheet({
          name: placeName,
          address: addr,
          latitude,
          longitude,
          destinationType: state.pendingShortcutLabel === "Home" ? "Home" : state.pendingShortcutLabel === "Work" ? "Workplace" : "Other",
        });
        clearPendingShortcut();
      }
      evaluateStops();
    };
    const onErr = () => {
      $("location-pill-text").textContent = "GPS off — tap map";
      $("stat-gps").textContent = "Unavailable";
      $("stat-gps").className = "stat-warn";
    };
    navigator.geolocation.getCurrentPosition(
      onPos,
      () => navigator.geolocation.getCurrentPosition(onPos, onErr, { enableHighAccuracy: false, timeout: 8000, maximumAge: 60000 }),
      { enableHighAccuracy: true, timeout: 6000, maximumAge: 10000 }
    );
  }

  function startMonitoring() {
    if (!navigator.geolocation) return;
    if (state.watchId != null) return;
    state.monitoring = true;
    state.watchId = navigator.geolocation.watchPosition(
      (pos) => { updateUserDot(pos.coords.latitude, pos.coords.longitude, pos.coords.accuracy); evaluateStops(); },
      () => {},
      { enableHighAccuracy: true, maximumAge: 5000, timeout: 12000 }
    );
  }

  function stopMonitoring() {
    state.monitoring = false;
    if (state.watchId != null) { navigator.geolocation.clearWatch(state.watchId); state.watchId = null; }
    if (state.simTimer != null) { clearInterval(state.simTimer); state.simTimer = null; }
    $("active-trip-banner").classList.add("hidden");
    const demoBtn = $("settings-demo-move-btn");
    if (demoBtn) demoBtn.textContent = "Start Demo Move (Test Route)";
    clearRouteLine();
    state.radarMode = "idle";
  }

  function toggleSimulation() {
    const demoBtn = $("settings-demo-move-btn");
    if (state.simTimer != null) {
      clearInterval(state.simTimer);
      state.simTimer = null;
      if (demoBtn) demoBtn.textContent = "Start Demo Move (Test Route)";
      showToast("Demo move stopped");
      return;
    }
    const target = state.stops.find((s) => s.isArmed);
    if (!target) {
      showToast("Add and arm a stop first, then try Demo Move.");
      switchTab("home");
      openSearch();
      return;
    }
    switchTab("home");
    previewPin(target.latitude, target.longitude, target.radiusMeters, false);
    state.triggeredIds.delete(target.id);
    if (demoBtn) demoBtn.textContent = "Stop Demo Move";
    showToast(`Demo moving toward ${target.name}…`);
    let step = 0;
    const total = 10;
    const tick = async () => {
      const p = step / total;
      const lat = target.latitude + 0.016 * (1 - p);
      const lon = target.longitude + 0.008 * (1 - p);
      updateUserDot(lat, lon, 12);
      await evaluateStops();
      const bounds = L.latLngBounds([[lat, lon], [target.latitude, target.longitude]]);
      map.fitBounds(bounds, { padding: [80, 140], maxZoom: 15, animate: true });
      step++;
      if (step > total) {
        clearInterval(state.simTimer);
        state.simTimer = null;
        if (demoBtn) demoBtn.textContent = "Start Demo Move (Test Route)";
      }
    };
    tick();
    state.simTimer = setInterval(tick, 1400);
  }

  // -------------------------------------------------------------------------
  // Navigation Tabs
  // -------------------------------------------------------------------------
  function switchTab(tab) {
    state.activeTab = tab;
    document.querySelectorAll(".nav-item").forEach((b) => b.classList.toggle("active", b.dataset.tab === tab));
    $("view-home").classList.toggle("hidden", tab !== "home");
    $("view-stops").classList.toggle("hidden", tab !== "stops");
    $("view-settings").classList.toggle("hidden", tab !== "settings");
    $("recenter-gps-btn").classList.toggle("hidden", tab !== "home");
    $("location-pill").classList.toggle("hidden", tab !== "home");
    if (tab === "home") setTimeout(() => map.invalidateSize(), 100);
  }
  document.querySelectorAll(".nav-item").forEach((b) => b.addEventListener("click", () => switchTab(b.dataset.tab)));
  $("home-quick-armed").addEventListener("click", () => switchTab("stops"));
  $("home-quick-wake").addEventListener("click", () => openSearch());
  $("stops-add-btn").addEventListener("click", () => openSearch());
  $("recenter-gps-btn").addEventListener("click", () => locateMyGps(true));
  $("location-pill").addEventListener("click", () => locateMyGps(true));
  $("settings-demo-move-btn").addEventListener("click", toggleSimulation);
  $("trip-stop-mon-btn").addEventListener("click", stopMonitoring);
  $("top-auth-btn").addEventListener("click", () => {
    if (state.user) switchTab("settings");
    else openAuthModal();
  });

  function clearPendingShortcut() {
    state.pendingShortcutLabel = null;
    $("search-shortcut-banner")?.classList.add("hidden");
  }
  $("cancel-shortcut-btn")?.addEventListener("click", () => clearPendingShortcut());

  // -------------------------------------------------------------------------
  // Google Maps–style Full Search Screen + Live Suggestions
  // -------------------------------------------------------------------------
  function openSearch(prefill = "") {
    $("search-overlay").classList.remove("hidden");
    const inp = $("search-input");
    inp.value = prefill;
    $("clear-search-btn").classList.toggle("hidden", !prefill);
    const scBanner = $("search-shortcut-banner");
    if (state.pendingShortcutLabel) {
      $("search-shortcut-banner-text").textContent = `Search and select your ${state.pendingShortcutLabel} address`;
      scBanner.classList.remove("hidden");
    } else {
      scBanner.classList.add("hidden");
    }
    renderRecentsInSearch();
    setTimeout(() => inp.focus(), 60);
    if (prefill.length >= 2) runSearch(prefill);
  }
  function closeSearch(preserveShortcut = false) {
    $("search-overlay").classList.add("hidden");
    if (!preserveShortcut) clearPendingShortcut();
  }
  $("open-search-btn").addEventListener("click", () => openSearch());
  $("close-search-btn").addEventListener("click", closeSearch);
  $("clear-search-btn").addEventListener("click", () => {
    $("search-input").value = "";
    $("clear-search-btn").classList.add("hidden");
    renderRecentsInSearch();
    $("search-input").focus();
  });

  $("search-input").addEventListener("input", () => {
    const q = $("search-input").value.trim();
    $("clear-search-btn").classList.toggle("hidden", !q);
    clearTimeout(state.searchTimer);
    if (q.length < 2) {
      $("search-spinner").classList.add("hidden");
      renderRecentsInSearch();
      return;
    }
    state.searchTimer = setTimeout(() => runSearch(q), 240);
  });

  async function runSearch(q) {
    if (state.searchAbort) state.searchAbort.abort();
    state.searchAbort = new AbortController();
    $("search-spinner").classList.remove("hidden");
    $("search-section-label").textContent = "Suggestions";
    try {
      const res = await fetch(`/api/places/search?q=${encodeURIComponent(q)}&limit=7`, { signal: state.searchAbort.signal });
      const data = await res.json();
      const list = data.suggestions || [];
      const wrap = $("search-results-list");
      wrap.innerHTML = "";
      if (!list.length) {
        wrap.innerHTML = `<p class="muted" style="padding:18px 0;text-align:center;">No matching places found. Try a broader name or tap the map.</p>`;
        return;
      }
      list.forEach((s) => {
        const inferred = suggestDestType(`${s.title} ${s.subtitle}`);
        const btn = document.createElement("button");
        btn.type = "button";
        btn.className = "search-item";
        btn.innerHTML = `
          <span class="search-item-icon">${typeIcon(inferred || s.title)}</span>
          <div>
            <strong>${escapeHtml(s.title)}</strong>
            <small>${escapeHtml(s.subtitle || s.label)}</small>
          </div>
        `;
        btn.addEventListener("click", () => {
          const scLabel = state.pendingShortcutLabel;
          const item = { name: s.title, address: s.label, latitude: s.lat, longitude: s.lon, destinationType: inferred || "Other" };
          addRecent(item);
          closeSearch(true);
          previewPin(s.lat, s.lon, state.defaults.radius, true);
          openConfigSheet({
            ...item,
            name: scLabel || item.name,
            destinationType: scLabel === "Home" ? "Home" : scLabel === "Work" ? "Workplace" : item.destinationType,
          });
          clearPendingShortcut();
        });
        wrap.appendChild(btn);
      });
    } catch (err) {
      if (err.name !== "AbortError") {
        $("search-results-list").innerHTML = `<p class="muted" style="padding:18px 0;text-align:center;">Search unavailable. Tap directly on the map.</p>`;
      }
    } finally {
      $("search-spinner").classList.add("hidden");
    }
  }

  function addRecent(item) {
    state.recents = [item, ...state.recents.filter((r) => r.address !== item.address)].slice(0, 8);
    saveJson(RECENTS_KEY, state.recents);
    renderHomePlaces();
  }

  function renderRecentsInSearch() {
    $("search-section-label").textContent = state.recents.length ? "Recent" : "Try searching a station, college, mall, or area";
    const wrap = $("search-results-list");
    wrap.innerHTML = "";
    state.recents.forEach((r) => {
      const btn = document.createElement("button");
      btn.type = "button";
      btn.className = "search-item";
      btn.innerHTML = `
        <span class="search-item-icon">${typeIcon(r.destinationType || r.name)}</span>
        <div>
          <strong>${escapeHtml(r.name)}</strong>
          <small>${escapeHtml(r.address)}</small>
        </div>
      `;
      btn.addEventListener("click", () => {
        closeSearch();
        previewPin(r.latitude, r.longitude, state.defaults.radius, true);
        openConfigSheet(r);
      });
      wrap.appendChild(btn);
    });
  }

  // Shortcut chips on Home & Search
  function findShortcutStop(key) {
    const k = key.toLowerCase();
    return state.stops.find((s) =>
      s.name.toLowerCase() === k ||
      (k === "home" && s.destinationType === "Home") ||
      (k === "work" && s.destinationType === "Workplace")
    );
  }
  document.querySelectorAll(".shortcut-chip, .search-sc-item[data-sc]").forEach((btn) => {
    btn.addEventListener("click", () => {
      const key = btn.dataset.shortcut || btn.dataset.sc;
      const existing = findShortcutStop(key);
      if (existing) {
        closeSearch();
        previewPin(existing.latitude, existing.longitude, existing.radiusMeters, true);
        openConfigSheet(existing);
      } else if (key === "Metro station" || key === "Station") {
        clearPendingShortcut();
        openSearch("Metro station");
      } else {
        state.pendingShortcutLabel = key;
        openSearch("");
      }
    });
  });

  $("use-current-gps-sc").addEventListener("click", () => {
    closeSearch(true);
    locateMyGps(true, true);
  });

  // -------------------------------------------------------------------------
  // Set / Edit Wake Alarm Sheet (ZERO lat/lon shown!)
  // -------------------------------------------------------------------------
  function buildConfigChips() {
    const typeWrap = $("cfg-dest-types");
    typeWrap.innerHTML = "";
    DEST_TYPES.forEach((type) => {
      const b = document.createElement("button");
      b.type = "button";
      b.className = "opt-chip";
      b.dataset.type = type;
      b.textContent = type;
      b.addEventListener("click", () => {
        state.cfg.destinationType = type;
        refreshConfigChips();
      });
      typeWrap.appendChild(b);
    });

    const modeWrap = $("cfg-transport-modes");
    modeWrap.innerHTML = "";
    TRANSPORT_MODES.forEach((m) => {
      const b = document.createElement("button");
      b.type = "button";
      b.className = "opt-chip";
      b.dataset.mode = m.key;
      b.textContent = m.label;
      b.addEventListener("click", () => {
        state.cfg.transportMode = m.key;
        refreshConfigChips();
      });
      modeWrap.appendChild(b);
    });
  }
  buildConfigChips();

  function openConfigSheet(item) {
    state.cfg = {
      id: item.id || null,
      name: item.name || "Selected Stop",
      address: item.address || "",
      latitude: item.latitude,
      longitude: item.longitude,
      destinationType: item.destinationType || suggestDestType(`${item.name} ${item.address}`) || "Other",
      transportMode: item.transportMode || "BUS",
      radiusMeters: item.radiusMeters || state.defaults.radius || 500,
      audioType: item.audioType || "default",
      audioFileId: item.audioFileId || null,
      audioFileName: item.audioFileName || null,
      snoozeMinutes: item.snoozeMinutes || state.defaults.snooze || 10,
      challengeType: item.challengeType || "NONE",
      vibrate: item.vibrate ?? true,
      gradualVolume: item.gradualVolume ?? true,
      isArmed: item.isArmed ?? true,
    };

    $("cfg-title").textContent = state.cfg.name;
    $("cfg-address").textContent = state.cfg.address || "Selected location";
    $("cfg-name-input").value = state.cfg.name;
    $("cfg-radius-slider").value = String(state.cfg.radiusMeters);
    $("cfg-radius-label").textContent = formatDist(state.cfg.radiusMeters);
    $("cfg-vibrate").checked = state.cfg.vibrate;
    $("cfg-fade").checked = state.cfg.gradualVolume;
    $("cfg-save-btn").textContent = state.cfg.id ? "Save Changes" : "Arm Wake Alarm";
    $("cfg-open-maps-link").href = `https://www.openstreetmap.org/?mlat=${state.cfg.latitude}&mlon=${state.cfg.longitude}#map=16/${state.cfg.latitude}/${state.cfg.longitude}`;
    if (state.cfg.audioFileId) $("cfg-audio-select").value = state.cfg.audioFileId;

    refreshConfigChips();
    updateSuggestedTypePill();
    $("config-sheet-backdrop").classList.remove("hidden");
  }

  function refreshConfigChips() {
    if (!state.cfg) return;
    document.querySelectorAll("#cfg-dest-types .opt-chip").forEach((b) => b.classList.toggle("active", b.dataset.type === state.cfg.destinationType));
    document.querySelectorAll("#cfg-transport-modes .opt-chip").forEach((b) => b.classList.toggle("active", b.dataset.mode === state.cfg.transportMode));
    document.querySelectorAll("[data-sound]").forEach((b) => b.classList.toggle("active", b.dataset.sound === state.cfg.audioType));
    document.querySelectorAll("#cfg-snooze-chips .opt-chip").forEach((b) => b.classList.toggle("active", Number(b.dataset.snooze) === state.cfg.snoozeMinutes));
    document.querySelectorAll("#cfg-challenge-chips .opt-chip").forEach((b) => b.classList.toggle("active", b.dataset.challenge === state.cfg.challengeType));
    $("cfg-upload-box").classList.toggle("hidden", state.cfg.audioType !== "upload");
    $("cfg-spotify-box").classList.toggle("hidden", state.cfg.audioType !== "spotify");

    const modeObj = TRANSPORT_MODES.find((m) => m.key === state.cfg.transportMode);
    const sugBtn = $("cfg-suggested-radius-btn");
    if (modeObj && state.cfg.transportMode !== "OTHER" && state.cfg.radiusMeters !== modeObj.radius) {
      sugBtn.textContent = `Use suggested ${formatDist(modeObj.radius)} radius for ${modeObj.label}`;
      sugBtn.classList.remove("hidden");
      sugBtn.onclick = () => {
        state.cfg.radiusMeters = modeObj.radius;
        $("cfg-radius-slider").value = String(modeObj.radius);
        $("cfg-radius-label").textContent = formatDist(modeObj.radius);
        previewPin(state.cfg.latitude, state.cfg.longitude, modeObj.radius, false);
        refreshConfigChips();
      };
    } else {
      sugBtn.classList.add("hidden");
    }
  }

  function updateSuggestedTypePill() {
    if (!state.cfg) return;
    const sug = suggestDestType(`${$("cfg-name-input").value} ${state.cfg.address}`);
    const wrap = $("cfg-type-suggestion");
    if (sug && sug !== state.cfg.destinationType) {
      $("cfg-type-suggestion-btn").textContent = sug;
      $("cfg-type-suggestion-btn").onclick = () => {
        state.cfg.destinationType = sug;
        refreshConfigChips();
        wrap.classList.add("hidden");
      };
      wrap.classList.remove("hidden");
    } else {
      wrap.classList.add("hidden");
    }
  }
  $("cfg-name-input").addEventListener("input", updateSuggestedTypePill);

  $("cfg-radius-slider").addEventListener("input", () => {
    const r = Number($("cfg-radius-slider").value);
    state.cfg.radiusMeters = r;
    $("cfg-radius-label").textContent = formatDist(r);
    previewPin(state.cfg.latitude, state.cfg.longitude, r, false);
    refreshConfigChips();
  });

  document.querySelectorAll("[data-sound]").forEach((b) => b.addEventListener("click", () => {
    state.cfg.audioType = b.dataset.sound;
    refreshConfigChips();
  }));
  document.querySelectorAll("#cfg-snooze-chips .opt-chip").forEach((b) => b.addEventListener("click", () => {
    state.cfg.snoozeMinutes = Number(b.dataset.snooze);
    refreshConfigChips();
  }));
  document.querySelectorAll("#cfg-challenge-chips .opt-chip").forEach((b) => b.addEventListener("click", () => {
    state.cfg.challengeType = b.dataset.challenge;
    refreshConfigChips();
  }));
  $("cfg-close-btn").addEventListener("click", () => $("config-sheet-backdrop").classList.add("hidden"));
  $("cfg-open-spotify-btn").addEventListener("click", () => window.open("https://open.spotify.com/", "_blank", "noopener"));
  $("settings-spotify-btn").addEventListener("click", () => window.open("https://open.spotify.com/", "_blank", "noopener"));

  $("cfg-audio-file").addEventListener("change", async (e) => {
    const file = e.target.files?.[0];
    if (!file) return;
    if (!state.token) {
      showToast("Sign in first in Settings to save uploaded songs.");
      openAuthModal();
      return;
    }
    const fd = new FormData();
    fd.append("file", file);
    $("cfg-upload-note").textContent = `Uploading ${file.name}…`;
    try {
      const res = await api("/api/audio/upload", { method: "POST", body: fd });
      await loadAudioFiles();
      state.cfg.audioFileId = res.audio.id;
      state.cfg.audioFileName = res.audio.originalName;
      $("cfg-audio-select").value = res.audio.id;
      $("cfg-upload-note").textContent = `Ready: ${res.audio.originalName}`;
      showToast(`Uploaded ${res.audio.originalName}`);
    } catch (err) {
      $("cfg-upload-note").textContent = err.message;
    }
  });

  $("cfg-preview-sound-btn").addEventListener("click", () => {
    const player = $("alarm-audio");
    if (state.previewPlaying) { stopAlarm(); return; }
    const id = $("cfg-audio-select").value;
    if (!id) { showToast("Choose an uploaded audio file first."); return; }
    player.src = `/api/audio/${id}`;
    player.play().then(() => {
      state.previewPlaying = true;
      $("cfg-preview-sound-btn").textContent = "Stop";
      $("top-stop-title").textContent = "Previewing audio";
      $("top-stop-bar").classList.remove("hidden");
    }).catch(() => {});
  });

  $("cfg-save-btn").addEventListener("click", async () => {
    if (!state.cfg) return;
    const fileId = $("cfg-audio-select").value || null;
    const fileObj = state.audioFiles.find((f) => f.id === fileId);
    const payload = {
      name: $("cfg-name-input").value.trim() || state.cfg.name,
      address: state.cfg.address,
      latitude: state.cfg.latitude,
      longitude: state.cfg.longitude,
      radiusMeters: state.cfg.radiusMeters,
      transportMode: state.cfg.transportMode,
      audioType: state.cfg.audioType,
      audioFileId: state.cfg.audioType === "upload" ? fileId : null,
      audioFileName: state.cfg.audioType === "upload" ? (fileObj?.originalName || state.cfg.audioFileName) : null,
      spotifyTrackName: null,
      spotifyUrl: null,
      isArmed: true,
    };

    try {
      if (state.token) {
        if (state.cfg.id && !state.cfg.id.startsWith("local_")) {
          await api(`/api/addresses/${state.cfg.id}`, { method: "PUT", body: JSON.stringify(payload) });
        } else {
          await api("/api/addresses", { method: "POST", body: JSON.stringify(payload) });
        }
        await loadStops();
      } else {
        const localStop = {
          ...payload,
          id: state.cfg.id || `local_${Date.now()}`,
          destinationType: state.cfg.destinationType,
          snoozeMinutes: state.cfg.snoozeMinutes,
          challengeType: state.cfg.challengeType,
          vibrate: $("cfg-vibrate").checked,
          gradualVolume: $("cfg-fade").checked,
        };
        const rest = state.stops.filter((s) => s.id !== localStop.id);
        state.stops = [localStop, ...rest];
        saveJson(LOCAL_STOPS_KEY, state.stops);
      }
      // Keep client-side metadata (challenge/snooze/type) alongside saved stops
      state.triggeredIds.delete(state.cfg.id);
      $("config-sheet-backdrop").classList.add("hidden");
      showToast(`Wake alarm armed for ${payload.name}`);
      renderAllLists();
      startMonitoring();
      evaluateStops();
    } catch (err) {
      showToast(err.message);
    }
  });

  // -------------------------------------------------------------------------
  // Render Home Places & Stops Tab
  // -------------------------------------------------------------------------
  function renderAllLists() {
    renderHomePlaces();
    renderStopsTab();
    const armedCount = state.stops.filter((s) => s.isArmed).length;
    $("home-armed-count").textContent = String(armedCount);
    $("stops-summary").textContent = `${armedCount} armed · ${state.stops.length - armedCount} paused`;

    const home = findShortcutStop("Home");
    const work = findShortcutStop("Work");
    $("shortcut-home-sub").textContent = home ? "Saved ✓" : "Set location";
    $("sc-home-sub").textContent = home ? "Saved ✓" : "Set location";
    $("shortcut-work-sub").textContent = work ? "Saved ✓" : "Set location";
    $("sc-work-sub").textContent = work ? "Saved ✓" : "Set location";

    const syncBadge = $("sync-badge");
    if (syncBadge) {
      if (state.user) {
        syncBadge.textContent = "MongoDB Synced";
        syncBadge.className = "sync-badge cloud";
      } else {
        syncBadge.textContent = "Sign in to sync";
        syncBadge.className = "sync-badge";
      }
    }
  }

  function renderHomePlaces() {
    const wrap = $("home-places-list");
    const combined = [];
    const seen = new Set();
    state.stops.forEach((s) => { seen.add(s.address); combined.push({ ...s, isSaved: true }); });
    state.recents.forEach((r) => { if (!seen.has(r.address)) combined.push({ ...r, isSaved: false }); });

    if (!combined.length) {
      wrap.innerHTML = `<p class="muted" style="padding:10px 4px;">Tap “Where do you want to go?” above to search and set your first stop.</p>`;
      return;
    }
    wrap.innerHTML = "";
    combined.slice(0, 5).forEach((p) => {
      const row = document.createElement("div");
      row.className = "place-row";
      row.innerHTML = `
        <div class="place-icon">${p.isSaved ? "★" : "🕒"}</div>
        <div class="place-info">
          <strong>${escapeHtml(p.name)}</strong>
          <small>${escapeHtml(p.address || "Saved stop")}</small>
        </div>
        <button class="heart-btn ${p.isSaved ? "saved" : ""}" title="${p.isSaved ? "Saved stop" : "Save stop"}">${p.isSaved ? "♥" : "♡"}</button>
      `;
      row.addEventListener("click", (e) => {
        if (e.target.closest(".heart-btn")) {
          openConfigSheet(p);
          return;
        }
        previewPin(p.latitude, p.longitude, p.radiusMeters || state.defaults.radius, true);
        openConfigSheet(p);
      });
      wrap.appendChild(row);
    });
  }

  document.querySelectorAll(".filter-chip").forEach((b) => {
    b.addEventListener("click", () => {
      document.querySelectorAll(".filter-chip").forEach((x) => x.classList.remove("active"));
      b.classList.add("active");
      state.filter = b.dataset.filter;
      renderStopsTab();
    });
  });

  function renderStopsTab() {
    const wrap = $("stops-list");
    const items = state.stops.filter((s) => state.filter === "armed" ? s.isArmed : state.filter === "paused" ? !s.isArmed : true);
    if (!items.length) {
      wrap.innerHTML = `<div class="stop-card"><p class="muted">No ${state.filter === "all" ? "" : state.filter + " "}stops yet. Tap “+ Add Stop” to search a place.</p></div>`;
      return;
    }
    wrap.innerHTML = "";
    items.forEach((s) => {
      const card = document.createElement("div");
      card.className = `stop-card${s.isArmed ? " armed" : ""}`;
      card.innerHTML = `
        <div class="stop-card-top">
          <div>
            <h3>${escapeHtml(s.name)}</h3>
            <p>${escapeHtml(s.address || "Saved stop")}</p>
          </div>
          <label class="switch">
            <input type="checkbox" ${s.isArmed ? "checked" : ""} />
            <span class="slider"></span>
          </label>
        </div>
        <div class="stop-tags">
          <span class="stop-tag">${formatDist(s.radiusMeters)} radius</span>
          <span class="stop-tag">${escapeHtml(s.transportMode || "BUS")}</span>
          <span class="stop-tag">${s.audioType === "upload" && s.audioFileName ? escapeHtml(s.audioFileName) : "System chime"}</span>
          <span class="stop-tag live" data-stop-dist="${s.id}">${s.isArmed ? "Armed" : "Paused"}</span>
        </div>
        <div class="stop-actions">
          <a class="btn-outline-sm" target="_blank" rel="noopener" href="https://www.openstreetmap.org/?mlat=${s.latitude}&mlon=${s.longitude}#map=16/${s.latitude}/${s.longitude}">Map</a>
          <button class="btn-outline-sm" data-edit>Edit</button>
          <button class="btn-outline-sm danger" data-del>Delete</button>
        </div>
      `;
      card.querySelector("input[type='checkbox']").addEventListener("change", async (e) => {
        const armed = e.target.checked;
        if (state.token && !s.id.startsWith("local_")) {
          await api(`/api/addresses/${s.id}/arm`, { method: "PATCH", body: JSON.stringify({ isArmed: armed }) });
          await loadStops();
        } else {
          s.isArmed = armed;
          saveJson(LOCAL_STOPS_KEY, state.stops);
        }
        if (armed) { state.triggeredIds.delete(s.id); startMonitoring(); }
        renderAllLists();
        evaluateStops();
      });
      card.querySelector("[data-edit]").addEventListener("click", () => { switchTab("home"); previewPin(s.latitude, s.longitude, s.radiusMeters, true); openConfigSheet(s); });
      card.querySelector("[data-del]").addEventListener("click", () => {
        state.pendingDeleteStop = s;
        $("delete-modal-text").textContent = `Remove "${s.name}" from your saved stops?`;
        $("delete-modal").classList.remove("hidden");
      });
      wrap.appendChild(card);
    });
  }

  $("delete-cancel-btn").addEventListener("click", () => $("delete-modal").classList.add("hidden"));
  $("delete-confirm-btn").addEventListener("click", async () => {
    const s = state.pendingDeleteStop;
    $("delete-modal").classList.add("hidden");
    if (!s) return;
    if (state.token && !s.id.startsWith("local_")) {
      await api(`/api/addresses/${s.id}`, { method: "DELETE" });
      await loadStops();
    } else {
      state.stops = state.stops.filter((x) => x.id !== s.id);
      saveJson(LOCAL_STOPS_KEY, state.stops);
    }
    showToast(`Deleted ${s.name}`);
    renderAllLists();
    evaluateStops();
  });

  // -------------------------------------------------------------------------
  // Java 17 GeoWakeEngine Evaluation
  // -------------------------------------------------------------------------
  async function evaluateStops() {
    const armed = state.stops.filter((s) => s.isArmed);
    if (!armed.length || !state.userLoc) {
      $("active-trip-banner").classList.add("hidden");
      clearRouteLine();
      state.radarMode = "idle";
      return;
    }
    try {
      const res = await api("/api/geo/batch", {
        method: "POST",
        body: JSON.stringify({
          userLat: state.userLoc.lat,
          userLon: state.userLoc.lon,
          accuracyMeters: state.userLoc.accuracy || 25,
          targets: armed.map((a) => ({ id: a.id, targetLat: a.latitude, targetLon: a.longitude, radiusMeters: a.radiusMeters, transportMode: a.transportMode || "BUS" })),
        }),
      });
      const near = (res.results || []).find((r) => r.id === res.nearestId) || res.results?.[0];
      if (!near) return;
      const stop = armed.find((a) => a.id === near.id) || armed[0];
      $("active-trip-banner").classList.remove("hidden");
      $("trip-distance").textContent = formatDist(near.distanceMeters);
      $("trip-eta").textContent = formatEta(near.etaSeconds);
      $("trip-name").textContent = stop.name;
      state.radarMode = near.status === "INSIDE_RADIUS" ? "inside" : near.status === "APPROACHING" ? "approaching" : "far";
      previewPin(stop.latitude, stop.longitude, stop.radiusMeters, false);
      drawRouteLine(state.userLoc.lat, state.userLoc.lon, stop.latitude, stop.longitude);

      (res.results || []).forEach((r) => {
        const tag = document.querySelector(`[data-stop-dist="${r.id}"]`);
        if (tag) tag.textContent = `${formatDist(r.distanceMeters)} away`;
      });

      for (const r of res.results || []) {
        if (r.shouldWake && !state.triggeredIds.has(r.id)) {
          state.triggeredIds.add(r.id);
          const hit = armed.find((a) => a.id === r.id);
          if (hit) {
            triggerAlarm({
              title: `Arriving: ${hit.name}`,
              subtitle: `Within ${formatDist(r.distanceMeters)} of your stop`,
              audioType: hit.audioType,
              audioFileId: hit.audioFileId,
              challengeType: hit.challengeType || "NONE",
              snoozeMinutes: hit.snoozeMinutes || state.defaults.snooze,
            });
            break;
          }
        }
      }
    } catch {}
  }

  // -------------------------------------------------------------------------
  // Alarm Playback, Challenges & Unmistakable STOP
  // -------------------------------------------------------------------------
  function startChime() {
    stopChime();
    try {
      const ctx = new (window.AudioContext || window.webkitAudioContext)();
      state.audioCtx = ctx;
      const beep = () => {
        if (!state.alarmActive) return;
        const o = ctx.createOscillator();
        const g = ctx.createGain();
        o.type = "triangle";
        o.frequency.setValueAtTime(784, ctx.currentTime);
        o.frequency.setValueAtTime(988, ctx.currentTime + 0.16);
        g.gain.setValueAtTime(0.001, ctx.currentTime);
        g.gain.exponentialRampToValueAtTime(0.28, ctx.currentTime + 0.04);
        g.gain.exponentialRampToValueAtTime(0.001, ctx.currentTime + 0.44);
        o.connect(g); g.connect(ctx.destination);
        o.start(); o.stop(ctx.currentTime + 0.48);
      };
      beep();
      state.beepTimer = setInterval(beep, 900);
    } catch {}
  }
  function stopChime() {
    if (state.beepTimer) { clearInterval(state.beepTimer); state.beepTimer = null; }
    if (state.audioCtx) { state.audioCtx.close().catch(() => {}); state.audioCtx = null; }
  }

  function triggerAlarm({ title, subtitle, audioType, audioFileId, challengeType = "NONE", snoozeMinutes = 10 }) {
    stopAlarm();
    state.alarmActive = true;
    $("alarm-title").textContent = title;
    $("alarm-subtitle").textContent = subtitle;
    $("top-stop-title").textContent = title;
    $("top-stop-subtitle").textContent = subtitle;
    $("alarm-snooze-btn").textContent = `Snooze ${snoozeMinutes} min`;

    $("alarm-math-box").classList.toggle("hidden", challengeType !== "MATH");
    $("alarm-shake-box").classList.toggle("hidden", challengeType !== "SHAKE");
    if (challengeType === "MATH") {
      const a = 12 + Math.floor(Math.random() * 25);
      const b = 11 + Math.floor(Math.random() * 25);
      state.mathExpected = a + b;
      $("math-question").textContent = `${a} + ${b} = ?`;
      $("math-answer").value = "";
    }
    if (challengeType === "SHAKE") {
      state.shakeCount = 0;
      $("shake-count").textContent = "0";
      $("shake-fill").style.width = "0%";
    }

    $("alarm-modal").classList.remove("hidden");
    $("top-stop-bar").classList.remove("hidden");

    const player = $("alarm-audio");
    if (audioType === "upload" && audioFileId) {
      player.src = `/api/audio/${audioFileId}`;
      player.play().catch(() => startChime());
    } else {
      startChime();
    }
  }

  function stopAlarm() {
    state.alarmActive = false;
    state.previewPlaying = false;
    stopChime();
    const player = $("alarm-audio");
    player.pause();
    player.currentTime = 0;
    $("alarm-modal").classList.add("hidden");
    $("top-stop-bar").classList.add("hidden");
    $("cfg-preview-sound-btn").textContent = "Preview";
  }

  function snoozeAlarm() {
    const title = $("alarm-title").textContent;
    const mins = state.defaults.snooze || 10;
    stopAlarm();
    showToast(`Snoozed for ${mins} minutes`);
    setTimeout(() => triggerAlarm({ title: `Snooze: ${title}`, subtitle: "Time to get ready!" }), mins * 60000);
  }

  $("alarm-stop-btn").addEventListener("click", () => { stopAlarm(); showToast("Alarm stopped"); });
  $("top-stop-btn").addEventListener("click", () => { stopAlarm(); showToast("Alarm stopped"); });
  $("alarm-snooze-btn").addEventListener("click", snoozeAlarm);
  $("top-snooze-btn").addEventListener("click", snoozeAlarm);

  $("math-verify-btn").addEventListener("click", () => {
    if (Number($("math-answer").value) === state.mathExpected) { stopAlarm(); showToast("Solved — alarm stopped!"); }
    else showToast("Not quite — try again!");
  });
  $("shake-tap-btn").addEventListener("click", () => {
    state.shakeCount++;
    $("shake-count").textContent = String(state.shakeCount);
    $("shake-fill").style.width = `${Math.min(100, (state.shakeCount / 12) * 100)}%`;
    if (state.shakeCount >= 12) { stopAlarm(); showToast("Shake complete — alarm stopped!"); }
  });

  document.querySelectorAll("[data-test-challenge]").forEach((b) => {
    b.addEventListener("click", () => triggerAlarm({
      title: "WakeMe Test Alarm",
      subtitle: "Click STOP ALARM anytime to silence.",
      challengeType: b.dataset.testChallenge,
      snoozeMinutes: state.defaults.snooze,
    }));
  });

  // -------------------------------------------------------------------------
  // SOS, Settings Defaults, Auth & Health
  // -------------------------------------------------------------------------
  $("sos-btn").addEventListener("click", () => $("sos-modal").classList.remove("hidden"));
  $("settings-sos-btn").addEventListener("click", () => $("sos-modal").classList.remove("hidden"));
  $("sos-cancel-btn").addEventListener("click", () => $("sos-modal").classList.add("hidden"));

  $("settings-default-radius").value = String(state.defaults.radius);
  $("settings-default-radius-val").textContent = formatDist(state.defaults.radius);
  $("settings-default-radius").addEventListener("input", () => {
    state.defaults.radius = Number($("settings-default-radius").value);
    $("settings-default-radius-val").textContent = formatDist(state.defaults.radius);
    saveJson(DEFAULTS_KEY, state.defaults);
  });
  document.querySelectorAll("#settings-snooze-chips .opt-chip").forEach((b) => {
    b.classList.toggle("active", Number(b.dataset.snooze) === state.defaults.snooze);
    b.addEventListener("click", () => {
      document.querySelectorAll("#settings-snooze-chips .opt-chip").forEach((x) => x.classList.remove("active"));
      b.classList.add("active");
      state.defaults.snooze = Number(b.dataset.snooze);
      saveJson(DEFAULTS_KEY, state.defaults);
    });
  });

  let authMode = "login";
  function openAuthModal() { $("auth-error").classList.add("hidden"); $("auth-modal").classList.remove("hidden"); }
  $("settings-auth-btn").addEventListener("click", () => {
    if (state.user) signOut();
    else openAuthModal();
  });
  $("auth-close-btn").addEventListener("click", () => $("auth-modal").classList.add("hidden"));
  document.querySelectorAll("[data-auth-mode]").forEach((b) => b.addEventListener("click", () => {
    document.querySelectorAll("[data-auth-mode]").forEach((x) => x.classList.remove("active"));
    b.classList.add("active");
    authMode = b.dataset.authMode;
    $("auth-name-wrap").classList.toggle("hidden", authMode !== "register");
    $("auth-title").textContent = authMode === "register" ? "Create Account" : "Sign In";
    $("auth-submit").textContent = authMode === "register" ? "Create Account" : "Sign In";
  }));

  $("auth-form").addEventListener("submit", async (e) => {
    e.preventDefault();
    $("auth-error").classList.add("hidden");
    const email = $("auth-email").value.trim();
    const password = $("auth-password").value;
    const name = $("auth-name").value.trim();
    try {
      const res = await api(authMode === "register" ? "/api/auth/register" : "/api/auth/login", {
        method: "POST",
        body: JSON.stringify(authMode === "register" ? { name: name || email.split("@")[0], email, password } : { email, password }),
      });
      state.token = res.token;
      state.user = res.user;
      localStorage.setItem(TOKEN_KEY, state.token);
      $("auth-modal").classList.add("hidden");
      updateAuthUi();
      await Promise.all([loadStops(), loadAudioFiles()]);
      showToast(`Welcome, ${state.user.name}!`);
    } catch (err) {
      $("auth-error").textContent = err.message;
      $("auth-error").classList.remove("hidden");
    }
  });

  function signOut() {
    state.token = "";
    state.user = null;
    localStorage.removeItem(TOKEN_KEY);
    state.stops = loadJson(LOCAL_STOPS_KEY, []);
    updateAuthUi();
    renderAllLists();
    showToast("Signed out");
  }
  function updateAuthUi() {
    const topBtn = $("top-auth-btn");
    if (state.user) {
      $("settings-user-title").textContent = state.user.name;
      $("settings-user-sub").textContent = `${state.user.email} · Synced to MongoDB Atlas`;
      $("settings-auth-btn").textContent = "Sign Out";
      if (topBtn) topBtn.textContent = state.user.name.split(" ")[0];
    } else {
      $("settings-user-title").textContent = "Sign in to sync stops";
      $("settings-user-sub").textContent = "Save your login & addresses in MongoDB Atlas";
      $("settings-auth-btn").textContent = "Sign In";
      if (topBtn) topBtn.textContent = "Sign In";
    }
    renderAllLists();
  }

  async function loadStops() {
    if (!state.token) { state.stops = loadJson(LOCAL_STOPS_KEY, []); renderAllLists(); return; }
    const res = await api("/api/addresses");
    state.stops = res.addresses || [];
    renderAllLists();
  }
  async function loadAudioFiles() {
    if (!state.token) return;
    try {
      const res = await api("/api/audio");
      state.audioFiles = res.files || [];
      const sel = $("cfg-audio-select");
      sel.innerHTML = `<option value="">Select uploaded audio…</option>`;
      state.audioFiles.forEach((f) => {
        const o = document.createElement("option");
        o.value = f.id;
        o.textContent = f.originalName;
        sel.appendChild(o);
      });
    } catch {}
  }

  async function checkHealth() {
    try {
      const h = await api("/api/health");
      const mOk = Boolean(h.mongodb?.connected);
      const jOk = Boolean(h.javaGeoEngine?.connected);
      $("stat-mongo").textContent = mOk ? "Connected" : "Offline";
      $("stat-mongo").className = mOk ? "stat-ok" : "stat-err";
      $("stat-java").textContent = jOk ? "Java 17 Live" : "Python Geo";
      $("stat-java").className = jOk ? "stat-ok" : "stat-warn";
      $("status-dot").classList.toggle("ok", mOk);
    } catch {
      $("stat-mongo").textContent = "Offline";
      $("stat-mongo").className = "stat-err";
    }
  }

  // Boot
  initMap();
  initThreeBadge("mini-radar-canvas", 28);
  initThreeBadge("trip-radar-canvas", 44);
  locateMyGps(true);
  checkHealth();
  setInterval(checkHealth, 20000);

  if (state.token) {
    api("/api/auth/me").then((res) => {
      state.user = res.user;
      updateAuthUi();
      return Promise.all([loadStops(), loadAudioFiles()]);
    }).catch(() => signOut());
  } else {
    state.stops = loadJson(LOCAL_STOPS_KEY, []);
    updateAuthUi();
    renderAllLists();
    // Show Sign In prompt once on first visit so users know where MongoDB accounts & saved stops live.
    if (!sessionStorage.getItem("wakeme_prompted_auth")) {
      sessionStorage.setItem("wakeme_prompted_auth", "1");
      setTimeout(() => openAuthModal(), 400);
    }
  }
})();
