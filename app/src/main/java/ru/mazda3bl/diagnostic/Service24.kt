package ru.mazda3bl.diagnostic

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import org.json.JSONArray
import org.json.JSONObject

internal data class Work24(val title:String,val day:LocalDate,val km:Int,val cost:Long,val interval:Int,val months:Int,val note:String) {
    fun json()=JSONObject().put("title",title).put("day",day.toString()).put("km",km).put("cost",cost)
        .put("interval",interval).put("months",months).put("note",note)
    fun due(now:LocalDate,odo:Int?):String {
        val date=if(months>0) day.plusMonths(months.toLong()) else null
        val limit=if(interval>0) km+interval else null
        val late=(date!=null && now>=date)||(odo!=null && limit!=null && odo>=limit)
        val text=listOfNotNull(limit?.let{"$it км"},date?.toString()).joinToString(" или ")
        return if(text.isEmpty()) "" else (if(late) "Срок наступил • " else "Следующее ТО • ")+text
    }
}
internal fun price24(input:String):Long?=input.trim().replace(',','.').takeIf{it.matches(Regex("[0-9]{1,8}([.][0-9]{1,2})?"))}
    ?.toBigDecimalOrNull()?.movePointRight(2)?.longValueExact()

private fun readWork24(raw:String):List<Work24>{
    val arr=JSONArray(raw)
    return (0 until arr.length()).map{
        val j=arr.getJSONObject(it)
        Work24(j.getString("title"),LocalDate.parse(j.getString("day")),j.getInt("km"),j.getLong("cost"),j.getInt("interval"),j.getInt("months"),j.getString("note"))
    }
}
@Composable
internal fun Service24(){
    val ctx=LocalContext.current
    val prefs=remember{ctx.getSharedPreferences("service24",Context.MODE_PRIVATE)}
    var raw by remember{mutableStateOf(prefs.getString("items","[]") ?: "[]")}
    val list=remember(raw){runCatching{readWork24(raw)}.getOrNull()}
    if(list==null){Text("Не удалось прочитать журнал. Данные не перезаписаны.");return}
    val items=remember(list){list.sortedWith(compareByDescending<Work24>{it.day}.thenByDescending{it.km})}
    var odo by remember{mutableStateOf(prefs.getString("odo","").orEmpty())}
    var date by remember{mutableStateOf(LocalDate.now().toString())}
    var km by remember{mutableStateOf(odo)}
    var cost by remember{mutableStateOf("")}
    var interval by remember{mutableStateOf("")}
    var months by remember{mutableStateOf("")}
    var note by remember{mutableStateOf("")}
    var title by remember{mutableStateOf("Масло двигателя")}
    var notice by remember{mutableStateOf("")}
    var menu by remember{mutableStateOf(false)}
    var limit by remember{mutableIntStateOf(10)}
    val now=LocalDate.now()
    val current=odo.toIntOrNull()
    val total=items.sumOf{it.cost}/100.0
    Text("Обслуживание и ремонт",style=MaterialTheme.typography.titleLarge)
    OutlinedTextField(odo,{if(it.length<=7 && it.all(Char::isDigit)){odo=it;prefs.edit().putString("odo",it).apply()}},label={Text("Текущий пробег, км")},singleLine=true)
    val distance=current?.minus(items.minOfOrNull{it.km} ?: current)
    Text("Расходы на ТО и ремонт • %.2f ₽".format(total))
    if(distance!=null && distance>0 && items.all{it.km<=current!!}) Text("%.2f ₽/км с первой записи, без топлива".format(total/distance))
    items.distinctBy{it.title}.forEach { w->
        val status=w.due(now,current)
        if(status.isNotBlank()) Text(w.title+" • "+status,color=if(status.startsWith("Срок")) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
    }
    Text("Интервалы задаются по вашему регламенту. При двух условиях действует более раннее.")
    Box {
        OutlinedButton(onClick={menu=true}){Text(title+" ▾")}
        DropdownMenu(expanded=menu,onDismissRequest={menu=false}){
            listOf("Масло двигателя","Масло АКПП","Воздушный фильтр","Масляный фильтр","Салонный фильтр","Свечи","Антифриз","Тормозная жидкость","Ремонт","Другое").forEach { name->
                DropdownMenuItem(text={Text(name)},onClick={title=name;menu=false})
            }
        }
    }
    OutlinedTextField(date,{date=it.take(10)},label={Text("Дата ГГГГ-ММ-ДД")},singleLine=true)
    OutlinedTextField(km,{km=it.take(7)},label={Text("Пробег на дату работ, км")},singleLine=true)
    OutlinedTextField(cost,{cost=it.take(11)},label={Text("Сумма, ₽")},singleLine=true)
    OutlinedTextField(interval,{interval=it.take(6)},label={Text("Интервал, км • необязательно")},singleLine=true)
    OutlinedTextField(months,{months=it.take(3)},label={Text("Интервал, мес. • необязательно")},singleLine=true)
    OutlinedTextField(note,{note=it.take(250)},label={Text("Работы, материалы, заметки")})
    Button(onClick={
        val day=runCatching{LocalDate.parse(date)}.getOrNull()
        val n=km.toIntOrNull()
        val cents=price24(cost)
        val step=interval.ifBlank{"0"}.toIntOrNull()
        val period=months.ifBlank{"0"}.toIntOrNull()
        if(day==null || day>now || n==null || n<0 || cents==null || step==null || step<0 || period==null || period<0){
            notice="Проверьте дату, пробег, сумму и интервалы."
        }else{
            val w=Work24(title,day,n,cents,step,period,note.trim())
            if(w in list) notice="Такая запись уже есть"
            else{
                val next=JSONArray(raw).put(w.json()).toString()
                prefs.edit().putString("previous",raw).putString("items",next).apply()
                raw=next;cost="";note="";interval="";months=""
                if(n>(current ?: -1)){odo=n.toString();prefs.edit().putString("odo",odo).apply()}
                notice="Запись сохранена"
            }
        }
    }){Text("Добавить запись")}
    Text(notice)
    if(prefs.contains("previous")) TextButton(onClick={
        raw=prefs.getString("previous","[]") ?: "[]"
        prefs.edit().putString("items",raw).remove("previous").apply()
        notice="Последнее добавление отменено"
    }){Text("Отменить последнее добавление")}
    items.take(limit).forEach{ w->
        Card(Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp)){
            Text(w.title+" • "+w.day)
            Text("${w.km} км • %.2f ₽".format(w.cost/100.0))
            if(w.note.isNotBlank()) Text(w.note)
        }}
        Spacer(Modifier.height(6.dp))
    }
    if(items.size>limit)TextButton(onClick={limit+=10}){Text("Показать ещё")}
}
