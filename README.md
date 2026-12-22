<p align="center">
  <img src="docs/assets/loggy_logo.png" alt="Loggy Logo" width="140" />
</p>

<h1 align="center">Loggy</h1>

<p align="center">
  A cinema-grade, offline-first manual camera app for Android built with Jetpack Compose, Camera2, OpenGL ES 3.0, and C++ (NDK).
</p>

<p align="center">
  <a href="LICENSE"><img alt="License: MIT" src="https://img.shields.io/badge/License-MIT-blue.svg" /></a>
  <img alt="Android 13+ (API 33)" src="https://img.shields.io/badge/Android-13%2B%20(API%2033)-green.svg" />
  <img alt="OpenGL ES 3.0" src="https://img.shields.io/badge/OpenGL%20ES-3.0-orange.svg" />
  <img alt="Offline-First" src="https://img.shields.io/badge/Privacy-Offline--First-informational.svg" />
</p>

---

## Overview

Loggy is a landscape-locked Android video camera focused on manual cinematography controls, dynamic 10-bit HLG10 HDR capture with graceful 8-bit SDR fallback, GPU-accelerated Log color profiles, and zero-overhead on-screen monitoring tools.

> **Current Version:** `1.0.9` (`versionCode` `10`, `applicationId`: `com.loggy.camera`)

## Key Features

### Manual Camera2 Controls
- **Dynamic lens enumeration:** Automatically detects available lenses (`U-WIDE`, `WIDE`, `TELE`, `FRONT`) and queries true hardware minimum zoom ratios via `CONTROL_ZOOM_RATIO_RANGE`.
- **Full manual exposure & optics:** Live sliders with parameter locks for **ISO**, **Shutter Speed**, **Focus Distance**, **White Balance**, **Tint**, **Exposure Compensation (EV)**, **Zoom**, and **FPS**.
- **Focus & stabilization:** Tap-to-focus/AE region updates directly on the continuous repeating capture stream, optional Face AF toggle, and stabilization mode selection (`Off`, `Optic`, `Standard`).
- **Dynamic frame rate probing:** Tests candidate frame rates (`24`, `25`, `30`, `48`, `50`, `60`, `90`, `120` fps) per bit depth using `isSessionConfigurationSupported` so unsupported HDR frame rates never crash the camera HAL.

### 10-Bit HLG10 & OpenGL ES 3.0 Shader Pipeline
- **Dynamic 10-bit HDR with 8-bit SDR fallback:** Queries `REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT` at runtime. Capable devices record 10-bit HLG10 (`BT.2020`); devices without 10-bit camera support automatically fall back to a standard 8-bit SDR session.
- **GPU color profiles:** Direct pass-through for **Rec.2020** (10-bit) and **Rec.709** (8-bit), plus GPU-computed flat Log profiles — **S-Log3**, **LOG-C**, and **V-Log**.
- **Linear-space WB & Tint:** Applies Kelvin temperature (`2000K`–`10000K`) and magenta/green Tint (`-30` to `+30`) in linear RGB energy space before Log curves, preserving OEM factory color calibration.
- **Decoupled aspect-ratio cropping:** Supports `16:9`, `4:3`, `2:1`, `2.35:1`, and `2.66:1` aspect ratios via OpenGL matrix center-cropping rather than squeezing the hardware ISP buffer.
- **Focus peaking shader support** integrated into the GLSL fragment pipeline.

### Video & Audio Encoding
- **Hardware video encoding (`VideoEncoderCore`):**
  - **H.265 (HEVC):** `HEVCProfileMain10` (BT.2020 / HLG) with automatic fallback to `HEVCProfileMain` (BT.709 / SDR) when 10-bit encoding is unavailable.
  - **H.264 (AVC):** `AVCProfileHigh` (BT.709 / SDR).
  - **Bitrate presets:** Standard (`30 Mbps`), Broadcast (`50 Mbps`), Cinema (`100 Mbps`), and Max (`150 Mbps`).
- **Audio capture & metering (`AudioEncoderCore`, `AudioPreviewMonitor`):**
  - Hardware-detected input routing (`Internal Mic`, `External USB`, `Bluetooth`) with automatic fallback if a selected device is disconnected.
  - Selectable channel mode (`Mono` / `Stereo`), sample rate (`44.1 kHz`, `48 kHz`, `96 kHz`), and format setting (`AAC` / `PCM`). Current encoding outputs 16-bit PCM captured via `AudioRecord` into AAC-LC via `MediaCodec`.
  - Independent Left/Right perceptual decibel VU metering (`-48 dB` to `0 dB` mapped to `0.0`–`1.0`) with fast-attack, smooth-decay ballistics.
- **Zero-based timestamp synchronization:** Normalizes video presentation timestamps and derives audio PTS from accumulated PCM bytes inside a thread-safe `MuxerWrapper` (`MediaMuxer`).

### Monitoring, Overlays & Ergonomics
- **Live GPU RGB histogram:** Reads a `32x32` center region via `GLES30.glReadPixels` into a preallocated direct `ByteBuffer` every 6 frames (32 bins per R/G/B channel) with no per-frame GC allocation.
- **Composition guides:** Aspect-ratio letterbox/pillarbox mask plus toggleable `3x3` rule of thirds, Golden Ratio, diagonals, center crosshair, and focus target brackets.
- **Gyro horizon level:** Real-time pitch and roll overlay with degree readout.
- **Device telemetry:** Multi-tier thermal status probing (`HardwarePropertiesManager` / sysfs / `PowerManager.currentThermalStatus` plus battery temperature) and available storage readout.
- **AMOLED auto-dim & brightness control:** Optional pure-black overlay over the preview layer after 15 seconds of recording inactivity (instant touch-to-wake) and toggleable `Device Default` / `Increased` (90%) screen brightness that restores system control on exit.
- **Built-in media gallery:** Browse recorded clips directly in-app (`MediaScreen`).

## Privacy & Offline-First

Loggy is completely offline-first and operates locally on your device:

- **No network access:** `AndroidManifest.xml` does **not** request `INTERNET` or `ACCESS_NETWORK_STATE`.
- **No cloud, backend, analytics, or tracking SDKs:** All camera processing, color grading, encoding, and storage happen on-device.

### Declared Permissions
| Permission | Purpose |
| --- | --- |
| `CAMERA` | Camera2 preview and video capture |
| `RECORD_AUDIO` | Microphone capture and live VU metering |
| `VIBRATE` | Haptic feedback for camera controls |
| `READ_MEDIA_VIDEO` | Listing recorded videos in the in-app gallery (Android 13+) |
| `READ_EXTERNAL_STORAGE` *(maxSdkVersion 32)* | Legacy video read compatibility |
| `WRITE_EXTERNAL_STORAGE` *(maxSdkVersion 28)* | Legacy storage compatibility |

### Hardware Feature Declarations
- `android.hardware.camera` (`required="true"`)
- `android.hardware.glEsVersion="0x00030000"` (`required="true"`)
- `android.hardware.camera.autofocus` (`required="false"`)
- `android.hardware.camera.manual_sensor` (`required="false"`) — deliberately optional so devices without OEM vendor permission XML entries are not filtered out; capabilities are verified dynamically at runtime.

## Tech Stack & Architecture

| Component | Version / Technology |
| --- | --- |
| Language | Kotlin `2.3.20` (JVM Toolchain `17`), C++17 (NDK) |
| UI | Jetpack Compose (`BOM 2026.03.01`), Material 3, Navigation 3 (`1.0.1`) |
| Build System | Gradle Wrapper `9.1.0`, Android Gradle Plugin `9.0.1`, CMake `3.22.1` |
| Android SDK | `minSdk 33` (Android 13), `compileSdk 36`, `targetSdk 36` |
| Target ABIs | `arm64-v8a`, `x86_64` |
| Media & Graphics | Camera2 API, OpenGL ES 3.0, `MediaCodec`, `MediaMuxer`, `AudioRecord` |
| Persistence | `SharedPreferences` via `DefaultDataRepository` |
| Async & State | Kotlin Coroutines (`1.10.2`), `StateFlow`, Lifecycle `2.10.0` |

### Project Layout
```text
app/src/main/
├── cpp/                         # CMakeLists.txt & native-lib.cpp (JNI MuxerQueue stub)
├── java/com/example/loggy/
│   ├── camera/                  # LoggyCameraManager (Camera2, lenses, FPS/HDR probing)
│   ├── data/                    # AppSettings, DataRepository, LoggyMediaItem
│   ├── pipeline/                # LogGLRenderer, VideoEncoderCore, AudioEncoderCore,
│   │                            # AudioPreviewMonitor, MuxerWrapper, NativeMuxer,
│   │                            # DeviceThermalManager
│   ├── sensors/                 # GyroSensorManager
│   ├── theme/                   # Color, Theme, Type
│   ├── ui/components/           # CameraPreviewSurface, CineBottomBar, CurvedArcSlider,
│   │                            # GridOverlay, GyroOverlay, LoggyTopBar
│   ├── ui/main/                 # MainScreen, MainScreenViewModel, MediaScreen, SettingsScreen
│   ├── utils/                   # StorageStatsManager
│   ├── MainActivity.kt
│   ├── Navigation.kt
│   └── NavigationKeys.kt
└── res/                         # Adaptive/monochrome vector icons, themes, strings
```

> **Note on native C++ library:** `app/src/main/cpp/native-lib.cpp` currently implements a JNI `MuxerQueue` scaffold linked against `log`, `android`, and `mediandk`, while production muxing is handled by `MuxerWrapper` (`MediaMuxer`) in Kotlin.

## Requirements & Building Locally

### Prerequisites
- **Android Studio** with support for AGP `9.0.1` and Android SDK `36`
- **JDK 17** (configured via `jvmToolchain(17)`)
- **Android NDK** and **CMake 3.22.1+** (for compiling `native-lib.cpp`)
- A physical **Android 13+ (API 33+)** device with OpenGL ES 3.0 support (recommended for testing Camera2, 10-bit HLG10, and GPU shader paths)

### Setup & Build Steps

1. **Clone the repository:**
   ```bash
   git clone https://github.com/ScreenyHD/loggy.git
   cd loggy
   ```

2. **Configure your local Android SDK path:**
   Copy [`local.properties.example`](local.properties.example) to `local.properties` and set `sdk.dir` to your local Android SDK directory:
   ```bash
   cp local.properties.example local.properties
   ```
   *(On Windows PowerShell: `Copy-Item local.properties.example local.properties`)*

3. **Build a debug APK:**
   ```bash
   ./gradlew assembleDebug
   ```
   *(On Windows: `.\gradlew.bat assembleDebug`)*

4. **Optional — Release signing:**
   Debug builds do not require a keystore. To sign release builds locally, copy [`keystore.properties.example`](keystore.properties.example) to `keystore.properties`, fill in your own keystore credentials, and place your keystore inside `app/` matching the `storeFile` property. Never commit `keystore.properties`, `local.properties`, or `*.keystore`/`*.jks` files.

5. **Run unit tests:**
   ```bash
   ./gradlew testDebugUnitTest
   ```

## Contributing

Contributions are welcome! Please read [CONTRIBUTING.md](CONTRIBUTING.md) for guidelines on local setup, Camera2/OpenGL hardware considerations, and submitting pull requests. All participants are expected to follow our [Code of Conduct](CODE_OF_CONDUCT.md).

If you discover a security issue, please follow [SECURITY.md](SECURITY.md) rather than opening a public issue.

## Credits & Attribution

- This open-source repository is maintained under **[ScreenyHD](https://github.com/ScreenyHD/loggy)**.
- Earlier pre-production builds included in-app notice/attribution strings referencing **Vajra InfoTech** (in `SettingsScreen.kt` and `MainScreen.kt`). Those references remain as historical in-app attribution.

## License

This project is licensed under the **MIT License** — see [LICENSE](LICENSE) for details.
