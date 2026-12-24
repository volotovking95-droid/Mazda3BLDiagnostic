package ru.mazda3bl.diagnostic

/**
 * Decodes SAE J1979 Mode 01 PID A4 (Transmission Actual Gear).
 *
 * The response is a 16-bit transmission gear ratio in thousandths:
 * ratio = (A * 256 + B) / 1000. PID A4 does NOT contain a gear number or
 * a reverse/first-gear flag. Mapping the ratio to a numbered gear requires
 * verified vehicle/TCM calibration data, so this function returns the ratio.
 */
internal fun decodeActualGearRatio(bytes: List<Int>): Double? {
    if (bytes.size < 2 || bytes.any { it !in 0..255 }) return null
    val rawRatio = (bytes[0] shl 8) or bytes[1]
    if (rawRatio == 0 || rawRatio == 0xFFFF) return null
    return rawRatio / 1000.0
}
