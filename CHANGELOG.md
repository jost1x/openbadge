# Changelog

All notable changes to OpenBadge are documented here.
The format follows [Keep a Changelog](https://keepachangelog.com/), and this
project adheres to [Semantic Versioning](https://semver.org/).

## [Unreleased]

### Added
- App: choosing an animated GIF now decodes it with the pure-Kotlin engine,
  plans it to the dial size within the device's free-space budget, and uploads
  it as an MJPEG/AVI dial through the existing foreground service; the preview
  shows the first frame and the frame/byte counts.
- `:core:media`: pure-Kotlin GIF87a/89a decoder (global/local color tables,
  transparency, interlacing, disposal methods) producing composited
  `AnimationFrame`s, and `BadgeAnimationPreparation`: a reusable animation
  engine that normalizes frames to the dial size, resamples variable delays to
  a constant fps, caps duration, and degrades quality/fps to fit a byte budget.
  Decoder verified against Pillow-generated GIFs.
- `MjpegAviWriter` in `:core:media`: pure-Kotlin MJPEG-in-AVI (RIFF) container
  with strict structural tests that re-parse the emitted file (headers,
  per-frame `00dc` chunks, even alignment, `idx1` offsets).
- `:core:transfer`: generic blob upload split into `uploadImage` /
  `uploadAnimation` (`dialType` 1); test asserting the AVI dial type in the
  START frame.
- App: experimental "send 2-frame test animation" probe to verify on physical
  hardware whether the BG02 firmware plays AVI dials (the documented app path
  exists, but playback was never hardware-confirmed).

## [0.1.0] - 2026-12-27

First functional release. A still image can be prepared on-device and
transferred to a physical BG02, which displays it; error paths (charging,
cancel) verified on hardware.

### Added
- Project scaffold: Gradle multi-module build, version catalog, convention
  plugins, Android app shell with Compose + Hilt, Spanish/English strings.
- `:core:protocol`: FitPro dial-upload framing, dial-info/status parsing, JPEG
  rule validation, transport boundary interfaces, and unit tests based on
  documented protocol vectors. The in-memory fake transport ships as test
  fixtures only.
- `:core:bluetooth`: Nordic Kotlin BLE 2.0-backed transport implementation
  (scan, connect, UART discovery) plus Hilt wiring.
- `:core:transfer`: acknowledgement-driven dial upload state machine (START →
  per-chunk ACK → FINISH → terminal status), unit-tested end-to-end against a
  simulated BG02 device that re-verifies framing, sequences, and byte-sums.
- `:core:media`: pure-Kotlin baseline JPEG encoder with JFIF APP0 and 4:4:4
  sampling (MCU-aligned), ARGB image model with center-crop, box-filter
  resize, and 90-degree rotation, plus `BadgeImagePreparation` which encodes
  to exact dial dimensions and re-validates output against `JpegRules`.
  Encoder output cross-checked with an independent decoder (Pillow): a solid
  200/30/30 image round-trips to the exact color.
- `:app`: devices screen for Bluetooth scan, connection, and device-profile
  readout (dial-info query), image picker + preview, and badge upload via a
  `connectedDevice` foreground service with progress and cancellation.
- Localized firmware status messages (charging, low battery, theme limit, …).
- Protocol research notes (`docs/protocol/bg02-fitpro.md`) with hardware
  verification tags, ADR-0001 (module structure and toolchain) and ADR-0002
  (pure-Kotlin JPEG encoder decision).

### Verified on hardware (user's BG02, 2026-12-27)
- Profile readout: 240×240, algorithm 4 (JPEG 4:4:4), chunk hint 5000 B,
  413,696 B free.
- Full image upload: strict START/ACK/DATA/ACK/FINISH/status-2 sequence and
  correct rendering on the badge.
- Charging badge rejected with status 4; cancelling mid-transfer leaves the
  badge responsive.
