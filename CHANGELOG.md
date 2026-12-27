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
- `:app`: devices screen for Bluetooth scan, connection, and device-profile
  readout (dial-info query), with runtime permission handling.
- Protocol research notes and ADR-0001 (module structure and toolchain).
