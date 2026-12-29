package ru.mazda3bl.diagnostic

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

@Composable
internal fun Locks29(blocked:Boolean){
    val prefs=LocalContext.current.getSharedPreferences("lockHistory39",0)
    var last by remember { mutableStateOf(prefs.getString("last","").orEmpty()) }
    var choice by rememberSaveable { mutableIntStateOf(0) }
    var menu by remember { mutableStateOf(false) }
    var step by remember { mutableIntStateOf(0) }
    var heard by remember { mutableIntStateOf(-1) }
    LaunchedEffect(blocked){ if(blocked) step=0 }
    Card(Modifier.fillMaxWidth()){
        Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text("Автозапирание • АКПП",style=MaterialTheme.typography.titleMedium)
            if(last.isNotEmpty()){
                Text("Ваша последняя отметка на телефоне • $last. Состояние BCM не считывалось.")
                TextButton(onClick={last="";prefs.edit().remove("last").apply()}){Text("Удалить отметку")}
            }
            Text("Mazda 3 2010, США, стр. 3-37 и 3-38. Для других рынков сверьте руководство машины. Нужна клавиша LOCK/UNLOCK на водительской двери.")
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
            if(choice in 1..5){
                Text(modes29[choice-1],style=MaterialTheme.typography.titleSmall)
                Button(enabled=!blocked,onClick={heard=-1;step=1}){Text("Начать настройку")}
                if(blocked)Text("Нужна стоянка. Выйдите из демо, завершите запись и опрос. При подключении нужна подтверждённая нулевая скорость.")
                Text("Режим 1 отключает автозапирание. Для возврата к прежнему режиму повторите процедуру с его номером.")
            }

        }
    }
    if(step>0 && !blocked && choice in 1..5){
        AlertDialog(onDismissRequest={step=0},
            title={Text("Режим $choice • "+when(step){1->"Подготовка";2->"На двери";else->"Проверка"})},
            text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)){
                when(step){
                    1->{
                        Text(modes29[choice-1])
                        Text("Автомобиль неподвижен, селектор в P, стояночный тормоз включён. Закройте все двери. Пока оставьте зажигание выключенным.")
                        Text("Сначала прочтите весь следующий экран. Нажимать кнопки телефона во время настройки не нужно. Если нет клавиши на двери или процедура не указана в вашем руководстве, не продолжайте.")
                    }
                    2->{
                        Text("UNLOCK × $choice",style=MaterialTheme.typography.headlineSmall)
                        Text("1. Включите зажигание ON. В течение 10 секунд начните удерживать LOCK на двери водителя.")
                        Text("2. Примерно через 8 секунд должен прозвучать сигнал. Отпустите LOCK. Если сигнала нет, остановитесь.")
                        Text("3. Нажмите UNLOCK ровно $choice раз. Лишнее нажатие изменит выбор. Для отмены во время настройки нажмите LOCK.")
                        Text("4. Подождите около 3 секунд. Посчитайте сигналы автомобиля без первого сигнала входа.")
                    }
                    else->{
                        Text("Сколько было сигналов после UNLOCK?")
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                            for(n in 1..5) OutlinedButton(onClick={heard=n},modifier=Modifier.weight(1f),contentPadding=PaddingValues(0.dp)){Text("$n")}
                        }
                        TextButton(onClick={heard=0}){Text("Не было сигнала входа")}
                        TextButton(onClick={heard=6}){Text("Нет подтверждения или не уверен")}
                        if(heard>=0) Text(lockReport39(choice,heard))
                    }
                }
            }},
            confirmButton={
                if(step<3) TextButton(onClick={step++}){Text(if(step==1)"Показать шаги" else "Проверить сигналы")}
                else if(lockMatch39(choice,heard,true,blocked)) TextButton(onClick={
                    last="режим $choice • "+java.text.SimpleDateFormat("dd.MM.yyyy HH:mm",java.util.Locale.US).format(java.util.Date())
                    prefs.edit().putString("last",last).apply();step=0
                }){Text("Сохранить отметку")}
            },dismissButton={TextButton(onClick={step=0}){Text("Закрыть")}})
    }
}
