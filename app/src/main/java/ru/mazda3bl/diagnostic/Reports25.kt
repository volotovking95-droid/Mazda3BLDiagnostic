package ru.mazda3bl.diagnostic

import java.io.File
import java.time.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.*
import android.graphics.Paint

private val chart25=linkedMapOf("speed" to "Скорость, км/ч","rpm" to "Обороты, об/мин","coolant" to "ОЖ, °C","ecuVoltage" to "ЭБУ, В","ltft" to "LTFT, %","gearEstimate" to "Передача A4")
private fun data25(dir:File,key:String):List<Pair<Long,Double>>{
    val plot=Plot23()
    File(dir,"samples.csv").forEachLine { row->
        val p=row.split(',',limit=4)
        if(p.size==4 && p[2]==key){
            val time=p[1].toLongOrNull() ?: return@forEachLine
            val v=p[3].toDoubleOrNull() ?: return@forEachLine
            plot.add(time,v)
        }
    }
    return plot.finish()
}

private fun draw25(output:java.io.OutputStream,a:File,b:File?,key:String,first:List<Pair<Long,Double>>,second:List<Pair<Long,Double>>){
    val doc=android.graphics.pdf.PdfDocument()
    try {
        val paint=Paint(Paint.ANTI_ALIAS_FLAG)
        val page=doc.startPage(android.graphics.pdf.PdfDocument.PageInfo.Builder(842,595,1).create())
        try {
        val canvas=page.canvas
        fun label(dir:File)=java.text.SimpleDateFormat("dd.MM.yyyy HH:mm:ss",java.util.Locale.getDefault()).format(java.util.Date(dir.name.drop(5).toLong()))
        paint.textSize=21f
        canvas.drawText("Mazda 3 BL   /   "+chart25[key],40f,48f,paint)
        val navy=0xFF16589B.toInt()
        val orange=0xFFBB4A04.toInt()
        paint.textSize=13f;paint.color=navy
        canvas.drawText(label(a),40f,83f,paint)
        if(b!=null){paint.color=orange;canvas.drawText(label(b),300f,83f,paint)}
        val all=first+second
        val lo=all.minOf{it.second}
        val hi=all.maxOf{it.second}
        val duration=maxOf(1L,first.last().first-first.first().first,(second.lastOrNull()?.first ?: 0L)-(second.firstOrNull()?.first ?: 0L))
        for(i in 0..5){
            paint.color=0xFFD8E1EA.toInt()
            canvas.drawLine(87f,126f+i*65,795f,126f+i*65,paint)
            paint.color=0xFF344855.toInt()
            canvas.drawText("%.2f".format(hi-(hi-lo)*i/5),23f,130f+i*65,paint)
            canvas.drawText("%.1f".format(duration*i/300000.0),80f+i*141,478f,paint)
        }
        fun trace(points:List<Pair<Long,Double>>,color:Int){
            paint.color=color;paint.strokeWidth=1.6f
            var old=-1L;var x0=0f;var y0=0f
            for((t,v) in points){
                val x=87f+708f*(t-points.first().first)/duration
                val y=if(hi==lo)288f else 451f-325f*((v-lo)/(hi-lo)).toFloat()
                if(old>=0 && t-old in 1L..(if(key=="rpm" || key=="speed")2000L else 15000L))canvas.drawLine(x0,y0,x,y,paint)
                canvas.drawCircle(x,y,1.3f,paint)
                old=t;x0=x;y0=y
            }
        }
        trace(first,navy);trace(second,orange)
        paint.color=0xFF344855.toInt()
        canvas.drawText("Минуты от первого замера выбранного параметра",87f,512f,paint)
        canvas.drawText("Открытая поездка • мин. %.2f   макс. %.2f".format(first.minOf{it.second},first.maxOf{it.second}),87f,545f,paint)
        if(second.isNotEmpty())canvas.drawText("Сравнение • мин. %.2f   макс. %.2f".format(second.minOf{it.second},second.maxOf{it.second}),87f,565f,paint)
        } finally { doc.finishPage(page) }
        doc.writeTo(output)
    } finally { doc.close() }
}

@Composable
internal fun Charts25(a:File,b:File?){
    val ctx=LocalContext.current
    val scope=rememberCoroutineScope()
    var name by remember{mutableStateOf("speed")}
    var menu by remember{mutableStateOf(false)}
    var note by remember{mutableStateOf("")}
    var series by remember(a,b,name){mutableStateOf<Pair<List<Pair<Long,Double>>,List<Pair<Long,Double>>>?>(null)}
    LaunchedEffect(a,b,name){
        series=withContext(Dispatchers.IO){runCatching{data25(a,name) to (b?.let{data25(it,name)} ?: emptyList())}.getOrNull()}
        note=if(series==null)"Не удалось открыть журнал" else ""
    }
    TextButton(onClick={menu=true}){Text("График • "+chart25[name]+" ▾")}
    DropdownMenu(expanded=menu,onDismissRequest={menu=false}){
        chart25.forEach{(k,v)->DropdownMenuItem(text={Text(v)},onClick={name=k;menu=false})}
    }
    val p=series
    val save=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")){uri->
        if(uri!=null && p!=null)scope.launch{
            note=withContext(Dispatchers.IO){runCatching{
                checkNotNull(ctx.contentResolver.openOutputStream(uri,"wt")).use{draw25(it,a,b,name,p.first,p.second)}
                "График сохранён"
            }.getOrDefault("Не удалось сохранить график")}
        }
    }
    if(p!=null){
        if(p.first.isEmpty() || (b!=null && p.second.isEmpty()))Text("Нет выбранного параметра в одной из записей")
        else{
            if(b!=null)SessionLineChart(p.first,p.second)
            TextButton(onClick={save.launch("Mazda-${a.name}-$name.pdf")}){Text("Сохранить график в PDF")}
        }
    }
    Text(note)
}

@Composable
internal fun IncidentExport25(dir:File){
    val f=File(dir.parentFile,"events-"+dir.name+".csv")
    if(!f.isFile)return
    val ctx=LocalContext.current
    val scope=rememberCoroutineScope()
    var info by remember(dir){mutableStateOf("")}
    LaunchedEffect(dir){info=withContext(Dispatchers.IO){runCatching{
        f.useLines{lines->lines.drop(1).mapNotNull{row->
            val p=row.split(',',limit=3)
            val ms=p[0].toLongOrNull() ?: return@mapNotNull null
            val label=when(p.getOrNull(1)){"DTC_MIL"->"MIL или коды";"PCM_TIMEOUT"->"Пропали обороты и скорость";"LINK"->"Разрыв связи";else->return@mapNotNull null}
            "${ms/1000} с • $label"
        }.take(30).joinToString("\n")}
    }.getOrDefault("Ошибка чтения событий")}}
    Text("Чёрный ящик • до 60 с до и 30 с после события\n"+info)
    val export=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")){uri->
        if(uri!=null)scope.launch{
            info=withContext(Dispatchers.IO){runCatching{checkNotNull(ctx.contentResolver.openOutputStream(uri,"wt")).use{out->f.inputStream().use{it.copyTo(out)}};"CSV сохранён"}.getOrDefault("Ошибка экспорта")}
        }
    }
    TextButton(onClick={export.launch("Mazda-${dir.name}-events.csv")}){Text("Сохранить отдельный CSV событий")}
}

@Composable
internal fun Hours25(rows:List<Work24>){
    val ctx=LocalContext.current
    val prefs=remember{ctx.getSharedPreferences("service24",0)}
    var limit by remember{mutableStateOf(prefs.getString("hours25","").orEmpty())}
    val oil=rows.filter{it.title.contains("масл",true) && it.title.contains("двиг",true)}.maxOfOrNull{it.day}
    var report by remember{mutableStateOf("Читаю записи…")}
    var hours by remember{mutableDoubleStateOf(0.0)}
    LaunchedEffect(oil){
        val result=withContext(Dispatchers.IO){
            val seasons=Array(2){DoubleArray(2)}
            var ms=0L
            var trips=0
            val zone=ZoneId.systemDefault()
            for(dir in TripFiles.list(File(ctx.noBackupFilesDir,"road"))){
                ensureActive()
                val epoch=dir.name.drop(5).toLongOrNull() ?: continue
                if(File(dir,"recording").exists())continue
                val day=Instant.ofEpochMilli(epoch).atZone(zone).toLocalDate()
                val f=File(dir,"samples.csv")
                val key="stats25_"+dir.name
                val stamp="${f.length()}:${f.lastModified()}"
                val cached=prefs.getString(key,"").orEmpty()
                val row=if(cached.startsWith(stamp+";")) cached else {
                    val review=runCatching{TripReview.read(dir)}.getOrNull() ?: continue
                    val line="$stamp;${review.runningMs};${review.fuelKm25};${review.liters23 ?: 0.0}"
                    prefs.edit().putString(key,line).apply()
                    line
                }
                val fields=row.split(';')
                if(oil==null || day>=oil){ms+=fields[1].toLong();trips++}
                val i=when(day.monthValue){12,1,2->0;6,7,8->1;else->continue}
                seasons[i][0]+=fields[2].toDouble()
                seasons[i][1]+=fields[3].toDouble()
            }
            fun rate(i:Int)=if(seasons[i][0]>=1.0)"≈ %.2f л/100 км за %.1f км".format(seasons[i][1]*100/seasons[i][0],seasons[i][0]) else "нет 1 км с расходом"
            ms/3600000.0 to "Поездок: $trips. Только записанное время, дата ТО включена.\nЗима • ${rate(0)}\nЛето • ${rate(1)}"
        }
        hours=result.first;report=result.second
    }
    Text("Моточасы • "+(oil?.let{"с $it"} ?: "за все записи")+" • %.2f ч".format(hours))
    Text(report)
    OutlinedTextField(limit,{s->if(s.length<=4 && s.all(Char::isDigit)){limit=s;prefs.edit().putString("hours25",s).apply()}},label={Text("Напоминание о масле, моточасы")},singleLine=true)
    val target=limit.toIntOrNull() ?: 0
    if(target>0)Text(if(oil==null)"Для отсчёта добавьте «Масло двигателя»" else if(hours>=target)"Наступил срок ТО по записанным моточасам" else "Осталось по журналу %.1f ч".format(target-hours))
}
