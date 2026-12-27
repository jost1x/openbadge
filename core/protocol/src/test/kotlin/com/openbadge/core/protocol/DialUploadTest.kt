package com.openbadge.core.protocol

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DialUploadTest {

    @Test
    fun `file blob prefixes u32 big-endian length`() {
        val blob = DialUpload.buildFileBlob(byteArrayOf(1, 2, 3, 4, 5))
        assertContentEquals(hexToBytes("00 00 00 05 01 02 03 04 05"), blob)
    }

    @Test
    fun `start payload has documented 17-byte layout`() {
        // dialId(4) type(1) flags(1) rgb(3) fileSize(4) trailer(4) = 17
        val payload = DialUpload.buildStartPayload(fileSize = 1024, dialType = DialUpload.DialType.JPEG)
        assertEquals(17, payload.size)
        assertEquals(FitPro.PICTURE_DIAL_ID.toLong(), payload.u32BE(0)) // 5538
        assertEquals(0x02, payload[4].toInt()) // dialType JPEG
        assertEquals(DialUpload.FLAGS_CUSTOM_BG_ONLY, payload[5].toInt()) // 0x08
        assertEquals(1024L, payload.u32BE(9)) // fileSize after rgb(3)
        // trailer zeros
        assertContentEquals(byteArrayOf(0, 0, 0, 0), payload.copyOfRange(13, 17))
    }

    @Test
    fun `data frame is 1-based and carries seq plus byte sum`() {
        val chunk = byteArrayOf(10, 20, 30)
        val frame = DialUpload.buildDataFrame(seq = 1, chunk = chunk)
        val decoded = FitProFrameCodec.decode(frame)
        assertNotNull(decoded)
        assertEquals(FitPro.DIAL_MODULE, decoded.moduleId)
        assertEquals(FitPro.DialCmd.DATA, decoded.commandId)
        // payload = u16 seq || chunk || u32 sum
        val payload = decoded.payload
        assertEquals(1, payload.u16BE(0))
        assertContentEquals(chunk, payload.copyOfRange(2, 5))
        val expectedSum = byteSum(byteArrayOf(0, 1, 10, 20, 30))
        assertEquals(expectedSum, payload.u32BE(5))
    }

    @Test
    fun `finish frame carries byte sum of whole blob`() {
        val blob = hexToBytes("00 00 00 04 AA BB CC DD")
        val frame = DialUpload.buildFinishFrame(blob)
        val decoded = FitProFrameCodec.decode(frame)
        assertNotNull(decoded)
        assertEquals(FitPro.DialCmd.FINISH, decoded.commandId)
        assertEquals(byteSum(blob), decoded.payload.u32BE(0))
    }

    @Test
    fun `chunk sizes are exact and cover the whole blob`() {
        val blob = ByteArray(1000) { (it % 251).toByte() }
        val chunks = DialUpload.chunkBlob(blob, 300)
        assertEquals(4, chunks.size)
        assertEquals(listOf(300, 300, 300, 100), chunks.map { it.size })
        assertEquals(1000, chunks.sumOf { it.size })
        assertContentEquals(blob, concatBytes(*chunks.toTypedArray()))
    }

    @Test
    fun `chunk size prefers device hint but respects ATT limit`() {
        val profile = DialInfo(width = 240, height = 240, algorithm = 4, shortPkgLength = 25_000)
        // 25000 hint capped by 512-14 = 498.
        assertEquals(498, DialUpload.chunkSize(profile, maxWriteLength = 512))
        val small = DialInfo(width = 240, height = 240, algorithm = 4, shortPkgLength = 100)
        assertEquals(100, DialUpload.chunkSize(small, maxWriteLength = 512))
        val noHint = DialInfo(width = 240, height = 240, algorithm = 4)
        assertEquals(498, DialUpload.chunkSize(noHint, maxWriteLength = 512))
    }
}

class DialStatusTest {

    @Test
    fun `chunk ack band decodes sequence`() {
        val ack0 = DialStatus.decode(1000)
        assertTrue(ack0 is DialStatus.Ack && ack0.seq == 0)
        val ack7 = DialStatus.decode(1007)
        assertTrue(ack7 is DialStatus.Ack && ack7.seq == 7)
    }

    @Test
    fun `memory band decodes free bytes from documented BG02 example`() {
        // Observed on BG02: 06 01 E4 AC = 100786348 = "1" "0" "786348"
        val status = DialStatus.decode(100_786_348L)
        assertTrue(status is DialStatus.OutOfStorage)
        assertEquals(786_348L, (status as DialStatus.OutOfStorage).freeBytes)
    }

    @Test
    fun `terminal codes map to success and errors`() {
        assertEquals(DialStatus.Success, DialStatus.decode(2))
        val charging = DialStatus.decode(4)
        assertTrue(charging is DialStatus.Error && charging.code == 4)
        val verify = DialStatus.decode(1)
        assertTrue(verify is DialStatus.Error && verify.code == 1)
    }

    @Test
    fun `parse reads u32 from payload start`() {
        val s = DialStatus.parse(hexToBytes("00 00 03 E8")) // 1000
        assertTrue(s is DialStatus.Ack && s.seq == 0)
        assertNull(DialStatus.parse(byteArrayOf(1, 2, 3))) // too short
    }
}

class DialInfoParseTest {

    // Build a synthetic dial-info payload following the documented layout,
    // using the values reported by the physical BJ-1 (360x360, algorithm 3).
    private fun buildInfo(
        width: Int,
        height: Int,
        algorithm: Int,
        shortPkg: Int,
    ): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        out.write(2) // screenType
        out.write(0) // grade
        val wh = ByteArray(4); putU16BE(wh, 0, width); putU16BE(wh, 2, height)
        out.write(wh)
        // mchModel: len + ascii
        out.write(4); out.write("mch1".toByteArray())
        // mainModel: len + ascii
        out.write(3); out.write("LJ7".toByteArray())
        out.write(0) // config
        out.write(algorithm)
        out.write(ByteArray(5)) // best-effort filler (customerLen etc. at i12)
        // Provide enough trailing bytes to read shortPkg.
        out.write(ByteArray(1)) // pictureNums
        val tail = ByteArray(4); putU16BE(tail, 0, 1); putU16BE(tail, 2, shortPkg)
        out.write(tail)
        return out.toByteArray()
    }

    @Test
    fun `parses width height and algorithm`() {
        val info = DialInfo.parse(buildInfo(360, 360, 3, 25_000))
        assertNotNull(info)
        assertEquals(360, info.width)
        assertEquals(360, info.height)
        assertEquals(ImageAlgorithm.JIELI_BR35, info.imageAlgorithm)
        assertEquals(3, info.algorithm)
    }

    @Test
    fun `jpeg algorithm flags jpeg and dial type 2`() {
        val info = DialInfo.parse(buildInfo(240, 240, 4, 5000))
        assertNotNull(info)
        assertTrue(info.jpeg)
        assertEquals(ImageAlgorithm.JPEG_444, info.imageAlgorithm)
    }

    @Test
    fun `rejects too-short payloads and zero dimensions`() {
        assertNull(DialInfo.parse(byteArrayOf(1, 2, 3)))
        assertNull(DialInfo.parse(buildInfo(0, 0, 4, 5000)))
    }

    @Test
    fun `remain space parses u64 and u32 fallbacks`() {
        assertEquals(1_000_000L, parseRemainSpace(hexToBytes("00 00 00 00 00 0F 42 40")))
        assertEquals(0x10C8E000L, parseRemainSpace(hexToBytes("10 C8 E0 00")))
        assertNull(parseRemainSpace(byteArrayOf()))
    }

    @Test
    fun `legacy identity parses mac and name`() {
        assertEquals("AA:BB:CC:DD:EE:FF", LegacyIdentity.parseMac(byteArrayOf(-86, -69, -52, -35, -18, -1)))
        assertEquals("BG02", LegacyIdentity.parseName(byteArrayOf(4) + "BG02".toByteArray()))
        // name length mismatch
        assertNull(LegacyIdentity.parseName(byteArrayOf(9) + "BG02".toByteArray()))
    }

    @Test
    fun `fitpro badge name detection`() {
        assertTrue(looksLikeFitProBadge("BG02"))
        assertTrue(looksLikeFitProBadge("BJ-1"))
        assertTrue(looksLikeFitProBadge("DG701"))
        assertTrue(!looksLikeFitProBadge("Pixel Buds"))
    }
}
