package com.openbadge.core.protocol.transport

import com.openbadge.core.protocol.DialUpload
import com.openbadge.core.protocol.FitPro
import com.openbadge.core.protocol.FitProFrame
import com.openbadge.core.protocol.FitProFrameCodec
import com.openbadge.core.protocol.PacketAssembler
import com.openbadge.core.protocol.transport.fake.FakeBadgeConnection
import com.openbadge.core.protocol.transport.fake.FakeBadgeTransport
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

/**
 * Exercises the transport boundary with the in-memory fake, including frame
 * reassembly across split notifications — the exact conditions a real BG02
 * link produces at small ATT payloads.
 */
class FakeTransportIntegrationTest {

    @Test
    fun `fake records frames written by the phone`() = runTest {
        val connection = FakeBadgeConnection()
        val frame = DialUpload.buildDialInfoRequest()
        connection.write(frame)
        assertContentEquals(frame, connection.writtenFrames().single())
    }

    @Test
    fun `incoming notifications are reassembled into full frames`() = runTest {
        val connection = FakeBadgeConnection()
        val assembler = PacketAssembler()
        val received = mutableListOf<FitProFrame>()

        val collector = launch {
            connection.incoming.collect { received += assembler.onPacket(it) }
        }
        runCurrent()

        // Device replies with a status frame split at a 3-byte ATT boundary.
        val statusPayload = byteArrayOf(0, 0, 0x03, 0xE8.toByte()) // u32BE 1000 = ACK seq 0
        val frame = FitProFrameCodec.encode(FitPro.DIAL_INFO_MODULE, FitPro.InfoCmd.STATUS, statusPayload)
        connection.notify(frame, fragmentSize = 3)
        runCurrent()

        assertEquals(1, received.size)
        assertEquals(FitPro.DIAL_INFO_MODULE, received[0].moduleId)
        assertEquals(FitPro.InfoCmd.STATUS, received[0].commandId)
        assertContentEquals(statusPayload, received[0].payload)

        collector.cancel()
    }

    @Test
    fun `connect through transport yields a usable connection`() = runTest {
        val transport = FakeBadgeTransport()
        val device = transport.scan().first()
        assertEquals("BG02-FAKE", device.name)
        val connection = transport.connect(device)
        assertEquals(509, connection.maxWriteLength)
    }
}
