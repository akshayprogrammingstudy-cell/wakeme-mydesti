# Product and logic review

## Purpose

WakeMe is a native Android destination wake-up app. A commuter saves a place and a wake radius, arms it, and receives an audible alert when the device enters that radius. The app focuses on destinations. There is no regular time-alarm creation screen.

## Experience

- Destinations opens with monitoring status, armed and paused counts, and an Add destination action.
- All, Armed and Paused filters help manage saved stops. Each stop can be edited, paused or deleted after confirmation.
- The editor accepts an address or landmark, device geocoder suggestions, current GPS, or coordinates. Type suggestions use words in the entered text and require a tap to accept.
- View selected coordinates in an installed map app using the map button. This uses an Android map link and requires no app-owned map API key. Device geocoding availability varies.
- Transport choices include walking, cycling, car, bus and train or metro. Suggested radii are optional starting points. Users can adjust the radius for their route.
- Day mode is the default for new installations. The saved setting can switch to night mode.
- SOS opens the phone dialer after confirmation. It does not call automatically or share a location.
- Sound choices include system sounds and audio files selected from device storage. The Spotify button opens Spotify separately. Spotify playback is not an alarm source.

## Arrival behavior

The foreground location service chooses polling intervals based on the armed transport modes and precision setting. It ignores fixes older than 60 seconds and requires reported accuracy no greater than the selected radius. Distance is calculated along the Earth's surface using the haversine formula. Entering the radius triggers a wake alert and pauses that destination. A conditional database update prevents the same armed destination from triggering twice. Location evaluations are serialized.

The radius is a straight-line distance, not road distance or an estimated arrival time. GPS can drift or be unavailable indoors. A larger radius may help on fast trips but can wake the user early. A small radius or approximate-only permission can delay or prevent an alert. Test the chosen stop and radius on the actual route.

Snooze schedules a later alert. It does not re-arm the destination. Alert sounds, vibration, fade-in and optional math or shake dismissal are configured per stop. A notification cannot bypass a selected dismissal challenge.

## Reliability and limits

Android permissions, notification settings, full-screen intent access, battery restrictions and device-specific background behavior affect alerts. Grant location and notifications, enable device location, and review background access in Settings. Test with the screen locked before relying on the app. GPS monitoring uses battery. Network geocoding may require a connection and varies by device.

Spotify requires written approval for alarm functionality under its developer policy. Device audio must be a readable audio file. Spotify offline downloads are not ordinary selectable audio files. See https://developer.spotify.com/policy

An embedded Google map or Google Places autocomplete would require the corresponding Google Maps Platform setup, an API key and billing configuration. This project uses Android's geocoder and external map links. See https://developers.google.com/maps/documentation/android-sdk/get-api-key

## Verification

Build the app from the project root with JDK 17 and Android SDK 35 configured.

    ./gradlew assembleDebug

The debug APK is created under app/build/outputs/apk/debug. Before relying on GPS alerts, verify location permissions, background monitoring, arrival radius, snooze, challenge dismissal, custom audio, and day and night themes on an Android device.
