# ADR 0004: Room-backed local media library

- Status: accepted
- Date: 2026-12-27

## Context

The v0.4 media library needs stable catalog entries, favorite state, transfer
history, and prepared-file cache metadata. Picker URIs may not remain usable
after the app leaves the picker flow, and the app must continue to work offline.

## Decision

Use Room in the Android app for catalog, history, and cache metadata. Copy
selected media into private app storage during import, with a 128 MiB per-file
limit. Store prepared badge payloads and PNG previews in a separate private
cache directory. Deleting a library item also removes its prepared cache.

Keep these Android persistence details in the app rather than adding a module:
the first consumer is the app UI and foreground transfer service, and a new
module would add build boundaries without an independent platform or test need.

## Consequences

- Library items remain available offline and do not depend on persisted picker
  URI grants.
- The app owns a second copy of imported media until the user deletes it.
- Prepared payloads can be reused for the same media, display dimensions, and
  video segment; users can clear cached data from the media screen.
- Transfer history is local and limited to the most recent 100 records.
