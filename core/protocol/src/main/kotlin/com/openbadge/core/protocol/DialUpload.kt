package com.openbadge.core.protocol

/**
 * Encodes the FitPro dial-upload (WatchTheme3) commands used to push a custom
 * background image to BG-series badges, and decodes the device replies.
 *
 * Upload sequence (single custom background):
 * 1. Blob: `u32BE(len) || encodedImageBytes`
 * 2. START  `0x1F`/cmd 2 → wait status ACK seq 0 (`1000`)
 * 3. DATA   `0x1F`/cmd 1, seq starting at 1 → wait status ACK seq n each time
 * 4. FINISH `0x1F`/cmd 3 with byte-sum of the whole blob → wait status SUCCESS (`2`)
 */
object DialUpload {
    /** Dial content type byte sent in START. */
    object DialType {
        /** Packed JieLi resource (algorithm 3 / 0). */
        const val RESOURCE: Int = 0

        /** MJPEG-in-AVI video/GIF (algorithm 4 devices accepting video). */
        const val AVI: Int = 1

        /** Baseline JFIF JPEG 4:4:4 (algorithm 4). */
        const val JPEG: Int = 2
    }

    /** Flags byte for a custom-background-only push. */
    const val FLAGS_CUSTOM_BG_ONLY: Int = 0x08

    /** Wraps encoded image bytes into the dial file blob: `u32BE(len) || bytes`. */
    fun buildFileBlob(encodedImage: ByteArray): ByteArray {
        val header = ByteArray(4)
        putU32BE(header, 0, encodedImage.size.toLong())
        return concatBytes(header, encodedImage)
    }

    /** START payload: dialId, type, flags, RGB, fileSize, empty style trailer. */
    fun buildStartPayload(
        fileSize: Int,
        dialType: Int,
        dialId: Int = FitPro.PICTURE_DIAL_ID,
        flags: Int = FLAGS_CUSTOM_BG_ONLY,
        backgroundRgb: Triple<Int, Int, Int> = Triple(0, 0, 0),
    ): ByteArray {
        require(fileSize >= 0) { "fileSize must be non-negative" }
        val payload = ByteArray(4 + 1 + 1 + 3 + 4 + 4)
        var o = 0
        putU32BE(payload, o, dialId.toLong()); o += 4
        payload[o++] = dialType.toByte()
        payload[o++] = flags.toByte()
        payload[o++] = backgroundRgb.first.toByte()
        payload[o++] = backgroundRgb.second.toByte()
        payload[o++] = backgroundRgb.third.toByte()
        putU32BE(payload, o, fileSize.toLong()); o += 4
        // bgStyle, timeStyle, mixCount, bgColor: no mix styles for custom bg.
        repeat(4) { payload[o++] = 0 }
        return payload
    }

    /** Full START frame for `blob`, sent on [FitPro.DIAL_MODULE]. */
    fun buildStartFrame(fileBlob: ByteArray, dialType: Int): ByteArray =
        FitProFrameCodec.encode(
            FitPro.DIAL_MODULE,
            FitPro.DialCmd.START,
            buildStartPayload(fileSize = fileBlob.size, dialType = dialType),
        )

    /**
     * Full DATA frame for chunk [seq] (1-based). Payload is
     * `u16BE(seq) || chunk || u32BE(byteSum(seq || chunk))`.
     */
    fun buildDataFrame(seq: Int, chunk: ByteArray): ByteArray {
        require(seq in 1..0xFFFF) { "dial data sequence is 1-based u16: $seq" }
        val head = ByteArray(2 + chunk.size)
        putU16BE(head, 0, seq)
        chunk.copyInto(head, 2)
        val sum = ByteArray(4)
        putU32BE(sum, 0, byteSum(head))
        return FitProFrameCodec.encode(
            FitPro.DIAL_MODULE,
            FitPro.DialCmd.DATA,
            concatBytes(head, sum),
        )
    }

    /** Full FINISH frame: byte-sum of the entire blob. */
    fun buildFinishFrame(fileBlob: ByteArray): ByteArray {
        val sum = ByteArray(4)
        putU32BE(sum, 0, byteSum(fileBlob))
        return FitProFrameCodec.encode(FitPro.DIAL_MODULE, FitPro.DialCmd.FINISH, sum)
    }

    /** Splits [fileBlob] into chunks of [chunkSize] bytes for DATA frames. */
    fun chunkBlob(fileBlob: ByteArray, chunkSize: Int): List<ByteArray> {
        require(chunkSize > 0) { "chunkSize must be positive" }
        if (fileBlob.isEmpty()) return emptyList()
        val chunks = ArrayList<ByteArray>((fileBlob.size + chunkSize - 1) / chunkSize)
        var offset = 0
        while (offset < fileBlob.size) {
            val end = minOf(offset + chunkSize, fileBlob.size)
            chunks += fileBlob.copyOfRange(offset, end)
            offset = end
        }
        return chunks
    }

    /** Dial-info request frame (`0x20`/cmd 2). */
    fun buildDialInfoRequest(): ByteArray =
        FitProFrameCodec.encode(FitPro.DIAL_INFO_MODULE, FitPro.InfoCmd.INFO)

    /** Upgrade-status poll frame (`0x20`/cmd 1). */
    fun buildStatusRequest(): ByteArray =
        FitProFrameCodec.encode(FitPro.DIAL_INFO_MODULE, FitPro.InfoCmd.STATUS)

    /**
     * Encodes a device-side status response frame. Real badges generate these
     * in firmware; fakes and test harnesses use this to answer the phone.
     */
    fun buildStatusFrame(statusCode: Long): ByteArray {
        val payload = ByteArray(4)
        putU32BE(payload, 0, statusCode)
        return FitProFrameCodec.encode(FitPro.DIAL_INFO_MODULE, FitPro.InfoCmd.STATUS, payload)
    }

    /** Free dial-space query frame (`0x20`/cmd 4). */
    fun buildRemainSpaceRequest(): ByteArray =
        FitProFrameCodec.encode(FitPro.DIAL_INFO_MODULE, FitPro.InfoCmd.REMAIN_SPACE)

    /** Post-connect legacy pair frame: `CD 00 06 12 01 0A 00 01 02`. */    fun buildLegacyPairFrame(): ByteArray =
        FitProFrameCodec.encode(moduleId = 0x12, commandId = 0x0A, payload = byteArrayOf(0x02))

    /** Short legacy probe frame on module `0x1A`. */
    fun buildLegacyProbe(commandId: Int): ByteArray =
        FitProFrameCodec.encode(FitPro.LEGACY_MODULE, commandId)

    /**
     * Dial chunk size: prefer the device `shortPkg` hint (capped by what fits in
     * a single GATT write). One complete CD frame must be written per GATT op.
     */
    fun chunkSize(profile: DialInfo?, maxWriteLength: Int = 512): Int {
        val fromDevice = profile?.shortPkgLength?.takeIf { it > 0 } ?: FitPro.DEFAULT_CHUNK
        val attCap = maxWriteLength - FitPro.DATA_FRAME_OVERHEAD
        require(attCap >= 1) { "GATT write limit too small: $maxWriteLength" }
        return minOf(fromDevice, attCap)
    }
}
