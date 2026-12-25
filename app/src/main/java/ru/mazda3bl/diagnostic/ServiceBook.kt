package ru.mazda3bl.diagnostic

import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.*
import java.io.File
import java.time.LocalDate

@Composable
internal fun ServiceBook() {
    val context = LocalContext.current
    val root = context.noBackupFilesDir
    val scope = rememberCoroutineScope()
    var expanded by remember { mutableStateOf(false) }
    TextButton(onClick={ expanded = !expanded }) {
        Text(if(expanded) "Свернуть журнал" else "Обслуживание и история сбросов")
    }
    if (!expanded) return
    var description by remember { mutableStateOf("") }
    var km by remember { mutableStateOf("") }
    var cost by remember { mutableStateOf("") }
    var next by remember { mutableStateOf("") }
    var date by remember { mutableStateOf(LocalDate.now().toString()) }
    var message by remember { mutableStateOf("") }
    var entries by remember { mutableStateOf("") }
    var revision by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    val book = File(root,"maintenance.tsv")
    LaunchedEffect(revision) {
        entries = withContext(Dispatchers.IO) {
            runCatching {
                val work = if(book.exists()) book.readLines().takeLast(30).reversed().map { it.replace("\t"," • ") } else emptyList()
                val history = File(root,"dtc-history").listFiles().orEmpty().filter { it.extension=="txt" }
                    .sortedByDescending { it.lastModified() }.take(5).map { "До сброса\n" + it.readText() }
                (work+history).joinToString("\n\n").ifBlank { "Записей пока нет" }
            }.getOrDefault("Ошибка чтения журнала")
        }
    }
    Text("Записи хранятся на телефоне до удаления приложения. Интервал задаёте вы.")
    OutlinedTextField(date,{date=it},label={Text("Дата ГГГГ-ММ-ДД")},singleLine=true)
    OutlinedTextField(description,{description=it.take(180)},label={Text("Работа и расходники")},singleLine=true)
    OutlinedTextField(km,{km=it},label={Text("Пробег, км")},singleLine=true)
    OutlinedTextField(next,{next=it},label={Text("Следующее ТО, км (необязательно)")},singleLine=true)
    OutlinedTextField(cost,{cost=it},label={Text("Стоимость, ₽ (необязательно)")},singleLine=true)
    Button(enabled=!busy,onClick={
        val day = runCatching { LocalDate.parse(date) }.getOrNull()
        val at = km.toIntOrNull()
        val due = next.toIntOrNull()
        val amount = cost.replace(',','.').toDoubleOrNull()
        if (day==null || day>LocalDate.now() || at==null || at<0 || description.isBlank() ||
            (next.isNotBlank() && (due==null || due<=at)) ||
            (cost.isNotBlank() && (amount==null || !amount.isFinite() || amount<0))) {
            message="Проверьте дату, работу, пробег и стоимость"
        } else {
            val row = listOfNotNull(day.toString(),description.trim().replace(Regex("\\s+")," "),"$at км",
                due?.let { "Следующее ТО при $it км" },amount?.let { "$it ₽" }).joinToString("\t")
            busy=true
            scope.launch {
                try {
                    withContext(Dispatchers.IO) { book.appendText(row+"\n") }
                    revision++
                    description=""
                    next=""
                    cost=""
                    message="Запись сохранена"
                } catch(e:java.io.IOException) { message="Не удалось записать" }
                finally { busy=false }
            }
        }
    }) { Text("Добавить запись") }
    Text(message)
    Text("Последние 30 работ и 5 отчётов перед сбросом",style=MaterialTheme.typography.titleSmall)
    Text(entries,style=MaterialTheme.typography.bodySmall)
}
