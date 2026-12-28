package ru.mazda3bl.diagnostic

internal data class DrivePoint(val ms: Long, val speed: Double, val rpm: Double, val rate: Double?, val estimated: Boolean)
internal data class DriveLog(
    val km: Double = 0.0, val liters: Double = 0.0, val estimated: Boolean = false,
    val history: List<DrivePoint> = emptyList(), val previous: DrivePoint? = null
) {
    val average get() = if (km >= 0.1 && liters > 0) liters * 100 / km else null
    fun range(level: Double?, capacity: Int): Int? {
        val avg = average ?: return null
        if (km < 1 || !avg.isFinite() || avg <= 0.0) return null
        val remaining = MazdaBL.remaining(level,capacity) ?: return null
        return (remaining * 100.0 / avg).toInt()
    }
    fun sample(ms: Long, speed: Double?, rpm: Double?, direct: Double?, maf: Double?): DriveLog {
        if (speed == null || rpm == null || speed !in 0.0..255.0 || rpm !in 0.0..16500.0)
            return copy(previous = null)
        val valid = direct?.takeIf { it.isFinite() && it >= 0 }
        val rate = if (rpm == 0.0) 0.0 else valid ?: MazdaBL.mafRate(maf)
        val p = DrivePoint(ms, speed, rpm, rate, valid == null && rpm > 0)
        val last = previous
        val recent = if(history.isEmpty() || (ms>=history.last().ms && ms-history.first().ms<=60000L)) history else history.filter { ms - it.ms in 0..60000L }
        val series = if (recent.isEmpty() || ms-recent.last().ms >= 400) recent + p else recent
        if (last == null || ms-last.ms !in 1..5000L || last.rate == null || rate == null)
            return copy(previous=p, history=series)
        val dt = (ms-last.ms) / 7200000.0
        return DriveLog(km + (last.speed+speed)*dt, liters + (last.rate+rate)*dt,
            estimated || last.estimated || p.estimated, series, p)
    }
}

internal val moduleTargets = linkedMapOf("PCM / ECM" to 0x7E0, "TCM" to 0x7E1,
    "ABS / DSC" to 0x760, "RCM / SRS" to 0x737, "BCM" to 0x726, "IC" to 0x720)

// Only accept a single CAN frame from the expected response ID, with or without PCI.
internal fun moduleCount(raw: String, request: Int): String {
    val id = (request + 8).toString(16).uppercase()
    var rejection: String? = null
    for (line in raw.lineSequence()) {
        val compact = line.uppercase().filterNot { it.isWhitespace() }
        if (!compact.startsWith(id)) continue
        val body = compact.drop(3)
        val match = Regex("^(?:06|6)?5901([0-9A-F]{2})[0-9A-F]{2}([0-9A-F]{4})(?:[0-9A-F]{2}){0,2}$").matchEntire(body)
        if (match != null) {
            if (match.groupValues[1] == "00") return "Нет доступной маски статуса"
            return "DTC: " + match.groupValues[2].toInt(16)
        }
        Regex("^(?:03|3)?7F19([0-9A-F]{2})(?:[0-9A-F]{2}){0,5}$").matchEntire(body)?.let {
            rejection = "Ответ NRC " + it.groupValues[1]
        }
    }
    return rejection ?: "Нет подтверждённого ответа"
}
internal fun demoDriveGear(speed: Double): String = when {
    speed < 22 -> "D1"
    speed < 45 -> "D2"
    speed < 75 -> "D3"
    else -> "D4"
}
