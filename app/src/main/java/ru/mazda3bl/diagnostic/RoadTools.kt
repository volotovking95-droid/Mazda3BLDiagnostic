package ru.mazda3bl.diagnostic

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.*
import java.io.File

internal fun backupTrip(context:Context, archive:File):String {
    val tree=context.getSharedPreferences("road_tools",0).getString("tree",null) ?: return ""
    return try {
        val uri=Uri.parse(tree)
        val parent=DocumentsContract.buildDocumentUriUsingTree(uri,DocumentsContract.getTreeDocumentId(uri))
        val resolver=context.contentResolver
        val target=checkNotNull(DocumentsContract.createDocument(resolver,parent,"application/zip",archive.name))
        checkNotNull(resolver.openOutputStream(target,"wt")).use { stream ->
            archive.inputStream().use { check(it.copyTo(stream)==archive.length()) }
        }
        " • копия записана"
    } catch(e:Exception) { " • копия не создана, проверьте папку" }
}

@Composable
internal fun RoadTools() {
    val context=LocalContext.current
    val prefs=remember { context.getSharedPreferences("road_tools",0) }
    var folder by remember { mutableStateOf(prefs.getString("tree",null)) }
    var status by remember { mutableStateOf("") }
    val choose=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if(uri!=null) {
            try {
                context.contentResolver.takePersistableUriPermission(uri,android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                prefs.edit().putString("tree",uri.toString()).apply()
                folder=uri.toString()
                status="Резервирование включено"
            } catch(e:Exception) { status="Нет права записи в эту папку" }
        }
    }
    Text("Автокопия ZIP после поездки",style=MaterialTheme.typography.titleSmall)
    Text("Выберите личную папку. В архив входят журнал ELM, параметры и отчёт.")
    if(folder==null) TextButton(onClick={choose.launch(null)}) { Text("Выбрать папку") }
    else {
        Text(Uri.parse(folder).lastPathSegment.orEmpty())
        TextButton(onClick={
            runCatching { context.contentResolver.releasePersistableUriPermission(Uri.parse(folder),android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
            folder=null
            prefs.edit().remove("tree").apply()
            status="Автокопия отключена"
        }) { Text("Отключить автокопию") }
    }
    if(status.isNotEmpty()) Text(status)
    var delay by remember { mutableIntStateOf(prefs.getInt("pause",0)) }
    TextButton(onClick={
        delay=when(delay) { 0->150; 150->400; else->0 }
        prefs.edit().putInt("pause",delay).apply()
    }) { Text("Пауза между циклами в поездке • "+if(delay==0) "без паузы" else "$delay мс") }
    var speak by remember { mutableStateOf(prefs.getBoolean("speak",false)) }
    TextButton(onClick={speak=!speak;prefs.edit().putBoolean("speak",speak).apply()}) {
        Text("Голосовые предупреждения • "+if(speak) "вкл." else "выкл.")
    }
}

@Composable
internal fun CompareTrips(dir:File,trips:List<File>) {
    if(trips.size<2) return
    var other by remember(dir) { mutableStateOf<File?>(null) }
    var expanded by remember(dir) { mutableStateOf(false) }
    var result by remember(dir) { mutableStateOf("") }
    TextButton(onClick={expanded=!expanded}) { Text(if(expanded) "Скрыть сравнение" else "Сравнить с поездкой") }
    if(!expanded) return
    trips.filter { it!=dir }.forEach { file ->
        val time=file.name.removePrefix("trip_").toLongOrNull() ?: return@forEach
        val label=java.text.SimpleDateFormat("dd.MM.yyyy HH:mm:ss").format(java.util.Date(time))
        TextButton(onClick={other=file}) { Text(if(file==other) "✓ $label" else label) }
    }
    LaunchedEffect(other) {
        val ref=other ?: return@LaunchedEffect
        result="Сравниваю…"
        result=withContext(Dispatchers.IO) {
            runCatching {
                val a=TripReview.read(dir)
                val b=TripReview.read(ref)
                fun values(r:TripReview):String {
                    if(r.speedMs==0L) return "нет измерений пути"
                    return "%.2f км · %.1f км/ч · %.1f мин на месте".format(r.distance,r.distance*3600000/r.speedMs,r.idleMs/60000.0)
                }
                "Открытая • "+values(a)+"\nДля сравнения • "+values(b)+"\n"+a.analysis.compare(b.analysis)
            }.getOrDefault("Не удалось прочитать запись")
        }
    }
    Text(result)
    other?.let{key(dir,it){Charts25(dir,it)}}
}

@Composable
internal fun Calibration() {
    val prefs=LocalContext.current.getSharedPreferences("road_tools",0)
    var show by remember { mutableStateOf(false) }
    var litres by remember { mutableStateOf("") }
    var km by remember { mutableStateOf("") }
    var rate by remember { mutableStateOf("") }
    var factor by remember { mutableFloatStateOf(prefs.getFloat("factor",1f)) }
    TextButton(onClick={show=!show}) { Text("Поправка MAF для повтора • ×%.3f".format(factor)) }
    if(!show) return
    Text("Введите данные между двумя полными заправками. Поправка меняет только расчётный расход в повторе.")
    OutlinedTextField(litres,{litres=it},label={Text("Долито, л")},singleLine=true)
    OutlinedTextField(km,{km=it},label={Text("Пробег, км")},singleLine=true)
    OutlinedTextField(rate,{rate=it},label={Text("Средний расход по MAF, л/100 км")},singleLine=true)
    fun num(x:String)=x.replace(',','.').toDoubleOrNull() ?: 0.0
    val k=fuelFactor(num(litres),num(km),num(rate))
    if(k==null) Text("Допустимый коэффициент от 0,5 до 1,5")
    else Text("По заправке %.2f л/100 км • ×%.3f".format(num(litres)*100/num(km),k))
    Button(enabled=k!=null,onClick={factor=checkNotNull(k).toFloat();prefs.edit().putFloat("factor",factor).apply()}) { Text("Применить к повтору") }
    TextButton(onClick={factor=1f;prefs.edit().remove("factor").apply()}) { Text("Сбросить поправку") }
}

@Composable
internal fun VoiceWarning(message:String) {
    val context=LocalContext.current
    if(message.isBlank() || !context.getSharedPreferences("road_tools",0).getBoolean("speak",false)) return
    var ready by remember { mutableStateOf(false) }
    var voice by remember { mutableStateOf<android.speech.tts.TextToSpeech?>(null) }
    DisposableEffect(Unit) {
        val engine=android.speech.tts.TextToSpeech(context.applicationContext) { ready=it==android.speech.tts.TextToSpeech.SUCCESS }
        voice=engine
        onDispose { engine.stop(); engine.shutdown() }
    }
    LaunchedEffect(ready,message,voice) {
        val engine=voice ?: return@LaunchedEffect
        if(ready && engine.setLanguage(java.util.Locale("ru","RU"))>=0)
            engine.speak(message,android.speech.tts.TextToSpeech.QUEUE_FLUSH,null,"mazda")
    }
}

@Composable
internal fun HealthReview(message:String) {
    val context=LocalContext.current
    var report by remember { mutableStateOf("Читаю последнюю запись…") }
    LaunchedEffect(message) {
        report=withContext(Dispatchers.IO) {
            runCatching {
                val dir=TripFiles.list(File(context.noBackupFilesDir,"road")).firstOrNull {
                    File(it,"samples.csv").length()>40 && it.name.drop(5).toLongOrNull()!=null
                } ?: return@withContext "Нет измерений. Откройте «Сессии» и восстановите поездку из ZIP."
                val label=java.text.SimpleDateFormat("dd.MM.yyyy HH:mm").format(java.util.Date(dir.name.drop(5).toLong()))
                val details=File(dir,"report.txt").useLines { rows ->
                    rows.filter { it.contains("DTC:") || it.contains("PCM TFT?") || it.contains("PCM GEAR?") || it.contains("NRC") || it.contains("OBD ") }
                        .take(20).joinToString("\n")
                }
                listOf(label,conditionReport(dir),exchangeStats(File(dir,"elm.tsv")),details).joinToString("\n\n")
            }.getOrDefault("Не удалось прочитать сводку")
        }
    }
    Text("Состояние по последней поездке",style=MaterialTheme.typography.titleLarge)
    Text("Архивные данные. Для проверки текущего состояния подключитесь к автомобилю.")
    Text(report)
    Text("Показания АКПП по фирменным запросам требуют проверки на автомобиле.")
}

@Composable
internal fun UpdateSwitch(settings:android.content.SharedPreferences) {
    var enabled by remember { mutableStateOf(settings.getBoolean("checkUpdates",false)) }
    TextButton(onClick={
        enabled=!enabled
        settings.edit().putBoolean("checkUpdates",enabled).apply()
    }) { Text("Проверять новые сборки на GitHub при запуске • "+if(enabled) "вкл." else "выкл.") }
}

@Composable
internal fun UpdateNotice(settings:android.content.SharedPreferences) {
    val context=LocalContext.current
    LaunchedEffect(Unit) {
        if(!settings.getBoolean("checkUpdates",false)) return@LaunchedEffect
        val latest=withContext(Dispatchers.IO) {
            runCatching {
                val url="https://api.github.com/repos/volotovking95-droid/Mazda3BLDiagnostic/actions/workflows/build-apk.yml/runs?branch=main&status=success&per_page=1"
                val conn=java.net.URL(url).openConnection() as java.net.HttpURLConnection
                try {
                    conn.connectTimeout=5000
                    conn.readTimeout=5000
                    conn.setRequestProperty("User-Agent","Mazda3BLDiagnostic")
                    val json=conn.inputStream.bufferedReader().use { it.readText() }
                    org.json.JSONObject(json).getJSONArray("workflow_runs").getJSONObject(0).getLong("run_number")
                } finally { conn.disconnect() }
            }.getOrNull()
        } ?: return@LaunchedEffect
        val previous=settings.getLong("lastSeenRun",0L)
        if(previous>0 && latest>previous)
            android.widget.Toast.makeText(context,"Новая успешная сборка GitHub №$latest",android.widget.Toast.LENGTH_LONG).show()
        settings.edit().putLong("lastSeenRun",latest).apply()
    }
}
