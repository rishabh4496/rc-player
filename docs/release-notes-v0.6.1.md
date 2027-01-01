# RC Player 0.6.1

## Highlights

- AI enhancement no longer stalls playback on a device that cannot run the chosen model. A real-time shader takes over and the badge reads `AI · LIVE · <name>`.
- Fixed NCNN model loading and inference errors; software Vulkan renderers are no longer used.
- Fixed the resume position: it is now saved while a video plays and kept when you press Back. Earlier versions could return to the position where the video was opened.
- Logo, quick sources and library actions now share one compact row, and every screen has a smaller header.
- Added light tilt, entrance, reveal and play/pause motion, turned off on low-memory devices.
- Smoother library scrolling, and exact seeking on the timeline.

## Validation

- `testDebugUnitTest` and `testReleaseUnitTest` with `--rerun-tasks`: 455 tests each, 3 skipped, no failures.
- `lintRelease`: 0 errors, 81 warnings, 2 hints.
- The APK is signed with the same key as 0.6.0 and installs over it.
- On a Xiaomi Pad 7 with local 720p 30 fps SDR video, every AI enhancer option settled at 30 fps (measured before the final resume-position fix).
- On the same tablet, the final APK played without dropped frames or crashes and saved the resume position.

## Known limitations

- On the Xiaomi Pad 7, Anime4K UL, both AnimeVideo models and all three Real-CUGAN models are replaced by FSRCNN-s Fast during playback.
- Switching AI models lowers the frame rate for a few seconds.
- Seeking while paused leaves that frame unenhanced although the badge says AI is on.
- HDR, network playback and casting were not retested for this release.
- Performance was measured on one tablet only.

APK SHA-256: `18CF3CC4D763420F8E4C1A2CC3A5B69B1CC389DD8C7E85AD1DA9EE2C9ED6B460`
