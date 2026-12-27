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
| BLE transport (Nordic Kotlin BLE 2.0, `:core:bluetooth`) | Implemented, **verified on physical BG02** |
| Device scan + profile readout screen | **Working on hardware** (240×240, algorithm 4, free space) |
| Image pipeline (crop/scale/JPEG 4:4:4) | Encoder + transforms done (`:core:media`, PIL cross-checked) |
| Transfer engine | Done (`:core:transfer`), unit-tested; awaiting physical upload test |
| Transfer UI (picker → prepare → send) | Next |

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

## Try it on a phone (hardware check)

```bash
adb install app/build/outputs/apk/debug/app-debug.apk
```

Expected v0.1.0 hardware behavior:

1. The app asks for the Bluetooth permission and starts scanning.
2. The BG02 appears in the list by its advertised name (e.g. "BG02").
3. Tapping it connects, discovers the UART service, and shows the device
   profile: screen dimensions, image algorithm, chunk hint, free space.

No image transfer yet — that is the next milestone. What you observe here
closes the protocol items tagged `[ASSUMED]` in
[`docs/protocol/bg02-fitpro.md`](docs/protocol/bg02-fitpro.md); please note the
reported algorithm (JPEG vs JieLi) because it determines the encoder that
comes next.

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
