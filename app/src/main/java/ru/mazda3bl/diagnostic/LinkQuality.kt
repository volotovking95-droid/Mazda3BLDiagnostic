package ru.mazda3bl.diagnostic

import kotlinx.coroutines.*
import java.io.IOException
import java.io.InputStream

internal suspend fun readElmFrame(input:InputStream,timeout:Long,clock:()->Long):String {
    val started=clock()
    val buf=ByteArray(1024)
    val result=StringBuilder()
    while(clock()-started<timeout){
        val n=input.available()
        if(n<=0){ delay(8); continue }
        val count=input.read(buf,0,minOf(n,buf.size))
        if(count<0) throw IOException("ELM327: соединение закрыто")
        if(count==0){ delay(8); continue }
        val part=String(buf,0,count,Charsets.US_ASCII)
        val data=part.substringBefore('>')
        if(result.length+data.length>32768) throw IOException("ELM327: превышен размер ответа")
        result.append(data)
        if('>' in part) return result.toString().trim()
    }
    throw IOException("ELM327: нет завершённого ответа")
}

internal class CycleQuality {
    private var total=0L
    private var paired=0L
    private var rpmOnly=0L
    private var speedOnly=0L
    private var slowest=0L
    private var sum=0L
    private var gaps=0L
    private var worst=0L
    fun add(rpm:Double?,speed:Double?,duration:Long){
        total++
        when {
            rpm!=null && speed!=null -> paired++
            rpm!=null -> rpmOnly++
            speed!=null -> speedOnly++
        }
        gaps=if(speed==null) gaps+1 else 0
        worst=maxOf(worst,gaps)
        slowest=maxOf(slowest,duration)
        sum+=duration
    }
    fun report()=if(total==0L) "Нет циклов опроса" else
        "Обороты и скорость: $paired/$total (${100*paired/total}%) • только обороты: $rpmOnly • только скорость: $speedOnly • без обоих: ${total-paired-rpmOnly-speedOnly}\nЦикл, среднее / максимум: ${sum/total} / $slowest мс • пропусков скорости подряд: $worst (максимум)"
}

// A Bluetooth write can block before the prompt reader starts its own timeout.
// Close only the socket captured by this command, never a later connection.
internal suspend fun guardExchange38(limit:Long,close:()->Unit,exchange:suspend ()->String):String =
    coroutineScope {
        val pending=java.util.concurrent.atomic.AtomicBoolean(true)
        val watchdog=launch(Dispatchers.IO,start=CoroutineStart.UNDISPATCHED){
            delay(limit)
            if(pending.compareAndSet(true,false)) runCatching { close() }
        }
        try {
            val value=exchange()
            if(!pending.compareAndSet(true,false)) throw IOException("ELM327: превышено время обмена")
            value
        } finally {
            pending.set(false)
            watchdog.cancel()
        }
    }
