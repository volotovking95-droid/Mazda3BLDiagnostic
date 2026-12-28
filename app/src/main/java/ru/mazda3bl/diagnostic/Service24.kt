package ru.mazda3bl.diagnostic

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.time.LocalDate

internal data class Work24(val title:String,val day:LocalDate,val km:Int,val cost:Long,val interval:Int,val months:Int,val note:String) {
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


// Keep the legacy TSV schema, including the optional next-mileage and price fields.
internal fun parseWork24(row:String):Work24? {
    val f=row.split('\t')
    if(f.size !in 3..5) return null
    val date=runCatching{LocalDate.parse(f[0])}.getOrNull() ?: return null
    val at=f[2].removeSuffix(" км").toIntOrNull()?.takeIf{it>=0} ?: return null
    val label=f[1].substringBefore(" • ").substringBefore(" [мес=").trim()
    val months=f[1].substringAfterLast(" [мес=","").removeSuffix("]").toIntOrNull()?.takeIf{it in 1..999} ?: 0
    val next=f.drop(3).firstOrNull{it.startsWith("Следующее ТО при ")}?.removePrefix("Следующее ТО при ")?.removeSuffix(" км")?.toIntOrNull()
    val amount=f.last().takeIf{it.endsWith(" ₽")}?.removeSuffix(" ₽")?.replace(',','.')?.toBigDecimalOrNull()
    val cents=amount?.takeIf{it.signum()>=0 && it<=java.math.BigDecimal("99999999.99")}?.movePointRight(2)?.setScale(0,java.math.RoundingMode.HALF_UP)?.toLong() ?: 0L
    return Work24(label,date,at,cents,if(next!=null && next>at)next-at else 0,months,f[1])
}

@Composable
internal fun ServiceStats24(rows:List<Work24>){
    val ctx=LocalContext.current
    val prefs=remember{ctx.getSharedPreferences("service24",0)}
    var odo by remember{mutableStateOf(prefs.getString("odo","").orEmpty())}
    val current=odo.toIntOrNull()
    val total=rows.sumOf{it.cost}/100.0
    OutlinedTextField(odo,{if(it.length<=7 && it.all(Char::isDigit)){odo=it;prefs.edit().putString("odo",it).apply()}},label={Text("Текущий пробег, км")},singleLine=true)
    Text("Обслуживание и ремонт • %.2f ₽ по указанным суммам".format(total))
    val earliest=rows.minOfOrNull{it.km}
    if(current!=null && earliest!=null && current>earliest && rows.all{it.km<=current})
        Text("%.2f ₽/км с первой записи без бензина".format(total/(current-earliest)))
    if(current!=null && rows.any{it.km>current}) Text("Пробег меньше указанного в журнале")
    for(w in rows.asReversed().sortedWith(compareByDescending<Work24>{it.day}.thenByDescending{it.km}).distinctBy{it.title}){
        val status=w.due(LocalDate.now(),current)
        if(status.isNotBlank()) Text(w.title+" • "+status,color=if(status.startsWith("Срок")) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
    }
}
