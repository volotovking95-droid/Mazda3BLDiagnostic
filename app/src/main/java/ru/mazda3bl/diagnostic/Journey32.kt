package ru.mazda3bl.diagnostic

internal class Journey32 {
    private val ms=LongArray(3)
    private val liters=DoubleArray(3)
    private var km=0.0
    private var last=0L
    private var mode=-1
    private var prevRate=0.0
    private var prevSpeed=0.0
    private var trim=0.0
    private var n=0
    private var runningMin:Double?=null
    private var before:Double?=null
    private var first:Double?=null
    private var seenZero=false
    private val history=linkedMapOf<String,String>()
    private val status=linkedMapOf<String,String>()
    fun resetLink(){mode=-1; seenZero=false}
    fun sample(t:Long,v:Double?,rpm:Double?,temp:Double?,rate:Double?,fresh:Map<String,Double>,loop:Double?,lt:Double?){
        val run=(rpm?:0.0)>=500
        if(rpm==0.0) seenZero=true
        fresh["ecuVoltage"]?.let { u ->
            if(run){
                runningMin=minOf(runningMin?:u,u)
                if(seenZero && first==null) first=u
            } else if(rpm!=null && first==null) before=minOf(before?:u,u)
        }
        if(run && loop==2.0 && lt!=null) fresh["stft"]?.let { trim+=it+lt; n++ }
        val next=when{
            !run || v==null || rate==null || rate<0 -> -1
            v>0 -> 2
            temp==null -> -1
            temp<70 -> 0
            else -> 1
        }
        val dt=t-last
        if(next>=0 && next==mode && dt in 1L..2200L){
            ms[next]+=dt
            liters[next]+=(prevRate+rate!!)*dt/7200000.0
            if(next==2) km+=(prevSpeed+v!!)*dt/7200000.0
        }
        mode=next; last=t; prevSpeed=v?:0.0; prevRate=rate?:0.0
    }
    fun module(name:String,result:String):String {
        val key=name.substringBefore(" ").substringBefore("/").trim()
        status[key]=result.substringBefore('\n')
        if(!result.startsWith("DTC:"))return ""
        val count=result.substringAfter("DTC:").trim().takeWhile{it.isDigit()}.toIntOrNull()?:return ""
        val codes=Regex("""\b[PCBU][0-3][0-9A-F]{3}\b""").findAll(result).map{it.value}.toSortedSet()
        if(codes.size!=count)return ""
        val value=codes.joinToString(",").ifEmpty{"—"}
        val old=history.put(key,value)
        return "DTC32 $key $value"+when(old){
            null -> " • первое чтение"
            value -> " • без изменений"
            else -> " • ранее $old"
        }
    }
    fun restore(lines:Sequence<String>){
        lines.forEach { line ->
            if(!line.startsWith("[+") || !line.contains("] DTC32 "))return@forEach
            val parts=line.substringAfter("DTC32 ","").split(" ")
            if(parts.size>=2)history[parts[0]]=parts[1]
        }
    }
    fun report()=buildString {
        appendLine("Двигатель • средняя сумма STFT и LTFT в замкнутом контуре (n=$n): "+
            if(n<10)"мало данных" else "%.1f %%".format(trim/n)+if(kotlin.math.abs(trim/n)>=10)" • сравните на прогретом моторе" else "")
        fun volts(u:Double?)=u?.let{"%.2f В".format(it)}?:"—"
        appendLine("АКБ • минимум при 0–499 об/мин: ${volts(before)} • первый замер после нулевых оборотов при ≥500: ${volts(first)} • минимум при ≥500: ${volts(runningMin)}. Пик просадки мог быть пропущен.")
        listOf("Прогрев на месте <70 °C","Стоянка ≥70 °C","Движение при любой температуре").forEachIndexed{i,label->
            appendLine("$label • "+if(ms[i]==0L)"нет парных данных" else "%.1f с • %.3f л • ".format(ms[i]/1000.0,liters[i])+
                if(i==2)"%.2f км • %.2f л/100 км".format(km,100*liters[i]/km) else "%.2f л/ч".format(liters[i]*3600000/ms[i]))
        }
        appendLine("Расчёт по соседним точкам одного режима, включая оценку MAF. Пропуски и переходы исключены.")
        status.filterKeys{it in listOf("TCM","RCM","SRS")}.forEach{(k,v)->
            appendLine("$k • $v"+when{
                v.startsWith("DTC:")->""
                "NRC 11" in v -> " • служба отклонена, ошибки неизвестны"
                else -> " • ошибки неизвестны, проверьте связь совместимым сканером"
            })
        }
    }
}