package ru.mazda3bl.diagnostic

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File
import java.net.URI
import javax.net.ssl.HttpsURLConnection
import org.json.JSONObject

internal fun validReceiver(url:String):Boolean = runCatching {
    val u=URI(url)
    u.scheme=="https" && !u.host.isNullOrBlank() && u.userInfo==null &&
        u.fragment==null && u.query==null && u.path.endsWith("/events")
}.getOrDefault(false)

internal object Jarvis {
    val active=MutableStateFlow(false)
    val info=MutableStateFlow("Запись выключена")
    val live=MutableStateFlow("")
    @Volatile private var queue:kotlinx.coroutines.channels.Channel<String>?=null
    private var sender:Job?=null
    private val io=CoroutineScope(SupervisorJob()+Dispatchers.IO)
    @Volatile private var lost=0
    @Synchronized fun event(kind:String,data:String){
        val q=queue ?: return
        val row=JSONObject().put("time",System.currentTimeMillis()).put("kind",kind)
            .put("data",data.take(2048)).toString()
        if(q.trySend(row).isFailure) lost++
        live.value=kind+"  "+data.take(160)
    }
    fun exchange(cmd:String,reply:String,ms:Long){
        if(!active.value) return
        val safe=cmd.uppercase().replace(" ","")
        if(safe.matches(Regex("01[0-9A-F]{2}|03|07|0A|ATRV|22[0-9A-F]{4}")) && safe!="22F190")
            event("ELM",safe+" ["+ms+" мс] "+reply.take(256))
        else event("ELM","Обмен без содержимого ["+ms+" мс]")
    }
    @Synchronized fun stop(){
        event("Стоп","")
        queue?.close()
        queue=null
        sender?.cancel()
    }
    @Synchronized fun start(ctx:Context,url:String,key:String){
        if(active.value) return
        val file=File(ctx.noBackupFilesDir,"jarvis-"+System.currentTimeMillis()+".jsonl")
        val q=kotlinx.coroutines.channels.Channel<String>(1024)
        queue=q
        lost=0
        active.value=true
        info.value="Запуск"
        val state=MutableStateFlow(if(url.isEmpty()) "Локально" else "Ожидание HTTPS")
        val pending=DeliveryBuffer()
        val upload=if(url.isBlank()) null else io.launch {
            while(isActive){
                delay(5000)
                val batch=pending.batch()
                if(batch.isEmpty()) continue
                try {
                    val c=URI(url).toURL().openConnection() as HttpsURLConnection
                    try {
                        c.instanceFollowRedirects=false
                        c.connectTimeout=5000
                        c.readTimeout=5000
                        c.requestMethod="POST"
                        c.doOutput=true
                        c.setRequestProperty("Authorization","Bearer "+key)
                        c.setRequestProperty("Content-Type","application/x-ndjson")
                        ensureActive()
                        c.outputStream.use { it.write(batch.joinToString("\n"){it.body}.toByteArray()) }
                        val code=c.responseCode
                        if(code in 200..299){
                            pending.confirm(batch.last().id)
                            state.value="Доставлено "+java.text.SimpleDateFormat("HH:mm:ss",java.util.Locale.US).format(java.util.Date())
                        } else state.value="HTTP "+code
                    } finally { c.disconnect() }
                } catch(e:CancellationException){throw e}
                catch(e:Exception){state.value="Нет доставки • "+e.javaClass.simpleName}
                if(isActive && queue===q) info.value=state.value+" • очередь "+pending.size()+" • вытеснено "+pending.evicted()
            }
        }
        sender=upload
        io.launch {
            var n=0
            var error=""
            try {
                file.bufferedWriter().use { out ->
                    for(row in q){
                        if(file.length()>32L*1024*1024 || file.parentFile!!.usableSpace<16000000L)
                            throw java.io.IOException("Лимит хранения")
                        out.write(row); out.newLine(); out.flush()
                        n++
                        if(upload!=null){
                            pending.offer(row)
                        }
                        info.value=state.value+" • событий "+n+" • очередь "+pending.size()+" • вытеснено "+pending.evicted()+" • потерь "+lost
                    }
                }
            } catch(e:Exception){error="Ошибка записи: "+e.javaClass.simpleName}
            finally {
                upload?.cancel()
                synchronized(Jarvis){
                    queue=null
                    info.value=error+" Сохранено событий: "+n+" • потерь "+lost+" • без подтверждения "+pending.size()+" • вытеснено "+pending.evicted()
                    active.value=false
                }
            }
        }
        event("Старт",BuildConfig.VERSION_NAME)
    }
}

@Composable
internal fun JarvisPanel(connected:Boolean,demo:Boolean){
    val ctx=LocalContext.current
    val scope=rememberCoroutineScope()
    val on by Jarvis.active.collectAsState()
    val info by Jarvis.info.collectAsState()
    val live by Jarvis.live.collectAsState()
    var url by remember { mutableStateOf("") }
    var token by remember { mutableStateOf("") }
    var result by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<File?>(null) }
    val export=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val f=selected
        if(uri!=null && f!=null) scope.launch {
            result=withContext(Dispatchers.IO){
                runCatching { checkNotNull(ctx.contentResolver.openOutputStream(uri)).use { dst -> f.inputStream().use { it.copyTo(dst) } }; "Экспорт завершён" }.getOrElse { "Ошибка экспорта" }
            }
        }
    }
    Column(Modifier.fillMaxWidth().padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
        Text("Джарвис",style=MaterialTheme.typography.titleLarge)
        Text(if(connected) "ELM подключён" else if(demo) "Демо не записывается" else "Для получения данных подключите ELM или запустите поездку")
        Text(info)
        Text(live)
        if(on) Button(onClick={Jarvis.stop()}){Text("Остановить запись и передачу")}
        else {
            Button(onClick={Jarvis.start(ctx,"","")}){Text("Записывать на телефоне")}
            Text("Для передачи каждые 5 с укажите свой сервер. Он получит время, параметры, ошибки и ответы ЭБУ. Храните журнал в закрытом доступе.")
            OutlinedTextField(url,{url=it.trim()},label={Text("https://сервер/events")},singleLine=true)
            OutlinedTextField(token,{token=it.trim()},label={Text("Токен")},singleLine=true,visualTransformation=PasswordVisualTransformation())
            Button(enabled=validReceiver(url)&&token.matches(Regex("[a-zA-Z0-9_-]{32,128}")),onClick={Jarvis.start(ctx,url,token);token=""}){Text("Записывать и отправлять")}
            val logs=remember(on,result){ctx.noBackupFilesDir.listFiles()?.filter{it.name.startsWith("jarvis-") && it.extension=="jsonl"}?.sortedByDescending{it.name}.orEmpty()}
            Text(result)
            var limit by remember { mutableIntStateOf(10) }
            Text("Журналы: "+logs.size+" • "+logs.sumOf{it.length()}/1024+" КБ")
            logs.take(limit).forEach { f ->
                TextButton(onClick={selected=f;export.launch(f.name)}){Text("Сохранить "+java.text.SimpleDateFormat("dd.MM.yyyy HH:mm:ss",java.util.Locale.US).format(java.util.Date(f.lastModified()))+" • "+f.length()/1024+" КБ")}
            }
            if(limit<logs.size) TextButton(onClick={limit+=10}){Text("Показать ещё")}
        }
        Text("До 32 МБ за сеанс. В сети повторяются последние 1000 событий до остановки. Полный журнал остаётся на телефоне. Для работы с погашенным экраном включите запись поездки.")
    }
}
