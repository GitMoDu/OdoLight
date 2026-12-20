# HomeLight Android App

Companion Android application for **HomeLight** smart lamps — manage your lamps, capture optical odometry records via the phone camera, and optionally sync lamp profiles, icons, and odometry history to Google Drive or Microsoft OneDrive.

## Features

- **Lamp Fleet & Capture-Driven Discovery (`LampsHomeFragment`, `LampDetailFragment`, `NewLampDiscoveredDialogFragment`)**
  - Ships with a single local-only **Demo Lamp** (restorable anytime from Settings) plus a **Simulate Scan** action (in the Optical Scanner HUD, Settings, and empty state) that feeds a wire-exact synthetic optical odometry packet through the full discovery and sync pipeline.
  - Adding real lamps is **capture-driven**: scanning an optical burst with a new `InstallationId` automatically registers the lamp, pops up a *"New lamp found! Want to add a picture for its icon?"* prompt (Camera or Gallery, normalized to 512×512 JPEG), and syncs immediately to cloud.
- **Optical Odometry Scanner (`OpticalReceiverFragment`, `BlobOverlayView`)**
  - Lamp-agnostic, QR-scanner-style 60 fps+ CameraX `PreviewView` + reactive reticle overlay screen that arms immediately on entry.
  - Decodes `Inertia::Components::OpticalOutput` v1 bursts (7-cell Discovery v1 sync/version `1 0 1 0 1 1 0` + 5-cell balanced 4B/5B profile + 100 ms LOW handover, followed by Direct-NRZ DC-balanced 4B/5B payload + `T` termination + `Fletcher16` LE over the opaque HomeLight report payload) in both monochrome (`0x00..0x06`) and RGB color-laned (`0x08..0x0E`) modes at `50,000 µs/cell` (20 Hz).
  - Dispatches record decoding strictly by `recordFormat` (e.g. `0x0101` `HallLamp::Odometry::OpticalRecord` with `Fletcher32` verification), keeps unknown record formats opaque, reacts visually + haptically on valid packet capture, and saves captures to local Room storage.
- **Optional Cloud Sync (`SettingsFragment`, `HomeLightCloudViewModel`)**
  - Built on `AndroidEmbedded` (`com.dogecoding:android-embedded`), syncing to **Google Drive** or **Microsoft OneDrive** with a clean, self-contained layout under `HomeLight/`:
    - `HomeLight/homelight_config.json` — singular non-auth app config with a cloud storage provider breadcrumb and `installationIds` index only.
    - `HomeLight/Lamps/<installationId>.zip` — standalone per-lamp archive bundling `lamp.json` (metadata + odometry captures) and optional `icon.jpg`.
  - Completely optional: all local lamp management and optical odometry capture features work offline without signing into any cloud service.

## Building From Source

Open `Android/HomeLight` in Android Studio (or run `.\gradlew` inside `Android/HomeLight`).

### 1. Local `AndroidEmbedded` Dependency
`settings.gradle.kts` includes `AndroidEmbedded/library` via Gradle composite build (`includeBuild`, defaulting to `C:/Git/AndroidEmbedded/library`). To point to a different local checkout, set `android.embedded.dir` in `Android/HomeLight/local.properties`:

```properties
android.embedded.dir=/path/to/AndroidEmbedded/library
```

### 2. Optional Cloud Sync Credentials (Not Committed)

Because HomeLight is an open-source Arduino library, **private Google Cloud and Microsoft Entra (Azure AD) OAuth credentials are intentionally excluded from git** (see `Android/HomeLight/.gitignore`).

- **Without these files:** The app compiles and runs normally, all local lamp & optical odometry features work, and Settings displays an in-app reminder indicating which cloud credential files are missing.
- **To enable cloud sync in your own build:** Copy the starter templates from [`config-templates/`](config-templates/) and fill in your own OAuth client credentials:

#### Google Drive
1. Create a Google Cloud project, enable the **Google Drive API**, configure the **OAuth consent screen** (add your account under **Test users** while in Testing), and create **both** OAuth 2.0 clients in that same project:
   - A **Web application** OAuth 2.0 Client ID (required by Android Credential Manager).
   - An **Android** OAuth 2.0 Client ID for package `com.dogecoding.homelight` with your debug/release keystore **SHA-1** fingerprint.
2. Copy `config-templates/google-services.json.example` to:
   ```text
   app/src/main/assets/google-services.json
   ```
   and replace `YOUR_GOOGLE_WEB_CLIENT_ID.apps.googleusercontent.com` with your **Web** Client ID:
   ```json
   {
     "web": {
       "client_id": "1234567890-xxxx.apps.googleusercontent.com"
     }
   }
   ```
   > **Common pitfall:** Do **not** paste the downloaded Android (`"installed"`) client JSON into `assets/google-services.json`. The Android OAuth client only needs to exist in Google Cloud Console (matched automatically via package + SHA-1); Credential Manager strictly requires the **Web** Client ID under `"web"`.

#### Microsoft OneDrive
1. In **Microsoft Entra ID** (Azure Portal → *Microsoft Entra ID* → *App registrations* → *New registration*), register an app with:
   - Supported account types: **Accounts in any organizational directory and personal Microsoft accounts** (`common` tenant).
   - **API permissions**: Microsoft Graph → Delegated → `Files.ReadWrite` (and `User.Read`).
   - **Authentication → Add a platform → Android**: Package `com.dogecoding.homelight` and your Base64 keystore signature hash:
     ```bash
     keytool -exportcert -alias androiddebugkey -keystore ~/.android/debug.keystore | openssl sha1 -binary | openssl base64
     ```
2. Copy `config-templates/auth_config_single_account.json.example` to:
   ```text
   app/src/main/res/raw/auth_config_single_account.json
   ```
   and fill in your `client_id` and URL-encoded `redirect_uri`.
   > **Common pitfall:** Azure Portal's copy-paste Android JSON snippet **omits `"account_mode": "SINGLE"`**. Keep `"account_mode": "SINGLE"` in `auth_config_single_account.json`, or MSAL SingleAccount initialization will fail!
3. Add your Base64 signature hash (with leading `/`, **not** URL-encoded) to `Android/HomeLight/local.properties` (see `config-templates/local.properties.example`):
   ```properties
   msal.path=/YOUR_BASE64_SIGNATURE_HASH=
   ```

#### Debugging OAuth Issues
When you open **Settings** (or if any sign-in fails), the app inspects your OAuth config and logs the running APK's exact package name, **SHA-1** (for Google Cloud), **MSAL signature hash**, expected **`msauth://` Redirect URI**, and expected **`local.properties`** line to Logcat under tag `CloudConfigDiag` (and shows selectable troubleshooting details right in Settings).

## Key Extension Points for Firmware Alignment

1. **Optical wire protocol & link checksum**: Implemented bit-for-bit against `Inertia::Components::OpticalOutput` (`OpticalOutputPacket.kt`, `PacketFramer.kt`, verified in `OpticalOutputProtocolTest.kt`), carrying opaque Layer 2 payloads terminated by `T` (`0x1D`) and verified with `Fletcher16` LE.
2. **Physical link & Discovery v1 (`FourBFiveB.kt`, `FourBFiveBDecoder.kt`, `ParallelLaneDecoder.kt`)**: Mandatory global-brightness Discovery v1 (`1 0 1 0 1 1 0` → 5-cell balanced 4B/5B profile nibble for `N in {1, 2, 4, 8, 16, 32, 64}` mono or RGB → 100 ms LOW handover) followed by `S` independent Direct-NRZ DC-balanced 4B/5B streams with no separate clock lane at `50,000 µs/cell` (20 Hz; 3.0 frames/cell at the 60 fps camera target). Evaluates both strip orientations (`0→N-1` and `N-1→0`), rejects invalid groups/descriptors/checksums, enforces the 500 ms data-only idle timeout, and clears partial state back to full discovery on any failure.
3. **Auto blob detection & calibration**: `OpticalStripTracker` locks onto 1D `N`-LED strips with 1D projective correction and visual cutout tracking informed by Discovery v1's region count; `RoiBlobSampler` applies perpendicular/PCB background subtraction and adaptive thresholding.
4. **Additional record format decoders**: Register new `recordFormat` constants in `OpticalRecordFormats` and extend `InstallationOdometryCodec` (`protocol/InstallationOdometryDecoders.kt`). Unknown formats remain opaque by design.
