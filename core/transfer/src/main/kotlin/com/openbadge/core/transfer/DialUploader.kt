package com.openbadge.core.transfer

import com.openbadge.core.protocol.DialInfo
import com.openbadge.core.protocol.DialStatus
import com.openbadge.core.protocol.DialUpload
import com.openbadge.core.protocol.FitPro
import com.openbadge.core.protocol.transport.FitProLink
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull

/**
 * FitPro dial upload engine (WatchTheme3 custom-background push).
 *
 * Implements the documented sequence strictly:
 * START → ACK `1000` → per-chunk DATA → ACK `1000+seq` → FINISH → status `2`.
 *
 * Guarantees:
 * - One GATT write per complete CD frame (never split mid-frame).
 * - A chunk is only sent after its predecessor was acknowledged.
 * - Success is reported only on the device's terminal `2` status; a
 *   successful GATT write alone never counts as acceptance.
 * - No arbitrary delays: flow control is acknowledgement-driven; the status
 *   poll (`0x20`/cmd 1) only runs while an expected ACK is overdue.
 * - Single active upload per instance; cancellation propagates through
 *   structured concurrency.
 *
 * Progress states are emitted via [onPhase], keeping UI outside this engine.
 */
class DialUploader(private val link: FitProLink) {

    /** Coarse phases matching the milestone state machine's transfer segment. */
    enum class Phase { Starting, Transferring, Verifying }

    /**
     * Uploads an encoded still image (algorithm-driven dial type: JPEG for
     * algorithm 4, packed resource otherwise).
     */
    suspend fun uploadImage(
        encodedImage: ByteArray,
        profile: DialInfo,
        freeSpaceBytes: Long? = null,
        onProgress: (bytesSent: Int, totalBytes: Int) -> Unit = { _, _ -> },
        onPhase: (Phase) -> Unit = {},
    ): UploadOutcome {
        val dialType = when (profile.imageAlgorithm) {
            com.openbadge.core.protocol.ImageAlgorithm.JPEG_444 -> DialUpload.DialType.JPEG
            else -> DialUpload.DialType.RESOURCE
        }
        return upload(
            payload = encodedImage,
            dialType = dialType,
            profile = profile,
            freeSpaceBytes = freeSpaceBytes,
            onProgress = onProgress,
            onPhase = onPhase,
        )
    }

    /** Uploads an MJPEG/AVI animation blob (`dialType` 1). */
    suspend fun uploadAnimation(
        aviBytes: ByteArray,
        profile: DialInfo,
        freeSpaceBytes: Long? = null,
        onProgress: (bytesSent: Int, totalBytes: Int) -> Unit = { _, _ -> },
        onPhase: (Phase) -> Unit = {},
    ): UploadOutcome = upload(
        payload = aviBytes,
        dialType = DialUpload.DialType.AVI,
        profile = profile,
        freeSpaceBytes = freeSpaceBytes,
        onProgress = onProgress,
        onPhase = onPhase,
    )

    /**
     * Generic dial-file upload of [payload] (the blob is wrapped as
     * `u32BE(len) || payload`), strict acknowledgements enforced throughout.
     */
    suspend fun upload(
        payload: ByteArray,
        dialType: Int,
        profile: DialInfo,
        freeSpaceBytes: Long? = null,
        onProgress: (bytesSent: Int, totalBytes: Int) -> Unit = { _, _ -> },
        onPhase: (Phase) -> Unit = {},
    ): UploadOutcome {
        if (payload.isEmpty()) {
            return UploadOutcome.Failed(UploadFailure.InvalidPayload)
        }
        val blob = DialUpload.buildFileBlob(payload)
        if (freeSpaceBytes != null && blob.size.toLong() > freeSpaceBytes) {
            return UploadOutcome.Failed(UploadFailure.InsufficientSpace(freeSpaceBytes))
        }

        val chunkSize = DialUpload.chunkSize(profile, link.maxWriteLength)
        val chunks = DialUpload.chunkBlob(blob, chunkSize)

        return kotlinx.coroutines.coroutineScope {
            val events = Channel<Event>(Channel.UNLIMITED)
            // Single collector: device statuses + unsolicited disconnects
            // funneled into one event channel.
            val pump = launch(start = CoroutineStart.UNDISPATCHED) {
                link.frames.collect { frame ->
                    if (
                        frame.moduleId == FitPro.DIAL_INFO_MODULE &&
                        frame.commandId == FitPro.InfoCmd.STATUS
                    ) {
                        DialStatus.parse(frame.payload)
                            ?.let { events.send(Event.Status(it)) }
                    }
                }
            }
            val loss = launch(start = CoroutineStart.UNDISPATCHED) {
                link.badgeConnection.disconnects.collect { events.send(Event.Lost) }
            }

            try {
                runTransfer(blob, chunks, dialType, events, onProgress, onPhase)
            } finally {
                pump.cancelAndJoinSafely()
                loss.cancelAndJoinSafely()
            }
        }
    }

    private suspend fun kotlinx.coroutines.CoroutineScope.runTransfer(
        blob: ByteArray,
        chunks: List<ByteArray>,
        dialType: Int,
        events: Channel<Event>,
        onProgress: (Int, Int) -> Unit,
        onPhase: (Phase) -> Unit,
    ): UploadOutcome {
        val total = blob.size

        // 1. START → expect ACK seq 0.
        onPhase(Phase.Starting)
        link.badgeConnection.write(DialUpload.buildStartFrame(blob, dialType))
        when (val start = awaitStatus(events, expected = { it is DialStatus.Ack && it.seq == 0 })) {
            is Wait.TimedOut -> return fail(UploadFailure.Timeout)
            is Wait.Lost -> return fail(UploadFailure.ConnectionLost)
            is Wait.Got -> if (
                start.status !is DialStatus.Ack || start.status.seq != 0
            ) {
                return fail(UploadFailure.DeviceRejected(start.status))
            }
        }

        // 2. DATA chunks, strictly one in flight; stale lower-seq acks ignored.
        onPhase(Phase.Transferring)
        var sent = 0
        chunks.forEachIndexed { index, chunk ->
            val seq = index + 1
            link.badgeConnection.write(DialUpload.buildDataFrame(seq, chunk))
            sent += chunk.size
            onProgress(sent, total)
            val wait = awaitStatus(
                events,
                expected = { it is DialStatus.Ack && it.seq == seq },
                ignorable = { it is DialStatus.Ack && it.seq < seq },
            )
            when (wait) {
                is Wait.TimedOut -> return fail(UploadFailure.Timeout)
                is Wait.Lost -> return fail(UploadFailure.ConnectionLost)
                is Wait.Got -> {
                    val s = wait.status
                    if (s is DialStatus.Ack && s.seq == seq) return@forEachIndexed
                    return if (s is DialStatus.Ack) {
                        fail(UploadFailure.AckMismatch(seq, s.seq))
                    } else {
                        fail(UploadFailure.DeviceRejected(s))
                    }
                }
            }
        }

        // 3. FINISH → terminal status (2 = verified success). Chunk acks may
        // still arrive as poll re-sends and are ignored here.
        onPhase(Phase.Verifying)
        link.badgeConnection.write(DialUpload.buildFinishFrame(blob))
        val done = awaitStatus(
            events,
            expected = { it is DialStatus.Success },
            ignorable = { it is DialStatus.Ack },
        )
        return when (done) {
            is Wait.TimedOut -> fail(UploadFailure.Timeout)
            is Wait.Lost -> fail(UploadFailure.ConnectionLost)
            is Wait.Got ->
                if (done.status is DialStatus.Success) UploadOutcome.Completed
                else fail(UploadFailure.DeviceRejected(done.status))
        }
    }

    /**
     * Waits for the first status that is [expected] or — when not
     * [ignorable] — any terminal/unexpected status (returned via [Wait.Got]
     * for the caller to classify). While an ACK is overdue (no event within
     * one poll interval) the engine sends the documented status request
     * `0x20`/cmd 1, mirroring the reference client.
     */
    private suspend fun awaitStatus(
        events: Channel<Event>,
        expected: (DialStatus) -> Boolean,
        ignorable: (DialStatus) -> Boolean = { false },
    ): Wait {
        var pollsUsed = 0
        while (true) {
            val event = withTimeoutOrNull(POLL_INTERVAL_MS) {
                select { events.onReceive { it } }
            }
            when (event) {
                null -> {
                    if (pollsUsed >= MAX_POLLS) return Wait.TimedOut
                    pollsUsed++
                    link.badgeConnection.write(DialUpload.buildStatusRequest())
                }

                Event.Lost -> return Wait.Lost
                is Event.Status -> {
                    val status = event.status
                    if (expected(status) || !ignorable(status)) return Wait.Got(status)
                    // Stale status: keep waiting within the same budget.
                }
            }
        }
    }

    private fun fail(reason: UploadFailure): UploadOutcome.Failed =
        UploadOutcome.Failed(reason)

    private suspend fun kotlinx.coroutines.Job.cancelAndJoinSafely() {
        try {
            cancelAndJoin()
        } catch (_: kotlinx.coroutines.CancellationException) {
            // Cancelling our own pumps during teardown is expected.
        }
    }

    private sealed interface Event {
        data class Status(val status: DialStatus) : Event
        data object Lost : Event
    }

    private sealed interface Wait {
        data class Got(val status: DialStatus) : Wait
        data object TimedOut : Wait
        data object Lost : Wait
    }

    private companion object {
        /** Status poll interval while an ACK is overdue (reference: 5 s). */
        const val POLL_INTERVAL_MS = 5_000L

        /** Total wait budget per expected ACK (reference: 15 s). */
        const val MAX_POLLS = 3
    }
}
