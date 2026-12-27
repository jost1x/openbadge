package com.openbadge.core.media

/**
 * MJPEG-in-AVI container writer (RIFF / 'AVI ' with `MJPG` video stream), the
 * payload the FitPro dial path uses for animations and video
 * (`dialType` 1). Layout follows the documented standard AVI structure as
 * used by the reference client for these JieLi badges:
 *
 * ```text
 * RIFF 'AVI '
 *   LIST 'hdrl'  avih(56) · LIST 'strl' { strh(56) · strf(40) }
 *   LIST 'movi'  ('00dc' + jpeg)*   (even-aligned chunks)
 *   idx1        (dwChunkId, KeyFrame flag, offset-from-movi-data, size)*
 * ```
 *
 * Pure Kotlin, no Android, no native code. Every emitted file is structurally
 * verified by the unit tests, which re-parse the container.
 */
object MjpegAviWriter {

    /** Badge panels run tiny; keep frame count sane so files fit dial space. */
    const val MAX_FRAMES = 600
    const val DEFAULT_FPS = 12

    class InvalidFrameException(reason: String) : IllegalArgumentException(reason)

    /**
     * Builds an AVI from already-encoded JPEG [frames] (each must start with
     * SOI `FF D8` and end with EOI `FF D9`).
     *
     * @param width dial width in pixels (from the device profile).
     * @param height dial height in pixels.
     * @param fps frames per second; positive.
     */
    fun build(
        frames: List<ByteArray>,
        width: Int,
        height: Int,
        fps: Int = DEFAULT_FPS,
    ): ByteArray {
        require(width in 1..65_535 && height in 1..65_535) { "bad dimensions" }
        require(fps > 0) { "fps must be positive" }
        if (frames.isEmpty()) throw InvalidFrameException("at least one frame is required")
        if (frames.size > MAX_FRAMES) {
            throw InvalidFrameException("too many frames: ${frames.size}")
        }
        frames.forEachIndexed { i, frame ->
            if (frame.size < 4 ||
                frame[0].toInt() and 0xFF != 0xFF ||
                frame[1].toInt() and 0xFF != 0xD8 ||
                frame[frame.size - 2].toInt() and 0xFF != 0xFF ||
                frame[frame.size - 1].toInt() and 0xFF != 0xD9
            ) {
                throw InvalidFrameException("frame $i is not a complete JPEG")
            }
        }

        val usecPerFrame = 1_000_000 / fps
        val maxFrameSize = frames.maxOf { it.size }
        val suggestedBuffer = maxFrameSize + 8

        val avih = chunk("avih", le {
            u32(usecPerFrame)
            u32(0) // dwMaxBytesPerSec
            u32(0) // dwPaddingGranularity
            u32(0x0110) // AVIF_HASINDEX | AVIF_TRUSTCKTYPE
            u32(frames.size)
            u32(0) // dwInitialFrames
            u32(1) // dwStreams
            u32(suggestedBuffer)
            u32(width)
            u32(height)
            u32(0); u32(0); u32(0); u32(0)
        })

        val strh = chunk("strh", le {
            fourcc("vids")
            fourcc("MJPG")
            u32(0) // dwFlags
            u16(0) // wPriority
            u16(0) // wLanguage
            u32(0) // dwInitialFrames
            u32(1) // dwScale (frame count)
            u32(fps) // dwRate (per second)
            u32(0) // dwStart
            u32(frames.size) // dwLength
            u32(suggestedBuffer)
            u32(-1) // dwQuality (default)
            u32(0) // dwSampleSize
            u16(0); u16(0) // rcFrame left/top
            u16(width); u16(height) // rcFrame right/bottom
        })

        val strf = chunk("strf", le {
            u32(40) // biSize
            u32(width)
            u32(height) // positive = bottom-up, as emitted by the reference tooling
            u16(1) // biPlanes
            u16(24) // biBitCount
            fourcc("MJPG") // biCompression
            u32(width * height * 3)
            u32(0); u32(0) // pels per meter
            u32(0); u32(0) // clr used/important
        })

        val strl = list("strl", listOf(strh, strf))
        val hdrl = list("hdrl", listOf(avih, strl))

        // movi: '00dc' + JPEG per frame, even-aligned; idx1 offsets are
        // relative to the movi list DATA start (after the 'movi' fourcc).
        val moviParts = ArrayList<ByteArray>(frames.size)
        val index = LeBuilder()
        var moviOffset = 4
        for (frame in frames) {
            moviParts += chunk("00dc", frame)
            index.fourcc("00dc")
            index.u32(0x10) // AVIIF_KEYFRAME (each MJPG frame is independent)
            index.u32(moviOffset)
            index.u32(frame.size)
            moviOffset += 8 + evenPad(frame.size)
        }
        val movi = list("movi", moviParts)
        val idx1 = chunk("idx1", index.toByteArray())

        val riffData = concat(
            byteArrayOf('A'.code.toByte(), 'V'.code.toByte(), 'I'.code.toByte(), ' '.code.toByte()),
            hdrl,
            movi,
            idx1,
        )
        return concat(
            byteArrayOf('R'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(), 'F'.code.toByte()),
            le32(riffData.size),
            riffData,
        )
    }

    // ------------------------------------------------------------------
    // Little-endian builders
    // ------------------------------------------------------------------

    private class LeBuilder {
        private val out = java.io.ByteArrayOutputStream()

        fun u32(value: Int): LeBuilder {
            out.write(value and 0xFF)
            out.write((value ushr 8) and 0xFF)
            out.write((value ushr 16) and 0xFF)
            out.write((value ushr 24) and 0xFF)
            return this
        }

        fun u16(value: Int): LeBuilder {
            out.write(value and 0xFF)
            out.write((value ushr 8) and 0xFF)
            return this
        }

        fun fourcc(s: String): LeBuilder {
            for (i in 0 until 4) {
                out.write(if (i < s.length) s[i].code and 0xFF else 0)
            }
            return this
        }

        fun toByteArray(): ByteArray = out.toByteArray()
    }

    private fun le(block: LeBuilder.() -> Unit): ByteArray = LeBuilder().apply(block).toByteArray()

    private fun le32(value: Int): ByteArray = le { u32(value) }

    private fun chunk(id: String, data: ByteArray): ByteArray {
        val padded = if (data.size and 1 == 1) data + 0.toByte() else data
        return concat(le { fourcc(id) }, le32(data.size), padded)
    }

    private fun list(type: String, children: List<ByteArray>): ByteArray {
        val parts = ArrayList<ByteArray>(children.size + 1)
        parts += le { fourcc(type) }
        parts += children
        val inner = concat(*parts.toTypedArray())
        return concat(le { fourcc("LIST") }, le32(inner.size), inner)
    }

    private fun evenPad(size: Int): Int = if (size and 1 == 1) size + 1 else size

    private fun concat(vararg parts: ByteArray): ByteArray {
        val total = parts.sumOf { it.size }
        val out = ByteArray(total)
        var offset = 0
        for (part in parts) {
            part.copyInto(out, offset)
            offset += part.size
        }
        return out
    }
}
