package ru.mazda3bl.diagnostic
import kotlin.math.abs
import java.io.File

internal class Distance25 {
 private class Part(var km:Double=0.0,var fuel:Double=0.0)
 private val parts=java.util.ArrayDeque<Part>()
 private var km=0.0
 fun add(d:Double,l:Double){
    if(!d.isFinite() || !l.isFinite() || d<0 || l<0 || (d==0.0 && l==0.0))return
    if(parts.isEmpty() || parts.last.km>=0.025) parts.addLast(Part())
    parts.last.km+=d;parts.last.fuel+=l;km+=d
    while(parts.size>1 && km-parts.first.km>=50.0)km-=parts.removeFirst().km
 }
 fun rate(n:Int):Double?{
    if(n !in 1..50 || km+1e-8<n)return null
    var left=n.toDouble()
    var fuel=0.0
    val it=parts.descendingIterator()
    while(it.hasNext() && left>1e-8){
        val p=it.next()
        fuel+=if(p.km>left)p.fuel*left/p.km else p.fuel
        left-=p.km
    }
    return fuel*100/n
 }
 fun text()="Последние учтённые км • л/100 км\n"+listOf(5,10,50).joinToString("    "){d->"$d км: "+(rate(d)?.let{"%.1f".format(it)} ?: "—")}
}

internal class Dynamics25 {
 private val tracked=arrayOf("iat","coolant","load","acceleratorD")
 private val recent=mutableMapOf<String,Pair<Long,Double>>()
 private val shifts=mutableMapOf<String,Int>()
 private var off=true
 private var cold=""
 private var start=-1L
 private var warm=-1L
 private var gear=0
 private var at=0L
 private var prior=0.0
 private var spike=0
 private var settle=-1L
 private var prev=0.0
 private var sum=0L
 private var n=0
 private var pedal=-1L
 private var base=0.0
 private var reactions=0
 private var waitSum=0L
 private var lo=9999.0
 private var hi=0.0
 private var idle=0
 private var trim=0
 private var lean=0
 fun reset(){recent.clear();gear=0;settle=-1;pedal=-1;off=true;start=-1}
 fun feed(t:Long,v:Map<String,Double>,closed:Boolean){
    fun last(k:String,limit:Long)=recent[k]?.takeIf{t-it.first in 0L..limit}?.second
    val old=last("acceleratorD",2000)
    for(k in tracked)v[k]?.let{recent[k]=t to it}
    val c=last("coolant",15000)
    val a=last("iat",5000)
    val r=v["rpm"]
    val s=v["speed"]
    if(r==null || s==null){if("cycleMs" in v){gear=0;settle=-1;pedal=-1};return}
    if(off && r==0.0 && s==0.0 && a!=null && c!=null) cold="До пуска • ОЖ %.0f °C, впуск %.0f °C, разница %+.0f °C".format(c,a,c-a)
    if(r>0)off=false
    if(r<500){gear=0;settle=-1;pedal=-1;return}
    if(c!=null){
        if(start<0 && c<75) start=t
        if(start>=0 && warm<0 && c>=75)warm=t-start
        if(c>=75 && closed && s==0.0 && r<=1200){
            idle++;lo=minOf(lo,r);hi=maxOf(hi,r)
            v["stft"]?.let{trim++;if(it>15)lean++}
        }
    }
    if(pedal>=0){
        if(t-pedal>3000)pedal=-1
        else if(r>=base+150){reactions++;waitSum+=t-pedal;pedal=-1}
    }
    if(old!=null && (v["acceleratorD"] ?: 0.0)-old>=8 && pedal<0){pedal=t;base=r}
    if(settle>=0){
        if(t-settle>4000)settle=-1
        else if(t>settle && abs(prev-r)<=100){n++;sum+=t-settle;settle=-1}
        prev=r
    }
    if(s<=0){gear=0;return}
    val g=v["gearEstimate"]?.toInt() ?: return
    if(g !in 1..4){gear=0;return}
    if(gear>0 && g!=gear && t-at in 1L..2200L){
        val temp=when{c==null->"ОЖ ?";c<75->"ОЖ <75";else->"ОЖ ≥75"}
        val load=last("load",2500)?.let{if(it<40)"<40%" else "≥40%"} ?: "?"
        val band=s.toInt()/20*20
        val name="$gear→$g • $band–${band+19} км/ч • нагрузка $load • $temp"
        shifts[name]=(shifts[name] ?: 0)+1
        if(g>gear && r-prior>=400)spike++
        settle=t;prev=r
    }
    gear=g;at=t;prior=r
 }
 fun report()=buildList<String>{
    if(cold.isNotEmpty())add(cold)
    if(warm>=0)add("До 75 °C от первого замера работающего двигателя • ${warm/1000} с")
    if(idle>=10){
        add("Прогретая стоянка • %.0f–%.0f об/мин, %d точек".format(lo,hi,idle))
        if(hi-lo>=200 && trim>=5 && lean*5>=trim*4)add("Разброс оборотов и высокая STFT. Сопоставьте подсос воздуха, давление топлива и баланс форсунок. Причина не установлена.")
    }
    if(reactions>0)add("После роста положения педали на 8 п. п. до +150 об/мин • ${waitSum/reactions} мс ($reactions наблюдений). Включена задержка опроса.")
    if(shifts.isNotEmpty()){
        add("A4 • скачков от 400 об/мин при повышении: $spike. Сравнение по ОЖ, не по температуре АКПП.")
        if(n>0)add("До первой пары с разницей ≤100 об/мин после смены • ${sum/n} мс ($n наблюдений)")
        addAll(shifts.entries.sortedByDescending{it.value}.take(15).map{it.key+" × "+it.value})
    }
 }.joinToString("\n")
}

internal class Incident25(private val file:File,private val note:(String)->Unit){
 private val ring=java.util.ArrayDeque<Pair<Long,String>>()
 private val keys=listOf("rpm","speed","coolant","ecuVoltage","load","gearEstimate","stft","ltft","mil","confirmedCount")
 private var end=-1L
 private var last=-1L
 private var codes=0
 private var mil=false
 private var lost=0
 private var broken=false
 private var count=0
 private fun write(s:String){
    if(broken)return
    try{
        if(file.length()>8_000_000L || file.parentFile!!.usableSpace<16000000L)throw java.io.IOException()
        file.appendText(s)
    }catch(e:java.io.IOException){broken=true;note("Сохранение событий прервано • проверьте свободное место")}
 }
 fun frame(t:Long,v:Map<String,Double>){
    if(broken)return
    while(ring.isNotEmpty() && t-ring.first.first>60000L)ring.removeFirst()
    val line="$t,,"+keys.joinToString(","){v[it]?.toString().orEmpty()}+"\n"
    if(last<0 || t-last>=100){ring.addLast(t to line);last=t}
    if(t<=end)write(line)
    val flag=v["mil"]?.let{it>0} ?: mil
    val n=v["confirmedCount"]?.toInt() ?: codes
    lost=if(v["rpm"]==null && v["speed"]==null)lost+1 else 0
    if((flag && !mil)||n>codes)trigger(t,"DTC_MIL",line)
    else if(lost==3)trigger(t,"PCM_TIMEOUT",line)
    mil=flag;codes=n
 }
 fun trigger(t:Long,kind:String,current:String=""){
    if(broken || count>=100)return
    count++
    write(buildString{
        if(!file.exists())append("elapsed_ms,event,"+keys.joinToString(",")+"\n")
        if(t>end){
            ring.filter{t-it.first in 0L..60000L}.forEach{append(it.second)}
            if(last!=t)append(current)
        }
        append("$t,$kind"+",".repeat(keys.size)+"\n")
    })
    end=t+30000
    if(!broken)note("Событие №$count • $kind • $t мс. До 60 с до и 30 с после при наличии данных.")
 }
}

internal class Timing25 {
 private val measuredCommand=Regex("01[0-9A-F]{2}|ATRV")
 private class Stat(var n:Int=0,var bad:Int=0,var sum:Long=0,var peak:Long=0)
 private val all=sortedMapOf<String,Stat>()
 fun add(cmd:String,ms:Long,ok:Boolean){
    if(!cmd.matches(measuredCommand))return
    val s=all.getOrPut(cmd){Stat()}
    s.n++;s.sum+=ms;s.peak=maxOf(s.peak,ms);if(!ok)s.bad++
 }
 fun clear()=all.clear()
 fun text()=all.entries.joinToString("\n"){(pid,s)->"$pid • ${s.sum/s.n}/${s.peak} мс • пропусков ${s.bad}/${s.n}"}
}
