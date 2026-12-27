# AGENTS.md

Guidance for AI agents and contributors working on OpenBadge.

## Language

- Write source code comments, documentation, and commit messages in English.
- Reply to the user in the language they used.
- Keep technical claims precise. Label assumptions, simulated results, and behavior not verified on physical hardware.
- Do not claim FitPro or BG02 compatibility without evidence from the protocol documentation, an authorized capture, or a physical device.

## Response format

- Lead with the outcome in one sentence. Do not restate the request or add filler.
- For implementation work, include these sections in order:
  1. **Problem:** what was missing or broken and the cause, when applicable.
  2. **Change:** what changed and why, with file paths.
  3. **Verification:** exact commands run and observed results. Mark unverified claims clearly.
- Add **Alternatives** or **Follow-up** only when a real trade-off or open decision needs explanation.
- Close with a one-line status (for example, `Status: ready for review.`).
- Do not report checks as passing unless they were run and their result was observed.

## Project scope

- OpenBadge is an offline-first, native Android app for eBadge devices, starting with the BG02.
- The immediate milestone is v0.1.0: prepare and transfer a still image to a physical BG02. Do not implement later roadmap features prematurely.
- Do not add accounts, a backend, telemetry, advertising, or unnecessary network access.
- Do not implement firmware updates or send commands for protocols the target device does not support.
- Keep changes focused on OpenBadge. Do not modify the reference project or other repositories as part of this work.

## Technical direction

- Use Kotlin, Jetpack Compose, Material 3, and Coroutines. Keep the required technology choices separate from the still-provisional module and folder arrangement.
- Treat the architecture and folder layout in `PROMPT.md` as an initial proposal, not an approved or final design.
- Before creating modules or layers, inspect the current code and identify the concrete responsibility, dependency boundary, or build need they address. Prefer the smallest structure that supports the current milestone.
- Apply Clean Architecture, MVVM, Repository Pattern, and unidirectional data flow as the intended design approach, but do not map each pattern to a separate module or require the proposed `domain`, `data`, and `feature` folders unless concrete boundaries justify them.
- Keep domain and protocol logic independent of Android where practical. Keep BLE library details behind the Bluetooth transport boundary; use Nordic Kotlin BLE Library 2.0 as the BLE library, except for a demonstrated technical need approved by the user.
- Follow the configured Gradle Kotlin DSL and version catalog. Verify dependency availability and compatibility before pinning versions; do not introduce dynamic versions.
- Add modules only for responsibilities needed by the current implementation. Avoid empty modules and speculative abstractions.
- Keep UI state immutable and move database, media processing, and Bluetooth work out of composables and the main thread.
- Preserve the minSdk 26 target and check native dependency compatibility, including 16 KB memory page requirements, when adding native code.

## Protocol and interoperability

- Treat `PROMPT.md` as the project brief, not as proof that a protocol detail has been verified against hardware.
- Use the referenced `T-REX-XP/superband-web-client-rnd` repository and its protocol documentation as technical research material. Its license is not declared in the brief: do not copy its code unless a compatible license or explicit permission is confirmed. Prefer an independent Kotlin implementation from documented behavior.
- Verify service and characteristic UUIDs through GATT discovery. Query the device profile instead of assuming all BG02 units share the same dimensions or encoding algorithm.
- Keep packet serialization, framing, byte order, checksums, and FitPro acknowledgements explicit and testable. Distinguish successful GATT writes from device-level acceptance.
- Do not report a transfer as complete until the corresponding final device acknowledgement has been received.
- Keep protocol claims traceable to documentation, test vectors, authorized captures, or observed hardware behavior. Clearly distinguish fake/mock testing from physical-device validation.
- Do not use arbitrary delays as the primary synchronization mechanism.

## Media and transfers

- Validate image dimensions, format, and encoded size against the queried device profile before transfer.
- Process media off the main thread and manage bitmap, file, and native resources carefully.
- Keep media encoding separate from the transfer engine where practical.
- Model transfer states, progress, cancellation, timeouts, disconnects, and device errors explicitly.
- Allow at most one active transfer per device. Do not assume interrupted transfers can resume.
- Use a foreground service for an active transfer when required by Android lifecycle rules; stop it when the transfer ends.
- Do not advertise unfinished functionality as available in the UI.

## Privacy and security

- Request only permissions needed for the current feature and handle Android-version differences.
- Validate imported media and bound memory and storage use.
- Do not connect automatically to unknown devices.
- Do not store unnecessary credentials, keys, or personal data. Keep local secrets and user media out of tracked files and logs.
- Avoid logging media contents, sensitive device data, or secrets.

## Tests and verification

- Add focused tests for protocol framing, byte order, checksums, profile parsing, encoding validation, transfer state transitions, acknowledgements, timeouts, and cancellation as those features are implemented.
- Prefer fake implementations and Nordic BLE Mock for automated BLE tests. State clearly when a result is simulated.
- For a behavior change, run the relevant configured checks and tests when available; report the exact commands and outcomes.
- Verify physical-device behavior separately. A successful build or mock test does not establish BG02 interoperability.
- Do not invent build targets or commands. Inspect the Gradle tasks and repository configuration first.

## Commits

- Use [Conventional Commits](https://www.conventionalcommits.org/) in English: `<type>(<scope>): <imperative summary>`.
- Allowed types: `build`, `chore`, `ci`, `docs`, `feat`, `fix`, `perf`, `refactor`, `revert`, `style`, and `test`.
- Start the summary in lowercase, keep it under 72 characters, and omit the trailing period.
- Keep one responsibility per commit. Explain behavior, persistence, protocol, or data-format changes in the commit body.
- Do not create or publish a remote repository, release an APK, or change a third-party repository without user authorization.

## Repository layout

- The folder tree in `PROMPT.md` is illustrative and may change after architecture work. Do not create it wholesale or treat it as a requirement.
- Introduce modules when a clear boundary, independent build/configuration need, or testability benefit justifies the added complexity. Revisit the structure as the app grows.
- Record consequential architecture choices and their trade-offs in an ADR when the repository has an ADR location; do not create process or documentation scaffolding for minor choices.
- Keep project documentation and protocol notes in their established locations once those locations exist.
- Do not assume a module, check, CI workflow, or build command exists until it is present in the repository.
