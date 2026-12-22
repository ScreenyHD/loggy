# Contributing to Loggy

Thank you for your interest in contributing to **Loggy**!

## Getting Started

1. Fork the repository at [https://github.com/ScreenyHD/loggy](https://github.com/ScreenyHD/loggy).
2. Create a feature or fix branch from `main`:
   ```bash
   git checkout -b fix/your-short-description
   ```
3. Copy `local.properties.example` to `local.properties` and set `sdk.dir` to your local Android SDK location.
   *(Never commit `local.properties`, `keystore.properties`, keystores, or machine-specific paths.)*
4. Verify your build locally:
   ```bash
   ./gradlew assembleDebug
   ./gradlew testDebugUnitTest
   ```

## Hardware & Camera2 / OpenGL Guidelines

Camera2 and OpenGL ES 3.0 behavior varies significantly across OEM HALs (Pixel, Samsung, Qualcomm, Mali, etc.). Before changing anything in `camera/`, `pipeline/`, or `AndroidManifest.xml`, please review [`.agent/workflows/project_knowledge.md`](.agent/workflows/project_knowledge.md).

Key rules to keep in mind:
- **Manifest features:** Keep `android.hardware.camera.manual_sensor` set to `android:required="false"`. Always query capabilities dynamically at runtime via `CameraCharacteristics`.
- **10-bit HLG10 safety:** Never force `DynamicRangeProfiles.HLG10` unconditionally or send unverified frame rates (> 30 fps) to a 10-bit session without checking hardware support via `isSessionConfigurationSupported`.
- **GL render loop:** Keep `GLSurfaceView.RENDERMODE_CONTINUOUSLY` and gate encoder `eglSwapBuffers` calls on newly arrived camera frames (`hasNewCameraFrame`).
- **Aspect ratios:** Never distort `SCALER_CROP_REGION` to non-standard cinema ratios against a 16:9/4:3 hardware stream buffer; perform cropping via the OpenGL matrix in `LogGLRenderer`.
- **Zero-allocation render loops:** Avoid allocating objects inside `LogGLRenderer.onDrawFrame()` or live audio/histogram callbacks.
- **No network or tracking dependencies:** Loggy is strictly offline-first. Do not add `INTERNET` permission, cloud SDKs, or analytics libraries.

## Code Style & Conventions

- Follow idiomatic Kotlin and Jetpack Compose conventions used across the codebase (`StateFlow` in `MainScreenViewModel`, Material 3 theming via `com.example.loggy.theme`).
- Keep changes focused and minimal — avoid unrelated formatting churn or refactoring.
- Keep `SettingsScreen` and camera UI overlays readable in landscape orientation across different screen sizes and display cutouts.

## Testing

- **Unit tests:** Run `./gradlew testDebugUnitTest` for changes touching state/data/ViewModel logic.
- **Device testing:** Because emulators do not accurately represent Camera2 HALs, 10-bit HLG10 streams, thermal APIs, or GPU shader performance, please test camera/OpenGL/encoder/audio changes on a physical **Android 13+ (API 33+)** device and list the device model and Android version in your PR.

## Pull Request Process

1. Ensure `./gradlew assembleDebug` succeeds cleanly without requiring a private `keystore.properties`.
2. Fill out the PR template checklist (build verified, no secrets or local paths, real-device testing details when applicable).
3. Keep PR descriptions concise and include before/after screenshots or short clips for UI or visual pipeline changes.
4. Maintainers review PRs on a best-effort basis via GitHub.

## Code of Conduct

By participating in this project, you agree to abide by the [Code of Conduct](CODE_OF_CONDUCT.md).
