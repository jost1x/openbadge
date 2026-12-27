# ADR-0002: pure-Kotlin JPEG 4:4:4 encoder; transport boundary moved to the pure module

Date: 2026-12-27
Status: accepted

## Context

The user's physical BG02 reports image **algorithm 4** (baseline JFIF JPEG,
chroma 4:4:4, MCU multiple of 8; see `docs/protocol/bg02-fitpro.md`). Android's
`Bitmap.compress` cannot guarantee 4:4:4 or JFIF layout, so a controlled
encoder is required before image transfer ships.

`PROMPT.md` originally envisioned libjpeg-turbo via NDK/CMake/JNI. That needs a
~2 GB NDK install, native build maintenance, 16 KB page compliance checks, and
larger APKs. The user explicitly approved deviating from that stack line and
implementing a minimal baseline encoder in Kotlin instead.

Separately, the transfer engine must be unit-testable without Android
(AGENTS.md: explicit, testable state model). The transport *interfaces*
(`BadgeConnection`/`BadgeTransport`) and `FitProLink` had no Android
dependencies, but lived in the Android module `:core:bluetooth`.

## Decision

1. **Encoder**: implement a small sequential-baseline (SOF0) JPEG encoder in
   pure Kotlin inside `:core:media`, producing JFIF APP0 + 4:4:4 sampling +
   8-aligned dimensions directly (no subsampling at all), then validate every
   output with `JpegRules` (already unit-tested) before transfer. Quality is
   controlled via quantization tables. No NDK, no JNI, no third-party binary.
   - Trade-off accepted: slightly larger files and less optimal Huffman tables
     than libjpeg-turbo. Irrelevant for 240x240 (tens of KB against ~404 KB
     free space on the verified unit).
   - If quality/size ever proves insufficient, libjpeg-turbo can be introduced
     later without touching callers: the contract is "bytes that pass JpegRules".
2. **Module layout**: `BadgeConnection`, `BadgeTransport`, `DiscoveredDevice`,
   `FitProLink`, and the fake live in the pure-Kotlin `:core:protocol` under
   `com.openbadge.core.protocol.transport` (fake published only via
   `java-test-fixtures`). `:core:bluetooth` keeps only the Nordic/Native
   implementation and DI. New pure JVM module `:core:transfer` hosts
   `DialUploader`, the acknowledgement-driven upload state machine, tested
   end-to-end against a simulated BG02 dial device that re-verifies framing,
   sequence numbers, and byte-sums on every write.

## Consequences

- Three pure-JVM modules now (`protocol`, `transfer`, and `media` when it
  lands) run their unit tests with zero Android tooling cost.
- The engine never reports success before the device's terminal status `2`, and
  only polls `0x20`/cmd 1 when an expected ACK is overdue (no arbitrary delay
  synchronization).
- Deviation from PROMPT.md's multimedia stack is documented here and approved
  by the project owner on 2026-12-27.
