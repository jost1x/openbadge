# Contributing to OpenBadge

Thanks for your interest in improving OpenBadge!

## Ground rules

- The app is **offline-first**: no accounts, no backend, no telemetry, no ads.
- Keep changes focused on the current milestone (see `PROMPT.md` roadmap and
  `README.md` status). Do not add speculative modules, features, or
  dependencies.
- Protocol claims must be traceable to documentation, authorized captures, or
  observed hardware behavior. Mark anything unverified clearly
  (`docs/protocol/bg02-fitpro.md` uses explicit verification tags).
- Do not copy code from the reference research repositories unless a
  compatible license is confirmed. Prefer independent implementations from
  documented behavior.

## Environment

- JDK 21 (Gradle toolchain), Android SDK with platform 36 / build-tools 36.
- Android Studio or a recent Gradle distribution (wrapper provided).

## Checks before opening a pull request

```bash
./gradlew :core:protocol:test   # pure-Kotlin protocol unit tests
./gradlew test                  # all unit tests
./gradlew :app:assembleDebug    # debug build
```

## Commits

Conventional Commits in English: `<type>(<scope>): <imperative summary>`,
types: `build`, `chore`, `ci`, `docs`, `feat`, `fix`, `perf`, `refactor`,
`revert`, `style`, `test`. Summary in lowercase, ≤ 72 characters, no trailing
period. One responsibility per commit.

## Architecture decisions

Consequential choices are recorded as ADRs under `docs/adr/`. Open an issue
first for changes that affect module boundaries, dependencies, or the wire
protocol.
