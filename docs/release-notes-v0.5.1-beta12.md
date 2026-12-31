# RC Player 0.5.1-beta12

## AI playback

- Added the official FSRCNN-s x2 Fast (8-0-2) shader from the upstream FSRCNN-TensorFlow release. The 58,882-byte artifact is fetched on demand and checked against a pinned SHA-256 before install.
- Applied accumulated shader pixel offsets in the final composite, and added parser coverage for summing offsets only when a pass replaces its hooked texture.
- Clarified that FSRCNN-s, FSRCNNX, Anime4K, and NCNN models use different real artifacts and runtime paths.
- Kept FSRCNN-HQ out of the install catalog until its 33-pass shader has acceptable playback cadence on representative Android hardware.

## Verification

- `:app:testDebugUnitTest` passed: 274 tests, 0 failures, 0 errors, 3 skipped.
- `:app:assembleRelease` passed for arm64-v8a, armeabi-v7a, x86, and x86_64.
- On the Android emulator, the 58,882-byte shader downloaded from its pinned upstream release and appeared installed and selected. A 1280x720 H.264 sample played with the FSRCNN-s Fast status badge active.
