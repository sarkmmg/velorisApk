# TeslaKey Companion (Android — Kotlin / Jetpack Compose / Material 3)

Native Android companion app for Tesla vehicles (`minSdk 26`, `targetSdk 35`), featuring:

1. **WebShell (`ui/screens/WebShellScreen.kt`)**: Fullscreen WebView for `https://teslamedia.onrender.com` with JavaScript, DOM storage, Camera + Microphone pass-through, file chooser, back navigation, pull-to-refresh, and `ACTION_SEND` share intent (`https://teslamedia.onrender.com/?title=..&text=..&url=..`).
2. **Vehicle BLE (`ble/`)**:
   - VIN → BLE local name (`"S" + first 8 bytes of SHA1(VIN) in hex + "C"`)
   - GATT service `00000211-b2d1-43f0-9b88-960cebf8b91e`, write `00000212-...`, indicate/read `00000213-...`
   - 2-byte big-endian length framing & MTU fragmentation (`TeslaBleFrameCodec`)
   - Complete `.proto` schemas (`universal_message.proto`, `vcsec.proto`, `signatures.proto`, `keys.proto`, `errors.proto`)
   - ECDH P-256 session handshake (`SessionInfoRequest` / `SessionInfo`) + TLV metadata serialization + HMAC-SHA256 command authentication (`TeslaSessionCrypto`)
   - EC P-256 key pair in Android Keystore (StrongBox when supported) + `WhitelistOperation` enrollment flow
   - Biometric / device-credential prompt before Unlock, Trunk, and Frunk commands
   - `connectedDevice` foreground service (`TeslaBleForegroundService`)
3. **Telemetry & Server API (`telemetry/`)**:
   - All backend/Firebase communication routes exclusively through `https://teslamedia.onrender.com/api/...` using `Authorization: Bearer <Google OAuth access token>`
   - Verifies session via `GET /api/me/hello` and fetches vehicle telemetry via `GET /api/tesla/data` (Teslemetry token & Firebase RTDB service-account writes live strictly server-side; the mobile app never connects directly to Firebase)
4. **Security (`data/SecurePrefsRepository.kt`)**:
   - Syncs the Google OAuth access token from `teslamedia_google_auth_v1` (origin-locked to `https://teslamedia.onrender.com`) into `EncryptedSharedPreferences`
   - Never stores Teslemetry tokens locally, never logs secrets, and wipes Keystore key, encrypted preferences, and WebView storage/cookies on Sign Out

## Option A: Build & Test in Android Studio

1. Open `android-project/` in **Android Studio Ladybug (2024.2+)** or newer with JDK 17.
2. Wait for Gradle Sync (`gradle/wrapper/gradle-wrapper.properties` configures Gradle 8.10.2).
3. Run unit tests:
   ```bash
   gradle testDebugUnitTest
   ```
4. Connect an Android phone (USB Debugging enabled) and press **Run**, or build an APK via **Build → Build Bundle(s) / APK(s) → Build APK(s)**.

## Option B: Automatic APK Build via GitHub Actions (No Android Studio Required)

1. Push the contents of `android-project/` to a GitHub repository.
2. `.github/workflows/android-build.yml` runs automatically on push (or manually via the **Actions** tab → **Run workflow**).
3. It runs `gradle testDebugUnitTest assembleDebug` and uploads `TeslaKeyCompanion-debug-apk` (`app-debug.apk`) under **Artifacts**, ready to download and install on Android.

## App Setup, Google Cloud OAuth & Release Signing

- **Google Cloud Android OAuth Client (Required for Native Sign-In)**:
  - Google OAuth blocks embedded WebViews, so the app uses native Google Identity `AuthorizationClient` and injects `{accessToken, expiresAt, user}` into `localStorage` (`teslamedia_google_auth_v1`).
  - In Google Cloud Console → **APIs & Services → Credentials**, create an **Android** OAuth 2.0 Client ID alongside your Web Client ID:
    - Package name: `com.teslakey.companion`
    - Debug SHA-1: run `./gradlew signingReport` (or `keytool -list -v -keystore ~/.android/debug.keystore`) and paste the SHA-1 fingerprint.
    - Release SHA-1: add your upload/release keystore SHA-1 before publishing.
- **Deep Links & App Links**:
  - Handles `teslamedia://*` custom links and `https://teslamedia.onrender.com/*` links.
  - For verified HTTPS App Links without browser chooser prompts, host `/.well-known/assetlinks.json` on `https://teslamedia.onrender.com` with `com.teslakey.companion` and your signing certificate SHA-256 fingerprint.
- **Push Notifications (FCM)**:
  - `TeslaMediaMessagingService` displays incoming notifications and leaves a `TODO` for `POST /api/me/push-token` once the server endpoint is added. Add `google-services.json` + the Google Services plugin when enabling FCM registration.
- **Release Signing (Play Store AAB)**:
  - In Android Studio: **Build → Generate Signed Bundle / APK → Android App Bundle**, create/select your `.jks` keystore, and store the keystore + passwords securely offline.
- **Vehicle & BLE Notes**:
  - Enter your 17-character Vehicle VIN on the **Key** tab (or **Settings**) to compute the Tesla BLE local name.
  - Disable Android battery optimization for TeslaKey Companion if using background BLE / passive phone-key mode.
  - Note on Android Keystore ECDH: `KeyAgreement("ECDH", "AndroidKeyStore")` requires Android 12 (API 31+); Android 8–11 devices support WebShell, server telemetry, and Keystore signing, while BLE ECDH handshake requires API 31+.
