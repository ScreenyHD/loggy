## Summary
Describe what this pull request changes and why.

## Related Issue
Closes #<!-- issue number if applicable -->

## Checklist
- [ ] `./gradlew assembleDebug` succeeds cleanly (without requiring a private `keystore.properties`).
- [ ] `./gradlew testDebugUnitTest` passes (if logic/ViewModel/data code changed).
- [ ] No secrets, keystores, `local.properties`, `keystore.properties`, or machine-specific paths are included.
- [ ] No `INTERNET` permission, analytics, or cloud/tracking dependencies were added.
- [ ] Tested on a physical Android 13+ (API 33+) device if camera, OpenGL ES, encoder, audio, or manifest files changed.
  - **Device(s) tested:** <!-- model / Android version, or N/A -->
  - **Bit depth / profile / lens tested:** <!-- e.g., 10-bit LOG-C WIDE, 8-bit Rec.709 FRONT, or N/A -->
- [ ] Relevant documentation updated (if behavior, settings, or build steps changed).

## Screenshots / Screen Recordings
<!-- Attach before/after screenshots or short clips for UI or visual pipeline changes. -->
