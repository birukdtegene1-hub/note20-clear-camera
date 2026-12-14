# Camera (`note20-clear-camera`)

A lightweight, dependency-free Camera2 app (**Camera**, package `local.phoenix.clearcamera`) built specifically to bypass a hardware/HAL crash on the **Samsung Galaxy Note20 Ultra (`SM-N986N`)** when the `5×` periscope telephoto module (`S5K3M5`, camera ID `52`) fails in `vendor.samsung.hardware.camera.provider@4.0-service_64` (`CSLAcquireDeviceHW` / `SIGABRT`) and breaks the stock Samsung Camera app on logical rear ID `20`.

**Camera** leaves firmware, bootloader, Knox, user data, and the stock Samsung Camera untouched, and strictly restricts `CameraManager.openCamera` to the healthy physical sensors:
- **`0` — Main wide (`1×`, plus `1×–8×` smooth digital zoom)**
- **`2` — Ultrawide (`0.5×`)**
- **`1` — Front selfie**

Logical IDs `20` / `21` and failing telephoto `52` are never enumerated or opened.

## Features

- **Camera Icon & Modern Animated UI:** Adaptive vector Camera launcher icon (`Camera`), spring button feedback, animated `ShutterButton` morphing (Photo ↔ Video ↔ Recording), swipe-up/down viewfinder flip, and sliding white-pill mode strip (`NIGHT | VIDEO | PHOTO | PORTRAIT | MORE`) plus `[ <MODE> ✕ ]` pill in sub-modes.
- **Full Stock Feature Parity (on healthy lenses):**
  - **Aspect Ratios & Video Quality:** `3:4`, `9:16`, `1:1`, `Full` photo ratios; `4K UHD` (`3840×2160`) / `FHD` (`1080p`) video; optional **HEVC (H.265)** encoding; **OIS + Video EIS stabilization**; `120 fps` / `240 fps` Slow Motion (1080p/720p); Time Lapse & Highlights.
  - **Pro Mode + DNG RAW:** 7 live circular controls (`Reset`, `ISO`, `1/s`, `EV`, `AF`, `WB`, `AE Metering` — Matrix/Center/Spot) with live `Auto` ISO/shutter telemetry, expandable tick-mark slider, 16-bin live histogram, and optional **DNG RAW + JPEG** dual capture (`DngCreator`).
  - **Tap-to-Focus, EV Drag & AE/AF Lock:** Tap to focus/meter with an on-screen vertical brightness (`EV`) slider; long-press to toggle `AE/AF LOCK`.
  - **Burst Shots, Self-Timer & Floating Shutter:** Hold shutter in `PHOTO` for rapid burst capture (`BURST N`); `2s` / `5s` / `10s` self-timer countdown with rear torch cue; movable **Floating Shutter** button anywhere on screen.
  - **Video Pause & Snapshot:** Pause/resume mid-recording (`MediaRecorder.pause/resume`) and snap still photos while recording.
  - **Face Detection, Level & Portrait Bokeh:** Live hardware `STATISTICS_FACES` boxes, face-aware Portrait blur center, horizon & overhead flat-lay spirit level, `Save selfies as previewed`, optional `Galaxy Note20 Ultra` timestamp watermark, shutter sounds (`MediaActionSound`), haptics, and configurable Volume-key actions.
  - **Continuous Bidirectional Panorama:** One-tap start/stop with locked AE/AWB, gyroscope + optical tracking (`Stitch.trackShift`), live mini stitched strip HUD, and feathered optical-center blending (`PanoramaSession`).
  - **3-Column `MORE` Mode Grid:** Translucent dark-glass overlay for `PRO`, `PANO`, `FOOD`, `MOVIE`, `SLO-MO`, `TIME-LAPSE`, `NIGHT`, `SLO-MO 8×`, `HIGHLIGHTS`, `SPORTS`, `MONO`, and `EXPERT RAW` (if installed).
- Media saves directly to `DCIM/Camera` via `MediaStore`.

## Build & Verification

Requires Android SDK build-tools `35.0.0`, platform `android-35` (`$HOME/.local/share/android-sdk`), and JDK 17+.

```bash
# Build and sign ClearCamera-v6.apk (generates a local keystore if absent)
bash lens/build.sh

# Verify APK metadata, permissions, camera ID allowlist, and scripts
python3 verify-build.py
python3 test-update.py

# Compile and run pure-Java mode & panorama stitch tests
tmpd=$(mktemp -d)
javac --release 17 -d "$tmpd" lens/src/Mode.java lens/src/Stitch.java lens/test/ModeTest.java
java -ea -cp "$tmpd" local.phoenix.clearcamera.ModeTest
rm -rf "$tmpd"
```

## ADB Install / Update (Note20 Ultra `SM-N986N`)

```bash
# Interactive install/upgrade on primary user 0
bash update-clear-camera.sh

# Verify recent CameraService events only touch IDs 0, 1, or 2
bash verify-clear-camera.sh
```
