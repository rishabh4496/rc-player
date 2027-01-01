# RC Player 0.6.0

RC Player 0.6.0 is the first stable release in the 0.6 series.

## Highlights

- Added picture-in-picture play/pause controls and foldable-aware player layouts.
- Improved DLNA queue continuation and support for external subtitle sidecars.
- Added direct HLS playback and bounded, same-origin M3U playlist loading from Open Link.
- Added per-host opt-in for plaintext saved network profiles, verified FTPS support, and pinned SFTP host keys.
- Added official TMDB attribution and thirteen Style Studio layouts with distinct visual treatments.
- Improved player controls, fine scrubbing, sleep-timer selection, and playback tool organization.

## Validation

- `:app:testDebugUnitTest --rerun-tasks`: 429 tests passed, 3 skipped, no failures.
- `:app:lintDebug --rerun-tasks`: 0 errors, 78 warnings, 1 hint.
- Debug and minified release APK builds succeeded.
- The release APK installed and launched on an Android 16 / API 36 emulator; side-by-side instrumentation passed.

## Known limitations

- Dynamic LAN HTTP and direct HTTP/HLS/M3U links still require app-wide cleartext support. Saved network profiles require explicit opt-in for plaintext HTTP or FTP.
- M3U loading is same-origin and unauthenticated; local `.m3u` files are not expanded.
- DLNA subtitle support depends on the renderer, and cast auto-next needs duration/position data from the TV.
- Picture-in-picture entry was confirmed, but play/pause response was inconclusive on the emulator.
- Physical NAS, TV, HDR panel, and device-specific AI performance validation has not been completed.

APK SHA-256: `BA8E97ADC406995046512B1D66396F1D6687CB3E46C33895A1C5A50B35CBBC4E`
