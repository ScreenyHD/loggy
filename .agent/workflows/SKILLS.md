# Project Skills: Loggy Android App

This file lists specific development workflows, optimization skills, and validation techniques for building and maintaining the Loggy Camera App.

---

## 1. Camera2 API Manual Control & Fallback Coding
When editing code related to manual camera controls, adhere to the following guidelines:
*   Always check if the key is available in `CameraCharacteristics.getAvailableCaptureRequestKeys()` before building a capture request.
*   **Dynamic 10-Bit vs 8-Bit Session Creation:**
    ```kotlin
    val is10BitSupported = caps?.contains(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT) == true
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && is10BitSupported) {
        // Use 10-bit HLG10 SessionConfiguration
    } else {
        // Fall back to standard 8-bit SDR createCaptureSession
    }
    ```
*   **Manual Shutter & ISO:**
    ```kotlin
    builder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF)
    builder.set(CaptureRequest.SENSOR_EXPOSURE_TIME, manualExposureTimeNs)
    builder.set(CaptureRequest.SENSOR_SENSITIVITY, manualIsoValue)
    ```
*   **Manual Focus:**
    ```kotlin
    builder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF)
    builder.set(CaptureRequest.LENS_FOCUS_DISTANCE, diopterValue)
    ```

---

## 2. OpenGL ES 3.0 Texture Processing & Matrix Transformation
*   **Upright Matrix Orientation & Selfie Mirroring:**
    ```kotlin
    Matrix.translateM(stMatrix, 0, 0.5f, 0.5f, 0f)
    val rotAngle = if (isFrontCamera) 90f else -90f
    Matrix.rotateM(stMatrix, 0, rotAngle, 0f, 0f, 1f)
    Matrix.scaleM(stMatrix, 0, if (isFrontCamera) -scaleX else scaleX, scaleY, 1.0f)
    Matrix.translateM(stMatrix, 0, -0.5f, -0.5f, 0f)
    ```
*   **Aspect Ratio Fill Math:**
    Calculate `viewRatio = viewWidth / viewHeight` against `targetRatio` ("16:9", "1:1", "2.35:1", "2:1", "2.66:1") to center-crop texture space without stretching.
*   **Never read pixels back to the CPU via `glReadPixels` during recording.** Use direct `ByteBuffer` only for background histogram calculation every 6 frames.
*   Use `GLES11Ext.GL_TEXTURE_EXTERNAL_OES` to bind the Camera texture.
*   Keep `GLSurfaceView.RENDERMODE_CONTINUOUSLY` enabled to prevent preview freezes on vendor GPUs (Mali / Adreno).

---

## 3. High-Speed Native Storage Writing (C++ NDK)
*   Muxing and writing must happen on a low-priority background thread.
*   Pre-allocate files on disk or use memory-mapped structures to avoid filesystem allocation latency.
*   Avoid JNI calls inside the recording loop. Pass buffer addresses once during setup and use native pointers thereafter.

---

## 4. Google Play Console Build & Version Management Workflow
*   **Version Management**: Before building an update for Google Play Console, check the current published version code on Play Console and increment `versionCode` in `app/build.gradle.kts`.
*   **Release Build Command**:
    ```bash
    .\gradlew bundleRelease assembleRelease
    ```
*   **Output Artifacts**:
    *   Play Console Upload Bundle (`.aab`): `app/build/outputs/bundle/release/app-release.aab`
    *   Testing APK (`.apk`): `app/build/outputs/apk/release/app-release.apk`
*   **Play Store Manifest Requirements**: Maintain `android.hardware.camera.manual_sensor` as `android:required="false"` so Play Store does not filter out 100% of devices.
