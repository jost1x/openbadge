package com.openbadge.core.protocol.transport.fake

import com.openbadge.core.protocol.transport.BadgeConnection
import com.openbadge.core.protocol.transport.BadgeTransport
import com.openbadge.core.protocol.transport.DiscoveredDevice
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * In-memory [BadgeTransport] for unit tests (published only as test fixtures,
 * never in the app). The fake records every frame written by the phone (via
 * [FakeBadgeConnection.writtenFrames]) and lets the test drive device replies
 * with [FakeBadgeConnection.notify], including split delivery to exercise
 * frame reassembly.
 */
class FakeBadgeTransport(
    private val devices: List<DiscoveredDevice> = listOf(
        DiscoveredDevice(address = "00:11:22:33:44:55", name = "BG02-FAKE", rssi = -60),
    ),
) : BadgeTransport {

    /** Connections opened through this transport, in order. */
    val connections = mutableListOf<FakeBadgeConnection>()

    override fun scan(): Flow<DiscoveredDevice> = flowOf(*devices.toTypedArray())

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

    /** Optional hook invoked after each recorded write (for device sims). */
    var onWrite: (suspend (ByteArray) -> Unit)? = null

    /** All frames written by the phone so far (copied snapshots). */
    suspend fun writtenFrames(): List<ByteArray> = writeLock.withLock { frames.map { it.copyOf() } }

    /** Simulates the device sending [data], optionally split into fragments. */
    fun notify(data: ByteArray, fragmentSize: Int = data.size) {
        var offset = 0
        while (offset < data.size) {
            val end = minOf(offset + fragmentSize.coerceAtLeast(1), data.size)
            _incoming.trySend(data.copyOfRange(offset, end))
            offset = end
        }
    }

    /** Simulates an unsolicited disconnect. */
    fun simulateDisconnect() {
        _disconnects.tryEmit(Unit)
        _incoming.close()
    }

    override suspend fun write(data: ByteArray) {
        writeLock.withLock { frames += data.copyOf() }
        onWrite?.invoke(data)
    }

    override suspend fun close() {
        _incoming.close()
    }
}
