package ru.mazda3bl.diagnostic

import java.io.File

internal data class ReplayFrame(
    val time:Long, val rpm:Double?, val speed:Double?, val coolant:Double?,
    val fuel:Double?, val odo:Double?, val gear:String?, val rate:Double?,
    val maf:Double?, val loop:Int?, val gap:Boolean
)

internal fun replayFrames(dir:File):List<ReplayFrame> {
    val result=ArrayList<ReplayFrame>()
    val fresh=mutableMapOf<String,Double>()
    val cache=mutableMapOf<String,Pair<Long,Double>>()
    var t=-1L
    var prev=-1L
    var estimate=MotionGear()
    var stride=200L
    var lastStored=-1000L
    var last:ReplayFrame?=null
    fun value(key:String, ttl:Long=15000L):Double? =
        cache[key]?.takeIf { t-it.first in 0L..ttl }?.second
    fun flush() {
        if(t<0) return
        val gap="connection" in fresh || (prev>=0 && t-prev>2000)
        if(gap) { cache.clear(); estimate=MotionGear() }
        prev=t
        for ((key,v) in fresh) cache[key]=t to v
        val rpm=fresh["rpm"]?.takeIf { it in 0.0..16383.75 }
        val speed=fresh["speed"]?.takeIf { it in 0.0..255.0 }
        val calculated=estimate.update(rpm,speed,t)
        val a4=fresh["gearEstimate"]?.takeIf { it in 1.0..4.0 && it%1.0==0.0 && (speed ?: 0.0)>0 }
        if (rpm==null || rpm==0.0) { cache.remove("maf"); cache.remove("fuelRate") }
        val frame=ReplayFrame(t,rpm,speed,value("coolant"),value("fuelLevel",60000),value("odometer",60000),
            a4?.let { "≈"+it.toInt() } ?: calculated,value("fuelRate",5000),value("maf",5000),
            value("fuelLoop",5000)?.toInt(),gap)
        last=frame
        if(t-lastStored>=stride || gap) {
            if(result.size>=60000) {
                val reduced=result.filterIndexed { i,_ -> i%2==0 }
                result.clear()
                result.addAll(reduced)
                stride=(stride*2).coerceAtMost(60000L)
            }
            result.add(frame)
            lastStored=t
        }
    }
    File(dir,"samples.csv").forEachLine { row ->
        val f=row.split(',',limit=4)
        if(f.size!=4) return@forEachLine
        val stamp=f[1].toLongOrNull() ?: return@forEachLine
        val number=f[3].toDoubleOrNull()?.takeIf { it.isFinite() } ?: return@forEachLine
        if(stamp<t || stamp<0) return@forEachLine
        if(t!=stamp) { flush(); fresh.clear(); t=stamp }
        if(f[2] in replayKeys) fresh[f[2]]=number
    }
    flush()
    last?.let { if(it.time!=lastStored) result.add(it) }
    return result
}
private val replayKeys=setOf("rpm","speed","coolant","fuelLevel","odometer","fuelRate","maf","fuelLoop","gearEstimate","connection")

internal fun frameIndex(frames:List<ReplayFrame>,time:Long):Int {
    val p=frames.binarySearchBy(time) { it.time }
    return (if(p>=0) p else -p-2).coerceIn(0,frames.lastIndex)
}

internal fun fuelFactor(litres:Double,km:Double,computed:Double):Double? {
    if(listOf(litres,km,computed).any { !it.isFinite() || it<=0 }) return null
    return (litres*100/km/computed).takeIf { it in 0.5..1.5 }
}

internal fun conditionReport(dir: File): String {
    val review=TripReview.read(dir)
    val seen=mutableMapOf<String,Double>()
    var light=false
    var codes=0
    File(dir,"samples.csv").forEachLine { row ->
        val f=row.split(',',limit=4)
        if(f.size!=4) return@forEachLine
        val x=f[3].toDoubleOrNull()?.takeIf { it.isFinite() } ?: return@forEachLine
        when(f[2]) {
            "mil" -> { light=light || x==1.0; seen["mil"]=x }
            "confirmedCount" -> codes=maxOf(codes,x.toInt())
            "fuelLevel","odometer","gearRatio","motionGear" -> seen[f[2]]=x
        }
    }
    return buildList<String> {
        add(if(light || codes>0) "В записи отмечена MIL или коды ЭБУ. Максимум кодов • $codes"
            else if("mil" in seen) "В замерах MIL выключена" else "Статус MIL не получен")
        add("Топливо по ЭБУ • "+(seen["fuelLevel"]?.let { "%.1f %%".format(it) } ?: "нет данных"))
        add("Одометр по ЭБУ • "+(seen["odometer"]?.let { "%.1f км".format(it) } ?: "нет данных"))
        add(if("gearRatio" in seen) "Есть измерения A4" else "Нет измерений A4")
        add(review.report())
    }.joinToString("\n")
}
