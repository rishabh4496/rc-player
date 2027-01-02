# RC Player 0.6.2

## Highlights

- Holding for 2x no longer collapses the frame rate, and GPU AI enhancement stays on at higher speeds. When the GPU cannot finish every frame, the app skips some before enhancing them, so the rest arrive on time.
- GPU AI enhancement is faster. On a Xiaomi Pad 7, FSRCNNX High went from 29.5 ms to 13.7 ms of GPU time per 720p frame, and Anime4K UL from 40.8 ms to 26.0 ms. Anime4K UL now runs as itself on 30 fps video there instead of being replaced.
- Fixed comparison views staying on after being turned off, and full screen, split-window, foldable and picture-in-picture layout problems.
- The seek bar responds to a single tap on long files.
- Fixed subtitle selection, delay, outline and size in picture-in-picture.
- Date and other sort orders, kept separately for the library and network folders. The options menu opens on the correct side.
- Hardened the local share server, TMDB requests and settings storage.

## Changed behaviour

- App data is no longer included in cloud backup or device-to-device transfer, so favourites, the library and saved hosts do not move to a new device. Updating in place keeps them.
- On 1080p videos the enhanced picture differs slightly: the network now gets a brightness image at the size it runs at.

## Validation

- `testDebugUnitTest` and `testReleaseUnitTest` with `--rerun-tasks`: 566 tests each, 3 skipped, no failures.
- `lintRelease`: 0 errors, 87 warnings, 2 hints.
- The APK is signed with the same key as 0.6.1 and installs over it.
- On a Xiaomi Pad 7 with local SDR video, the five installed GPU enhancers (FSRCNNX High, FSRCNN-s Fast, NNEDI3, Anime4K S, Anime4K UL) played at the video's frame rate with no dropped frames, in short checks. AnimeVideo-v3 NCNN was replaced by FSRCNN-s Fast as expected.
- On the same tablet, holding for 2x on a 30 fps video with FSRCNNX High showed about 45 to 60 enhanced frames a second and returned to 30 on release.

## Known limitations

- A 30 fps video at 2x needs 60 fps, and FSRCNNX High on the Xiaomi Pad 7 does not always reach it. These frame rates were measured while a screen mirror was also using the GPU.
- NCNN models pause above 1x speed.
- On the Xiaomi Pad 7, both AnimeVideo models and all three Real-CUGAN models are too slow to run live and are replaced during playback.
- The other GPU enhancers (FSRCNNX Fast and the remaining Anime4K models) were compared with their old output in a benchmark but not run inside the app.
- HDR, network playback, casting and foldable layouts were not tested on a device for this release.
- Performance was measured on one tablet only.
