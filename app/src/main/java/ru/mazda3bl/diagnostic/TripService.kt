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
            val root31=draft31(this@TripService)
            check(root31.isDirectory || root31.mkdirs())
            val files=TripFiles(File(draft31(this@TripService),"trip_${System.currentTimeMillis()}"))
            File(files.dir,"recording").writeText("open")
            val recorder=TripEngine(files,{clock()},{ state.value=it })
            recorder.pauseMs=getSharedPreferences("road_tools",0).getInt("pause",0).coerceIn(0,400).toLong()
            engine=recorder
            runCatching {
                filesDir.walkTopDown().maxDepth(5).onEnter{it!=root31}
                    .filter{it.name=="report.txt" && it.parentFile?.name?.startsWith("trip_")==true}
                    .sortedByDescending{it.parentFile?.name}.take(20).toList().asReversed()
                    .forEach{file->file.useLines{lines->recorder.journey32.restore(lines)}}
            }
            val adapter=checkNotNull(getSystemService(BluetoothManager::class.java).adapter)
            val device=adapter.getRemoteDevice(address)
            var attempts=0
            fun stop():Boolean {
                if(finishing) return true
                reason=when {
                    clock()>14400000 -> "Достигнут лимит 4 часа"
                    recorder.parked && clock()-recorder.lastGood>=120000 -> "После остановки нет данных ЭБУ 120 с"
                    clock()-recorder.lastGood>180000 -> "Нет данных ЭБУ 3 минуты"
                    clock()-(recorder.offSince ?: clock())>=120000 -> "Нулевые обороты на стоянке 120 с"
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
                    recorder.connected({ cmd ->
                        exchange(channel,cmd)
                    },{stop()})
                    break
                } catch(e:CancellationException) { throw e }
                catch(e:Exception) {
                    if(e !is IOException && e !is IllegalStateException) throw e
                    if(files.dir.usableSpace<16000000) { reason="Недостаточно места"; break }
                    recorder.broken25()
                    recorder.event("Разрыв обмена: ${e.javaClass.simpleName}")
                    if(stop()) break
                    closeConnection()
                    attempts=if(recorder.lastGood>previousGood) 1 else attempts+1
                    val waitSec=reconnectDelay38(attempts)
                    recorder.status("Связь потеряна • повтор через $waitSec с")
                    repeat(waitSec*5) { if(!stop()) delay(200L) }
                } finally { closeConnection() }
            }
        } catch(e:CancellationException) { reason="Запись прервана системой"; throw e }
        catch(e:Exception) { reason="Ошибка записи: ${e.javaClass.simpleName}" }
        finally {
            closeConnection()
            try { engine?.summary(reason) } catch(_:Exception) { reason="Не удалось записать сводку" }
            val n=engine?.count ?: 0
            val dir=engine?.storage?.dir
            if(dir!=null && dir.isDirectory){
                if(n>0)runCatching{File(dir.parentFile,dir.name+".widget").writeText(engine!!.widget25())}
                File(dir,"recording").delete()
                runCatching{notify31(this@TripService)}
            }
            state.value=TripState(message="$reason • циклов с данными: $n",count=n)
            stopSelf()
        }
    }

    private suspend fun exchange(channel:BluetoothSocket, cmd:String):String {
        return guardExchange38(11000L, { channel.close() }) {
            val input=channel.inputStream
            val output=channel.outputStream
            output.write((cmd+"\r").toByteArray(Charsets.US_ASCII))
            output.flush()
            readElmFrame(input,if(cmd=="ATZ" || cmd=="0100") 9000L else 3000L){SystemClock.elapsedRealtime()}
        }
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

