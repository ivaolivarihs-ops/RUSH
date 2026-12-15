# Building the RUSH Android APK

## Prerequisites
- **Android Studio** (Koala / Ladybug or newer) or **Gradle 8.7+**
- **JDK 17** (Temurin / OpenJDK 17)
- **Android SDK Platform 35** (`compileSdk = 35`, `minSdk = 26`, `targetSdk = 35`)

## Option 1: Build via Android Studio
1. Extract the project ZIP and open the root folder containing `settings.gradle.kts` and `app/` in Android Studio.
2. Allow Gradle to sync and resolve dependencies from `gradle/libs.versions.toml` and `app/build.gradle.kts`.
3. Select **Build → Build Bundle(s) / APK(s) → Build APK(s)**.
4. Locate the debug APK at `app/build/outputs/apk/debug/app-debug.apk`.

## Option 2: Build via Command Line
Because `gradlew`, `gradlew.bat`, and `gradle/wrapper/gradle-wrapper.jar` are not bundled in this repository (only `gradle/wrapper/gradle-wrapper.properties` and `gradle/libs.versions.toml` are included), run a locally installed **Gradle 8.7+** distribution with **JDK 17** and **Android SDK 35** configured:
```bash
gradle testDebugUnitTest --no-daemon --console=plain
gradle assembleDebug --no-daemon --console=plain
```

## CI / GitHub Actions Status
**GitHub Actions CI is not currently configured** in this repository (there is no `.github/workflows/` directory or workflow configuration file). All builds and unit tests must be executed locally via Android Studio or the command line until a CI workflow is added.
