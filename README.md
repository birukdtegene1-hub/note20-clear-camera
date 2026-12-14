# Clear Camera (`note20-clear-camera`)

A lightweight, dependency-free Camera2 app built specifically to bypass a hardware/HAL crash on the **Samsung Galaxy Note20 Ultra (`SM-N986N`)** when the `5×` periscope telephoto module (`S5K3M5`, camera ID `52`) fails in `vendor.samsung.hardware.camera.provider@4.0-service_64` (`CSLAcquireDeviceHW` / `SIGABRT`) and breaks the stock Samsung Camera app on logical rear ID `20`.

**Clear Camera** leaves firmware, bootloader, Knox, user data, and the stock Samsung Camera untouched, and strictly restricts `CameraManager.openCamera` to the healthy physical sensors:
- **`0` — Main wide (`1×`, plus `1×–8×` smooth digital zoom)**
- **`2` — Ultrawide (`0.5×`)**
- **`1` — Front selfie**

Logical IDs `20` / `21` and failing telephoto `52` are never enumerated or opened.

## Features

- **Modern Animated Camera UI:** Spring button feedback, animated `ShutterButton` morphing (Photo ↔ Video ↔ Recording), and a sliding white-pill mode carousel (`NIGHT | VIDEO | PHOTO | PORTRAIT | MORE`) that transitions into a `[ <MODE> ✕ ]` pill in sub-modes.
- **3-Column `MORE` Mode Grid:** Translucent full-viewfinder overlay (`PRO`, `PANO`, `FOOD`, `MOVIE`, `SLO-MO`, `TIME-LAPSE`, `NIGHT`, `SLO-MO 8×`, `HIGHLIGHTS`, `SPORTS`, `MONO`, plus quick launcher for Samsung `EXPERT RAW` if installed).
- **Continuous Bidirectional Panorama:** One-tap start/stop with `CONTROL_AE_LOCK` + `CONTROL_AWB_LOCK`, `SensorManager` gyroscope + gradient optical shift tracking (`Stitch.trackShift` / `Stitch.refineOffset`), live mini stitched strip HUD, vertical horizon guidance, and optical-center feathered `LinearGradient` stitching (`PanoramaSession`).
- **Live Pro Deck & Ruler:** 6 circular live controls (`Reset`, `ISO`, `1/s`, `EV`, `AF`, `WB`) with an expandable cyan tick-mark slider and a live 16-bin luminance histogram overlay.
- **Expandable Zoom Ruler & Tap-to-Focus:** Floating `0.5× | 1× | 2× | 5× | ⊕` pills with smooth `ValueAnimator` zoom transitions, continuous `0.5×–8.0×` tick-mark scrubber, pinch-to-zoom, 3×3 rule-of-thirds grid toggle, and animated tap-to-focus/meter reticle.
- **Photo & Video Modes:** `HDR AUTO`/`OFF`, Flash (`Auto`/`On`/`Off`), `4K UHD` (`3840×2160` on rear `0`/`2`) / `1080p` video, `120 fps` / `240 fps` slow motion, time lapse, highlights, portrait, food, night, monochrome, and sports. Media saves directly to `DCIM/ClearCamera` via `MediaStore`.

## Build & Verification

Requires Android SDK build-tools `35.0.0`, platform `android-35` (`$HOME/.local/share/android-sdk`), and JDK 17+.

```bash
# Build and sign ClearCamera-v5.apk (generates a local debug/release keystore if absent)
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
