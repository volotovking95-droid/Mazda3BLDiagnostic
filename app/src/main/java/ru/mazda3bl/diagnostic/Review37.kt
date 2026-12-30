package ru.mazda3bl.diagnostic

import java.io.File

internal class Pair37 {
    private var speed:Double?=null
    private var rpm:Double?=null
    private var temp:Double?=null
    private var at=-1L
    private var heat=-1L
    private val seen=IntArray(2)
    private val moving=IntArray(2)
    private val stale=IntArray(2)
    private val first=arrayOf("","")
    private val last=arrayOf("","")
    private val source=longArrayOf(-1,-1)
    private val cycleSource=longArrayOf(-1,-1)
    private var traced=false
    fun observed(cmd:String,t:Long,reply:String){
        traced=true
        val i=if(cmd=="010C")0 else 1
        val pid=cmd.takeLast(2)
        source[i]=if(decodeHexResponse(reply,"41",pid).size==2-i)t else -1
    }
    fun reset(){at=-1;heat=-1;speed=null;rpm=null;temp=null;source.fill(-1);cycleSource.fill(-1)}
    fun sample(t:Long,k:String,v:Double){
        if(t<0 || !v.isFinite())return
        if(k=="coolant"){temp=v.takeIf{it in -40.0..215.0};heat=t}
        if(k!="speed" && k!="rpm")return
        if(t!=at){speed=null;rpm=null;at=t;source.copyInto(cycleSource)}
        if(k=="rpm")rpm=v.takeIf{it in 0.0..16383.75} else speed=v.takeIf{it in 0.0..255.0}
    }
    fun fresh41(t:Long)=speed!=null && rpm!=null && t-at in 0L..2000L &&
        (!traced || cycleSource.all{it>=0 && it<=at && t-it in 0L..2000L})
    fun capture(i:Int,t:Long,hex:String){
        val s=speed
        val r=rpm
        if(s==null || r==null || !fresh41(t)){stale[i]++;return}
        seen[i]++
        if(s>0)moving[i]++
        val c=temp?.takeIf{t-heat in 0L..5000L}?.toInt()
        val point="${t/1000} с • $hex • ${s.toInt()} км/ч • ${r.toInt()} об/мин • ОЖ ${c ?: "—"} °C"
        if(seen[i]==1)first[i]=point
        last[i]=point
    }
    fun report()=buildList<String>{
        for(i in 0..1)if(seen[i]+stale[i]>0){
            add("PCM ${if(i==0)"1E12" else "1E1C"} • пар ${seen[i]}, в движении ${moving[i]}, без свежей пары ${stale[i]}")
            if(seen[i]>0)add(first[i])
            if(seen[i]>1)add(last[i])
            if(moving[i]==0)add("Нет пар в движении для сравнения с передачей.")
        }
    }.joinToString("\n")
}

internal fun replay37(dir:File,e:Evidence36){
    File(dir,"samples.csv").bufferedReader().use{csv->
        var line=csv.readLine()
        val row=mutableMapOf<String,Double>()
        var stamp=-1L
        fun flush(){
            if(row.isNotEmpty())e.sample(stamp,row)
            row.clear()
        }
        fun advance(limit:Long){
            while(true){
                val record=line ?: break
                val fields=record.split(',',limit=4)
                val time=fields.getOrNull(1)?.toLongOrNull()
                if(time!=null && time>limit)break
                if(time!=null && time>=0 && fields.size==4){
                    if(stamp!=time)flush()
                    stamp=time
                    fields[3].toDoubleOrNull()?.takeIf{it.isFinite()}?.let{row[fields[2]]=it}
                }
                line=csv.readLine()
            }
            flush()
        }
        File(dir,"elm.tsv").forEachLine { record->
            val p=record.split('\t',limit=5)
            if(p.size!=5)return@forEachLine
            val cmd=p[2]
            if(cmd!="010C" && cmd!="010D" && !cmd.startsWith("AT") && !cmd.startsWith("22") && cmd!="1901FF" && p[4]!="IO_ERROR")return@forEachLine
            val t=p[1].toLongOrNull() ?: return@forEachLine
            advance(if(cmd=="010C" || cmd=="010D")t-1 else t)
            e.add(cmd,p[3].toLongOrNull() ?: return@forEachLine,p[4].replace(" | ","\n"),t)
        }
        advance(Long.MAX_VALUE)
    }
}

private val detail37=Regex("""\b([PCBU][0-3][0-9A-F]{3})(?:-[0-9A-F]{2})?\s*\[([0-9A-F]{2})]""")
internal fun priorities37(results:Map<String,String>):String {
    val now=linkedSetOf<String>()
    val history=linkedSetOf<String>()
    val uncertain=linkedSetOf<String>()
    val missing=mutableListOf<String>()
    for((name,raw) in results){
        if(!raw.startsWith("DTC:"))missing.add(name)
        for(m in detail37.findAll(raw.uppercase())){
            val mask=m.groupValues[2].toInt(16)
            val label="$name ${m.groupValues[1]} [${m.groupValues[2]}]"
            when{
                mask and 1!=0->now.add(label)
                mask and 8!=0->history.add(label)
                else->uncertain.add(label)
            }
        }
    }
    return buildList<String>{
        if(now.isNotEmpty())add("Активные неисправности по статусу ЭБУ • "+now.joinToString())
        if(history.isNotEmpty())add("Подтверждённые без флага текущего сбоя • "+history.joinToString())
        if(uncertain.isNotEmpty())add("Другие статусы • "+uncertain.joinToString())
        if(missing.isNotEmpty())add("Число DTC неизвестно • "+missing.joinToString())
        if(now.isEmpty() && history.isEmpty())add("Нет распознанных текущих или подтверждённых статусов UDS. Сверьте полноту чтения.")
    }.joinToString("\n")
}
internal fun counts37(results:Map<String,String>)=results.mapNotNull{(k,v)->
    Regex("^DTC: *([0-9]+)").find(v)?.groupValues?.get(1)?.toIntOrNull()?.let{k to it}
}.toMap()
internal fun compare37(old:Map<String,Int>,current:Map<String,String>):String {
    if(old.isEmpty())return ""
    val counts=counts37(current)
    return "До → сейчас • число кодов по блокам\n"+old.map{(name,n)->"$name • $n → ${counts[name] ?: "нет данных"}"}.joinToString("\n")
}
internal fun matrix37(ids:Map<String,String>,notes:Map<String,String>)=buildList<String>{
    add("Оснащение • предварительная сверка")
    for((label,keys) in listOf("Свет и замки" to listOf("BCM"),"Приборы" to listOf("IC"),"Силовой агрегат" to listOf("PCM","TCM"),"Тормоза и SRS" to listOf("ABS","RCM"),"Климат" to listOf("HVAC"))){
        val found=ids.keys.filter{it.substringBefore(" ") in keys}
        add("$label • "+found.joinToString().ifEmpty{"нет опроса"})
    }
    add("Вручную отмечено ${notes.size}. Идентификаторы не подтверждают комплектацию или возможность записи.")
    add("Перед кодированием нужны исходные данные конфигурации, проверка их целостности и способ восстановления. Резервная копия не создана.")
}.joinToString("\n")
