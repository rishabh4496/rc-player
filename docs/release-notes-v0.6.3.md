# RC Player 0.6.3

## Highlights

- The player's side panels (Speed, AI, Picture, Audio, Subtitles) scroll with a normal finger drag again, and their sliders can be dragged. The layer that keeps touches off the video was also cancelling every drag inside the panel.
- AI and picture enhancement stay on while a panel is open, so a change can be seen as you make it and comparisons show a real difference.
- The sleep timer's "End of video" now works with Repeat 1, stops at the end instead of starting the next video first, and stays set when you skip to another video.
- The open panel tab scrolls into view.
- Fixed the Quad comparison showing an internal model ID, comparison labels hidden behind the panel, and the comparison divider being limited by an open panel in portrait.
- The playlist opens at the current video in portrait and foldable layouts.
- A long "Cast to TV" list scrolls.
- The delay reset button reads "Reset".

## Validation

- `testDebugUnitTest` and `testReleaseUnitTest` with `--rerun-tasks`: 567 tests each, 3 skipped, no failures.
- `lintRelease`: 0 errors, 87 warnings, 2 hints.
- The APK is signed with the same key as 0.6.2 and installs over it.
- On a Xiaomi Pad 7: slow-drag scrolling in the Speed, AI, Audio and Subtitles panels, a slider drag, the Quad labels, and "End of video" with Repeat 1.
- On the same tablet with enhancement running behind an open panel (30 fps video, FSRCNN-s Fast, a screen mirror also using the GPU): 30 fps with no dropped frames and under 1% janky interface frames.

## Known limitations

- Leaving enhancement on behind a panel uses more GPU: about 57–75% busy against 47% before, and the slowest interface frames rose from 12 ms to 29 ms. Heavier models were not measured this way.
- The playlist, portrait divider and "Cast to TV" changes were not tried on a device. Neither was "End of video" when a playlist would move to the next video.
- NCNN models pause above 1x speed, and on the Xiaomi Pad 7 both AnimeVideo models and all three Real-CUGAN models are replaced during playback, as in 0.6.2.
- HDR, network playback, casting and foldable layouts were not tested on a device for this release.
