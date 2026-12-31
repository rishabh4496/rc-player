# RC Player v0.5.1-beta8

- Preserve the `AI SLOW` state when the strength slider changes for the same NCNN model. Inference stays clearly marked as paused until seeking or changing models retries it.
- Align padded NCNN tile inputs to the model's required dimension multiple. Real-CUGAN now handles odd-sized right and bottom edge tiles by extending the replicated edge pixel before inference.
- Added regression coverage for the paused-state decision and compile-time checks for NCNN tile dimension alignment.

Real-CUGAN and Real-ESRGAN playback enhancement remain experimental. Inference speed depends on the device; this does not claim real-time enhancement on hardware that cannot meet the frame cadence.
