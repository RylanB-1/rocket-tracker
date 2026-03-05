# Hello World Android App

A minimal Android application that displays "Hello World!" on launch.

## Requirements

- Java 17
- Android SDK (API 34)
- Gradle 8.2

## Setup

1. Set Android SDK path:
   ```bash
   export ANDROID_HOME=/usr/lib/android-sdk
   ```

2. Accept licenses (if needed):
   ```bash
   yes | $ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager --licenses
   ```

## Build

Debug APK:
```bash
./gradlew assembleDebug
```

Release APK:
```bash
./gradlew assembleRelease
```

APK will be at `app/build/outputs/apk/debug/app-debug.apk`

## Install on Device

```bash
adb install app/build/outputs/apk/debug/app-debug.apk
```

## Project Structure

```
app/
├── src/main/
│   ├── java/com/example/helloworld/
│   │   └── MainActivity.java
│   ├── AndroidManifest.xml
│   └── res/ (optional)
└── build.gradle
build.gradle
settings.gradle
gradlew
```
