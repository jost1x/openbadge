package com.openbadge.core.transfer

import com.openbadge.core.protocol.DialInfo
import com.openbadge.core.protocol.DialStatus
import com.openbadge.core.protocol.DialUpload
import com.openbadge.core.protocol.FitPro
import com.openbadge.core.protocol.FitProFrameCodec
import com.openbadge.core.protocol.transport.FitProLink
import com.openbadge.core.protocol.transport.fake.FakeBadgeConnection
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * End-to-end tests of the dial upload state machine against a simulated
 * BG02 dial device. The simulator re-validates every frame the phone writes
 * (framing, sequence, chunk bytes, byte-sum checksums), so a green run also
 * cross-checks the protocol builders through the engine path.
 */
class DialUploaderTest {

    private enum class Mode { Ok, Silent, RejectCharging, OutOfStorage, WrongAckSeq, DisconnectAfterStart }

    private val profile = DialInfo(width = 240, height = 240, algorithm = 4, shortPkgLength = 5000)

    /** Status frame fragment size: forces reassembly through the engine. */
    private val notifyFragment = 7

    private inner class FakeDialDevice(
        val connection: FakeBadgeConnection,
        val blob: ByteArray,
        var mode: Mode = Mode.Ok,
    ) {
        var chunkSize = 0
        var chunksSeen = 0
        var lastAck = 1000L

        init {
            connection.onWrite = { frame -> handle(frame) }
        }

        private fun ack(statusCode: Long) {
            lastAck = statusCode
            connection.notify(DialUpload.buildStatusFrame(statusCode), fragmentSize = notifyFragment)
        }

        private fun handle(raw: ByteArray) {
            val frame = FitProFrameCodec.decode(raw) ?: return
            if (frame.moduleId == FitPro.DIAL_INFO_MODULE && frame.commandId == FitPro.InfoCmd.STATUS) {
                // Status poll: only the healthy device resends progress.
                if (mode == Mode.Ok) connection.notify(DialUpload.buildStatusFrame(lastAck), notifyFragment)
                return
            }
            if (frame.moduleId != FitPro.DIAL_MODULE) return
            val payload = frame.payload
            when (frame.commandId) {
                FitPro.DialCmd.START -> when (mode) {
                    Mode.Silent -> Unit // never answers start
                    Mode.RejectCharging -> ack(4)
                    Mode.OutOfStorage -> ack(100_786_348L)
                    Mode.DisconnectAfterStart -> {
                        ack(1000)
                        connection.simulateDisconnect()
                    }
                    else -> ack(1000)
                }

                FitPro.DialCmd.DATA -> {
                    val seq = ((payload[0].toInt() and 0xFF) shl 8) or (payload[1].toInt() and 0xFF)
                    val chunk = payload.copyOfRange(2, payload.size - 4)
                    if (chunkSize == 0) chunkSize = chunk.size
                    chunksSeen++

                    // Validate chunk bytes against the blob.
                    val expected = blob.copyOfRange(
                        (seq - 1) * chunkSize,
                        minOf(seq * chunkSize, blob.size),
                    )
                    assertTrue(chunk.contentEquals(expected), "chunk $seq mismatch")

                    // Validate the embedded byte-sum over seq||chunk.
                    var sum = 0L
                    for (i in 0 until payload.size - 4) sum += payload[i].toLong() and 0xFF
                    val reported = readU32(payload, payload.size - 4)
                    assertEquals(sum and -1L, reported, "data byte-sum wrong for seq $seq")

                    when (mode) {
                        Mode.WrongAckSeq -> ack(FitPro.STATUS_CHUNK_BASE.toLong() + seq + 1)
                        else -> if (mode != Mode.Silent) ack(FitPro.STATUS_CHUNK_BASE.toLong() + seq)
                    }
                }

                FitPro.DialCmd.FINISH -> {
                    val expectedChunks = (blob.size + chunkSize - 1) / chunkSize
                    assertEquals(expectedChunks, chunksSeen, "not all chunks were sent")
                    var sum = 0L
                    for (b in blob) sum += b.toLong() and 0xFF
                    assertEquals(sum and -1L, readU32(payload, 0), "finish byte-sum wrong")
                    if (mode != Mode.Silent) ack(2)
                }
            }
        }

        private fun readU32(bytes: ByteArray, offset: Int): Long =
            ((bytes[offset].toLong() and 0xFF) shl 24) or
                ((bytes[offset + 1].toLong() and 0xFF) shl 16) or
                ((bytes[offset + 2].toLong() and 0xFF) shl 8) or
                (bytes[offset + 3].toLong() and 0xFF)
    }

    private val image = ByteArray(1000) { (it % 251).toByte() }
    private val blob = DialUpload.buildFileBlob(image)

    @Test
    fun `happy path completes and writes frames in order`() = runTest {
        val connection = FakeBadgeConnection()
        FakeDialDevice(connection, blob)
        val phases = mutableListOf<DialUploader.Phase>()
        val progress = mutableListOf<Pair<Int, Int>>()

        val outcome = DialUploader(FitProLink(connection))
            .uploadImage(image, profile, freeSpaceBytes = 100_000,
                onProgress = { s, t -> progress += s to t },
                onPhase = { phases += it })

        assertEquals(UploadOutcome.Completed, outcome)
        assertEquals(
            listOf(DialUploader.Phase.Starting, DialUploader.Phase.Transferring, DialUploader.Phase.Verifying),
            phases,
        )
        assertEquals(blob.size to blob.size, progress.last())

        val written = connection.writtenFrames().mapNotNull { FitProFrameCodec.decode(it) }
        assertEquals(FitPro.DIAL_MODULE, written.first().moduleId)
        assertEquals(
            listOf(
                FitPro.DialCmd.START,
                FitPro.DialCmd.DATA,
                FitPro.DialCmd.DATA,
                FitPro.DialCmd.DATA,
                FitPro.DialCmd.FINISH,
            ),
            written.map { it.commandId },
        )
    }

    @Test
    fun `empty payload fails without writing`() = runTest {
        val connection = FakeBadgeConnection()
        val outcome = DialUploader(FitProLink(connection)).uploadImage(ByteArray(0), profile)
        assertEquals(UploadOutcome.Failed(UploadFailure.InvalidPayload), outcome)
        assertTrue(connection.writtenFrames().isEmpty())
    }

    @Test
    fun `insufficient queried space aborts before start`() = runTest {
        val connection = FakeBadgeConnection()
        val outcome = DialUploader(FitProLink(connection))
            .uploadImage(image, profile, freeSpaceBytes = 10)
        assertEquals(UploadOutcome.Failed(UploadFailure.InsufficientSpace(10)), outcome)
        assertTrue(connection.writtenFrames().isEmpty())
    }

    @Test
    fun `charging rejection surfaces as device error code 4`() = runTest {
        val connection = FakeBadgeConnection()
        FakeDialDevice(connection, blob, Mode.RejectCharging)
        val outcome = DialUploader(FitProLink(connection)).uploadImage(image, profile)
        val failure = (outcome as UploadOutcome.Failed).reason
        assertTrue(failure is UploadFailure.DeviceRejected)
        assertEquals(4, (failure as UploadFailure.DeviceRejected).let { (it.status as DialStatus.Error).code })
    }

    @Test
    fun `out-of-storage band decodes free bytes`() = runTest {
        val connection = FakeBadgeConnection()
        FakeDialDevice(connection, blob, Mode.OutOfStorage)
        val outcome = DialUploader(FitProLink(connection)).uploadImage(image, profile)
        val rejected = (outcome as UploadOutcome.Failed).reason as UploadFailure.DeviceRejected
        assertEquals(DialStatus.OutOfStorage(786_348L), rejected.status)
    }

    @Test
    fun `silent device times out after three status polls`() = runTest {
        val connection = FakeBadgeConnection()
        FakeDialDevice(connection, blob, Mode.Silent)
        val outcome = DialUploader(FitProLink(connection)).uploadImage(image, profile)
        assertEquals(UploadOutcome.Failed(UploadFailure.Timeout), outcome)

        // Start + 3 poll requests (0x20/1), nothing else.
        val written = connection.writtenFrames().mapNotNull { FitProFrameCodec.decode(it) }
        assertEquals(4, written.size)
        assertEquals(
            listOf(FitPro.DIAL_MODULE to FitPro.DialCmd.START, FitPro.DIAL_INFO_MODULE to FitPro.InfoCmd.STATUS),
            written.map { it.moduleId to it.commandId }.distinct(),
        )
        assertEquals(3, written.count { it.commandId == FitPro.InfoCmd.STATUS })
    }

    @Test
    fun `acknowledgement with wrong sequence fails`() = runTest {
        val connection = FakeBadgeConnection()
        FakeDialDevice(connection, blob, Mode.WrongAckSeq)
        val outcome = DialUploader(FitProLink(connection)).uploadImage(image, profile)
        assertEquals(
            UploadOutcome.Failed(UploadFailure.AckMismatch(expected = 1, received = 2)),
            outcome,
        )
    }

    @Test
    fun `link drop mid-transfer reports connection lost`() = runTest {
        val connection = FakeBadgeConnection()
        FakeDialDevice(connection, blob, Mode.DisconnectAfterStart)
        val outcome = DialUploader(FitProLink(connection)).uploadImage(image, profile)
        assertEquals(UploadOutcome.Failed(UploadFailure.ConnectionLost), outcome)
    }

    @Test
    fun `animation upload declares dialType AVI in the start frame`() = runTest {
        val aviPayload = byteArrayOf(0x52, 0x49, 0x46, 0x46) + blob // opaque bytes
        val connection = FakeBadgeConnection()
        val outcome = DialUploader(FitProLink(connection))
            .uploadAnimation(
                aviBytes = aviPayload,
                profile = profile,
                freeSpaceBytes = 100_000,
            )
        // No device answering in this bare fake: it must fail on timeout, but
        // the START frame payload must already carry dialType 1.
        assertEquals(UploadOutcome.Failed(UploadFailure.Timeout), outcome)
        val start = connection.writtenFrames()
            .mapNotNull { FitProFrameCodec.decode(it) }
            .first { it.moduleId == FitPro.DIAL_MODULE && it.commandId == FitPro.DialCmd.START }
        assertEquals(1, start.payload[4].toInt()) // dialType AVI
    }
}
