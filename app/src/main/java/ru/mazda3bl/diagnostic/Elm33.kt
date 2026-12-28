package ru.mazda3bl.diagnostic

internal fun can33(number:String, description:String=""):String {
    fun clean(s:String)=s.uppercase().filterNot{it.isWhitespace()}
    val n=clean(number).removePrefix("ATDPN").removePrefix("A")
    if(n in setOf("6","8")) return n
    if(n !in setOf("", "?","ERROR")) return ""
    return when(clean(description).removePrefix("ATDP").removePrefix("AUTO,").removePrefix("ISO15765-4")){
        "CAN11/500","CAN(11BIT,500KBAUD)" -> "6"
        "CAN11/250","CAN(11BIT,250KBAUD)" -> "8"
        else -> ""
    }
}

internal suspend fun protocol33(ask:suspend(String)->String):String {
    val n=ask("ATDPN")
    return can33(n).ifEmpty{can33(n,ask("ATDP"))}.ifEmpty{n.trim()}
}

internal fun link33(times:List<Long>, attempts:Int):String {
    val prefix="Автомобиль • обороты 010C • ответов "+times.size+"/"+attempts
    if(times.isEmpty()) return prefix+" • проверь зажигание и связь с ЭБУ"
    val t=times.sorted()
    val median=(t[(t.size-1)/2]+t[t.size/2])/2
    return prefix+" • медиана "+median+" мс • максимум "+t.last()+" мс"+
        if(times.size<attempts) " • есть пропуски" else ""
}
