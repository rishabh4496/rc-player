# RC Player 0.5.1-beta13

## AI playback and player responsiveness

- Added the genuine NNEDI3 NNS16 Win8x6 x2 shader from a pinned `mpv-prescalers` revision. The 48,421-byte source is downloaded on demand and validated with a pinned SHA-256; its LGPL-3.0 text is included in the app assets.
- Updated mpv shader sizing to compose dimensions across passes that overwrite the active LUMA output. This lets NNEDI3's vertical and horizontal interpolation passes produce a correct 2x output and preserves its half-pixel alignment.
- Scrub preview now cancels obsolete frame extraction when a newer position arrives, avoiding a queue of stale preview work.
- PlayerView resize and subtitle settings are applied only when the corresponding input or subtitle view changes.

## Model audit

- Corrected the compatibility audit: NNEDI3 is a trained neural interpolator and its NNS16 fragment shader is compatible with the current GLES path.
- RAVU remains excluded because its hooks require auxiliary lookup textures. ArtCNN and CuNNy remain excluded because their published shaders use compute workgroups that the fragment renderer does not implement.
