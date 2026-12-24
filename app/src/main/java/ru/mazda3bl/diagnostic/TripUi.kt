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
                if(state.ready) Text("Запись активна. Экран можно заблокировать.")
                else Text("Дождитесь статуса «Запись идёт» до начала движения.")
                Button(modifier=Modifier.fillMaxWidth(),enabled=!finishing,onClick={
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
    if(trips.isNotEmpty()) {
        Text("Поездки с ELM327",style=MaterialTheme.typography.titleMedium)
        for (dir in trips.take(if(more) trips.size else 1)) {
            val date=dir.name.removePrefix("trip_").toLongOrNull() ?: continue
            val label=java.text.SimpleDateFormat("dd.MM HH:mm",java.util.Locale.getDefault()).format(java.util.Date(date))
            OutlinedButton(enabled=!busy,modifier=Modifier.fillMaxWidth(),onClick={
                selected=dir.name
                export.launch("Mazda-${dir.name}.zip")
            }) { Text("Сохранить ZIP • $label") }
        }
        if(trips.size>1) TextButton(onClick={more=!more}) { Text(if(more) "Свернуть" else "Предыдущие поездки") }
        if(notice.isNotEmpty()) Text(notice)
    }
}
