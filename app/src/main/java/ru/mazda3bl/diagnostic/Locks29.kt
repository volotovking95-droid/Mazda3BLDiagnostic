package ru.mazda3bl.diagnostic

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

internal val modes29=listOf(
    "Отключить автозапирание",
    "Запирать примерно при 20 км/ч",
    "Запирать примерно при 20 км/ч, отпирать при переводе зажигания из ON в ACC или OFF",
    "Запирать при выходе из P с включённым зажиганием",
    "Запирать при выходе из P и отпирать при возврате в P с включённым зажиганием"
)
@Composable
internal fun Locks29(){
    var choice by rememberSaveable { mutableIntStateOf(0) }
    var menu by remember { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth()){
        Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text("Центральный замок • АКПП",style=MaterialTheme.typography.titleMedium)
            Text("Mazda 3 2010 • США, стр. 3-37 и 3-38. Сверьте с руководством своей машины. Нужна кнопка центрального замка на двери водителя.")
            Box {
                OutlinedButton(onClick={menu=true},modifier=Modifier.fillMaxWidth()){
                    Text(if(choice==0)"Выбрать режим из пяти ▾" else "Режим $choice • изменить ▾")
                }
                DropdownMenu(expanded=menu,onDismissRequest={menu=false}){
                    modes29.forEachIndexed{i,title->
                        DropdownMenuItem(text={Text("${i+1} • $title")},onClick={choice=i+1;menu=false})
                    }
                }
            }
            if(choice>0){
                Text(modes29[choice-1],style=MaterialTheme.typography.titleSmall)
                Text("Выбрана инструкция. Настройка выполняется кнопкой в машине.")
                Text("1. На стоянке закройте все двери. Включите зажигание ON.")
                Text("2. В течение 10 с зажмите кнопку запирания на двери водителя. Дождитесь сигнала примерно через 8 с и отпустите. Если сигнала нет, остановитесь.")
                Text("3. Нажмите сторону отпирания ровно $choice раз. Для отмены до завершения нажмите запирание.")
                Text("4. Примерно через 3 с проверьте число сигналов • $choice. Без подтверждения результат неизвестен.")
                TextButton(onClick={choice=0}){Text("Закрыть инструкцию")}
            }
        }
    }
}