package ru.mazda3bl.diagnostic

import java.io.File

internal class Evidence36 {
    private var target=""
    private var attempts=0
    private var empty=0
    private var positive=0
    private var negative=0
    private var slow=0
    private var elapsed=0L
    private var rejected=0
    private val values=listOf(linkedSetOf<String>(),linkedSetOf<String>())
    private val count=IntArray(2)
    private var climate=""
    private var noClimate=0
    private val status=Regex("""\bU0164(?:-[0-9A-F]{2})?\s*\[([0-9A-F]{2})]""")
    private val valid=Regex("[0-9A-F]+")
    val road=Road40()
    val power=Power41()
    val transmission=Transmission41()
    val history=History41()
    fun sample(t:Long,row:Map<String,Double>){
        row.forEach{(key,value)->pairs.sample(t,key,value)}
        power.sample(t,row)
        transmission.sample(t,row)
        road.sample(t,row)
    }
    fun overview()=listOf(history.report(),power.report(),transmission.report()).joinToString("\n")
    val pairs=Pair37()
    fun reset(){target="";pairs.reset();road.reset();power.reset();transmission.reset()}
    fun module(name:String,result:String){
        history.module(name,result)
        if(name.substringBefore(" ")!="IC")return
        val code=status.find(result)?.groupValues?.get(1)
        if(code!=null)climate=code
        else if(result.startsWith("DTC: 0") && !result.contains("U0164"))noClimate++
    }
    fun add(cmd:String,ms:Long,reply:String,time:Long=-1){
        if(cmd=="ATZ" || cmd=="ATD" || reply=="IO_ERROR"){reset();return}
        if(cmd=="010C" || cmd=="010D"){
            pairs.observed(cmd,time,reply)
            return
        }
        if(cmd.startsWith("ATSH")){
            target=if(reply.trim().equals("OK",true))cmd.drop(4) else ""
            return
        }
        if(target=="7E1" && cmd=="1901FF"){
            val raw=reply.uppercase().filterNot{it.isWhitespace()}
            attempts++
            elapsed+=ms.coerceIn(0L,60000L)
            if(ms>1000)slow++
            when{
                raw=="NODATA"->empty++
                moduleCount(reply.replace('|','\n'),0x7E1).startsWith("DTC:")->positive++
                moduleCount(reply.replace('|','\n'),0x7E1).startsWith("Ответ NRC")->negative++
            }
        }
        if(target!="7E0" || (cmd!="221E12" && cmd!="221E1C"))return
        val index=if(cmd=="221E12")0 else 1
        val n=if(index==0)2 else 4
        val prefix="62"+cmd.drop(2)
        val raw=reply.uppercase().filterNot{it.isWhitespace()}.removePrefix(if(index==0)"7E804" else "7E805")
        if(raw.length!=prefix.length+n || !raw.startsWith(prefix) || !valid.matches(raw)){rejected++;return}
        if(time>=0)pairs.capture(index,time,raw.takeLast(n))
        if(index==1 || pairs.fresh41(time)){
            val x=raw.takeLast(n).toInt(16)
            road.capture(index,time,x)
            transmission.capture(index,time,x)
        }else transmission.capture(index,time,-1)
        count[index]++
        if(values[index].size<8)values[index].add(raw.takeLast(n))
    }
    fun report()=buildList<String>{
        if(attempts>0){
            add("TCM • 7E1 / 1901FF • запросов $attempts, ответов 7E9 $positive, отказов $negative, NO DATA $empty, прочих ${attempts-positive-negative-empty}. Среднее ${elapsed/attempts} мс, дольше 1 с $slow.")
            if(positive==0)add("Число ошибок TCM неизвестно. По этому запросу нельзя определить, нужен ли другой адаптер.")
        }
        for(i in 0..1)if(count[i]>0)add("PCM • ${if(i==0)"1E12" else "1E1C"} • ответов ${count[i]}, примеры HEX ${values[i].joinToString()}")
        if(count.sum()>0)add("Назначение полей PCM не подтверждено. Передача и температура ATF по ним не определяются.")
        pairs.report().takeIf{it.isNotBlank()}?.let{add(it)}
        if(rejected>0)add("Исключено неподтверждённых ответов PCM • $rejected")
        if(climate.isNotEmpty()){
            val mask=climate.toInt(16)
            add("IC • U0164 [$climate] • связь с климатом. "+(if(mask and 8!=0)"Код подтверждён. " else "")+
                (if(mask and 2!=0)"Сбой в этом рабочем цикле. " else "")+
                (if(mask and 1!=0)"При чтении отмечен сбой." else "Флаг текущего сбоя при чтении не выставлен. Если бит 0 не поддерживается (маска CA), текущее состояние неизвестно.")+
                " Это запись панели приборов. Прямой ответ климата проверяется отдельно. Сравните с повторным чтением после следующего запуска.")
        }
        if(noClimate>0)add("IC • чтений с нулевым числом ошибок $noClimate")
    }.joinToString("\n")
}

internal fun archive36(dir:File):String {
    val e=Evidence36()
    replay37(dir,e)
    prior41(dir.parentFile,dir).forEach { old ->
        runCatching { File(old,"report.txt").useLines{e.history.restore(it)} }
    }
    val lines=mutableListOf<String>()
    fun finish(){
        if(lines.isNotEmpty())e.module("IC",lines.joinToString("\n"))
        lines.clear()
    }
    File(dir,"report.txt").forEachLine { line->
        if(line.startsWith("[+")){
            finish()
            if(line.contains(" мс] IC • DTC:"))lines.add(line.substringAfter("IC • "))
        }else if(lines.isNotEmpty() && lines.size<260)lines.add(line)
    }
    finish()
    return e.overview()+"\n"+e.report()
}
