# BG02 / FitPro dial transfer protocol notes

Independent Kotlin implementation notes for the FitPro watch-theme (WatchTheme3)
picture-push path used by BG-series eBadges (BG02 / LJ733 board family).

**Sources** (research material, not code sources — see licensing note below):

- `T-REX-XP/superband-web-client-rnd` `docs/protocol/gatt.md`, `framing.md`,
  `dial-upload.md` (fetched 2026-12-26).
- Behavior documented for the SuperBand Android app
  (`WatchTheme3Tools` / `WatchThemeTransferManager`).

**Licensing note:** the reference repository does not declare an open-source
license. No code was copied; this is an independent implementation from
documented wire behavior, as required by `AGENTS.md`.

## Verification levels

Each item is tagged:

- **[DOC]** — documented by the reference protocol docs.
- **[HW-OTHER]** — observed on reference-hardware variants (BJ-1, BG-series
  logs quoted in the docs) but **not yet on a physical BG02 by us**.
- **[ASSUMED]** — reconstruction detail that must be confirmed on the target
  device before being trusted.

## Transport (GATT)

- **[DOC]** UART service `7E400001-B5A3-F393-E0A9-E50E24DCCA9D`,
  write `…400002`, notify `…400003`; discovery accepts any `7E4*…CCA9D`.
  **Must still be verified via GATT discovery at runtime.**
- **[DOC]** App requests MTU 512. Battery via standard `0x180F`/`0x2A19`.

## FitPro short frame

- **[DOC]** `CD | lenBE(=5+payloadLen) | module | 01 | cmd | payloadLenBE | payload`
- Vectors:
  - dial-info request → `CD 00 05 20 01 02 00 00`
  - legacy pair → `CD 00 06 12 01 0A 00 01 02`
- No frame CRC; CRC-32 only for file bodies in other dialects (unused here).
- Big-endian throughout; UTF-8 strings.

## Dial-info response (`0x20` / cmd 2)

- **[DOC/HW-OTHER]** Layout: screenType(1), grade(1), width(2 BE), height(2 BE),
  mchModel(1-len + ascii), mainModel(1-len + ascii), config(1), algorithm(1),
  then best-effort trailing fields incl. `shortPkg` chunk hint.
  Trailing-field offsets are **[ASSUMED]**; width/height/algorithm are the
  fields that drive encoding and will be validated against the BG02.
- Documented algorithms: `4` → baseline JFIF JPEG **4:4:4**; `3` → JieLi BR35
  (RU50, ETC2); `0`/other → JieLi BR28 (RU30, RGB565 RLE).

## Upload sequence (`0x1F`) — hardware-confirmed 2026-12-27

- **[HW-VERIFIED]** Confirmed end-to-end on the user's BG02 with the pure-Kotlin
  JPEG encoder: START → ACK 1000 → per-chunk DATA → ACK 1000+n → FINISH
  (byteSum) → status 2 → image rendered on the badge.
- **[DOC]** Blob = `u32BE(len) || encodedImage`.

- **[DOC]** Blob = `u32BE(len) || encodedImage`.
- **[DOC]** START (`0x1F`/2) payload 17 B: `u32BE dialId(5538)`, `u8 dialType`
  (0 resource / 1 AVI / 2 JPEG), `u8 flags(0x08 custom-bg)`, RGB(3),
  `u32BE fileSize`, `0000 0000` trailer → wait status **1000** (strict, 15 s).
- **[DOC]** DATA (`0x1F`/1): `u16BE seq(1-based) || chunk || u32BE byteSum(seq||chunk)`;
  wait **1000+seq** after each. Chunk ≈ `min(shortPkg||5000, maxWrite-14)`.
  One whole CD frame per GATT write (mid-frame splits produced ACK-then-black
  on BJ-1: **[HW-OTHER]**).
- **[DOC]** FINISH (`0x1F`/3): `u32BE byteSum(entire blob)` → wait status **2**.
- **[DOC]** `byteSum` = unsigned byte sum into u32 (no CRC in the dial path).

## Status codes (`0x20`/cmd 1 replies, u32BE)

- **[DOC/HW-OTHER]** `1000+n` chunk ACK; `100_000_000+N` out-of-storage
  ("1","0",freeBytes; observed on BG02: `06 01 E4 AC` → 786,348 B free);
  `2` success; `1`,`3`–`9` errors (verify fail, battery, charging, storage,
  theme limit, duplicate, id-not-found, too-frequent).

## JPEG rules (algorithm 4)

- **[DOC + HW-VERIFIED 2026-12-27]** A baseline SOF0, JFIF, all-0x11 sampling,
  MCU-multiple-of-8 JPEG produced by the pure-Kotlin `:core:media` encoder was
  accepted and rendered by the badge at q50 — confirming the rule set matters
  and is satisfiable.

- **[DOC]** SOF0 baseline (no progressive), JFIF APP0 present, all component
  sampling factors `0x11` (4:4:4), width/height multiples of 8, no ICC.
- Android's `Bitmap.compress` does not guarantee 4:4:4 → controlled encoding
  is required; per ADR-0002 OpenBadge uses its own pure-Kotlin `JpegEncoder`
  (verified: its output renders on the badge).

## Device facts (BG02)

All entries are from the user's physical unit `90:AA:E6:9E:EF:1B`.

- **[HW-VERIFIED 2026-12-26]** The badge answers the dial-info query parsed by
  `:core:protocol` with **240×240**, **algorithm 4 (JPEG baseline 4:4:4)**,
  short-pkg hint **5000 B**; the free-space query (`0x20`/cmd 4) returned
  **413,696 B**. Connection, UART discovery (`7E400001/2/3`), and both requests
  work over the Nordic Kotlin BLE 2.0.0-beta13 transport.
- **[HW-VERIFIED 2026-12-27]** A full still-image upload succeeded
  end-to-end: blob `u32BE(len) || JPEG`, START (dialId 5538, dialType 2, flags
  0x08) → ACK 1000 → per-chunk DATA → ACK 1000+seq → FINISH (byteSum) → status
  2, and the badge displayed the image. This validates the entire
  `:core:protocol` + `:core:transfer` interpretation against physical firmware,
  including byte-sum semantics and one-frame-per-write framing.
- **[HW-VERIFIED 2026-12-27]** `dialType` 1 (MJPEG/AVI) is not only accepted:
  the badge **plays the animation** — a two-frame red/blue AVI at 2 fps
  visibly alternated colors. This confirms the video/GIF dial push path
  (module 0x1F, same start/data/finish sequence; only the blob and dialType
  byte differ from a still image), unblocking v0.2.0.
- **[HW-VERIFIED 2026-12-27]** Error paths: uploading while charging returns
  terminal status `4` and the app surfaces it; unplug-and-retry succeeds.
  Cancelling mid-transfer leaves the badge responsive (no frozen dial); per
  protocol rules the interrupted upload is not resumable and must be restarted.
- Consequences: the still-image encoder path is **JPEG only** (no JieLi codec
  needed for this unit); a 240×240 q≈50 JPEG fits free space comfortably, and
  short AVI animations do too (budget must still be checked per file).
- Still open on hardware: reboot/display behavior after a completed upload;
  whether all BG02 units report algorithm 4 (query the profile, never assume).

## Open questions to close on hardware

1. ~~Exact dial-info trailing field offsets on BG02 firmware (`shortPkg`).~~
   Closed for this unit: parsed value 5000 is coherent with the Android
   default hint; parser confirmed over the air.
2. ~~Whether the unit reports algorithm 4 (JPEG) vs 3/0 (JieLi codecs).~~
   Closed: this unit reports **algorithm 4**.
3. ~~Reboot/display behavior after a completed upload.~~ Closed for this unit:
   the image displays after a completed upload (no manual reboot reported).
4. Real max GATT payload (beta: `maximumWriteValueLength`). *(open — will be
   read at connect time during the transfer slice)*
