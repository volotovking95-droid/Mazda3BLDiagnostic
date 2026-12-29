package ru.mazda3bl.diagnostic

internal class Road40 {
    private var time = -1L
    private var speed = 0.0
    private var rpm = 0.0
    private var gear = 0
    private var prior = 0
    private var stable = false
    private val seen = IntArray(5)
    private val hits = IntArray(5)
    private var compared = 0
    private var residual = 0.0
    private var lastRaw: Int? = null
    private var low = 65536
    private var high = -1
    private var rises = 0
    private var drops = 0
    private var same = 0
    private var voltageCount = 0
    private var fuelTime = -1L
    private var previousRate = 0.0
    private var previousSpeed = 0.0
    private var source = ""
    private var km = 0.0
    private var liters = 0.0
    private var covered = 0L
    fun reset() {
        time = -1L
        prior = 0
        fuelTime = -1L
        lastRaw = null
    }
    fun sample(t:Long, data:Map<String,Double>):String? {
        val v = data["speed"]
        val r = data["rpm"]
        val g = (data["gearEstimate"] ?: data["motionGear"])?.toInt() ?: 0
        stable = time >= 0 && t-time in 1L..1000L && g == prior && v != null && kotlin.math.abs(speed-v)<=2
        prior = g
        gear = g
        speed = v ?: -1.0
        rpm = r ?: -1.0
        time = if(v!=null && r!=null) t else -1L
        val key = if("fuelRate" in data) "fuelRate" else "estimatedLph"
        val rate = data[key]
        if(speed<0 || rpm<500 || ("fuelLoop" in data && data["fuelLoop"]!=2.0 && key=="estimatedLph")) {
            fuelTime = -1L
        } else if(rate!=null && rate.isFinite() && rate>=0) {
            val dt = t-fuelTime
            if(fuelTime>=0 && dt in 1L..3000L && source==key){
                km += (speed+previousSpeed)*dt/7200000.0
                liters += (rate+previousRate)*dt/7200000.0
                covered += dt
            }
            previousSpeed = speed
            previousRate = rate
            source = key
            fuelTime = t
        }
        val u = data["ecuVoltage"] ?: return null
        if(rpm<500 || u<=0 || u>=13) return null
        voltageCount++
        return "ЭБУ ниже 13 В • %.3f В • %d об/мин • %s км/ч".format(u,rpm.toInt(),v?.toInt()?.toString() ?: "—")
    }
    fun capture(index:Int,t:Long,x:Int){
        if(index==1){
            if(x==65535)return
            low=minOf(low,x)
            high=maxOf(high,x)
            lastRaw?.let { if(x>it) rises++ else if(x<it) drops++ else same++ }
            lastRaw=x
        } else if(time>=0 && t-time in 0L..1000L && stable && gear in 1..4 && x in 1..4 && speed>=30 && rpm>=500){
            seen[gear]++
            if(x==gear) hits[gear]++
            residual+=kotlin.math.abs(rpm-MazdaBL.shaftRpm(speed,MazdaBL.forward[x-1]))
            compared++
        }
    }
    fun report()=buildString {
        append("ЭБУ ниже 13 В при ≥500 об/мин • замеров $voltageCount. Длительность по отдельным точкам неизвестна.")
        if(compared>0){
            append("\n1E12 • совпадения с оценкой при стабильной передаче от 30 км/ч: ${hits.sum()}/$compared")
            for(i in 1..4) if(seen[i]>0) append(" • $i: ${hits[i]}/${seen[i]}")
            append("\nСреднее абсолютное отклонение от расчёта по 1E12 • ${(residual/compared).toInt()} об/мин. Это проверка гипотезы, проскальзывание не определено.")
        } else append("\n1E12 • нет устойчивых пар для сравнения")
        if(high>=0) append("\n1E1C • сырой диапазон $low…$high • рост $rises, снижение $drops, без изменения $same. Единицы неизвестны.")
        append("\nРасход по свежим парам • ${covered/1000} с • %.3f км / %.3f л".format(km,liters))
        if(km>=0.5) append(" • %.2f л/100 км".format(100*liters/km))
        append(" • трапеции, интервал до 3 с, MAF расчётный")
    }
}

internal fun lockCheck40(results:Map<String,String>,ids:Map<String,String>):String {
    val bcm=results.entries.firstOrNull{it.key.startsWith("BCM")}?.value
    val info=ids.entries.firstOrNull{it.key.startsWith("BCM")}?.value
    val status=when {
        bcm==null -> "выполните проверку блоков на стоянке"
        bcm.startsWith("DTC:") -> "получен ответ по ошибкам"
        else -> "чтение ошибок не подтверждено"
    }
    return "Автозапирание • BCM • $status\n"+(info ?: "Идентификация BCM отсутствует")+
        "\nПоддержка автозапирания по этим данным неизвестна. Проверьте реакцию штатной кнопки в мастере. Запись в BCM отключена."
}
