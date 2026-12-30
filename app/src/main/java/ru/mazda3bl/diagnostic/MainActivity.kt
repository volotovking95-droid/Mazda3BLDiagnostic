package ru.mazda3bl.diagnostic

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.cos
import kotlin.math.sin
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException
import java.util.UUID

private val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")

class MainActivity : ComponentActivity() {
    private val requestBluetoothPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val manager = getSystemService(BLUETOOTH_SERVICE) as BluetoothManager
        val adapter = manager.adapter

        setContent {
            val prefs = remember { getSharedPreferences("diagnostic_settings", MODE_PRIVATE) }
            Backup24()
            var nightMode by remember { mutableStateOf(prefs.getBoolean("night", true)) }
            LaunchedEffect(nightMode) { prefs.edit().putBoolean("night", nightMode).apply() }
            MaterialTheme(colorScheme = if (nightMode) darkColorScheme() else lightColorScheme()) {
                DiagnosticScreen(
                    adapter = adapter,
                    nightMode = nightMode,
                    onToggleNightMode = { nightMode = !nightMode },
                    hasPermission = {
                        android.os.Build.VERSION.SDK_INT < 31 ||
                            ContextCompat.checkSelfPermission(
                                this, Manifest.permission.BLUETOOTH_CONNECT
                            ) == PackageManager.PERMISSION_GRANTED
                    },
                    requestPermission = {
                        if (android.os.Build.VERSION.SDK_INT >= 31) {
                            requestBluetoothPermission.launch(Manifest.permission.BLUETOOTH_CONNECT)
                        }
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DiagnosticScreen(
    adapter: BluetoothAdapter?,
    nightMode: Boolean,
    onToggleNightMode: () -> Unit,
    hasPermission: () -> Boolean,
    requestPermission: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    val sessionStore = remember { SessionStore(java.io.File(context.filesDir, "sessions")) }
    var sessionFiles by remember { mutableStateOf(sessionStore.list()) }
    var activeSession by remember { mutableStateOf<java.io.File?>(null) }
    var sessionPaused by remember { mutableStateOf(false) }
    var viewedSession by remember { mutableStateOf<java.io.File?>(null) }
    var viewedStats by remember { mutableStateOf<Map<String, SampleStats>>(emptyMap()) }
    var comparisonSession by remember { mutableStateOf<java.io.File?>(null) }
    var comparisonStats by remember { mutableStateOf<Map<String, SampleStats>>(emptyMap()) }
    LaunchedEffect(comparisonSession) {
        comparisonStats = emptyMap()
        val file = comparisonSession ?: return@LaunchedEffect
        try { comparisonStats = withContext(Dispatchers.IO) { sessionStore.summarize(file) } }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { comparisonSession = null }
    }
    var viewedDuration by remember { mutableStateOf<Long?>(null) }
    var chartParameter by remember { mutableStateOf<String?>(null) }
    var chartPoints by remember { mutableStateOf<List<Pair<Long, Double>>>(emptyList()) }
    var comparisonPoints by remember { mutableStateOf<List<Pair<Long, Double>>>(emptyList()) }
    LaunchedEffect(comparisonSession, chartParameter) {
        comparisonPoints = emptyList()
        val file = comparisonSession ?: return@LaunchedEffect
        val parameter = chartParameter ?: return@LaunchedEffect
        try { comparisonPoints = withContext(Dispatchers.IO) { sessionStore.series(file, parameter) } }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { comparisonPoints = emptyList() }
    }
    LaunchedEffect(viewedSession, chartParameter) {
        chartPoints = emptyList()
        val file = viewedSession ?: return@LaunchedEffect
        val parameter = chartParameter ?: return@LaunchedEffect
        try { chartPoints = withContext(Dispatchers.IO) { sessionStore.series(file, parameter) } }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { /* statistics remain available */ }
    }
    var sessionError by remember { mutableStateOf("") }
    var exportSource by remember { mutableStateOf<java.io.File?>(null) }
    var exportMessage by remember { mutableStateOf("") }
    var deleteCandidate by remember { mutableStateOf<java.io.File?>(null) }
    val sessionPrefs = remember { context.getSharedPreferences("session_names", android.content.Context.MODE_PRIVATE) }
    var sessionNames by remember { mutableStateOf(sessionPrefs.all.mapNotNull { (k, v) -> (v as? String)?.let { k to it } }.toMap()) }
    var renameCandidate by remember { mutableStateOf<java.io.File?>(null) }
    var renameText by remember { mutableStateOf("") }
    renameCandidate?.let { file ->
        AlertDialog(onDismissRequest = { renameCandidate = null }, title = { Text("Название сессии") }, text = {
            OutlinedTextField(value = renameText, onValueChange = { renameText = it.take(80) }, singleLine = true, label = { Text("Название") })
        }, confirmButton = { TextButton(enabled = renameText.isNotBlank(), onClick = {
            val name = renameText.trim()
            sessionPrefs.edit().putString(file.name, name).apply()
            sessionNames = sessionNames + (file.name to name)
            renameCandidate = null
        }) { Text("Сохранить") } }, dismissButton = { TextButton(onClick = { renameCandidate = null }) { Text("Отмена") } })
    }
    val exportLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        val source = exportSource
        if (uri != null && source != null) {
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        val output = context.contentResolver.openOutputStream(uri) ?: throw IOException("Не удалось открыть файл")
                        output.use { out -> source.inputStream().use { input -> input.copyTo(out) } }
                    }
                    exportMessage = "CSV сохранён"
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { sessionError = "Ошибка экспорта: ${e.message}" }
                finally { exportSource = null }
            }
        } else exportSource = null
    }
    deleteCandidate?.let { file ->
        AlertDialog(onDismissRequest = { deleteCandidate = null }, title = { Text("Удалить сессию?") }, text = { Text("Запись будет удалена без возможности восстановления.") }, confirmButton = {
            TextButton(onClick = {
                if (file != activeSession && file != exportSource) {
                    if (file.delete()) {
                        sessionPrefs.edit().remove(file.name).apply()
                        sessionNames = sessionNames - file.name
                        if (viewedSession == file) { viewedSession = null; viewedStats = emptyMap(); comparisonSession = null }
                        if (comparisonSession == file) comparisonSession = null
                        sessionFiles = sessionStore.list()
                    } else sessionError = "Не удалось удалить запись"
                }
                deleteCandidate = null
            }) { Text("Удалить") }
        }, dismissButton = { TextButton(onClick = { deleteCandidate = null }) { Text("Отмена") } })
    }
    suspend fun saveSessionSample(demo: Boolean, values: Map<String, Double>) {
        val file = activeSession ?: return
        if (sessionPaused || file.name.startsWith("demo_") != demo) return
        try { withContext(Dispatchers.IO) { sessionStore.append(file, System.currentTimeMillis(), values) } }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { sessionError = "Ошибка записи: ${e.message}"; sessionPaused = true }
    }
    // ELM327 is a single-command/response channel: serialize all requests so
    // polling and manual diagnostics cannot consume each other's responses.
    val commandMutex = remember { Mutex() }
    val pollMutex = remember { Mutex() }
    var devices by remember { mutableStateOf<List<BluetoothDevice>>(emptyList()) }
    var selected by remember { mutableStateOf<BluetoothDevice?>(null) }
    var expanded by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Не подключено") }
    var log by remember { mutableStateOf("Готов к подключению. Выбери ранее сопряжённый ELM327.") }
    var connected by remember { mutableStateOf(false) }
    var connecting by remember { mutableStateOf(false) }
    var reconnectEnabled by remember { mutableStateOf(false) }
    var reconnectJob by remember { mutableStateOf<Job?>(null) }
    var exchangeLog by remember { mutableStateOf<List<String>>(emptyList()) }
    val timing25=remember{Timing25()}
    var profile25 by remember{mutableStateOf<String?>(null)}
    val rawHistory = remember { ExchangeHistory() }
    var checkReport by remember { mutableStateOf("") }
    var checkProgress by remember { mutableStateOf("") }
    var savedNotice by remember { mutableStateOf("") }
    var pendingText by remember { mutableStateOf<String?>(null) }
    val textSaver = androidx.activity.compose.rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        val snapshot = pendingText
        pendingText = null
        if (uri != null && snapshot != null) scope.launch {
            savedNotice = try {
                withContext(Dispatchers.IO) {
                    checkNotNull(context.contentResolver.openOutputStream(uri,"wt")).bufferedWriter(Charsets.UTF_8).use { it.write(snapshot) }
                }
                "Файл сохранён"
            } catch (e: Exception) { "Не удалось записать файл: ${e.message}" }
        }
    }
    var requestCount by remember { mutableStateOf(0L) }
    var transportFailures by remember { mutableStateOf(0L) }
    var noDataCount by remember { mutableStateOf(0L) }
    var lastLatencyMs by remember { mutableStateOf(0L) }
    var averageLatencyMs by remember { mutableStateOf(0.0) }
    var completedRequests by remember { mutableStateOf(0L) }
    var rpm by remember { mutableStateOf("--") }
    var speed by remember { mutableStateOf("--") }
    var confirmedIdle by remember { mutableStateOf(false) }
    var currentGear by remember { mutableStateOf<String?>(null) }
    var coolant by remember { mutableStateOf("--") }
    var voltage by remember { mutableStateOf("--") }
    var fuelLevel by remember { mutableStateOf<Double?>(null) }
    var odometer by remember { mutableStateOf<Double?>(null) }
    var readings by remember { mutableStateOf<Map<String, Double>>(emptyMap()) }
    var sampleStats by remember { mutableStateOf<Map<String, SampleStats>>(emptyMap()) }
    var pidSupport by remember { mutableStateOf("Не проверено") }
    var supportedPids by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var ecuResponses by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var discoveryStatus by remember { mutableStateOf("Поиск ещё не запускался") }
    var discovering by remember { mutableStateOf(false) }
    var readingCodes by remember { mutableStateOf(false) }
    var addressedResponses by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var storedDtcs by remember { mutableStateOf<List<String>>(emptyList()) }
    var pendingDtcs by remember { mutableStateOf<List<String>>(emptyList()) }
    var permanentDtcs by remember { mutableStateOf<List<String>>(emptyList()) }
    var freezeFrame by remember { mutableStateOf("Стоп-кадр не считан") }
    var dtcMessage by remember { mutableStateOf("Ошибки ещё не считаны.") }
    var showClearDtcDialog by remember { mutableStateOf(false) }
    var socket by remember { mutableStateOf<BluetoothSocket?>(null) }
    var liveJob by remember { mutableStateOf<Job?>(null) }
    var selectedTab by remember { mutableIntStateOf(0) }
    var symptom28 by remember { mutableStateOf(symptoms28.keys.first()) }
    val settings = remember { context.getSharedPreferences("diagnostic_settings", android.content.Context.MODE_PRIVATE) }
    var retryAllowed by remember { mutableStateOf(settings.getBoolean("retryAllowed",false)) }
    var retries by remember { mutableIntStateOf(0) }
    var tank by remember { mutableStateOf(MazdaBL.capacity(settings.getString("tankLiters", null)).toString()) }
    fun saveTank(text: String) {
        tank = text
        settings.edit().putString("tankLiters", MazdaBL.capacity(text).toString()).apply()
    }
    var drive by remember { mutableStateOf(DriveLog()) }
    var simulator by remember { mutableStateOf(DriveLog()) }
    var demoSelector by remember { mutableStateOf("D") }
    var demoMenu by remember { mutableStateOf(false) }
    var autoGear by remember { mutableStateOf("D1") }
    val autoLink=remember { AutoLink23() }
    var linkNote by remember { mutableStateOf("") }
    var adapterCheck by remember { mutableStateOf("") }
    var eco24 by remember { mutableStateOf(settings.getBoolean("eco24",false)) }
    var ambient24 by remember { mutableStateOf(settings.getBoolean("ambient24",false)) }
    var aux24 by remember { mutableStateOf(settings.getString("aux24","maf") ?: "maf") }
    val extra24=remember { linkedMapOf("maf" to "ДМРВ, г/с","ltft" to "LTFT, %","stft" to "STFT, %","throttle" to "Дроссель, %","load" to "Нагрузка, %","ecuVoltage" to "ЭБУ, В","none" to "Скрыть") }
    var monitors24 by remember { mutableStateOf("") }
    var readiness by remember { mutableStateOf("") }
    var showRange by remember { mutableStateOf(settings.getBoolean("showRange",true)) }
    var showAtf by remember { mutableStateOf(settings.getBoolean("showAtf",true)) }
    var ids34 by remember { mutableStateOf<Map<String,String>>(emptyMap()) }
    var before37 by remember { mutableStateOf(settings.getStringSet("before37",emptySet()).orEmpty().mapNotNull{row->
        row.substringAfterLast('=').toIntOrNull()?.let{row.substringBeforeLast('=') to it}
    }.toMap()) }
    var beforeDate38 by remember { mutableStateOf(settings.getString("beforeDate38",null) ?: "дата неизвестна") }
    var beforeAdapter38 by remember { mutableStateOf(settings.getString("beforeAdapter38",null)) }
    var checkDate38 by remember { mutableStateOf("") }
    var checked37 by remember { mutableStateOf<Map<String,String>>(emptyMap()) }
    val notes34 = remember(socket) { androidx.compose.runtime.mutableStateMapOf<String,String>() }
    var moduleResults by remember { mutableStateOf<Map<String,String>>(emptyMap()) }
    var rateTime by remember { mutableLongStateOf(-10000L) }
    var mafTime by remember { mutableLongStateOf(-10000L) }
    val brightnessKey=if(nightMode) "brightnessNight" else "brightnessDay"
    var dashboardBrightness by remember(nightMode) { mutableFloatStateOf(settings.getFloat(brightnessKey,if(nightMode) settings.getFloat("brightness",0.60f) else 1f).coerceIn(0.35f,1f)) }
    var warningTemp by remember { mutableFloatStateOf(settings.getFloat("warningTemp",110f).coerceIn(100f,120f)) }
    var warningVoltage by remember { mutableFloatStateOf(settings.getFloat("warningVoltage",12f).coerceIn(11f,13f)) }
    var warningSound by remember { mutableStateOf(settings.getBoolean("warningSound",false)) }
    var mil by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(brightnessKey,dashboardBrightness,warningTemp,warningVoltage,warningSound) {
        settings.edit().putFloat(brightnessKey,dashboardBrightness).putFloat("warningTemp",warningTemp)
            .putFloat("warningVoltage",warningVoltage).putBoolean("warningSound",warningSound).apply()
    }
    var demoMode by remember { mutableStateOf(false) }
    var demoScenario by remember { mutableStateOf(0) }
    var manualDemo by remember { mutableStateOf(false) }
    var demoFuel by remember { mutableFloatStateOf(settings.getFloat("demoFuel",68f)) }
    var demoRpm by remember { mutableStateOf(850.0) }
    var demoSpeed by remember { mutableStateOf(0.0) }
    LaunchedEffect(showRange,showAtf,demoFuel) {
        settings.edit().putBoolean("showRange",showRange).putBoolean("showAtf",showAtf)
            .putFloat("demoFuel",demoFuel).apply()
    }
    LaunchedEffect(demoMode) { demoMenu = false }
    var motionGear by remember { mutableStateOf(MotionGear()) }
    var optionalRetry by remember { mutableStateOf(OptionalPidRetry()) }
    var loopAt by remember { mutableLongStateOf(-10000L) }
    var a4Misses by remember { mutableIntStateOf(0) }
    var a4Gear by remember { mutableStateOf<String?>(null) }
    var a4Stamp by remember { mutableLongStateOf(0L) }
    var pollCycle by remember { mutableIntStateOf(0) }
    var pollDurationMs by remember { mutableLongStateOf(0L) }
    var lastSuccessfulPollAt by remember { mutableLongStateOf(0L) }
    var successfulPolls by remember { mutableIntStateOf(0) }
    var failedPolls by remember { mutableIntStateOf(0) }
    var consecutiveFailures by remember { mutableIntStateOf(0) }
    var lastPollError by remember { mutableStateOf("Ожидание подключения") }

    fun loadPaired() {
        if (!hasPermission()) { requestPermission(); return }
        try {
            devices = adapter?.bondedDevices?.sortedBy { it.name ?: it.address }?.toList() ?: emptyList()
            selected = devices.firstOrNull { it.address==settings.getString("device24",null) } ?: devices.firstOrNull { (it.name ?: "").contains("OBD", true) || (it.name ?: "").contains("ELM", true) || it.name.orEmpty().contains("vLinker",true) }
                ?: devices.firstOrNull()
            log = if (devices.isEmpty()) "Нет сопряжённых устройств. Сначала выполни сопряжение в настройках Bluetooth Android." else
                "Найдено сопряжённых устройств: ${devices.size}."
        } catch (e: SecurityException) {
            log = "Нет разрешения Bluetooth. Нажми «Обновить список» и выдай разрешение."
        }
    }

    suspend fun command(cmd: String): String = commandMutex.withLock {
        val started = android.os.SystemClock.elapsedRealtime()
        requestCount++
        val response = try { withContext(Dispatchers.IO) {
            val s = socket ?: throw IOException("Нет Bluetooth-соединения")
            guardExchange38(10000L, { s.close() }) {
                val out = s.outputStream
                val input = s.inputStream
                out.write((cmd + "\r").toByteArray(Charsets.US_ASCII))
                out.flush()
                readElmFrame(input,if(cmd=="ATZ" || cmd=="0100") 8000L else 2500L){android.os.SystemClock.elapsedRealtime()}
            }
        }
        } catch (e: CancellationException) {
            requestCount--
            throw e
        } catch (e: Exception) {
            timing25.add(cmd,android.os.SystemClock.elapsedRealtime()-started,false)
            transportFailures++
            exchangeLog = (exchangeLog + "$cmd → ОШИБКА: ${e.message}").takeLast(40)
            rawHistory.add(System.currentTimeMillis(),cmd,android.os.SystemClock.elapsedRealtime()-started,"Ошибка: ${e.message}")
            throw e
        }
        lastLatencyMs = android.os.SystemClock.elapsedRealtime() - started
        timing25.add(cmd,lastLatencyMs,if(cmd.startsWith("01") && cmd.length==4) decodeHexResponse(response,"41",cmd.drop(2)).isNotEmpty() else response.contains("V",true))
        completedRequests++
        averageLatencyMs += (lastLatencyMs - averageLatencyMs) / completedRequests
                if (response.contains("NO DATA", true) || response.isBlank()) noDataCount++
        exchangeLog = (exchangeLog + "$cmd [${lastLatencyMs} мс] → ${response.take(240)}").takeLast(40)
        rawHistory.add(System.currentTimeMillis(),cmd,lastLatencyMs,response)
        response
    }

    suspend fun readPid(pid: String): List<Int> {
        // Always probe core PCM PIDs even when another ECU supplied the support bitmap.
        if (pid !in setOf("01", "0C", "0D", "05") && supportedPids.isNotEmpty() && pid.toInt(16) !in supportedPids) return emptyList()
        val response = command("01$pid")
        return decodeHexResponse(response, "41", pid)
    }

    // Приоритетный быстрый опрос: основные стрелки читаются в каждом цикле.
    // Дополнительные PID опрашиваются по очереди, чтобы не перегружать ELM327.
    suspend fun pollOnce() = pollMutex.withLock {
        if (!connected) return@withLock
        if (discovering || readingCodes) { delay(80); return@withLock }
        val pollSocket = socket
        val cycleStartedAt = android.os.SystemClock.elapsedRealtime()
        var coreResponses = 0
        try {
            val r = readPid("0C")
            rpm = if (r.size >= 2) { coreResponses++; (((r[0] * 256) + r[1]) / 4.0).toString() } else "--"
            val s = readPid("0D")
            if (s.firstOrNull() != 0) confirmedIdle = false
            speed = if (s.isNotEmpty()) { coreResponses++; s[0].toString() } else "--"
            val t = readPid("05")
            coolant = if (t.isNotEmpty()) { coreResponses++; "${t[0] - 40} °C" } else "--"
            if (0xA4 in supportedPids && canProbeA4(a4Misses,a4Stamp,cycleStartedAt) && pollCycle%4==0) {
                val bytes=decodeHexResponse(command("01A4"),"41","A4")
                a4Misses=if(bytes.size<4) a4Misses+1 else 0
                a4Gear=blGear(bytes,s.firstOrNull())
                a4Stamp=cycleStartedAt
            }
            if ((s.firstOrNull() ?: 0)==0 || (rpm.toDoubleOrNull() ?: 0.0)<=0.0 || cycleStartedAt-a4Stamp>2200) a4Gear=null
            val inferred=motionGear.update(rpm.toDoubleOrNull(),speed.toDoubleOrNull(),cycleStartedAt)
            currentGear=a4Gear ?: inferred

            pollCycle = (pollCycle + 1) % 80
            val values = readings.toMutableMap()
            val fresh = mutableMapOf<String, Double>()
            rpm.toDoubleOrNull()?.let { fresh["rpm"] = it }
            speed.toDoubleOrNull()?.let { fresh["speed"] = it }
            coolant.removeSuffix(" °C").toDoubleOrNull()?.let { fresh["coolant"] = it }
            values.remove("speed")
            speed.toDoubleOrNull()?.let { values["speed"] = it }
            values.remove("rpm")
            values.remove("coolant")
            rpm.toDoubleOrNull()?.let { values["rpm"] = it }
            coolant.removeSuffix(" °C").toDoubleOrNull()?.let { values["coolant"] = it }

            suspend fun add(pid: String, key: String, convert: (List<Int>) -> Double?) {
                values.remove(key)
                if(!optionalRetry.allowed(pid,cycleStartedAt)) return
                val decoded=convert(readPid(pid))
                optionalRetry.observe(pid,decoded!=null,cycleStartedAt)
                decoded?.let { values[key] = it; fresh[key] = it }
            }
            when (pollCycle % 8) {
                1 -> add("04", "load") { b -> b.firstOrNull()?.let { it * 100.0 / 255.0 } }
                2 -> add("0F", "iat") { b -> b.firstOrNull()?.let { (it - 40).toDouble() } }
                3 -> add("10", "maf") { b -> if (b.size >= 2) (b[0] * 256 + b[1]) / 100.0 else null }
                4 -> add("11", "throttle") { b -> b.firstOrNull()?.let { it * 100.0 / 255.0 } }
                5 -> add("0B", "map") { b -> b.firstOrNull()?.toDouble() }
                6 -> add("06", "stft") { b -> b.firstOrNull()?.let { (it - 128) * 100.0 / 128.0 } }
                7 -> add("07", "ltft") { b -> b.firstOrNull()?.let { (it - 128) * 100.0 / 128.0 } }
                0 -> add("0E", "timing") { b -> b.firstOrNull()?.let { it / 2.0 - 64.0 } }
            }
            when (pollCycle % 16) {
                1 -> add("5C", "oilTemp") { b -> b.firstOrNull()?.let { (it-40).toDouble() } }
                3 -> add("0A", "fuelPressure") { b -> b.firstOrNull()?.let { it*3.0 } }
                5 -> add("49", "acceleratorD") { b -> b.firstOrNull()?.let { it*100.0/255.0 } }
                7 -> add("1F", "engineRuntime") { b -> if(b.size>=2) (b[0]*256+b[1]).toDouble() else null }
                9 -> add("31", "distanceSinceClear") { b -> if(b.size>=2) (b[0]*256+b[1]).toDouble() else null }
                11 -> add("2E", "evapPurge") { b -> b.firstOrNull()?.let { it*100.0/255.0 } }
                13 -> add("33", "barometricPressure") { b -> b.firstOrNull()?.toDouble() }
                15 -> add("46", "ambientTemp") { b -> b.firstOrNull()?.let { (it-40).toDouble() } }
            }
            if(pollCycle%8==0 || loopAt<0 && pollCycle==1) add("03","fuelLoop"){it.firstOrNull()?.toDouble()}
            when (pollCycle % 40) {

                12 -> add("21","milDistance") { if (it.size >= 2) (it[0]*256+it[1]).toDouble() else null }
                32 -> add("30","warmUps") { it.firstOrNull()?.toDouble() }
            }
            if (pollCycle % 2 == 0) {
                add("5E", "fuelRate") { b -> if (b.size >= 2) (b[0]*256+b[1])*0.05 else null }
                if (values["fuelRate"] == null && pollCycle % 8 != 4) add("10", "maf") { b -> if (b.size >= 2) (b[0]*256+b[1])/100.0 else null }
            }
            // Keep slower requests out of the same ELM327 cycle.
            if (pollCycle % 10 == 2) {
                val statusBytes=readPid("01")
                readiness=readiness24(statusBytes)
                val monitor = statusBytes.takeIf { it.size >= 4 }?.firstOrNull()
                mil = monitor?.let { (it and 128) != 0 }
                values.remove("confirmedCount")
                monitor?.let {
                    val count = (it and 127).toDouble()
                    values["confirmedCount"] = count
                    fresh["confirmedCount"] = count
                }
            }
            if (pollCycle % 10 == 4) {
                val fuel = readPid("2F")
                fuelLevel = fuel.firstOrNull()?.let { it * 100.0 / 255.0 }
                values.remove("fuelLevel"); fuelLevel?.let { values["fuelLevel"]=it; fresh["fuelLevel"]=it }
            }
            if (pollCycle % 20 == 6) {
                val v = command("ATRV").replace("V", "").trim().toDoubleOrNull()
                voltage = v?.toString() ?: "--"
                values.remove("adapterVoltage")
                v?.let { values["adapterVoltage"] = it; fresh["adapterVoltage"] = it }
            }
            if (pollCycle % 20 == 10) {
                add("42", "ecuVoltage") { b -> if (b.size >= 2) (b[0] * 256 + b[1]) / 1000.0 else null }
            }
            if (pollCycle % 40 == 18) {
                val odo = readPid("A6")
                odometer = if (odo.size >= 4) {
                    ((odo[0].toLong() shl 24) or (odo[1].toLong() shl 16) or
                        (odo[2].toLong() shl 8) or odo[3].toLong()).toDouble() / 10.0
                } else null
            }
            if (coreResponses == 0 && consecutiveFailures >= 2) { values.clear(); fresh.clear(); mil = null }
            val sampleMs = android.os.SystemClock.elapsedRealtime()
            if (fresh["rpm"] == null || fresh["rpm"] == 0.0) {
                rateTime = -10000L
                mafTime = -10000L
                fresh.remove("fuelRate")
                fresh.remove("maf")
            }
            if ("fuelRate" in fresh) rateTime = sampleMs
            if ("maf" in fresh) mafTime = sampleMs
            if (sampleMs - rateTime > 5000) values.remove("fuelRate")
            if (sampleMs - mafTime > 5000) values.remove("maf")
            if ("fuelLoop" in fresh) loopAt=sampleMs
            if (sampleMs-loopAt>5000) values.remove("fuelLoop")
            val fallback = usableMaf(values["maf"],values["fuelLoop"]?.toInt())
            if (fallback == null) values.remove("fuelMaf") else values["fuelMaf"] = fallback
            drive = drive.sample(sampleMs, fresh["speed"], fresh["rpm"],
                values["fuelRate"]?.takeIf { sampleMs-rateTime <= 5000 },
                fallback)
            readings = values
            saveSessionSample(false, fresh)
            sampleStats = sampleStats.toMutableMap().apply {
                fresh.forEach { (key, value) -> recordSample(get(key), value)?.let { put(key, it) } }
            }
            pollDurationMs = android.os.SystemClock.elapsedRealtime() - cycleStartedAt
            autoLink.observe(pollDurationMs,coreResponses)?.let{linkNote=it}
            if (coreResponses > 0) {
                retries = 0
                lastSuccessfulPollAt = System.currentTimeMillis()
                successfulPolls++
                consecutiveFailures = 0
                status = "ЭБУ отвечает"
                lastPollError = if (coreResponses == 3) "Связь стабильна" else "Частичный ответ: $coreResponses из 3 основных PID"
            } else {
                failedPolls++
                consecutiveFailures++
                status = "Адаптер подключён, ЭБУ не отвечает"
                lastPollError = "Нет ответа на основные PID; проверь зажигание и журнал 010C/010D/0105"
                if (consecutiveFailures >= 3) {
                    currentGear = null; fuelLevel = null; odometer = null; mil = null; readings = emptyMap()
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (socket !== pollSocket) return@withLock
            rpm = "--"; speed = "--"; coolant = "--"; voltage = "--"
            currentGear = null; fuelLevel = null; odometer = null; mil = null; readings = emptyMap()
            consecutiveFailures++
            autoLink.observe(android.os.SystemClock.elapsedRealtime()-cycleStartedAt,0)?.let{linkNote=it}
            status = "Ошибка обмена с ЭБУ"
            if ((e is IOException || consecutiveFailures >= 3) && socket === pollSocket) {
                connected = false
                try { socket?.close() } catch (_: Exception) {}
                socket = null
            }
            pollDurationMs = android.os.SystemClock.elapsedRealtime() - cycleStartedAt
            failedPolls++
            lastPollError = e.message ?: "Неизвестная ошибка"
            log = "Ошибка чтения данных: $lastPollError"
        }
    }

    suspend fun discoverObdResponders() {
        if (!connected || discovering || readingCodes || connecting) return
        discovering = true
        discoveryStatus = "Опрос функционального OBD-II запроса 0100…"
        try {
            pollMutex.withLock { check(connected) }
            command("ATH1")
            val raw = command("0100")
            val supported = linkedSetOf<Int>()
            var pageBase = 0x00
            var pageRaw = raw
            for (pageIndex in 0 until 8) {
                if (pageIndex > 0) pageRaw = command("01" + pageBase.toString(16).padStart(2, '0'))
                val pageSupported = decodeSupportedPids(pageRaw, pageBase)
                supported.addAll(pageSupported)
                if (pageSupported.contains(pageBase + 0x20) && pageBase < 0xE0) pageBase += 0x20 else break
            }
            supportedPids = supported
            command("ATH0")
            val compact = raw.uppercase().replace(Regex("[^0-9A-F]"), "")
            val found = linkedSetOf<String>()
            raw.lineSequence().forEach { line ->
                val frame = line.uppercase().replace(Regex("\\s+"), "")
                Regex("^ (7E[89A-F])(?:06|6)?4100[0-9A-F]{8}(?:[0-9A-F]{2})*$".replace(" ", "")).matchEntire(frame)?.let { found.add(it.groupValues[1]) }
            }
            ecuResponses = if (found.isNotEmpty()) found.map { it to "Ответ на OBD-II 0100" }
                else if (compact.contains("4100")) listOf("ECU без CAN ID" to "Ответ 41 00 получен; источник не определён")
                else emptyList()
            discoveryStatus = when {
                found.isNotEmpty() -> "Найдено ответивших адресов: ${found.size}. Это только ECU, ответившие на стандартный запрос 0100."
                compact.contains("4100") -> "ЭБУ ответил, но ELM327 не передал CAN ID. Нельзя определить число блоков."
                else -> "Ответ на 0100 не обнаружен. Это не доказывает отсутствие других блоков."
            }
            pidSupport = if (raw.isBlank()) pidSupport else raw + if (supported.isNotEmpty()) "\nПоддерживаемые PID: " + supported.sorted().joinToString(", ") { it.toString(16).uppercase().padStart(2, '0') } else "\nКарта поддерживаемых PID не получена."
        } catch (e: Exception) {
            try { command("ATH0") } catch (_: Exception) {}
            discoveryStatus = "Ошибка поиска: ${e.message ?: "нет данных"}"
        } finally {
            discovering = false

        }
    }

    suspend fun scanStandardCanAddresses(extended: Boolean = false, identify:Boolean=false,retryOnly:Boolean=false) {
        if (!connected || discovering || readingCodes || connecting) return
        discovering = true
        addressedResponses = emptyList()
        val pending37=pending38(moduleResults,ids34)
        if (identify && !retryOnly) ids34=emptyMap()
        if (extended) {
            checked37=emptyMap()
            if(!retryOnly) moduleResults=emptyMap()
        }
        val original34=socket ?: run { discovering=false; return }

        var headerChanged = false
        try {
            pollMutex.withLock { check(connected) }
            val protocol = protocol33 { command(it) }
            if (protocol !in setOf("6", "8")) {
                discoveryStatus = "Адресный опрос доступен только для 11-битного CAN; протокол $protocol"
                return
            }
            if(decodeHexResponse(command("010D"),"41","0D").firstOrNull()!=0) {
                discoveryStatus="Адресный опрос отложен • остановка не подтверждена"
                return
            }
            headerChanged = true
            check(command("ATH1").contains("OK", true))
            if(identify){
                suspend fun read34(cmd:String):String {
                    check(connected && socket===original34)
                    return command(cmd)
                }
                for((name,id) in moduleTargets){
                    if(retryOnly && name !in pending37)continue
                    val address=id.toString(16).uppercase()
                    discoveryStatus="Идентификация • $name ($address)"
                    check(read34("ATSH$address").trim().equals("OK",true))
                    if(extended){
                        val detail=readModuleDetails(id){read34(it)}
                        moduleResults=moduleResults+(name to detail)
                        check(read34("ATSH$address").trim().equals("OK",true))
                    }
                    val part=if(id==0x726)bcmId41("F187"){read34(it)} else identify34(read34("22F187"),id,"F187")
                    val version=if(id==0x726)bcmId41("F189"){read34(it)} else identify34(read34("22F189"),id,"F189")
                    ids34=ids34+("$name ($address)" to "Номер F187 • $part\nПО F189 • $version")
                    check(read34("ATSH7DF").trim().equals("OK",true))
                    check(read34("ATH0").trim().equals("OK",true))
                    check(decodeHexResponse(read34("010D"),"41","0D").firstOrNull()==0){"Остановка не подтверждена"}
                    check(read34("ATH1").trim().equals("OK",true))
                }
            } else if (extended) {
                for ((name, id) in moduleTargets) {
                    val address = id.toString(16).uppercase()
                    discoveryStatus = "Чтение числа DTC • $name ($address)"
                    check(command("ATSH$address").contains("OK", true))
                    val initial31 = readModuleDetails(id) { command(it) }
                    val result = if(id==0x7E1 && !initial31.startsWith("DTC:"))
                        initial31+" • "+retry31{command(it)} else initial31
                    moduleResults = moduleResults + (name to result)
                }
            } else for (id in 0x7E0..0x7E7) {
                val address = id.toString(16).uppercase()
                discoveryStatus = "Адресный запрос $address…"
                check(command("ATSH$address").contains("OK", true))
                val raw = command("0100")
                val expected = (id + 8).toString(16).uppercase()
                val confirmed = raw.lineSequence().any { line ->
                    val compact = line.uppercase().replace(Regex("\\s+"), "")
                    Regex("^${expected}(?:06|6)?4100[0-9A-F]{8}(?:[0-9A-F]{2})*$").matches(compact)
                }
                addressedResponses = addressedResponses + (address to if (confirmed) "Ответ $expected подтверждён" else "Ответ не подтверждён")
            }
            discoveryStatus = if(identify) "Опрос идентификаторов завершён" else if (extended) "Опрос UDS завершён" else "Адресный опрос OBD завершён"
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { discoveryStatus = "Ошибка адресного опроса: ${e.message}" }
        finally {
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                try {
                    if (headerChanged && connected && socket===original34) {
                    check(command("ATSH7DF").contains("OK", true))
                    check(command("ATH0").contains("OK", true))
                    }
                } catch (_: Exception) {
                    connected = false
                    try { socket?.close() } catch (_: Exception) {}
                    socket = null
                }
            }
            discovering = false

        }
    }
    suspend fun codeOperation(action: suspend () -> Unit) {
        if (!connected || connecting || discovering || readingCodes) return
        readingCodes = true
        val session = socket
        try {
            pollMutex.withLock {
                if (connected && socket === session) action()
            }
        } finally {
            readingCodes = false
        }
    }


    suspend fun readDtcService(service: String, positiveResponse: String): List<String> {
        return decodeDtcResponse(command(service), positiveResponse)
    }

    suspend fun collectCodes() {
        storedDtcs = emptyList()
        pendingDtcs = emptyList()
        permanentDtcs = emptyList()
        freezeFrame = "Стоп-кадр не получен"
        dtcMessage = "Читаю сохранённые, ожидающие и постоянные ошибки…"
        storedDtcs = readDtcService("03", "43")
        pendingDtcs = readDtcService("07", "47")
        permanentDtcs = readDtcService("0A", "4A")
        val cause = decodeHexResponse(command("020200"), "42", "02")
        if (cause.size >= 3 && cause[0] == 0 && (cause[1] != 0 || cause[2] != 0)) {
            val code = "PCBU"[cause[1] shr 6].toString() + (cause[1] shr 4 and 3) + String.format(java.util.Locale.US, "%01X%02X", cause[1] and 15, cause[2])
            val lines = mutableListOf("Стоп-кадр $code (00)")
            val frame24=mutableMapOf<String,Double>()
            for ((pid, label) in frameLabels) {
                val b = decodeHexResponse(command("02${pid}00"), "42", pid)
                if(b.firstOrNull()==0) when(pid){
                    "0C" -> if(b.size>=3) frame24[pid]=(b[1]*256+b[2])/4.0
                    "0D" -> if(b.size>=2) frame24[pid]=b[1].toDouble()
                    "06","07" -> if(b.size>=2) frame24[pid]=(b[1]-128)*100.0/128
                }
                frameValue(pid, b)?.let { lines.add("$label: $it") }
            }
            if (lines.size == 1) lines.add("Параметры кадра не получены")
            lines.add(frameHint24(code,frame24))
            lines.add("Проверить • "+dtcInfo(code).checks)
            freezeFrame = lines.joinToString("\n")
        }
        saveSessionSample(false, (storedDtcs.map { "DTC_stored_$it" } + pendingDtcs.map { "DTC_pending_$it" } + permanentDtcs.map { "DTC_permanent_$it" }).associateWith { 1.0 })
        dtcMessage = if (storedDtcs.isEmpty() && pendingDtcs.isEmpty() && permanentDtcs.isEmpty()) "Коды не получены. Возможны отсутствие ошибок или неподдержка одного/нескольких режимов ЭБУ." else "Чтение завершено. Пустой ответ отдельного режима не означает неисправность."
    }

    suspend fun runVehicleCheck() = codeOperation {
        val evidence36=Evidence36()
        val session = socket
        checked37=emptyMap()
        var completed38=false
        val started = android.os.SystemClock.elapsedRealtime()
        val log = mutableListOf("Mazda 3 BL • 2010 • Z6 / FN4A-EL • ${BuildConfig.VERSION_NAME}",
            java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z",java.util.Locale.US).format(java.util.Date()))
        checkDate38=log[1]
        log.add("Симптом • $symptom28")
        log.add(symptoms28[symptom28].orEmpty())
        fun stage(name: String) {
            checkProgress = name
            log.add("\n$name")
        }
        suspend fun ask(cmd: String): String {
            check(connected && session === socket) { "Соединение прервано" }
            val mark=android.os.SystemClock.elapsedRealtime()
            return command(cmd).also { evidence36.add(cmd,android.os.SystemClock.elapsedRealtime()-mark,it) }
        }
        try {
            savedNotice = ""
            moduleResults = emptyMap()
            stage("1/4 • Адаптер")
            for (cmd in listOf("ATI","ATDP","ATRV")) log.add("$cmd  " + ask(cmd).ifBlank { "нет ответа" })
            stage("2/4 • Данные OBD-II")
            val v = decodeHexResponse(ask("010D"),"41","0D").firstOrNull()
            check(v == 0) { "Остановка не подтверждена. Проверьте связь и повторите на стоянке." }
            log.add("Скорость: ${v ?: "—"} км/ч")
            val snapshot = mutableMapOf<String,Double>()
            for ((pid,label) in frameLabels) {
                if (pid == "0D") continue
                val bytes = decodeHexResponse(ask("01$pid"),"41",pid)
                log.add("$label: " + (frameValue(pid,listOf(0)+bytes) ?: "нет данных"))
                if (pid=="05" && bytes.isNotEmpty()) snapshot["coolant"]=bytes[0]-40.0
                if (pid=="0C" && bytes.size>=2) snapshot["rpm"]=(bytes[0]*256+bytes[1])/4.0
                if (pid in listOf("06","07") && bytes.isNotEmpty()) snapshot[pid] = (bytes[0]-128)*100.0/128
            }
            val loop = decodeHexResponse(ask("0103"),"41","03").firstOrNull()
            log.add(fuelLoop(loop))
            val fuelBytes = decodeHexResponse(ask("015E"),"41","5E")
            if (fuelBytes.size >= 2) log.add(String.format(java.util.Locale.US,"Расход по ЭБУ: %.2f л/ч",(fuelBytes[0]*256+fuelBytes[1])*0.05))
            else log.add("Прямой расход PID 5E недоступен. Оценка по MAF возможна не во всех режимах.")
            log.add("Z6 ATX • прогретый холостой ход P/N: 700–800 об/мин, STFT ±25 %, LTFT около ±15 %.")
            if (confirmedIdle && v==0 && (snapshot["coolant"] ?: 0.0)>=80 && (snapshot["rpm"] ?: 0.0) in 550.0..1000.0) {
                val idle = snapshot.getValue("rpm")
                log.add(String.format(java.util.Locale.US,"Отклонение от середины диапазона (750 об/мин): %+.1f %%",(idle-750)/7.5))
                log.add(trimNote(snapshot["06"], snapshot["07"], loop))
            } else log.add("Условия холостого хода не подтверждены. Сравнение пропущено.")
            val monitor = decodeHexResponse(ask("0101"),"41","01")
            if (monitor.size>=4) log.add("MIL: ${if (monitor[0] and 128 != 0) "вкл" else "выкл"} • DTC: ${monitor[0] and 127}")
            else log.add("MIL: нет данных")
            val a4 = decodeHexResponse(ask("01A4"),"41","A4")
            log.add("АКПП • PID A4: " + if (a4.size>=4) a4.take(4).joinToString(" ") { "%02X".format(it) } else "данные не получены")
            log.add("Селектор и температура ATF не подтверждены.")
            stage("3/4 • Коды OBD-II и стоп-кадр")
            collectCodes()
            for ((group,codes) in listOf("Сохранённые" to storedDtcs, "Ожидающие" to pendingDtcs, "Постоянные" to permanentDtcs)) {
                log.add("$group: " + codes.joinToString().ifEmpty { "коды не получены" })
            }
            (storedDtcs+pendingDtcs+permanentDtcs).distinct().forEach { code ->
                val info = dtcInfo(code)
                log.add("$code • ${info.title}\nВозможные причины: ${info.causes}\nПроверить: ${info.checks}")
            }
            log.add(freezeFrame)
            stage("4/4 • Адресный опрос UDS")
            log.add("Назначения адресов предварительные. Отсутствие ответа не подтверждает исправность или отказ.")
            scanModules({ ask(it) }, { name,result ->
                val id = moduleTargets[name]?.toString(16)?.uppercase().orEmpty()
                log.add("$name $id • $result")
                evidence36.module(name,result)
                if (name in moduleTargets) moduleResults = moduleResults + (name to result)
            }, {
                connected = false
                try { session?.close() } catch (_:Exception) {}
                socket = null
            })
            completed38=connected && session===socket && moduleResults.keys.containsAll(moduleTargets.keys)
            log.add("Получено счётчиков DTC: ${moduleResults.values.count { it.startsWith("DTC:") }} из ${moduleTargets.size}")
            log.add("Проверка завершена. Пустой ответ OBD может означать неподдерживаемый сервис.")
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            dtcMessage = "Проверка прервана: ${e.message}"
            log.add(dtcMessage)
        } finally {
            log.add("Время: ${(android.os.SystemClock.elapsedRealtime()-started)/1000} с")
            evidence36.report().takeIf{it.isNotBlank()}?.let{log.add(it)}
            val snapshot38=moduleResults.toMap()
            checked37=if(completed38 && connected && session===socket) snapshot38 else emptyMap()
            log.add(2,priorities37(snapshot38))
            if(before37.isNotEmpty()){
                val compatible=matches38(beforeAdapter38,profile25)
                log.add(3,when {
                    checked37.isEmpty()->"Сравнение пропущено • проверка не завершена"
                    !compatible->"Сравнение пропущено • другой адаптер или старая запись без привязки"
                    else->"Замер до ремонта • $beforeDate38 • сверяйте на том же автомобиле\n"+compare37(before37,checked37)
                })
            }
            log.add(report34(ids34,notes34,adapterCheck))
            log.add(matrix37(ids34,notes34))
            checkReport = log.joinToString("\n")
            checkProgress = ""
        }
    }

    suspend fun clearStoredAndPendingDtcs(): String {
        val session = socket ?: return "Нет связи с адаптером"
        suspend fun parked(): Boolean {
            val speedReply = command("010D")
            val rpmReply = command("010C")
            return socket === session && connected && !demoMode && stationaryReplies(speedReply,rpmReply)
        }
        if (!parked()) return "Сброс отменён. Нужны нулевая скорость и заглушённый двигатель при включённом зажигании."
        collectCodes()
        if (storedDtcs.isEmpty() && pendingDtcs.isEmpty()) return "Нет считанных кодов для сброса"
        val snapshot = listOf(java.util.Date().toString(),
            "Сохранённые • " + storedDtcs.joinToString().ifEmpty { "нет считанных" },
            "Ожидающие • " + pendingDtcs.joinToString().ifEmpty { "нет считанных" },
            "Постоянные • " + permanentDtcs.joinToString().ifEmpty { "нет считанных" },
            freezeFrame).joinToString("\n")
        withContext(Dispatchers.IO) {
            val archive = java.io.File(context.noBackupFilesDir,"dtc-history")
            check(archive.isDirectory || archive.mkdirs())
            val file = java.io.File.createTempFile("dtc-", ".txt",archive)
            file.writeText(snapshot)
            check(file.readText()==snapshot)
        }
        if (!parked()) return "Сброс отменён. Условия изменились."
        checked37=emptyMap()
        moduleResults=emptyMap()
        val response = command("04")
        val positive = response.lineSequence().any { line ->
            Regex("(?:^|[^0-9A-F])44(?:$|[^0-9A-F])", RegexOption.IGNORE_CASE).containsMatchIn(line)
        }
        if (positive) {
            mil = null
            freezeFrame = "Стоп-кадр не считан"
            storedDtcs = emptyList()
            pendingDtcs = emptyList()
            return "ЭБУ подтвердил очистку сохранённых и ожидающих кодов. Постоянные коды (Mode 0A) не удаляются этой командой."
        }
        return "Подтверждение очистки от ЭБУ не получено. Список кодов сохранён; ответ: ${response.ifBlank { "нет ответа" }}"
    }


    fun connect(retry: Boolean = false) {
        if (!hasPermission()) { requestPermission(); return }
        val device = selected ?: run { log = "Сначала выбери адаптер."; return }
        if (connecting || connected) return
        confirmedIdle = false
        checked37=emptyMap()
        timing25.clear();exchangeLog=emptyList();profile25=device.address
        monitors24="";readiness=""
        ids34=emptyMap()
        adapterCheck = ""
        autoLink.reset()
        linkNote=""
        if (!retry) {
            retries = 0
            drive = DriveLog()
        } else drive = drive.copy(previous = null, history = emptyList())
        moduleResults = emptyMap()
        storedDtcs = emptyList()
        pendingDtcs = emptyList()
        permanentDtcs = emptyList()
        freezeFrame = "Стоп-кадр не считан"
        dtcMessage = "Ошибки ещё не считаны"
        lastSuccessfulPollAt = 0L
        currentGear = null
        fuelLevel = null
        odometer = null
        mil = null
        addressedResponses = emptyList()
        ecuResponses = emptyList()
        readings = emptyMap()
        rateTime = -10000L
        mafTime = -10000L
        optionalRetry=OptionalPidRetry()
        consecutiveFailures=0
        loopAt=-10000L
        reconnectEnabled = retryAllowed
        demoMode = false
        connecting = true
        reconnectJob=scope.launch {
            try {
                status = "Подключение…"
                log = "Открываю Bluetooth SPP-соединение с ${device.name ?: device.address}."
                settings.edit().putString("device24",device.address).apply()
                val newSocket=device.createRfcommSocketToServiceRecord(SPP_UUID)
                socket=newSocket
                val watchdog=launch(Dispatchers.IO){
                    delay(15000)
                    runCatching { newSocket.close() }
                }
                try { withContext(Dispatchers.IO){newSocket.connect()} }
                finally { watchdog.cancel() }
                check(socket===newSocket && newSocket.isConnected)
                connected = true
                status = "Адаптер подключён, проверка ЭБУ"
                log = "Адаптер подключён. Выполняю инициализацию ELM327…"
                listOf("ATZ", "ATE0", "ATL0", "ATS0", "ATH0", "ATSP0").forEach { cmd ->
                    val response = command(cmd)
                    log = "$cmd → ${response.ifBlank { "(нет ответа)" }}"
                }
                // Adaptive timing is optional on clone adapters; retain defaults if rejected.
                command("ATAT1")
                var support = command("0100")
                if (decodeSupportedPids(support, 0).isEmpty()) {
                    // Mazda BL uses CAN; try ISO 15765-4 11-bit 500 kbit/s if auto detection fails.
                    command("ATSP6")
                    support = command("0100")
                    if (decodeSupportedPids(support, 0).isEmpty()) {
                        command("ATSP0")
                        support = command("0100")
                    }
                }
                // Prefer physical PCM requests only after a successful probe; restore functional addressing otherwise.
                val protocol = protocol33 { command(it) }
                if (protocol in setOf("6", "8") && command("ATSH7E0").contains("OK", true)) {
                    val pcmSupport = command("0100")
                    val pcmRpm = decodeHexResponse(command("010C"), "41", "0C")
                    if (pcmRpm.size >= 2 && decodeSupportedPids(pcmSupport, 0).isNotEmpty()) {
                        support = pcmSupport
                    }
                    check(command("ATSH7DF").contains("OK", true))
                }
                pidSupport = support.ifBlank { "Нет ответа" }
                supportedPids = emptySet()
                val detected = linkedSetOf<Int>()
                var base = 0
                var page = support
                for (index in 0 until 8) {
                    if (index > 0) page = command("01" + base.toString(16).padStart(2, '0'))
                    val decoded = decodeSupportedPids(page, base)
                    detected.addAll(decoded)
                    if (base + 0x20 in decoded && base < 0xE0) base += 0x20 else break
                }
                motionGear=MotionGear()
                a4Misses=0
                a4Gear=null
                supportedPids = detected
                pollCycle = 0
                log = "Инициализация завершена.\n0100: $support"
                pollOnce()
                liveJob?.cancel()
                liveJob = scope.launch {
                    while (isActive && connected) {
                        if (isActive && connected) pollOnce()
                        // Команды ELM327 сами задают длительность цикла. Небольшая пауза
                        // нужна только после серии ошибок, чтобы не забивать Bluetooth-буфер.
                        if (isActive && connected && consecutiveFailures >= 3) delay(300) else if(eco24) delay(100)
                    }
                }
                connecting = false
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                connected = false
                status = "Ошибка подключения"
                log = "Не удалось подключиться: ${e.message}. Проверь, что адаптер не занят другим приложением."
                try { socket?.close() } catch (_: Exception) {}
                socket = null
                connecting = false
            }
        }
    }

    fun disconnect() {
        checked37=emptyMap()
        reconnectEnabled = false
        moduleResults = emptyMap()
        retries = 0
        reconnectJob?.cancel()
        reconnectJob = null
        connecting=false
        liveJob?.cancel()
        liveJob = null
        try { socket?.close() } catch (_: Exception) {}
        socket = null
        connected = false
        rpm = "--"; speed = "--"; coolant = "--"; voltage = "--"
        currentGear = null; fuelLevel = null; odometer = null; mil = null; readings = emptyMap()
        freezeFrame = "Стоп-кадр не считан"
        supportedPids = emptySet(); consecutiveFailures = 0
        addressedResponses = emptyList(); ecuResponses = emptyList()
        ids34=emptyMap()
        discoveryStatus = "Нет соединения"
        status = "Не подключено"
        log = "Соединение закрыто."
    }

    LaunchedEffect(reconnectEnabled, connected, connecting, demoMode, retryAllowed) {
        if (reconnectEnabled && retryAllowed && !connected && !connecting && !demoMode) {
            delay(3000L shl retries.coerceAtMost(3))
            if (reconnectEnabled && retryAllowed && !connected && !connecting && !demoMode) {
                retries++
                connect(retry = true)
            }
        }
    }
    DisposableEffect(Unit) { onDispose { liveJob?.cancel(); reconnectJob?.cancel(); try { socket?.close() } catch (_: Exception) {} } }

    LaunchedEffect(demoMode, connected, manualDemo, demoScenario) {
            simulator = DriveLog()
        if (demoMode && !connected) {
            var phase = 0
            while (demoMode && !connected) {
                if (!manualDemo) {
                    val cycle = phase % 560
                    val target = when {
                        cycle < 240 -> cycle * 0.5
                        cycle < 320 -> 120.0
                        cycle < 520 -> (520-cycle)*0.6
                        else -> 0.0
                    }
                    val moving = demoSelector !in listOf("P","N") && demoScenario != 1
                    val demand = if (moving) target.coerceIn(demoSpeed-0.65, demoSpeed+0.5) else 0.0
                    val motion = demoMotion(demoSelector, demand, autoGear, demand > demoSpeed)
                    demoSpeed = motion.speed
                    demoRpm = motion.rpm
                    autoGear = motion.gear
                }
                if (phase % 10 == 0) {
                    val demoValues = when (demoScenario) {
                        3 -> emptyMap()
                        1 -> mapOf("rpm" to 1300.0, "speed" to 0.0, "coolant" to -10.0)
                        else -> mapOf("rpm" to demoRpm, "speed" to demoSpeed, "coolant" to if (demoScenario == 2) 115.0 else 90.0)
                    }
                    val extras = if(demoScenario == 3) emptyMap() else mapOf("fuelRate" to if(demoScenario == 1) 1.5 else 0.8+demoSpeed*0.065, "load" to 23.0, "throttle" to 8.5)
                    simulator = simulator.sample(android.os.SystemClock.elapsedRealtime(), demoValues["speed"], demoValues["rpm"], extras["fuelRate"], null)
                    saveSessionSample(true, demoValues + extras + mapOf("adapterVoltage" to if (demoScenario == 4) 11.4 else 14.2, "fuelLevel" to demoFuel.toDouble(), "odometer" to 184250.0))
                }
                phase++
                delay(100)
            }
        }
    }

    val demoActive = demoMode && !connected
    val simulatedGear = when (demoScenario) {
        3 -> null
        1 -> "P"
        else -> if (manualDemo) {
            if (demoSelector == "D") demoDriveGear(demoSpeed) else demoSelector
        } else autoGear
    }
    val panelRange = if (showRange && (connected || demoActive && demoScenario != 3))
        (if (demoActive) simulator else drive).range(if (demoActive) demoFuel.toDouble() else fuelLevel, MazdaBL.capacity(tank))
        else null
    val panelAtf = if (!showAtf) null else if (demoActive) when(demoScenario) {
        1 -> -8.0
        3 -> null
        else -> 78.0 + demoSpeed*0.06
    } else if (connected) readings["atfTemp"] else null
    val alertTemp = if (demoActive) when(demoScenario) { 2 -> 115.0; 1 -> -10.0; 3 -> null; else -> 90.0 } else if (connected) coolant.removeSuffix(" °C").toDoubleOrNull() else null
    val alertVoltage = if (demoActive) if(demoScenario == 4) 11.4 else 14.2 else if(connected) voltage.removeSuffix("V").trim().toDoubleOrNull() else null
    val hotAlert = alertTemp?.let { it >= warningTemp } == true
    val lowAlert = alertVoltage?.let { it < warningVoltage } == true
    LaunchedEffect(hotAlert,lowAlert,warningSound,demoActive) {
        if (warningSound && (hotAlert || lowAlert)) {
            val tone = try { android.media.ToneGenerator(android.media.AudioManager.STREAM_MUSIC,65) } catch (_: Exception) { null }
            try { tone?.startTone(android.media.ToneGenerator.TONE_PROP_BEEP2,350); delay(400) } finally { tone?.release() }
        }
    }
    var fullDashboard by remember { mutableStateOf(false) }
    var landscapeDashboard by remember { mutableStateOf(false) }
    val activity = context as? android.app.Activity 
    val notifyPermission31=androidx.activity.compose.rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){}
    fun startRoad() {
        if (TripService.state.value.active || connecting || readingCodes || discovering) return
        val device=selected
        if (!hasPermission()) requestPermission()
        else if(device!=null) {
            try {
                val intent=android.content.Intent(context,TripService::class.java).putExtra("adapter",device.address)
                disconnect()
                demoMode=false
                activeSession=null
                sessionPaused=false
                TripService.finishing=false
                TripService.state.value=TripState(active=true,message="Запуск…")
                context.startForegroundService(intent)
                if(android.os.Build.VERSION.SDK_INT>=33 && ContextCompat.checkSelfPermission(context,Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)
                    runCatching { notifyPermission31.launch(Manifest.permission.POST_NOTIFICATIONS) }
            } catch(e:Exception) {
                TripService.state.value=TripState(message="Ошибка запуска: ${e.javaClass.simpleName}")
            }
        }
    }
    val road by TripService.state.collectAsState()
    DraftPrompt31(context,road.active)

    val hot=if(road.active) (road.values["coolant"] ?: -40.0)>=warningTemp else connected && !demoMode && hotAlert
    val low=if(road.active) (road.values["rpm"] ?: 0.0)>=500 && (road.values["ecuVoltage"] ?: 100.0)<warningVoltage else connected && !demoMode && lowAlert
    VoiceWarning(listOfNotNull(if(hot) "Высокая температура охлаждающей жидкости" else null,
        if(low) "Низкое напряжение" else null).joinToString(". "))
    UpdateNotice(settings)
    val brightness24=light24(ambient24 && (road.active || fullDashboard || selectedTab==0),dashboardBrightness)
    val extraReading=if(!connected || demoMode || aux24=="none") "" else extra24[aux24].orEmpty()+" • "+(readings[aux24]?.let{"%.2f".format(it)} ?: "—")
    if (road.active) {
        RecordingConsole(road,brightness24,MazdaBL.capacity(tank))
        return
    }
    DisposableEffect(fullDashboard, landscapeDashboard, activity) {
        val window = activity?.window
        val controller = window?.let { androidx.core.view.WindowCompat.getInsetsController(it, it.decorView) }
        val previousOrientation = activity?.requestedOrientation
        if (fullDashboard) {
            if (landscapeDashboard) activity?.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            controller?.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller?.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        }
        onDispose { if (fullDashboard) { controller?.show(androidx.core.view.WindowInsetsCompat.Type.systemBars()); if (landscapeDashboard && previousOrientation != null) activity?.requestedOrientation = previousOrientation } }
    }
    androidx.activity.compose.BackHandler(enabled = fullDashboard) { fullDashboard = false; landscapeDashboard = false }
    if (fullDashboard) {
        Column(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color(0xFF080B10)).safeDrawingPadding().padding(4.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = { fullDashboard = false; landscapeDashboard = false }) { Text("Выйти") }
                TextButton(onClick = { landscapeDashboard = !landscapeDashboard }) { Text("Поворот") }
                TextButton(onClick = { dashboardBrightness = if (dashboardBrightness > 0.6f) 0.45f else 1f }) { Text("День / ночь") }
            }
            val demo = demoMode && !connected
            val actualRpm = if (demo) when(demoScenario) { 3 -> null; 1 -> 1300.0; else -> demoRpm } else rpm.toDoubleOrNull()
            val actualSpeed = if (demo) when(demoScenario) { 3 -> null; 1 -> 0.0; else -> demoSpeed } else speed.toDoubleOrNull()
            MazdaIntegratedCluster(
                        rangeKm = panelRange, atf = panelAtf,
                rpm = actualRpm, speed = actualSpeed,
                coolant = if (demo) when(demoScenario) { 1 -> -10.0; 2 -> 115.0; 3 -> null; else -> 90.0 } else coolant.removeSuffix(" °C").toDoubleOrNull(),
                fuelLevel = if (demo) demoFuel.toDouble() else fuelLevel, odometer = if (demo) 184250.0 else odometer,
                gear = if (demo) simulatedGear else currentGear,
                brightness = brightness24,
                consumption = instantFuelDisplay(if (demo) when(demoScenario) { 3 -> null; 1 -> 1.5; else -> 0.8 + demoSpeed*0.065 } else readings["fuelRate"], if (demo) null else readings["fuelMaf"], actualRpm, actualSpeed),
                modifier = Modifier.fillMaxWidth().weight(1f), demoSweep = demo
            )
            if(extraReading.isNotBlank()) Text(extraReading,color=Color.White)
            if (hotAlert || lowAlert) Text(listOfNotNull(if(hotAlert) "Высокая температура ОЖ" else null,if(lowAlert) "Низкое напряжение" else null).joinToString(" • "), color = androidx.compose.ui.graphics.Color(0xFFFF414A))
            Text(if (demo) "ДЕМО • не данные автомобиля" else if (connected) "OBD" else "OFFLINE", color = androidx.compose.ui.graphics.Color.White)
        }
        return
    }
    Surface(Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("MAZDA 3 BL  •  ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.titleMedium)
                        Text("2010  ·  1.6 бензин  ·  АКПП", style = MaterialTheme.typography.bodySmall)
                    }
                    TextButton(onClick = onToggleNightMode) { Text(if (nightMode) "Дневной режим" else "Ночной режим") }
                }
            }
            item { Restore23(road.message) }
            item {
                val tabs28=listOf(0 to "Приборы",6 to "Скрытые функции",3 to "Проверка",1 to "Связь и данные",2 to "Ошибки",4 to "Сессии",5 to "Анализ",7 to "ELM327")
                androidx.compose.material3.ScrollableTabRow(selectedTabIndex=tabs28.indexOfFirst{it.first==selectedTab},edgePadding=0.dp){
                    tabs28.forEach{(id,title)->
                        Tab(selected=selectedTab==id,onClick={selectedTab=id},text={Text(title,fontSize=12.sp,maxLines=1)})
                    }
                }

            }
            if (selectedTab == 0) {
                item {
                    if (demoMode && !connected) {
                        TextButton(onClick = { demoMenu = !demoMenu }, modifier=Modifier.fillMaxWidth()) {
                            Text(if (demoMenu) "Свернуть настройки демо ▲" else "Настройки демо  •  ${simulatedGear ?: "—"}  ▼")
                        }
                        if (demoMenu) {
                        Card {
                            Column(Modifier.fillMaxWidth().padding(10.dp)) {
                                Text("Сценарий имитации (не данные автомобиля)")
                                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) { Switch(checked = manualDemo,onCheckedChange = { manualDemo = it }); Text("Ручное управление") }
                                if(manualDemo) {
                                    Text("Обороты: ${demoRpm.toInt()} об/мин")
                                    Slider(value=demoRpm.toFloat(),onValueChange={demoRpm=it.toDouble()},valueRange=0f..8000f)
                                    Text("Скорость: ${demoSpeed.toInt()} км/ч")
                                    Slider(value=demoSpeed.toFloat(),onValueChange={demoSpeed=it.toDouble()},valueRange=0f..240f)
                                    Text("Топливо: ${demoFuel.toInt()}%")
                                    Slider(value=demoFuel,onValueChange={demoFuel=it},valueRange=0f..100f)
                                    Text("Сценарии холодного запуска и потери PCM имеют приоритет над ручными значениями.")
                                }
                                Text("Имитация селектора и передач")
                                Row(Modifier.fillMaxWidth()) {
                                    listOf("P","R","N","D","M").forEach { mode ->
                                        TextButton(onClick = { demoSelector = mode }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(0.dp)) {
                                            Text(if (mode == demoSelector) "[$mode]" else mode)
                                        }
                                    }
                                }
                                listOf("Обычная поездка", "Холодный запуск", "Перегрев", "Потеря данных PCM", "Низкое напряжение", "Ошибка двигателя", "Ошибка АКПП").forEachIndexed { index, name ->
                                    TextButton(onClick = { demoScenario = index }) { Text((if (demoScenario == index) "● " else "○ ") + name) }
                                }
                            }
                        }
                        }
                    }
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(onClick = { fullDashboard = true }, modifier = Modifier.weight(1f)) { Text("На весь экран") }
                        OutlinedButton(onClick = { landscapeDashboard = true; fullDashboard = true }, modifier = Modifier.weight(1f)) { Text("Альбомная") }
                    }
                    DashboardScreen(
                        rangeKm = panelRange, atf = panelAtf,
                        connected = connected,
                        demoMode = demoMode,
                        onToggleDemo = { if (!connecting) { reconnectEnabled = false; demoMode = !demoMode } },
                        rpm = if (demoMode && !connected) (when (demoScenario) { 3 -> null; 1 -> 1300.0; else -> demoRpm }) else rpm.toDoubleOrNull(),
                        speed = if (demoMode && !connected) (when (demoScenario) { 3 -> null; 1 -> 0.0; else -> demoSpeed }) else speed.toDoubleOrNull(),
                        coolant = if (demoMode && !connected) (when (demoScenario) { 1 -> -10.0; 2 -> 115.0; 3 -> null; else -> 90.0 }) else coolant.removeSuffix(" °C").toDoubleOrNull(),
                        voltage = if (demoMode && !connected) (if (demoScenario == 4) 11.4 else 14.2) else voltage.removeSuffix("V").trim().toDoubleOrNull(),
                        gear = if (demoActive) simulatedGear else currentGear,
                        load = if (demoMode && !connected) (if (demoScenario == 3) null else 23.0) else readings["load"],
                        throttle = if (demoMode && !connected) (if (demoScenario == 3) null else 8.5) else readings["throttle"],
                        fuelLevel = if (demoMode && !connected) demoFuel.toDouble() else fuelLevel,
                        odometer = if (demoMode && !connected) 184250.0 else odometer,
                        fuelRate = if (demoMode && !connected) (if (demoScenario == 3) null else if (demoScenario == 1) 1.5 else 0.8 + demoSpeed * 0.065) else if (connected) readings["fuelRate"] else null,
                        maf = if (connected) readings["fuelMaf"] else null,
                        brightness = brightness24,
                        onBrightnessChange = { dashboardBrightness = it },
                        demoFault = if (demoMode && !connected) demoScenario else 0,
                        mil = if (demoActive) demoScenario == 5 else if(connected) mil else null,
                        warningTemp = warningTemp, warningVoltage = warningVoltage
                    )
                    if (demoMode && !connected && demoScenario in 5..6) {
                        Text(if (demoScenario == 5) "ДЕМО: CHECK ENGINE • P0300" else "ДЕМО: АКПП • P0700", color = MaterialTheme.colorScheme.error)
                    }
                    var showWarnings by remember { mutableStateOf(false) }
                    OutlinedButton(onClick = { showWarnings = !showWarnings }) { Text("Настройки приборов и предупреждений") }
                    if(connected && !demoMode)Speak25(readings)
                    if(extraReading.isNotBlank()) Text(extraReading)
                    if (showWarnings) {
                        var skin by remember { mutableIntStateOf(settings.getInt("skin25",0)) }
                        TextButton(onClick={skin=(skin+1)%3;settings.edit().putInt("skin25",skin).apply()}){Text("Подсветка • "+listOf("Белая","Ледяная","Янтарная")[skin])}
                        Row {Switch(checked=ambient24,onCheckedChange={ambient24=it;settings.edit().putBoolean("ambient24",it).apply()});Text("Автояркость по датчику света")}
                        Row {Switch(checked=eco24,onCheckedChange={eco24=it;settings.edit().putBoolean("eco24",it).apply()});Text("Экономия • пауза 100 мс в обычном опросе")}
                        var choose24 by remember {mutableStateOf(false)}
                        Box {
                            OutlinedButton(onClick={choose24=true}){Text("Доп. прибор • "+extra24[aux24])}
                            DropdownMenu(expanded=choose24,onDismissRequest={choose24=false}){
                                extra24.forEach{(key,title)->DropdownMenuItem(text={Text(title)},onClick={aux24=key;settings.edit().putString("aux24",key).apply();choose24=false})}
                            }
                        }
                        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Switch(checked = showRange, onCheckedChange = { showRange = it })
                            Text("Запас хода под уровнем топлива")
                        }
                        Text("Бак ${MazdaBL.capacity(tank)} л. Запас хода рассчитывается после 1 км с известным расходом и уровнем топлива.",style=MaterialTheme.typography.bodySmall)
                        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Switch(checked = showAtf, onCheckedChange = { showAtf = it })
                            Text("Температура АКПП при наличии данных")
                        }
                        Text("Температура: ${warningTemp.toInt()} °C")
                        Slider(value = warningTemp,onValueChange = { warningTemp = it },valueRange = 100f..120f,steps = 19)
                        Text(String.format(java.util.Locale.US,"Напряжение: %.1f В",warningVoltage))
                        Slider(value = warningVoltage,onValueChange = { warningVoltage = it },valueRange = 11f..13f,steps = 19)
                        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) { Switch(checked = warningSound,onCheckedChange = { warningSound = it }); Text("Звуковые предупреждения") }
                        Text("Пользовательские пороги, не заводские нормы Mazda.")
                    }
                    if (!demoMode) {
                        Text(
                            if (currentGear == null)
                                "АКПП: нет устойчивой оценки передачи."
                            else
                                "АКПП: $currentGear • ${if(a4Gear!=null) "PID A4" else "расчёт по оборотам и скорости для движения вперёд"}. Положение селектора неизвестно.",
                            color = MaterialTheme.colorScheme.secondary,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
                item { VehicleProfileCard(tank) { saveTank(MazdaBL.tankLiters.toString()) } }

            } else if(selectedTab==7){
                item { Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
                    Engineer25(timing25,exchangeLog,profile25 ?: settings.getString("device24",null),supportedPids,moduleResults,connected && !connecting)
                    Updates24()
                } }
            } else if(selectedTab==6){
                item { Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(10.dp)){
                    if(connected && !demoMode) Text(bcm41(moduleResults,ids34))
                    Options28(connected && !demoMode,demoMode || (connected && speed.toDoubleOrNull()!=0.0) || road.active,connecting || discovering || readingCodes,moduleResults,
                        {selectedTab=1},{scope.launch{scanStandardCanAddresses(true)}},{
                            pendingText="Mazda 3 BL • ответы блоков, не резервная копия конфигурации\n"+bcm41(moduleResults,ids34)+"\n"+evidence28(moduleResults)+"\n"+
                                moduleResults.entries.joinToString("\n"){it.key+" • "+it.value}+"\n"+report34(ids34,notes34,adapterCheck)+"\n"+matrix37(ids34,notes34)+"\n"+priorities37(moduleResults)
                            textSaver.launch("Mazda-modules-${System.currentTimeMillis()}.txt")
                        },pendingText==null, ids34,notes34,adapterCheck,
                        {scope.launch{scanStandardCanAddresses(identify=true)}},
                        {scope.launch{scanStandardCanAddresses(extended=true,identify=true)}},
                        {scope.launch{scanStandardCanAddresses(extended=true,identify=true,retryOnly=true)}})
                    advice30(moduleResults.values.joinToString("\n")).takeIf{it.isNotBlank()}?.let{Text(it)}
                    if(connected)Text(discoveryStatus)
                    if(savedNotice.isNotBlank())Text(savedNotice)
                } }

            } else if (selectedTab == 5) {
                item { if(connected && linkNote.isNotEmpty()) Text(linkNote) }
                item { Column { Overview23(road.message,warningTemp,warningVoltage) } }
                item { Column { HealthReview(road.message) } }
            } else if (selectedTab == 4) { 
                item {
                    LaunchedEffect(road.message) {
                        sessionFiles=withContext(Dispatchers.IO) { sessionStore.list() }
                    }
                    RoadExports(road.message)
                }
                item {
                    Text("Сессии диагностики CSV • ${sessionFiles.size}", style = MaterialTheme.typography.titleLarge)
                    Text(activeSession?.let { if (sessionPaused) "Запись на паузе" else "Запись: ${if (it.name.startsWith("demo_")) "ДЕМО" else "OBD"}" } ?: "Запись остановлена")
                    if (sessionError.isNotBlank()) Text(sessionError, color = MaterialTheme.colorScheme.error)
                    if (exportMessage.isNotBlank()) Text(exportMessage)
                    Button(enabled = activeSession == null && (connected || demoMode), onClick = {
                        try { activeSession = sessionStore.start(demoMode && !connected); sessionPaused = false; sessionError = ""; sessionFiles = sessionStore.list() }
                        catch (e: Exception) { sessionError = e.message ?: "Не удалось создать сессию" }
                    }) { Text("Начать запись") }
                    Row {
                        TextButton(enabled = activeSession != null, onClick = { sessionPaused = !sessionPaused }) { Text(if (sessionPaused) "Продолжить" else "Пауза") }
                        TextButton(enabled = activeSession != null, onClick = { activeSession = null; sessionPaused = false; sessionFiles = sessionStore.list() }) { Text("Завершить") }
                    }

                    if (activeSession != null && !connected && activeSession?.name?.startsWith("obd_") == true) Text("Связь отсутствует. Записанные данные сохранены; ожидаем подключения.")
                    if (viewedSession != null && comparisonSession != null && viewedSession != comparisonSession) {
                        Text("Сравнение: основная → выбранная", style = MaterialTheme.typography.titleMedium)
                        val shared = viewedStats.keys.intersect(comparisonStats.keys)
                        if (shared.isEmpty()) Text("Нет общих измерений")
                        shared.sorted().forEach { key ->
                            val a = viewedStats.getValue(key); val b = comparisonStats.getValue(key)
                            Text(key, style = MaterialTheme.typography.labelLarge)
                            Text(String.format(java.util.Locale.US, "Среднее: %.2f → %.2f (Δ %+.2f)", a.mean, b.mean, b.mean - a.mean))
                            Text(String.format(java.util.Locale.US, "Мин/макс: %.2f / %.2f → %.2f / %.2f", a.min, a.max, b.min, b.max))
                            Text("Выборок: ${a.count} → ${b.count}", style = MaterialTheme.typography.bodySmall)
                        }
                        TextButton(onClick = { comparisonSession = null }) { Text("Закрыть сравнение") }
                    }
                    Text("Сохранённые сессии", style = MaterialTheme.typography.titleMedium)
                }
                items(sessionFiles, key = { it.name }) { file ->
                    Card { Column(Modifier.fillMaxWidth().padding(12.dp)) {
                        Text(sessionNames[file.name] ?: if (file.name.startsWith("demo_")) "Демонстрационная сессия" else "Диагностическая сессия")
                        Text(if (file.name.startsWith("demo_")) "Источник: ДЕМО" else "Источник: OBD", style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = { renameText = sessionNames[file.name] ?: ""; renameCandidate = file }) { Text("Переименовать") }
                        Text(java.text.DateFormat.getDateTimeInstance().format(java.util.Date(file.name.split("_").getOrNull(1)?.toLongOrNull() ?: file.lastModified())))
                        Text("Размер: ${file.length() / 1024} КБ", style = MaterialTheme.typography.bodySmall)
                        Row {
                            TextButton(enabled = file != activeSession && exportSource == null, onClick = { exportSource = file; exportMessage = ""; exportLauncher.launch(file.name) }) { Text("Экспорт CSV") }
                            TextButton(enabled = file != activeSession && file != exportSource, onClick = { deleteCandidate = file }) { Text("Удалить") }
                        }
                        TextButton(enabled = file != activeSession, onClick = {
                            scope.launch {
                                try { val result = withContext(Dispatchers.IO) { sessionStore.summarize(file) to sessionStore.duration(file) }; viewedStats = result.first; viewedDuration = result.second; chartParameter = result.first.keys.firstOrNull { !it.startsWith("DTC_") }; comparisonSession = null; viewedSession = file }
                                catch (e: CancellationException) { throw e }
                                catch (e: Exception) { sessionError = e.message ?: "Ошибка чтения" }
                            }
                        }) { Text("Просмотреть статистику") }
                        TextButton(enabled = viewedSession != null && viewedSession != file && file != activeSession && viewedSession?.name?.startsWith("demo_") == file.name.startsWith("demo_"), onClick = { comparisonSession = file }) { Text("Сравнить с открытой сессией") }
                        if (viewedSession == file) {
                            viewedDuration?.let { Text("Интервал измерений: ${it / 60000} мин ${(it / 1000) % 60} с") }
                            if (viewedStats.isEmpty()) Text("Нет измерений")
                            Text("Выберите параметр графика")
                            viewedStats.keys.filterNot { it.startsWith("DTC_") }.forEach { key -> TextButton(onClick = { chartParameter = key }) { Text((if (chartParameter == key) "● " else "○ ") + key) } }
                            if (chartPoints.isNotEmpty()) SessionLineChart(chartPoints, comparisonPoints)
                            val events = viewedStats.filterKeys { it.startsWith("DTC_") }
                            if (events.isNotEmpty()) {
                                Text("Ошибки, считанные во время записи")
                                events.forEach { (key, stats) -> Text("${key.removePrefix("DTC_")} • обнаружений: ${stats.count}") }
                            }
                            viewedStats.filterKeys { !it.startsWith("DTC_") }.forEach { (key, stats) ->
                                Text(key, style = MaterialTheme.typography.labelLarge)
                                Text(String.format(java.util.Locale.US, "Мин %.2f | Сред %.2f | Макс %.2f | N=%d", stats.min, stats.mean, stats.max, stats.count))
                            }
                        }
                    } }
                }
            } else if (selectedTab == 3) {
                item {
                    Card {
                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Проверка автомобиля",style=MaterialTheme.typography.titleLarge)
                            Text(status)
                            OutlinedButton(onClick={selectedTab=1},modifier=Modifier.fillMaxWidth()){
                                Text(if(connected)"Данные и запись сессии" else "Подключить ELM327")
                            }
                            Symptoms28(symptom28){symptom28=it}
                            Text("На стоянке, с включённым зажиганием. Опрос временно приостановит Live. Ошибки сохранятся в ЭБУ.")
                            Button(onClick={ scope.launch { runVehicleCheck() } },
                                enabled=connected && !demoMode && !connecting && !discovering && !readingCodes,modifier=Modifier.fillMaxWidth()) {
                                Text(checkProgress.ifBlank { "Проверить автомобиль" })
                            }
                            if(checkProgress.isNotEmpty()) LinearProgressIndicator(Modifier.fillMaxWidth())
                            Row(Modifier.fillMaxWidth()) {
                                TextButton(enabled=checkReport.isNotBlank() && pendingText==null && checkProgress.isEmpty(),
                                    onClick={ pendingText=checkReport; textSaver.launch("Mazda-report-${System.currentTimeMillis()}.txt") }) { Text("Сохранить отчёт") }
                                TextButton(enabled=pendingText==null && checkProgress.isEmpty() && exchangeLog.isNotEmpty(),
                                    onClick={ pendingText=rawHistory.export(); textSaver.launch("Mazda-ELM-${System.currentTimeMillis()}.txt") }) { Text("Журнал ELM") }
                            }
                            Text("Журнал содержит до 1500 последних команд и ответов с момента запуска или сброса статистики.",style=MaterialTheme.typography.bodySmall)
                            if(savedNotice.isNotEmpty()) Text(savedNotice)
                            if(checkProgress.isEmpty() && checkReport.isNotEmpty()) {
                                if(connected && !demoMode && !profile25.isNullOrBlank() && counts37(checked37).isNotEmpty()){
                                    TextButton(enabled=!readingCodes && !discovering,onClick={
                                        before37=counts37(checked37)
                                        beforeDate38=checkDate38
                                        beforeAdapter38=profile25
                                        settings.edit().putString("beforeDate38",beforeDate38).putString("beforeAdapter38",beforeAdapter38).putStringSet("before37",before37.map{"${it.key}=${it.value}"}.toSet()).apply()
                                    }){Text("Сохранить как «до ремонта»")}
                                }
                                if(before37.isNotEmpty()){
                                    Text("До ремонта • $beforeDate38. Сохранено блоков • ${before37.size}. Для сравнения повторите проверку на той же машине.")
                                    TextButton(onClick={before37=emptyMap();settings.edit().remove("before37").remove("beforeDate38").remove("beforeAdapter38").apply()}){Text("Убрать сравнение")}
                                }
                                Text("Последний отчёт",style=MaterialTheme.typography.titleMedium)
                                androidx.compose.foundation.text.selection.SelectionContainer {
                                    Text(checkReport,style=MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }
                item { VehicleModulesScreen(results = moduleResults, onExtended = { scope.launch { scanStandardCanAddresses(true) } }, adapterConnected = connected, adapterStatus = status, pidSupport = pidSupport, ecuResponses = ecuResponses, discoveryStatus = discoveryStatus, discovering = discovering || readingCodes || connecting, onDiscover = { scope.launch { discoverObdResponders() } }, pcmResponding = rpm != "--" || speed != "--" || coolant != "--", addressedResponses = addressedResponses, onAddressScan = { scope.launch { scanStandardCanAddresses() } }) }
            } else if (selectedTab == 1) {
                if(connected) item {
                    Column {
                        Text("Экологические мониторы",style=MaterialTheme.typography.titleMedium)
                        Text(readiness.ifBlank{"Ожидание PID 01"})
                        OutlinedButton(enabled=!readingCodes && !discovering && !connecting,onClick={
                            scope.launch {
                                codeOperation {
                                    monitors24="Чтение тестов…"
                                    monitors24=try{ inspect24{command(it)} }
                                    catch(e:CancellationException){throw e}
                                    catch(e:Exception){"Опрос прерван • "+e.javaClass.simpleName}
                                }
                            }
                        }){Text("Mode 06 и датчики O₂ • на стоянке")}
                        if(monitors24.isNotBlank()) Text(monitors24)
                    }
                }
            item {
                Card {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Bluetooth ELM327", style = MaterialTheme.typography.titleMedium)
                        ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = !expanded }) {
                            OutlinedTextField(
                                value = selected?.let { "${it.name ?: "Без имени"} (${it.address})" } ?: "Выбери сопряжённый адаптер",
                                onValueChange = {},
                                readOnly = true,
                                modifier = Modifier.menuAnchor().fillMaxWidth(),
                                label = { Text("Сопряжённое устройство")
                                }
                            )
                            ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                                devices.forEach { device ->
                                    DropdownMenuItem(
                                        text = { Text("${device.name ?: "Без имени"} (${device.address})") },
                                        enabled=!connected && !connecting, onClick = { selected = device; settings.edit().putString("device24",device.address).apply(); expanded = false }
                                    )
                                }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(enabled=!connected && !connecting, onClick = { loadPaired() }, modifier = Modifier.weight(1f)) { Text("Обновить список") }
                            Button(
                                onClick = { if (connected) disconnect() else connect() },
                                enabled = !connecting && (connected || selected != null),
                                modifier = Modifier.weight(1f)
                            ) { Text(if (connected) "Отключить" else if (connecting) "Подключение…" else "Подключить") }
                        }
                        Text("Состояние: $status")
                        Text("Bluetooth Classic SPP • ELM327 / совместимый vLinker. Протокол выбирает адаптер. Переключение MS-CAN не подтверждено.",style=MaterialTheme.typography.bodySmall) 
                        HorizontalDivider()
                        Text("Фоновая запись поездки",style=MaterialTheme.typography.titleMedium)
                        UpdateSwitch(settings)

                        Text("Обычное подключение и повторное соединение с ELM327 не запускают запись.",style=MaterialTheme.typography.bodySmall)
                        OutlinedButton(modifier=Modifier.fillMaxWidth(),enabled=selected!=null && !connecting && !readingCodes && !discovering,onClick={startRoad()}) { Text("Начать фоновую запись") }


                        Text("Запись продолжится при выключенном экране. После поездки выберите, сохранить ли её. При запуске записи текущая CSV-сессия завершается.",style=MaterialTheme.typography.bodySmall)
                        RoadExports(road.message)
                        HorizontalDivider()
                        Text("Мониторинг в реальном времени", style = MaterialTheme.typography.titleSmall)
                        if(connected) Text(if(linkNote.isBlank()) "Оценка связи • сбор 10 циклов…" else linkNote)
                        Text("Длительность цикла: ${if (pollDurationMs > 0) "$pollDurationMs мс" else "—"}")
                        Text("Последний ответ: ${if (lastSuccessfulPollAt > 0) java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date(lastSuccessfulPollAt)) else "нет данных"}")
                        Text("Успешные / ошибочные циклы: $successfulPolls / $failedPolls")
                        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Switch(checked = retryAllowed, onCheckedChange = {
                                retryAllowed = it
                                settings.edit().putBoolean("retryAllowed", it).apply()
                                reconnectEnabled = it && (connected || connecting)
                            })
                            Text("Переподключаться при обрыве")
                        }
                        if (reconnectEnabled && !connected && !connecting) Text("Повтор через ${3 shl retries.coerceAtMost(3)} с")
                        Text("Качество связи: $lastPollError", color = if (lastPollError == "Связь стабильна") androidx.compose.ui.graphics.Color(0xFF45D483) else MaterialTheme.colorScheme.secondary)
                        Text("Частота определяется временем ответа адаптера и ЭБУ; искусственное ускорение запросов может вызвать потери ответов.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                        OutlinedButton(enabled=connected && !connecting && !discovering && !readingCodes, onClick={
                            scope.launch {
                                codeOperation {
                                    val activeSocket = socket
                                    adapterCheck = "Проверка ELM327…"
                                    try {
                                        val id = command("ATI")
                                        val protocol = command("ATDPN")
                                        val supply = command("ATRV")
                                        val samples = mutableListOf<Pair<String,Long>>()
                                        repeat(5) {
                                            if (!connected || activeSocket !== socket) throw IOException("Соединение прервано")
                                            val response = command("ATI")
                                            samples.add(response to lastLatencyMs)
                                        }
                                        val vehicleTimes=mutableListOf<Long>()
                                        repeat(5) {
                                            if (!connected || activeSocket !== socket) throw IOException("Соединение прервано")
                                            val rpmReply=command("010C")
                                            if(decodeHexResponse(rpmReply,"41","0C").size>=2) vehicleTimes.add(lastLatencyMs)
                                        }
                                        if (connected && activeSocket === socket)
                                            adapterCheck = adapterReport(id,protocol,supply,samples)+"\n"+link33(vehicleTimes,5)
                                    } catch (e: CancellationException) { throw e }
                                    catch (e: Exception) { adapterCheck = "Проверка прервана: ${e.message}" }
                                }
                            }
                        }) { Text("Проверить ELM327") }
                        if (connected && adapterCheck.isNotBlank()) {
                            Text(adapterCheck)
                            Text("Задержка включает Bluetooth. Проверка не определяет подлинность чипа.", style=MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
            item {
                Card {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Коды неисправностей OBD-II", style = MaterialTheme.typography.titleMedium)
                        Text(dtcMessage, color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.bodySmall)
                        Text(freezeFrame, style = MaterialTheme.typography.bodySmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = {
                                scope.launch {
                                    codeOperation { try {
                                        collectCodes()
                                    } catch (e: Exception) { dtcMessage = "Ошибка чтения DTC: ${e.message}" } }
                                }
                            }, enabled = connected && !readingCodes && !discovering && !connecting, modifier = Modifier.weight(1f)) { Text("Прочитать") }
                            OutlinedButton(onClick = { showClearDtcDialog = true }, enabled = connected && !demoMode && !readingCodes && !discovering && !connecting, modifier = Modifier.weight(1f)) { Text("Сбросить") }
                        }
                        if (storedDtcs.isNotEmpty()) {
                            Text("Сохранённые ошибки", style = MaterialTheme.typography.labelLarge)
                            storedDtcs.forEach { Text(it) }
                        }
                        if (pendingDtcs.isNotEmpty()) {
                            Text("Ожидающие ошибки", style = MaterialTheme.typography.labelLarge)
                            pendingDtcs.forEach { Text(it) }
                        }
                        if (permanentDtcs.isNotEmpty()) {
                            Text("Постоянные ошибки (Mode 0A)", style = MaterialTheme.typography.labelLarge)
                            permanentDtcs.forEach { Text(it) }
                        }
                    }
                }
            }
            if (showClearDtcDialog) {
                item {
                    AlertDialog(
                        onDismissRequest = { showClearDtcDialog = false },
                        title = { Text("Сбросить ошибки ЭБУ?") },
                        text = { Text("Команда очистки удалит сохранённые диагностические коды и может сбросить данные стоп-кадра и готовности мониторов. Заглушите двигатель и включите зажигание. Приложение сохранит считанные коды и стоп-кадр в истории поездок перед сбросом.") },
                        confirmButton = {
                            TextButton(onClick = {
                                showClearDtcDialog = false
                                scope.launch {
                                    codeOperation { try {
                                        dtcMessage = clearStoredAndPendingDtcs()
                                    } catch (e: Exception) { dtcMessage = "Не удалось выполнить сброс: ${e.message}" } }
                                }
                            }) { Text("Подтвердить сброс") }
                        },
                        dismissButton = { TextButton(onClick = { showClearDtcDialog = false }) { Text("Отмена") } }
                    )
                }
            }
            item {
                Text("Параметры двигателя", style = MaterialTheme.typography.titleLarge)
                Text("Статистика фактических выборок (с момента запуска или сброса)")
                TextButton(onClick = { sampleStats = emptyMap() }) { Text("Сбросить статистику параметров") }
                val names = mapOf("rpm" to "Обороты, об/мин", "speed" to "Скорость, км/ч", "coolant" to "ОЖ, °C", "load" to "Нагрузка, %", "iat" to "Воздух, °C", "maf" to "ДМРВ, г/с", "throttle" to "Дроссель, %", "map" to "MAP, кПа", "stft" to "STFT, %", "ltft" to "LTFT, %", "timing" to "УОЗ, °", "adapterVoltage" to "ELM, В", "ecuVoltage" to "ЭБУ, В")
                sampleStats.forEach { (key, stats) ->
                    Text(names[key] ?: key, style = MaterialTheme.typography.labelLarge)
                    Text(String.format(java.util.Locale.US, "Мин %.2f | Сред %.2f | Макс %.2f | N=%d", stats.min, stats.mean, stats.max, stats.count), style = MaterialTheme.typography.bodySmall)
                }
                Text("Данные появятся после подключения и ответа ЭБУ.", color = MaterialTheme.colorScheme.secondary)
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DataTile("Обороты", rpm, "об/мин", Modifier.weight(1f))
                    DataTile("Скорость", speed, "км/ч", Modifier.weight(1f))
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DataTile("Охлаждающая жидкость", coolant, "", Modifier.weight(1f))
                    DataTile("Напряжение", voltage, "В", Modifier.weight(1f))
                }
            }
            item {
                Text("Расширенные параметры и оценка", style = MaterialTheme.typography.titleLarge)
                Text("Для Z6 указаны сервисные значения Mazda и отдельные ориентировочные диапазоны. Сравнение на холостом ходу доступно после подтверждения условий.", color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.bodySmall)
            }
            item {
                Card {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Дополнительные параметры OBD-II", style = MaterialTheme.typography.titleMedium)
                        Text("Подтверждённые ошибки (PID 01): " + (readings["confirmedCount"]?.toInt()?.toString() ?: "—"))
                        listOf(Triple("oilTemp","Температура масла двигателя","°C"),Triple("fuelPressure","Давление топлива (PID 0A)","кПа"),Triple("acceleratorD","Педаль акселератора D","%"),Triple("engineRuntime","Время работы двигателя","с"),Triple("distanceSinceClear","Пробег после сброса ошибок","км"),Triple("evapPurge","Продувка EVAP","%"),Triple("barometricPressure","Атмосферное давление","кПа"),Triple("ambientTemp","Наружная температура","°C")).forEach { (key,title,unit) ->
                            Text(title + ": " + (readings[key]?.let { String.format(java.util.Locale.US,"%.1f %s",it,unit) } ?: "Нет данных"))
                        }
                    }
                }
            }
            item {
                Card {
                    Column(Modifier.fillMaxWidth().padding(12.dp)) {
                        Text("Смесеобразование и история MIL",style=MaterialTheme.typography.titleMedium)
                        val loop = readings["fuelLoop"]?.toInt()
                        Text(fuelLoop(loop))
                        Text(when {
                            readings["fuelRate"] != null -> "Источник расхода: ЭБУ, PID 5E"
                            readings["fuelMaf"] != null -> "Расход оценён по MAF"
                            else -> "Нет актуальных данных расхода"
                        })
                        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Checkbox(checked=confirmedIdle,onCheckedChange={confirmedIdle=it},enabled=connected && speed=="0")
                            Text("Подтверждаю P/N, прогретый двигатель и выключенный кондиционер",modifier=Modifier.weight(1f))
                        }
                        if (confirmedIdle && speed=="0" && (readings["coolant"] ?: 0.0)>=80 && (readings["rpm"] ?: 0.0) in 550.0..1000.0)
                            Text(trimNote(readings["stft"],readings["ltft"],loop))
                        Text("Пробег с горящим CHECK: ${readings["milDistance"]?.toInt() ?: "—"} км")
                        Text("Прогревов после сброса: ${readings["warmUps"]?.toInt() ?: "—"}")
                    }
                }
            }
            items(referenceParameters) { parameter ->
                val value = readings[parameter.key]
                val warmIdle = confirmedIdle && connected && (rpm.toDoubleOrNull()?.let { it in 550.0..1000.0 } == true) && speed.toDoubleOrNull() == 0.0 && (coolant.removeSuffix(" °C").toDoubleOrNull()?.let { it >= 80.0 } == true)
                val eligible = when(parameter.key) {
                    "stft","ltft" -> warmIdle && readings["fuelLoop"] == 2.0
                    "rpm","load","maf","map","throttle","timing" -> warmIdle
                    "coolant" -> connected && (coolant.removeSuffix(" °C").toDoubleOrNull()?.let { it >= 80.0 } == true)
                    "ecuVoltage" -> connected && (rpm.toDoubleOrNull()?.let { it > 0 } == true)
                    else -> false
                }
                ParameterRow(parameter, value, eligible)
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { scope.launch { pollOnce() } },
                        enabled = connected,
                        modifier = Modifier.weight(1f)
                    ) { Text("Обновить данные") }
                    OutlinedButton(
                        onClick = {
                            if (liveJob == null) {
                                liveJob = scope.launch {
                                    while (isActive && connected) { pollOnce(); delay(1200) }
                                    liveJob = null
                                }
                            } else { liveJob?.cancel(); liveJob = null }
                        },
                        enabled = connected,
                        modifier = Modifier.weight(1f)
                    ) { Text(if (liveJob == null) "Live: Вкл." else "Остановить Live") }
                }
            }
            item {
                Card {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Поддерживаемые PID", style = MaterialTheme.typography.titleMedium)
                        Text(pidSupport)
                        HorizontalDivider()
                        Text("Журнал ELM327 (последние 40 ответов)", style = MaterialTheme.typography.titleMedium)
                        Text("Запросов ELM327: $requestCount | Завершено: $completedRequests")
                        Text("Ошибок транспорта: $transportFailures | NO DATA / пусто: $noDataCount")
                        Text("Последний ответ: $lastLatencyMs мс | Среднее: ${averageLatencyMs.toLong()} мс")
                        Text("Время включает Bluetooth и обработку ELM327, а не только ЭБУ.", fontSize = 11.sp)
                        TextButton(onClick = { rawHistory.clear();timing25.clear(); requestCount = 0; transportFailures = 0; noDataCount = 0; lastLatencyMs = 0; averageLatencyMs = 0.0; completedRequests = 0; exchangeLog = emptyList() }, enabled = !connected && !connecting) { Text("Сбросить статистику") }
                        exchangeLog.takeLast(40).forEach { Text(it, fontSize = 11.sp) }
                    }
                }
            }
            item {
                Card {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Журнал подключения", style = MaterialTheme.typography.titleMedium)
                        Text(log)
                    }
                }
            }
            item {
                Text(
                    "Прототип читает стандартные OBD-II параметры. Доступность данных зависит от ЭБУ и адаптера. Пока не выполняются сбросы ошибок, кодирование и сервисные процедуры.",
                    color = MaterialTheme.colorScheme.secondary,
                    style = MaterialTheme.typography.bodySmall
                )
            }
            } else {
                item { Text("Ошибки и неисправности", style = MaterialTheme.typography.titleLarge) }
                item { Text("Считай DTC во вкладке «Данные». Здесь появятся найденные коды и вероятные причины.", color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.bodySmall) }
                item {
                    Card {
                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Текущие коды ЭБУ", style = MaterialTheme.typography.titleMedium)
                            Text(if (demoMode && !connected) "Имитация кодов, не данные автомобиля" else dtcMessage, color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.bodySmall)
                            val allCodes = if (demoMode && !connected) {
                                when (demoScenario) {
                                    5 -> listOf("P0300" to "ДЕМО — двигатель")
                                    6 -> listOf("P0700" to "ДЕМО — АКПП")
                                    else -> emptyList()
                                }
                            } else (storedDtcs.map { it to "Сохранённая" } + pendingDtcs.map { it to "Ожидающая" } + permanentDtcs.map { it to "Постоянная" }).groupBy { it.first }.map { (code, entries) -> code to entries.map { it.second }.distinct().joinToString(" / ") }
                            if (allCodes.isEmpty()) Text(if (demoMode && !connected) "В этом сценарии ошибки не имитируются." else "Коды пока не считаны. Нажми «Прочитать» во вкладке «Диагностика».")
                            else allCodes.forEach { (code, state) ->
                                val info = dtcInfo(code)
                                HorizontalDivider()
                                Text("$code • $state", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                                Text(info.title)
                                Text("Возможные причины: " + info.causes, style = MaterialTheme.typography.bodySmall)
                                Text("Что проверить: " + info.checks, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
                item { Text("Справочник распространённых кодов", style = MaterialTheme.typography.titleLarge) }
                items(commonDtcCodes) { info ->
                    Card {
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(info.code, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                            Text(info.title)
                            Text("Возможные причины: " + info.causes, style = MaterialTheme.typography.bodySmall)
                            Text("Проверить: " + info.checks, color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VehicleModulesScreen(results: Map<String,String>, onExtended: () -> Unit, adapterConnected: Boolean, adapterStatus: String, pidSupport: String, ecuResponses: List<Pair<String, String>>, discoveryStatus: String, discovering: Boolean, onDiscover: () -> Unit, pcmResponding: Boolean, addressedResponses: List<Pair<String, String>>, onAddressScan: () -> Unit) {
    val modules = listOf(
        Triple("PCM / ECM", "Блок управления двигателем", true),
        Triple("TCM", "Блок управления АКПП", false),
        Triple("ABS / DSC", "Антиблокировочная система и стабилизация", false),
        Triple("EPS", "Электроусилитель рулевого управления", false),
        Triple("RCM / SRS", "Подушки безопасности и пассивная безопасность", false),
        Triple("BCM", "Кузовная электроника", false),
        Triple("IC", "Комбинация приборов", false),
        Triple("HVAC", "Климатическая установка", false),
        Triple("PDM", "Блок пассажирской двери", false),
        Triple("DDM", "Блок водительской двери", false)
    )
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Card {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text("Состояние диагностической связи", style = MaterialTheme.typography.titleMedium)
                Text(
                    if (adapterConnected) "ELM327: ПОДКЛЮЧЁН" else "ELM327: ОТКЛЮЧЁН",
                    color = if (adapterConnected) androidx.compose.ui.graphics.Color(0xFF45D483) else MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.titleSmall
                )
                Text("OBD-II Mode 01 (ответивший ЭБУ двигателя): ${if (adapterConnected) pidSupport else "нет соединения"}", style = MaterialTheme.typography.bodySmall)
                Text("Важно: подключение адаптера не означает, что все блоки автомобиля опрошены.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
            }
        }
        Text("Обнаружение отвечающих ЭБУ", style = MaterialTheme.typography.titleLarge)
        Card {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(discoveryStatus, style = MaterialTheme.typography.bodySmall)
                Button(onClick = onDiscover, enabled = adapterConnected && !discovering, modifier = Modifier.fillMaxWidth()) {
                    Text(if (discovering) "Идёт поиск…" else "Найти отвечающие ЭБУ")
                }
                if (ecuResponses.isEmpty()) {
                    Text("Пока нет подтверждённых ответивших адресов.", color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.bodySmall)
                } else {
                    ecuResponses.forEach { (address, description) ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(address, style = MaterialTheme.typography.titleSmall)
                            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                        }
                    }
                }
            }
        }
        Card {
            Column(Modifier.fillMaxWidth().padding(14.dp)) {
                Text("Адресный опрос OBD CAN 7E0–7E7")
                Button(onClick = onAddressScan, enabled = adapterConnected && !discovering) { Text("Проверить адреса") }
                addressedResponses.forEach { (id, result) -> Text("$id: $result") }
                Text("Только чтение стандартных PID; не является полным сканированием Mazda.", style = MaterialTheme.typography.bodySmall)
            }
        }
        Card {
            Column(Modifier.fillMaxWidth().padding(14.dp)) {
                Text("Коды DTC по адресам Mazda • UDS",style=MaterialTheme.typography.titleMedium)
                Text("Проверяйте на стоянке. Только чтение 19 01 FF и 19 02 FF. Назначение адресов предварительное. Блоки другой шины могут быть недоступны.",style=MaterialTheme.typography.bodySmall)
                Button(onClick=onExtended,enabled=adapterConnected && !discovering) { Text("Проверить 6 адресов") }
                if(adapterConnected && results.isNotEmpty()) Text(moduleSummary(results))
                moduleTargets.forEach { (name,id) ->
                    Text("$name · ${id.toString(16).uppercase()}  ${if (adapterConnected) results[name] ?: "—" else "—"}")
                }
                Text("Счётчик включает разные статусы ошибок. Отказ или молчание не означает неисправность.",style=MaterialTheme.typography.bodySmall)
            }
        }
        Text("Предварительный список систем Mazda 3 BL", style = MaterialTheme.typography.titleLarge)
        modules.forEach { (code, description, engine) ->
            Card {
                Row(
                    Modifier.fillMaxWidth().padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(code, style = MaterialTheme.typography.titleMedium)
                        Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                    }
                    val state = when {
                        !adapterConnected -> "ОТКЛЮЧЁН"
                        code in results -> results.getValue(code).let { if (it.startsWith("DTC:")) it.substringBefore("\n") else if(it.startsWith("Ответ NRC")) it.take(18) else "НЕТ СЧЁТЧИКА" }
                        engine && pcmResponding -> "OBD ОТВЕТ ЕСТЬ"
                        engine -> "НЕТ ДАННЫХ"
                        else -> "НЕ ОПРОШЕН"
                    }
                    val tint = when {
                        !adapterConnected -> MaterialTheme.colorScheme.error
                        engine && pcmResponding -> androidx.compose.ui.graphics.Color(0xFF45D483)
                        else -> androidx.compose.ui.graphics.Color(0xFFFFB74D)
                    }
                    Text(state, color = tint, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        Card {
            Text(
                "Кнопка поиска выполняет только стандартный OBD-II запрос 0100 с отображением CAN-заголовков. Найденный адрес означает лишь ответ на этот запрос; он не доказывает назначение блока. TCM, ABS/DSC, SRS, BCM и остальные системы требуют отдельного подтверждённого адресного протокола Mazda. «Не опрошен» не означает «неисправен» или «отключён».",
                Modifier.padding(14.dp),
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

// Dashboard redesign build trigger: 0.4.9
@Composable
private fun WarningGlyph(kind: String, caption: String, ink: androidx.compose.ui.graphics.Color) {
    Column(horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
        Canvas(Modifier.size(28.dp,24.dp)) {
            val w=size.width; val h=size.height; val sw=1.6.dp.toPx()
            fun line(x:Float,y:Float,xx:Float,yy:Float) = drawLine(ink,Offset(w*x,h*y),Offset(w*xx,h*yy),sw,StrokeCap.Round)
            fun rect(x:Float,y:Float,ww:Float,hh:Float) = drawRect(ink,Offset(w*x,h*y),androidx.compose.ui.geometry.Size(w*ww,h*hh),style=Stroke(sw))
            when(kind) {
                "engine" -> { rect(.22f,.30f,.58f,.48f); line(.32f,.18f,.65f,.18f); line(.48f,.18f,.48f,.30f); line(.12f,.40f,.12f,.68f); line(.12f,.54f,.22f,.54f); line(.80f,.40f,.92f,.40f); line(.92f,.40f,.92f,.68f); line(.92f,.68f,.80f,.68f) }
                "battery" -> { rect(.12f,.27f,.76f,.55f); line(.25f,.18f,.35f,.18f); line(.65f,.18f,.75f,.18f); line(.24f,.53f,.40f,.53f); line(.60f,.53f,.76f,.53f); line(.68f,.44f,.68f,.62f) }
                "oil" -> { rect(.20f,.40f,.44f,.36f); line(.20f,.42f,.08f,.30f); line(.64f,.40f,.91f,.24f); line(.91f,.24f,.64f,.66f); line(.32f,.28f,.52f,.28f); drawCircle(ink,w*.045f,Offset(w*.91f,h*.65f)) }
                else -> { drawCircle(ink,h*.35f,Offset(w*.5f,h*.5f),style=Stroke(sw)); if(kind=="gear") { line(.5f,.28f,.5f,.54f); drawCircle(ink,w*.035f,Offset(w*.5f,h*.67f)) } else { line(.12f,.27f,.07f,.5f); line(.07f,.5f,.12f,.73f); line(.88f,.27f,.93f,.5f); line(.93f,.5f,.88f,.73f); drawContext.canvas.nativeCanvas.drawText("ABS",w*.5f,h*.58f,android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color=ink.toArgb(); textAlign=android.graphics.Paint.Align.CENTER; textSize=h*.22f; typeface=android.graphics.Typeface.DEFAULT_BOLD }) } }
            }
        }
        Text(caption,color=ink,fontSize=10.sp)
    }
}

@Composable
private fun DashboardScreen(
    rangeKm: Int?, atf: Double?,
    connected: Boolean, demoMode: Boolean, onToggleDemo: () -> Unit,
    rpm: Double?, speed: Double?, coolant: Double?, voltage: Double?,
    load: Double?, throttle: Double?, fuelLevel: Double?, odometer: Double?, gear: String?,
    fuelRate: Double?, maf: Double?, demoFault: Int, mil: Boolean?, warningTemp: Float, warningVoltage: Float,
    brightness: Float, onBrightnessChange: (Float) -> Unit
) {
    val silver = androidx.compose.ui.graphics.Color(0xFFE7EBEF)
    val muted = androidx.compose.ui.graphics.Color(0xFF89939E)
    val red = androidx.compose.ui.graphics.Color(0xFFFF414A)
    val blue = androidx.compose.ui.graphics.Color(0xFF42A5F5)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (connected || demoMode) {
            if (coolant != null && coolant >= warningTemp) Text("Высокая температура ОЖ: ${coolant.toInt()} °C", color = MaterialTheme.colorScheme.error)
            if (voltage != null && voltage < warningVoltage) Text("Низкое измеренное напряжение: $voltage В", color = MaterialTheme.colorScheme.error)
            if (rpm == null && speed == null && coolant == null) Text("Нет основных данных OBD", color = MaterialTheme.colorScheme.error)
        }
        Card(
            colors = CardDefaults.cardColors(containerColor = androidx.compose.ui.graphics.Color(0xFF080B10)),
            shape = androidx.compose.foundation.shape.RoundedCornerShape(22.dp)
        ) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Text("MAZDA 3", color = silver, style = MaterialTheme.typography.labelLarge, letterSpacing = 3.sp)
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.size(7.dp).background(if (connected) androidx.compose.ui.graphics.Color(0xFF45D483) else if (demoMode) androidx.compose.ui.graphics.Color(0xFFFFB74D) else muted, androidx.compose.foundation.shape.CircleShape))
                        Text(if (connected) "OBD" else if (demoMode) "ДЕМО ВКЛ" else "OFFLINE", color = if (connected) androidx.compose.ui.graphics.Color(0xFF45D483) else if (demoMode) androidx.compose.ui.graphics.Color(0xFFFFB74D) else muted, style = MaterialTheme.typography.labelSmall)
                        TextButton(onClick = onToggleDemo, enabled = !connected, contentPadding = PaddingValues(horizontal = 5.dp, vertical = 0.dp)) {
                            Text(if (demoMode) "СТОП" else "ДЕМО", color = androidx.compose.ui.graphics.Color(0xFFFFB74D), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
                androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(1.dp)) { drawLine(silver.copy(alpha = 0.22f), Offset.Zero, Offset(size.width, 0f), 1.dp.toPx()) }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    WarningGlyph("engine", if(mil == null) "CHECK ?" else "CHECK", if(mil == true) androidx.compose.ui.graphics.Color(0xFFFFB74D) else muted)
                    WarningGlyph("gear", "АКПП", if(demoFault == 6) red else muted)
                    WarningGlyph("abs", "ABS ?", muted)
                    WarningGlyph("oil", "МАСЛО ?", muted)
                    WarningGlyph("battery", "АКБ", if(voltage != null && voltage < warningVoltage) red else muted)
                }
                Text("? — нет данных. АКБ — порог напряжения.", color = muted, fontSize = 10.sp)
                val consumption = instantFuelDisplay(fuelRate, maf, rpm, speed)
                MazdaIntegratedCluster(
                    rangeKm = rangeKm, atf = atf,
                    rpm = rpm, speed = speed, coolant = coolant, fuelLevel = fuelLevel,
                    odometer = odometer, gear = gear, brightness = brightness, consumption = consumption,
                    modifier = Modifier.fillMaxWidth().height(390.dp), demoSweep = demoMode && !connected
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    OemMiniValue("НАПРЯЖЕНИЕ", voltage?.let { String.format(java.util.Locale.US, "%.1f V", it) } ?: "—")
                    OemMiniValue("НАГРУЗКА", load?.let { "${it.toInt()}%" } ?: "—")
                    OemMiniValue("ДРОССЕЛЬ", throttle?.let { "${it.toInt()}%" } ?: "—")
                }
                Text("Комбинация приборов в стиле Mazda 3 BL рестайлинг • «—» — параметр недоступен", color = muted, style = MaterialTheme.typography.labelSmall)
            }
        }
        Card {
            Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Яркость подсветки", style = MaterialTheme.typography.labelLarge)
                    Text("${(brightness * 100).toInt()}%", style = MaterialTheme.typography.labelLarge)
                }
                Slider(value = brightness, onValueChange = onBrightnessChange, valueRange = 0.35f..1.0f)
            }
        }
        val coolantWarning = when {
            coolant == null -> null
            coolant >= 115.0 -> "КРИТИЧЕСКИЙ ПЕРЕГРЕВ: ${coolant.toInt()} °C. Безопасно остановись и заглуши двигатель."
            coolant >= 105.0 -> "Высокая температура ОЖ: ${coolant.toInt()} °C. Проверь систему охлаждения."
            else -> null
        }
        val voltageWarning = when {
            voltage == null -> null
            voltage < 11.8 -> "Низкое напряжение: ${String.format(java.util.Locale.US, "%.1f", voltage)} В."
            voltage > 15.0 -> "Повышенное напряжение: ${String.format(java.util.Locale.US, "%.1f", voltage)} В."
            else -> null
        }
        if (coolantWarning != null || voltageWarning != null) {
            Card(colors = CardDefaults.cardColors(containerColor = androidx.compose.ui.graphics.Color(0xFF5A2024))) {
                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("ВНИМАНИЕ", color = androidx.compose.ui.graphics.Color(0xFFFFD6D6), style = MaterialTheme.typography.titleMedium)
                    coolantWarning?.let { Text(it, color = androidx.compose.ui.graphics.Color.White) }
                    voltageWarning?.let { Text(it, color = androidx.compose.ui.graphics.Color.White) }
                }
            }
        }
    }
}

@Composable
internal fun MazdaIntegratedCluster(
    rangeKm: Int?, atf: Double?,
    rpm: Double?, speed: Double?, coolant: Double?, fuelLevel: Double?, odometer: Double?, gear: String?,
    brightness: Float, consumption: String, modifier: Modifier = Modifier, demoSweep: Boolean = false
) {
    val prefs25=androidx.compose.ui.platform.LocalContext.current.getSharedPreferences("diagnostic_settings",0)
    var theme25 by remember{mutableIntStateOf(prefs25.getInt("skin25",0))}
    DisposableEffect(prefs25){
        val listener=android.content.SharedPreferences.OnSharedPreferenceChangeListener{p,k->if(k=="skin25")theme25=p.getInt("skin25",0)}
        prefs25.registerOnSharedPreferenceChangeListener(listener)
        onDispose{prefs25.unregisterOnSharedPreferenceChangeListener(listener)}
    }
    val color25=when(theme25){1->android.graphics.Color.rgb(138,222,255);2->android.graphics.Color.rgb(255,199,108);else->android.graphics.Color.rgb(244,247,250)}
    val sweep = remember { androidx.compose.animation.core.Animatable(0f) }
    var sweeping by remember { mutableStateOf(false) }
    LaunchedEffect(demoSweep) {
        if (demoSweep) {
            sweeping = true
            try {
                sweep.snapTo(0f)
                sweep.animateTo(1f, tween(650))
                sweep.animateTo(0f, tween(650))
            } finally { sweeping = false }
        } else sweeping = false
    }
    // Critically damped springs interpolate incoming OBD samples smoothly without needle overshoot.
    val rpmProgress = animateFloatAsState(((rpm ?: 0.0) / 8000.0).coerceIn(0.0, 1.0).toFloat(), animationSpec = androidx.compose.animation.core.spring(dampingRatio = 1f, stiffness = 145f), label = "rpm-needle")
    val speedProgress = animateFloatAsState(((speed ?: 0.0) / 240.0).coerceIn(0.0, 1.0).toFloat(), animationSpec = androidx.compose.animation.core.spring(dampingRatio = 1f, stiffness = 120f), label = "speed-needle")
    val coolantProgress = animateFloatAsState((((coolant ?: -20.0) + 20.0) / 150.0).coerceIn(0.0, 1.0).toFloat(), animationSpec = tween(500), label = "coolant-gauge")
    val fuelProgress = animateFloatAsState(((fuelLevel ?: 0.0) / 100.0).coerceIn(0.0, 1.0).toFloat(), animationSpec = tween(500), label = "fuel-gauge")

    val light=animateFloatAsState(brightness,animationSpec=tween(300),label="cluster-light")
    Canvas(modifier.graphicsLayer { alpha = light.value }) {
        val w = size.width
        val h = size.height
        val silver = androidx.compose.ui.graphics.Color(color25)
        val dim = androidx.compose.ui.graphics.Color(0xFF89939E)
        val white = androidx.compose.ui.graphics.Color(color25)
        val red = androidx.compose.ui.graphics.Color(0xFFFF414A)
        val blue = androidx.compose.ui.graphics.Color(0xFF42A5F5)
        val native = drawContext.canvas.nativeCanvas

        fun paint(color: Int, px: Float, bold: Boolean = false, align: android.graphics.Paint.Align = android.graphics.Paint.Align.CENTER) =
            android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                this.color = color
                textAlign = align
                textSize = px
                typeface = android.graphics.Typeface.create("sans-serif-condensed", if (bold) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
                setShadowLayer(px * 0.045f, 0f, 0f, color)
            }
        fun label(text: String, x: Float, y: Float, px: Float, color: Int, bold: Boolean = false) {
            native.drawText(text, x, y, paint(color, px, bold))
        }
        val metal = listOf(Color(0xFF52606C), Color(0xFFE7EEF3), Color(0xFF6D7985),
            Color(0xFF303A43), Color(0xFF9BA8B4), Color(0xFFF9FCFF), Color(0xFF52606C))
        fun bezel(center: Offset, r: Float) {
            drawCircle(Color(0xFF010203), r * 1.10f, center)
            drawCircle(Brush.sweepGradient(metal, center), r * 1.045f, center, style = Stroke(r * 0.068f))
            drawCircle(white.copy(alpha = 0.55f), r * 1.078f, center, style = Stroke(r * 0.008f))
            drawCircle(Color(0xFF475360), r * 1.008f, center, style = Stroke(r * 0.014f))
        }
        fun litNeedle(cx: Float, cy: Float, r: Float, progress: Float, tailLength: Float) {
            val a = Math.toRadians(135.0 + 270.0 * progress)
            val axis = Offset(cos(a).toFloat(), sin(a).toFloat())
            val center = Offset(cx, cy)
            val tip = center + axis * (r * 0.65f)
            val tail = center - axis * (r * tailLength)
            val side = Offset(-axis.y, axis.x) * (r * 0.036f)
            val blade = androidx.compose.ui.graphics.Path().apply {
                moveTo(tip.x, tip.y)
                lineTo(center.x + side.x, center.y + side.y)
                lineTo(tail.x, tail.y)
                lineTo(center.x - side.x, center.y - side.y)
                close()
            }
            drawLine(red.copy(alpha = 0.07f), tail, tip, r * 0.115f, StrokeCap.Round)
            drawLine(red.copy(alpha = 0.21f), tail, tip, r * 0.070f, StrokeCap.Round)
            drawPath(blade, Brush.linearGradient(listOf(Color(0xFF8A0713), red, Color(0xFFFFD1C0),
                Color(0xFFFF3039), Color(0xFFA5081B)), center - side, center + side))
            drawLine(Color(0xFFFFA69A), center, tip, r * 0.009f, StrokeCap.Round)
            drawCircle(Color(0xFF090B0E), r * 0.095f, center)
            drawCircle(Brush.sweepGradient(metal, center), r * 0.073f, center)
            drawCircle(Color(0xFF222A33), r * 0.043f, center)
        }
        fun gauge(cx: Float, cy: Float, r: Float, progress: Float, tach: Boolean, valid: Boolean) {
            bezel(Offset(cx, cy), r)
            drawCircle(
                brush = androidx.compose.ui.graphics.Brush.radialGradient(
                    listOf(androidx.compose.ui.graphics.Color(0xFF151719), androidx.compose.ui.graphics.Color(0xFF08090B), androidx.compose.ui.graphics.Color(0xFF030508)),
                    Offset(cx - r * 0.18f, cy - r * 0.22f), r * 1.25f
                ), radius = r, center = Offset(cx, cy)
            )
            drawArc(white.copy(alpha = 0.22f), 135f, 270f, false, Offset(cx-r*0.68f,cy-r*0.68f), androidx.compose.ui.geometry.Size(r*1.36f,r*1.36f), style=Stroke(r*0.018f))
            val ticks = if (tach) 40 else 48
            val majorStep = if (tach) 5 else 4
            for (i in 0..ticks) {
                val angle = Math.toRadians(135.0 + 270.0 * i / ticks)
                val major = i % majorStep == 0
                val high = tach && i >= 33
                val inner = r * if (major) 0.53f else 0.62f
                val outer = r * 0.68f
                val p1 = Offset(cx + cos(angle).toFloat()*inner, cy + sin(angle).toFloat()*inner)
                val p2 = Offset(cx + cos(angle).toFloat()*outer, cy + sin(angle).toFloat()*outer)
                drawLine(if (high) red else silver.copy(alpha=if (major) 1f else 0.68f), p1, p2, if (major) 1.8.dp.toPx() else 0.85.dp.toPx(), StrokeCap.Round)
                if (major) {
                    val n = if (tach) (i/majorStep).toString() else ((i/majorStep)*20).toString()
                    // Keep the three-digit speed labels clear of the bezel and tick tips.
                    val lr = r * 0.852f
                    val ink = if (high) android.graphics.Color.rgb(255,75,82) else color25
                    val numberPaint = paint(ink, r * (if (tach) 0.200f else 0.170f), true)
                    numberPaint.setShadowLayer(r*0.023f,0f,0f,if(high) 0x77FF3030 else 0x66D5E9FF)
                    val limit = r * 0.245f
                    val widthPx = numberPaint.measureText(n)
                    if (widthPx > limit) numberPaint.textScaleX = limit / widthPx
                    val bounds = android.graphics.Rect()
                    numberPaint.getTextBounds(n, 0, n.length, bounds)
                    native.drawText(n, cx + cos(angle).toFloat() * lr,
                        cy + sin(angle).toFloat() * lr - bounds.exactCenterY(), numberPaint)
                }
            }
            if (tach) drawArc(red, 135f+270f*0.825f, 270f*0.175f, false, Offset(cx-r*0.73f,cy-r*0.73f), androidx.compose.ui.geometry.Size(r*1.46f,r*1.46f), style=Stroke(r*0.035f))
            if (valid) litNeedle(cx, cy, r, progress, 0.17f)
            else drawCircle(dim, r * 0.063f, Offset(cx, cy))
        }
        fun miniGauge(cx: Float, cy: Float, r: Float, progress: Float, isTemp: Boolean, valid: Boolean) {
            bezel(Offset(cx, cy), r)
            drawCircle(androidx.compose.ui.graphics.Color(0xFF0B1016),r,Offset(cx,cy))
            // Coolant scale gets distinct cold and overheating bands, matching the main tachometer redline.
            if (isTemp) {
                drawArc(blue,135f,144f,false,Offset(cx-r*0.70f,cy-r*0.70f),
                    androidx.compose.ui.geometry.Size(r*1.40f,r*1.40f),style=Stroke(r*0.065f,cap=StrokeCap.Round))
                drawArc(red,369f,36f,false,Offset(cx-r*0.70f,cy-r*0.70f),
                    androidx.compose.ui.geometry.Size(r*1.40f,r*1.40f),style=Stroke(r*0.065f,cap=StrokeCap.Round))
            } else {
                drawArc(white.copy(alpha=0.55f),135f,270f,false,Offset(cx-r*0.70f,cy-r*0.70f),
                    androidx.compose.ui.geometry.Size(r*1.40f,r*1.40f),style=Stroke(r*0.035f))
            }
            val divisions = if (isTemp) 30 else 10
            for(i in 0..divisions) {
                val a=Math.toRadians(135.0+270.0*i/divisions)
                val temperature = -20 + i*5
                val major = if (isTemp) i%4==0 || i==divisions else true
                val color=if(isTemp && temperature<60) blue else if(isTemp && temperature>=110) red else silver
                val inner = r * if (major) 0.55f else 0.62f
                val p1=Offset(cx+cos(a).toFloat()*inner,cy+sin(a).toFloat()*inner)
                val p2=Offset(cx+cos(a).toFloat()*r*0.70f,cy+sin(a).toFloat()*r*0.70f)
                drawLine(color,p1,p2,if(major) r*0.035f else r*0.016f,StrokeCap.Round)
            }
            val scaleValues = if (isTemp) listOf(-20, 0, 20, 40, 60, 80, 100, 120, 130) else (0..100 step 10).toList()
            scaleValues.forEach { value ->
                val fraction = if (isTemp) (value + 20) / 150.0 else value / 100.0
                val angle = Math.toRadians(135.0 + 270.0 * fraction)
                val labelRadius = r * 0.88f
                val ink = if (isTemp && value < 60) android.graphics.Color.rgb(66,165,245) else if (isTemp && value >= 110) android.graphics.Color.rgb(255,65,74) else android.graphics.Color.WHITE
                label(if (isTemp) value.toString() else "$value%", cx + cos(angle).toFloat()*labelRadius, cy + sin(angle).toFloat()*labelRadius+r*0.065f, r*(if(isTemp) 0.16f else 0.15f), ink, true)
            }
            if (valid) litNeedle(cx, cy, r, progress, 0.09f)
            else drawCircle(dim, r * 0.063f, Offset(cx, cy))
        }

        // One continuous OEM-style binnacle: outer shell, recessed instrument cavity and lower bridge.
        drawRoundRect(
            brush = androidx.compose.ui.graphics.Brush.verticalGradient(
                listOf(androidx.compose.ui.graphics.Color(0xFF46515D), androidx.compose.ui.graphics.Color(0xFF171E26), androidx.compose.ui.graphics.Color(0xFF05070A))
            ), size = size, cornerRadius = androidx.compose.ui.geometry.CornerRadius(22.dp.toPx())
        )
        drawRoundRect(androidx.compose.ui.graphics.Color(0xFFB8C2CC).copy(alpha = 0.52f), size = size,
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(22.dp.toPx()), style = Stroke(1.4.dp.toPx()))
        val cavity = androidx.compose.ui.geometry.CornerRadius(18.dp.toPx())
        drawRoundRect(
            brush = androidx.compose.ui.graphics.Brush.verticalGradient(
                listOf(androidx.compose.ui.graphics.Color(0xFF080C11), androidx.compose.ui.graphics.Color(0xFF020407), androidx.compose.ui.graphics.Color(0xFF111820))
            ), topLeft = Offset(w*0.025f,h*0.035f),
            size = androidx.compose.ui.geometry.Size(w*0.95f,h*0.93f), cornerRadius = cavity
        )
        drawRoundRect(androidx.compose.ui.graphics.Color(0xFF78838E).copy(alpha=0.32f),
            topLeft = Offset(w*0.025f,h*0.035f), size = androidx.compose.ui.geometry.Size(w*0.95f,h*0.93f),
            cornerRadius = cavity, style = Stroke(1.dp.toPx()))

        val layout = ClusterLayout(w, h)
        val mainY = layout.mainY
        val mainR = layout.mainR
        val left = layout.left
        val right = w - left
        gauge(left, mainY, mainR, if(sweeping) sweep.value else rpmProgress.value, true, sweeping || rpm != null)
        gauge(right, mainY, mainR, if(sweeping) sweep.value else speedProgress.value, false, sweeping || speed != null)
        label("×1000 об/мин", left, mainY+mainR*0.52f, mainR*0.132f, android.graphics.Color.LTGRAY, true)
        label("км/ч", right, mainY+mainR*0.52f, mainR*0.158f, android.graphics.Color.LTGRAY, true)

        val boxWidth = layout.displayWidth
        val origin = Offset((w-boxWidth)/2, h*0.115f)
        val panel = androidx.compose.ui.geometry.Size(boxWidth, h*(if(layout.wide) 0.77f else 0.366f))
        val corner = androidx.compose.ui.geometry.CornerRadius(7.dp.toPx())
        drawRoundRect(Brush.verticalGradient(listOf(Color(0xFF18212B),Color(0xFF030609),Color(0xFF101820)),
            origin.y, origin.y+panel.height), origin, panel, corner)
        drawRoundRect(Brush.verticalGradient(metal, origin.y, origin.y+panel.height),
            origin, panel, corner, style=Stroke(1.dp.toPx()))
        fun displayText(value: String, y: Float, scale: Float, ink: Int, room: Float = boxWidth*0.90f) {
            val p = paint(ink, mainR*scale, true)
            val measured = p.measureText(value)
            if (measured > room) p.textSize *= room / measured
            native.drawText(value, w*0.5f, h*(if(layout.wide) 0.17f+(y-0.155f)*1.48f else y), p)
        }
        val muted = android.graphics.Color.rgb(181,198,214)
        displayText(if (sweeping) "ТЕСТ" else atf?.let { "ATF ${it.toInt()}°C" } ?: "MAZDA", 0.185f, 0.165f, muted)
        displayText(gear ?: "—", 0.305f, 0.365f, android.graphics.Color.WHITE)
        drawLine(dim.copy(alpha=0.46f), Offset(w/2-boxWidth*0.36f,h*(if(layout.wide) 0.441f else 0.338f)),
            Offset(w/2+boxWidth*0.36f,h*(if(layout.wide) 0.441f else 0.338f)), 1f)
        displayText("ОДОМЕТР", 0.385f, 0.113f, muted)
        val odoText = odometer?.let{String.format(java.util.Locale.US,"%.0f км",it)} ?: "— км"
        displayText(odoText, 0.448f, 0.157f, android.graphics.Color.WHITE)
        displayText(if(layout.wide) "РАСХОД" else "МГНОВЕННЫЙ РАСХОД", 0.529f, 0.126f, muted, if(layout.wide) boxWidth*0.88f else w*0.36f)
        displayText(consumption, 0.586f, 0.236f, android.graphics.Color.WHITE, if(layout.wide) boxWidth*0.92f else w*0.34f)
        val miniY = layout.miniY
        val miniR = layout.miniR
        val tempX = layout.tempX
        val fuelX = w - tempX
        miniGauge(tempX,miniY,miniR,if(sweeping) sweep.value else coolantProgress.value,true,sweeping || coolant != null)
        miniGauge(fuelX,miniY,miniR,if(sweeping) sweep.value else fuelProgress.value,false,sweeping || fuelLevel != null)
        label(coolant?.let{"${it.toInt()}°C"}?:"ОЖ",tempX,miniY+miniR*1.55f,miniR*0.30f,when{coolant==null->android.graphics.Color.LTGRAY;coolant<60->android.graphics.Color.rgb(66,165,245);coolant>=110->android.graphics.Color.rgb(255,65,74);else->android.graphics.Color.LTGRAY},true)
        label(fuelLevel?.let{"${it.toInt()}%"}?:"ТОПЛИВО",fuelX,miniY+miniR*(if (rangeKm == null) 1.55f else 1.36f),miniR*(if (rangeKm == null) 0.30f else 0.255f),android.graphics.Color.LTGRAY,true)
        if (rangeKm != null) label("≈ $rangeKm км",fuelX,miniY+miniR*1.60f,miniR*0.205f,muted,true)
    }
}

@Composable
private fun OemMazdaGauge(label: String, value: Double?, maximum: Double, majorDivisions: Int, modifier: Modifier, brightness: Float, tachometer: Boolean) {
    val progress = animateFloatAsState(((value ?: 0.0) / maximum).coerceIn(0.0, 1.0).toFloat(), animationSpec = tween(500), label = label).value
    val number = androidx.compose.animation.core.animateIntAsState(value?.toInt() ?: 0, animationSpec = tween(450), label = "$label-value").value
    Column(modifier.graphicsLayer { alpha = brightness }, horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Canvas(Modifier.fillMaxWidth().aspectRatio(1f)) {
            val cx = size.width / 2f
            val cy = size.height / 2f
            val radius = size.minDimension * 0.455f
            val stroke = size.minDimension * 0.026f
            drawCircle(androidx.compose.ui.graphics.Brush.radialGradient(listOf(androidx.compose.ui.graphics.Color(0xFF303943), androidx.compose.ui.graphics.Color(0xFF10151B), androidx.compose.ui.graphics.Color(0xFF020305)), Offset(cx, cy), radius * 1.18f), radius * 1.18f, Offset(cx, cy))
            drawCircle(androidx.compose.ui.graphics.Brush.linearGradient(listOf(androidx.compose.ui.graphics.Color(0xFFE0E4E8), androidx.compose.ui.graphics.Color(0xFF555D66), androidx.compose.ui.graphics.Color(0xFFD8DDE2))), radius * 1.04f, Offset(cx, cy), style = Stroke(stroke * 2.2f))
            drawCircle(androidx.compose.ui.graphics.Color(0xFF030507), radius * 0.99f, Offset(cx, cy))
            drawCircle(androidx.compose.ui.graphics.Color(0xFF111820), radius * 0.91f, Offset(cx, cy))
            drawArc(androidx.compose.ui.graphics.Color(0xFF4A2228), 135f, 270f, false, Offset(cx-radius*0.82f, cy-radius*0.82f), androidx.compose.ui.geometry.Size(radius*1.64f, radius*1.64f), style = Stroke(stroke * 0.65f))
            val totalTicks = majorDivisions * 5
            for (i in 0..totalTicks) {
                val angle = Math.toRadians(135.0 + 270.0 * i / totalTicks)
                val major = i % 5 == 0
                val outer = radius * 0.88f
                val inner = radius * if (major) 0.72f else 0.80f
                val p1 = Offset(cx + kotlin.math.cos(angle).toFloat() * inner, cy + kotlin.math.sin(angle).toFloat() * inner)
                val p2 = Offset(cx + kotlin.math.cos(angle).toFloat() * outer, cy + kotlin.math.sin(angle).toFloat() * outer)
                val redZone = tachometer && i >= totalTicks * 0.78
                drawLine(if (redZone) androidx.compose.ui.graphics.Color(0xFFFF414A) else androidx.compose.ui.graphics.Color(0xFFE5E8EB), p1, p2, if (major) 1.8.dp.toPx() else 0.8.dp.toPx(), StrokeCap.Round)
            }
            val native = drawContext.canvas.nativeCanvas
            val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.rgb(255, 74, 82)
                textAlign = android.graphics.Paint.Align.CENTER
                textSize = radius * 0.135f
                typeface = android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.BOLD)
            }
            for (i in 0..majorDivisions) {
                val angle = Math.toRadians(135.0 + 270.0 * i / majorDivisions)
                val textRadius = radius * 0.62f
                val x = cx + kotlin.math.cos(angle).toFloat() * textRadius
                val y = cy + kotlin.math.sin(angle).toFloat() * textRadius + paint.textSize * 0.34f
                native.drawText(if (tachometer) "$i" else "${i * 20}", x, y, paint)
            }
            val needleAngle = Math.toRadians(135.0 + 270.0 * progress)
            val tip = Offset(cx + kotlin.math.cos(needleAngle).toFloat() * radius * 0.66f, cy + kotlin.math.sin(needleAngle).toFloat() * radius * 0.66f)
            val tail = Offset(cx - kotlin.math.cos(needleAngle).toFloat() * radius * 0.13f, cy - kotlin.math.sin(needleAngle).toFloat() * radius * 0.13f)
            drawLine(androidx.compose.ui.graphics.Color(0xFFFF343D).copy(alpha = 0.22f), tail, tip, 6.dp.toPx(), StrokeCap.Round)
            drawLine(androidx.compose.ui.graphics.Color(0xFFFF5961), tail, tip, 2.4.dp.toPx(), StrokeCap.Round)
            drawCircle(androidx.compose.ui.graphics.Color(0xFFBFC6CE), radius * 0.075f, Offset(cx, cy))
            drawCircle(androidx.compose.ui.graphics.Color(0xFF272E36), radius * 0.043f, Offset(cx, cy))
        }
        Text(if (value == null) "—" else String.format(java.util.Locale.US, "%,d", number), color = androidx.compose.ui.graphics.Color.White, style = MaterialTheme.typography.titleLarge)
        Text(label, color = androidx.compose.ui.graphics.Color(0xFFFF6269), style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun OemMiniValue(
    title: String,
    value: String,
    valueColor: androidx.compose.ui.graphics.Color = androidx.compose.ui.graphics.Color(0xFFE5E9ED),
    temperature: Double? = null
) {
    Column(horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, color = androidx.compose.ui.graphics.Color(0xFF89939E), style = MaterialTheme.typography.labelSmall)
        Text(value, color = valueColor, style = MaterialTheme.typography.bodySmall)
        if (temperature != null) {
            Canvas(Modifier.width(58.dp).height(5.dp)) {
                val segments = 15
                val gap = 1.dp.toPx()
                val segmentWidth = (size.width - gap * (segments - 1)) / segments
                for (i in 0 until segments) {
                    val zoneColor = when {
                        i < 6 -> androidx.compose.ui.graphics.Color(0xFF42A5F5)
                        i < 12 -> androidx.compose.ui.graphics.Color(0xFFE5E9ED)
                        else -> androidx.compose.ui.graphics.Color(0xFFFF414A)
                    }
                    drawRoundRect(
                        color = zoneColor.copy(alpha = 0.9f),
                        topLeft = Offset(i * (segmentWidth + gap), 0f),
                        size = androidx.compose.ui.geometry.Size(segmentWidth, size.height),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2)
                    )
                }
                val markerX = ((temperature + 20.0) / 150.0).coerceIn(0.0, 1.0).toFloat() * size.width
                drawLine(
                    color = androidx.compose.ui.graphics.Color.White,
                    start = Offset(markerX, -1.dp.toPx()),
                    end = Offset(markerX, size.height + 1.dp.toPx()),
                    strokeWidth = 2.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
        }
    }
}

@Composable
private fun AnimatedGauge(title: String, value: Double?, maximum: Double, unit: String, modifier: Modifier, accent: androidx.compose.ui.graphics.Color) {
    val target = ((value ?: 0.0) / maximum).coerceIn(0.0, 1.0).toFloat()
    val animated = animateFloatAsState(targetValue = target, animationSpec = tween(900), label = title).value
    val displayValue = androidx.compose.animation.core.animateIntAsState(
        targetValue = value?.toInt() ?: 0,
        animationSpec = tween(700),
        label = "$title-value"
    ).value
    Card(modifier, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 13.dp),
            horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(title.uppercase(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary, minLines = 2)
            Canvas(Modifier.fillMaxWidth().height(136.dp)) {
                val stroke = size.minDimension * 0.078f
                val diameter = size.minDimension - stroke * 2.35f
                val topLeft = Offset((size.width - diameter) / 2f, (size.height - diameter) / 2f)
                val arcSize = androidx.compose.ui.geometry.Size(diameter, diameter)
                val center = Offset(size.width / 2f, size.height / 2f)

                // Мягкое свечение за шкалой и тёмная внутренняя поверхность циферблата.
                drawCircle(
                    brush = androidx.compose.ui.graphics.Brush.radialGradient(
                        colors = listOf(accent.copy(alpha = 0.15f), accent.copy(alpha = 0.025f), androidx.compose.ui.graphics.Color.Transparent),
                        center = center, radius = diameter * 0.62f
                    ),
                    radius = diameter * 0.62f, center = center
                )
                drawCircle(
                    color = androidx.compose.ui.graphics.Color(0xFF171D26),
                    radius = diameter * 0.405f, center = center
                )
                drawArc(
                    color = androidx.compose.ui.graphics.Color(0xFF303946),
                    startAngle = 135f, sweepAngle = 270f, useCenter = false,
                    topLeft = topLeft, size = arcSize,
                    style = Stroke(width = stroke * 1.25f, cap = StrokeCap.Round)
                )

                // 31 рисka, включая удлинённые основные деления и красную зону тахометра.
                for (i in 0..30) {
                    val angle = Math.toRadians(135.0 + i * 9.0)
                    val outer = diameter * 0.61f
                    val major = i % 5 == 0
                    val inner = if (major) diameter * 0.475f else diameter * 0.535f
                    val p1 = Offset(center.x + cos(angle).toFloat() * inner, center.y + sin(angle).toFloat() * inner)
                    val p2 = Offset(center.x + cos(angle).toFloat() * outer, center.y + sin(angle).toFloat() * outer)
                    val redZone = title.contains("Обороты", ignoreCase = true) && i >= 25
                    val tickColor = when {
                        redZone -> androidx.compose.ui.graphics.Color(0xFFFF5252)
                        i <= animated * 30f -> accent
                        else -> androidx.compose.ui.graphics.Color(0xFF788391).copy(alpha = 0.72f)
                    }
                    drawLine(
                        color = tickColor,
                        start = p1, end = p2,
                        strokeWidth = if (major) 2.5.dp.toPx() else 1.25.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }

                // Светящийся активный сектор.
                drawArc(
                    color = accent.copy(alpha = 0.13f),
                    startAngle = 135f, sweepAngle = 270f * animated,
                    useCenter = false, topLeft = topLeft, size = arcSize,
                    style = Stroke(width = stroke * 2.1f, cap = StrokeCap.Round)
                )
                drawArc(
                    color = accent.copy(alpha = 0.95f),
                    startAngle = 135f, sweepAngle = 270f * animated,
                    useCenter = false, topLeft = topLeft, size = arcSize,
                    style = Stroke(width = stroke, cap = StrokeCap.Round)
                )

                // Стрелка с контрастным основанием и металлической центральной втулкой.
                val angle = Math.toRadians(135.0 + 270.0 * animated)
                val needleRadius = diameter * 0.37f
                val needleEnd = Offset(
                    center.x + cos(angle).toFloat() * needleRadius,
                    center.y + sin(angle).toFloat() * needleRadius
                )
                drawLine(
                    color = accent.copy(alpha = 0.20f), start = center, end = needleEnd,
                    strokeWidth = stroke * 2.0f, cap = StrokeCap.Round
                )
                drawLine(
                    color = androidx.compose.ui.graphics.Color(0xFFE7EDF5),
                    start = center, end = needleEnd,
                    strokeWidth = stroke * 0.32f, cap = StrokeCap.Round
                )
                drawCircle(androidx.compose.ui.graphics.Color(0xFF080B10), radius = stroke * 1.18f, center = center)
                drawCircle(androidx.compose.ui.graphics.Color(0xFF9AA7B5), radius = stroke * 0.78f, center = center)
                drawCircle(accent, radius = stroke * 0.42f, center = center)
            }
            Text(
                if (value == null) "—" else String.format(java.util.Locale.US, "%,d", displayValue),
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(unit, style = MaterialTheme.typography.labelSmall, color = accent)
            if (value == null) Text("ОЖИДАНИЕ ДАННЫХ", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
        }
    }
}

@Composable
private fun DashboardMetric(title: String, value: Double?, unit: String, maximum: Double) {
    val progress = animateFloatAsState(
        ((value ?: 0.0) / maximum).coerceIn(0.0, 1.0).toFloat(),
        animationSpec = tween(850),
        label = title
    ).value
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.bodyMedium)
                Text(
                    value?.let { String.format(java.util.Locale.US, "%,.1f %s", it, unit) } ?: "—",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            Box(Modifier.fillMaxWidth().height(7.dp)) {
                androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                    drawRoundRect(
                        color = androidx.compose.ui.graphics.Color(0xFF303640),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2)
                    )
                    drawRoundRect(
                        color = androidx.compose.ui.graphics.Color(0xFFDA343B),
                        size = androidx.compose.ui.geometry.Size(size.width * progress, size.height),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2)
                    )
                }
            }
        }
    }
}

@Composable
private fun DataTile(title: String, value: String, unit: String, modifier: Modifier = Modifier) {
    Card(modifier) {
        Column(Modifier.fillMaxWidth().padding(12.dp)) {
            Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.secondary)
            Text(value, style = MaterialTheme.typography.headlineMedium)
            if (unit.isNotBlank()) Text(unit, style = MaterialTheme.typography.labelSmall)
        }
    }
}

private data class DtcInfo(val code: String, val title: String, val causes: String, val checks: String)
private val commonDtcCodes = listOf(
 DtcInfo("P0117","Низкий сигнал датчика температуры ОЖ","цепь ECT или датчик","сопоставить ОЖ и температуру воздуха до холодного запуска, проверить разъём"),
 DtcInfo("P0118","Высокий сигнал датчика температуры ОЖ","обрыв цепи или датчик","сравнить показания до запуска и при прогреве, проверить контакт"),
 DtcInfo("P0562","Низкое напряжение бортовой сети","просадка питания, зарядка или контакт массы","сравнить напряжение до запуска и после него с замером на АКБ"),
 DtcInfo("P0563","Высокое напряжение бортовой сети","регулятор зарядки или цепь измерения","сверить напряжение ЭБУ и независимый замер"),
 DtcInfo("P0712","Низкий сигнал датчика температуры АКПП","цепь датчика или разъём","проверить данные TCM и цепь датчика по схеме автомобиля"),
 DtcInfo("P0731","Несоответствие передаточного отношения • 1-я передача","сигналы скоростей валов или работа гидравлики","сохранить стоп-кадр и коды TCM, сопоставить скорости входного и выходного валов"),
 DtcInfo("P0732","Несоответствие передаточного отношения • 2-я передача","сигналы скоростей валов или работа гидравлики","сохранить стоп-кадр и коды TCM, сопоставить скорости входного и выходного валов"),
 DtcInfo("P0733","Несоответствие передаточного отношения • 3-я передача","сигналы скоростей валов или работа гидравлики","сохранить стоп-кадр и коды TCM, сопоставить скорости входного и выходного валов"),
 DtcInfo("P0734","Несоответствие передаточного отношения • 4-я передача","сигналы скоростей валов или работа гидравлики","сохранить стоп-кадр и коды TCM, сопоставить скорости входного и выходного валов"),
 DtcInfo("P0100","Цепь расходомера воздуха MAF","датчик MAF, разъём/проводка, питание или подсос воздуха","питание, массу, контакты, впуск и показания MAF"),
 DtcInfo("P0101","Недостоверный диапазон сигнала MAF","загрязнение MAF, утечка после датчика, воздушный фильтр","герметичность впуска, фильтр и данные MAF"),
 DtcInfo("P0115","Цепь датчика температуры охлаждающей жидкости","датчик ECT, обрыв/короткое замыкание, коррозия разъёма","разъём, проводку и температуру на холодном моторе"),
 DtcInfo("P0120","Цепь датчика положения дросселя","датчик заслонки, электронный дроссель, проводка или питание","разъёмы, питание и плавность изменения положения"),
 DtcInfo("P0130","Цепь переднего кислородного датчика","датчик O2/A/F, проводка, утечка выхлопа или проблемы смеси","проводку, нагреватель, герметичность выпуска и коррекции"),
 DtcInfo("P0171","Слишком бедная смесь (Bank 1)","подсос воздуха, низкое давление топлива, MAF или утечка вакуума","впуск дымогенератором, давление топлива, MAF и STFT/LTFT"),
 DtcInfo("P0172","Слишком богатая смесь (Bank 1)","MAF, давление топлива, форсунки, продувка адсорбера или датчики","коррекции смеси, давление топлива, форсунки и клапан продувки"),
 DtcInfo("P0300","Случайные/множественные пропуски воспламенения","свечи, катушки, форсунки, подсос воздуха, топливо или компрессия","счётчики пропусков, свечи/катушки, давление топлива и компрессию"),
 DtcInfo("P0301","Пропуски воспламенения в цилиндре 1","свеча, катушка, форсунка, компрессия или подсос воздуха","свечу/катушку, форсунку и компрессию цилиндра 1"),
 DtcInfo("P0302","Пропуски воспламенения в цилиндре 2","свеча, катушка, форсунка, компрессия или подсос воздуха","свечу/катушку, форсунку и компрессию цилиндра 2"),
 DtcInfo("P0303","Пропуски воспламенения в цилиндре 3","свеча, катушка, форсунка, компрессия или подсос воздуха","свечу/катушку, форсунку и компрессию цилиндра 3"),
 DtcInfo("P0304","Пропуски воспламенения в цилиндре 4","свеча, катушка, форсунка, компрессия или подсос воздуха","свечу/катушку, форсунку и компрессию цилиндра 4"),
 DtcInfo("P0420","Эффективность катализатора ниже порога","катализатор, утечка выхлопа, кислородные датчики или пропуски","утечки выпуска, графики O2/A/F; устранить пропуски до замены катализатора"),
 DtcInfo("P0442","Небольшая утечка системы EVAP","крышка бака, шланги, клапан продувки или адсорбер","крышку бака, шланги и клапаны EVAP; при необходимости дым-тест"),
 DtcInfo("P0455","Крупная утечка системы EVAP","крышка бака, отсоединённый шланг, клапан или адсорбер","крышку, магистрали и клапаны EVAP"),
 DtcInfo("P0500","Неисправность сигнала скорости автомобиля","датчик скорости/ABS, проводка, разъёмы или связь блоков","скорость по ABS и ЭБУ, проводку и другие коды ABS"),
 DtcInfo("P0128","Температура ОЖ ниже ожидаемой для термостата","термостат, датчик ECT, уровень ОЖ","проверить динамику прогрева и показания ECT"),
 DtcInfo("P0335","Цепь датчика положения коленвала","датчик, проводка, разъём, задающий диск","проверить сигнал и питание по схеме"),
 DtcInfo("P0340","Цепь датчика положения распредвала","датчик, проводка, питание или синхронизация","проверить сигнал и связанные коды"),
 DtcInfo("P0715","Цепь датчика входной скорости АКПП","датчик, разъём, проводка или TCM","считать данные входной скорости и коды TCM"),
 DtcInfo("P0720","Цепь датчика выходной скорости АКПП","датчик, проводка или TCM","сравнить выходную скорость с другими данными"),
 DtcInfo("P0730","Неверное передаточное отношение АКПП","проскальзывание, уровень жидкости, давление или датчики","считать коды TCM и проверить жидкость по процедуре Mazda"),
 DtcInfo("U0100","Потеря связи с ECM/PCM","питание, масса, CAN или блок PCM","проверить питание и сетевые коды"),
 DtcInfo("U0101","Потеря связи с TCM","питание, масса, CAN или блок TCM","проверить питание и сетевые коды"),
 DtcInfo("P0700","ЭБУ сообщает о неисправности управления трансмиссией","в TCM есть отдельный код; возможны датчики, соленоиды, питание или проводка АКПП","считать отдельные коды TCM; P0700 не указывает конкретную деталь")
)
private fun dtcInfo(code: String): DtcInfo = commonDtcCodes.firstOrNull { it.code == code } ?: when {
 code.startsWith("P") -> DtcInfo(code,"Силовой агрегат: двигатель или трансмиссия","датчик, исполнительный механизм, проводка, питание или механическая неисправность","полный текст кода, freeze-frame, разъёмы и связанные параметры")
 code.startsWith("C") -> DtcInfo(code,"Шасси / тормозная система / ABS","датчики скорости колёс, проводка, питание или блок ABS","считать блок ABS отдельным сканером и проверить датчики/проводку")
 code.startsWith("B") -> DtcInfo(code,"Кузовная электроника","выключатель, привод, датчик, питание или проводка кузовного блока","считать соответствующий кузовной блок и проверить цепь")
 code.startsWith("U") -> DtcInfo(code,"Связь между электронными блоками","низкое напряжение, плохая масса, CAN-проводка или потеря связи","аккумулятор, массы, предохранители и сетевые коды")
 else -> DtcInfo(code,"Неизвестный код","недостаточно данных для расшифровки","уточнить формат кода и прочитать совместимым прибором")
}

private data class ReferenceParameter(
    val key: String, val title: String, val unit: String,
    val low: Double, val high: Double, val nominal: Double,
    val condition: String, val note: String
)

private val referenceParameters = listOf(
    ReferenceParameter("rpm", "Обороты двигателя", "об/мин", 700.0, 800.0, 750.0, "Прогретый двигатель, P/N, кондиционер выключен", "Mazda Z6 ATX, Engine Technical Data. 750 об/мин — середина диапазона."),
    ReferenceParameter("coolant", "Температура охлаждающей жидкости", "°C", 85.0, 105.0, 95.0, "После полного прогрева", "Рабочий ориентир; включение вентилятора зависит от калибровки и условий."),
    ReferenceParameter("iat", "Температура воздуха на впуске", "°C", -20.0, 60.0, 20.0, "Сопоставлять с температурой окружающего воздуха", "Универсального процента отклонения нет; важна правдоподобность показания."),
    ReferenceParameter("load", "Расчётная нагрузка двигателя", "%", 10.0, 35.0, 20.0, "Прогретый двигатель на холостом ходу", "Mazda PCM Inspection: около 20 %. Границы 10–35 % ориентировочные."),
    ReferenceParameter("maf", "Расход воздуха MAF", "г/с", 2.0, 5.0, 3.5, "Прогретый двигатель на холостом ходу", "Общий диагностический ориентир для небольшого бензинового двигателя, не подтверждённая норма Mazda."),
    ReferenceParameter("map", "Абсолютное давление MAP", "кПа", 25.0, 40.0, 32.5, "Прогретый двигатель на холостом ходу, близко к уровню моря", "Зависит от высоты, фаз ГРМ и состояния двигателя."),
    ReferenceParameter("throttle", "Положение дросселя", "%", 0.0, 25.0, 12.5, "Холостой ход", "Процент OBD не равен механическому углу заслонки."),
    ReferenceParameter("stft", "Краткосрочная коррекция топлива STFT", "%", -25.0, 25.0, 0.0, "Mazda PCM Inspection • прогретый холостой ход, замкнутый контур", "Устойчивый выход за ориентир требует проверки топливной системы и подсоса воздуха."),
    ReferenceParameter("ltft", "Долгосрочная коррекция топлива LTFT", "%", -15.0, 15.0, 0.0, "Mazda PCM Inspection • ориентир для прогретого холостого хода, замкнутый контур", "Сравнивать на холостом ходу и при повышенных оборотах."),
    ReferenceParameter("timing", "Угол опережения зажигания", "°", -10.0, 20.0, 5.0, "Прогретый двигатель на холостом ходу", "Динамический параметр; единичное значение не доказывает неисправность."),
    ReferenceParameter("ecuVoltage", "Напряжение по ЭБУ", "В", 13.5, 14.8, 14.2, "Двигатель работает", "При заглушенном двигателе диапазон другой; сравнить с мультиметром.")
)

@Composable
private fun ParameterRow(parameter: ReferenceParameter, value: Double?, eligible: Boolean) {
    val numericValue = value ?: Double.NaN
    val available = numericValue.isFinite()
    val inRange = available && numericValue >= parameter.low && numericValue <= parameter.high
    val deviation = if (available && eligible && parameter.nominal != 0.0 && parameter.key != "coolant" && parameter.key != "iat") (numericValue - parameter.nominal) / kotlin.math.abs(parameter.nominal) * 100.0 else null
    val status = when { !available -> "Нет данных"; !eligible -> "Условия не подтверждены"; inRange -> "В ориентире"; else -> "Вне ориентира" }
    val color = when { !available || !eligible -> MaterialTheme.colorScheme.secondary; inRange -> androidx.compose.ui.graphics.Color(0xFF63C78A); else -> androidx.compose.ui.graphics.Color(0xFFFFB74D) }
    Card {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(parameter.title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                Text(status, color = color, style = MaterialTheme.typography.labelMedium)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(if (available) String.format(java.util.Locale.US, "%.1f %s", numericValue, parameter.unit) else "—", style = MaterialTheme.typography.titleLarge)
                Text("Ориентир: ${parameter.low}–${parameter.high} ${parameter.unit}", style = MaterialTheme.typography.bodySmall)
            }
            Text(if (deviation != null) String.format(java.util.Locale.US, "Отклонение от условного номинала %.1f%%", deviation) else "Процент отклонения не применим или условия не подтверждены", color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.bodySmall)
            Text(parameter.condition, style = MaterialTheme.typography.bodySmall)
            Text(parameter.note, color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.bodySmall)
        }
    }
}
@Composable
internal fun SessionLineChart(points: List<Pair<Long, Double>>, comparison: List<Pair<Long, Double>>) {
    var zoom by remember(points, comparison) { mutableStateOf(1f) }
    var pan by remember(points, comparison) { mutableStateOf(0f) }
    var cursor by remember(points, comparison) { mutableStateOf(0f) }
    fun relative(series: List<Pair<Long, Double>>) = series.map { (it.first - series.first().first) to it.second }
    val a = relative(points)
    val b = relative(comparison)
    val duration = maxOf(a.maxOf { it.first }, b.maxOfOrNull { it.first } ?: 0L, 1L).toDouble()
    val span = duration / zoom
    val left = (duration - span) * pan
    val right = left + span
    val visible = (a + b).filter { it.first.toDouble() in left..right }
    val low = (visible.ifEmpty { a + b }).minOf { it.second }
    val high = (visible.ifEmpty { a + b }).maxOf { it.second }
    val range = (high - low).coerceAtLeast(0.000001)
    val color = MaterialTheme.colorScheme.primary
    val secondColor = MaterialTheme.colorScheme.tertiary
    val cursorTime = left + span * cursor
    val nearest = a.minByOrNull { kotlin.math.abs(it.first - cursorTime) }
    Text("Масштаб: ${zoom.toInt()}×")
    Slider(value = zoom, onValueChange = { zoom = it }, valueRange = 1f..10f, steps = 8)
    if (zoom > 1f) { Text("Положение"); Slider(value = pan, onValueChange = { pan = it }) }
    Text(String.format(java.util.Locale.US, "Макс %.2f", high))
    Canvas(Modifier.fillMaxWidth().height(180.dp)) {
        fun point(p: Pair<Long, Double>) = Offset(((p.first - left) / span).toFloat() * size.width, size.height * (1f - ((p.second - low) / range).toFloat()))
        fun drawSeries(series: List<Pair<Long, Double>>, lineColor: androidx.compose.ui.graphics.Color) {
            series.zipWithNext().forEach { (x, y) ->
                if (y.first.toDouble() >= left && x.first.toDouble() <= right && y.first > x.first) {
                    val l = maxOf(left,x.first.toDouble()); val rr = minOf(right,y.first.toDouble())
                    fun interpolated(t: Double): Offset {
                        val v = x.second + (y.second-x.second)*(t-x.first)/(y.first-x.first)
                        return Offset(((t-left)/span).toFloat()*size.width, size.height*(1f-((v-low)/range).toFloat()).coerceIn(0f,1f))
                    }
                    drawLine(lineColor,interpolated(l),interpolated(rr),strokeWidth = 2.dp.toPx())
                }
            }
            if (series.size == 1 && series.first().first.toDouble() in left..right) drawCircle(lineColor, 3.dp.toPx(), point(series.first()))
        }
        drawSeries(a, color)
        drawSeries(b, secondColor)
        drawLine(color.copy(alpha = 0.5f), Offset(size.width * cursor, 0f), Offset(size.width * cursor, size.height))
    }
    Text(String.format(java.util.Locale.US, "Мин %.2f • %.1f–%.1f с", low, left / 1000, right / 1000))
    if (b.isNotEmpty()) Text("Основная: первый цвет • сравнение: второй цвет")
    Text("Выбор точки")
    Slider(value = cursor, onValueChange = { cursor = it })
    nearest?.let { Text(String.format(java.util.Locale.US, "Ближайшая выборка: %.1f с • %.2f", it.first / 1000.0, it.second)) }
}

internal fun instantFuelDisplay(rate: Double?, maf: Double?, rpm: Double?, speed: Double?): String {
    if (rpm == null || speed == null || !rpm.isFinite() || !speed.isFinite() || rpm < 0 || speed < 0) return "—"
    val direct = rate?.takeIf { it.isFinite() && it >= 0 }
    val estimated = MazdaBL.mafRate(maf)
    val hourly = if (rpm == 0.0) 0.0 else direct ?: estimated ?: return "—"
    val prefix = if (direct == null && rpm > 0) "≈" else ""
    return if (speed >= 5.0) prefix + String.format(java.util.Locale.US, "%.1f л/100 км", hourly * 100.0 / speed)
    else prefix + String.format(java.util.Locale.US, "%.1f л/ч", hourly)
}

@Composable
private fun TripPanel(log: DriveLog, demo: Boolean, level: Double?, tank: String, edit: (String)->Unit, reset: ()->Unit) {
    var metric by remember { mutableIntStateOf(0) }
    val series = log.history
    val unit = listOf("км/ч","об/мин","л/ч")[metric]
    fun value(p: DrivePoint): Double? = when(metric) { 0 -> p.speed; 1 -> p.rpm; else -> p.rate }
    fun fmt(x: Double?) = x?.let { String.format(java.util.Locale.US,"%.2f",it) } ?: "—"
    val capacity = MazdaBL.capacity(tank)
    val rangeKm = log.range(level,capacity)
    val remaining = MazdaBL.remaining(level,capacity)
    Card {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Text(if (demo) "Поездка • ДЕМО" else "Поездка • OBD", style=MaterialTheme.typography.titleLarge)
            Text("Учтено ${fmt(log.km)} км  •  ${fmt(log.liters)} л")
            Text("Средний расход  ${fmt(log.average)} л/100 км")
            Text("Остаток топлива  " + (remaining?.let { "≈ ${fmt(it)} л" } ?: "—"))
            Text("Запас хода  " + (rangeKm?.let { "≈ $it км" } ?: "—"))
            if (log.km >= 1.0 && log.average != null) {
                val deviation = (log.average!! / MazdaBL.combined - 1) * 100
                Text(String.format(java.util.Locale.forLanguageTag("ru"), "К смешанному циклу 7,3 л/100 км  %+.1f %%", deviation))
                Text("Сравнение с паспортным циклом зависит от маршрута, прогрева и пробок. По нему нельзя судить о неисправности.",style=MaterialTheme.typography.bodySmall)
            }
            Text("Среднее после 100 м, запас хода после 1 км при известном уровне топлива. Пропуски исключены." +
                (if(log.estimated) " Использована оценка по MAF." else ""),style=MaterialTheme.typography.bodySmall)
            OutlinedTextField(value=tank,onValueChange={ s ->
                if (s.isEmpty() || (s.length<=3 && (s.toIntOrNull() ?: 0) in 1..200)) edit(s)
            },singleLine=true,label={Text("Бак, л (штатно 55)")},modifier=Modifier.fillMaxWidth(),
                keyboardOptions=androidx.compose.foundation.text.KeyboardOptions(keyboardType=androidx.compose.ui.text.input.KeyboardType.Number))
            if (tank.isBlank()) Text("Используется штатный объём 55 л")
            Row(Modifier.fillMaxWidth()) {
                listOf("Скорость","Обороты","Расход").forEachIndexed { i,name ->
                    TextButton(onClick={metric=i},modifier=Modifier.weight(1f),contentPadding=PaddingValues(0.dp)) {
                        Text(if(metric==i) "• $name" else name)
                    }
                }
            }
            val top = (series.mapNotNull { value(it) }.maxOrNull() ?: 0.0).coerceAtLeast(1.0)
            Text("60 с   •   ${fmt(series.lastOrNull()?.let { value(it) })} $unit   •   шкала до ${fmt(top)}")
            Canvas(Modifier.fillMaxWidth().height(116.dp).background(Color(0xFF0A111B))) {
                val end = series.lastOrNull()?.ms ?: return@Canvas
                for (i in 1..3) drawLine(Color(0xFF273749),Offset(0f,size.height*i/4),Offset(size.width,size.height*i/4))
                var previous: Offset? = null
                var time = 0L
                for (point in series) {
                    val y = value(point)
                    if(y == null) { previous = null; continue }
                    val pos = Offset(size.width*(1f-(end-point.ms)/60000f),size.height*(1f-(y/top).toFloat())*0.94f+size.height*0.03f)
                    if (point.ms-time <= 5000) previous?.let { drawLine(Color(0xFF62DCC9),it,pos,2.dp.toPx()) }
                    previous=pos
                    time=point.ms
                }
            }
            Text("Данные с начала подключения или сброса. При остановке опроса график замирает.",style=MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick=reset) { Text("Сбросить поездку") }
        }
    }
}

@Composable
private fun VehicleProfileCard(tank: String, resetTank: () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val capacity = MazdaBL.capacity(tank)
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Мой автомобиль",style=MaterialTheme.typography.titleLarge)
            Text("Mazda 3 BL  ·  Седан 2010  ·  Передний привод")
            Text("Z6  ·  1,6 л  ·  4-ступ. АКПП  ·  ${MazdaBL.tire}")
            Text("Бак $capacity л" + if(capacity == MazdaBL.tankLiters) "  ·  штатный объём" else "  ·  задан вручную")
            if (capacity != MazdaBL.tankLiters) TextButton(onClick=resetTank) { Text("Вернуть штатные 55 л") }
            TextButton(onClick={ expanded = !expanded }) { Text(if(expanded) "Свернуть" else "Характеристики и расчёты") }
            if (expanded) {
                Text("Двигатель MZR Z6",style=MaterialTheme.typography.titleMedium)
                Text("${MazdaBL.displacement} см³  ·  4 цилиндра  ·  16 клапанов  ·  DOHC S-VT")
                Text("105 л.с. (77 кВт) при 6000 об/мин\n145 Н·м при 4000 об/мин")
                Text("Диаметр цилиндра 78 мм  ·  Ход 83,6 мм\nСтепень сжатия 10:1  ·  Бензин АИ-95")
                Text("Паспортный расход, л/100 км\nГород 9,8  ·  Трасса 5,8  ·  Смешанный 7,3")
                HorizontalDivider()
                Text("АКПП FN4A-EL", style=MaterialTheme.typography.titleMedium)
                Text("Главная пара 4,416  ·  Задний ход 2,648\nATF M-V  ·  Полный объём около 7 л. Объём частичной замены отличается.")
                Text("Шины ${MazdaBL.tire}  ·  Диаметр 631,9 мм")
                Text(String.format(java.util.Locale.forLanguageTag("ru"), "Окружность ≈ %.3f м  ·  %.0f об/км", MazdaBL.circumference,1000/MazdaBL.circumference))
                Text("Обороты при 40 км/ч по передаточным числам", style=MaterialTheme.typography.titleSmall)
                MazdaBL.forward.forEachIndexed { index, ratio ->
                    Text(String.format(java.util.Locale.forLanguageTag("ru"), "D%d   × %.3f     ≈ %.0f об/мин",index+1,ratio,MazdaBL.shaftRpm(40.0,ratio)))
                }
                Text("Расчёт без проскальзывания гидротрансформатора и деформации шин. Фактическая передача по этим цифрам не определяется.",style=MaterialTheme.typography.bodySmall)
                HorizontalDivider()
                Text("Кузов и ходовая часть",style=MaterialTheme.typography.titleMedium)
                Text("4580 × 1755 × 1470 мм  ·  База 2640 мм\nКолея 1535 / 1520 мм  ·  Клиренс 155 мм\nБагажник 430 л  ·  5 мест")
                Text("Для комплектации Touring масса 1195 кг, допустимая полная 1770 кг. Оснащение конкретного автомобиля может отличаться.",style=MaterialTheme.typography.bodySmall)
                Text("Справочные данные Mazda3 BL 1.6 AT 2009–2011 (каталог Дром, руководство Mazda Z6 / FN4A-EL). Размер шин указан владельцем.",style=MaterialTheme.typography.bodySmall)
            }
        }
    }
}
