package ru.mazda3bl.diagnostic

import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.*
import java.io.File
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.LocalDate

@Composable
internal fun ServiceBook() {
    val context = LocalContext.current
    val root = context.noBackupFilesDir
    val scope = rememberCoroutineScope()
    var expanded by remember { mutableStateOf(true) }
    TextButton(onClick={ expanded = !expanded }) {
        Text(if(expanded) "Свернуть журнал" else "Обслуживание и история сбросов")
    }
    if (!expanded) return
    var rows24 by remember {mutableStateOf<List<Work24>>(emptyList())}
    var months24 by remember {mutableStateOf("")}
    var type24 by remember {mutableStateOf("")}
    var menu24 by remember {mutableStateOf(false)}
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
    val saveBook = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri!=null && !busy) scope.launch {
            busy=true
            try {
                withContext(Dispatchers.IO) {
                    check(book.isFile && book.length()>0)
                    checkNotNull(context.contentResolver.openOutputStream(uri,"wt")).bufferedWriter().use { writer ->
                        writer.write(BOOK_HEADER+"\n")
                        book.bufferedReader().use { it.copyTo(writer) }
                    }
                }
                message="Копия журнала ТО сохранена"
            } catch(e:Exception) { message="Не удалось сохранить копию. Проверьте записи и место на устройстве." }
            finally { busy=false }
        }
    }
    val importBook = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri!=null && !busy) scope.launch {
            busy=true
            try {
                val count=withContext(Dispatchers.IO) {
                    val bytes=checkNotNull(context.contentResolver.openInputStream(uri)).use { input ->
                        val buffer=java.io.ByteArrayOutputStream()
                        val block=ByteArray(8192)
                        while(true) {
                            val size=input.read(block)
                            if(size<0) break
                            require(buffer.size()+size<=2_000_000)
                            buffer.write(block,0,size)
                        }
                        buffer.toByteArray()
                    }
                    val rows=bookRows(bytes.toString(Charsets.UTF_8))
                    val existing=if(book.exists()) book.readLines() else emptyList()
                    val added=newBookRows(existing,rows)
                    if(added.isNotEmpty()) {
                        val temp=File.createTempFile("maintenance",".tmp",root)
                        try {
                            temp.writeText((existing+added).joinToString("\n",postfix="\n"))
                            Files.move(temp.toPath(),book.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
                        } finally { temp.delete() }
                    }
                    added.size
                }
                message="Добавлено записей • $count"
                revision++
            } catch(e:Exception) { message="Импорт отменён. Нужна копия журнала ТО до 2 МБ." }
            finally { busy=false }
        }
    }
    LaunchedEffect(revision) {
        rows24=withContext(Dispatchers.IO){runCatching{if(book.exists())book.useLines{seq->seq.mapNotNull(::parseWork24).toList()} else emptyList()}.getOrDefault(emptyList())}
        entries = withContext(Dispatchers.IO) {
            runCatching {
                val work = if(book.exists()) book.readLines().takeLast(30).reversed().map { it.replace("\t"," • ") } else emptyList()
                val history = File(root,"dtc-history").listFiles().orEmpty().filter { it.extension=="txt" }
                    .sortedByDescending { it.lastModified() }.take(5).map { "До сброса\n" + it.readText() }
                (work+history).joinToString("\n\n").ifBlank { "Записей пока нет" }
            }.getOrDefault("Ошибка чтения журнала")
        }
    }
    ServiceStats24(rows24)
    Text("Копия включает только работы и расходы. При импорте точные повторы пропускаются.")
    TextButton(enabled=!busy,onClick={saveBook.launch("Mazda-TO-${LocalDate.now()}.txt")}) { Text("Сохранить копию ТО") }
    TextButton(enabled=!busy,onClick={importBook.launch(arrayOf("*/*"))}) { Text("Добавить записи из копии") }
    Box {
        OutlinedButton(onClick={menu24=true}){Text(type24.ifEmpty{"Выбрать вид работ"}+" ▾")}
        DropdownMenu(expanded=menu24,onDismissRequest={menu24=false}){
            listOf("Масло двигателя","Масло АКПП","Воздушный фильтр","Масляный фильтр","Салонный фильтр","Свечи","Антифриз","Тормозная жидкость","Ремонт","Другое").forEach { name->
                DropdownMenuItem(text={Text(name)},onClick={type24=if(name=="Другое") "" else name;menu24=false})
            }
        }
    }
    Text("Срок по пробегу или дате, что наступит раньше. Для каждого вида работ берётся последняя запись.")
    OutlinedTextField(months24,{months24=it.take(3)},label={Text("Интервал, месяцев (необязательно)")},singleLine=true)
    OutlinedTextField(date,{date=it},label={Text("Дата ГГГГ-ММ-ДД")},singleLine=true)
    OutlinedTextField(description,{description=it.take(130)},label={Text("Работа и расходники")},singleLine=true)
    OutlinedTextField(km,{km=it},label={Text("Пробег, км")},singleLine=true)
    OutlinedTextField(next,{next=it},label={Text("Следующее ТО, км (необязательно)")},singleLine=true)
    OutlinedTextField(cost,{cost=it},label={Text("Стоимость, ₽ (необязательно)")},singleLine=true)
    Button(enabled=!busy,onClick={
        val day = runCatching { LocalDate.parse(date) }.getOrNull()
        val at = km.toIntOrNull()
        val due = next.toIntOrNull()
        val amount = price24(cost)?.let{it/100.0}
        val months=months24.ifBlank{"0"}.toIntOrNull()
        val work24=listOf(type24,description.trim()).filter{it.isNotBlank()}.joinToString(" • ")
        if (day==null || day>LocalDate.now() || at==null || at<0 || work24.isBlank() || months==null || months<0 ||
            (next.isNotBlank() && (due==null || due<=at)) ||
            (cost.isNotBlank() && (amount==null || !amount.isFinite() || amount<0))) {
            message="Проверьте дату, работу, пробег и стоимость"
        } else {
            val row = listOfNotNull(day.toString(),work24.replace(Regex("\\s+")," ")+(if(months>0) " [мес=$months]" else ""),"$at км",
                due?.let { "Следующее ТО при $it км" },amount?.let { "%.2f ₽".format(java.util.Locale.US,it) }).joinToString("\t")
            busy=true
            scope.launch {
                try {
                    withContext(Dispatchers.IO) { book.appendText(row+"\n") }
                    revision++
                    months24="";type24=""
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
