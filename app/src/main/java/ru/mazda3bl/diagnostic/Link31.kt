package ru.mazda3bl.diagnostic

internal fun answer31(raw:String,id:String,prefix:String,size:Int):String? {
    val pattern=Regex("^"+id+"(?:0?"+(size/2+prefix.length/2)+")?"+prefix+"([0-9A-F]{$size})(?:[0-9A-F]{2})*$")
    return raw.uppercase().split('|','\r','\n').firstNotNullOfOrNull{
        pattern.matchEntire(it.filterNot{c->c.isWhitespace()})?.groupValues?.get(1)
    }
}

// Caller enables CAN headers and restores the functional address.
internal suspend fun retry31(ask:suspend(String)->String):String {
    if(ask("ATSH7E1").trim()=="OK" && answer31(ask("0100"),"7E9","4100",8)!=null)
        return "Ответ 7E9 на OBD подтверждён • DTC не проверены"
    if(ask("ATSH7E0").trim()!="OK")return "PCM • адрес не установлен"
    val result=mutableListOf<String>()
    for(did in listOf("1E1C","1E12")){
        val data=answer31(ask("22"+did),"7E8","62"+did,if(did=="1E1C")4 else 2)
        if(data!=null)result.add("$did=$data")
    }
    return if(result.isEmpty())"PCM • нет подтверждённых DID"
        else "АКПП через PCM 7E8 • "+result.joinToString()+" • назначение данных не подтверждено"
}

internal fun raw35(did:String,reply:String):String? {
    val size=when(did){"1E12"->2;"1E1C"->4;else->return null}
    val raw=reply.trim().uppercase().replace(" ","")
    return raw.takeLast(size).takeIf { Regex("62"+did+"[0-9A-F]{$size}").matches(raw) }
}
