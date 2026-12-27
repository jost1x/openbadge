package com.openbadge.core.protocol

/**
 * Validation of an encoded JPEG against the firmware rules the reference
 * `JpegRulesChecker` + TurboJPEG (subsample=0) enforce for algorithm-4 badges.
 *
 * A transfer is refused or renders black if these are violated, so encoding
 * results must pass [validate] before being sent. This is parser logic only;
 * producing a compliant 4:4:4 stream requires a controlled encoder (native
 * libjpeg-turbo), which is out of scope for this module.
 */
object JpegRules {
    /** Reasons a JPEG is not compatible with the dial (algorithm 4) path. */
    sealed interface Rejection {
        data object NotJpeg : Rejection
        data object MissingJfif : Rejection
        data class UnsupportedSof(val marker: Int) : Rejection
        data object NotBaseline : Rejection

        /** Progressive or non-4:4:4 sampling on any component. */
        data object ChromaNot444 : Rejection
        data class McuMismatch(val width: Int, val height: Int) : Rejection
    }

    /**
     * Returns null when [jpeg] satisfies all rules, otherwise the first
     * [Rejection] found.
     */
    fun validate(jpeg: ByteArray): Rejection? {
        if (jpeg.size < 4 || (jpeg[0].toInt() and 0xFF) != 0xFF || (jpeg[1].toInt() and 0xFF) != 0xD8) {
            return Rejection.NotJpeg
        }

        var sawJfif = false
        var sofMarker = -1
        var width = 0
        var height = 0
        var components = 0
        val sampling = IntArray(4)

        var i = 2
        while (i + 1 < jpeg.size) {
            if ((jpeg[i].toInt() and 0xFF) != 0xFF) {
                i++
                continue
            }
            var marker = jpeg[i + 1].toInt() and 0xFF
            // Skip fill 0xFF bytes.
            while (marker == 0xFF && i + 2 < jpeg.size) {
                i++
                marker = jpeg[i + 1].toInt() and 0xFF
            }

            // Standalone markers without a length field.
            if (marker == 0x01 || marker in 0xD0..0xD9) {
                i += 2
                if (marker == 0xD9) break // EOI
                continue
            }

            if (i + 3 >= jpeg.size) break
            val segmentLen = jpeg.u16BE(i + 2)
            val segmentStart = i + 4
            if (segmentStart + segmentLen - 2 > jpeg.size) break

            when {
                marker == 0xE0 -> {
                    // APP0 "JFIF\0"
                    if (segmentLen >= 7 &&
                        jpeg[segmentStart] == 'J'.code.toByte() &&
                        jpeg[segmentStart + 1] == 'F'.code.toByte() &&
                        jpeg[segmentStart + 2] == 'I'.code.toByte() &&
                        jpeg[segmentStart + 3] == 'F'.code.toByte()
                    ) {
                        sawJfif = true
                    }
                }

                marker == 0xC0 || marker == 0xC1 || marker == 0xC2 -> {
                    sofMarker = marker
                    if (segmentLen >= 8) {
                        height = jpeg.u16BE(segmentStart + 1)
                        width = jpeg.u16BE(segmentStart + 3)
                        components = jpeg[segmentStart + 5].toInt() and 0xFF
                        for (c in 0 until minOf(components, 4)) {
                            val o = segmentStart + 6 + c * 3
                            if (o + 2 < segmentStart + segmentLen) sampling[c] = jpeg[o + 1].toInt() and 0xFF
                        }
                    }
                }
            }

            if (marker == 0xDA) break // Start Of Scan: stop header parsing.
            i = segmentStart + segmentLen - 2
        }

        if (sofMarker == -1) return Rejection.NotBaseline
        // SOF0 = baseline. SOF1 = extended. SOF2 = progressive.
        if (sofMarker == 0xC2) return Rejection.UnsupportedSof(sofMarker)
        if (sofMarker != 0xC0) return Rejection.NotBaseline
        if (!sawJfif) return Rejection.MissingJfif

        // 4:4:4 => every component has sampling factor 0x11.
        for (c in 0 until minOf(components, 4)) {
            if (sampling[c] != 0x11) return Rejection.ChromaNot444
        }

        // 4:4:4 MCU is 8x8: width and height must be multiples of 8.
        if (width % 8 != 0 || height % 8 != 0) return Rejection.McuMismatch(width, height)

        return null
    }
}
