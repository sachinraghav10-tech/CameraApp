# Front Bypass Camera (Android 13 / ColorOS 13 / Realme UI 4.0)

Front-camera-only Android app in Kotlin + Jetpack Compose + CameraX (with Camera2 fallback and offline ML Kit UPI QR scanner for GPay).

## Build APK in 2 Minutes (GitHub Actions — No Android Studio Needed)
1. Unzip this folder and push it to a GitHub repository.
2. Open the **Actions** tab and run **Build Debug APK**.
3. Download the `FrontBypassCamera-debug-apk` artifact containing `app-debug.apk`.
4. Transfer to your ColorOS 13 / Realme UI 4.0 phone and install (allow **Install unknown apps** when prompted).

## Build Locally in Android Studio
1. Open the unzipped folder in Android Studio.
2. Wait for Gradle Sync, then click **Build → Build App Bundle(s) / APK(s) → Build APK(s)**.
3. Output: `app/build/outputs/apk/debug/app-debug.apk`.

## Low Battery & Zero Background Running
- Zero `ForegroundService`, zero `WorkManager`, and zero background camera/audio polling.
- `CameraScreen` unbinds CameraX / closes Camera2 immediately on `ON_PAUSE` and `ON_STOP`.
- `ScanSoundHelper.kt` creates one-shot `AudioTrack` chimes routed to the built-in phone speaker (`TYPE_BUILTIN_SPEAKER`) for UPI QR and document scans, then releases them immediately (plus `release()` in `ON_PAUSE`).

## How to Test a Broken Rear Camera
- **Emulator**: Device Manager → Edit AVD → Advanced Settings → set **Back** camera to `None`, **Front** to `Emulated`.
- **Physical Phone Simulation**: Set `CameraBypassHelper.debugSimulateBrokenRearCamera = true` or `debugForceCamera2Fallback = true`.
- **ColorOS 13 Privacy Tile**: Pull down Quick Settings → toggle **Camera access** OFF to verify the non-crashing diagnostic screen and Retry recovery.
- **ADB Logs**: `adb logcat -s CameraBypassHelper:I FrontCameraVM:I Camera2Fallback:I`