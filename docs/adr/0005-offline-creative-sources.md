# ADR 0005: Offline creative media sources

- Status: accepted
- Date: 2026-12-27

## Context

v0.5 needs to create simple badge-ready content without sending user text or
links to a service. Generated content should enter the same local library and
preparation path as imported media.

## Decision

Render text and procedural patterns locally with Android graphics. Generate QR
matrices with ZXing Core, pinned to version 3.6.0. Rendered sources are saved
as PNG files in private storage and registered in the existing Room library;
the normal dimension validation, preparation cache, preview, and transfer
workflow handles them after generation.

## Consequences

- No account or network access is needed for content generation.
- QR text is limited to 512 characters, custom display text to 120 characters.
- The generated PNG remains in the user's local library until deleted.
- Animation generation and richer editing controls remain separate follow-up
  work in the creative phase.
