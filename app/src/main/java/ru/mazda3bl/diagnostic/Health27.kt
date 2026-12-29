package ru.mazda3bl.diagnostic

import kotlin.math.*

internal class Health27 {
    private class Stat {
        var n=0
        var avg=0.0
        var m2=0.0
        fun add(x:Double){ n++; val d=x-avg; avg+=d/n; m2+=d*(x-avg) }
        fun mean()=avg.takeIf{n>=10}
        fun sd()=sqrt(max(0.0,m2/n)).takeIf{n>=10}
    }
    private val voltage=Stat()
    private val idle=Stat()
    private val trim=Stat()
    private val cycles=Stat()
    private var missing=0
    private var slow=0
    private var temp=-100.0
    private var tempTime=-1L
    private var off=-1L
    private var preTemp=-100.0
    private var beforeAt=-1L
    private var before:Double?=null
    private var cranking:Double?=null
    private var start=""
    private var hot=false
    private var lowSince=-1L
    private var drop=false
    private var g=0
    private var speed=0.0
    private var pair=-1L
    private var gapStart=-1L
    private var pairs=0
    private var episodes=0
    private var prev=-1L
    fun reset(){
        temp=-100.0;tempTime=-1;off=-1;before=null;cranking=null
        hot=false;lowSince=-1;g=0;pair=-1;gapStart=-1;prev=-1
    }
    fun feed(t:Long,v:Map<String,Double>,closed:Boolean){
        if(prev>=0 && t-prev !in 0L..3000L)reset()
        prev=t
        val s=v["speed"]?.takeIf{it in 0.0..255.0}
        val r=v["rpm"]?.takeIf{it in 0.0..16383.75}
        val u=v["ecuVoltage"]?.takeIf{it in 4.0..20.0}
        v["cycleMs"]?.takeIf{it in 1.0..60000.0}?.let{
            cycles.add(it);if(it>1000)slow++;if(s==null || r==null)missing++
        }
        v["coolant"]?.takeIf{it in -40.0..215.0}?.let{
            if(tempTime>=0 && t-tempTime>15000){lowSince=-1;hot=false}
            temp=it;tempTime=t
        }
        if(t-tempTime>15000){temp=-100.0;lowSince=-1;hot=false}
        if(r==null || s==null){if("cycleMs" in v){lowSince=-1;gapStart=-1;pair=-1};return}
        if(r==0.0 && s==0.0){
            if(off<0 || t-off>3000)before=null
            off=t; preTemp=temp
            if(u!=null){before=u;beforeAt=t}
            if(t-beforeAt>3000)before=null
            cranking=null;hot=false
        }
        if(r>0 && r<500 && s==0.0 && u!=null && off>=0 && t-off<=8000)
            cranking=minOf(cranking ?: u,u)
        if(r>=500 && off>=0){
            if(t-off<=8000 && s==0.0 && preTemp in -40.0..30.0)
                start="Пуск при ОЖ %.0f °C • последний замер при 0 об/мин %s В, минимум при 1–499 об/мин %s В".format(preTemp,fmt(before),fmt(cranking))
            off=-1
        }
        if(r>=500 && u!=null)voltage.add(u)
        if(temp>=75 && closed && s==0.0 && r in 500.0..1200.0){
            idle.add(r)
            v["stft"]?.takeIf{it in -100.0..100.0}?.let{trim.add(it)}
        }
        if(temp>=85 && r>=500)hot=true
        if(hot && temp in -40.0..70.0 && s>=40 && r>=500){
            if(lowSince<0)lowSince=t
            if(t-lowSince>=60000)drop=true
        }else lowSince=-1
        val gear=v["gearEstimate"]
        val delta=v["shaftGap24"]
        if(s<50 || r<500 || (gear!=3.0 && gear!=4.0) || delta==null || !delta.isFinite()){
            if(gear!=null || s<50 || r<500){pair=-1;gapStart=-1}
            return
        }
        if(pair>=0 && t-pair in 1L..2200L && g==gear.toInt() && abs(s-speed)<=2){
            pairs++
            if(delta>=400){
                if(gapStart==-1L)gapStart=t
                if(t-gapStart>=5000 && gapStart>=0){episodes++;gapStart=-2}
            }else gapStart=-1
        }else gapStart=-1
        pair=t;speed=s;g=gear.toInt()
    }
    private fun fmt(x:Double?)=x?.let{"%.2f".format(it)} ?: "—"
    fun report()=buildList<String>{
        add(start.ifEmpty{"Пуск при ОЖ до 30 °C не зафиксирован"})
        add("Напряжение ЭБУ при работе • "+fmt(voltage.mean())+" В. Ёмкость АКБ по нему не определяется.")
        add("Прогретый ХХ • разброс σ "+fmt(idle.sd())+" об/мин, средняя STFT "+fmt(trim.mean())+" %")
        if((idle.sd() ?: 0.0)>100)add("Заметные колебания ХХ • сравните при одинаковой нагрузке")
        if(abs(trim.mean() ?: 0.0)>=15)add("Устойчивая коррекция на ХХ • проверьте повторяемость")
        if(drop)add("После 85 °C температура держалась до 70 °C минуту в движении. Проверьте прогрев, термостат и датчик ОЖ.")
        add(when{
            episodes>0 -> "A4 • эпизодов с превышением расчёта на 400 об/мин и более от 5 с — $episodes. Возможны разблокировка гидротрансформатора или проскальзывание. Блокировка неизвестна."
            pairs<5 -> "A4 • мало пар на 3–4-й при ровной скорости от 50 км/ч"
            else -> "A4 • сопоставимых пар $pairs, длительных расхождений не выявлено. Блокировка неизвестна."
        })
        if(cycles.n>0)add("ELM327 • циклов ${cycles.n}, среднее %.0f мс, дольше 1 с $slow, неполных $missing".format(cycles.avg))
        add("— означает нехватку измерений. Пороги ориентировочные.")
    }.joinToString("\n")
    fun metrics()=listOf(voltage.mean(),idle.sd(),trim.mean()?.let{abs(it)},cycles.mean())
}

internal fun trends27(rows:List<List<Double?>>):String {
    val labels=listOf("Напряжение при работе, В","Разброс ХХ, об/мин","Модуль средней STFT на ХХ, %","Цикл ELM, мс")
    val limits=listOf(0.4,40.0,5.0,150.0)
    return labels.indices.mapNotNull{i->
        val x=rows.take(3).mapNotNull{it.getOrNull(i)}.reversed()
        if(x.size!=3)return@mapNotNull null
        val sign=if(i==0)-1 else 1
        val flag=(x[2]-x[0])*sign>=limits[i] && (x[2]-x[1])*sign>0 && (x[1]-x[0])*sign>0
        labels[i]+" • "+x.joinToString(" → "){"%.2f".format(it)}+if(flag)" • перепроверьте в сходных условиях" else ""
    }.joinToString("\n").ifEmpty{"Нужны три поездки с сопоставимыми измерениями"}
}

internal val scenarios27=listOf("Холодный пуск","Неровный ХХ","Остывание","Расхождение A4","Потери ELM")
internal fun simulate27(mode:Int):Health27 {
    val h=Health27()
    for(i in 0..100){
        val moving=mode==2 || mode==3
        val v=mutableMapOf("cycleMs" to 350.0,"rpm" to (if(moving)2400.0 else 800.0),
            "speed" to (if(moving)70.0 else 0.0),"ecuVoltage" to 14.0,"coolant" to 88.0,"stft" to 2.0)
        when(mode){
            0->{v["coolant"]=-15.0+i*0.3;if(i<2){v["rpm"]=i*200.0;v["ecuVoltage"]=if(i==0)12.2 else 9.1}}
            1->{v["rpm"]=if(i%2==0)650.0 else 1050.0;v["stft"]=19.0}
            2->v["coolant"]=max(68.0,88.0-i)
            3->{v["gearEstimate"]=4.0;v["shaftGap24"]=if(i in 15..30)580.0 else 40.0}
            4->if(i%3==0){v.remove("rpm");v["cycleMs"]=1300.0}
        }
        h.feed(i*1500L,v,true)
    }
    return h
}