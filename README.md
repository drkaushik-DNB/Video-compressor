# Video Compressor

Native Android app (Kotlin, Jetpack Compose, Media3 Transformer, Room) that compresses one video or a whole folder of videos on the phone, one by one, using the phone's hardware encoder. Built from the "VideoCompress Pro" blueprint.

## Features
- Pick videos from the gallery, from files, or a whole folder (optionally with subfolders); filters for size, hidden files, duplicates and already-compressed files.
- Presets tab: Maximum saving, Balanced, Fastest, High quality, your own saved presets, and target sizes (10/16/25/50 MB).
- Video tab: quality / target size / bitrate, H.264 / H.265 / AV1 (only if the phone has the encoder), hardware or software encoder, VBR/CBR (only if supported), resolution (original, 4K, 2K, 1080p, ¾, 720p, 540p, 480p, custom), prevent upscaling, frame rate, keyframe interval, HDR keep / convert to SDR.
- Audio tab: remove audio, bitrate (original or 64–320k AAC), sample rate, mono/stereo, volume 0–200%.
- Live size estimate, and a "Test 10 s" button that compresses the first 10 seconds and shows the real size and speed.
- Background queue in a foreground service: pause, resume, skip, cancel, retry; waits on low battery, when not charging (optional) or when the phone is hot; survives the app being closed (resume from the app).
- Output: Movies/VideoCompressor or any folder you choose, original name + suffix, keep both or replace, keep folder structure, validates each file before marking it done, originals never changed.
- History with play, share, delete copy, retry, and CSV report export. Device screen lists the phone's encoders.

## Build
GitHub Actions builds a debug APK on every push to `main` (Actions tab → latest run → Artifacts). The full build log is saved to the `ci-logs` branch.
