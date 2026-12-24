package ru.mazda3bl.diagnostic

/** SAE Mode 01 A4: A support flags, B status, C/D ratio. */
internal fun decodeActualGearRatio(bytes: List<Int>): Double? {
    if (bytes.size < 4 || bytes.any { it !in 0..255 } || bytes[0] and 2 == 0) return null
    return ((bytes[2] shl 8) or bytes[3]) / 1000.0
}

/** Raw standardized status, not a Mazda selector position. */
internal fun decodeActualGearStatus(bytes: List<Int>): Int? {
    if (bytes.size < 4 || bytes.any { it !in 0..255 } || bytes[0] and 1 == 0) return null
    return bytes[1] ushr 4
}
