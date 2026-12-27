package com.openbadge.core.protocol

/**
 * Big-endian byte helpers used by the FitPro wire format.
 * Exposed internally; all protocol code works on [ByteArray].
 */
internal fun ByteArray.u16BE(offset: Int): Int {
    require(offset + 1 < size) { "u16 read out of bounds at $offset (size $size)" }
    return ((this[offset].toInt() and 0xFF) shl 8) or (this[offset + 1].toInt() and 0xFF)
}

internal fun ByteArray.u32BE(offset: Int): Long {
    require(offset + 3 < size) { "u32 read out of bounds at $offset (size $size)" }
    var v = 0L
    for (i in 0 until 4) v = (v shl 8) or (this[offset + i].toLong() and 0xFF)
    return v
}

internal fun putU16BE(target: ByteArray, offset: Int, value: Int) {
    target[offset] = ((value ushr 8) and 0xFF).toByte()
    target[offset + 1] = (value and 0xFF).toByte()
}

internal fun putU32BE(target: ByteArray, offset: Int, value: Long) {
    require(value in 0..0xFFFFFFFFL) { "u32 value out of range: $value" }
    target[offset] = ((value ushr 24) and 0xFF).toByte()
    target[offset + 1] = ((value ushr 16) and 0xFF).toByte()
    target[offset + 2] = ((value ushr 8) and 0xFF).toByte()
    target[offset + 3] = (value and 0xFF).toByte()
}

/** Unsigned sum of all bytes, wrapped to 32 bits (FitPro byte-sum checksum). */
fun byteSum(data: ByteArray, from: Int = 0, to: Int = data.size): Long {
    var sum = 0L
    for (i in from until to) sum += data[i].toLong() and 0xFF
    return sum and 0xFFFFFFFFL
}

/** Concatenate byte arrays. */
fun concatBytes(vararg parts: ByteArray): ByteArray {
    val total = parts.sumOf { it.size }
    val out = ByteArray(total)
    var offset = 0
    for (part in parts) {
        part.copyInto(out, offset)
        offset += part.size
    }
    return out
}

/** Lowercase hex dump used by protocol tests and diagnostics. */
fun ByteArray.toHexString(separator: String = " "): String =
    joinToString(separator) { (it.toInt() and 0xFF).toString(16).padStart(2, '0').uppercase() }

/** Parse a hex string like "CD 00 06" into bytes. Useful in tests. */
fun hexToBytes(hex: String): ByteArray {
    val clean = hex.filterNot { it.isWhitespace() || it == ',' }
    require(clean.length % 2 == 0) { "hex string must have an even number of digits" }
    return ByteArray(clean.length / 2) { clean.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
}
