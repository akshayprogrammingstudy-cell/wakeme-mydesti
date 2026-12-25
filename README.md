# WakeMe at Your Destination

WakeMe is a native Android app that wakes commuters near a saved destination. It supports GPS-based stops, an interactive embedded OpenStreetMap picker with live wake-radius preview, place search (device geocoder with OpenStreetMap Nominatim fallback), custom audio, transport-aware suggestions, optional dismissal challenges, SOS dialer access, and day and night modes.

## Download & Install (APK)

- **[Download WakeMe-debug.apk (v1.1.0 — Fixed Stop Alarm + GPS + Suggestions)](https://github.com/akshayprogrammingstudy-cell/wakeme-mydesti/releases/download/v1.1.0/WakeMe-debug.apk)**
- [View Release v1.1.0 on GitHub](https://github.com/akshayprogrammingstudy-cell/wakeme-mydesti/releases/tag/v1.1.0)

Open the downloaded APK on your Android device (Android 8.0+), and allow installing from unknown sources if prompted.

## WakeMe v2 (Python + Java 17 + Three.js + MongoDB Atlas)

See [wakeme-v2/README.md](wakeme-v2/README.md) for the full-stack 3D destination radar web app with MongoDB Atlas authentication & saved addresses, Photon/Nominatim autocomplete, Java 17 GeoWakeEngine, uploaded alarm audio, and Spotify track helper.

## Build

Install JDK 17 and Android SDK 35, then run from the project root:

    .\gradlew.bat assembleDebug testDebugUnitTest

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

## Product behavior

Read [the product review](docs/PRODUCT_REVIEW.md) for the user journey, arrival logic, limitations, and device testing checklist. See [the project structure](docs/PROJECT_STRUCTURE.md) for a folder guide.
