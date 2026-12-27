package com.openbadge.core.protocol.transport

import kotlinx.coroutines.flow.Flow

/**
 * A BLE device discovered during scanning.
 *
 * @property address stable platform address used to reconnect.
 * @property name advertised name (e.g. "BG02"), null when not advertised.
 * @property rssi last seen signal strength in dBm.
 */
data class DiscoveredDevice(
    val address: String,
    val name: String?,
    val rssi: Int,
)

/**
 * An opened connection to a badge's UART service.
 *
 * Implementations must deliver raw notification payloads via [incoming]
 * (frame reassembly is the protocol layer's job, see `PacketAssembler`) and
 * write full application frames per GATT write: a FitPro CD frame must never
 * be split across writes, because devices have been observed to ACK a
 * mid-frame-split upload and then display a black dial.
 */
interface BadgeConnection {
    /** Raw bytes received from the TX (notify) characteristic. */
    val incoming: Flow<ByteArray>

    /** Largest payload that fits in a single write of the RX characteristic. */
    val maxWriteLength: Int

    /** Emits once when the link drops; completes when [close] was called. */
    val disconnects: Flow<Unit>

    /** Writes one complete frame to the RX (write) characteristic. */
    suspend fun write(data: ByteArray)

    /** Closes the GATT connection and releases resources. */
    suspend fun close()
}

/**
 * Transport boundary for scanning and connecting. Keeping this interface in
 * the pure-Kotlin protocol module lets the transfer engine compile and test
 * without Android; the Nordic implementation lives in `:core:bluetooth`.
 */
interface BadgeTransport {
    /**
     * Scans for badges. Emits each discovered device once per address with
     * updated RSSI. Implementations filter to candidate eBadge names (BG/BJ/DG
     * prefixes) — see `looksLikeFitProBadge`.
     */
    fun scan(): Flow<DiscoveredDevice>

    /** Connects to [device] and prepares the UART service for I/O. */
    suspend fun connect(device: DiscoveredDevice): BadgeConnection
}
