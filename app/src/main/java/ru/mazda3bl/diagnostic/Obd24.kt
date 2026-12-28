package ru.mazda3bl.diagnostic

internal fun readiness24(b:List<Int>):String {
    if(b.size<4 || b.take(4).any{it !in 0..255}) return "Готовность не получена"
    val checked=mutableListOf<String>()
    val waiting=mutableListOf<String>()
    fun group(labels:List<String>,support:Int,missing:Int){
        labels.forEachIndexed{i,name->
            if(support and (1 shl i)!=0){
                if(missing and (1 shl i)!=0) waiting.add(name) else checked.add(name)
            }
        }
    }
    group(listOf("пропуски","топливо","компоненты"),b[1],b[1] shr 4)
    if(b[1] and 8==0) group(listOf("катализатор","нагрев катализатора","EVAP","вторичный воздух","хладагент","лямбда-зонды","нагрев зондов","EGR/VVT"),b[2],b[3])
    return "После сброса • завершено: "+checked.joinToString().ifEmpty{"—"}+
        "\nНе завершено: "+waiting.joinToString().ifEmpty{"—"}+
        (if(b[1] and 8!=0) "\nТип двигателя не соответствует бензиновому профилю" else "")+
        "\nГотовность означает выполнение теста. Результат проверяйте отдельно."
}

internal fun payload24(raw:String,prefix:String):List<Int>{
    val lines=raw.uppercase().lineSequence().map{it.filterNot(Char::isWhitespace)}.filter{it.isNotEmpty()}.toList()
    val hex=when{
        lines.size==1->lines.first()
        lines.size>1 && lines[0].matches(Regex("[0-9A-F]{3}")) -> {
            val chunks=lines.drop(1)
            if(chunks.indices.any{!chunks[it].startsWith((it%16).toString(16).uppercase()+":")}) return emptyList()
            val n=lines[0].toInt(16)*2
            val joined=chunks.joinToString(""){it.substringAfter(':')}
            if(joined.length<n) return emptyList()
            joined.take(n)
        }
        else->return emptyList()
    }
    if(!hex.startsWith(prefix)||hex.length%2!=0||!hex.matches(Regex("[A-F0-9]+"))) return emptyList()
    return hex.drop(prefix.length).chunked(2).map{it.toInt(16)}
}

internal fun mode24(mid:String,raw:String):String{
    val body=payload24(raw,"46")
    if(body.isEmpty() || body.size%9!=0 || body.chunked(9).any{it[0]!=mid.toInt(16)}) return "MID $mid • нет однозначного результата"
    return body.chunked(9).take(16).joinToString("\n"){p->
        "MID %02X TID %02X • UASID %02X • %02X%02X [%02X%02X…%02X%02X]".format(*p.toTypedArray())
    }
}

internal suspend fun inspect24(ask:suspend(String)->String):String{
    suspend fun stopped()=payload24(ask("010D"),"410D")==listOf(0)
    if(!stopped()) return "Нет подтверждения остановки. Тест отменён."
    val lines=mutableListOf(readiness24(payload24(ask("0101"),"4101")))
    val protocol=ask("ATDPN").trim().uppercase().removePrefix("A")
    if(protocol !in listOf("6","7","8","9")) return lines.joinToString()+"\nMode 06 • CAN не подтверждён"
    for(page in 0..160 step 32){
        if(!stopped()) return lines.joinToString("\n")+"\nОпрос остановлен"
        val id="%02X".format(page)
        val mask=payload24(ask("06$id"),"46$id")
        if(mask.size!=4){lines.add("Mode 06 • карта $id недоступна");break}
        val supported=(0..30).filter{mask[it/8] and (128 shr (it%8))!=0}.map{it+page+1}
        lines.add("Доступные MID • "+supported.joinToString{"%02X".format(it)}.ifBlank{"—"})
        for(mid in supported.filter{it in listOf(1,2,33,162,163,164,165)}){
            if(!stopped()) return lines.joinToString("\n")+"\nОпрос остановлен"
            val code="%02X".format(mid)
            val report=mode24(code,ask("06$code"))
            lines.add(if(mid in 162..165) "Пропуски • цилиндр ${mid-161}, тест ЭБУ\n$report" else report)
        }
        if(mask[3] and 1==0) break
    }
    lines.add("Mode 06 • кодированные значения и границы в HEX без пересчёта единиц. Не диагноз.")
    val o1=mutableListOf<Double>()
    val o2=mutableListOf<Double>()
    val pids=payload24(ask("0100"),"4100")
    if(pids.size==4 && pids[2] and 0x18==0x18){
        repeat(10){
            if(it%2==0 && !stopped()) return lines.joinToString("\n")+"\nЗамеры прерваны"
            for((pid,values) in listOf("14" to o1,"15" to o2)){
                payload24(ask("01$pid"),"41$pid").takeIf{it.size==2}?.let{values.add(it[0]/200.0)}
            }
        }
        for((i,values) in listOf(o1,o2).withIndex()){
            if(values.size>=5) lines.add("O₂ B1S%d • %.3f…%.3f В (%d)".format(i+1,values.min(),values.max(),values.size))
        }
        if(o1.size>=5 && o2.size>=5){
            val front=o1.max()-o1.min()
            val back=o2.max()-o2.min()
            lines.add(if(front<0.1) "Передний сигнал менялся мало, сравнение неинформативно." else "Размах второго к первому %.2f. Короткая выборка не определяет эффективность катализатора.".format(back/front))
        }
    } else lines.add("Пара стандартных PID 14/15 не подтверждена.")
    return lines.joinToString("\n")
}

internal fun frameHint24(c:String,values:Map<String,Double>):String {
    val r=values["0C"];val s=values["0D"]
    val mode=when{r==null || s==null->"режим неизвестен";s>0->"в движении";r>0->"на месте";else->"двигатель остановлен"}
    val sum=values["06"]?.let{short->values["07"]?.plus(short)}
    return "Условия • $mode"+(sum?.let{" • STFT + LTFT %+.1f п. п.".format(it)} ?: "")+
        if(c=="P0171" && sum!=null && sum>15 && s==0.0) "\nСравните коррекции на прогретой стоянке и в движении, проверьте герметичность впуска." else ""
}
