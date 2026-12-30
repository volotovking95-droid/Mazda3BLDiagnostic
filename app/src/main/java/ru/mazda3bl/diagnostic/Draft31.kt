package ru.mazda3bl.diagnostic

import android.app.*
import android.content.*
import androidx.compose.material3.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.runtime.*
import java.io.File
import kotlinx.coroutines.*

internal fun draft31(c:Context)=File(c.noBackupFilesDir,"pending31")
internal fun notify31(c:Context){
    val m=c.getSystemService(NotificationManager::class.java)
    m.createNotificationChannel(NotificationChannel("finish31","Конец поездки",NotificationManager.IMPORTANCE_DEFAULT))
    val open=PendingIntent.getActivity(c,31,Intent(c,MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),PendingIntent.FLAG_IMMUTABLE)
    m.notify(218,Notification.Builder(c,"finish31").setSmallIcon(R.drawable.mazda_monochrome)
        .setContentTitle("Сохранить поездку?").setContentText("Откройте Mazda для выбора")
        .setContentIntent(open).setAutoCancel(true).build())
}

internal fun pending31(root:File)=root.listFiles()?.filter{it.isDirectory && it.name.matches(Regex("trip_[0-9]+"))}?.minByOrNull{it.name}

private suspend fun finish31(c:Context,dir:File,save:Boolean):String {
    val events=File(dir.parentFile,"events-"+dir.name+".csv")
    val widget=File(dir.parentFile,dir.name+".widget")
    if(!save){
        check(!events.exists() || events.delete())
        check(!widget.exists() || widget.delete())
        check(dir.deleteRecursively())
        return "Запись удалена"
    }
    val road=File(c.noBackupFilesDir,"road")
    check(road.isDirectory || road.mkdirs())
    val dest=File(road,dir.name)
    check(!dest.exists())
    val zip=TripArchive.prepare(dir,c.cacheDir)
    if(!dir.renameTo(dest)){
        zip.delete()
        error("Не удалось перенести поездку")
    }
    val moved=!events.exists() || events.renameTo(File(road,events.name))
    runCatching { if(widget.exists()) MazdaWidget.publish(c,widget.readText()) }
    widget.delete()
    return "Поездка сохранена"+(if(moved) "" else " • файл событий не перенесён")+
        runCatching{backupTrip(c,zip)}.getOrDefault(" • резервная копия не создана")
}

@Composable
internal fun DraftPrompt31(c:Context,active:Boolean){
    if(active)return
    var round by remember{mutableIntStateOf(0)}
    val dir=remember(round){pending31(draft31(c))} ?: return
    var brief by remember(dir){mutableStateOf("")}
    LaunchedEffect(dir){
        brief=withContext(Dispatchers.IO){
            runCatching {
                val file=File(dir,"report.txt")
                java.io.RandomAccessFile(file,"r").use { f->
                    val n=minOf(f.length(),32768L).toInt()
                    f.seek(f.length()-n)
                    val bytes=ByteArray(n)
                    f.readFully(bytes)
                    String(bytes,Charsets.UTF_8).substringAfterLast("Итог 41 • ","")
                        .substringBefore("АКПП • 1E12").replace(Regex("""\[\+\d+ мс] """),"").trim().take(640)
                }
            }.getOrDefault("")
        }
    }
    var busy by remember{mutableStateOf(false)}
    var error by remember{mutableStateOf("")}
    val scope=rememberCoroutineScope()
    fun choose(save:Boolean){
        if(busy)return
        busy=true
        scope.launch{
            val result=withContext(Dispatchers.IO){runCatching{finish31(c,dir,save)}}
            busy=false
            result.onSuccess{
                c.getSystemService(NotificationManager::class.java).cancel(218)
                TripService.state.value=TripState(message=it)
                android.widget.Toast.makeText(c,it,android.widget.Toast.LENGTH_SHORT).show()
                round++
            }.onFailure{error="Не удалось завершить операцию. Проверьте свободное место и повторите."}
        }
    }
    AlertDialog(onDismissRequest={},title={Text("Сохранить поездку?")},
        text={Text(when{
            busy->"Обработка…"
            error.isNotEmpty()->error
            File(dir,"recording").exists()->"Запись прервалась. Данные могут быть неполными."
            else->brief+"\nПри отказе временные данные будут удалены."
        },modifier=Modifier.verticalScroll(rememberScrollState()))},
        confirmButton={TextButton(enabled=!busy,onClick={choose(true)}){Text("Сохранить")}},
        dismissButton={TextButton(enabled=!busy,onClick={choose(false)}){Text("Не сохранять")}})
}
