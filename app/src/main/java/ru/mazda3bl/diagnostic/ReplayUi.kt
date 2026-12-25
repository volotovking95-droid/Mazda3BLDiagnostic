package ru.mazda3bl.diagnostic

import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import java.io.File
import java.io.OutputStream

private fun stamp(ms:Long)="%02d:%02d".format(ms/60000,ms/1000%60)

@Composable
internal fun ReplayControls(dir:File,summary:String) {
    var open by remember(dir) { mutableStateOf(false) }
    var info by remember(dir) { mutableStateOf("") }
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val export=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        if(uri!=null) scope.launch {
            info=try {
                withContext(Dispatchers.IO) {
                    checkNotNull(context.contentResolver.openOutputStream(uri,"wt")).use { writeTripPdf(dir,summary,it) }
                }
                "PDF сохранён"
            } catch(e:Exception) { "Не удалось записать PDF" }
        }
    }
    TextButton(onClick={export.launch("Mazda-${dir.name}.pdf")},enabled=summary.isNotBlank() && !summary.startsWith("Читаю")) { Text("Сохранить отчёт PDF") }
    if(info.isNotBlank()) Text(info)
    Button(onClick={open=!open}) { Text(if(open) "Закрыть повтор" else "Воспроизвести поездку") }
    if(!open) return
    var data by remember(dir) { mutableStateOf<List<ReplayFrame>?>(null) }
    LaunchedEffect(dir) { data=withContext(Dispatchers.IO) { runCatching { replayFrames(dir) }.getOrDefault(emptyList()) } }
    val frames=data
    if(frames==null) { Text("Читаю запись…"); return }
    if(frames.isEmpty()) { Text("Нет кадров"); return }
    val start=frames.first().time
    val end=frames.last().time
    var time by remember { mutableLongStateOf(start) }
    var playing by remember { mutableStateOf(false) }
    var rate by remember { mutableIntStateOf(1) }
    LaunchedEffect(playing,rate) {
        if(playing) {
            val origin=android.os.SystemClock.elapsedRealtime()
            val offset=time
            while(time<end) {
                delay(65)
                time=minOf(end,offset+(android.os.SystemClock.elapsedRealtime()-origin)*rate)
            }
            playing=false
        }
    }
    val i=frameIndex(frames,time)
    val f=frames[i]
    val missing=time-f.time>2000 && frames.getOrNull(i+1)?.gap==true
    Text("ПОВТОР • "+stamp(time-start)+" / "+stamp(end-start),color=MaterialTheme.colorScheme.primary)
    if(missing) Text("Перерыв в записи",Modifier.height(260.dp))
    else {
        MazdaIntegratedCluster(rangeKm=null,atf=null,rpm=f.rpm,speed=f.speed,coolant=f.coolant,
            fuelLevel=f.fuel,odometer=f.odo,gear=f.gear,brightness=1f,
            consumption=instantFuelDisplay(f.rate,usableMaf(f.maf?.times(context.getSharedPreferences("road_tools",0).getFloat("factor",1f)),f.loop),f.rpm,f.speed),
            modifier=Modifier.fillMaxWidth().height(315.dp))
        Text("Передача • ${f.gear ?: "—"} (оценка). Данные из файла")
    }
    if(end>start) Slider(value=(time-start).toFloat()/(end-start),onValueChange={
        playing=false
        time=(start+((end-start)*it).toLong()).coerceIn(start,end)
    })
    Row {
        TextButton(onClick={time=start;playing=false}) { Text("В начало") }
        Button(enabled=end>start,onClick={if(time==end) time=start;playing=!playing}) { Text(if(playing) "Пауза" else "Пуск") }
        TextButton(onClick={rate=if(rate==8) 1 else rate*2}) { Text("×$rate") }
    }
}

private fun writeTripPdf(dir:File,summary:String,out:OutputStream) {
    val doc=PdfDocument()
    try {
        val pen=Paint(Paint.ANTI_ALIAS_FLAG)
        var pageNumber=1
        fun begin():PdfDocument.Page = doc.startPage(PdfDocument.PageInfo.Builder(595,842,pageNumber++).create())
        var page=begin()
        var y=50f
        fun line(text:String,size:Float=12f) {
            pen.textSize=size
            var tail=text
            do {
                if(y>796) { doc.finishPage(page); page=begin(); y=50f }
                val n=pen.breakText(tail,true,509f,null).coerceAtLeast(1)
                page.canvas.drawText(tail.take(n),42f,y,pen)
                tail=tail.drop(n)
                y+=size+6f
            } while(tail.isNotEmpty())
        }
        line("Mazda 3 BL   /   Отчёт о поездке",21f)
        line(java.text.SimpleDateFormat("dd.MM.yyyy HH:mm").format(java.util.Date(dir.name.removePrefix("trip_").toLong())))
        y+=12
        summary.lines().forEach { line(it) }
        y+=10
        line("Диагностические события",16f)
        File(dir,"report.txt").useLines { rows ->
            rows.filter { it.contains("DTC:") || it.contains("OBD ") || it.contains("Стоп-кадр") || it.contains("NRC") }
                .take(30).forEach { line(it.take(250)) }
        }
        line("Оценки ограничены доступными замерами. Отсутствие кодов не подтверждает исправность.",10f)
        doc.finishPage(page)
        doc.writeTo(out)
    } finally { doc.close() }
}
