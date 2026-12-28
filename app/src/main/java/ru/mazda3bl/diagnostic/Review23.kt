package ru.mazda3bl.diagnostic

import java.time.LocalDate
import kotlin.math.abs

internal enum class Flag(val caption:String){
    UNKNOWN("Мало данных"), OK("В пределах проверки"), CHECK("Проверить"), ALERT("Отклонение")
}
internal data class Finding(val title:String,val flag:Flag,val detail:String)

internal class Review23 {
    private var lastOff=-1L
    private var offV:Double?=null
    private var low:Double?=null
    private var crank=-1L
    private var starterRpm=0
    private var fired=-1L
    private var baseline:Double?=null
    private var minimum:Double?=null
    private var after:Double?=null
    private var latestStart=""
    private var firstCool:Double?=null
    private var firstAt=-1L
    private var warmSeconds:Long?=null
    private var latestCool:Double?=null
    private var coolTime=-1L
    private var maxCool:Double?=null
    private var coolN=0
    private var voltageN=0
    private var runningMin:Double?=null
    private var shaftPairs=0
    private var shaftDelta=0.0
    private var mafN=0
    private var mafSum=0.0
    private var throttleN=0
    private var throttleSum=0.0
    private var roadN=0
    private var roadSum=0.0
    private var launchTemp:Double?=null
    private var lastGear=0
    private var lastGearAt=-1L
    private var lastSpeed=0.0
    private var lastRpm=0.0
    private var gearN=0
    private var up=0
    private var down=0
    private var widest=0L
    private var flares=0
    private var steady=0
    private var cycles=0
    private var missed=0
    private var readings=0
    private var errors=0
    private var trimN=0
    private var trimSum=0.0
    private var trimOutside=0
    private var engineN=0
    private var engineSum=0.0
    private var engineSquare=0.0

    fun reset(){
        lastOff=-1;offV=null;low=null;crank=-1;starterRpm=0;fired=-1
        lastGear=0;latestCool=null;coolTime=-1
        if(warmSeconds==null){firstAt=-1;firstCool=null}
    }

    fun sample(t:Long,v:Map<String,Double>,closed:Boolean){
        val rpm=v["rpm"]?.takeIf{it in 0.0..16383.75}
        val speed=v["speed"]?.takeIf{it in 0.0..255.0}
        val volts=v["ecuVoltage"]?.takeIf{it in 0.1..65.535}
        if("cycleMs" in v){cycles++; if(rpm==null || speed==null) missed++}
        v["confirmedCount"]?.takeIf{it in 0.0..127.0}?.let { readings++;errors=maxOf(errors,it.toInt()) }
        if((v["mil"] ?: 0.0)>0) errors=maxOf(1,errors)
        v["coolant"]?.takeIf{it in -40.0..215.0}?.let {
            coolN++;latestCool=it;coolTime=t;maxCool=maxOf(maxCool ?: it,it)
            if(firstAt<0){firstAt=t;firstCool=it}
            if(warmSeconds==null && firstCool!!<75 && it>=75) warmSeconds=(t-firstAt)/1000
        }
        if(rpm!=null && rpm>=500 && volts!=null){
            voltageN++;runningMin=minOf(runningMin ?: volts,volts)
            if(fired>=0 && t-fired in 2000L..15000L && after==null) after=volts
        }
        if(speed==0.0 && rpm!=null){
            if(rpm==0.0){
                lastOff=t;offV=volts;crank=-1;low=null;starterRpm=0;fired=-1
            } else if(lastOff>=0 && t-lastOff in 1L..15000L){
                if(rpm<500){
                    if(crank<0) crank=t
                    starterRpm=maxOf(starterRpm,rpm.toInt())
                    if(volts!=null) low=minOf(low ?: volts,volts)
                } else {
                    launchTemp=latestCool?.takeIf{t-coolTime in 0L..15000L}
                    fired=t;baseline=offV;minimum=low;after=null
                    latestStart=if(crank>=0) "От первого замера прокрутки до 500 об/мин: ${t-crank} мс • пик до запуска $starterRpm об/мин" else "Запуск между замерами, прокрутка не измерена"
                    lastOff=-1
                }
            }
        } else if(speed!=null && speed>0) lastOff=-1
        val warm=(latestCool ?: -40.0)>=75 && t-coolTime in 0L..15000L
        if(warm && closed && speed==0.0 && rpm!=null && rpm in 500.0..1200.0){
            v["maf"]?.takeIf{it>0 && it.isFinite()}?.let{mafSum+=it;mafN++}
            v["throttle"]?.takeIf{it in 0.0..100.0}?.let{throttleSum+=it;throttleN++}
            engineN++;engineSum+=rpm;engineSquare+=rpm*rpm
            v["ltft"]?.takeIf{it in -100.0..100.0}?.let {
                trimN++;trimSum+=it
                if(abs(it)>15) trimOutside++
            }
        }
        if(warm && closed && speed!=null && rpm!=null && speed>=30 && rpm in 1200.0..3500.0) v["ltft"]?.takeIf{it in -100.0..100.0}?.let{roadSum+=it;roadN++}
        if(speed==null || rpm==null || speed==0.0 || rpm<500){lastGear=0;return}
        val g=v["gearEstimate"] ?: return
        if(g !in 1.0..4.0 || g!=g.toInt().toDouble()){lastGear=0;return}
        gearN++
        if(lastGear>0 && t-lastGearAt in 1L..2200L){
            if(g.toInt()!=lastGear){
                if(g>lastGear) up++ else down++
                widest=maxOf(widest,t-lastGearAt)
            } else if(speed>=30 && abs(speed-lastSpeed)<=2){
                if(g>=3 && speed>=50){
                    val expected=MazdaBL.shaftRpm(speed,MazdaBL.forward[g.toInt()-1])
                    shaftPairs++;shaftDelta+=abs(rpm-expected)
                }
                steady++
                if(rpm-lastRpm>=500) flares++
            }
        }
        lastGear=g.toInt();lastGearAt=t;lastSpeed=speed;lastRpm=rpm
    }

    private fun fmt(v:Double?)=v?.let{"%.2f".format(it)} ?: "—"
    fun shaftLine()=if(shaftPairs>0) "3–4-я передача при ровной скорости от 50 км/ч • среднее абсолютное расхождение с расчётом при блокировке %.0f об/мин, пар %d. Состояние блокировки не считано.".format(shaftDelta/shaftPairs,shaftPairs) else "Для сравнения с расчётом при блокировке нужны пары A4 на 3–4-й передаче от 50 км/ч."
    fun profile24(old:List<Review23>)=buildList<String>{
        fun metric(name:String,units:String,limit:Double,get:(Review23)->Double?){
            val x=get(this@Review23) ?: return
            val h=old.mapNotNull(get).take(10)
            val reference=if(h.size>=3) {
                val a=h.sorted()
                val median=(a[a.size/2]+a[(a.size-1)/2])/2
                val trend=if(h.take(3).asReversed().plus(x).zipWithNext().all{abs(it.second)>abs(it.first)} && abs(x)-abs(h[2])>=limit) " • растёт 3 поездки подряд" else ""
                " • медиана %.2f по %d поездкам, Δ %+.2f".format(median,h.size,x-median)+trend
            } else " • для базы ещё ${3-h.size}"
            add(name+" %.2f ".format(x)+units+reference)
        }
        metric("Холостой ход","об/мин",100.0){if(it.engineN>=10) it.engineSum/it.engineN else null}
        metric("ДМРВ","г/с",0.5){if(it.mafN>=3) it.mafSum/it.mafN else null}
        metric("Дроссель","%",2.0){if(it.throttleN>=3) it.throttleSum/it.throttleN else null}
        metric("LTFT","%",4.0){if(it.trimN>=5) it.trimSum/it.trimN else null}
        if(trimN>=5 && roadN>=5 && trimSum/trimN>10 && trimSum/trimN-roadSum/roadN>=8)
            add("Положительная LTFT на месте выше дорожной. Проверьте герметичность впуска и показания ДМРВ. Подсос не подтверждён.")
        if(warmSeconds!=null && firstCool!=null){
            val similar=old.filter{it.firstCool!=null && abs(it.firstCool!!-firstCool!!)<=5}.mapNotNull{it.warmSeconds}
            if(similar.size>=3){
                val base=similar.sorted()[similar.size/2]
                add("До 75 °C • ${warmSeconds} с, обычно $base с при близкой начальной температуре."+
                    if(warmSeconds!!>base*1.5) " Сравните маршрут и отопление, проверьте термостат при повторении." else "")
            }
        }
        val starts=(listOf(this@Review23)+old).filter{it.minimum!=null && it.launchTemp!=null}
        val frost=starts.filter{it.launchTemp!!<0}.mapNotNull{it.minimum}
        val mild=starts.filter{it.launchTemp!!>=15}.mapNotNull{it.minimum}
        if(frost.isNotEmpty() && mild.isNotEmpty())
            add("Средний минимум при прокрутке • ОЖ ниже 0 °C %.2f В (%d), от 15 °C %.2f В (%d).".format(frost.average(),frost.size,mild.average(),mild.size))
        if(isEmpty()) add("Для профиля нужны сопоставимые прогретые поездки. Накопите минимум три записи с замерами на стоянке.")
    }.joinToString("\n")
    fun launchLine():String {
        val drop=baseline?.let { base -> minimum?.let { base-it } }
        return if(latestStart.isEmpty()) "Запуск с неподвижного состояния не зафиксирован" else
            "$latestStart\nЭБУ, В • до ${fmt(baseline)}, минимум при прокрутке ${fmt(minimum)}, через 2–15 с ${fmt(after)}. Разница до и при прокрутке ${fmt(drop)} В."
    }
    fun transmission()="A4 • замеров $gearN, вверх $up, вниз $down. " +
        (if(widest>0) "Максимальное окно смены $widest мс между отсчётами. " else "")+
        "На одной передаче при ровной скорости рост от 500 об/мин в $flares из $steady пар. Это не замер времени переключения или подтверждение пробуксовки."
    fun warmup()=warmSeconds?.let{"От ${firstCool?.toInt()} до 75 °C за ${it/60} мин ${it%60} с от первого замера."}
    fun compare(old:Review23):String{
        val items=buildList {
            if(engineN>=10 && old.engineN>=10) add("Средние обороты на прогретой стоянке %+.0f об/мин".format(engineSum/engineN-old.engineSum/old.engineN))
            if(trimN>=5 && old.trimN>=5) add("LTFT %+.1f п. п.".format(trimSum/trimN-old.trimSum/old.trimN))
            if(minimum!=null && old.minimum!=null) add("Минимум при прокрутке %+.2f В".format(minimum!!-old.minimum!!))
            if(cycles>=10 && old.cycles>=10) add("Доля неполных циклов %+.1f п. п.".format(100.0*missed/cycles-100.0*old.missed/old.cycles))
        }
        return items.joinToString("\n").ifBlank{"Недостаточно сопоставимых замеров"}
    }
    fun cards(hot:Double,lowV:Double):List<Finding>{
        val mean=engineSum/maxOf(engineN,1)
        val sd=kotlin.math.sqrt((engineSquare/maxOf(engineN,1)-mean*mean).coerceAtLeast(0.0))
        val trimRisk=trimN>=5 && trimOutside*5>=trimN*4
        return listOf(
            Finding("Двигатель",when{engineN<10->Flag.UNKNOWN;sd>100 || trimRisk->Flag.CHECK;else->Flag.OK},
                if(engineN<10) "Нужно 10 замеров на прогретой стоянке в замкнутом контуре." else
                "Среднее %.0f об/мин, разброс σ %.0f. ".format(mean,sd)+if(trimRisk) "Сравните LTFT на месте и в движении." else "Сравнивайте при одинаковой нагрузке."),
            Finding("АКПП",when{flares>0->Flag.CHECK;steady<5->Flag.UNKNOWN;else->Flag.OK},transmission()),
            Finding("Охлаждение",when{(maxCool ?: -40.0)>=hot->Flag.ALERT;coolN<5->Flag.UNKNOWN;else->Flag.OK},
                "Пик ${maxCool?.toInt() ?: "—"} °C • порог ${hot.toInt()} °C. "+(warmup() ?: "Полный прогрев не измерен.")),
            Finding("Топливная система",when{trimN<5->Flag.UNKNOWN;trimRisk->Flag.CHECK;else->Flag.OK},
                if(trimN==0) "Нет LTFT на прогретой стоянке." else "Средняя LTFT %+.1f%% • за ±15%% в %d из %d замеров.".format(trimSum/trimN,trimOutside,trimN)),
            Finding("АКБ и зарядка",when{(runningMin ?: 100.0)<lowV->Flag.CHECK;voltageN<5->Flag.UNKNOWN;else->Flag.OK},
                "При работе двигателя минимум по ЭБУ ${fmt(runningMin)} В • порог ${fmt(lowV)} В.\n"+launchLine()),
            Finding("Данные датчиков",when{cycles<10->Flag.UNKNOWN;missed*10>cycles->Flag.CHECK;else->Flag.OK},
                "Без скорости или оборотов $missed из $cycles циклов. При пропусках проверьте связь с ELM327."),
            Finding("Ошибки ЭБУ",when{errors>0->Flag.ALERT;readings==0->Flag.UNKNOWN;else->Flag.OK},
                when{errors>0->"Зафиксирован MIL или ненулевой счётчик. Откройте «Ошибки» и сохраните стоп-кадр.";readings==0->"Счётчик не получен.";else->"По измеренным счётчикам подтверждённых кодов нет."})
        )
    }
}

internal data class FuelEntry(val day:LocalDate,val liters:Double)
internal fun totals23(today:LocalDate,entries:List<FuelEntry>):List<Double?> {
    val monday=today.minusDays(today.dayOfWeek.value-1L)
    return listOf(today,monday,today.withDayOfMonth(1)).map { from ->
        entries.filter { it.day in from..today && it.liters.isFinite() && it.liters>=0 }.takeIf{it.isNotEmpty()}?.sumOf{it.liters}
    }
}

internal class AutoLink23 {
    private val times=LongArray(30)
    private val answers=IntArray(30)
    private var n=0
    fun reset(){n=0}
    fun observe(ms:Long,core:Int):String? {
        times[n%30]=ms.coerceAtLeast(0)
        answers[n%30]=core
        n++
        if(n%10!=0) return null
        val len=minOf(n,30)
        val sorted=times.copyOf(len).sorted()
        val full=answers.take(len).count{it==3}
        val missing=answers.take(len).count{it==0}
        val p90=sorted[len*9/10-1]
        val status=when{
            missing>0 -> "Есть пропуски • проверьте связь"
            full<len -> "Частичные ответы основных PID"
            p90>800 -> "Долгий цикл"
            else -> "Все три PID отвечают"
        }
        return "ELM327 + ЭБУ • $status\nПолных циклов $full/$len, без ответа $missing. Медиана ${(sorted[len/2]+sorted[len/2-1])/2} мс, 90% до $p90 мс."
    }
}

/** Bounded, chronological extrema for the chart only. CSV stays intact. */
internal class Plot23 {
    private var width=100L
    private var last=-1L
    private class Bucket(val start:Pair<Long,Double>){
        var min=start
        var max=start
        var end=start
        fun accept(p:Pair<Long,Double>){
            if(p.second<min.second) min=p
            if(p.second>max.second) max=p
            end=p
        }
        fun ordered()=listOf(start,min,max,end).distinct().sortedBy{it.first}
    }
    private var buckets=linkedMapOf<Long,Bucket>()
    fun add(t:Long,v:Double){
        if(t<0 || t<last || !v.isFinite()) return
        last=t
        val p=t to v
        buckets.getOrPut(t/width){Bucket(p)}.accept(p)
        while(buckets.size>512){
            width*=2
            val old=buckets
            buckets=linkedMapOf()
            for(b in old.values) for(point in b.ordered()){
                buckets.getOrPut(point.first/width){Bucket(point)}.accept(point)
            }
        }
    }
    fun finish()=buckets.values.flatMap{it.ordered()}
}
