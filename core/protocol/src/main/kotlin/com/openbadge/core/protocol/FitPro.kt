package com.openbadge.core.protocol

/**
 * FitPro watch-theme (WatchTheme3) protocol constants.
 *
 * Values are taken from the documented protocol behavior of the reference
 * web client (T-REX-XP/superband-web-client-rnd, docs/protocol) and the
 * observable SuperBand app behavior it describes. See docs/protocol/bg02-fitpro.md
 * for sources and what remains hardware-verified vs assumed.
 */
object FitPro {
    /** Start marker of every UART frame. */
    const val PACKET_START: Int = 0xCD

    /** Dial data plane module (start / data / finish commands). */
    const val DIAL_MODULE: Int = 0x1F

    /** Dial info / status module (info, status, free-space queries). */
    const val DIAL_INFO_MODULE: Int = 0x20

    /** Legacy MyWatch probe module (identity info). */
    const val LEGACY_MODULE: Int = 0x1A

    /** Dial id used by SuperBand for custom picture push. */
    const val PICTURE_DIAL_ID: Int = 5538

    /** Commands on [DIAL_MODULE]. */
    object DialCmd {
        const val DATA: Int = 1
        const val START: Int = 2
        const val FINISH: Int = 3
    }

    /** Commands on [DIAL_INFO_MODULE]. */
    object InfoCmd {
        const val STATUS: Int = 1
        const val INFO: Int = 2

        /** Free-space query (`getDialWatchRemainSpace`). */
        const val REMAIN_SPACE: Int = 4
    }

    /** Chunk ACK band: status = STATUS_BASE + seq (seq 0 → start accepted). */
    const val STATUS_CHUNK_BASE: Int = 1000

    /** Storage-full band: 100_000_000 + N encodes "{1}{0}{freeBytes}". */
    const val STATUS_MEMORY_BAND_START: Int = 100_000_000
    const val STATUS_MEMORY_BAND_END: Int = 200_000_000

    /** Terminal status codes. */
    const val STATUS_VERIFICATION_FAILED: Int = 1
    const val STATUS_SUCCESS: Int = 2
    const val STATUS_BATTERY_LOW: Int = 3
    const val STATUS_CHARGING: Int = 4
    const val STATUS_INSUFFICIENT_STORAGE: Int = 5
    const val STATUS_THEME_LIMIT: Int = 6
    const val STATUS_DUPLICATE_UPGRADE: Int = 7
    const val STATUS_THEME_NOT_FOUND: Int = 8
    const val STATUS_TOO_FREQUENT: Int = 9

    /**
     * Fixed overhead of a dial DATA frame around the image chunk:
     * CD(1) + len(2) + module/version/cmd(3) + payloadLen(2) + seq(2) + sum(4).
     */
    const val DATA_FRAME_OVERHEAD: Int = 14

    /** Default chunk hint when the device profile does not report shortPkg. */
    const val DEFAULT_CHUNK: Int = 5000

    /** Timeout waiting for the strict `1000` start acknowledgement. */
    const val ACK_TIMEOUT_MS: Long = 15_000

    /** Interval between status polls while waiting for a chunk ACK. */
    const val ACK_POLL_INTERVAL_MS: Long = 5_000

    /** Frame header size: start marker + 2-byte length field. */
    const val HEADER_SIZE: Int = 3
}
