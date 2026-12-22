# Project Knowledge & Technical Architecture Guide

## Overview & Goal
Loggy is a professional, cinema-grade Android camera application built using Jetpack Compose, Camera2 API, NDK (C++), and OpenGL ES 3.0. Its goal is to deliver 10-bit HLG/Rec.709/S-Log3/LOG-C/V-Log recording capabilities with manual cinema controls (ISO, Shutter Angle/Speed, Focus Diopter, White Balance, Tint, EV) and zero GC overhead in render loops.

---

## Architectural Patterns & Conventions

### 1. Data Flow & Persistence
- **AppSettings**: Data model defined in `com.example.loggy.data.AppSettings`.
- **DefaultDataRepository**: Backed by `SharedPreferences` to persist user choices (codec, resolution, bitrate, color space, audio mode, sample rate).
- **MainScreenViewModel**: Holds `StateFlow<AppSettings>`, live audio peak levels `StateFlow<Pair<Float, Float>>`, storage stats `StateFlow<StorageStatsManager.StorageInfo>`, gyro orientation `StateFlow<Pair<Float, Float>>`, and real GL luminance histogram `StateFlow<List<Float>>`.

### 2. Camera2 Integration (`LoggyCameraManager`)
- **Lens Management**: Enumerates lenses (`U-WIDE`, `WIDE`, `TELE`, `FRONT`).
- **Manual Controls**: Controls AE/AF, Exposure Time, ISO, Focus Distance, WB Color Correction Gains, Exposure Compensation, and Stabilization (`Off`, `Optic`, `Standard`).
- **Dynamic 10-Bit & SDR Fallback**: Queries `REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT` dynamically. Uses `HLG10` for capable hardware (Pixel 8) and standard 8-bit SDR (`createStandardCaptureSession`) for mid-range/budget hardware (Samsung M24).

### 3. OpenGL ES 3.0 Pipeline (`LogGLRenderer`)
- **External OES Surface**: Bound to `GLES11Ext.GL_TEXTURE_EXTERNAL_OES`.
- **Upright Matrix Transform & Aspect Fill**:
  - Applies orientation matrix rotation (`-90f` for Back camera, `+90f` for Front camera) around texture center `(0.5, 0.5)`.
  - Negates X scale (`-scaleX`) on Front camera for natural selfie mirror preview.
  - Computes `scaleX` and `scaleY` against `viewRatio` vs `targetRatio` ("16:9", "1:1", "2.35:1", "2:1", "2.66:1") to eliminate image stretching.
- **Shaders**: Applies Rec.709, S-Log3, LOG-C, and V-Log desaturation & tonemapping shaders on the GPU.
- **Live GPU RGB Histogram**: Reads 32x32 center pixels via `GLES30.glReadPixels` into a preallocated direct `ByteBuffer` every 6 frames continuously during both preview and recording without garbage collection. Calculates 32 bins each for R, G, and B channels with power scaling and Gaussian smoothing, rendered via Catmull-Rom cubic Bézier curves and `BlendMode.Plus` additive blending in Compose.

### 4. Audio & Media Pipeline
- **AudioEncoderCore**: 16-bit PCM little-endian audio recorder calculating independent Left and Right peak levels for stereo VU metering.
- **VideoEncoderCore**: Hardware HEVC (H.265 Main10 / Main profile fallback) and AVC (H.264) video encoding.
- **MuxerWrapper**: Thread-safe wrapper managing `MediaMuxer` start/stop sync across video and audio tracks with safe exception handling.

---

## Critical Pitfalls & Lessons Learned (DO NOT REPEAT MISTAKES)

### 🚨 1. Play Store Manifest Filtering Trap (0 Devices Compatible Error)
- **NEVER** set `<uses-feature android:name="android.hardware.camera.manual_sensor" android:required="true" />` or `manual_post_processing` in `AndroidManifest.xml`.
- **Why**: Android OEMs (Google, Samsung, OnePlus, etc.) **do not register Camera2 dynamic runtime capabilities in `/vendor/etc/permissions/` XML files.**
- **Consequence**: Play Store checks the OS feature XML files and reports that **0 devices on earth (including Pixel 8)** support the app, blocking all users from installing it.
- **Correct Rule**: Keep `manual_sensor` set to `android:required="false"` and perform dynamic capability checks at runtime in Kotlin via `CameraCharacteristics`.

### 🚨 2. Unconditional 10-Bit HLG10 Session Creation (Black Screen Error)
- **NEVER** unconditionally set `config.dynamicRangeProfile = DynamicRangeProfiles.HLG10` on Android 13+ (API 33+).
- **Why**: Budget devices (Samsung M24, A-series) do not support 10-bit HDR streams on their camera HAL. Forcing `HLG10` crashes the session or renders a pitch-black preview.
- **Correct Rule**: Query `REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT`. If unsupported, call `createStandardCaptureSession(targets, callback, handler)` for 8-bit SDR.

### 🚨 3. Invalid Physical Camera ID on OutputConfiguration
- **NEVER** call `config.setPhysicalCameraId(physicalCameraId)` unless `cameraDevice` is a Logical Multi-Camera (`REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA`) AND `deviceChars.physicalCameraIds.contains(physicalCameraId)`.
- **Why**: On single-camera devices or Samsung vendor HALs, setting an invalid physical ID on `OutputConfiguration` causes the HAL to drop preview surface allocation.

### 🚨 4. Unsupported Hardware Tonemap Modes
- **NEVER** set `CaptureRequest.TONEMAP_MODE_CONTRAST_CURVE` without checking `CameraCharacteristics.TONEMAP_AVAILABLE_TONE_MAP_MODES`.
- **Why**: Non-RAW/budget camera HALs do not support custom ISP contrast curves and will freeze or output black frames.
- **Correct Rule**: Check `TONEMAP_AVAILABLE_TONE_MAP_MODES.contains(TONEMAP_MODE_CONTRAST_CURVE)`. If false, fall back to `TONEMAP_MODE_HIGH_QUALITY` and perform all Log tone curves inside OpenGL ES 3.0 GPU fragment shaders.

### 🚨 5. SurfaceTexture Buffer Size & GL Render Mode
- **Always** call `surfaceTexture.setDefaultBufferSize(recordWidth, recordHeight)` before creating capture sessions to prevent vendor HALs from dropping 0x0 frames.
- **Always** set `GLSurfaceView.RENDERMODE_CONTINUOUSLY` to prevent dirty-render preview freezes on Samsung OneUI / Mali GPUs.

### 🚨 6. Camera Sensor Crop vs Hardware Buffer vs GL Stretching (Aspect Ratio Squeeze Bug)
- **NEVER** set `CaptureRequest.SCALER_CROP_REGION` to arbitrary cinematic aspect ratios (like 2.66:1) when the underlying hardware `SurfaceTexture` stream buffer is configured to standard ratios (like 16:9).
- **Why**: The Camera hardware Image Signal Processor (ISP) writes to hardware buffers (usually 16:9 or 4:3). If you instruct the ISP to crop the active array to 2.66:1, but the stream buffer is 16:9, the ISP will forcefully squeeze the 2.66:1 image vertically to fit inside the 16:9 buffer, permanently distorting the image before it even hits OpenGL. 
- **Correct Rule**: Decouple the hardware stream size from the target encoder size. Configure `surfaceTexture.setDefaultBufferSize(streamWidth, streamHeight)` to a pure, standard ratio (like 16:9 or 4:3). Set `SCALER_CROP_REGION` to exactly match that stream ratio, guaranteeing a pure, unstretched hardware output. Then, in `LogGLRenderer`, calculate the crop scale dynamically based on `streamDimensions` vs `targetDimensions` and perform a perfect mathematical center-crop via the MVP matrix right before encoding.

### 🚨 7. Live Slider Responsiveness vs Dynamic Hardware FPS Capabilities (24 to 120 FPS & 10-Bit HLG10)
- **NEVER** block the UI thread on `setRepeatingRequest()` or perform repetitive `CameraCharacteristics` JNI queries inside slider drag loops.
- **NEVER** send unverified FPS ranges (> 30 FPS) to a 10-bit HLG10 session without dynamic hardware session capability verification.
- **Why**: Devices like the Google Pixel 8 Lyric HAL reject 10-bit HLG10 HDR streams at > 30 FPS with `EINVAL` (-22) and crash the camera service, whereas high-end flagships (Snapdragon 8 Gen 2/3, Sony Xperia, etc.) can support 48, 50, 60, 90, or 120 FPS in 10-bit.
- **Correct Rule**:
  1. For continuous manual controls (ISO, Shutter, Focus, EV, WB, Tint, Zoom), update repeating requests immediately on `backgroundHandler` with atomic request coalescing.
  2. Dynamically probe 10-bit HDR frame rate support via `cameraDevice.isSessionConfigurationSupported(sessionConfig)` with target candidate ranges (`24, 25, 30, 48, 50, 60, 90, 120`).
  3. Populate `supportedFpsList` dynamically per bit-depth: if a device supports 48, 50, 60, 90, or 120 FPS in 10-bit or 8-bit, include all verified rates in the slider; if not supported, safely omit them to protect the sensor HAL.
  4. Always clamp `SENSOR_EXPOSURE_TIME` to `<= 1_000_000_000L / targetFps` prior to applying new target FPS ranges.

### 🚨 8. Cinema Audio VU Meters: Height Budgeting & Perceptual Decibel Ballistics
- **NEVER** allow the Audio VU meter column layout to exceed `36.dp` height inside `CineBottomBar`, or the Right channel ("R") meter will be clipped and pushed off the bottom of the screen.
- **NEVER** feed raw linear amplitudes ($0.0$ to $1.0$) directly to the UI; speech and ambient room sound will hover below 0.1 and appear dead/inactive.
- **Correct Rule**:
  1. Always normalize raw 16-bit PCM peaks through logarithmic decibels ($\text{dB} = 20 \log_{10}(\text{amplitude})$ mapped from $[-48\text{dB}, 0\text{dB}] \rightarrow [0.0, 1.0]$).
  2. Apply fast-attack, smooth-decay ballistics across `AudioPreviewMonitor` and `AudioEncoderCore`.
  3. Render 14-segment precision LED tracks for both **L** and **R** channels with persistent background tracks so meters are always visible.

### 🚨 9. Device Thermal Monitoring & Non-Intrusive Independent Fallbacks
- **NEVER** hardcode a single thermal API or assume all devices expose numeric CPU temperatures.
- **Why**: OEM HALs and Android security policies often restrict `HardwarePropertiesManager` to system/owner apps; however, `BatteryManager.EXTRA_TEMPERATURE` and `PowerManager.currentThermalStatus` (API 29+) are globally available.
- **Correct Rule**:
  1. Use multi-tier probing for CPU/GPU: `HardwarePropertiesManager` -> Sysfs thermal zones -> `PowerManager.currentThermalStatus` fallback string.
  2. Read Battery temperature via `Intent.ACTION_BATTERY_CHANGED` `EXTRA_TEMPERATURE` divided by 10.0f.
  3. Keep indicator visibility completely independent: render only what the hardware provides; if neither is available, collapse to zero width without leaving blank placeholders.

### 🚨 10. Tap-to-Focus & Continuous Face AF Tracking in Camera2
- **NEVER** issue a single-shot `session.capture(request)` with `CONTROL_AF_TRIGGER_START` during continuous video preview.
- **Why**: Interleaving an un-configured one-off capture into a running repeating stream forces the camera HAL pipeline to output 1–2 raw/un-cropped sensor frames, causing a disruptive momentary zoom jump and frame flash.
- **Correct Rule**:
  1. For Tap-to-Focus under `CONTROL_AF_MODE_CONTINUOUS_VIDEO`, update `CONTROL_AF_REGIONS` and `CONTROL_AE_REGIONS` directly on the repeating request via `startPreview()`. The ISP automatically sweeps and locks focus smoothly.
  2. Map touch normalized coordinates $(x, y)$ strictly within `lastActiveCropRegion` (or `activeArray`) so metering targets match on-screen visual pixels (and mirror X for front camera).
  3. For Face Detection AF, never lock face tracking inside `tapFocusRect`; continuously update `faceAfMeteringRect` in `onCaptureCompleted()` and map face bounds to normalized coordinates for live on-screen bounding boxes.

### 🚨 11. Hardware ISP Noise Reduction, Sharpening & Distortion Modes
- **NEVER** use case-sensitive string inequality (e.g. `!= "REC.709"`) to determine Log mode; always check case-insensitive flat log names (`LOG-C`, `S-LOG3`, `V-LOG`).
- **Why**: Broadcast profiles like `Rec.709` and `Rec.2020` support hardware ISP noise reduction, edge sharpening, and optical lens distortion correction, whereas flat Log profiles must explicitly lock ISP processing to `OFF` for untouched raw sensor grading.
- **Correct Rule**:
  1. In standard broadcast profiles (`Rec.709` / `Rec.2020`), dynamically probe available modes and apply `NOISE_REDUCTION_MODE_HIGH_QUALITY`, `EDGE_MODE_HIGH_QUALITY`, and `DISTORTION_CORRECTION_MODE_HIGH_QUALITY` (with `FAST` fallbacks).
  2. In flat Log profiles (`LOG-C`, `S-Log3`, `V-Log`), enforce `NOISE_REDUCTION_MODE_OFF` and `EDGE_MODE_OFF`.
  3. Keep `currentLogProfileStr` observed via `LaunchedEffect` so Camera2 repeating requests update immediately when profiles switch.

### 🚨 12. Cinema White Balance & Tint Colorimetry (Linear Energy Space)
- **NEVER** pass custom identity matrices or override `COLOR_CORRECTION_MODE_TRANSFORM_MATRIX` on vendor camera HALs without OEM factory calibration data.
- **Why**: Standard camera sensors have 2x more green photosites (Bayer RGGB). Overriding the camera HAL's factory Color Correction Matrix (CCM) bypasses sensor-to-sRGB matrix calibration, flooding the stream with raw Bayer green bias and preventing the Tint slider from reaching pure magenta/pink.
- **Correct Rule**:
  1. **Clean Hardware Calibration**: In Auto mode, let Camera2 run native `CONTROL_AWB_MODE_AUTO`. In Manual mode, lock AWB via `CONTROL_AWB_LOCK = true` so the hardware ISP delivers a factory-calibrated, uncorrupted base image.
  2. **Linear RGB Space Processing**: Apply continuous Correlated Color Temperature (Kelvin $2000\text{K} \dots 10000\text{K}$) and Tint ($-30 \dots +30$) in linear RGB energy space in `LogGLRenderer` before applying non-linear Log curves.
  3. **Magenta/Pink $\leftrightarrow$ Green Axis**: When Tint is decreased toward negative (Magenta), attenuate Green while raising Red and Blue in linear space ($G \downarrow, R \uparrow, B \uparrow$) for rich cinema pink/magenta. When Tint is increased toward positive (Green), boost Green and attenuate Red/Blue ($G \uparrow, R \downarrow, B \downarrow$).
  4. **Auto-Mode Zero Bypass**: In Auto mode, pass strictly identity `vec3(1.0, 1.0, 1.0)` to the shader for exact native camera output.

### 🚨 13. 10-bit HLG10 HDR & Rec.2020 Display Transfer Functions
- **NEVER** output raw linear scene radiance (`linearRGB`) directly to the framebuffer when `uIs10Bit == 1` and `uLogProfile == 0` (Rec.2020 / Rec.709).
- **Why**: The camera ISP hardware outputs an ITU-R BT.2100 HLG10 encoded HDR stream. Linearizing the signal is required for calculating flat Log curves (Log-C, S-Log3, V-Log); however, if Rec.2020 / Rec.709 is selected, displaying raw linear light without re-encoding to HLG collapses middle-gray from 0.38 to 0.05, severely crushing midtones and shadows to pitch black.
- **Correct Rule**:
  1. For flat Log profiles, transform linear scene light to the respective Log formula (`applyLogC`, `applySLog3`, `applyVLog`).
  2. For broadcast profiles (`Rec.2020` / `Rec.709`) under 10-bit HLG capture, always encode linear scene light back through the official ITU-R BT.2100 HLG forward OETF (`encodeHLG(linearRGB)`). Under neutral WB/Tint gains, this ensures an exact 1:1 match with the native camera ISP output.

### 🚨 14. Camera OpenGL Texture Matrix Orientation
- **NEVER** branch `rotAngle` with positive $90^\circ$ or scale matrices on front cameras in landscape mode.
- **Why**: In landscape mode, rotating by $-90^\circ$ aligns the sensor texture to the display upright without axis inversions or mirroring glitches.
- **Correct Rule**: Apply `rotAngle = -90f` consistently across all camera lenses in Landscape mode.

### 🚨 15. Dynamic Lens Minimum Zoom Ratio (`CONTROL_ZOOM_RATIO_RANGE`)
- **NEVER** hardcode minimum zoom to `1.0f` for lenses other than ultra-wide.
- **Why**: Many front cameras (such as on Google Pixel 8) have an ultra-wide physical sensor where the minimum hardware zoom is `0.7f`. Hardcoding `1.0f` causes a $1.43\times$ digital crop/zoom in 10-bit mode.
- **Correct Rule**: Query `CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE.lower` dynamically via `CameraCapabilities.minZoomRatio` and set zoom ratio based on the true hardware minimum.

### 🚨 16. Unified Zero-Based Video/Audio Recording Timestamps & Pre-Muxer Queueing
- **NEVER** pass raw sensor boot-time timestamps (`surfaceTexture.timestamp`) or wall-clock timestamps directly to `eglPresentationTimeANDROID` and `MediaMuxer`.
- **NEVER** drop encoded video/audio samples in `writeSampleData` while waiting for other tracks to call `addTrack()`.
- **Why**: 
  1. Boot-time nanoseconds start at the device's boot epoch (which can be hours or days). If video and audio start with different epochs or offsets, `MediaMuxer` calculates the MP4 container duration as the difference across epochs (e.g. 4 to 8 hours), resulting in unplayable/corrupted files.
  2. Discarding initial video packets drops the critical SPS/PPS/VPS headers and the first IDR Keyframe ($t=0$). Without an initial Keyframe, video players cannot decode the video stream.
- **Correct Rule**:
  1. **Zero-Based Normalized Video PTS**: In `LogGLRenderer`, record `videoStartPtsNs` on the first rendered frame. Compute `normalizedPtsNs = currentFrameTimestampNs - videoStartPtsNs` and pass `normalizedPtsNs` to `eglPresentationTimeANDROID`.
  2. **Zero-Based Audio PTS**: In `AudioEncoderCore`, calculate PTS directly from accumulated PCM sample count: `ptsUs = (totalSamples * 1_000_000L) / sampleRate`.
### 🚨 17. Android Adaptive & Material You Themed Vector Icons
- **NEVER** use raster PNGs for `ic_launcher_foreground` or omit `<monochrome>` in `<adaptive-icon>`.
- **Why**: Android 13+ (Pixel Launcher, Nothing OS, Samsung OneUI) Material You dynamic theming requires pure Vector Drawables (`<vector>`) for the monochrome and foreground layers. Using a raster PNG causes the OS to fail color extraction and render a dark solid circle / blob when themed icons are enabled on the home screen.
- **Correct Rule**:
  1. Define `ic_launcher_foreground.xml` and `ic_launcher_monochrome.xml` as Android Vector Drawables containing pure vector path data (`android:pathData`).
  2. Set `ic_launcher_background.xml` with the app's brand background color (`#E2E0DD`).
  3. Include `<monochrome android:drawable="@drawable/ic_launcher_monochrome" />` in `mipmap-anydpi-v26/ic_launcher.xml` and `ic_launcher_round.xml`.
### 🚨 18. Continuous GL Render Loop vs Camera Encoder Gating (Preventing 40+ FPS & Stale Duplicate Frames)
- **NEVER** render to `eglEncoderSurface` or call `eglSwapBuffers` unconditionally inside `GLSurfaceView.Renderer.onDrawFrame()`.
- **Why**: When `renderMode` is set to `RENDERMODE_CONTINUOUSLY` (to prevent Mali GPU preview freezes), the GL render loop ticks at display/vsync speed (~41 to 60 FPS). If the camera sensor is outputting at 30 FPS, encoding on every GL tick forces the encoder to write stale duplicate frames with microsecond offsets whenever `updateSurface == false`. This inflates the MP4 container frame count (e.g. 540 frames -> 738 frames over 18s = 40.96 FPS) and corrupts NLE timeline playback (DaVinci Resolve / Premiere).
- **Correct Rule**:
  1. Track `hasNewCameraFrame` strictly inside `synchronized(this) { if (updateSurface) { surfaceTexture.updateTexImage(); hasNewCameraFrame = true; updateSurface = false; } }`.
  2. Gate encoder swap buffers strictly with `if (isRecording && encoder != null && hasNewCameraFrame)`.
  3. Latch `recordingStartPtsNs` only on the arrival of the first *new* camera frame (`hasNewCameraFrame == true`) to prevent a 1+ second freeze on Frame 0 while encoders initialize.
  4. Snap timestamps to the ideal Constant Frame Rate (CFR) grid ($\Delta t = 1_000_000_000\text{L} / \text{targetFps}$, e.g. $33,333,333\text{ ns}$ for 30 FPS) while maintaining hardware clock drift synchronization.

### 🚨 19. AMOLED Auto Dim Preview & Hardware Display Brightness Overrides
- **NEVER** dim or alter camera preview output by manipulating GL shaders or encoder inputs during recording.
- **NEVER** leave static brightness overrides (`window.attributes.screenBrightness`) without restoring `WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE`.
- **Why**: Manipulating shader color or encoder input to dim preview corrupts the recorded video stream itself. Failing to restore `BRIGHTNESS_OVERRIDE_NONE` locks device display brightness permanently even after the user minimizes or closes the app.
- **Correct Rule**:
  1. **Zero-Power AMOLED Blackout Overlay**: Apply a pure `#000000` Compose overlay strictly inside `LAYER 0` (over `CameraPreviewSurface`), leaving all HUD controls, meters, and status bars at higher z-index layers untouched. On AMOLED screens, this immediately switches off all display subpixels behind the HUD, eliminating thermal buildup and battery drain during long takes.
  2. **Zero-Latency Touch Wake**: Observe touch input on the root container using `PointerEventPass.Initial` with `pointerInput`. Never consume events so child buttons/sliders remain 100% interactive. Wake up the preview immediately (`snap()`) on any touch event and reset the inactivity timer.
  3. **Display Brightness Lifecycle**: Control window brightness via `DisposableEffect` keyed on `displayBrightnessMode`. Apply `0.90f` for `"Increased"` and `BRIGHTNESS_OVERRIDE_NONE` for `"Device Default"`. On dispose, always revert to `BRIGHTNESS_OVERRIDE_NONE`.


