package ru.mazda3bl.diagnostic

import java.io.File

/** A start requires adjacent samples, including a stationary zero and two running readings. */
internal class StartWindow {
    private val recent35 = mutableListOf<Pair<Long,Double>>()
    private var zero = -1L
    private var previous = -1L
    private var rise = -1L
    private var before: Double? = null
    private var low: Double? = null
    private var adapterBefore: Double? = null
    private var adapterTime = -1L
    private var adapterLow: Double? = null
    private var samples = 0
    var captured = 0
        private set
    var latest: String? = null
        private set

    fun reset() {
        zero = -1
        recent35.clear()
        previous = -1
        rise = -1
        before = null
        low = null
        adapterBefore = null
        adapterLow = null
        adapterTime = -1L
        samples = 0
    }

    fun sample(t: Long, v: Map<String,Double>) {
        val rpm = v["rpm"] ?: return
        if (previous >= 0 && t-previous !in 1L..2000L) reset()
        previous = t
        if (v["speed"] != 0.0 || !rpm.isFinite() || rpm < 0) { reset(); return }
        val voltage = v["ecuVoltage"]?.takeIf { it.isFinite() && it > 0 }
        val adapter = v["adapterVoltage"]?.takeIf { it.isFinite() && it > 0 }
        if (rpm == 0.0) {
            recent35.removeAll { t-it.first > 3000 }
            if (voltage != null) recent35.add(t to voltage)
            if (adapter != null && adapter < 13.5) {
                adapterBefore = adapter
                adapterTime = t
            } else if (t-adapterTime > 1500) adapterBefore = null
            adapterLow = null
            zero = t
            val drop = recent35.indexOfLast { it.second >= (voltage ?: 100.0)+0.8 }
            before = recent35.getOrNull(drop)?.second ?: voltage
            rise = -1
            val sag = if(drop>=0) recent35.drop(drop+1) else emptyList()
            low = sag.minOfOrNull { it.second }
            samples = sag.size
            return
        }
        if (zero < 0 || t-zero > 30000) { reset(); return }
        if (adapter != null) adapterLow = minOf(adapterLow ?: adapter,adapter)
        if (voltage != null) {
            samples++
            low = minOf(low ?: voltage,voltage)
        }
        if (rpm < 500) { rise = -1; return }
        if (rise < 0) { rise = t; return }
        captured++
        latest = buildList<String> {
            add("Запуск • от последнего нуля до ≥500 об/мин ≈ %.2f с".format((rise-zero)/1000.0))
            before?.let { add("ЭБУ до просадки или последний замер при 0 об/мин %.2f В".format(it)) }
            adapterBefore?.let { add("ELM при нулевых оборотах %.2f В".format(it)) }
            adapterLow?.let { add("Минимум по ELM в окне запуска %.2f В".format(it)) }
            low?.let { add("Минимум ЭБУ в окне запуска с учётом просадки при 0 об/мин %.2f В ($samples зам.)".format(it)) }
            if(samples>0 && before!=null && low!=null && before!!>low!!) add("Наблюдаемое падение %.2f В".format(before!!-low!!))
            add("ELM может пропустить просадку напряжения")
        }.joinToString("\n")
        reset()
    }
}

internal class RoadInsights {
    val start = StartWindow()
    private var last = -1L
    private var previousGear: Int? = null
    private val byGear = LongArray(5)
    private var moving = 0L
    private var oldMoving = false
    private var oldMil: Boolean? = null
    private var oldCount: Double? = null
    val markers = mutableListOf<Long>()

    fun disconnect() {
        start.reset()
        last = -1
        oldMil = null
        oldCount = null
    }

    fun observe(t: Long, v: Map<String,Double>) {
        start.sample(t,v)
        val isMoving = (v["speed"] ?: 0.0)>0
        val g = v["motionGear"]?.takeIf { it in 1.0..4.0 && it%1.0==0.0 }?.toInt()
        val dt = t-last
        if (last>=0 && dt in 1L..2000L && oldMoving && isMoving) {
            moving += dt
            if (g != null && previousGear == g) byGear[g] += dt
        }
        previousGear = g
        oldMoving = isMoving
        last = t
        var flag = false
        v["mil"]?.let {
            if (it==1.0 && oldMil != true) flag = true
            oldMil = it==1.0
        }
        v["confirmedCount"]?.let {
            if (it > (oldCount ?: 0.0)) flag = true
            oldCount = it
        }
        if (flag && markers.size < 100) markers.add(t)
    }

    fun lines() = buildList<String> {
        start.latest?.let { add(it) }
        if (moving>0 && byGear.sum()>0) {
            add("Расчётные передачи при движении вперёд • %.0f%% времени движения".format(100.0*byGear.sum()/moving))
            add((1..4).joinToString("  ·  ") { "≈$it  %.1f с".format(byGear[it]/1000.0) })
        }
        if (markers.isNotEmpty()) add("MIL или рост числа кодов • отметки в секундах от начала записи: " +
            markers.joinToString { "%.1f".format(it/1000.0) })
    }
}

internal fun pcmProbe(did: String, raw: String): String {
    val p = modulePayload(raw,0x7E0) ?: return "нет проверенного ответа PCM"
    if (p.startsWith("7F22") && p.length == 6) return "отказ PCM • NRC "+p.takeLast(2)
    if (!p.startsWith("62$did")) return "не совпадает идентификатор"
    val bytes = p.drop(6)
    val width = when(did) { "1E1C" -> 4; "1E12" -> 2; else -> return "неизвестный DID" }
    if (bytes.length != width) return "длина отличается от ожидаемой • $bytes"
    return "ответ PCM $bytes • назначение не подтверждено"
}

internal fun exchangeStats(file: File): String {
    if (!file.isFile) return ""
    var requests = 0L
    var total = 0L
    var peak = 0L
    var errors = 0
    val misses = mutableMapOf<String,Int>()
    file.forEachLine { row ->
        val f = row.split('\t',limit=5)
        if (f.size != 5) return@forEachLine
        val delay = f[3].toLongOrNull()?.takeIf { it>=0 } ?: return@forEachLine
        requests++
        total += delay
        peak = maxOf(peak,delay)
        if (f[4]=="IO_ERROR") errors++
        if (f[4].isBlank() || f[4].contains("NO DATA",true)) misses[f[2]] = (misses[f[2]] ?: 0)+1
    }
    if (requests==0L) return ""
    return buildList<String> {
        add("ELM • $requests запросов, в среднем ${total/requests} мс, максимум $peak мс")
        add("Ошибок ввода-вывода $errors • без данных ${misses.values.sum()}")
        if (misses.isNotEmpty()) add(misses.entries.sortedByDescending { it.value }.take(5).joinToString(" · ") { "${it.key} × ${it.value}" })
    }.joinToString("\n")
}

internal fun thinPlot(points: List<Pair<Long,Double>>): List<Pair<Long,Double>> {
    if (points.size <= 2000) return points
    val out = mutableListOf(points.first())
    for (group in points.chunked((points.size+899)/900)) {
        val min = group.minBy { it.second }
        val max = group.maxBy { it.second }
        if (min.first <= max.first) { out.add(min); out.add(max) }
        else { out.add(max); out.add(min) }
    }
    out.add(points.last())
    return out
}

internal const val BOOK_HEADER = "Mazda3BL maintenance v1"
internal fun bookRows(text: String): List<String> {
    val lines = text.lineSequence().iterator()
    require(lines.hasNext() && lines.next()==BOOK_HEADER)
    val rows = mutableListOf<String>()
    for (line in lines) {
        if (line.isBlank()) continue
        require(line.length <= 512 && rows.size < 10000)
        val f = line.split('\t')
        require(f.size in 3..5 && f[1].isNotBlank() && f[1].length<=180)
        require(f.none { field -> field.any { it.isISOControl() || it=='\uFFFD' } })
        require(java.time.LocalDate.parse(f[0]) <= java.time.LocalDate.now())
        require(f[2].endsWith(" км") && f[2].removeSuffix(" км").toInt()>=0)
        for (extra in f.drop(3)) {
            if (extra.startsWith("Следующее ТО при ") && extra.endsWith(" км"))
                require(extra.removePrefix("Следующее ТО при ").removeSuffix(" км").toInt()>=0)
            else {
                val cost = extra.removeSuffix(" ₽").toDouble()
                require(extra.endsWith(" ₽") && cost.isFinite() && cost>=0)
            }
        }
        rows.add(line)
    }
    require(rows.isNotEmpty())
    return rows
}

internal fun eventCsv(dir: File, output: java.io.OutputStream): Int {
    val times = TripReview.read(dir).insights.markers
    var i = 0
    output.bufferedWriter().use { writer ->
        writer.write("elapsed_ms,parameter,value\n")
        File(dir,"samples.csv").forEachLine { row ->
            val f=row.split(',',limit=4)
            if (f.size!=4) return@forEachLine
            val t=f[1].toLongOrNull() ?: return@forEachLine
            while (i<times.size && t>times[i]+30000) i++
            if (i<times.size && t>=times[i]-60000) writer.write("$t,${f[2]},${f[3]}\n")
        }
    }
    return times.size
}

internal fun newBookRows(existing: List<String>, rows: List<String>): List<String> {
    val known=existing.toHashSet()
    return rows.filter { known.add(it) }
}
