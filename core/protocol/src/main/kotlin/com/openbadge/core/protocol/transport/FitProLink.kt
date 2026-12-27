package com.openbadge.core.protocol.transport

import com.openbadge.core.protocol.DialInfo
import com.openbadge.core.protocol.DialUpload
import com.openbadge.core.protocol.FitPro
import com.openbadge.core.protocol.FitProFrame
import com.openbadge.core.protocol.PacketAssembler
import com.openbadge.core.protocol.parseRemainSpace
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Thin FitPro conversation layer over a [BadgeConnection]: reassembles
 * notifications into frames and exposes request/response helpers. This is the
 * hardware-validation primitive — it proves transport + framing against a
 * physical badge before any transfer engine exists.
 */
class FitProLink(private val connection: BadgeConnection) {

    /** Largest single-write payload of the underlying connection. */
    val maxWriteLength: Int get() = connection.maxWriteLength

    /** The wrapped connection (used by the transfer engine for writes). */
    val badgeConnection: BadgeConnection get() = connection

    /** Complete frames reassembled from the raw notification stream. */
    val frames: Flow<FitProFrame> = flow {
        val emitter = this
        val assembler = PacketAssembler()
        connection.incoming.collect { chunk ->
            assembler.onPacket(chunk).forEach { emitter.emit(it) }
        }
    }

    /**
     * Sends [request], waits for a frame matching (module, command), and
     * returns its payload; null on timeout.
     */
    private suspend fun requestPayload(
        request: ByteArray,
        module: Int,
        command: Int,
        timeoutMs: Long,
    ): ByteArray? = coroutineScope {
        // UNDISPATCHED so collection is active before the request is written.
        val reply = async(start = CoroutineStart.UNDISPATCHED) {
            frames.firstOrNull { it.moduleId == module && it.commandId == command }
        }
        connection.write(request)
        withTimeoutOrNull(timeoutMs) { reply.await() }?.payload
    }

    /** Queries the device screen profile (`0x20`/cmd 2). */
    suspend fun queryDialInfo(timeoutMs: Long = 10_000): DialInfo? =
        requestPayload(
            DialUpload.buildDialInfoRequest(),
            FitPro.DIAL_INFO_MODULE,
            FitPro.InfoCmd.INFO,
            timeoutMs,
        )?.let { DialInfo.parse(it) }

    /** Free dial space in bytes (`0x20`/cmd 4). */
    suspend fun queryRemainSpace(timeoutMs: Long = 10_000): Long? =
        requestPayload(
            DialUpload.buildRemainSpaceRequest(),
            FitPro.DIAL_INFO_MODULE,
            FitPro.InfoCmd.REMAIN_SPACE,
            timeoutMs,
        )?.let { parseRemainSpace(it) }
}
