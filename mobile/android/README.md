# LabMate Android

Native Android client for **LabMate** built with **Kotlin**, **Jetpack Compose (Material 3)**, **Room**, **CameraX**, **Vosk offline speech**, and a **C++ NDK security core** (`app/src/main/cpp`).

> **Note:** No Firebase or `google-services.json` is required. Google Drive sync uses standard OAuth 2.0 via Custom Tabs (`androidx.browser`) and pure REST (`OkHttp`).

## Prerequisites

- **Android Studio** (Ladybug or newer) or Command-Line Tools
- **JDK 17**
- **Android SDK 34** (`minSdk 26`, `targetSdk 34`)
- **Android NDK** & **CMake 3.22.1** (installed via SDK Manager)

## Local Configuration (Excluded Secrets)

1. Copy `local.properties.example` to `local.properties`:
   ```bash
   cp local.properties.example local.properties
   ```
2. Set `sdk.dir` to your local Android SDK path (Android Studio populates this automatically).
3. *(Optional, for Google Drive Sync)* Create an **Android OAuth 2.0 Client ID** in Google Cloud Console:
   - Package name: `com.labmate.app`
   - SHA-1 certificate fingerprint: run `./gradlew signingReport`
   - Enable **Google Drive API** in your GCP project.
   - Paste your Client ID into `local.properties` under `labmate.oauth.clientId=...`.
4. *(Optional, for Release Signing)* Generate a keystore and copy `keystore.properties.example` to `keystore.properties`:
   ```bash
   keytool -genkey -v -keystore labmate-release.jks -alias labmate \
     -keyalg RSA -keysize 4096 -validity 10000
   cp keystore.properties.example keystore.properties
   ```

## Build & Test

```bash
# Run unit tests
./gradlew testDebugUnitTest

# Build debug APK
./gradlew assembleDebug

# Build release APK
./gradlew assembleRelease
```

## License

Licensed under the **PolyForm Noncommercial License 1.0.0** — see the root [`LICENSE`](../../LICENSE) file.
