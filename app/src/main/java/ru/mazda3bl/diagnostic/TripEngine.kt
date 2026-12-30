package ru.mazda3bl.diagnostic

import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlin.math.max

internal data class TripState(val active:Boolean=false, val message:String="", val count:Int=0,
    val values:Map<String,Double> = emptyMap(), val gear:String?=null, val drive:DriveLog=DriveLog(),
    val elapsed:Long=0, val ready:Boolean=false, val pathKm:Double?=null, val motorMs:Long=0,val idle25:Long=0,val windows25:String="",val measuredLiters:Double?=null)

internal class TripEngine(
    val storage: TripFiles, val clock:()->Long, val publish:(TripState)->Unit
) {
    val journey32=Journey32()
    private val quality=CycleQuality()
    private val review = TripReview()
    private val evidence36=Evidence36()
    fun restore41(file:java.io.File){
        file.useLines{journey32.restore(it)}
        file.useLines{evidence36.history.restore(it)}
    }
    private val incidents=Incident25(java.io.File(storage.dir.parentFile,"events-"+storage.dir.name+".csv")){event(it)}
    private var ranges25=""
    private var uiAt27=-100L
    private var lastRanges=-2000L
    fun broken25(){incidents.trigger(clock(),"LINK")}
    private var peak25:Double?=null
    private var dtc25:Int?=null
    fun widget25()="%.1f км • %.1f мин работы\n".format(review.distance,review.runningMs/60000.0)+"Пик ОЖ ${peak25?.toInt() ?: "—"} °C • DTC макс. ${dtc25 ?: "—"}"

    var pauseMs=0L
    var count=0
    var drive=DriveLog()
    var lastGood=0L
    var hadRpm=false
    var offSince:Long?=null
    var parked=false
    private var initialDone=false
    private var deferredScan=false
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
            evidence36.reset()
            failures++
            storage.command(clock(),cmd,clock()-start,"IO_ERROR")
            throw e
        }
        if(reply.isBlank() || reply.contains("NO DATA",true)) empty++
        val end=clock()
        evidence36.add(cmd,end-start,reply,end)
        storage.command(end,cmd,end-start,reply)
        return reply
    }

    private suspend fun diagnostics(ask:suspend(String)->String, modules:Boolean) {
        val speed=decodeHexResponse(ask("010D"),"41","0D").firstOrNull()
        if(speed!=0) { deferredScan=modules; event("Сканирование пропущено: остановка не подтверждена"); return }
        status("Проверка на стоянке…")
        for((cmd,positive) in listOf("03" to "43","07" to "47","0A" to "4A")) {
            val reply = ask(cmd)
            val codes=decodeDtcResponse(reply,positive)
            val normalized = reply.trim().replace(" ","").uppercase()
            val result = when {
                codes.isNotEmpty() -> codes.joinToString()
                normalized == positive+"00" -> "0 кодов"
                normalized=="NODATA" || normalized.isEmpty() -> "нет ответа"
                else -> "перечень не подтверждён"
            }
            event("OBD $cmd: $result")
        }
        val cause = decodeHexResponse(ask("020200"),"42","02")
        if(cause.size>=3 && cause[0]==0 && cause[1]+cause[2]>0) {
            event("Стоп-кадр 00: "+cause.take(3).joinToString(" ") { "%02X".format(it) })
            for((pid,label) in frameLabels) {
                val b=decodeHexResponse(ask("02${pid}00"),"42",pid)
                frameValue(pid,b)?.let { event("$label: $it") }
            }
        }
        if(modules) deferredScan=true
        if(modules && decodeHexResponse(ask("010D"),"41","0D").firstOrNull()==0) {
            deferredScan=false
            var rcm35=false
            var retry31Needed=false
            scanModules(ask,{name,result -> event("$name • $result")
                evidence36.module(name,result)
                journey32.module(name,result).takeIf{it.isNotBlank()}?.let{event(it)}
                if(name.startsWith("RCM") && result.contains("NRC 11")) rcm35=true
                if(name.startsWith("TCM") && !result.startsWith("DTC:"))retry31Needed=true
                advice30(result).takeIf{it.isNotBlank()}?.let{event(it)}},{event("Сбой восстановления CAN")})
            if((retry31Needed || rcm35) && decodeHexResponse(ask("010D"),"41","0D").firstOrNull()==0){
                try{
                    if(ask("ATH1").trim()=="OK"){
                        if(rcm35 && ask("ATSH737").trim()=="OK"){
                            val id=ask("22F187").uppercase().filterNot{it.isWhitespace()}
                            event(if(Regex("^73F(?:[0-9A-F]{2}|10[0-9A-F]{2})?62F187[0-9A-F]+").containsMatchIn(id))
                                "RCM • ответ на запрос номера детали, ошибки неизвестны"
                                else "RCM • номер детали не подтверждён, ошибки неизвестны")
                        }
                        if(retry31Needed){
                            event(retry31(ask))
                            if(ask("ATSH7DF").trim()!="OK" || ask("ATH0").trim()!="OK")throw IOException("CAN restore")
                            if(decodeHexResponse(ask("010D"),"41","0D")==listOf(0) &&
                                ask("ATH1").trim()=="OK" && ask("ATSH7E1").trim()=="OK"){
                                val part=identify34(ask("22F187"),0x7E1,"F187")
                                event("TCM • F187 • $part • отдельный запрос идентификатора, число DTC неизвестно")
                            }
                        }
                    }
                }finally{
                    val reset=ask("ATSH7DF")
                    if(ask("ATH0").trim()!="OK" || reset.trim()!="OK")throw IOException("CAN restore")
                }
            }
        }
    }

    suspend fun connected(exchange:suspend(String)->String, stop:()->Boolean) {
        journey32.resetLink()
        evidence36.reset()
        connects++
        offSince = null
        parked=false
        review.disconnect()
        val retry = OptionalPidRetry()
        event("Соединение №$connects")
        status("Инициализация ELM327…")
        drive=drive.copy(previous=null,history=emptyList())
        previousGear=null
        suspend fun ask(cmd:String)=record(cmd,exchange)
        for(cmd in listOf("ATZ","ATE0","ATL0","ATS0","ATH0","ATSP0","ATAT1","ATI","ATRV")) {
            if(stop()) return
            val response=ask(cmd)
            if(cmd in setOf("ATE0","ATL0","ATS0","ATH0","ATSP0","ATAT1") && !response.contains("OK",true)) event("ELM • $cmd не подтверждено: ${response.take(60)}")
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
        val protocol30=ask("ATDP")
        event("Протокол: "+protocol30)
        var probe30=can33(ask("ATDPN"),protocol30)=="6"
        var moving35=0
        var next30=clock()+30000L
        event("PID: "+supported.sorted().joinToString(" "){ "%02X".format(it) })
        if(!initialDone && !stop()) {
            initialDone=true
            val first = tripDecode("0C",decodeHexResponse(ask("010C"),"41","0C"))["rpm"]
            deferredScan = first == null || first < 500
            if (deferredScan) event("Приоритет запуска • опрос блоков отложен до остановки")
            else {
                event("До поездки")
                diagnostics({ask(it)},true)
            }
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
        var retryA4=0L
        val startAt=clock()
        var fastStart=deferredScan && !hadRpm
        var voltageMisses=0
        var settled=0
        val window=StopWindow()
        var slowLink=false
        var latency=0.0
        while(!stop()) {
            val start=clock()
            val fresh=mutableMapOf<String,Double>()
            if (clock()-startAt>90000L) fastStart=false
            val cycle = if (fastStart) buildList {
                add("0C")
                add("0D")
                if (0x42 in supported && voltageMisses<3) add("42")
                if (index%8==0 && 5 in supported) add("05")
                if (index%8==1 && 15 in supported) add("0F")
            } else schedule.cycle(index).let { requests ->
                if(slowLink && index%5 in 1..2) requests.take(2) + requests.drop(2).filter { it=="10" || it=="5E" || it=="A4" }
                else requests
            }
            val requests24=if(!fastStart && 0x42 in supported && "42" !in cycle &&
                evidence36.power.due(start,slowLink) && retry.allowed("42",start))
                cycle.take(2)+"42"+cycle.drop(2) else cycle
            val requests25=if(!fastStart && !slowLink && index%6==0 && 0x49 in supported && "49" !in requests24)requests24+"49" else requests24
            for(pid in requests25) {
                if(stop()) return
                if ((pid=="A4" && clock()<retryA4) || !retry.allowed(pid,clock())) continue
                val b=decodeHexResponse(ask("01$pid"),"41",pid)
                val decoded=if(pid=="49" && b.isNotEmpty())mapOf("acceleratorD" to b.first()*100.0/255.0) else if(pid=="11" && b.isNotEmpty()) mapOf("throttle" to b.first()*100.0/255.0) else tripDecode(pid,b)
                if (retry.observe(pid,decoded.isNotEmpty(),clock()))
                    event("PID $pid • пауза на 60 с после повторных пропусков")
                if (pid=="01") {
                    if(b.size>=4 && index<30) event(readiness24(b))
                    current.remove("mil")
                    current.remove("confirmedCount")
                }
                fresh.putAll(decoded)
                if(pid=="01" && b.size>=4){
                    fresh["mil"]=if(b[0] and 128!=0)1.0 else 0.0
                    fresh["confirmedCount"]=(b[0] and 127).toDouble()
                }
                tripPids[pid]?.let { current.remove(it) }
                if(pid=="A4") {
                    misses=if(b.size<4) misses+1 else 0
                    if(misses>=3) {
                        retryA4=clock()+60000L
                        misses=0
                        event("A4 • повтор через минуту после трёх пропусков")
                    }
                    directTime=clock()
                    direct=blGear(b,fresh["speed"]?.toInt())
                    direct?.let { fresh["gearEstimate"]=if(it=="≈R") -1.0 else it.removePrefix("≈").toDouble() }
                }
            }
            if (fastStart && "42" in cycle) {
                voltageMisses = if ((fresh["ecuVoltage"] ?: 0.0)>0) 0 else voltageMisses+1
            }
            if(index%16==0 || (fastStart && (0x42 !in supported || voltageMisses>=3) && index%2==0)) {
                current.remove("adapterVoltage")
                ask("ATRV").uppercase().removeSuffix("V").trim().toDoubleOrNull()
                    ?.takeIf { it.isFinite() && it > 0 }?.let { fresh["adapterVoltage"]=it }
            }
            index++
            val now=clock()
            val rpm=fresh["rpm"]
            val speed=fresh["speed"]
            if(speed==null || speed==0.0 || rpm==null || rpm==0.0 || now-directTime>2200) direct=null
            if(direct==null) { current.remove("gearEstimate"); current.remove("gearRatio"); fresh.remove("gearEstimate"); current.remove("gearStatusRaw"); current.remove("gearFlags") }
            val selectedGear=fresh["gearEstimate"]?.toInt()
            if(selectedGear!=null && selectedGear in 1..4 && speed!=null && speed>=30 && rpm!=null && rpm>=500)
                fresh["shaftGap24"]=rpm-MazdaBL.shaftRpm(speed,MazdaBL.forward[selectedGear-1])
            val estimated=motion.update(rpm,speed,now)
            val gear=direct ?: estimated
            if(direct==null && estimated!=null) fresh["motionGear"]=estimated.drop(1).toDouble()
            current.remove("motionGear")
            if(gear!=previousGear) { event("Передача (${if(direct!=null) "A4" else "расчёт"}): ${gear ?: "—"}"); previousGear=gear }
            current.putAll(fresh)
            if (direct == null) { current.remove("gearRatio"); current.remove("gearStatusRaw"); current.remove("gearFlags") }
            fresh.keys.forEach { times[it]=now }
            current.keys.removeAll { key -> now-(times[key] ?: 0L) > when(key) { "rpm","speed","motionGear","gearEstimate","gearRatio" -> 2200L; "fuelRate","maf","fuelLoop" -> 5000L; else -> 60000L } }
            if (rpm==null || rpm==0.0) { current.remove("fuelRate"); current.remove("maf"); fresh.remove("fuelRate"); fresh.remove("maf") }
            val maf=usableMaf(current["maf"],current["fuelLoop"]?.toInt())
            if ("maf" in fresh && current["fuelRate"]==null) MazdaBL.mafRate(maf)?.let { fresh["estimatedLph"]=it }
            journey32.sample(now,speed,rpm,current["coolant"],current["fuelRate"] ?: MazdaBL.mafRate(maf),fresh,current["fuelLoop"],current["ltft"])
            drive=drive.sample(now,speed,rpm,current["fuelRate"],maf)
            fresh["cycleMs"]=(now-start).toDouble()
            latency=0.8*latency+0.2*(now-start)
            if(latency>500) slowLink=true else if(latency<320) slowLink=false
            val stopped=window.update(now,speed,rpm)
            parked=stopped && speed==0.0
            if(index==1) fresh["connection"]=connects.toDouble()
            val previousStarts = review.insights.start.captured
            review.accept(now,fresh)
            if (review.insights.start.captured>previousStarts) event(review.insights.start.latest.orEmpty())
            if (fastStart) {
                settled=if (rpm!=null && rpm>=500) settled+1 else 0
                if (settled>=3 || (speed ?: 0.0)>0) fastStart=false
            }
            quality.add(rpm,speed,now-start)
            evidence36.sample(now,fresh)
            storage.sample(now,fresh)
            fresh["coolant"]?.let{peak25=maxOf(peak25 ?: it,it)}
            fresh["confirmedCount"]?.let{dtc25=maxOf(dtc25 ?: 0,it.toInt())}
            incidents.frame(now,fresh)
            if(now-lastRanges>=2000){ranges25=review.windows25();lastRanges=now}
            if(rpm!=null || speed!=null) {
                if(rpm!=null && speed!=null) count++
                lastGood=now
                lost=0
            } else lost++
            if(rpm!=null && rpm>=500.0) { hadRpm=true; highRpm=max(highRpm,rpm) }
            if(speed!=null) topSpeed=max(topSpeed,speed)
            if(hadRpm && rpm==0.0 && speed==0.0) {
                if(offSince==null) offSince=now
            } else offSince=null
            val ok=rpm!=null && speed!=null
            val message=when {
                fastStart && ok && rpm==0.0 && speed==0.0 -> "Запись идёт • ожидание запуска"
                ok && count>1 -> "Запись идёт"
                lost>0 -> "Нет ответа ЭБУ"
                !ok -> if (rpm==null) "Нет оборотов • скорость записывается" else "Нет скорости • обороты записываются"
                else -> "Проверка данных…"
            }
            if(now-uiAt27>=100 || index==1){
                uiAt27=now
                publish(TripState(true,message,count,current.toMap(),gear,drive,now,ok && count>1,
                review.distance.takeIf { review.speedMs>0 },review.runningMs,review.idleMs,ranges25,review.liters23))
            }
            if(deferredScan && stopped && !stop()) {
                event("Отложенная проверка после 8 с стоянки")
                diagnostics({ask(it)},true)
            }
            else if(probe30 && !deferredScan && !fastStart && !slowLink && now>=next30 &&
                speed!=null && speed>=5 && rpm!=null && rpm>=500 && !stop()){
                val did=if(moving35++%5==4)"1E1C" else "1E12"
                next30=now+8000L
                try {
                    if(ask("ATSH7E0").trim()=="OK"){
                        val hex=raw35(did,ask("22"+did))
                        if(hex==null) next30=now+60000L
                        else event("PCM $did • сырой ответ $hex • $speed км/ч • $rpm об/мин • передача по оценке ${gear ?: "—"} • назначение не подтверждено")
                    } else probe30=false
                } finally {
                    if(ask("ATSH7DF").trim()!="OK") throw IOException("CAN header restore")
                }
            }
            else if(probe30 && stopped && !slowLink && !fastStart && now>=next30 && !stop()){
                next30=now+30000L
                if(decodeHexResponse(ask("010D"),"41","0D").firstOrNull()==0){
                    try {
                        if(ask("ATSH7E0").trim()=="OK"){
                            for(did in listOf("1E1C","1E12")){
                                if(stop()) break
                                val raw=ask("22"+did).replace(" ","").trim().uppercase()
                                val n=if(did=="1E1C")4 else 2
                                if(!Regex("62"+did+"[0-9A-F]{$n}").matches(raw)){
                                    event("PCM $did • повторный ответ не подтверждён, повтор через 60 с")
                                    next30=now+60000L
                                    continue
                                }
                                event("PCM $did • сырой ответ ${raw.takeLast(n)} на стоянке • $rpm об/мин • назначение не подтверждено")
                            }
                        } else probe30=false
                    } finally {
                        if(ask("ATSH7DF").trim()!="OK") throw IOException("CAN header restore")
                    }
                }
            }
            if(pauseMs>0 && !fastStart && !stop()) kotlinx.coroutines.delay(pauseMs)
            if(lost>=4) throw IOException("No PCM response")
            if(index%50==0 && storage.dir.usableSpace < 16000000) throw IllegalStateException("Недостаточно места")
        }
        if (count>0 && clock()-lastGood<=2200 && current["speed"]==0.0 && (current["rpm"] ?: 0.0)>0) {
            event("После поездки")
            diagnostics({ask(it)},true)
        }
    }
    fun summary(reason:String) {
        event(reason)
        event("Итог 41 • "+widget25().replace("\n"," • ")+" • соединений $connects, ошибок обмена $failures")
        event(evidence36.overview())
        event(review.report())
        event(journey32.report())
        evidence36.report().takeIf{it.isNotBlank()}?.let{event(it)}
        event(evidence36.road.report())
        event(quality.report())
        event(exchangeStats(java.io.File(storage.dir,"elm.tsv")))
        event("TFT • температуру масла не выводим без проверки назначения DID и масштаба.")
        event("Полных циклов: $count • соединений: $connects • запросов: $total • нет данных: $empty • ошибок обмена: $failures")
        event("Максимум: $topSpeed км/ч, $highRpm об/мин")
        event("Учтено с парными измерениями скорости и расхода: %.3f км / %.3f л".format(drive.km,drive.liters))
        event("Расход на участках с парными данными: " + (drive.average?.let { "%.2f л/100 км".format(it) } ?: "—") + if (drive.estimated) " (использовался MAF)" else "")
    }
}

