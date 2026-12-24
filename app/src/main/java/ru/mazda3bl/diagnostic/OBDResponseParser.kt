package ru.mazda3bl.diagnostic

/** Pure OBD-II response parsers, separated from Compose for unit testing. */
internal fun decodeHexResponse(raw: String, service: String, pid: String): List<Int> {
    val marker = (service + pid).uppercase()
    val responseLine = raw.uppercase().lineSequence()
        .map { it.replace(Regex("[^0-9A-F]"), "") }
        .firstOrNull { line ->
            val index = line.indexOf(marker)
            index >= 0 && line.length >= index + marker.length + 2
        } ?: return emptyList()
    val index = responseLine.indexOf(marker)
    return responseLine.substring(index + marker.length).chunked(2)
        .takeWhile { it.length == 2 }
        .mapNotNull { it.toIntOrNull(16) }
}

internal fun decodeDtcResponse(raw: String, positiveResponse: String): List<String> {
    val marker = positiveResponse.uppercase()
    val responseLine = raw.uppercase().lineSequence()
        .map { it.replace(Regex("[^0-9A-F]"), "") }
        .firstOrNull { line ->
            val start = line.indexOf(marker)
            start >= 0 && line.length >= start + marker.length + 4
        } ?: return emptyList()
    val start = responseLine.indexOf(marker)
    val payload = responseLine.substring(start + marker.length)
    val codes = mutableListOf<String>()
    payload.chunked(4).forEach { chunk ->
        if (chunk.length != 4) return@forEach
        val a = chunk.substring(0, 2).toIntOrNull(16) ?: return@forEach
        val b = chunk.substring(2, 4).toIntOrNull(16) ?: return@forEach
        if (a == 0 && b == 0) return@forEach
        val system = listOf("P", "C", "B", "U")[(a shr 6) and 3]
        val code = system + ((a shr 4) and 3) + (a and 15).toString(16).uppercase() +
            (b shr 4).toString(16).uppercase() + (b and 15).toString(16).uppercase()
        codes += code
    }
    return codes.distinct()
}

/** Decode the SAE J1979 Mode 01 support bitmap for one 0x20 PID page. */
internal fun decodeSupportedPids(raw: String, basePid: Int): Set<Int> {
    if (basePid !in 0x00..0xE0 || basePid % 0x20 != 0) return emptySet()
    val frames = raw.lineSequence().map { decodeHexResponse(it, "41", basePid.toString(16).padStart(2, '0')) }.filter { it.size >= 4 }.toList()
    if (frames.isEmpty()) return emptySet()
    val bytes = List(4) { index -> frames.fold(0) { acc, frame -> acc or frame[index] } }
    val supported = linkedSetOf<Int>()
    for (bitIndex in 0 until 32) {
        val byteIndex = bitIndex / 8
        val bitInByte = 7 - (bitIndex % 8)
        if ((bytes[byteIndex] and (1 shl bitInByte)) != 0) supported += basePid + bitIndex + 1
    }
    return supported
}
