package ru.mazda3bl.diagnostic

internal fun matches38(saved:String?, current:String?) =
    !saved.isNullOrBlank() && saved.equals(current,ignoreCase=true)

internal fun pending38(results:Map<String,String>,ids:Map<String,String>):Set<String> {
    fun valid(value:String?):Boolean = !value.isNullOrBlank() &&
        listOf("нет подтверждённого ответа","неполный или неожиданный ответ","команда отклонена","NRC ")
            .none{value.startsWith(it,true)}
    val counts=counts37(results)
    return moduleTargets.filter { (name,id) ->
        val key="$name (${id.toString(16).uppercase()})"
        val rows=ids[key]?.lines().orEmpty()
        counts[name]==null ||
            !valid(rows.firstOrNull{it.startsWith("Номер F187 • ")}?.substringAfter(" • ")) ||
            !valid(rows.firstOrNull{it.startsWith("ПО F189 • ")}?.substringAfter(" • "))
    }.keys
}

internal fun reconnectDelay38(attempt:Int)=3 shl (attempt.coerceIn(1,3)-1)
