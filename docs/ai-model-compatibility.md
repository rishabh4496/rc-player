# AI model playback compatibility

RC Player applies enhancement to decoded SDR video frames through a Media3 OpenGL ES 3.0 fragment-effect chain. The catalog lists only model formats handled by an implemented renderer. An installed model is marked available after its artifacts pass the catalog's size and SHA-256 checks; shader sources are parsed when selected.

## Implemented

| Family | Runtime in RC Player | Playback status |
| --- | --- | --- |
| Anime4K | OpenGL ES GLSL multi-pass shaders | Existing live SDR shader path |
| FSRCNNX | OpenGL ES GLSL shader | Existing live SDR shader path |
| FSRCNN-s x2 | OpenGL ES 3.0 GLSL shader; official 9-pass FSRCNN-s export (58,882 bytes) | Live SDR shader path; downloaded from the upstream release and checked against a pinned SHA-256 |
| NNEDI3 NNS16 Win8x6 x2 | OpenGL ES 3.0 GLSL; four fragment passes (48,421 bytes) | Genuine neural edge-directed interpolation; downloaded from a pinned upstream revision and parsed by the live shader path |
| Real-ESRGAN AnimeVideo-v3 x2 | Tencent NCNN Android Vulkan runtime, with CPU fallback; 128px tiles | Experimental asynchronous SDR inference; a stale result pauses AI and preserves decoded playback |
| Real-CUGAN x2 Conservative | Tencent NCNN Android Vulkan runtime, with CPU fallback; `in0`/`out0` graph, 18px padded/cropped tile border, 256px tiles | Genuine 2.46 MiB model pair, experimental asynchronous SDR inference |

The FSRCNN-s shader is the upstream release 0.2 artifact `FSRCNN_x2_r2_8-0-2.glsl`, not a generated placeholder. It has nine LUMA fragment passes, is 58,882 bytes, and its catalog entry pins the upstream URL and SHA-256. Its `OFFSET -1 -1` output alignment is carried through the final luma composite. The NNEDI3 shader is the upstream NNS16 Win8x6 artifact, 48,421 bytes, with four LUMA fragment passes and `-0.5px` horizontal and vertical output alignment. Its hook sizes use mpv's `2 HOOKED.w *` form, which the parser now recognizes. It is an explicitly selected 2x shader; RC Player does not implement mpv's automatic `//!WHEN` thresholding. The separate FSRCNN-HQ 32-feature export has 33 fragment passes and is withheld pending playback performance validation on representative Android hardware. The AnimeVideo-v3 `.param` and `.bin` files are downloaded independently from an immutable mirror and verified against pinned hashes. They are byte-identical to the official Real-ESRGAN NCNN release pair and total about 1.19 MiB. The Real-CUGAN `up2x-conservative` pair is downloaded from the official NCNN port at a pinned commit and verified against its own hashes; the files total about 2.46 MiB. These are trained neural models, not shader placeholders. PyTorch `.pth` checkpoints are not loaded by NCNN. RC Player includes the upstream GPL-3.0, LGPL-3.0, and NCNN port MIT license texts in its app assets.

The playback effect reads occasional Media3 frames into a single in-flight NCNN worker and runs the network in model-specific tiles. It only presents an enhanced result when its presentation timestamp is within one observed frame interval; older output is discarded to avoid motion ghosting. After three consecutive stale results, inference pauses and playback stays on the decoded source so a slow model cannot keep consuming GPU time. A stale result from an older playback generation is ignored. Seeking and item transitions reset this state. GPU readback can still cause a brief stall. On the Android emulator, Real-CUGAN processed 1280×720 frames through Vulkan in about 0.39–1.66 seconds, so the player showed `AI SLOW` and continued the source video. That is a compatibility smoke test, not a device-wide performance claim or a real-time result. Output is capped at 3840x2160, AI processing supports SDR input, and the runtime falls back to NCNN CPU inference when Vulkan loading or inference fails.

## Audited but not added

| Family | Reason |
| --- | --- |
| ArtCNN C4F16/C4F32 | The published GLSL uses `//!COMPUTE` workgroups and float16 extensions. The current renderer only accepts fragment hooks; its separate ONNX files would need another runtime and a different execution path. |
| CuNNy | Its published mpv GLSL also uses compute shaders; dp4a variants require Vulkan. |
| RAVU | RAVU is a hand-designed prescaler, not a trained neural model. The upstream variants use compute shaders, texture-gather functions, or auxiliary lookup textures beyond the current renderer. |
| Real-ESRGAN general x4v3 | The official checkpoint is PyTorch `.pth`; it is not the AnimeVideo-v3 NCNN export used here. |
| Real-ESRGAN x4plus and x4plus-anime | Official NCNN `.param`/`.bin` files exist, but x4 output and multi-megabyte weights add substantial memory and per-frame cost. They are not exposed for live playback without target-device measurements. |
| FSRCNN-HQ x2 (32-0-2) | The official fragment shader is 33 passes. It is withheld until representative Android GPU playback tests establish acceptable frame cadence; accepting its syntax alone would not establish playback compatibility. |
| SPAN, SCUNet, NAFNet | The linked checkpoints are PyTorch weights without an Android-ready runtime/model package in the cited repositories. |
| RealBasicVSR, FastDVDnet | These use temporal video context and their official inference stacks are PyTorch based; processing isolated frames in the current hook would not be a faithful implementation. |
| Practical-RIFE and RIFE NCNN | Frame interpolation requires pairs of neighboring frames and explicit output timestamp/cadence management, outside the current Media3 per-frame effect interface. |

## Source references

- [Anime4K](https://github.com/bloc97/Anime4K), [FSRCNN-s release 0.2](https://github.com/igv/FSRCNN-TensorFlow/releases/tag/0.2), [FSRCNN-HQ release 1.0](https://github.com/igv/FSRCNN-TensorFlow/releases/tag/1.0), and [FSRCNN-TensorFlow](https://github.com/igv/FSRCNN-TensorFlow)
- [NNEDI3 NNS16 Win8x6 shader at pinned mpv-prescalers revision](https://github.com/bjin/mpv-prescalers/blob/b3f0a59d68f33b7162051ea5970a5169558f0ea2/nnedi3-nns16-win8x6.hook)
- [Official Real-ESRGAN v0.2.5.0 NCNN release archive](https://github.com/xinntao/Real-ESRGAN/releases/download/v0.2.5.0/realesrgan-ncnn-vulkan-20220424-ubuntu.zip)
- [Real-ESRGAN AnimeVideo-v3 model instructions](https://github.com/xinntao/Real-ESRGAN/blob/master/docs/anime_video_model.md)
- [Real-CUGAN official NCNN models at the pinned port commit](https://github.com/nihui/realcugan-ncnn-vulkan/tree/395302c5c70f1bff604c974e92e0a87e45c9f9ee/models/models-se)
- [Real-CUGAN NCNN port and MIT license](https://github.com/nihui/realcugan-ncnn-vulkan/tree/395302c5c70f1bff604c974e92e0a87e45c9f9ee)
- [Kototoro NCNN super-resolution notes](https://github.com/Kototoro-app/Kototoro/blob/devel/docs/architecture/ncnn-super-resolution.md)
- [Tencent NCNN Android Vulkan SDK](https://github.com/Tencent/ncnn/releases/tag/20261020)
- [Tencent NCNN Android build instructions](https://github.com/Tencent/ncnn/wiki/how-to-build)
- [Real-CUGAN NCNN-Vulkan port and release packages](https://github.com/nihui/realcugan-ncnn-vulkan)
- [ArtCNN](https://github.com/Artoriuz/ArtCNN), [CuNNy](https://github.com/funnyplanter/CuNNy), and [mpv-prescalers](https://github.com/bjin/mpv-prescalers)
