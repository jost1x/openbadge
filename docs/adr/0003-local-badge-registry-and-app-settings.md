# ADR-0003: Local badge registry and app settings

- Status: accepted
- Date: 2026-12-27

## Context

OpenBadge needs to manage more than one badge, let the user choose a transfer
target, and keep a local display name for each badge. App-wide appearance and
language preferences also need to survive process restarts. The app remains
offline-first and must not connect to a badge without a user action.

## Decision

- Store selected badge addresses, advertised names, local aliases, theme and
  language preferences in AndroidX Preferences DataStore in the app process.
- Identify saved entries by the BLE address observed during discovery and
  show that address in the device list and device settings.
- Query each badge's screen profile and free space when the user connects.
  Do not treat a stored profile as current device state.
- Selecting a saved or nearby badge is an explicit user action. Do not connect
  to saved badges automatically at app startup.
- Keep registry and settings persistence in `:app` until another feature needs
  a shared storage boundary; do not add a storage module for these preferences.

## Consequences

- Users can keep per-badge names and a transfer destination across restarts
  without an account or network service.
- Forgetting a badge removes its local address and alias from OpenBadge. It
  does not change Android Bluetooth bonding state.
- Theme and language settings are app-local; notification controls open the
  Android app notification settings because foreground transfer notifications
  are governed by Android.
- BLE addresses may be device-specific or private. A changed address appears
  as a new nearby badge and may require the user to save it again.
