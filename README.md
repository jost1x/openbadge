# OpenBadge

Offline-first, open-source Android app for eBadge devices (starting with the
**BG02**), built with Kotlin, Jetpack Compose, Material 3, and Nordic Kotlin
BLE Library 2.0.

- No accounts, no backend, no telemetry, no ads. All processing stays on-device.
- Current milestone: **v0.1.0** — prepare and transfer a still image to a
  physical BG02 over Bluetooth LE.
- License: [MIT](LICENSE). See [PROMPT.md](PROMPT.md) for the project brief
  and [AGENTS.md](AGENTS.md) for contributor/agent guidance.

## Status (v0.1.0 in progress)

| Area | State |
|------|-------|
| FitPro protocol framing (`:core:protocol`) | Implemented, unit-tested |
| BLE transport boundary + fake (`:core:bluetooth`) | Interface + fake ready; Nordic binding next |
| Image pipeline (crop/scale/JPEG 4:4:4) | Planned (NDK + libjpeg-turbo) |
| Transfer engine + UI screens | Planned |

Protocol findings (with verification levels against hardware) live in
[`docs/protocol/bg02-fitpro.md`](docs/protocol/bg02-fitpro.md). Architectural
decisions are recorded in [`docs/adr/`](docs/adr/).

## Requirements

- JDK 17+
- Android SDK with platform 36 and build-tools 36.x
- Android Studio (optional; the Gradle build works from the CLI)

## Build

```bash
./gradlew :core:protocol:test          # protocol unit tests (pure JVM)
./gradlew :app:assembleDebug           # debug APK
```

## Repository layout

Small by design; modules are added when a milestone needs them (see
ADR-0001):

```text
app/                 Compose shell, DI, screens
core/common/         Coroutines/DI base
core/protocol/       FitPro protocol (pure Kotlin, Android-free)
core/bluetooth/      BLE transport boundary + fake (Nordic behind it)
core/designsystem/   Material 3 theme
build-logic/         Gradle convention plugins
docs/                Protocol notes, ADRs
gradle/              Version catalog (libs.versions.toml)
```
