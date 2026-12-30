package ru.mazda3bl.diagnostic

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

internal val symptoms28=linkedMapOf(
    "Общая проверка" to "Считайте коды и стоп-кадр до сброса. Сохраните отчёт для сравнения после ремонта.",
    "Плохо заводится" to "Начните ручную запись до запуска. Сравните ОЖ и впуск, напряжение до и во время прокрутки, обороты стартера. Один снимок после запуска не покажет просадку.",
    "Плавают обороты" to "Запишите прогретый холостой ход. Сопоставьте обороты, нагрузку, MAF и коррекции STFT / LTFT в замкнутом контуре.",
    "Горит Check Engine" to "Сопоставьте сохранённые и ожидающие коды с температурой, оборотами и нагрузкой из стоп-кадра.",
    "Пропадает тяга" to "Сравните дроссель, нагрузку, расход воздуха и коррекции в записи события и после устранения причины.",
    "Климат и U0164" to "Сохраните код и статус из IC. Отметьте, работают ли панель климата и обдув. Сравните с повторной проверкой после нового запуска.",
    "Толчки АКПП" to "Проверьте ответы блока коробки и сохранённые коды. Сопоставьте A4, скорость и обороты в записи. Расчётная передача не подтверждает положение селектора.",
    "Электрика и связь" to "Сравните напряжение ЭБУ и адаптера. Проверьте неполные циклы и повторите опрос блоков. Отсутствие ответа не доказывает отказ."
)

internal val options28=linkedMapOf(
    "Замки и охрана" to listOf("Запирание при движении","Отпирание при выключении зажигания","Звук при закрытии","Штатная сигнализация"),
    "Стеклоподъёмники" to listOf("Управление с ключа","Комфортное закрытие"),
    "Свет" to listOf("Количество миганий поворотников","Дневные ходовые огни","Освещение салона"),
    "Приборы и оснащение" to listOf("Параметры приборной панели","Круиз-контроль при наличии оборудования")
)

internal fun evidence28(results:Map<String,String>):String {
    val count=results.values.count{it.startsWith("DTC:")}
    val denied=results.values.count{it.startsWith("Ответ NRC")}
    return if(results.isEmpty())"Результатов опроса нет"
    else "Адресов в отчёте — ${results.size} • счётчик DTC получен от $count • отказов NRC — $denied"
}

@Composable
internal fun Symptoms28(name:String,choose:(String)->Unit){
    var open by remember{mutableStateOf(false)}
    Box {
        OutlinedButton(onClick={open=true},modifier=Modifier.fillMaxWidth()){Text("Симптом • $name ▾")}
        DropdownMenu(expanded=open,onDismissRequest={open=false}){
            symptoms28.keys.forEach{key->DropdownMenuItem(text={Text(key)},onClick={choose(key);open=false})}
        }
    }
    Text(symptoms28[name].orEmpty(),style=MaterialTheme.typography.bodyMedium)
}

@Composable
internal fun Options28(online:Boolean,blocked:Boolean,busy:Boolean,results:Map<String,String>,connect:()->Unit,
    scan:()->Unit,export:()->Unit,canExport:Boolean, ids:Map<String,String>, notes:MutableMap<String,String>,adapter:String, identify:()->Unit, combined:()->Unit,retry:()->Unit){
    var group by remember{mutableStateOf("")}
    Text("Скрытые функции",style=MaterialTheme.typography.titleLarge)
    Text("Автозапирание через кнопку двери • ELM327 не требуется",color=MaterialTheme.colorScheme.primary)
    Text("Запись в BCM через адаптер недоступна.")

    Locks29(blocked || busy)
    Text("Дополнительные настройки • зависят от комплектации",style=MaterialTheme.typography.titleMedium)
    Text("Свет салона • задержка после закрытия дверей 7,5 / 15 / 30 / 60 с при поддержке BCM.")
    Text("Автосвет • чувствительность при наличии датчика и режима AUTO.")
    Text("Бесключевой доступ AKE • повторная блокировка через 30 / 60 / 90 с при поддержке блока.")
    Text("Ниже перечислены варианты для проверки. Наличие ответа BCM или IC не подтверждает возможность кодирования.")
    Text("Диагностика блоков",style=MaterialTheme.typography.titleMedium)
    Card(Modifier.fillMaxWidth()){
        Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text(if(online)evidence28(results) else "Нет подключения к автомобилю")
            Text("Опрос на стоянке читает ответы блоков и счётчики ошибок. Он не считывает заводскую конфигурацию.",style=MaterialTheme.typography.bodySmall)
            Button(enabled=!busy,onClick=if(online)scan else connect,modifier=Modifier.fillMaxWidth()){
                Text(if(busy)"Подождите…" else if(online)"Опросить блоки" else "К подключению ELM327")
            }
            if(online){
                OutlinedButton(enabled=!busy,onClick=combined,modifier=Modifier.fillMaxWidth()){Text("Проверить ошибки и идентифицировать блоки")}
                OutlinedButton(enabled=!busy,onClick=identify,modifier=Modifier.fillMaxWidth()){Text("Прочитать номера блоков и версии ПО")}
                Text("Только на стоянке. Адреса предварительные. Блок может не поддерживать F187 или F189. NRC означает отрицательный ответ.",style=MaterialTheme.typography.bodySmall)
                if(busy)Text("Идёт проверка…")
                if((results.isNotEmpty() || ids.isNotEmpty()) && pending38(results,ids).isNotEmpty())OutlinedButton(enabled=!busy,onClick=retry){Text("Повторить только неполные ответы")}
                if(ids.isNotEmpty())Text(matrix37(ids,notes))
                ids.forEach{(key,value)->Text("$key\\n$value".replace("\\n","\n"))}
                Text(adapter.ifBlank{"Для проверки связи открой «Связь и данные» → «Проверить ELM327»."})
            }
            if(online && (results.isNotEmpty() || ids.isNotEmpty() || notes.isNotEmpty() || adapter.isNotBlank())){
                if(results.isNotEmpty())Text(priorities37(results))
                results.forEach{(key,value)->Text("$key • $value",style=MaterialTheme.typography.bodySmall)}
                OutlinedButton(enabled=canExport && !busy,onClick=export){Text("Сохранить паспорт BCM и отчёт блоков")}
            }
        }
    }
    Text("Проверка оснащения",style=MaterialTheme.typography.titleMedium)
    Text("Отметки вручную действуют до смены подключения. Сохрани отчёт до отключения. Кнопки ниже не меняют настройки автомобиля.")
    checks34.forEach{(title,detail)->
        OutlinedButton(onClick={group=if(group==title)"" else title},modifier=Modifier.fillMaxWidth()){
            Text(title+" • "+(notes[title]?:"Не проверено"))
        }
        if(group==title){
            Text(detail)
            listOf("Работает","Нет реакции","Нет оборудования","Не проверено").forEach{state->
                TextButton(onClick={if(state=="Не проверено")notes.remove(title) else notes[title]=state;group=""}){Text(state)}
            }
        }
    }
    Text("Другие возможности",style=MaterialTheme.typography.titleMedium)
    options28.forEach{(title,items)->
        OutlinedButton(onClick={group=if(group==title)"" else title},modifier=Modifier.fillMaxWidth()){
            Text(title+if(group==title)" ▴" else " ▾")
        }
        if(group==title)items.forEach{Text("• $it")}
    }
    Text("Для записи через адаптер нужны подтверждённая схема параметров конкретного блока, совместимый адаптер и проверенная резервная копия. Сохранённые ответы блоков для восстановления не подходят.",style=MaterialTheme.typography.bodySmall)
}
