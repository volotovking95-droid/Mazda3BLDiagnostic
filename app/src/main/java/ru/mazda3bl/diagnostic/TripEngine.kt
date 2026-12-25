package ru.mazda3bl.diagnostic

import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlin.math.max

internal data class TripState(val active:Boolean=false, val message:String="", val count:Int=0,
    val values:Map<String,Double> = emptyMap(), val gear:String?=null, val drive:DriveLog=DriveLog(),
    val elapsed:Long=0, val ready:Boolean=false)

internal class TripEngine(
    val storage: TripFiles, val clock:()->Long, val publish:(TripState)->Unit
) {
    var count=0
    var drive=DriveLog()
    var lastGood=0L
    var hadRpm=false
    var offSince:Long?=null
    private var initialDone=false
    private var highRpm=0.0
    private var topSpeed=0.0
    private var empty=0
    private var total=0
    private var failures=0
    private var connects=0
    private var previousGear:String?=null
    private var stage="Подключение"
    fun event(text:String) = storage.event(clock(),text)
    fun status(text:String) {
        stage=text
        publish(TripState(true,text,count,drive=drive,elapsed=clock()))
    }
    suspend fun record(cmd:String, exchange:suspend(String)->String):String {
        val start=clock()
        total++
        val reply=try { exchange(cmd) }
        catch(e:IOException) {
            failures++
            storage.command(clock(),cmd,clock()-start,"IO_ERROR")
            throw e
        }
        if(reply.isBlank() || reply.contains("NO DATA",true)) empty++
        storage.command(clock(),cmd,clock()-start,reply)
        return reply
    }

    private suspend fun diagnostics(ask:suspend(String)->String, modules:Boolean) {
        val speed=decodeHexResponse(ask("010D"),"41","0D").firstOrNull()
        if(speed!=0) { event("Сканирование пропущено: остановка не подтверждена"); return }
        status("Проверка на стоянке…")
        for((cmd,positive) in listOf("03" to "43","07" to "47","0A" to "4A")) {
            val reply = ask(cmd)
            val codes=decodeDtcResponse(reply,positive)
            event("OBD $cmd: "+codes.joinToString().ifEmpty { "коды не получены" })
        }
        val cause = decodeHexResponse(ask("020200"),"42","02")
        if(cause.size>=3 && cause[0]==0 && cause[1]+cause[2]>0) {
            event("Стоп-кадр 00: "+cause.take(3).joinToString(" ") { "%02X".format(it) })
            for((pid,label) in frameLabels) {
                val b=decodeHexResponse(ask("02${pid}00"),"42",pid)
                frameValue(pid,b)?.let { event("$label: $it") }
            }
        }
        if(modules && decodeHexResponse(ask("010D"),"41","0D").firstOrNull()==0) {
            scanModules(ask,{name,result -> event("$name • $result")},{event("Сбой восстановления CAN")})
        }
    }

    suspend fun connected(exchange:suspend(String)->String, stop:()->Boolean) {
        connects++
        event("Соединение №$connects")
        status("Инициализация ELM327…")
        drive=drive.copy(previous=null,history=emptyList())
        previousGear=null
        suspend fun ask(cmd:String)=record(cmd,exchange)
        for(cmd in listOf("ATZ","ATE0","ATL0","ATS0","ATH0","ATSP0","ATAT1","ATI","ATRV")) {
            if(stop()) return
            val response=ask(cmd)
            if(cmd=="ATI" || cmd=="ATRV") event("$cmd: $response")
        }
        val supported=linkedSetOf<Int>()
        var base=0
        while(base<=0xA0 && !stop()) {
            val page="01%02X".format(base)
            var reply=ask(page)
            if(base==0 && decodeSupportedPids(reply,base).isEmpty()) {
                ask("ATSP6")
                reply=ask(page)
                if(decodeSupportedPids(reply,base).isEmpty()) { ask("ATSP0"); reply=ask(page) }
            }
            val group=decodeSupportedPids(reply,base)
            supported.addAll(group)
            base+=32
            if (base !in group) break
        }
        event("Протокол: "+ask("ATDP"))
        event("PID: "+supported.sorted().joinToString(" "){ "%02X".format(it) })
        if(!initialDone && !stop()) {
            initialDone=true
            event("До поездки")
            diagnostics({ask(it)},true)
        }
        status("Ожидание данных двигателя")
        var index=0
        var lost=0
        val schedule=TripSchedule(supported)
        val current=mutableMapOf<String,Double>()
        val times=mutableMapOf<String,Long>()
        val motion=MotionGear()
        var direct:String?=null
        var directTime=0L
        var misses=0
        while(!stop()) {
            val start=clock()
            val fresh=mutableMapOf<String,Double>()
            for(pid in schedule.cycle(index)) {
                if(pid=="A4" && misses>=3) continue
                val b=decodeHexResponse(ask("01$pid"),"41",pid)
                val decoded=tripDecode(pid,b)
                fresh.putAll(decoded)
                tripPids[pid]?.let { current.remove(it) }
                if(pid=="A4") {
                    misses=if(b.size<4) misses+1 else 0
                    directTime=clock()
                    direct=blGear(b,fresh["speed"]?.toInt())
                    direct?.let { fresh["gearEstimate"]=if(it=="≈R") -1.0 else it.removePrefix("≈").toDouble() }
                }
            }
            if(index%16==0) ask("ATRV").uppercase().removeSuffix("V").trim().toDoubleOrNull()?.let { fresh["adapterVoltage"]=it }
            index++
            val now=clock()
            val rpm=fresh["rpm"]
            val speed=fresh["speed"]
            if(speed==null || speed==0.0 || now-directTime>2200) direct=null
            if(direct==null) { current.remove("gearEstimate"); current.remove("gearRatio"); fresh.remove("gearEstimate"); fresh.remove("gearRatio") }
            val estimated=motion.update(rpm,speed,now)
            val gear=direct ?: estimated
            if(direct==null && estimated!=null) fresh["motionGear"]=estimated.drop(1).toDouble()
            current.remove("motionGear")
            if(gear!=previousGear) { event("Передача (${if(direct!=null) "A4" else "расчёт"}): ${gear ?: "—"}"); previousGear=gear }
            current.putAll(fresh)
            fresh.keys.forEach { times[it]=now }
            current.keys.removeAll { key -> now-(times[key] ?: 0L) > when(key) { "rpm","speed","motionGear","gearEstimate","gearRatio" -> 2200L; "fuelRate","maf","fuelLoop" -> 5000L; else -> 60000L } }
            if (rpm==null || rpm==0.0) { current.remove("fuelRate"); current.remove("maf") }
            val maf=usableMaf(current["maf"],current["fuelLoop"]?.toInt())
            if ("maf" in fresh && current["fuelRate"]==null) MazdaBL.mafRate(maf)?.let { fresh["estimatedLph"]=it }
            drive=drive.sample(now,speed,rpm,current["fuelRate"],maf)
            fresh["cycleMs"]=(now-start).toDouble()
            storage.sample(now,fresh)
            if(rpm!=null && speed!=null) {
                count++
                lastGood=now
                lost=0
            } else lost++
            if(rpm!=null && rpm>0.0) { hadRpm=true; highRpm=max(highRpm,rpm) }
            if(speed!=null) topSpeed=max(topSpeed,speed)
            if(hadRpm && rpm==0.0 && speed==0.0) {
                if(offSince==null) offSince=now
            } else offSince=null
            val ok=rpm!=null && speed!=null
            val message=when {
                ok && count>1 -> "Запись идёт"
                lost>0 -> "Нет ответа ЭБУ"
                else -> "Проверка данных…"
            }
            publish(TripState(true,message,count,current.toMap(),gear,drive,now,ok && count>1))
            if(lost>=4) throw IOException("No PCM response")
            if(index%50==0 && storage.dir.usableSpace < 16000000) throw IllegalStateException("Недостаточно места")
        }
        if (count>0 && current["speed"]==0.0 && (current["rpm"] ?: 0.0)>0) {
            event("После поездки")
            diagnostics({ask(it)},false)
        }
    }
    fun summary(reason:String) {
        event(reason)
        event("Циклов с данными: $count • соединений: $connects • запросов: $total • нет данных: $empty • ошибок обмена: $failures")
        event("Максимум: $topSpeed км/ч, $highRpm об/мин")
        event("Учтено с парными измерениями скорости и расхода: %.3f км / %.3f л".format(drive.km,drive.liters))
        event("Средний расход: " + (drive.average?.let { "%.2f л/100 км".format(it) } ?: "—") + if (drive.estimated) " (использовался MAF)" else "")
    }
}
