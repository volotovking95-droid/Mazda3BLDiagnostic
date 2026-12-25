package ru.mazda3bl.diagnostic

import android.app.*
import android.bluetooth.*
import android.content.Intent
import android.os.PowerManager
import android.os.SystemClock
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow

class TripService : Service() {
    companion object {
        internal val state=MutableStateFlow(TripState())
        @Volatile internal var finishing=false
        private const val CHANNEL="obd_recording"
    }
    private val worker=CoroutineScope(SupervisorJob()+Dispatchers.IO)
    @Volatile private var socket: BluetoothSocket?=null
    private var running=false
    private var lock:PowerManager.WakeLock?=null
    override fun onBind(intent:Intent?)=null

    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int {
        if(running) return START_NOT_STICKY
        running=true
        val address=intent?.getStringExtra("adapter")
        try {
            val manager=getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel(CHANNEL,"Запись поездки",NotificationManager.IMPORTANCE_LOW))
            val open=PendingIntent.getActivity(this,0,Intent(this,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            startForeground(217,Notification.Builder(this,CHANNEL)
                .setSmallIcon(R.drawable.mazda_monochrome)
                .setContentTitle("Mazda 3 BL • Запись поездки")
                .setContentText("ELM327 • Откройте приложение после остановки")
                .setOngoing(true).setContentIntent(open).build())
            require(!address.isNullOrBlank())
            lock=getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"Mazda3BL:Trip")
            lock?.acquire(4*3600000L+60000L)
            worker.launch { capture(address) }
        } catch(e:Exception) {
            state.value=TripState(message="Запуск не удался: ${e.javaClass.simpleName}")
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private suspend fun capture(address:String) {
        val start=SystemClock.elapsedRealtime()
        fun clock()=SystemClock.elapsedRealtime()-start
        var engine:TripEngine?=null
        var reason="Поездка завершена"
        try {
            val files=TripFiles(File(noBackupFilesDir,"road/trip_${System.currentTimeMillis()}"))
            File(files.dir,"recording").writeText("open")
            val recorder=TripEngine(files,{clock()},{ state.value=it })
            recorder.pauseMs=getSharedPreferences("road_tools",0).getInt("pause",0).coerceIn(0,400).toLong()
            engine=recorder
            val adapter=checkNotNull(getSystemService(BluetoothManager::class.java).adapter)
            val device=adapter.getRemoteDevice(address)
            var attempts=0
            fun stop():Boolean {
                if(finishing) return true
                reason=when {
                    clock()>14400000 -> "Достигнут лимит 4 часа"
                    recorder.parked && clock()-recorder.lastGood>=45000 -> "После остановки нет данных ЭБУ 45 с"
                    clock()-recorder.lastGood>180000 -> "Нет данных ЭБУ 3 минуты"
                    clock()-(recorder.offSince ?: clock())>=45000 -> "Нулевые обороты на стоянке 45 с"
                    else -> return false
                }
                return true
            }
            while(worker.isActive && !stop()) {
                val previousGood=recorder.lastGood
                try {
                    recorder.status(if(attempts==0) "Подключение к ELM327…" else "Восстановление связи…")
                    val channel=device.createRfcommSocketToServiceRecord(UUID.fromString("00001101-0000-1000-8000-00805F9B34FB"))
                    socket=channel
                    val timeout=worker.launch { delay(15000); runCatching { channel.close() } }
                    try { channel.connect() } finally { timeout.cancel() }
                    Jarvis.event("Поездка","ELM подключён")
                    recorder.connected({ cmd ->
                        val t=clock()
                        exchange(channel,cmd).also { Jarvis.exchange(cmd,it,clock()-t) }
                    },{stop()})
                    break
                } catch(e:CancellationException) { throw e }
                catch(e:Exception) {
                    if(e !is IOException && e !is IllegalStateException) throw e
                    if(files.dir.usableSpace<16000000) { reason="Недостаточно места"; break }
                    Jarvis.event("Обрыв",e.javaClass.simpleName)
                    recorder.event("Разрыв обмена: ${e.javaClass.simpleName}")
                    if(stop()) break
                    closeConnection()
                    attempts=if(recorder.lastGood>previousGood) 1 else attempts+1
                    val waitSec=3 shl (attempts-1).coerceAtMost(2)
                    recorder.status("Связь потеряна • повтор через $waitSec с")
                    repeat(waitSec) { if(!stop()) delay(1000L) }
                } finally { closeConnection() }
            }
        } catch(e:CancellationException) { reason="Запись прервана системой"; throw e }
        catch(e:Exception) { reason="Ошибка записи: ${e.javaClass.simpleName}" }
        finally {
            closeConnection()
            Jarvis.event("Поездка",reason)
            try { engine?.summary(reason) } catch(_:Exception) { reason="Не удалось записать сводку" }
            val n=engine?.count ?: 0
            val result = engine?.let { recorder ->
                state.value=TripState(active=true,message="Подготовка ZIP…",count=n)
                try {
                    val archive=TripArchive.prepare(recorder.storage.dir,cacheDir)
                    File(recorder.storage.dir,"recording").delete()
                    if(n>0) "ZIP готов"+backupTrip(this@TripService,archive) else "ZIP готов • проверьте соединение с ЭБУ"
                } catch (_:Exception) {
                    "Не удалось создать ZIP. Повторите в разделе «Сессии»."
                }
            }.orEmpty()
            state.value=TripState(message="$reason • циклов с данными: $n\n$result",count=n)
            stopSelf()
        }
    }

    private suspend fun exchange(channel:BluetoothSocket, cmd:String):String {
        val input=channel.inputStream
        val output=channel.outputStream
        output.write((cmd+"\r").toByteArray(Charsets.US_ASCII))
        output.flush()
        val until=SystemClock.elapsedRealtime()+if(cmd=="ATZ" || cmd=="0100") 9000L else 3000L
        val buf=ByteArray(1024)
        val reply=StringBuilder()
        while(SystemClock.elapsedRealtime()<until) {
            val n=input.available()
            if(n<=0) {delay(8); continue}
            val size=input.read(buf,0,minOf(n,buf.size))
            if(size<0) throw IOException("EOF")
            reply.append(String(buf,0,size,Charsets.US_ASCII))
            if(reply.contains('>')) return reply.toString().substringBefore('>').trim()
            if(reply.length>32768) break
        }
        throw IOException("ELM timeout")
    }

    private fun closeConnection() {
        try { socket?.close() } catch(_:Exception) {}
        socket=null
    }
    override fun onDestroy() {
        worker.cancel()
        closeConnection()
        lock?.let { if(it.isHeld) it.release() }
        super.onDestroy()
    }
}

