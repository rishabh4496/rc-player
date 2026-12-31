# RC Player v0.5.1-beta7

- Added genuine Real-ESRGAN AnimeVideo-v3 x2 and Real-CUGAN x2 Conservative NCNN models with pinned artifact checksums, Android Vulkan inference, and CPU fallback.
- Added a full compatibility audit for the supplied video model list. Models that need unsupported compute shaders, PyTorch-only stacks, temporal input, or frame-cadence changes remain excluded from live playback.
- Kept AI enhancement SDR-only. When three consecutive NCNN results miss the playback cadence, enhancement pauses and decoded video continues; seeking or switching videos retries it.
- Smoothed enhancement controls by keeping slider motion local until release and throttling model-download progress updates.
- Added regression coverage for slow-result handling and cancellation during multi-file model downloads.

The NCNN models are genuine trained weights. Playback enhancement remains experimental and depends on the Android device's inference speed; the emulator test showed the original video continuing with `AI SLOW` for Real-CUGAN at 1280x720.
