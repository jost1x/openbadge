package com.openbadge.core.media

/** One composited, full-canvas frame of an animation with its display time. */
data class AnimationFrame(
    val image: ArgbImage,
    val durationMs: Int,
)

/**
 * Minimal GIF87a/89a decoder in pure Kotlin (no Android), so GIF frame
 * extraction is unit-testable on the JVM and shared by animated sources.
 *
 * Supports global/local color tables, transparency, interlacing, and
 * graphics-control disposal (keep / restore background / restore previous),
 * emitting fully composited opaque [AnimationFrame]s.
 *
 * Hardened for untrusted input: magic checks, sub-block bounds, dimension and
 * palette caps, frame-count guard, and LZW chain validation.
 */
object GifDecoder {

    class GifFormatException(message: String) : IllegalArgumentException(message)

    private const val MAX_DIMENSION = 4096
    private const val MAX_FRAMES = 512

    fun decode(bytes: ByteArray): List<AnimationFrame> {
        if (bytes.size < 13) throw GifFormatException("too short")
        val magic = String(bytes, 0, 6, Charsets.ISO_8859_1)
        if (magic != "GIF87a" && magic != "GIF89a") throw GifFormatException("not a GIF")

        val p = Cursor(bytes, 6)
        val width = p.readU16()
        val height = p.readU16()
        if (width <= 0 || height <= 0 || width > MAX_DIMENSION || height > MAX_DIMENSION) {
            throw GifFormatException("bad screen size ${width}x$height")
        }
        val packed = p.readU8()
        // LSD order: width, height, packed, backgroundIndex, aspect — THEN the
        // global color table.
        val backgroundIndex = p.readU8()
        p.readU8() // pixel aspect ratio (ignored)
        val global = if ((packed and 0x80) != 0) p.readColorTable(2 shl (packed and 0x07)) else null
        val background = global?.getOrNull(backgroundIndex) ?: BLACK

        var canvas = IntArray(width * height) { background }
        val frames = ArrayList<AnimationFrame>()
        var disposal = 0
        var transparent = -1
        var delayCs = 10

        while (true) {
            when (val block = p.readU8()) {
                0x3B -> {
                    if (frames.isEmpty()) throw GifFormatException("no image blocks")
                    return frames
                }

                0x21 -> {
                    val label = p.readU8()
                    val body = p.readSubBlocks()
                    if (label == 0xF9 && body.isNotEmpty() && body[0].size >= 4) {
                        val gce = body[0]
                        // GCE data: [packed, delayLow, delayHigh, transparentIdx]
                        val flags = gce[0].toInt() and 0xFF
                        disposal = (flags shr 2) and 0x07
                        transparent = if ((flags and 0x01) != 0) gce[3].toInt() and 0xFF else -1
                        delayCs = (gce[1].toInt() and 0xFF) or ((gce[2].toInt() and 0xFF) shl 8)
                    }
                }

                0x2C -> {
                    if (frames.size >= MAX_FRAMES) throw GifFormatException("frame limit")
                    val left = p.readU16()
                    val top = p.readU16()
                    val iw = p.readU16()
                    val ih = p.readU16()
                    if (iw <= 0 || ih <= 0 || left < 0 || top < 0 ||
                        left + iw > width || top + ih > height
                    ) {
                        throw GifFormatException("image region out of bounds")
                    }
                    val imgPacked = p.readU8()
                    val local = if ((imgPacked and 0x80) != 0) {
                        p.readColorTable(2 shl (imgPacked and 0x07))
                    } else {
                        null
                    }
                    val interlace = (imgPacked and 0x40) != 0
                    val palette = local ?: global ?: throw GifFormatException("no color table")
                    val previous = if (disposal == 3) canvas.copyOf() else null

                    val rows = lzwDecode(p, iw, ih, interlace)
                    composite(canvas, width, height, left, top, rows, palette, transparent)
                    frames += AnimationFrame(
                        ArgbImage(width, height, canvas.copyOf()),
                        (if (delayCs > 0) delayCs else 10) * 10,
                    )
                    when (disposal) {
                        2 -> for (y in top until top + ih) for (x in left until left + iw) {
                            canvas[y * width + x] = background
                        }
                        3 -> previous?.let { canvas = it }
                    }
                }

                else -> throw GifFormatException("bad block 0x${block.toString(16)}")
            }
        }
    }

    // ------------------------------------------------------------------
    // LZW (standard GIF variant, all state local)
    // ------------------------------------------------------------------

    private fun lzwDecode(p: Cursor, iw: Int, ih: Int, interlace: Boolean): Array<IntArray> {
        val minCodeSize = p.readU8()
        if (minCodeSize < 2 || minCodeSize > 8) throw GifFormatException("bad LZW min size")
        val data = joinBlocks(p.readSubBlocks())

        val clearCode = 1 shl minCodeSize
        val endCode = clearCode + 1

        val out = Array(ih) { IntArray(iw) }
        val rowMap = if (interlace) INTERLACE_ROW_ORDER_CACHE.get(ih) else null

        val bits = BitReader(data)
        var px = 0
        var py = 0
        fun writePixel(value: Int) {
            if (px >= iw) { px = 0; py++ }
            if (py >= ih) return
            val row = rowMap?.getOrNull(py) ?: py
            if (row in 0 until ih) out[row][px] = value
            px++
        }

        // Canonical tables: for a code >= clearCode, prefix[code] is the prior
        // code and suffix[code] the appended index; first[code] is the run's
        // leading index (needed for KWK).
        val prefix = IntArray(4096).apply { fill(-1) }
        val suffix = IntArray(4096)
        val stack = IntArray(4096)

        var codeSize = minCodeSize + 1
        var nextCode = endCode + 1
        var prev = -1

        while (true) {
            val code = bits.read(codeSize)
            if (code == -1 || code == endCode) return out
            if (code == clearCode) {
                codeSize = minCodeSize + 1
                nextCode = endCode + 1
                prev = -1
                continue
            }
            var sp = 0
            if (code >= nextCode) {
                // KWKW: sequence = decode(prev) followed by first(prev).
                if (prev == -1) throw GifFormatException("LZW code before prev")
                var walk = prev
                while (walk >= clearCode) {
                    stack[sp++] = suffix[walk]
                    walk = prefix[walk]
                    if (walk < 0) throw GifFormatException("LZW chain broken")
                }
                stack[sp++] = walk
                val firstOfPrev = stack[sp - 1] // root = leading symbol
                stack[sp++] = firstOfPrev // KWK appends first(prev)
                while (sp > 0) writePixel(stack[--sp])
                if (nextCode < 4096) {
                    prefix[nextCode] = prev
                    suffix[nextCode] = firstOfPrev
                    nextCode++
                }
            } else {
                var walk = code
                while (walk >= clearCode) {
                    if (walk >= nextCode) throw GifFormatException("LZW undefined")
                    stack[sp++] = suffix[walk]
                    walk = prefix[walk]
                    if (walk < 0) throw GifFormatException("LZW chain broken")
                }
                stack[sp++] = walk
                val firstOfCode = walk // root = leading symbol of code's sequence
                while (sp > 0) writePixel(stack[--sp])
                if (prev != -1 && nextCode < 4096) {
                    prefix[nextCode] = prev
                    suffix[nextCode] = firstOfCode
                    nextCode++
                }
            }
            if (nextCode >= (1 shl codeSize) && codeSize < 12) codeSize++
            prev = code
        }
    }

    private fun joinBlocks(blocks: List<ByteArray>): ByteArray {
        val total = blocks.sumOf { it.size }
        val out = ByteArray(total)
        var off = 0
        for (b in blocks) { b.copyInto(out, off); off += b.size }
        return out
    }

    private fun interlacedRowOrder(ih: Int): IntArray {
        val order = IntArray(ih)
        var i = 0
        val starts = intArrayOf(0, 4, 2, 1)
        val steps = intArrayOf(8, 8, 4, 2)
        for (pass in 0 until 4) {
            var row = starts[pass]
            while (row < ih) { order[i++] = row; row += steps[pass] }
        }
        return order
    }

    /** Cache to avoid recomputing interlace order for the same height. */
    private object INTERLACE_ROW_ORDER_CACHE {
        private val map = HashMap<Int, IntArray>()
        fun get(ih: Int): IntArray = map.getOrPut(ih) { interlacedRowOrder(ih) }
    }

    private fun composite(
        canvas: IntArray,
        canvasWidth: Int,
        canvasHeight: Int,
        left: Int,
        top: Int,
        rows: Array<IntArray>,
        palette: IntArray,
        transparent: Int,
    ) {
        for ((dy, row) in rows.withIndex()) {
            val y = top + dy
            if (y >= canvasHeight) break
            for ((dx, index) in row.withIndex()) {
                if (index == transparent) continue
                val x = left + dx
                if (x < canvasWidth && index in palette.indices) {
                    canvas[y * canvasWidth + x] = palette[index]
                }
            }
        }
    }

    private const val BLACK = -0x1000000 // 0xFF000000

    private class Cursor(val bytes: ByteArray, var pos: Int) {
        fun readU8(): Int {
            if (pos >= bytes.size) throw GifFormatException("EOF")
            return bytes[pos++].toInt() and 0xFF
        }

        fun readU16(): Int = readU8() or (readU8() shl 8)

        private fun readBytes(n: Int): ByteArray {
            if (n < 0 || pos + n > bytes.size) throw GifFormatException("EOF")
            return bytes.copyOfRange(pos, (pos + n).also { pos = it })
        }

        fun readColorTable(entries: Int): IntArray {
            val rgb = readBytes(entries * 3)
            return IntArray(entries) { i ->
                (0xFF shl 24) or
                    ((rgb[i * 3].toInt() and 0xFF) shl 16) or
                    ((rgb[i * 3 + 1].toInt() and 0xFF) shl 8) or
                    (rgb[i * 3 + 2].toInt() and 0xFF)
            }
        }

        fun readSubBlocks(): List<ByteArray> {
            val out = ArrayList<ByteArray>()
            while (true) {
                val size = readU8()
                if (size == 0) break
                out += readBytes(size)
            }
            return out
        }
    }

    private class BitReader(private val data: ByteArray) {
        private var bit = 0
        fun read(n: Int): Int {
            var v = 0
            for (i in 0 until n) {
                val index = bit ushr 3
                if (index >= data.size) return if (i == 0) -1 else v
                v = v or (((data[index].toInt() shr (bit and 7)) and 1) shl i)
                bit++
            }
            return v
        }
    }
}
