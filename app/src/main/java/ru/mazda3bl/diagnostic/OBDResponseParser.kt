package ru.mazda3bl.diagnostic

/** Pure OBD-II response parsers, separated from Compose for unit testing. */
internal fun decodeHexResponse(raw: String, service: String, pid: String): List<Int> {
    val marker = (service + pid).uppercase()
    val minimumBytes = when (pid.uppercase()) {
        "00", "20", "40", "60", "80", "A0", "C0", "E0", "A4", "A6" -> 4
        "0C", "10", "42" -> 2
        else -> 1
    }
    return raw.uppercase().lineSequence().mapNotNull { line ->
        val frame = line.trim().replace(Regex("\\s+"), "")
        if (!frame.matches(Regex("[0-9A-F]+"))) return@mapNotNull null
        val payload = when {
            frame.startsWith(marker) -> frame
            frame.matches(Regex("7E[89A-F][0-9A-F]+")) -> {
                val rest = frame.drop(3)
                when {
                    rest.startsWith(marker) -> rest
                    rest.length >= 2 && rest.drop(2).startsWith(marker) -> {
                        val length = rest.take(2).toInt(16)
                        if (length !in 1..7 || rest.length < 2 + length * 2) return@mapNotNull null
                        rest.drop(2).take(length * 2)
                    }
                    else -> return@mapNotNull null
                }
            }
            else -> return@mapNotNull null
        }
        val data = payload.drop(marker.length)
        if (data.length % 2 != 0 || data.length < minimumBytes * 2) return@mapNotNull null
        data.chunked(2).map { it.toInt(16) }
    }.firstOrNull() ?: emptyList()
}

internal fun decodeDtcResponse(raw: String, positiveResponse: String): List<String> {
    val marker = positiveResponse.uppercase()
    val payloads = raw.uppercase().lineSequence().mapNotNull { line ->
        val frame = line.trim().replace(Regex("\\s+"), "")
        if (!frame.matches(Regex("[0-9A-F]+"))) return@mapNotNull null
        // Headerless CAN responses include a DTC count byte; legacy replies may not.
        val message = if (frame.matches(Regex("7E[89A-F][0-9A-F]+"))) {
            val rest = frame.drop(3)
            if (rest.length < 2) return@mapNotNull null
            val length = rest.take(2).toInt(16)
            if (length !in 2..7 || rest.length < 2 + length * 2) return@mapNotNull null
            rest.drop(2).take(length * 2)
        } else frame
        if (!message.startsWith(marker)) return@mapNotNull null
        val data = message.drop(marker.length)
        if (data.length % 4 == 2) {
            val count = data.take(2).toInt(16)
            if (data.length != 2 + count * 4) return@mapNotNull null
            data.drop(2)
        } else if (data.length % 4 == 0) data else return@mapNotNull null
    }.toList()
    val codes = mutableListOf<String>()
    payloads.flatMap { it.chunked(4) }.forEach { chunk ->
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
