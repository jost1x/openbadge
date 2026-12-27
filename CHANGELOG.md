# Changelog

All notable changes to OpenBadge are documented here.
The format follows [Keep a Changelog](https://keepachangelog.com/), and this
project adheres to [Semantic Versioning](https://semver.org/).

## [Unreleased]

### Added
- Project scaffold: Gradle multi-module build, version catalog, convention
  plugins, Android app shell with Compose + Hilt, Spanish/English strings.
- `:core:protocol`: FitPro dial-upload framing, dial-info/status parsing, JPEG
  rule validation, and unit tests based on documented protocol vectors.
- `:core:bluetooth`: BLE transport boundary plus Nordic Kotlin BLE 2.0-backed
  implementation (scan, connect, UART discovery) and an in-memory fake for
  unit tests.
- `:app`: devices screen for Bluetooth scan, connection, and device-profile
  readout (dial-info query), with runtime permission handling.
- Protocol research notes and ADR-0001 (module structure and toolchain).
