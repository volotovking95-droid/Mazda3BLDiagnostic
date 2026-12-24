package ru.mazda3bl.diagnostic

/**
 * Decodes SAE J1979 Service 01 PID A4.
 *
 * Data byte A bit 7 indicates actual-gear support. The gear value is bits 8..11
 * (high nibble of data byte B). Zero means neutral; 1..15 are reported gear
 * values. Value 1 can also represent reverse, so this decoder deliberately
 * does not claim to distinguish first gear from reverse.
 */
internal fun decodeActualGear(bytes: List<Int>): String? {
    if (bytes.size < 2 || bytes.any { it !in 0..255 }) return null
    if ((bytes[0] and 0x80) == 0) return null

    val gear = (bytes[1] ushr 4) and 0x0F
    return when (gear) {
        0 -> "N"
        1 -> "1/R" // SAE PID A4 cannot distinguish first gear from reverse.\n        in 2..15 -> gear.toString()
        else -> null
    }
}
