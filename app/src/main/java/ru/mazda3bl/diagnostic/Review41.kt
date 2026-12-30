package ru.mazda3bl.diagnostic

import java.io.File
import kotlin.math.abs

// Thresholds describe observations, not factory limits or a charging-system diagnosis.
internal class Power41 {
    private var start=-1L
    private var last=-1L
    private var running=0
    private var low=0
    private var groups=0
    private var repeated=0
    private var longest=0L
    private var minimum=Double.POSITIVE_INFINITY
    private var previousRpm:Double?=null
    private var previousT=-1L
    private var crank=Double.POSITIVE_INFINITY
    private var pre=Double.POSITIVE_INFINITY
    private var zero=false
    private var gap=0L
    private var prevU=-1L
    private var oldLow=false
    private var boostUntil=-1L
    fun reset(){
        start=-1;last=-1;previousRpm=null;previousT=-1;prevU=-1
        zero=false;pre=Double.POSITIVE_INFINITY;oldLow=false;boostUntil=-1
    }
    fun due(t:Long,slow:Boolean):Boolean =
        prevU<0 || t-prevU >= when {slow->2400L;t<boostUntil->300L;else->1200L}
    fun sample(t:Long,row:Map<String,Double>){
        val rpm=row["rpm"]
        val u=row["ecuVoltage"]?.takeIf{it.isFinite() && it in 1.0..32.0}
        if(previousT>=0 && t-previousT !in 0L..2200L)reset()
        if(rpm==null || !rpm.isFinite()){reset();return}
        if(rpm<500){
            if(rpm==0.0 && row["speed"]==0.0)zero=true
            if(zero && u!=null && row["speed"]==0.0)pre=minOf(pre,u)
            start=-1;last=-1;prevU=-1;oldLow=false
        }else{
            if(zero && previousRpm!=null && previousRpm!!<500 && row["speed"]==0.0){
                crank=minOf(crank,pre,u?:Double.POSITIVE_INFINITY)
                boostUntil=t+5000
            }
            zero=false;pre=Double.POSITIVE_INFINITY
            if(u!=null){
                running++
                if(prevU>=0)gap=maxOf(gap,t-prevU)
                prevU=t
                minimum=minOf(minimum,u)
                if(u<13.0){
                    low++
                    if(!oldLow)boostUntil=t+6000
                    if(last<0 || t-last !in 1L..2200L){start=t;groups++}
                    else if(last==start)repeated++
                    last=t;longest=maxOf(longest,t-start)
                }else{start=-1;last=-1}
                oldLow=u<13.0
            }
        }
        previousT=t;previousRpm=rpm
    }
    fun report()=buildString {
        append("Питание ЭБУ • запуск: "+if(crank.isFinite())"мин. %.2f В по замерам, пик мог быть пропущен".format(crank) else "нет замера запуска")
        if(running==0){append("\nПри ≥500 об/мин нет парных замеров напряжения");return@buildString}
        append("\nПри ≥500 об/мин • мин. %.2f В • ниже 13 В: %d из %d".format(minimum,low,running))
        if(low>0)append("\nОдиночных точек: ${groups-repeated} • серий: $repeated. Разрыв >2,2 с разделяет серии.")
        if(repeated>0)append("\nМежду крайними точками самой длинной серии: $longest мс.")
        if(gap>0)append("\nМакс. интервал замеров $gap мс. Между точками напряжение неизвестно.")
        if(repeated>0)append("\nСравните с замером на АКБ под той же нагрузкой. По одному порогу неисправность не определяется.")
    }
}

internal class Transmission41 {
    private var time=-1L
    private var prevSpeed=-1.0
    private var prevRpm=-1.0
    private var prevGear=0
    private var steady=false
    private var latest=-1L
    private var raw=-1
    private var same=0
    private var elevated=0
    private var lastEvent=-1L
    private var peak=0
    private var firstTemp=-1
    private var lastTemp=-1
    private var tempCount=0
    private var observations=0
    private val byGear=IntArray(5)
    private val matches=IntArray(5)
    fun reset(){time=-1;latest=-1;steady=false;same=0;raw=-1}
    fun sample(t:Long,row:Map<String,Double>){
        val speed=row["speed"];val rpm=row["rpm"]
        val gear=(row["gearEstimate"]?:row["motionGear"])?.toInt()?:0
        if(speed==null || rpm==null || speed !in 15.0..250.0 || rpm !in 500.0..8500.0){reset();return}
        steady=time>=0 && t-time in 1L..1000L && gear in 1..4 && prevGear==gear &&
            abs(prevSpeed-speed)<=2 && abs(prevRpm-rpm)<=150
        time=t;prevGear=gear;prevSpeed=speed;prevRpm=rpm
    }
    fun capture(i:Int,t:Long,x:Int){
        if(i==1){
            if(x in 1..65534){if(tempCount++==0)firstTemp=x;lastTemp=x}
            return
        }
        if(!steady || t-time !in 0L..1000L || x !in 1..4){same=0;return}
        byGear[x]++
        if(prevGear==x)matches[x]++
        val expected=MazdaBL.shaftRpm(prevSpeed,MazdaBL.forward[x-1])
        val diff=prevRpm-expected
        observations++
        val high=prevGear==x && prevSpeed>=40 && diff>=250 && diff>=expected*0.12
        same=if(!high)0 else if(raw==x && t-latest in 1L..12000L)same+1 else 1
        if(same==2){elevated++;lastEvent=t}
        if(high)peak=maxOf(peak,diff.toInt())
        raw=x;latest=t
    }
    fun report()=buildString{
        append("АКПП • 1E12, совпадения с оценкой по значениям PCM при стабильных оборотах от 15 км/ч")
        if(observations==0)append(" • нет пар")
        for(i in 1..4)if(byGear[i]>0)append("\nКод $i • ${matches[i]}/${byGear[i]}")
        if(observations>0)append("\nПовторных отклонений оборотов вверх: $elevated (от 40 км/ч, ≥250 об/мин и ≥12%, две точки одного кода до 12 с). Это не диагноз пробуксовки.")
        if(lastEvent>=0)append(" Последний повтор на ${lastEvent/1000} с.")
        if(peak>0)append(" Пик среди этих замеров $peak об/мин.")
        if(tempCount>0)append("\n1E1C • первый → последний: $firstTemp → $lastTemp, точек $tempCount. Гипотеза ×0,1: %.1f → %.1f. Назначение и единицы не подтверждены.".format(firstTemp/10.0,lastTemp/10.0))
    }
}

internal class History41 {
    private var read=0
    private var found=0
    private var previous:Boolean?=null
    private var now:Boolean?=null
    fun restore(lines:Sequence<String>){
        val last=lines.mapNotNull{line->
            if(!line.startsWith("[+") || !line.contains("] DTC32 IC "))return@mapNotNull null
            val v=line.substringAfter("] DTC32 IC ").substringBefore(" ")
            if(v!="—" && !v.matches(Regex("[PCBU][0-3][0-9A-F]{3}(,[PCBU][0-3][0-9A-F]{3})*")))return@mapNotNull null
            "U0164" in v.split(',')
        }.lastOrNull() ?: return
        read++;if(last)found++;previous=last
    }
    fun module(name:String,value:String){
        if(name!="IC")return
        val n=counts37(mapOf("IC" to value))["IC"]?:return
        val codes=Regex("""\b[PCBU][0-3][0-9A-F]{3}\b""").findAll(value).map{it.value}.toList()
        if(n==codes.size)now="U0164" in codes
    }
    fun report()="IC • U0164 • ранее в $found из $read поездок с полным чтением. "+when{
        now==null->"Сейчас нет полного чтения IC."
        now==true && previous==true->"Код повторился."
        now==true->"Код зарегистрирован."
        previous==true->"В последнем полном чтении код не найден. Это не подтверждает ремонт."
        else->"В последнем полном чтении кода нет."
    }
}

internal fun prior41(root:File,dir:File)=TripFiles.list(root).filter{
    val stamp=it.name.removePrefix("trip_").toLongOrNull()
    stamp!=null && stamp<(dir.name.removePrefix("trip_").toLongOrNull()?:0L) && !File(it,"recording").exists()
}.take(20).asReversed()

internal fun bcm41(results:Map<String,String>,ids:Map<String,String>):String {
    val info=ids["BCM (726)"]
    val n=counts37(results)["BCM"]
    return buildString {
        appendLine("BCM • проверка идентификации")
        appendLine("DTC • "+(n?.toString()?:"нет полного чтения"))
        appendLine(info?:"Номер детали и ПО ещё не считаны")
        if("BCM" !in pending38(results,ids))append("Оба идентификатора получены. Двойное чтение совпало. Сравните с сохранённым отчётом.")
        else append("Нет полного набора данных. Повторите опрос на стоянке.")
        append("\nАвтозапирание через OBD не подтверждено. Это паспорт блока, не копия конфигурации для восстановления.")
    }
}

internal suspend fun bcmId41(did:String,ask:suspend(String)->String):String{
    require(did=="F187" || did=="F189")
    val first=ask("22$did")
    val label=identify34(first,0x726,did)
    if(!validId41(label))return label
    val second=ask("22$did")
    fun normalize(s:String)=s.lines().map{line->line.filterNot{it.isWhitespace()}.uppercase()}.filter{it.startsWith("72E")}
    return if(normalize(first)==normalize(second) && identify34(second,0x726,did)==label)label
        else "расхождение при повторном чтении $did"
}
internal fun validId41(value:String?)=!value.isNullOrBlank() &&
    listOf("нет подтверждённого ответа","неполный или неожиданный ответ","команда отклонена","NRC ","расхождение при повторном чтении")
        .none{value.startsWith(it,true)}
