# WakeMe at Your Destination

WakeMe is a native Android app that wakes commuters near a saved destination. It supports GPS-based stops, an interactive embedded OpenStreetMap picker with live wake-radius preview, place search (device geocoder with OpenStreetMap Nominatim fallback), custom audio, transport-aware suggestions, optional dismissal challenges, SOS dialer access, and day and night modes.

## Download & Install (APK)

Download `WakeMe-debug.apk` from the **Releases** section of this repository (or build it locally below), open it on your Android device (Android 8.0+), and allow installing from unknown sources if prompted.

## Build

Install JDK 17 and Android SDK 35, then run from the project root:

    .\gradlew.bat assembleDebug testDebugUnitTest

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

## Product behavior

Read [the product review](docs/PRODUCT_REVIEW.md) for the user journey, arrival logic, limitations, and device testing checklist. See [the project structure](docs/PROJECT_STRUCTURE.md) for a folder guide.
