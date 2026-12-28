package ru.mazda3bl.diagnostic

import java.io.File

/** Integrate independent streams only between closely spaced observations. */
internal class TripReview {
    private var speedTime = -1L
    private var engineTime = -1L
    private var speed = 0.0
    private var running = false
    private var stoppedRunning = false
    private var idleTime = -1L
    var distance = 0.0
        private set
    var speedMs = 0L
        private set
    var runningMs = 0L
        private set
    var idleMs = 0L
        private set
    var skippedMs = 0L
        private set
    private var movingMs = 0L
    private var parkedMs = 0L
    private var movingKm = 0.0
    private var gaps = 0
    private var longestGap = 0L
    private var cycles = 0
    private var partial = 0
    private val breakdown=TripBreakdown()
    val health27=Health27()
    val dynamics25=Dynamics25()
    val fuelKm25 get()=breakdown.coveredKm
    fun windows25()=breakdown.windows.text()
    val metrics23=Review23()
    val liters23 get()=breakdown.liters
    val estimate23 get()=breakdown.estimated
    val analysis=Analysis19()
    val insights = RoadInsights()
    private var voltageMin: Double? = null
    private var firstTemp: Double? = null
    private var endTemp: Double? = null
    private var loopTime = -1L
    private var closed = false
    private val trims = mutableMapOf<String, Mean>()
    private class Mean {
        var sum = 0.0
        var n = 0
        fun add(x: Double) { sum += x; n++ }
    }

    private val extra30=Review30()
    fun disconnect() {
        extra30.resetPair()
        insights.disconnect()
        analysis.reset()
        breakdown.reset()
        health27.reset()
        dynamics25.reset()
        metrics23.reset()
        speedTime = -1
        engineTime = -1
        idleTime = -1
        loopTime = -1
        closed = false
    }

    fun accept(t: Long, values: Map<String,Double>) {
        if (t < 0) return
        extra30.observe(t,values)
        val starts=insights.start.captured
        insights.observe(t,values)
        val s = values["speed"]?.takeIf { it in 0.0..255.0 }
        val rpm = values["rpm"]?.takeIf { it in 0.0..16383.75 }
        if ("cycleMs" in values) {
            cycles++
            if (s == null || rpm == null) partial++
        }
        if (s != null && t > speedTime) {
            val dt = t - speedTime
            if (speedTime >= 0) {
                if (dt <= 2000) {
                    distance += (speed + s) * dt / 7200000.0
                    speedMs += dt
                    // Mixed intervals stay in the overall average only.
                    if (speed > 0 && s > 0) {
                        movingMs += dt
                        movingKm += (speed + s) * dt / 7200000.0
                    } else if (speed == 0.0 && s == 0.0) parkedMs += dt
                } else {
                    skippedMs += dt
                    gaps++
                    longestGap = maxOf(longestGap, dt)
                }
            }
            speedTime = t
            speed = s
        }
        if (rpm != null && t > engineTime) {
            val on = rpm >= 500
            if (engineTime >= 0 && t-engineTime <= 2000) {
                if (running && on) runningMs += t-engineTime
                
            }
            running = on
            engineTime = t
            val idle = on && s == 0.0
            if (idle && stoppedRunning && idleTime >= 0 && t-idleTime in 1L..2000L)
                idleMs += t-idleTime
            idleTime = t
            stoppedRunning = idle
        }
        values["coolant"]?.takeIf { it in -40.0..215.0 }?.let {
            if (firstTemp == null) firstTemp = it
            endTemp = it
        }
        values["ecuVoltage"]?.takeIf { it.isFinite() && it > 0 }?.let {
            voltageMin = minOf(voltageMin ?: it, it)
        }
        values["fuelLoop"]?.let { loopTime = t; closed = it == 2.0 }
        metrics23.sample(t,values,closed && t-loopTime in 0L..5000L)
        health27.feed(t,values,closed && t-loopTime in 0L..5000L)
        dynamics25.feed(t,values,closed && t-loopTime in 0L..5000L)
        breakdown.add(t,values,closed && t-loopTime in 0L..5000L)
        analysis.sample(t,values,insights.start.captured>starts,closed && t-loopTime in 0L..5000L)
        if (closed && t-loopTime in 0L..5000L) {
            for (key in listOf("stft","ltft")) values[key]?.takeIf { it in -100.0..100.0 }?.let {
                trims.getOrPut(key) { Mean() }.add(it)
            }
        }
    }

    fun report() = buildList<String> {
        if (speedMs > 0) {
            add("По скорости OBD • %.2f км за %.1f мин".format(distance,speedMs/60000.0))
            add("Средняя скорость с остановками • %.1f км/ч".format(distance*3600000/speedMs))
            if (movingMs > 0) add("В движении • %.1f мин, средняя скорость %.1f км/ч".format(movingMs/60000.0, movingKm*3600000/movingMs))
            add("Без движения • %.1f мин".format(parkedMs/60000.0))
            val mixed = speedMs - movingMs - parkedMs
            if (mixed > 0) add("Начало движения и остановки • %.1f с учтены только в общей средней".format(mixed/1000.0))
        } else add("Для расчёта пути недостаточно измерений скорости")
        if (skippedMs > 0) add("Пропущено по скорости • %.1f с".format(skippedMs/1000.0))
        if (gaps > 0) add("Пауз между замерами скорости дольше 2 с • %d, самая длинная %.1f с. Путь за эти интервалы неизвестен.".format(gaps,longestGap/1000.0))
        if (runningMs > 0) {
            add("Работа двигателя ≈ %.3f ч".format(runningMs/3600000.0))
            if (speedMs > 0) add("Из них на месте не менее %.1f мин".format(idleMs/60000.0))
        }
        add(if (insights.start.captured > 0) "Зафиксировано запусков на месте • ${insights.start.captured}" else "Момент запуска не зафиксирован")
        addAll(insights.lines())
        addAll(analysis.lines())
        addAll(breakdown.lines())
        add(extra30.report())
        add(health27.report())
        add(windows25())
        dynamics25.report().takeIf{it.isNotBlank()}?.let{add(it)}
        add(metrics23.launchLine())
        add(metrics23.transmission())
        add(metrics23.shaftLine())
        metrics23.warmup()?.let{add(it)}
        firstTemp?.let { add("ОЖ в начале и конце • ${it.toInt()} → ${endTemp?.toInt()} °C") }
        voltageMin?.let { add("Минимум по ЭБУ • %.2f В за запись".format(it)) }
        for ((key,stat) in trims) add("${key.uppercase()} в замкнутом контуре • %+.2f%% (%d замеров)".format(stat.sum/stat.n,stat.n))
        if (cycles > 0) add("Неполных циклов скорости и оборотов • $partial из $cycles")
    }.joinToString("\n")

    companion object {
        fun read(dir: File): TripReview {
            val review = TripReview()
            val frame = mutableMapOf<String,Double>()
            var time = -1L
            File(dir,"samples.csv").forEachLine { row ->
                val f = row.split(',',limit=4)
                if (f.size != 4) return@forEachLine
                val t = f[1].toLongOrNull() ?: return@forEachLine
                val v = f[3].toDoubleOrNull()?.takeIf { it.isFinite() } ?: return@forEachLine
                if (t < time || t < 0) return@forEachLine
                if (t != time) {
                    review.accept(time,frame)
                    frame.clear()
                    time = t
                }
                if (f[2] == "connection") review.disconnect()
                frame[f[2]] = v
            }
            review.accept(time,frame)
            return review
        }
    }
}

internal class OptionalPidRetry {
    private val misses = mutableMapOf<String,Int>()
    private val retry = mutableMapOf<String,Long>()
    fun allowed(pid: String, now: Long) = now >= (retry[pid] ?: 0L)
    fun observe(pid: String, valid: Boolean, now: Long): Boolean {
        if (pid == "0C" || pid == "0D" || pid == "A4") return false
        if (valid) {
            retry.remove(pid)
            misses.remove(pid)
            return false
        }
        val n = (misses[pid] ?: 0) + 1
        misses[pid] = n
        if (n < 3) return false
        retry[pid] = now + 60000L
        return true
    }
}

internal fun stationaryReplies(speed: String, rpm: String): Boolean {
    fun clean(s: String) = s.trim().replace(" ","").uppercase()
    return clean(speed) == "410D00" && clean(rpm) == "410C0000"
}
