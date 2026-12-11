# Building the RUSH Android APK

## Prerequisites
- **Android Studio** (Ladybug / Koala or newer) or **Gradle 8.7+**
- **JDK 17**
- **Android SDK Platform 35** (`compileSdk = 35`, `minSdk = 26`)

## Option 1: Build via Android Studio
1. Extract `RUSH-Android.zip` and open the `RUSH-Android` folder in Android Studio.
2. Let Gradle sync and download dependencies (`libs.versions.toml`).
3. Select **Build → Build Bundle(s) / APK(s) → Build APK(s)**.
4. Locate the generated APK at `app/build/outputs/apk/debug/app-debug.apk`.

## Option 2: Build via Command Line / GitHub Actions
If you have Gradle 8.7 installed locally:
```bash
gradle testDebugUnitTest
gradle assembleDebug
```
Or push this repository to GitHub: `.github/workflows/android.yml` is already configured to run unit tests, build `app-debug.apk`, and upload it as a downloadable GitHub Actions build artifact automatically.
