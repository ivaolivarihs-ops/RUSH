# Building the RUSH Android APK

## Prerequisites
- **Android Studio** (Koala / Ladybug or newer) or **Gradle 8.7+**
- **JDK 17** (Temurin / OpenJDK 17)
- **Android SDK Platform 35** (`compileSdk = 35`, `minSdk = 26`, `targetSdk = 35`)

## Option 1: Build via Android Studio
1. Extract the project ZIP and open the root `RUSH` folder (the directory containing `settings.gradle.kts` and `app/`) in Android Studio.
2. Allow Gradle to sync and resolve dependencies from `gradle/libs.versions.toml` and `app/build.gradle.kts`.
3. Select **Build → Build Bundle(s) / APK(s) → Build APK(s)**.
4. Locate the signed debug APK at `app/build/outputs/apk/debug/app-debug.apk`.

## Option 2: Build via Command Line
If Gradle 8.7 and Android SDK 35 are configured locally:
```bash
gradle testDebugUnitTest --no-daemon --console=plain
gradle assembleDebug --no-daemon --console=plain
```

## Option 3: Automated Build & Test via GitHub Actions
Push the consolidated repository to the `main` or `master` branch (or trigger `workflow_dispatch`). `.github/workflows/android.yml` executes:
1. `gradle assembleDebug --no-daemon --console=plain`
2. `gradle testDebugUnitTest --no-daemon --console=plain`
3. Uploads `app/build/outputs/apk/debug/app-debug.apk` as the `RUSH-debug-apk` build artifact.
