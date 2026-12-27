package com.openbadge.core.bluetooth

import java.util.UUID

/**
 * UART GATT service used by FitPro / LJ733-family badges for the Baji/dial
 * data plane. Documented in the reference client (docs/protocol/gatt.md) and
 * used by its web console. These are *expected* UUIDs: the implementation must
 * still verify their presence during GATT discovery rather than assume them.
 */
object UartUuids {
    /** Primary UART service. Discovery also accepts any `7E4*` variant of this pattern. */
    val SERVICE: UUID = UUID.fromString("7E400001-B5A3-F393-E0A9-E50E24DCCA9D")

    /** Phone → device (write). */
    val TX_WRITE: UUID = UUID.fromString("7E400002-B5A3-F393-E0A9-E50E24DCCA9D")

    /** Device → phone (notify). */
    val RX_NOTIFY: UUID = UUID.fromString("7E400003-B5A3-F393-E0A9-E50E24DCCA9D")

    /** Optional log notify characteristic (ignored by OpenBadge). */
    val LOG_NOTIFY: UUID = UUID.fromString("7E400004-B5A3-F393-E0A9-E50E24DCCA9D")

    /** True when [candidate] is a UART service of this family (`7E4...CCA9D`). */
    fun isUartService(candidate: UUID): Boolean {
        val s = candidate.toString().uppercase()
        return s.startsWith("7E4") && s.endsWith("-B5A3-F393-E0A9-E50E24DCCA9D")
    }
}

/** Standard GATT battery service (read-only, no protocol writes). */
object BatteryUuids {
    val SERVICE: UUID = UUID.fromString("0000180F-0000-1000-8000-00805F9B34FB")
    val LEVEL: UUID = UUID.fromString("00002A19-0000-1000-8000-00805F9B34FB")
}
