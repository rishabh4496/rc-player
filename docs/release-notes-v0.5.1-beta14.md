# RC Player 0.5.1-beta14

## More compatible Anime4K models

- Added the official Anime4K v4.0.1 `Upscale_Denoise_CNN_x2_S` shader (18,667 bytes, five fragment passes, 2x) and `Restore_CNN_Soft_M` shader (36,016 bytes, eight fragment passes, 1x).
- Both files are downloaded on demand and checked against pinned sizes and SHA-256 hashes. The exact official files are parser fixtures in unit tests.
- Added catalog and parser regression checks for model metadata, pass count, and output scaling.
- mpv `//!WHEN` automatic thresholding remains unsupported; selecting an Anime4K model applies that shader directly.
- Both additions were rendered with a 1280x720 SDR sample on the Android API 36 emulator. Restore Soft M exceeds the renderer's 256 MiB intermediate budget for 3840x2160 input, so AI falls back to decoded playback at that size.
