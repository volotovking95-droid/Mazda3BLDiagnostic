package ru.mazda3bl.diagnostic

import android.app.PendingIntent
import android.appwidget.*
import android.content.*
import android.widget.RemoteViews
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.*

class MazdaWidget:AppWidgetProvider(){
    override fun onUpdate(ctx:Context,mgr:AppWidgetManager,ids:IntArray){
        val label=ctx.getSharedPreferences("widget25",0).getString("last","Пока нет завершённых записей")
        val views=RemoteViews(ctx.packageName,R.layout.mazda_widget)
        views.setTextViewText(R.id.widget_text,"MAZDA 3 BL  •  Последняя запись\n"+label)
        val open=PendingIntent.getActivity(ctx,0,Intent(ctx,MainActivity::class.java),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        views.setOnClickPendingIntent(R.id.widget_text,open)
        mgr.updateAppWidget(ids,views)
    }
    companion object {
        fun publish(ctx:Context,summary:String){
            val date=java.text.SimpleDateFormat("dd.MM.yyyy HH:mm",java.util.Locale.getDefault()).format(java.util.Date())
            ctx.getSharedPreferences("widget25",0).edit().putString("last","$date\n$summary").apply()
            val m=AppWidgetManager.getInstance(ctx)
            val ids=m.getAppWidgetIds(ComponentName(ctx,MazdaWidget::class.java))
            if(ids.isNotEmpty())MazdaWidget().onUpdate(ctx,m,ids)
        }
    }
}

@Composable
internal fun Speak25(v:Map<String,Double>){
    val ctx=LocalContext.current
    var voice by remember{mutableStateOf<android.speech.tts.TextToSpeech?>(null)}
    var message by remember{mutableStateOf("")}
    var counter by remember{mutableIntStateOf(0)}
    var ready by remember{mutableIntStateOf(0)}
    var notice by remember{mutableStateOf("")}
    if(counter>0){
        DisposableEffect(Unit){
            val tts=android.speech.tts.TextToSpeech(ctx.applicationContext){ready=if(it==android.speech.tts.TextToSpeech.SUCCESS)1 else -1}
            voice=tts
            onDispose{tts.stop();tts.shutdown()}
        }
        LaunchedEffect(counter,ready,voice){
            val eng=voice ?: return@LaunchedEffect
            notice=when{
                ready<0 -> "Синтез речи недоступен"
                ready==0 -> "Запуск озвучивания…"
                eng.setLanguage(java.util.Locale("ru","RU"))<0 -> "Установите русский голос в Android"
                eng.speak(message,android.speech.tts.TextToSpeech.QUEUE_FLUSH,null,"trip25")<0 -> "Не удалось озвучить"
                else -> ""
            }
        }
    }
    TextButton(onClick={
        message=listOfNotNull(v["rpm"]?.let{"Обороты ${it.toInt()}"},v["speed"]?.let{"Скорость ${it.toInt()} километров в час"},
            v["coolant"]?.let{"Температура двигателя ${it.toInt()} градусов"},
            (v["ecuVoltage"] ?: v["adapterVoltage"])?.let{"Напряжение %.1f вольт".format(java.util.Locale("ru"),it)}
        ).joinToString(". ").ifBlank{"Нет свежих данных"}
        counter++
    }){Text("Озвучить параметры")}
    if(notice.isNotEmpty())Text(notice)
}

@Composable
internal fun Engineer25(timing:Timing25,log:List<String>,key:String?,pids:Set<Int>,modules:Map<String,String>,online:Boolean){
    val ctx=LocalContext.current
    val prefs=remember{ctx.getSharedPreferences("adapter25",0)}
    var saved by remember(key){mutableStateOf(key?.let{prefs.getString(it,null)})}
    val ids=pids.sorted().joinToString{"%02X".format(it)}
    val card=moduleTargets.entries.joinToString("\n"){(name,id)->"%03X".format(id)+" • $name • "+(modules[name]?.lineSequence()?.firstOrNull() ?: "не опрошен")}
    Text("Инженерный режим",style=MaterialTheme.typography.titleLarge)
    Text("Данные обычного подключения. Задержка включает Bluetooth. Нет ответа не означает неисправность.")
    if(online){
        Text("Поддерживаемые PID • "+ids.ifBlank{"карта не получена"})
        Text(card)
        val times=remember(log){timing.text()}
        Text("Среднее / максимум и пропуски по PID\n"+times)
        Button(enabled=key!=null && pids.isNotEmpty(),onClick={
            if(key!=null){
                val date=java.text.SimpleDateFormat("dd.MM.yyyy HH:mm",java.util.Locale.getDefault()).format(java.util.Date())
                saved="$date\nPID • $ids\n$card\n$times"
                prefs.edit().putString(key,saved).apply()
            }
        }){Text("Сохранить профиль адаптера")}
    }
    saved?.let{Text("Сохранённый профиль • "+it)}
    Text("Последние ответы ELM • полный журнал в «Данные»")
    Text(log.takeLast(15).joinToString("\n").ifBlank{"Нет ответов"})
}
