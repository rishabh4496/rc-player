# RC Player 0.5.1-beta11

## Playback and UI

- Reused OpenGL state-query buffers in the shader enhancement paths to avoid allocating small arrays for each rendered frame.
- Reduced composition and animation work for the AI model catalog; download progress remains animated while a model is downloading.
- Cleared stale playlist failure labels when retrying a failed item or moving to another item.

## Verification

- `:app:testDebugUnitTest` passed.
- `:app:assembleRelease` passed for arm64-v8a, armeabi-v7a, x86, and x86_64.
- Android emulator playback was visually checked with an H.264 sample, FSRCNNX, and the standard sharpen/upscale effects.
