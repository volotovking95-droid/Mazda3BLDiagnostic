package ru.mazda3bl.diagnostic

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Color
import java.io.File
import java.time.*
import kotlinx.coroutines.*

private data class Snapshot23(val date:Long,val metrics:Review23,val liters:Double?,val estimate:Boolean,val health:String,val stats:List<Double?>)
private data class Ledger23(val rows:List<Snapshot23>,val previous:String,val skipped:Int)
private val cache23=LinkedHashMap<String,Snapshot23>()
private fun snapshot23(dir:File,time:Long):Snapshot23 {
    val csv=File(dir,"samples.csv")
    val key=dir.absolutePath+"-"+csv.length()+"-"+csv.lastModified()
    synchronized(cache23){cache23[key]?.let{return it}}
    val review=TripReview.read(dir)
    val snap=Snapshot23(time,review.metrics23,review.liters23,review.estimate23,review.health27.report(),review.health27.metrics())
    synchronized(cache23){cache23[key]=snap; if(cache23.size>120) cache23.remove(cache23.keys.first())}
    return snap
}

@Composable
internal fun Overview23(message:String,hot:Float,low:Float){
    val ctx=LocalContext.current
    val prefs=remember{ctx.getSharedPreferences("diagnostic_settings",0)}
    var price by remember{mutableStateOf(prefs.getString("price23","").orEmpty())}
    val zone=ZoneId.systemDefault()
    val today=LocalDate.now(zone)
    var data by remember{mutableStateOf<Ledger23?>(null)}
    var revision by remember{mutableIntStateOf(0)}
    var failed by remember{mutableStateOf(false)}
    LaunchedEffect(message,revision,today){
        failed=false
        data=null
        try {
            data=withContext(Dispatchers.IO){
                val files=TripFiles.list(File(ctx.noBackupFilesDir,"road")).mapNotNull{dir->
                    val time=dir.name.removePrefix("trip_").toLongOrNull() ?: return@mapNotNull null
                    if(File(dir,"recording").exists() || File(dir,"samples.csv").length()<=40) null else time to dir
                }.sortedByDescending{it.first}
                val rows=mutableListOf<Snapshot23>()
                var skipped=0
                val from=minOf(today.withDayOfMonth(1),today.minusDays(today.dayOfWeek.value-1L))
                for((stamp,dir) in files){
                    ensureActive()
                    if(rows.size>=20 && Instant.ofEpochMilli(stamp).atZone(zone).toLocalDate()<from) break
                    try {rows.add(snapshot23(dir,stamp))} catch(e:Exception){skipped++}
                }
                Ledger23(rows,if(rows.size>=2) rows.first().metrics.compare(rows[1].metrics) else "",skipped)
            }
        } catch(e:CancellationException){throw e} catch(e:Exception){failed=true}
    }
    Text("Здоровье автомобиля",style=MaterialTheme.typography.titleLarge)
    Text("По завершённым поездкам. Цвет относится только к указанной проверке. Пороги анализа ориентировочные.")
    TextButton(onClick={revision++}){Text("Обновить анализ")}
    var scenario by remember { mutableIntStateOf(-1) }
    var menu by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick={menu=true}){Text("Симулятор без авто ▾")}
        DropdownMenu(expanded=menu,onDismissRequest={menu=false}){
            scenarios27.forEachIndexed{i,name->
                DropdownMenuItem(text={Text(name)},onClick={scenario=i;menu=false})
            }
        }
    }
    if(scenario>=0){
        Text("ДЕМО • "+scenarios27[scenario]+" • в историю не записывается")
        Text(remember(scenario){simulate27(scenario).report()})
        TextButton(onClick={scenario=-1}){Text("Закрыть демо")}
    }
    val result=data
    if(result==null) {Text(if(failed) "Ошибка чтения истории" else "Читаю записи…");return}
    if(result.skipped>0) Text("Не прочитано записей: "+result.skipped)
    val latest=result.rows.firstOrNull()
    if(latest==null){Text("Нет завершённых поездок. Запишите поездку или откройте «Сессии» для восстановления.");return}
    fun label(s:Snapshot23)=java.text.SimpleDateFormat("dd.MM.yyyy HH:mm",java.util.Locale.getDefault()).format(java.util.Date(s.date))
    Text("Последняя поездка • "+label(latest))
    Text(latest.health)
    Text("Последние три поездки • от старой к новой",style=MaterialTheme.typography.titleMedium)
    Text(remember(result){trends27(result.rows.take(3).map{it.stats})})
    val findings=latest.metrics.cards(hot.toDouble(),low.toDouble()).sortedByDescending{it.flag.ordinal}
    Text("Сначала проверить • "+findings.filter{it.flag==Flag.CHECK || it.flag==Flag.ALERT}.joinToString{it.title}.ifBlank{"нет отмеченных отклонений"})
    Text("Личный профиль • до 20 последних записей",style=MaterialTheme.typography.titleMedium)
    Text(latest.metrics.profile24(result.rows.drop(1).take(19).map{it.metrics}))
    Text(latest.metrics.shaftLine())
    for(row in findings){
        Card(Modifier.fillMaxWidth()){
            Column(Modifier.padding(12.dp)){
                val color=when(row.flag){
                    Flag.UNKNOWN->Color.Gray
                    Flag.OK->Color(0xFF279B63)
                    Flag.CHECK->Color(0xFFD99016)
                    Flag.ALERT->Color(0xFFE04B48)
                }
                Row {Text("●  ",color=color);Text(row.title+" · "+row.flag.caption,style=MaterialTheme.typography.titleSmall)}
                Text(row.detail,style=MaterialTheme.typography.bodyMedium)
            }
        }
        Spacer(Modifier.height(6.dp))
    }
    if(result.previous.isNotEmpty()){
        Text("Изменения относительно "+label(result.rows[1]),style=MaterialTheme.typography.titleMedium)
        Text(result.previous)
    }
    Text("Расходы на бензин",style=MaterialTheme.typography.titleLarge)
    OutlinedTextField(price,{s->
        if(s.matches(Regex("[0-9]{0,4}([.,][0-9]{0,2})?"))){
            price=s
            prefs.edit().putString("price23",s).apply()
        }
    },label={Text("Цена бензина, ₽/л")},singleLine=true)
    val rate=price.replace(',','.').toDoubleOrNull()?.takeIf{it>0}
    val rows=result.rows.mapNotNull{s->s.liters?.let{FuelEntry(Instant.ofEpochMilli(s.date).atZone(zone).toLocalDate(),it)}}
    val sums=listOf(latest.liters)+totals23(today,rows)
    listOf("Последняя поездка","Сегодня","С понедельника","С начала месяца").forEachIndexed{i,title->
        val l=sums[i]
        Text(title+" • "+if(l==null) "нет замеров" else "%.3f л".format(l)+(rate?.let{" • ≈ %.2f ₽".format(it*l)} ?: ""))
    }
    Text("По дате начала поездки и введённой цене. Только интервалы с данными, без заполнения пропусков. Записей без расчёта: "+(result.rows.size-rows.size)+". С оценкой по ДМРВ: "+result.rows.count{it.estimate}+".",style=MaterialTheme.typography.bodySmall)
}

@Composable
internal fun Restore23(message:String){
    val ctx=LocalContext.current
    var notice by remember{mutableStateOf("")}
    LaunchedEffect(message){
        notice=withContext(Dispatchers.IO){
            val dirs=File(ctx.noBackupFilesDir,"road").listFiles().orEmpty().filter{
                it.name.matches(Regex("trip_[0-9]+")) && File(it,"recording").exists()
            }
            var saved=0
            for(dir in dirs){
                ensureActive()
                if(TripService.state.value.active) break
                try {
                    TripRestore.recover(dir,ctx.cacheDir)
                    if(File(dir,"recording").delete()) saved++
                } catch(e:CancellationException){throw e} catch(_:Exception){}
            }
            if(dirs.isEmpty()) "" else "Восстановлено ZIP: $saved из ${dirs.size}. См. «Сессии». Исходники сохранены."
        }
    }
    if(notice.isNotEmpty()) Text(notice)
}
