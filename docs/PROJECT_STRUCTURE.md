# Project structure

```text
wakeme-main/
├── app/                     Android application module
│   ├── build.gradle.kts     App build configuration
│   ├── proguard-rules.pro   Release shrinker rules
│   └── src/
│       ├── main/            App code, resources and manifest
│       └── test/            Unit tests
├── docs/                    Product notes and behavior review
├── gradle/                  Dependency versions and Gradle wrapper settings
├── release/                 Shareable source archive
├── build.gradle.kts         Root build configuration
├── gradle.properties        Gradle options
├── gradlew, gradlew.bat     Gradle launchers
├── settings.gradle.kts      Project and module list
└── README.md                Quick start
```

The nested Kotlin folders inside `app/src/main/java/com/wakeme/app` follow the app's package structure. Android and Gradle expect the project and module build files at these locations, so they stay in place.
