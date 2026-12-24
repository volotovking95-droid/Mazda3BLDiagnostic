package ru.mazda3bl.diagnostic

internal data class DemoMotion(val speed: Double, val rpm: Double, val gear: String)

// Illustrative shift points, deliberately isolated from vehicle readings.
internal fun demoMotion(selector: String, requested: Double, previous: String, accelerating: Boolean): DemoMotion {
    val speed = when (selector) {
        "P", "N" -> 0.0
        "R" -> requested.coerceIn(0.0, 15.0)
        else -> requested.coerceIn(0.0, 240.0)
    }
    if (selector == "P" || selector == "N") return DemoMotion(0.0, 800.0, selector)
    if (selector == "R") return DemoMotion(speed, MazdaBL.shaftRpm(speed, MazdaBL.reverse).coerceAtLeast(800.0), "R")
    val last = previous.lastOrNull()?.digitToIntOrNull() ?: 1
    val step = when {
        speed >= 75 || (last >= 4 && speed >= 66) -> 4
        speed >= 45 || (last >= 3 && speed >= 38) -> 3
        speed >= 22 || (last >= 2 && speed >= 16) -> 2
        else -> 1
    }
    val ratio = MazdaBL.forward[step-1]
    val slip = if (accelerating) (speed * 35).coerceAtMost(290.0) else 0.0
    return DemoMotion(speed, (MazdaBL.shaftRpm(speed, ratio) + slip).coerceIn(800.0, 7900.0), "$selector$step")
}

internal fun adapterReport(id: String, protocol: String, voltage: String, samples: List<Pair<String,Long>>): String {
    fun clean(s: String) = s.trim().replace(Regex("\\s+")," ").take(48)
    val version = clean(id).takeIf { it.isNotBlank() && it !in listOf("?", "OK", "ERROR", "NO DATA") }
    val bus = clean(protocol).uppercase().takeIf { Regex("A?[0-9A-C]").matches(it) }
    val volts = clean(voltage).uppercase().takeIf { Regex("[0-9]{1,2}([.,][0-9]+)? ?V").matches(it) }
    val delays = samples.filter { version != null && clean(it.first)==version }.map { it.second }.sorted()
    val timing = if (delays.isEmpty()) "—" else "${delays[delays.size/2]} мс, максимум ${delays.last()} мс"
    return listOf("Идентификатор: ${version ?: "—"}", "Протокол ATDPN: ${bus ?: "—"} • Питание: ${volts ?: "—"}",
        "Повторяемость ATI: ${delays.size}/${samples.size} • Медиана: $timing",
        if (version == null || delays.size < samples.size) "Ответы адаптера нестабильны или не распознаны"
        else if (bus == null || volts == null) "Часть команд не поддерживается или нет ответа"
        else "Команды адаптера выполнены").joinToString("\n")
}
