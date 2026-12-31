# RC Player v0.5.1-beta10

- Reuse GLES state-query buffers and cache blend-shader uniform locations on the NCNN frame path, removing per-frame Java array allocations and repeated uniform lookups.
- Include the Anime4K MIT notice in app assets and the third-party notices.
- Keep the beta9 NCNN worker serialization, stale-frame handling, and continuous source-video fallback.

Real-ESRGAN AnimeVideo-v3 and Real-CUGAN are genuine neural weights, but live enhancement remains experimental. On the tested emulator, Real-CUGAN processed 1280×720 frames in about 0.39–1.66 seconds and Real-ESRGAN took 3.3–3.8 seconds per frame. In both cases source playback stays visible and AI pauses when inference cannot meet cadence. Anime4K x2 S and FSRCNNX x2 Fast rendered on the same H.264 test video. The emulator could not decode the 10-bit HDR HEVC test clip; RC Player showed its Retry / Skip Next controls.
