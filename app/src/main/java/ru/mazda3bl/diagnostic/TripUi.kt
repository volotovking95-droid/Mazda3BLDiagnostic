package ru.mazda3bl.diagnostic

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import java.io.File

@Composable
internal fun RecordingConsole(state: TripState, brightness:Float, tank:Int) {
    val v=state.values
    val ctx25=LocalContext.current
    val price25=remember{ctx25.getSharedPreferences("diagnostic_settings",0).getString("price23","")?.replace(',','.')?.toDoubleOrNull()}
    var finishing by remember { mutableStateOf(TripService.finishing) }
    Surface(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize().safeDrawingPadding().padding(12.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            item {
                Text("Mazda 3 BL  •  Запись поездки",style=MaterialTheme.typography.titleLarge)
                Text(state.message, color=if(state.ready) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary)
                Text("Циклов с данными: ${state.count}  •  ${state.elapsed/60000} мин")
                state.pathKm?.let { Text("Путь OBD • %.2f км".format(it)) }
                if(state.motorMs>0) Text("Работа двигателя • %.1f мин".format(state.motorMs/60000.0))
                if(state.motorMs>0)Text("На месте с двигателем • %.1f мин".format(state.idle25/60000.0))
                if(state.windows25.isNotEmpty())Text(state.windows25)
                if((state.measuredLiters ?: 0.0)>0 && price25!=null && price25>0)Text("За учтённое топливо ≈ %.2f ₽".format(price25*(state.measuredLiters ?: 0.0)))
                if(state.message=="Подготовка ZIP…") LinearProgressIndicator(Modifier.fillMaxWidth())
                else if(state.ready) Text("Запись активна. Экран можно заблокировать.")
                else Text("Дождитесь статуса «Запись идёт» до начала движения.")
                Button(modifier=Modifier.fillMaxWidth(),enabled=!finishing && state.message!="Подготовка ZIP…",onClick={
                    TripService.finishing=true
                    finishing=true
                }) { Text(if (finishing) "Завершение…" else "Завершить поездку на стоянке") }
            }
            item {
                MazdaIntegratedCluster(rangeKm=state.drive.range(v["fuelLevel"],tank),atf=null,
                    rpm=v["rpm"],speed=v["speed"],coolant=v["coolant"],fuelLevel=v["fuelLevel"],
                    odometer=v["odometer"],gear=state.gear,brightness=brightness,
                    consumption=instantFuelDisplay(v["fuelRate"],usableMaf(v["maf"],v["fuelLoop"]?.toInt()),v["rpm"],v["speed"]),
                    modifier=Modifier.fillMaxWidth().height(390.dp))
                Speak25(v)
                Text(if(v["motionGear"]!=null) "≈ Передача рассчитана по оборотам и скорости для движения вперёд" else if(state.gear!=null) "≈ Передача по PID A4" else "Передача неизвестна")
                Text("ОЖ: ${v["coolant"]?.toInt() ?: "—"} °C   •   ELM: ${v["adapterVoltage"] ?: "—"} В")
            }
        }
    }
}

@Composable
internal fun RoadExports(message:String) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val root=remember { File(context.noBackupFilesDir,"road") }
    var revision by remember { mutableIntStateOf(0) }
    var trips by remember { mutableStateOf<List<File>>(emptyList()) }
    var backups by remember { mutableStateOf<List<File>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }
    var focus by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(message,revision) {
        val found=withContext(Dispatchers.IO) {
            TripFiles.list(root) to TripRestore.backups(root,context.cacheDir)
        }
        trips=found.first
        backups=found.second
        loaded=true
    }
    var selected by rememberSaveable { mutableStateOf("") }
    var notice by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf(false) }
    fun restore(label:String?, open:()->java.io.InputStream) {
        if(busy) return
        busy=true
        notice="Проверяю архив…"
        scope.launch {
            try {
                val result=withContext(Dispatchers.IO) { open().use { TripRestore.restore(root,it,label) } }
                focus=result.dir.name
                notice=if(result.added) "Поездка восстановлена и показана первой" else "Эта поездка уже есть. Она показана первой."
                revision++
            } catch(e:CancellationException) { throw e }
            catch(e:Exception) { notice="Не удалось прочитать поездку. Выберите ZIP из приложения с отчётом, CSV и журналом ELM. Старые записи сохранены." }
            finally { busy=false }
        }
    }
    val pickTrip=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if(uri!=null) restore(null) { checkNotNull(context.contentResolver.openInputStream(uri)) }
    }
    val events = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        val dir=trips.find { it.name==selected }
        if(uri!=null && dir!=null) scope.launch {
            busy=true
            try {
                val n=withContext(Dispatchers.IO) {
                    checkNotNull(context.contentResolver.openOutputStream(uri,"wt")).use { eventCsv(dir,it) }
                }
                notice="Сохранено событий • $n"
            } catch(e:Exception) { notice="Не удалось сохранить события" }
            finally { busy=false }
        }
    }
    val export=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { target ->
        val file=trips.find { it.name==selected }
        if(file!=null && target!=null) scope.launch {
            busy=true
            notice="Подготовка ZIP…"
            notice=try {
                withContext(Dispatchers.IO) {
                    checkNotNull(context.contentResolver.openOutputStream(target,"wt")).use { TripFiles.zip(file,it) }
                }
                "Архив сохранён"
            } catch(e:Exception) { "Не удалось сохранить: ${e.message}. Исходные данные остались на телефоне." }
            busy=false
        }
    }
    if(message.isNotEmpty()) Text(message)
    Text("История поездок ELM327 • ${trips.size}",style=MaterialTheme.typography.titleMedium)
    if (!loaded) Text("Ищу поездки…")
    else if (trips.isEmpty()) Text("В папке поездок нет записей. Сессии CSV перечислены отдельно ниже.")
    Button(enabled=!busy,onClick={pickTrip.launch(arrayOf("*/*"))}) { Text("Восстановить поездку из ZIP") }
    TextButton(enabled=!busy,onClick={focus="";revision++}) { Text("Обновить список и найти копии") }
    for (archive in backups) {
        TextButton(enabled=!busy,onClick={restore(archive.name) { archive.inputStream() }}) {
            Text("Восстановить копию • "+archive.name)
        }
    }
    if(notice.isNotEmpty()) Text(notice)
    if(trips.isNotEmpty()) {
        val ordered = trips.sortedByDescending { it.name==focus }
        if(trips.size>1) TextButton(onClick={more=!more}) { Text(if(more) "Свернуть список" else "Все поездки (${trips.size})") }
        if (more) for (entry in trips) {
            val stamp = entry.name.removePrefix("trip_").toLongOrNull() ?: continue
            val dateLabel=java.text.SimpleDateFormat("dd.MM.yyyy HH:mm:ss",java.util.Locale.getDefault()).format(java.util.Date(stamp))
            TextButton(onClick={focus=entry.name;more=false}) { Text("Открыть • $dateLabel") }
        }
        for (dir in ordered.take(1)) {
            val date=dir.name.removePrefix("trip_").toLongOrNull() ?: continue
            val label=java.text.SimpleDateFormat("dd.MM.yyyy HH:mm",java.util.Locale.getDefault()).format(java.util.Date(date))
            HorizontalDivider()
            Text("Поездка • $label",style=MaterialTheme.typography.titleSmall)
            var interrupted by remember(dir) { mutableStateOf(File(dir,"recording").exists()) }
            if(interrupted) {
                Text("Запись прервалась. Можно сохранить уцелевшие замеры.")
                Button(enabled=!busy,onClick={
                    busy=true
                    scope.launch {
                        try {
                            notice=withContext(Dispatchers.IO) {
                                val archive=TripRestore.recover(dir,context.cacheDir)
                                check(File(dir,"recording").delete())
                                "Архив восстановлен"+backupTrip(context,archive)
                            }
                            interrupted=false
                        } catch(e:Exception) { notice="Не удалось собрать архив. Исходные данные сохранены." }
                        finally { busy=false }
                    }
                }) { Text("Завершить прерванную запись") }
            }
            var summary by remember(dir) { mutableStateOf("Читаю данные…") }
            LaunchedEffect(dir) {
                summary=withContext(Dispatchers.IO) { runCatching { listOf(TripArchive.overview(dir),conditionReport(dir),
                        exchangeStats(File(dir,"elm.tsv")),
                        File(dir,"report.txt").useLines { rows -> rows.filter { it.contains("TCM TFT?") || it.contains("TCM GEAR?") || it.contains("PCM TFT?") || it.contains("PCM GEAR?") || it.contains("Расход на участках") }.take(8).joinToString("\n") }
                    ).filter { it.isNotBlank() }.joinToString("\n") }.getOrDefault("Нет сводки") }
            }
            Text(summary,style=MaterialTheme.typography.bodySmall)
            key(dir) {
                IncidentExport25(dir)
                var details25 by remember{mutableStateOf("")}
                LaunchedEffect(dir){details25=withContext(Dispatchers.IO){runCatching{
                    val r=TripReview.read(dir)
                    r.health27.report()+"\n"+r.windows25()+"\n"+r.dynamics25.report()
                }.getOrDefault("Нет измерений")}}
                Text(details25)
                ReplayControls(dir,summary)
                CompareTrips(dir,trips)
            }
            if (summary.contains("MIL или рост числа кодов")) {
                TextButton(enabled=!busy,onClick={
                    selected=dir.name
                    events.launch("Mazda-events-$date.csv")
                }) { Text("Сохранить CSV • 60 с до и 30 с после события") }
            }
            var show by remember(dir) { mutableStateOf(false) }
            TextButton(onClick={show=!show}) { Text(if(show) "Скрыть графики" else "Графики поездки") }
            if(show){ Charts25(dir,null);TripPlots(dir) }
            Button(enabled=!busy,modifier=Modifier.fillMaxWidth(),onClick={
                scope.launch {
                    busy=true
                    notice="Проверка ZIP…"
                    try {
                        val archive=withContext(Dispatchers.IO) { TripArchive.prepare(dir,context.cacheDir) }
                        shareTrip(context,archive)
                        notice="Если ChatGPT нет в списке, сохраните ZIP и прикрепите его в чате."
                    } catch (e:CancellationException) { throw e }
                    catch (e:Exception) { notice="Не удалось открыть меню отправки. Попробуйте «Сохранить ZIP»." }
                    finally { busy=false }
                }
            }) { Text("Поделиться диагностикой") }
            OutlinedButton(enabled=!busy,modifier=Modifier.fillMaxWidth(),onClick={
                selected=dir.name
                export.launch("Mazda-${dir.name}.zip")
            }) { Text("Сохранить ZIP") }
        }
    }
    RoadTools()
    Calibration()
    Text("Журнал ТО и история сбросов находятся во вкладке «Сервис».")
    AssistantActions()
}

class TripFileProvider : androidx.core.content.FileProvider()

private fun shareTrip(context:android.content.Context,archive:File) {
    val uri=androidx.core.content.FileProvider.getUriForFile(context,context.packageName+".tripfiles",archive)
    val send=android.content.Intent(android.content.Intent.ACTION_SEND).apply {
        type="application/zip"
        putExtra(android.content.Intent.EXTRA_STREAM,uri)
        clipData=android.content.ClipData.newRawUri("Mazda 3 BL",uri)
        addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(android.content.Intent.createChooser(send,"Поделиться диагностикой"))
}

@Composable
private fun AssistantActions() {
    val context=LocalContext.current
    var notice by remember { mutableStateOf("") }
    Text("Помощник",style=MaterialTheme.typography.titleMedium)
    Text("Архив содержит время поездки, показания и ответы ЭБУ. Вы сами выбираете, куда его отправить.",style=MaterialTheme.typography.bodySmall)
    Row(Modifier.fillMaxWidth()) {
        TextButton(modifier=Modifier.weight(1f),onClick={
            val intent=context.packageManager.getLaunchIntentForPackage("com.openai.chatgpt")
                ?: android.content.Intent(android.content.Intent.ACTION_VIEW,android.net.Uri.parse("https://chatgpt.com/"))
            try { context.startActivity(intent) }
            catch (_:Exception) { notice="Откройте ChatGPT вручную." }
        }) { Text("Открыть ChatGPT") }
        TextButton(modifier=Modifier.weight(1f),onClick={
            val prompt="Проанализируй архив поездки Mazda 3 BL 2010, Z6 1.6, АКПП FN4A-EL, 205/55 R16. Сопоставь report.txt, samples.csv и elm.tsv по времени. Проверь связь и пропуски ELM327, ошибки блоков, прогрев, питание, топливные коррекции, расход и доступность данных АКПП. Отдели измерения от оценок, приведи примеры с отметками времени и предложи следующие проверки."
            val clipboard=context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Анализ поездки",prompt))
            notice="Запрос скопирован. Вставьте его в чат и приложите ZIP."
        }) { Text("Скопировать запрос") }
    }
    if(notice.isNotEmpty()) Text(notice,style=MaterialTheme.typography.bodySmall)
}


private val plotLabels = linkedMapOf("shaftGap24" to "A4 • обороты минус расчёт при блокировке, об/мин","throttle" to "Дроссель, %","gearEstimate" to "Передача ≈ (A4, −1 = R)", "motionGear" to "Передача ≈ (расчёт)", "load" to "Нагрузка, %", "maf" to "Воздух, г/с", "cycleMs" to "Цикл опроса, мс","ecuVoltage" to "ЭБУ, В","adapterVoltage" to "Адаптер ELM, В","coolant" to "ОЖ, °C",
    "rpm" to "Обороты, об/мин", "speed" to "Скорость, км/ч", "stft" to "Коррекция STFT, %", "ltft" to "Коррекция LTFT, %", "iat" to "Впуск, °C",
    "fuelRate" to "Расход ЭБУ, л/ч", "estimatedLph" to "Расчёт по MAF, л/ч")

@Composable
private fun TripPlots(dir:File) {
    var data by remember(dir) { mutableStateOf<Map<String,List<Pair<Long,Double>>>?>(null) }
    LaunchedEffect(dir) {
        data=withContext(Dispatchers.IO) {
            runCatching {
                val series=mutableMapOf<String,Plot23>()
                File(dir,"samples.csv").forEachLine { row ->
                    val f=row.split(',',limit=4)
                    if(f.size==4 && f[2] in plotLabels) {
                        val t=f[1].toLongOrNull() ?: return@forEachLine
                        val v=f[3].toDoubleOrNull()?.takeIf { it.isFinite() } ?: return@forEachLine
                        series.getOrPut(f[2]) { Plot23() }.add(t,v)
                    }
                }
                series.mapValues { (_,points) -> points.finish() }
            }.getOrElse { emptyMap() }
        }
    }
    val plots=data
    if(plots==null) { Text("Загрузка…"); return }
    val end=plots.values.maxOfOrNull { it.lastOrNull()?.first ?: 0L }?.coerceAtLeast(1L) ?: 1L
    var zoom by remember(dir){mutableIntStateOf(1)}
    var shift by remember(dir){mutableFloatStateOf(0f)}
    val span=(end/zoom).coerceAtLeast(1L)
    val left=((end-span)*shift.toDouble()).toLong()
    Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
        TextButton(enabled=zoom>1,onClick={zoom/=2}){Text("−")}
        Text("×$zoom")
        TextButton(enabled=zoom<16 && end>zoom,onClick={zoom*=2}){Text("+")}
        TextButton(onClick={zoom=1;shift=0f}){Text("Вся поездка")}
    }
    if(zoom>1){
        Text("Интервал %.1f–%.1f с".format(left/1000.0,(left+span)/1000.0))
        Slider(value=shift,onValueChange={shift=it})
    }
    for((key,title) in plotLabels) {
        val points=plots[key].orEmpty().filter{it.first in left..left+span}
        if(points.isEmpty()) continue
        val low=points.minOf { it.second }
        val high=points.maxOf { it.second }
        val ink=if(key=="coolant") MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary
        Text("$title • мин. %.2f   макс. %.2f".format(low,high))
        androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(104.dp)) {
            var prev:androidx.compose.ui.geometry.Offset?=null
            var time=0L
            for((t,v) in points) {
                val p=androidx.compose.ui.geometry.Offset(size.width*(t-left)/span,
                    size.height*(0.5-0.9*(v-(low+high)/2)/(high-low).coerceAtLeast(0.1)).toFloat())
                if(t-time in 1L..(if(key=="rpm" || key=="speed" || key=="motionGear" || key=="gearEstimate") 2000L else 15000L)) prev?.let { drawLine(ink,it,p,2.dp.toPx()) }
                drawCircle(ink,1.3.dp.toPx(),p)
                prev=p
                time=t
            }
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
            for(i in 0..4) Text("%.1f".format((left+span*i/4)/1000.0)+" с",style=MaterialTheme.typography.labelSmall)
        }
    }
}

