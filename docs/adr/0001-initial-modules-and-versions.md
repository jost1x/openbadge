# ADR-0001: Initial module structure and toolchain versions

Date: 2026-12-26
Status: accepted (provisional for v0.1.0)

## Context

OpenBadge targets v0.1.0: connect a BG02 over BLE and transfer one still image.
`PROMPT.md` sketches a large module tree; `AGENTS.md` requires the smallest
structure that supports the current milestone and forbids empty/speculative
modules. Dependency versions must be real, pinned, and mutually compatible.

## Decision

### Modules created now

| Module | Kind | Responsibility |
|--------|------|----------------|
| `:app` | Android app | Compose shell, DI graph, screens |
| `:core:common` | Android lib | Coroutine dispatchers/scope (DI) |
| `:core:protocol` | **Pure Kotlin JVM** | FitPro framing, dial upload, status/dial-info parsing, JPEG rule validation. No Android, no BLE deps |
| `:core:bluetooth` | Android lib | Transport boundary (`BadgeTransport`/`BadgeConnection`), GATT UUIDs, in-memory fake. Nordic binding lives here once written |
| `:core:designsystem` | Android lib | M3 theme |
| `build-logic` | Convention plugins | Shared Android/Compose/Hilt/JVM config |

Deferred until justified: `domain`, `data`, `feature/*`, `core:media`,
`core:native-codecs`, `core:database`, `core:datastore`, `core:navigation`,
`core:testing`. They will be introduced when a concrete responsibility
(transfer engine, encoder, persistence) needs them, not before.

Rationale: protocol is the highest-risk, hardware-independent logic and is pure
Kotlin so it is fast to test. Bluetooth is quarantined behind an interface so
the transfer engine can be developed and tested against the fake before the
Nordic beta API is bound.

### Toolchain (verified available 2026-12-26)

- Gradle 9.9.4 (wrapper), AGP 9.5.3, minSdk 26.
- **compileSdk/targetSdk 36, not 37:** the newest AndroidX/Compose releases
  (core 1.19+, Compose 1.12+/material3 1.5+, lifecycle 2.11+ -compose) declare
  `minCompileSdk=37` in their AAR metadata, but `android-37` is not released
  as a stable platform package (only dated `android-canary-*` builds). Pinning
  a canary is not acceptable for a project targeting F-Droid/Play, so the
  catalog holds the **latest versions whose `minCompileSdk <= 36`**, verified
  per artifact by reading `aar-metadata.properties`. When android-37 becomes a
  stable package, bumping compileSdk + these libraries is a one-line change.
- Kotlin 2.4.21, KSP 2.3.16 (KSP2 line, versioned independently; supports
  Kotlin >= 2.0), Hilt 2.61. Kotlin is capped at 2.4.x: Hilt 2.61's bundled
  kotlin-metadata-jvm refuses metadata 2.5.0, while Nordic beta13 needs >= 2.4.
- `build-logic/convention` compiles with the external Kotlin JVM plugin
  (same catalog version, 2.4.21) plus `kotlin-sam-with-receiver` instead of
  the embedded `kotlin-dsl` compiler: Gradle's embedded Kotlin metadata cannot
  read the KSP/KGP plugin jars the convention code links against.
- Compose BOM 2026.06.01 (Compose 1.11.4, Material3 1.4.0). Newer BOMs pull
  Compose 1.12/1.13 or Material3 1.5, which require compileSdk 37.
- Nordic Kotlin BLE **2.0.0-beta13** (the version named in PROMPT.md; confirmed
  on Maven Central 2026-12-10). Constraint discovered during the first build:
  beta13 artifacts carry Kotlin **2.4.0** metadata, so the project compiler
  must be >= 2.4.x.
  - Workaround: beta13 transitively pulls `no.nordicsemi.kotlin:log-android:1.2.0`
    whose AAR metadata demands compileSdk 37. The root build forces
    `log(-android):1.1.0` (minCompileSdk 36, same library series, used only
    for Nordic's internal log sinks). Revisit when android-37 is stable or
    when a Nordic release drops the 37 requirement.
- JVM unit tests: JUnit 5 (Jupiter 5.14.5) + kotlin-test; AndroidX test/JUnit4
  reserved for instrumented tests later.

### Navigation note

`PROMPT.md` mandates Navigation 3; the latest `navigation3-runtime` is still
alpha (1.3.0-alpha07). v0.1.0 ships one screen and needs no navigation; when
multi-screen navigation lands, this choice will be revisited (Nav3 alpha vs
stable Navigation 2.9.x) in its own ADR.

## Consequences

- Small, honest structure; the tree can grow into the PROMPT.md shape without
  rewrites: protocol code is framework-free, transport is behind an interface.
- Risk accepted: Nordic beta API churn; mitigated by isolating it to a single
  module and by keeping the fake transport as the test reference.
