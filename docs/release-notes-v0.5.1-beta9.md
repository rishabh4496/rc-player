# RC Player v0.5.1-beta9

- Serialize NCNN model loading, inference, and teardown through one process-wide worker. The emulator exposed an OpenMP affinity abort when successive videos created independent NCNN workers.
- Keep the `AI SLOW` state visible after changing strength for the same paused model.
- Align padded NCNN edge tiles to the model's required dimension multiple so odd-sized Real-CUGAN inputs remain valid.
- Added regression coverage for worker serialization and the paused inference warning.

Real-CUGAN and Real-ESRGAN playback enhancement remain experimental. On the tested emulator, Real-CUGAN processed 1280x720 frames in 0.39-1.66 seconds. The player keeps video playback running and pauses AI when inference cannot meet playback cadence.
