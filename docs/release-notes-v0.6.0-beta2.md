# RC Player 0.6.0-beta2

- Expanded the Style Studio from five to thirteen layout styles, each with its own surface treatment, elevation, glow, and motion profile.
- Added short perspective transitions to navigation, player panels, cards, and gesture feedback while keeping video rendering on the existing playback surface.
- Made the first tap reveal player controls immediately and added lift-to-fine horizontal scrubbing with a visible precision indicator.
- Kept the chosen sleep-timer duration selected while its countdown runs; the selection clears when the timer ends or is turned off.
- Organized player tools into a compact toolbar with secondary actions in the overflow menu.

## Validation

- `:app:testDebugUnitTest`: 313 tests passed.
- `:app:lintDebug` and minified release packaging completed successfully.
- Installed and exercised the release on the Android emulator in portrait and landscape; play/pause, timeline seeking, and horizontal seek gestures responded.
- A live SMB share was not available for end-to-end network throughput benchmarking.

APK SHA-256: CD84B084E99ACB4F1221574532585DA4080DC3D83696E5F11A3D333475B4DBE7
