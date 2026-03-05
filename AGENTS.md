# Android Hello World App

## Build Commands
```bash
export ANDROID_HOME=/usr/lib/android-sdk
./gradlew assembleDebug    # Debug build
./gradlew assembleRelease  # Release build
./gradlew --no-daemon ...   # Use --no-daemon if daemon hangs
```

## APK Output
- Debug: `app/build/outputs/apk/debug/app-debug.apk`

## Android SDK
- Location: `/usr/lib/android-sdk`
- Use `sdkmanager` to install additional components

## Project Structure
- `app/src/main/java/com/example/helloworld/` - Java source
- `app/src/main/AndroidManifest.xml` - App manifest
- `app/build.gradle` - App build config
- `build.gradle` - Root build config
