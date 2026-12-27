# Changelog

All notable changes to OpenBadge are documented here.
The format follows [Keep a Changelog](https://keepachangelog.com/), and this
project adheres to [Semantic Versioning](https://semver.org/).

## [Unreleased]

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
- Protocol research notes and ADR-0001 (module structure and toolchain).
- **Hardware validation (2026-12-27):** a still image upload completed and
  rendered on the user's physical BG02, confirming framing, dial-info
  parsing, JPEG 4:4:4 rules, acknowledgement flow, and byte-sum semantics.
