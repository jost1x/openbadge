package com.openbadge.core.protocol

/**
 * A decoded FitPro/legacy short frame.
 *
 * @property moduleId the module byte (e.g. [FitPro.DIAL_MODULE] or [FitPro.DIAL_INFO_MODULE]).
 * @property commandId the command byte within the module.
 * @property payload the frame payload, excluding all framing bytes.
 */
data class FitProFrame(
    val moduleId: Int,
    val commandId: Int,
    val payload: ByteArray,
) {
    override fun equals(other: Any?): Boolean =
        other is FitProFrame &&
            moduleId == other.moduleId &&
            commandId == other.commandId &&
            payload.contentEquals(other.payload)

    override fun hashCode(): Int {
        var result = moduleId
        result = 31 * result + commandId
        result = 31 * result + payload.contentHashCode()
        return result
    }
}

/**
 * Builder and parser for the FitPro (legacy `qm2`) short frame:
 *
 * ```text
 * offset  size  field
 * 0       1     start marker (0xCD)
 * 1       2     length, big-endian  = totalSize - 3 (= 5 + payloadLen)
 * 3       1     module
 * 4       1     constant 0x01
 * 5       1     command
 * 6       2     payload length, big-endian
 * 8       N     payload
 * ```
 *
 * There is no CRC on the frame; the dial upload adds a byte-sum checksum
 * inside DATA/FINISH payloads (see [DialUpload]).
 */
object FitProFrameCodec {
    const val FRAME_OVERHEAD: Int = 8

    /** Maximum representable payload for the 16-bit length fields. */
    const val MAX_PAYLOAD: Int = 0xFFFF - 5

    fun encode(moduleId: Int, commandId: Int, payload: ByteArray = ByteArray(0)): ByteArray {
        require(moduleId in 0..0xFF && commandId in 0..0xFF) {
            "module/command must fit in one byte"
        }
        require(payload.size <= MAX_PAYLOAD) { "payload too large: ${payload.size}" }
        val total = FRAME_OVERHEAD + payload.size
        val frame = ByteArray(total)
        frame[0] = FitPro.PACKET_START.toByte()
        putU16BE(frame, 1, total - FitPro.HEADER_SIZE)
        frame[3] = moduleId.toByte()
        frame[4] = 0x01
        frame[5] = commandId.toByte()
        putU16BE(frame, 6, payload.size)
        payload.copyInto(frame, FRAME_OVERHEAD)
        return frame
    }

    /**
     * Parses one complete frame. Returns null when [bytes] does not contain a
     * well-formed frame (wrong marker, truncated, or inconsistent lengths).
     */
    fun decode(bytes: ByteArray): FitProFrame? {
        if (bytes.size < FRAME_OVERHEAD) return null
        if (bytes[0].toInt() and 0xFF != FitPro.PACKET_START) return null
        val declaredTotal = bytes.u16BE(1).let { if (it < 0) return null else it + FitPro.HEADER_SIZE }
        if (declaredTotal != bytes.size) return null
        if (bytes[4].toInt() and 0xFF != 0x01) return null
        val payloadLen = bytes.u16BE(6)
        if (FRAME_OVERHEAD + payloadLen != bytes.size) return null
        return FitProFrame(
            moduleId = bytes[3].toInt() and 0xFF,
            commandId = bytes[5].toInt() and 0xFF,
            payload = bytes.copyOfRange(FRAME_OVERHEAD, bytes.size),
        )
    }
}

/**
 * Reassembles whole FitPro frames from BLE notifications, which may split a
 * frame across multiple 20-byte (or MTU-sized) callbacks and may coalesce
 * several frames into one callback.
 *
 * Feed every raw notification into [onPacket]; it returns the frames that
 * became complete. Incomplete tails are buffered for the next callback.
 * Garbage before a `0xCD` marker is dropped.
 */
class PacketAssembler {
    private val buffer = java.io.ByteArrayOutputStream()

    /** Buffered, not-yet-complete bytes. */
    val pendingSize: Int get() = buffer.size()

    fun onPacket(chunk: ByteArray): List<FitProFrame> {
        buffer.write(chunk)
        return drainFrames()
    }

    /** Discards buffered partial data (e.g. on disconnect). */
    fun reset() = buffer.reset()

    private fun drainFrames(): List<FitProFrame> {
        val raw = buffer.toByteArray()
        var cursor = 0

        // Skip leading garbage until a start marker.
        while (cursor < raw.size && raw[cursor].toInt() and 0xFF != FitPro.PACKET_START) cursor++

        val frames = mutableListOf<FitProFrame>()
        var complete = cursor
        while (true) {
            if (raw.size - cursor < FitPro.HEADER_SIZE) break
            val declaredTotal = raw.u16BE(cursor + 1) + FitPro.HEADER_SIZE
            if (declaredTotal > MAX_REASONABLE_FRAME) {
                // Corrupt length: skip this marker and resynchronize.
                cursor += 1
                while (cursor < raw.size && raw[cursor].toInt() and 0xFF != FitPro.PACKET_START) cursor++
                continue
            }
            if (raw.size - cursor < declaredTotal) break // need more bytes
            val frameBytes = raw.copyOfRange(cursor, cursor + declaredTotal)
            FitProFrameCodec.decode(frameBytes)?.let { frames += it }
            cursor += declaredTotal
            complete = cursor
        }

        // Keep only the unconsumed tail.
        buffer.reset()
        if (complete < raw.size) buffer.write(raw, complete, raw.size - complete)
        return frames
    }

    private companion object {
        /** 0xFFFF declared length plus header, plus headroom for coalesced frames. */
        const val MAX_REASONABLE_FRAME = 0xFFFF + FitPro.HEADER_SIZE
    }
}
