package com.openbadge.core.bluetooth.nordic

import com.openbadge.core.protocol.transport.BadgeConnection
import com.openbadge.core.protocol.transport.BadgeTransport
import com.openbadge.core.protocol.transport.DiscoveredDevice
import com.openbadge.core.bluetooth.UartUuids
import com.openbadge.core.common.di.ApplicationScope
import com.openbadge.core.protocol.looksLikeFitProBadge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import no.nordicsemi.kotlin.ble.client.RemoteCharacteristic
import no.nordicsemi.kotlin.ble.client.RemoteService
import no.nordicsemi.kotlin.ble.client.RemoteServices
import no.nordicsemi.kotlin.ble.client.android.CentralManager
import no.nordicsemi.kotlin.ble.client.android.Peripheral
import no.nordicsemi.kotlin.ble.client.distinctByPeripheral
import no.nordicsemi.kotlin.ble.core.ConnectionState
import no.nordicsemi.kotlin.ble.core.WriteType
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration.Companion.seconds
import kotlin.uuid.Uuid

/**
 * [BadgeTransport] backed by the Nordic Kotlin BLE Library 2.0. This is the
 * only place that imports Nordic classes; protocol, transfer engine, and UI
 * depend on the transport interface, not on the library.
 */
@Singleton
class NordicBadgeTransport @Inject constructor(
    private val centralManager: CentralManager,
    @ApplicationScope private val connectionScope: CoroutineScope,
) : BadgeTransport {

    override fun scan(): Flow<DiscoveredDevice> =
        centralManager
            .scan()
            .distinctByPeripheral()
            .map { result ->
                DiscoveredDevice(
                    address = result.peripheral.address,
                    name = result.peripheral.name,
                    rssi = result.rssi,
                )
            }
            .filter { device -> looksLikeFitProBadge(device.name) }

    override suspend fun connect(device: DiscoveredDevice): BadgeConnection {
        val peripheral = centralManager.getPeripheralById(device.address)
            ?: throw IllegalArgumentException(
                "Unknown peripheral ${device.address}; scan before connecting",
            )

        centralManager.connect(
            peripheral,
            CentralManager.ConnectionOptions.Direct(
                timeout = 10.seconds,
                retry = 1,
            ),
        )
        withTimeout(CONNECT_TIMEOUT) {
            peripheral.state.first { it is ConnectionState.Connected }
        }

        val uartService = awaitUartService(peripheral)
        val tx = uartService.requireCharacteristic(UartUuids.TX_WRITE, "write")
        val rx = uartService.requireCharacteristic(UartUuids.RX_NOTIFY, "notify")

        return NordicBadgeConnection(peripheral, tx, rx, connectionScope)
    }

    /** Waits for GATT discovery and locates the UART service (`7E4*…CCA9D`). */
    private suspend fun awaitUartService(peripheral: Peripheral): RemoteService {
        val discovered = withTimeout(DISCOVERY_TIMEOUT) {
            peripheral
                .services()
                .filterIsInstance<RemoteServices.Discovered>()
                .distinctUntilChanged()
                .first()
        }
        return discovered.services.firstOrNull { service ->
            UartUuids.isUartService(service.uuid.toJavaUuid())
        } ?: throw IllegalStateException(
            "UART service not found; discovered: " +
                discovered.services.joinToString { it.uuid.toString() },
        )
    }

    private fun RemoteService.requireCharacteristic(
        expected: java.util.UUID,
        role: String,
    ): RemoteCharacteristic = characteristics.firstOrNull { it.uuid.toJavaUuid() == expected }
        ?: throw IllegalStateException("UART $role characteristic $expected not found")

    private companion object {
        val CONNECT_TIMEOUT = 15.seconds
        val DISCOVERY_TIMEOUT = 15.seconds
    }
}

/** Kotlin stdlib Uuid → java.util.UUID for comparison against [UartUuids]. */
internal fun Uuid.toJavaUuid(): java.util.UUID = java.util.UUID.fromString(toString())

/**
 * Opened UART session. Notification bytes are pushed to a buffered channel
 * consumed as [incoming]; each [write] is a single GATT operation, so whole
 * CD frames are guaranteed per write (mid-frame splits are what the protocol
 * notes warn can yield a black dial).
 */
private class NordicBadgeConnection(
    private val peripheral: Peripheral,
    private val tx: RemoteCharacteristic,
    rx: RemoteCharacteristic,
    scope: CoroutineScope,
) : BadgeConnection {

    private val incomingChannel = Channel<ByteArray>(Channel.BUFFERED)
    override val incoming: Flow<ByteArray> = incomingChannel.receiveAsFlow()

    override val maxWriteLength: Int =
        peripheral.maximumWriteValueLength(WriteType.WITHOUT_RESPONSE)

    private val _disconnects = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    override val disconnects: Flow<Unit> = _disconnects

    init {
        // One collector per characteristic for the session lifetime.
        scope.launch {
            rx.subscribe().collect { bytes -> incomingChannel.send(bytes) }
        }
        scope.launch {
            peripheral.disconnections
                .map { Unit }
                .collect { _disconnects.emit(it) }
        }
    }

    override suspend fun write(data: ByteArray) {
        tx.write(data, WriteType.WITHOUT_RESPONSE)
    }

    override suspend fun close() {
        try {
            peripheral.disconnect()
        } finally {
            incomingChannel.close()
        }
    }
}
