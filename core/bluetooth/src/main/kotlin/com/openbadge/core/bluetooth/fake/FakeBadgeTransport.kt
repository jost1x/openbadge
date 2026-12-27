package com.openbadge.core.bluetooth.fake

import com.openbadge.core.bluetooth.BadgeConnection
import com.openbadge.core.bluetooth.BadgeTransport
import com.openbadge.core.bluetooth.DiscoveredDevice
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * In-memory [BadgeTransport] used by debug builds' device preview and by unit
 * tests of the transfer engine. NOT production BLE: the shipping transport is
 * the Nordic-backed implementation bound at the DI layer.
 *
 * The fake records every frame written by the phone (via [writtenFrames]) and
 * lets the test drive device replies by calling [notify], which emits raw
 * notification chunks — including split delivery to exercise frame
 * reassembly.
 */
class FakeBadgeTransport(
    private val devices: List<DiscoveredDevice> = listOf(
        DiscoveredDevice(address = "00:11:22:33:44:55", name = "BG02-FAKE", rssi = -60),
    ),
) : BadgeTransport {

    /** Connections opened through this transport, in order. */
    val connections = mutableListOf<FakeBadgeConnection>()

    override fun scan(): Flow<DiscoveredDevice> =
        kotlinx.coroutines.flow.flowOf(*devices.toTypedArray())

    override suspend fun connect(device: DiscoveredDevice): BadgeConnection =
        FakeBadgeConnection().also { connections += it }
}

/** Connection side of the fake: captures writes, injects notifications. */
class FakeBadgeConnection : BadgeConnection {

    override val maxWriteLength: Int = 512 - 3

    private val _incoming = Channel<ByteArray>(Channel.UNLIMITED)
    override val incoming: Flow<ByteArray> = _incoming.receiveAsFlow()

    private val _disconnects = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    override val disconnects: Flow<Unit> = _disconnects

    private val writeLock = Mutex()
    private val frames = mutableListOf<ByteArray>()

    /** All frames written by the phone so far (copied snapshots). */
    suspend fun writtenFrames(): List<ByteArray> = writeLock.withLock { frames.map { it.copyOf() } }

    /** Simulates the device sending [data], optionally split into fragments. */
    fun notify(data: ByteArray, fragmentSize: Int = data.size) {
        data.asList()
            .chunked(fragmentSize.coerceAtLeast(1))
            .forEach { _incoming.trySend(it.toByteArray()) }
    }

    /** Simulates an unsolicited disconnect. */
    fun simulateDisconnect() {
        _disconnects.tryEmit(Unit)
        _incoming.close()
    }

    override suspend fun write(data: ByteArray) {
        writeLock.withLock { frames += data.copyOf() }
    }

    override suspend fun close() {
        _incoming.close()
    }
}
