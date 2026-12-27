package com.openbadge.ui.foundation

import com.openbadge.core.protocol.FitPro
import com.openbadge.core.protocol.hexToBytes
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertTrue

class FoundationSelfTestTest {

    @Test
    fun `in-app self test passes and emits the documented frame`() {
        val result = runProtocolSelfTest()
        assertTrue(result.passed)
        assertContentEquals(
            hexToBytes("CD 00 05 20 01 02 00 00"),
            hexToBytes(result.frameHex.replace(" ", "")),
        )
        // Sanity: marker byte present.
        assertTrue(result.frameHex.startsWith((FitPro.PACKET_START.toByte().toInt() and 0xFF).toString(16).uppercase().padStart(2, '0')))
    }
}
