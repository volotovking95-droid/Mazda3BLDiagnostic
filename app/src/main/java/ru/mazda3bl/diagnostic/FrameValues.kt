package ru.mazda3bl.diagnostic

import java.util.Locale

internal val frameLabels = linkedMapOf(
    "0C" to "Обороты", "0D" to "Скорость", "05" to "ОЖ", "04" to "Нагрузка",
    "06" to "Коррекция STFT", "07" to "Коррекция LTFT", "0B" to "Давление MAP",
    "0F" to "Температура впуска", "10" to "Расход воздуха", "11" to "Дроссель",
    "0E" to "Угол зажигания", "42" to "Напряжение ЭБУ"
)

// Payload follows 42 PID. Require frame 00 and all bytes used by this PID.
internal fun frameValue(pid: String, data: List<Int>): String? {
    if (data.size < 2 || data[0] != 0 || data.any { it !in 0..255 }) return null
    val a = data[1]
    fun decimal(value: Double, unit: String) = String.format(Locale.US, "%.2f %s", value, unit)
    return when (pid) {
        "0C", "10", "42" -> {
            val word = a * 256 + (data.getOrNull(2) ?: return null)
            when (pid) {
                "0C" -> decimal(word / 4.0, "об/мин")
                "10" -> decimal(word / 100.0, "г/с")
                else -> decimal(word / 1000.0, "В")
            }
        }
        "0D" -> "$a км/ч"
        "05", "0F" -> "${a - 40} °C"
        "04", "11" -> decimal(a * 100.0 / 255, "%")
        "06", "07" -> decimal((a - 128) * 100.0 / 128, "%")
        "0B" -> "$a кПа"
        "0E" -> decimal(a / 2.0 - 64, "°")
        else -> null
    }
}

// A missing page in the support bitmap must not permanently suppress gear data.
// Retry once every 40 cycles, then use normal cadence after a valid response.
internal fun shouldReadGear(cycle: Int, supported: Set<Int>, previous: String?) =
    cycle % (if (0xA4 in supported || previous != null) 4 else 40) == 0
