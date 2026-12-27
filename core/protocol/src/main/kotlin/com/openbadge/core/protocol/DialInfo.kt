package com.openbadge.core.protocol

/**
 * Screen/device profile reported by the badge in response to a dial-info query
 * (`0x20`/cmd 2). Dimensions and image algorithm must always be read from the
 * device — never assumed per model.
 *
 * @property width dial width in pixels (big-endian in the response).
 * @property height dial height in pixels.
 * @property algorithm image algorithm: `4` = JPEG 4:4:4, `3` = JieLi BR35/RU50,
 *   `0`/other = JieLi BR28/RU30.
 * @property shortPkgLength logical chunk size hint reported by the device
 *   (0 when absent).
 * @property screenType raw screen type byte.
 * @property grade raw screen grade byte.
 * @property mchModel and @property mainModel device model strings (best effort).
 *
 * Note: the exact byte layout of the optional trailing fields is a
 * best-effort reconstruction from the reference client and has NOT been fully
 * verified against BG02 hardware. Width/height/algorithm drive encoding and
 * must be confirmed on the physical device before trusting a transfer.
 */
data class DialInfo(
    val width: Int,
    val height: Int,
    val algorithm: Int,
    val shortPkgLength: Int = 0,
    val screenType: Int = 0,
    val grade: Int = 0,
    val mchModel: String = "",
    val mainModel: String = "",
) {
    /** Image algorithm reported by the device. */
    val imageAlgorithm: ImageAlgorithm
        get() = when (algorithm) {
            4 -> ImageAlgorithm.JPEG_444
            3 -> ImageAlgorithm.JIELI_BR35
            else -> ImageAlgorithm.JIELI_BR28
        }

    /** Dial content type byte to use for a still-image push. */
    val jpeg: Boolean get() = algorithm == 4

    companion object {
        /**
         * Parses a dial-info response payload. Returns null when the payload is
         * too short or reports non-positive dimensions.
         */
        fun parse(payload: ByteArray): DialInfo? {
            // Minimum: screenType(1) grade(1) width(2) height(2) mchLen(1) ...
            if (payload.size < 10) return null
            val screenType = payload[0].toInt() and 0xFF
            val grade = payload[1].toInt() and 0xFF
            val width = payload.u16BE(2)
            val height = payload.u16BE(4)
            if (width <= 0 || height <= 0) return null

            var offset = 6
            // mchModel: length-prefixed.
            val mchLen = payload[offset++].toInt() and 0xFF
            if (offset + mchLen > payload.size) return null
            val mchModel = payload.decodeAscii(offset, offset + mchLen)
            offset += mchLen

            // mainModel: length-prefixed.
            if (offset >= payload.size) return fallback(screenType, grade, width, height, mchModel)
            val mainLen = payload[offset++].toInt() and 0xFF
            if (offset + mainLen + 2 > payload.size) {
                return fallback(screenType, grade, width, height, mchModel)
            }
            val mainModel = payload.decodeAscii(offset, offset + mainLen)
            offset += mainLen

            val algorithm = if (offset + 1 < payload.size) payload[offset + 1].toInt() and 0xFF else 0

            // Trailing optional fields (best effort): customer, pictureNums,
            // themeVersion, shortPkg.
            var shortPkg = 0
            val i6 = offset
            val i12 = i6 + 5
            if (i12 < payload.size) {
                val customerLen = payload[i12].toInt() and 0xFF
                val i13 = i12 + customerLen
                if (payload.size >= i13 + 6) shortPkg = payload.u16BE(i13 + 4)
            }

            return DialInfo(
                width = width,
                height = height,
                algorithm = algorithm,
                shortPkgLength = shortPkg,
                screenType = screenType,
                grade = grade,
                mchModel = mchModel,
                mainModel = mainModel,
            )
        }

        private fun fallback(
            screenType: Int,
            grade: Int,
            width: Int,
            height: Int,
            mchModel: String,
        ) = DialInfo(
            width = width,
            height = height,
            algorithm = 0,
            screenType = screenType,
            grade = grade,
            mchModel = mchModel,
        )
    }
}

/** Image encoding algorithms documented for the FitPro dial path. */
enum class ImageAlgorithm {
    /** Baseline JFIF JPEG, chroma 4:4:4, MCU multiple of 8. */
    JPEG_444,

    /** JieLi BR35 / RU50 packed resource (ETC2 RGBA8 or RGB565+alpha RLE). */
    JIELI_BR35,

    /** JieLi BR28 / RU30 packed resource (RGB565 RLE). */
    JIELI_BR28,
}

/**
 * A dial-upload status reply. Device replies are `u32BE` codes mapped here the
 * way the reference SDK interprets them.
 */
sealed interface DialStatus {
    /** `1000 + seq`: start accepted (seq 0) or chunk [seq] accepted. */
    data class Ack(val seq: Int) : DialStatus

    /** `2`: transfer verified successfully by the device. */
    data object Success : DialStatus

    /** `100_000_000 + N` band: out of storage; [freeBytes] if decodable. */
    data class OutOfStorage(val freeBytes: Long?) : DialStatus

    /** Small terminal error codes (1, 3..9). */
    data class Error(val code: Int, val reason: String) : DialStatus

    /** Anything not matching a documented band. */
    data class Unknown(val code: Long) : DialStatus

    companion object {
        /** Parses a status reply payload: `u32BE` at offset 0. */
        fun parse(payload: ByteArray): DialStatus? {
            if (payload.size < 4) return null
            return decode(payload.u32BE(0))
        }

        /** Maps a raw numeric status code to a [DialStatus]. */
        fun decode(code: Long): DialStatus = when {
            code in 1000 until FitPro.STATUS_MEMORY_BAND_START.toLong() ->
                Ack((code - FitPro.STATUS_CHUNK_BASE).toInt())

            code in FitPro.STATUS_MEMORY_BAND_START.toLong() until FitPro.STATUS_MEMORY_BAND_END.toLong() -> {
                // Encoded as "1" "0" <freeBytes> when the second digit is 0.
                val s = code.toString()
                if (s.length >= 2 && s[1] == '0') OutOfStorage(s.substring(2).toLongOrNull())
                else OutOfStorage(null)
            }

            code == FitPro.STATUS_SUCCESS.toLong() -> Success
            code == FitPro.STATUS_VERIFICATION_FAILED.toLong() ->
                Error(code.toInt(), "verification failed")

            code in FitPro.STATUS_BATTERY_LOW.toLong()..FitPro.STATUS_TOO_FREQUENT.toLong() ->
                Error(code.toInt(), messageFor(code.toInt()))

            else -> Unknown(code)
        }

        fun messageFor(code: Int): String = when (code) {
            1 -> "verification failed"
            2 -> "upgrade success"
            3 -> "battery too low"
            4 -> "device is charging; unplug power and retry"
            5 -> "insufficient storage space"
            6 -> "theme count limit exceeded"
            7 -> "duplicate upgrade"
            8 -> "theme id not found"
            9 -> "upgrade too frequent; wait and retry"
            else -> "unknown status $code"
        }
    }
}

/** Legacy `0x1A` probe responses (device identity). */
object LegacyIdentity {
    /** Key 10 response: 6-byte BD_ADDR, e.g. "AA:BB:CC:DD:EE:FF". */
    fun parseMac(payload: ByteArray): String? {
        if (payload.size != 6) return null
        return payload.joinToString(":") { (it.toInt() and 0xFF).toString(16).padStart(2, '0').uppercase() }
    }

    /** Key 12 response: `u8 len || ASCII name` (e.g. "BG02"). */
    fun parseName(payload: ByteArray): String? {
        if (payload.size < 2) return null
        val len = payload[0].toInt() and 0xFF
        if (len != payload.size - 1) return null
        return payload.decodeAsciiOrNull(1, payload.size)
    }
}

/** Free-space reply (`0x20`/cmd 4): u64BE when present, else u32BE. */
fun parseRemainSpace(payload: ByteArray): Long? {
    if (payload.isEmpty()) return null
    return when {
        payload.size >= 8 -> {
            var v = 0L
            for (i in 0 until 8) v = (v shl 8) or (payload[i].toLong() and 0xFF)
            v
        }

        payload.size >= 4 -> payload.u32BE(0)
        else -> null
    }
}

/** True when a GAP name looks like a FitPro/Baji badge that speaks the dial path. */
fun looksLikeFitProBadge(name: String?): Boolean {
    if (name.isNullOrEmpty()) return false
    return name.startsWith("BJ", ignoreCase = true) ||
        name.startsWith("DG", ignoreCase = true) ||
        name.startsWith("BG", ignoreCase = true) ||
        name.contains("BadgeOK", ignoreCase = true) ||
        name.contains("SuperBand", ignoreCase = true) ||
        Regex("_V\\d").containsMatchIn(name)
}

private fun ByteArray.decodeAscii(from: Int, to: Int): String =
    decodeAsciiOrNull(from, to) ?: ""

private fun ByteArray.decodeAsciiOrNull(from: Int, to: Int): String? {
    if (from > to || to > size) return null
    val sb = StringBuilder()
    for (i in from until to) {
        val c = this[i].toInt() and 0xFF
        if (c < 0x20 || c > 0x7E) return null
        sb.append(c.toChar())
    }
    return sb.toString().ifEmpty { null }
}
