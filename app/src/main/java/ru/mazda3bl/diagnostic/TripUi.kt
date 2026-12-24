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
    var finishing by remember { mutableStateOf(TripService.finishing) }
    Surface(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize().safeDrawingPadding().padding(12.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            item {
                Text("Mazda 3 BL  •  Запись поездки",style=MaterialTheme.typography.titleLarge)
                Text(state.message, color=if(state.ready) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary)
                Text("Циклов с данными: ${state.count}  •  ${state.elapsed/60000} мин")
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
    val trips=remember(message) { TripFiles.list(root) }
    var selected by rememberSaveable { mutableStateOf("") }
    var notice by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf(false) }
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
    AssistantActions()
    if(trips.isNotEmpty()) {
        Text("Поездки с ELM327",style=MaterialTheme.typography.titleMedium)
        for (dir in trips.take(if(more) trips.size else 1)) {
            val date=dir.name.removePrefix("trip_").toLongOrNull() ?: continue
            val label=java.text.SimpleDateFormat("dd.MM HH:mm",java.util.Locale.getDefault()).format(java.util.Date(date))
            HorizontalDivider()
            Text("Поездка • $label",style=MaterialTheme.typography.titleSmall)
            var summary by remember(dir) { mutableStateOf("Читаю данные…") }
            LaunchedEffect(dir) {
                summary=withContext(Dispatchers.IO) { runCatching { TripArchive.overview(dir) }.getOrDefault("Нет сводки") }
            }
            Text(summary,style=MaterialTheme.typography.bodySmall)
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
        if(trips.size>1) TextButton(onClick={more=!more}) { Text(if(more) "Свернуть" else "Предыдущие поездки") }
        if(notice.isNotEmpty()) Text(notice)
    }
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
