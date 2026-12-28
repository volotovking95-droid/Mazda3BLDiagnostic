package ru.mazda3bl.diagnostic

// Only accept complete classic CAN ISO-TP frames from the expected response ID.
internal fun identify34(raw:String,id:Int,did:String):String {
    val addr=(id+8).toString(16).uppercase()
    val lines=raw.lineSequence().map{it.uppercase().filterNot{c->c.isWhitespace()}}
        .filter{it.startsWith(addr)}.map{it.drop(addr.length)}.toList()
    if(lines.isEmpty())return if(raw.trim()=="?") "команда отклонена ELM" else "нет подтверждённого ответа $addr"
    val invalid="неполный или неожиданный ответ $addr"
    if(lines.any{!it.matches(Regex("([0-9A-F]{2}){2,8}"))})return invalid
    val first=lines.first()
    val length:Int
    var data:String
    if(first.startsWith("0")){
        length=first.take(2).toInt(16)
        if(length !in 3..7 || lines.size!=1)return invalid
        data=first.drop(2)
    }else{
        if(!first.startsWith("10") || first.length!=16)return invalid
        length=first.take(4).toInt(16)-4096
        if(length !in 8..96 || lines.size!=1+(length-6+6)/7)return invalid
        data=first.drop(4)
        for(i in 1 until lines.size){
            if(!lines[i].startsWith("2"+i.toString(16).uppercase()) || (i<lines.lastIndex && lines[i].length!=16))return invalid
            data+=lines[i].drop(2)
        }
    }
    if(data.length<length*2)return invalid
    data=data.take(length*2)
    if(data.startsWith("7F22") && length==3)return "NRC "+data.takeLast(2)
    if(!data.startsWith("62"+did) || length<=3)return invalid
    val hex=data.drop(6)
    val chars=hex.chunked(2).map{it.toInt(16)}
    val label=if(chars.all{it in 32..126}) chars.map{it.toChar()}.joinToString("").trim() else ""
    return label.ifBlank{"HEX "+hex}
}

internal val checks34=linkedMapOf(
    "Автозапирание" to "BCM • Проверь обычное поведение дверей при следующей поездке. После остановки отметь, отпираются ли они при возврате в P. Варианты настройки приведены ниже.",
    "Комфортный поворотник" to "Приборная панель • На стоянке включи зажигание, слегка нажми и отпусти рычаг без фиксации. Посчитай вспышки.",
    "Подсветка салона" to "BCM • Установи плафон в DOOR, закрой двери и замерь время до выключения света без постановки на охрану.",
    "Автосвет" to "Проверь положение AUTO на переключателе и реакцию фар в сумерках. Одного положения AUTO недостаточно для подтверждения работы.",
    "Круиз-контроль" to "PCM • Проверь кнопки CRUISE и SET на руле. Индикатор при включении главной кнопки подтверждает только индикацию. Для дооснащения нужно сверить проводку и версию PCM.",
    "Климат DUAL" to "Климат • Если кнопка DUAL есть, выключи DUAL и поверни регулятор водителя. Проверь обе температуры. Включи DUAL и измени температуру пассажира отдельно.",
    "Стёкла с ключа" to "На стоянке снаружи при пустом салоне удерживай отпирание на штатном ключе несколько секунд. Проверь открытие. Отсутствие реакции не доказывает отсутствие опции."
)

internal fun report34(ids:Map<String,String>,notes:Map<String,String>,adapter:String)=buildString{
    appendLine("ELM327 • "+adapter.ifBlank{"нет теста"})
    appendLine("Предварительные адреса • идентификация")
    ids.forEach{(k,v)->appendLine("$k • $v")}
    appendLine("Ручные отметки владельца")
    checks34.keys.forEach{appendLine(it+" • "+(notes[it]?:"Не проверено"))}
}
