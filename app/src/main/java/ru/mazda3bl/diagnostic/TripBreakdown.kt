package ru.mazda3bl.diagnostic

internal fun canProbeA4(misses:Int,last:Long,now:Long)=misses<3 || now-last>=60000L

internal fun moduleSummary(results:Map<String,String>):String {
    val answers=results.values.count { it.startsWith("DTC:") }
    val rejected=results.values.count { it.startsWith("Ответ NRC") }
    return "Счётчик DTC получен: $answers • отказов: $rejected • без счётчика или отказа: ${results.size-answers-rejected} • осталось: ${(moduleTargets.size-results.size).coerceAtLeast(0)}"
}

internal class TripBreakdown {
    private data class Point(val t:Long,val speed:Double,val rate:Double,val estimated:Boolean)
    val windows=Distance25()
    var coveredKm=0.0
        private set
    private var prev:Point?=null
    private var temp:Double?=null
    private var tempAt=-1L
    private var stoppedFuel=0.0
    private var rollingFuel=0.0
    private var transitionFuel=0.0
    private var rollingKm=0.0
    private var covered=0L
    private var estimatedMs=0L
    val liters:Double? get()=if(covered>0) stoppedFuel+rollingFuel+transitionFuel else null
    val estimated:Boolean get()=estimatedMs>0
    private val idle=Stats()
    private val moving=Stats()
    private class Stats {
        var count=0
        var sum=0.0
        fun add(x:Double){count++;sum+=x}
        fun mean()=sum/count
    }
    fun reset(){prev=null;temp=null;tempAt=-1}
    fun add(t:Long,values:Map<String,Double>,closed:Boolean){
        values["coolant"]?.takeIf{it in -40.0..215.0}?.let { temp=it; tempAt=t }
        val s=values["speed"]?.takeIf{it in 0.0..255.0}
        val r=values["rpm"]?.takeIf{it in 0.0..16383.75}
        if(s==null || r==null){
            if("cycleMs" in values || "speed" in values || "rpm" in values) prev=null
            return
        }
        if(closed && (temp ?: -40.0)>=75 && t-tempAt in 0L..30000L){
            values["ltft"]?.takeIf{it in -100.0..100.0}?.let {
                if(s==0.0 && r in 550.0..1000.0) idle.add(it)
                else if(s>=30 && r in 1200.0..3500.0) moving.add(it)
            }
        }
        val direct=values["fuelRate"]?.takeIf{it.isFinite() && it>=0}
        val fallback=if(closed) MazdaBL.mafRate(values["maf"]) else null
        val rate=if(r==0.0) 0.0 else direct ?: fallback
        if(rate==null){
            if("fuelRate" in values || "maf" in values) prev=null
            return
        }
        val p=prev
        val current=Point(t,s,rate,r>0 && direct==null)
        prev=current
        if(p==null || t-p.t !in 1L..2000L) return
        val dt=t-p.t
        covered+=dt
        if(p.estimated || current.estimated) estimatedMs+=dt
        val liters=(rate+p.rate)*dt/7200000.0
        val km=(p.speed+s)*dt/7200000.0
        coveredKm+=km
        windows.add(km,liters)
        when {
            s==0.0 && p.speed==0.0 -> stoppedFuel+=liters
            s>0 && p.speed>0 -> {
                rollingFuel+=liters
                rollingKm+=(p.speed+s)*dt/7200000.0
            }
            else -> transitionFuel+=liters
        }
    }
    fun lines()=buildList<String>{
        if(covered>0){
            add("Топливо по свежим парам до 2 с • на месте %.3f л, в движении %.3f л, переходы %.3f л".format(stoppedFuel,rollingFuel,transitionFuel))
            add("Учтено %.1f с, из них с оценкой по ДМРВ %.1f с. Пропуски исключены.".format(covered/1000.0,estimatedMs/1000.0))
            if(rollingKm>=0.1) add("Расход в движении %.2f л/100 км за %.2f км".format(100*rollingFuel/rollingKm,rollingKm))
        }
        if(idle.count>=5 && moving.count>=5){
            val delta=idle.mean()-moving.mean()
            add("LTFT при ОЖ от 75 °C в замкнутом контуре • на месте %+.1f%% (%d), от 30 км/ч %+.1f%% (%d), разница %+.1f п. п.".format(idle.mean(),idle.count,moving.mean(),moving.count,delta))
            if(kotlin.math.abs(delta)>=10) add("Разница LTFT от 10 п. п. • сравните повторную поездку при схожей нагрузке. Это ориентир для проверки.")
        }
    }
}
