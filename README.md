# OpenBadge

Offline-first, open-source Android app for eBadge devices (starting with the
**BG02**), built with Kotlin, Jetpack Compose, Material 3, and Nordic Kotlin
BLE Library 2.0.

- No accounts, no backend, no telemetry, no ads. All processing stays on-device.
- Current milestone: **v0.5.0** — creative text, QR codes, and procedural
  patterns that can be saved and transferred like imported media.
- License: [MIT](LICENSE). See [PROMPT.md](PROMPT.md) for the project brief
  and [AGENTS.md](AGENTS.md) for contributor/agent guidance.

## Status (v0.5.0 in progress)

Still-image transfer and animated GIF preparation/upload are available. On
2026-12-27, the user's physical BG02 confirmed profile readout (240×240,
algorithm 4), still-image upload and rendering, MJPEG/AVI animation playback,
charging rejection (status 4), and safe cancellation. The user has also
confirmed that sending GIFs works. The GIF decoder is covered by tests using
Pillow-generated inputs; this is separate from the physical AVI playback check.

| Area | State |
|------|-------|
| FitPro protocol framing (`:core:protocol`) | Implemented, unit-tested, **verified on physical BG02** |
| BLE transport (Nordic Kotlin BLE 2.0, `:core:bluetooth`) | Implemented, **verified on physical BG02** |
| Device scan + profile readout screen | **Working on hardware** (240×240, algorithm 4, free space) |
| Image pipeline (crop/scale/JPEG 4:4:4) | Done (`:core:media`, Pillow cross-checked) |
| Transfer engine | Done (`:core:transfer`), unit-tested |
| Still-image transfer UI | Done, **verified on physical BG02** |
| GIF → MJPEG/AVI pipeline and transfer | Done; AVI playback **verified on physical BG02**, GIF sending confirmed by user |
| Video segment import and frame extraction | Implemented; user confirmed sending works in the app, physical-device validation not recorded |
| Device navigation and local badge selection | Multiple badge addresses and aliases are stored on-device; each target connects only after user selection |
| Local media library | Room catalog; imported files are copied to private app storage, with favorites, transfer history, prepared cache and cache cleanup |
| Creative sources | Custom text, offline QR codes, and three procedural patterns are saved to the local library and use the existing preparation/transfer pipeline |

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
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Device flow:

1. Grant the Bluetooth (and notification) permission; the BG02 appears while
   scanning.
2. Tap it to connect and read the profile: screen size, image algorithm,
   chunk hint, free space. (Confirmed on the user's unit: 240×240,
   algorithm 4 = JPEG 4:4:4, 5000 B hint, ~404 KB free.)
3. "Elegir imagen" → pick a photo or animated GIF. Photos are cropped/resized
   and encoded as badge-ready JPEGs; GIFs are converted to a size-limited
   MJPEG/AVI animation. The preview shows the byte size and frame count.
4. "Enviar a la insignia" → the engine runs START → chunked DATA with strict
   per-chunk acknowledgements → FINISH, with live progress in the app and in
   the notification; success only when the device answers status `2`.

What to observe for the docs: does the image appear on the badge, and does
the flow complete without `charging`/`no space`/timeout errors? Anything else
you see (black dial, partial image, stuck progress) is protocol feedback.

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
