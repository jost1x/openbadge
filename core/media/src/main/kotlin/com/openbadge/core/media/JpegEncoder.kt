package com.openbadge.core.media

import java.io.ByteArrayOutputStream
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sqrt

/**
 * Sequential-baseline (SOF0) JPEG encoder with the properties the FitPro
 * algorithm-4 badge requires, as validated by `JpegRules`:
 *
 * - JFIF APP0 present, no ICC.
 * - Chroma sampling 4:4:4 (all components 0x11) — never subsampled.
 * - Declared dimensions are multiples of 8 (MCU-aligned); inputs that are not
 *   get their last row/column replicated and the aligned size is declared.
 * - No progressive scans, no restart markers.
 *
 * Standard ITU-T T.81 Annex K quantization and Huffman tables, scaled by a
 * libjpeg-style quality factor. Float DCT-II; accuracy is irrelevant next to
 * the 240x240 badge panel, determinism and correctness are.
 */
object JpegEncoder {

    /** Encodes [image] at [quality] (1..100). Opaque ARGB; alpha ignored. */
    fun encode(image: ArgbImage, quality: Int = 50): ByteArray {
        require(quality in 1..100) { "quality must be 1..100" }
        require(image.width <= 65_535 && image.height <= 65_535)

        val w8 = alignUp8(image.width)
        val h8 = alignUp8(image.height)

        // Build full-resolution Y/Cb/Cr planes (4:4:4), edge-replicated to w8/h8.
        val planes = buildPlanes(image, w8, h8)

        val quantY = quantTable(quality, LUMA_QUANT)
        val quantC = quantTable(quality, CHROMA_QUANT)

        val huffDcY = HuffmanCode.build(DC_LUMA_BITS, DC_LUMA_VALUES)
        val huffAcY = HuffmanCode.build(AC_LUMA_BITS, AC_LUMA_VALUES)
        val huffDcC = HuffmanCode.build(DC_CHROMA_BITS, DC_CHROMA_VALUES)
        val huffAcC = HuffmanCode.build(AC_CHROMA_BITS, AC_CHROMA_VALUES)

        val out = ByteArrayOutputStream(w8 * h8 / 4)
        out.writeMarker(SOI)
        out.writeSegment(APP0, JFIF_PAYLOAD)
        out.writeSegment(DQT, dqtPayload(0, quantY))
        out.writeSegment(DQT, dqtPayload(1, quantC))
        out.writeSegment(SOF0, sof0Payload(w8, h8))
        out.writeSegment(DHT, dhtPayload(0x00, DC_LUMA_BITS, DC_LUMA_VALUES))
        out.writeSegment(DHT, dhtPayload(0x10, AC_LUMA_BITS, AC_LUMA_VALUES))
        out.writeSegment(DHT, dhtPayload(0x01, DC_CHROMA_BITS, DC_CHROMA_VALUES))
        out.writeSegment(DHT, dhtPayload(0x11, AC_CHROMA_BITS, AC_CHROMA_VALUES))
        out.writeSegment(SOS, SOS_PAYLOAD)

        val bits = BitWriter(out)
        val prevDc = IntArray(3)
        val block = FloatArray(64)
        val quantized = IntArray(64) // zig-zag order

        val mcusX = w8 / 8
        val mcusY = h8 / 8
        for (mcuY in 0 until mcusY) {
            for (mcuX in 0 until mcusX) {
                for (comp in 0 until 3) {
                    extractBlock(planes[comp], w8, mcuX, mcuY, block)
                    forwardDct(block)
                    quantize(block, if (comp == 0) quantY else quantC, quantized)
                    val huffDc = if (comp == 0) huffDcY else huffDcC
                    val huffAc = if (comp == 0) huffAcY else huffAcC
                    encodeBlock(bits, quantized, huffDc, huffAc, prevDc, comp)
                }
            }
        }
        bits.flushToEOI()
        out.writeMarker(EOI)
        return out.toByteArray()
    }

    /** Smallest multiple of 8 that is >= [value]. */
    fun alignUp8(value: Int): Int = (value + 7) and 7.inv()

    // ------------------------------------------------------------------
    // Sampling and color conversion
    // ------------------------------------------------------------------

    /** Y, Cb, Cr planes at aligned size, values already shifted to 0..255 float. */
    private fun buildPlanes(image: ArgbImage, w8: Int, h8: Int): Array<FloatArray> {
        val y = FloatArray(w8 * h8)
        val cb = FloatArray(w8 * h8)
        val cr = FloatArray(w8 * h8)
        for (py in 0 until h8) {
            val sy = minOf(py, image.height - 1)
            for (px in 0 until w8) {
                val sx = minOf(px, image.width - 1)
                val r = image.redAt(sx, sy).toDouble()
                val g = image.greenAt(sx, sy).toDouble()
                val b = image.blueAt(sx, sy).toDouble()
                val i = py * w8 + px
                y[i] = (0.299 * r + 0.587 * g + 0.114 * b).toFloat()
                cb[i] = (-0.168736 * r - 0.331264 * g + 0.5 * b + 128.0).toFloat()
                cr[i] = (0.5 * r - 0.418688 * g - 0.081312 * b + 128.0).toFloat()
            }
        }
        return arrayOf(y, cb, cr)
    }

    /** 8x8 block at MCU (mcuX, mcuY), level-shifted by -128. */
    private fun extractBlock(
        plane: FloatArray,
        w8: Int,
        mcuX: Int,
        mcuY: Int,
        block: FloatArray,
    ) {
        for (row in 0 until 8) {
            val sy = mcuY * 8 + row
            for (col in 0 until 8) {
                val sx = mcuX * 8 + col
                block[row * 8 + col] = plane[sy * w8 + sx] - 128f
            }
        }
    }

    // ------------------------------------------------------------------
    // DCT / quantization
    // ------------------------------------------------------------------

    /** In-place 2-D forward DCT-II (orthonormal) on an 8x8 block. */
    private fun forwardDct(block: FloatArray) {
        // Rows, then columns, using the 1-D transform with cosine matrix.
        dct1d(block, rowMajor = true)
        dct1d(block, rowMajor = false)
    }

    private fun dct1d(block: FloatArray, rowMajor: Boolean) {
        val tmp = FloatArray(8)
        for (line in 0 until 8) {
            for (u in 0 until 8) {
                var sum = 0.0
                for (x in 0 until 8) {
                    val index = if (rowMajor) line * 8 + x else x * 8 + line
                    sum += block[index] * COS[u * 8 + x]
                }
                tmp[u] = sum.toFloat()
            }
            for (u in 0 until 8) {
                val index = if (rowMajor) line * 8 + u else u * 8 + line
                block[index] = tmp[u]
            }
        }
    }

    /** Quantizes natural-order DCT coefficients into zig-zag order. */
    private fun quantize(block: FloatArray, quant: IntArray, outZigZag: IntArray) {
        for (i in 0 until 64) {
            val natural = ZIGZAG[i]
            val value = block[natural] / quant[natural]
            outZigZag[i] = if (value >= 0) (value + 0.5f).toInt() else (value - 0.5f).toInt()
        }
    }

    // ------------------------------------------------------------------
    // Entropy coding
    // ------------------------------------------------------------------

    private fun encodeBlock(
        bits: BitWriter,
        zz: IntArray,
        huffDc: HuffmanCode,
        huffAc: HuffmanCode,
        prevDc: IntArray,
        comp: Int,
    ) {
        // DC: difference coded as (category, low bits).
        val dc = zz[0]
        val diff = dc - prevDc[comp]
        prevDc[comp] = dc
        val dcBits = bitSize(diff)
        bits.write(huffDc.code(dcBits), huffDc.length(dcBits))
        if (dcBits != 0) bits.writeSigned(diff, dcBits)

        // AC: run-length of zeros + (category, low bits), EOB on trailing zeros.
        var run = 0
        for (i in 1 until 64) {
            val value = zz[i]
            if (value == 0) {
                run++
                continue
            }
            while (run > 15) {
                bits.write(huffAc.code(0xF0), huffAc.length(0xF0)) // ZRL
                run -= 16
            }
            val size = bitSize(value)
            val symbol = (run shl 4) or size
            bits.write(huffAc.code(symbol), huffAc.length(symbol))
            bits.writeSigned(value, size)
            run = 0
        }
        if (run > 0) {
            bits.write(huffAc.code(0x00), huffAc.length(0x00)) // EOB
        }
    }

    /** Number of bits needed to represent the magnitude ([ITU T.81]). */
    private fun bitSize(value: Int): Int =
        if (value == 0) 0 else 32 - Integer.numberOfLeadingZeros(abs(value))

    // ------------------------------------------------------------------
    // Segment payloads
    // ------------------------------------------------------------------

    private fun dqtPayload(tableId: Int, quant: IntArray): ByteArray {
        val payload = ByteArray(1 + 64)
        payload[0] = tableId.toByte() // 8-bit precision, table id
        for (i in 0 until 64) {
            payload[1 + i] = quant[ZIGZAG[i]].toByte() // zig-zag order
        }
        return payload
    }

    private fun sof0Payload(width: Int, height: Int): ByteArray =
        byteArrayOf(
            8, // sample precision
            height.usr1(), height.usr2(),
            width.usr1(), width.usr2(),
            3, // components: Y, Cb, Cr — all at sampling 0x11 (4:4:4)
            1, 0x11, 0,
            2, 0x11, 1,
            3, 0x11, 1,
        )

    private fun dhtPayload(tableClassAndId: Int, codeLengths: IntArray, values: IntArray): ByteArray {
        val payload = ByteArray(1 + 16 + values.size)
        payload[0] = tableClassAndId.toByte()
        for (i in 0 until 16) payload[1 + i] = codeLengths[i + 1].toByte()
        values.forEachIndexed { index, value -> payload[17 + index] = value.toByte() }
        return payload
    }

    /**
     * MSB-first bit writer with JPEG byte stuffing (0x00 after 0xFF) inside
     * the entropy-coded segment.
     */
    private class BitWriter(private val out: ByteArrayOutputStream) {
        private var accumulator = 0
        private var bitCount = 0

        fun write(value: Int, length: Int) {
            require(length in 0..16)
            for (i in length - 1 downTo 0) {
                accumulator = (accumulator shl 1) or ((value ushr i) and 1)
                bitCount++
                if (bitCount == 8) flushByte()
            }
        }

        /** Writes the low [length] bits of [value]'s JPEG one's-complement form. */
        fun writeSigned(value: Int, length: Int) {
            val v = if (value < 0) value - 1 else value
            write(v and ((1 shl length) - 1), length)
        }

        fun flushToEOI() {
            // Pad with 1-bits; the 0xFF case is stuffed by flushByte.
            if (bitCount > 0) {
                repeat(8 - bitCount) { write(1, 1) }
            }
        }

        private fun flushByte() {
            out.write(accumulator and 0xFF)
            if ((accumulator and 0xFF) == 0xFF) out.write(0x00)
            accumulator = 0
            bitCount = 0
        }
    }

    /** Canonical Huffman code lookup built from Annex-K (lengths, values). */
    private class HuffmanCode private constructor(
        private val codeOf: IntArray,
        private val lengthOf: IntArray,
    ) {
        fun code(symbol: Int): Int = codeOf[symbol]
        fun length(symbol: Int): Int = lengthOf[symbol]

        companion object {
            fun build(codeLengths: IntArray, values: IntArray): HuffmanCode {
                val codeOf = IntArray(256)
                val lengthOf = IntArray(256)
                var code = 0
                var index = 0
                for (length in 1..16) {
                    repeat(codeLengths[length]) {
                        codeOf[values[index]] = code
                        lengthOf[values[index]] = length
                        code++
                        index++
                    }
                    code = code shl 1
                }
                return HuffmanCode(codeOf, lengthOf)
            }
        }
    }
}

private fun Int.usr1(): Byte = ((this ushr 8) and 0xFF).toByte()
private fun Int.usr2(): Byte = (this and 0xFF).toByte()

private fun ByteArrayOutputStream.writeMarker(marker: Int) {
    write(0xFF)
    write(marker)
}

private fun ByteArrayOutputStream.writeSegment(marker: Int, payload: ByteArray) {
    writeMarker(marker)
    val length = payload.size + 2
    write((length ushr 8) and 0xFF)
    write(length and 0xFF)
    write(payload)
}

// ---------------------------------------------------------------------------
// Tables (ITU-T T.81 Annex K) and constants
// ---------------------------------------------------------------------------

private const val SOI = 0xD8
private const val EOI = 0xD9
private const val DQT = 0xDB
private const val SOF0 = 0xC0
private const val DHT = 0xC4
private const val SOS = 0xDA
private const val APP0 = 0xE0

/** JFIF 1.02, no thumbnail, aspect ratio units. */
private val JFIF_PAYLOAD: ByteArray =
    byteArrayOf(
        'J'.code.toByte(), 'F'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(), 0,
        1, 2, // version 1.02
        0, // units: none (aspect ratio)
        0, 1, 0, 1, // density 1:1
        0, 0, // no thumbnail
    )

private val SOS_PAYLOAD: ByteArray =
    byteArrayOf(
        3, // three components
        1, 0x00, // Y: DC table 0, AC table 0
        2, 0x11, // Cb: DC 1, AC 1
        3, 0x11, // Cr: DC 1, AC 1
        0, 63, 0, // Ss, Se, Ah/Al
    )

/** Zig-zag scan order: zig-zag index -> natural index. */
private val ZIGZAG = intArrayOf(
    0, 1, 8, 16, 9, 2, 3, 10,
    17, 24, 32, 25, 18, 11, 4, 5,
    12, 19, 26, 33, 40, 48, 41, 34,
    27, 20, 13, 6, 7, 14, 21, 28,
    35, 42, 49, 56, 57, 50, 43, 36,
    29, 22, 15, 23, 30, 37, 44, 51,
    58, 59, 52, 45, 38, 31, 39, 46,
    53, 60, 61, 54, 47, 55, 62, 63,
)

private val LUMA_QUANT = intArrayOf(
    16, 11, 10, 16, 24, 40, 51, 61,
    12, 12, 14, 19, 26, 58, 60, 55,
    14, 13, 16, 24, 40, 57, 69, 56,
    14, 17, 22, 29, 51, 87, 80, 62,
    18, 22, 37, 56, 68, 109, 103, 77,
    24, 35, 55, 64, 81, 104, 113, 92,
    49, 64, 78, 87, 103, 121, 120, 101,
    72, 92, 95, 98, 112, 100, 103, 99,
)

private val CHROMA_QUANT = intArrayOf(
    17, 18, 24, 47, 99, 99, 99, 14,
    18, 21, 26, 66, 99, 99, 99, 14,
    24, 26, 56, 99, 99, 99, 99, 14,
    47, 66, 99, 99, 99, 99, 99, 14,
    99, 99, 99, 99, 99, 99, 99, 14,
    99, 99, 99, 99, 99, 99, 99, 14,
    99, 99, 99, 99, 99, 99, 99, 14,
    99, 99, 99, 99, 99, 99, 99, 14,
)

/** Libjpeg-style quality scaling of the Annex-K tables. */
private fun quantTable(quality: Int, base: IntArray): IntArray {
    val scale = if (quality < 50) 5000 / quality else 200 - quality * 2
    return IntArray(64) { i ->
        val value = (base[i] * scale + 50) / 100
        value.coerceIn(1, 255)
    }
}

// Standard Annex-K Huffman tables: counts per code length 1..16 + values.

private val DC_LUMA_BITS = intArrayOf(0, 0, 1, 5, 1, 1, 1, 1, 1, 1, 0, 0, 0, 0, 0, 0, 0)
private val DC_LUMA_VALUES = (0..11).toList().toIntArray()

private val DC_CHROMA_BITS = intArrayOf(0, 0, 3, 1, 1, 1, 1, 1, 1, 1, 1, 1, 0, 0, 0, 0, 0)
private val DC_CHROMA_VALUES = (0..11).toList().toIntArray()

private val AC_LUMA_BITS = intArrayOf(0, 0, 2, 1, 3, 3, 2, 4, 3, 5, 5, 4, 4, 0, 0, 1, 0x7D)
private val AC_LUMA_VALUES = intArrayOf(
    0x01, 0x02, 0x03, 0x00, 0x04, 0x11, 0x05, 0x12,
    0x21, 0x31, 0x41, 0x06, 0x13, 0x51, 0x61, 0x07,
    0x22, 0x71, 0x14, 0x32, 0x81, 0x91, 0xA1, 0x08,
    0x23, 0x42, 0xB1, 0xC1, 0x15, 0x52, 0xD1, 0xF0,
    0x24, 0x33, 0x62, 0x72, 0x82, 0x09, 0x0A, 0x16,
    0x17, 0x18, 0x19, 0x1A, 0x25, 0x26, 0x27, 0x28,
    0x29, 0x2A, 0x34, 0x35, 0x36, 0x37, 0x38, 0x39,
    0x3A, 0x43, 0x44, 0x45, 0x46, 0x47, 0x48, 0x49,
    0x4A, 0x53, 0x54, 0x55, 0x56, 0x57, 0x58, 0x59,
    0x5A, 0x63, 0x64, 0x65, 0x66, 0x67, 0x68, 0x69,
    0x6A, 0x73, 0x74, 0x75, 0x76, 0x77, 0x78, 0x79,
    0x7A, 0x83, 0x84, 0x85, 0x86, 0x87, 0x88, 0x89,
    0x8A, 0x92, 0x93, 0x94, 0x95, 0x96, 0x97, 0x98,
    0x99, 0x9A, 0xA2, 0xA3, 0xA4, 0xA5, 0xA6, 0xA7,
    0xA8, 0xA9, 0xAA, 0xB2, 0xB3, 0xB4, 0xB5, 0xB6,
    0xB7, 0xB8, 0xB9, 0xBA, 0xC2, 0xC3, 0xC4, 0xC5,
    0xC6, 0xC7, 0xC8, 0xC9, 0xCA, 0xD2, 0xD3, 0xD4,
    0xD5, 0xD6, 0xD7, 0xD8, 0xD9, 0xDA, 0xE1, 0xE2,
    0xE3, 0xE4, 0xE5, 0xE6, 0xE7, 0xE8, 0xE9, 0xEA,
    0xF1, 0xF2, 0xF3, 0xF4, 0xF5, 0xF6, 0xF7, 0xF8,
    0xF9, 0xFA,
)

private val AC_CHROMA_BITS = intArrayOf(0, 0, 2, 1, 2, 4, 4, 3, 4, 7, 5, 4, 4, 0, 1, 2, 0x77)
private val AC_CHROMA_VALUES = intArrayOf(
    0x00, 0x01, 0x02, 0x03, 0x11, 0x04, 0x05, 0x21,
    0x31, 0x06, 0x12, 0x41, 0x51, 0x07, 0x61, 0x71,
    0x13, 0x22, 0x32, 0x81, 0x08, 0x14, 0x42, 0x91,
    0xA1, 0xB1, 0xC1, 0x09, 0x23, 0x33, 0x52, 0xF0,
    0x15, 0x62, 0x72, 0xD1, 0x0A, 0x16, 0x24, 0x34,
    0xE1, 0x25, 0xF1, 0x17, 0x18, 0x19, 0x1A, 0x26,
    0x27, 0x28, 0x29, 0x2A, 0x35, 0x36, 0x37, 0x38,
    0x39, 0x3A, 0x43, 0x44, 0x45, 0x46, 0x47, 0x48,
    0x49, 0x4A, 0x53, 0x54, 0x55, 0x56, 0x57, 0x58,
    0x59, 0x5A, 0x63, 0x64, 0x65, 0x66, 0x67, 0x68,
    0x69, 0x6A, 0x73, 0x74, 0x75, 0x76, 0x77, 0x78,
    0x79, 0x7A, 0x82, 0x83, 0x84, 0x85, 0x86, 0x87,
    0x88, 0x89, 0x8A, 0x92, 0x93, 0x94, 0x95, 0x96,
    0x97, 0x98, 0x99, 0x9A, 0xA2, 0xA3, 0xA4, 0xA5,
    0xA6, 0xA7, 0xA8, 0xA9, 0xAA, 0xB2, 0xB3, 0xB4,
    0xB5, 0xB6, 0xB7, 0xB8, 0xB9, 0xBA, 0xC2, 0xC3,
    0xC4, 0xC5, 0xC6, 0xC7, 0xC8, 0xC9, 0xCA, 0xD2,
    0xD3, 0xD4, 0xD5, 0xD6, 0xD7, 0xD8, 0xD9, 0xDA,
    0xE2, 0xE3, 0xE4, 0xE5, 0xE6, 0xE7, 0xE8, 0xE9,
    0xEA, 0xF2, 0xF3, 0xF4, 0xF5, 0xF6, 0xF7, 0xF8,
    0xF9, 0xFA,
)

/** Orthonormal 8-point DCT cosine matrix, [u * 8 + x]. */
private val COS: FloatArray = FloatArray(64).also { table ->
    val c = FloatArray(8) { u -> if (u == 0) sqrt(0.125f) else sqrt(0.25f) }
    for (u in 0 until 8) {
        for (x in 0 until 8) {
            table[u * 8 + x] = (c[u] * cos((2 * x + 1) * u * Math.PI / 16.0)).toFloat()
        }
    }
}
