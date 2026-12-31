# RC Player 0.5.1-beta15

## AI model catalog and portrait playback

- Added Real-ESRGAN AnimeVideo-v3 x3/x4 and Real-CUGAN Conservative x3/x4 model variants. Their NCNN graph and weight files are pinned and checked by size and SHA-256.
- Grouped AI model choices by family with searchable, collapsible sections.
- Added compact portrait seek and transport controls over the video. Tapping toggles the controls; playback hides them after 3.5 seconds.
- Added catalog and model-grouping regression tests.

The new NCNN scales are experimental SDR inference. Output is capped at 3840x2160; the x4 variants accept up to 960x540 input. Slow inference may pause AI enhancement while decoded playback continues.
