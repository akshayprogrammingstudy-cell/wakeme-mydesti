# WakeMe v2 — Python + Java 17 + Three.js + MongoDB Atlas

A full-stack destination wake-up radar and alarm dashboard featuring:

- **Three.js 3D Destination Radar & Ambient UI** + interactive **OpenStreetMap (Leaflet)** pin & wake-radius map
- **Live Autocomplete Place Search** backed by Photon (Komoot) with OpenStreetMap Nominatim fallback (plus click-to-pin reverse geocoding)
- **Saved Addresses Library** (stored per logged-in account in **MongoDB Atlas** — replaces noisy destination-type chips)
- **Java 17 `GeoWakeEngine`** microservice (`:8085`) for high-precision Haversine distance, bearing, ETA, and polling recommendations
- **Python FastAPI** backend (`:8000`) for MongoDB Atlas auth/storage, geocoding proxy, folder audio uploads, Spotify track search helper, and serving the frontend
- **Music & Clear Stop Controls**: upload MP3/WAV/OGG/M4A files from a folder to auto-play on arrival, save Spotify song names/links (note: Spotify policy restricts silent background alarm auto-play), built-in Web Audio chime fallback, and unmistakable **STOP ALARM** buttons (modal + persistent top bar + checker bar)

## Setup

1. Install Python dependencies:
   ```powershell
   cd wakeme-v2\backend
   pip install -r requirements.txt
   ```
2. Configure `wakeme-v2\backend\.env` (copy from `.env.example` — `.env` is gitignored so your MongoDB credentials are never committed to GitHub):
   ```env
   MONGODB_URI=mongodb+srv://<username>:<password>@<cluster>.mongodb.net/
   DB_NAME=wakeme
   JWT_SECRET=<long-random-secret>
   JAVA_GEO_ENGINE_URL=http://127.0.0.1:8085
   PORT=8000
   ```
3. Run both Java 17 + Python together:
   ```powershell
   .\wakeme-v2\start-wakeme.bat
   ```
4. Open **http://localhost:8000** in your browser.
