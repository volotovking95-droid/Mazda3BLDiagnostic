package ru.mazda3bl.diagnostic

import java.util.Locale

// ELM headers on, 11-bit CAN. Never combine frames from different responders.
internal fun modulePayload(raw: String, request: Int): String? {
    val id = (request + 8).toString(16).uppercase()
    var total = 0
    var seq = 1
    val data = StringBuilder()
    for (line in raw.lineSequence()) {
        val s = line.uppercase().filterNot { it.isWhitespace() }
        if (!s.startsWith(id)) continue
        val b = s.drop(3)
        if (!b.matches(Regex("[0-9A-F]{4,16}"))) return null
        when {
            b.startsWith("59") && total == 0 && b.length % 2 == 0 -> return b
            b.startsWith("0") && total == 0 -> {
                val n = b.take(2).toInt(16)
                if (n !in 1..7 || b.length % 2 != 0 || b.length < n*2+2) return null
                return b.substring(2,2+n*2)
            }
            b.startsWith("1") && total == 0 && b.length == 16 -> {
                total = b.substring(1,4).toInt(16)
                if (total !in 8..1023) return null
                data.append(b.drop(4))
            }
            b.startsWith("2") && total > 0 && b.length % 2 == 0 -> {
                if (b[1].digitToInt(16) != seq) return null
                seq = (seq+1) and 15
                data.append(b.drop(2))
                if (data.length >= total*2) return data.take(total*2).toString()
                if (b.length != 16) return null
            }
            else -> return null
        }
    }
    return null
}

internal fun udsDetails(raw: String, id: Int, expected: Int, sae: Boolean): List<String> {
    val p = modulePayload(raw,id) ?: return emptyList()
    if (expected !in 1..255 || !p.startsWith("5902") || p.length != 6+8*expected || p.substring(4,6) == "00") return emptyList()
    val result = mutableListOf<String>()
    for (entry in p.drop(6).chunked(8)) {
        val status = entry.takeLast(2).toInt(16)
        if (status == 0 || entry.take(6) == "000000") return emptyList()
        val kind = "PCBU"[entry.first().digitToInt(16) shr 2]
        val code = if (sae) "$kind${entry.first().digitToInt(16) and 3}${entry.substring(1,4)}-${entry.substring(4,6)}"
                   else "0x" + entry.take(6)
        val tags = listOfNotNull(if(status and 1 != 0) "тест не пройден" else null,
            if(status and 2 != 0) "сбой в этом цикле" else null,
            if(status and 32 != 0) "сбой после сброса" else null,
            if(status and 4 != 0) "ожидающий" else null, if(status and 8 != 0) "подтверждён" else null,
            if(status and 128 != 0) "запрошен индикатор" else null)
        result += "$code [${entry.takeLast(2)}] " + tags.joinToString(", ")
    }
    return result
}

internal suspend fun readModuleDetails(id: Int, ask: suspend (String)->String): String {
    val first = ask("1901FF")
    val raw = if(first.trim().equals("NO DATA",true) || first.isBlank()) ask("1901FF") else first
    val countText = moduleCount(raw,id)
    val count = countText.removePrefix("DTC: ").toIntOrNull() ?: return countText
    if (count == 0) return countText
    val info = modulePayload(raw,id)
    val sae = info?.takeIf { it.startsWith("5901") && it.length>=12 }?.substring(6,8)?.let { it == "00" || it == "04" } == true
    if (count > 255) return "$countText • список слишком велик"
    val entries = udsDetails(ask("1902FF"), id, count, sae)
    if(entries.isEmpty()) return "Записей: $count • перечень не подтверждён"
    val faults = entries.filter { it.substringAfter("[").take(2).toInt(16) and 0xAF != 0 }
    val skipped = count - faults.size
    return "DTC: ${faults.size}" + (if(skipped>0) " • незавершённых проверок без признаков сбоя: $skipped" else "") +
        faults.joinToString("") { "\n$it" }
}

internal suspend fun scanModules(ask: suspend (String)->String, onResult: (String,String)->Unit,
                                recoveryFailed: ()->Unit) {
    val protocol = ask("ATDPN").trim().uppercase().removePrefix("A")
    if (protocol !in setOf("6","8")) {
        onResult("CAN","Адресный опрос пропущен • нужен 11-битный CAN, ATDPN $protocol")
        return
    }
    suspend fun configure(cmd: String) {
        check(ask(cmd).trim().equals("OK",true)) { "ELM327 не подтвердил $cmd" }
    }
    try {
        configure("ATH1")
        for ((name,id) in moduleTargets) {
            configure("ATSH"+id.toString(16).uppercase())
            val details=readModuleDetails(id,ask)
            onResult(name,details)
            if((id==0x7E0 || id==0x7E1) && (details.startsWith("DTC:") || details.startsWith("Записей:"))) {
                for((did,label) in listOf("1E1C" to "TFT","1E12" to "GEAR")) {
                    val raw=ask("22$did")
                    if(id==0x7E0) onResult("PCM $label? $did",pcmProbe(did,raw))
                    else {
                        val bytes=modulePayload(raw,id)?.takeIf { it.startsWith("62$did") && it.length==(if(did=="1E1C") 10 else 8) }
                        onResult("TCM $label? $did",bytes?.let { "Ответ 7E9: "+it.drop(6)+" • формат не подтверждён" } ?: "Нет подтверждения")
                    }
                }
            }
        }
    } finally {
        try {
            configure("ATSH7DF")
            configure("ATH0")
        } catch (e: Exception) {
            recoveryFailed()
            throw e
        }
    }
}

// SAE PID A4 reports the active gear, not the selector mode.
internal fun blGear(data: List<Int>, speed: Int?): String? {
    if (data.size < 4 || data.take(4).any { it !in 0..255 } || speed == null || speed <= 0) return null
    val flags = data[0]
    if (flags and 2 == 0) return null
    val ratio = (data[2]*256+data[3])/1000.0
    if (kotlin.math.abs(ratio-MazdaBL.reverse)<=0.003) return "≈R"
    val index = MazdaBL.forward.indexOfFirst { kotlin.math.abs(it-ratio) <= 0.003 }
    return if (index >= 0) "≈${index + 1}" else null
}

internal fun fuelLoop(code: Int?) = when(code) {
    1 -> "Открытый контур • прогрев"
    2 -> "Замкнутый контур"
    4 -> "Открытый контур • нагрузка или торможение двигателем"
    8 -> "Открытый контур • неисправность"
    16 -> "Замкнутый контур • сбой обратной связи"
    else -> "Нет данных"
}

internal fun trimNote(short: Double?, long: Double?, loop: Int?): String {
    if (loop != 2 || short == null || long == null) return "Для оценки нужны обе коррекции и замкнутый контур."
    val sum = short + long
    val hint = when {
        sum > 10 -> "При устойчивом отклонении проверить подсос воздуха, MAF и давление топлива."
        sum < -10 -> "При устойчивом отклонении проверить форсунки, продувку EVAP и MAF."
        else -> "Сумма в пределах условных ±10 %."
    }
    return String.format(Locale.US,"Эвристика • STFT + LTFT = %+.1f %% • %s",sum,hint)
}

internal class ExchangeHistory(private val limit: Int = 1500) {
    private val rows = java.util.ArrayDeque<String>()
    fun add(ms: Long, cmd: String, delayMs: Long, response: String) {
        if (rows.size >= limit) rows.removeFirst()
        val text = response.replace("\r\n","\n").replace('\r','\n').replace("\n"," | ").replace('\t',' ')
        rows.addLast("$ms\t$cmd\t$delayMs\t" + if(text.length > 4096) text.take(4096)+" …" else text)
    }
    fun clear() = rows.clear()
    fun export() = "Unix_ms\tКоманда\tВремя_мс\tОтвет\n" + rows.joinToString("\n")
}

// Open-loop load/deceleration and fault modes do not justify assuming a stoichiometric mixture.
internal fun usableMaf(maf: Double?, loop: Int?): Double? =
    maf?.takeIf { it.isFinite() && it > 0.0 && (loop == null || loop == 2) }

