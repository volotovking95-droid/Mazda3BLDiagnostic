package ru.mazda3bl.diagnostic

import java.io.File
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

internal class TripFiles(val dir: File) {
    private val trace = File(dir,"elm.tsv")
    private val samples = File(dir,"samples.csv")
    private val report = File(dir,"report.txt")
    init {
        check(dir.mkdirs()) { "Не создан каталог записи" }
        trace.writeText("unix_ms\telapsed_ms\tcommand\tlatency_ms\tresponse\n")
        samples.writeText("unix_ms,elapsed_ms,parameter,value\n")
        report.writeText("Mazda 3 BL • 2010 • Z6 • FN4A-EL • 205/55 R16 • ${BuildConfig.VERSION_NAME} (код ${BuildConfig.VERSION_CODE})\nВремя UTC Unix в мс. elapsed_ms — от начала записи.\nВ CSV только новые измерения. motionGear — расчёт по оборотам и скорости при движении вперёд, gearRatio — PID A4, gearEstimate — оценка по отношению, -1 означает задний ход.\nОценка расхода по MAF отделена от прямого PID 5E. Пропуски не заполняются.\nНазначения CAN-адресов предварительные. Отсутствие кодов в ответе не подтверждает исправность.\n")
    }
    fun event(t: Long, text: String) = report.appendText("[+$t мс] $text\n")
    fun command(t: Long, cmd: String, ms: Long, response: String) {
        val safe = response.replace("\r\n","\n").replace('\r','\n').replace("\n"," | ").replace('\t',' ')
        trace.appendText("${System.currentTimeMillis()}\t$t\t$cmd\t$ms\t$safe\n")
    }
    fun sample(t: Long, data: Map<String,Double>) {
        val now = System.currentTimeMillis()
        val rows = data.filterValues { it.isFinite() }.entries.joinToString("") { (key,value) -> "$now,$t,$key,$value\n" }
        if (rows.isNotEmpty()) samples.appendText(rows)
    }
    companion object {
        fun list(root: File) = root.listFiles()?.filter { it.isDirectory && it.name.startsWith("trip_") && File(it,"report.txt").isFile }
            ?.sortedByDescending { it.name } ?: emptyList()
        fun zip(dir: File, out: OutputStream) {
            ZipOutputStream(out.buffered()).use { zip ->
                for(name in listOf("report.txt","samples.csv","elm.tsv")) {
                    val file = File(dir,name)
                    zip.putNextEntry(ZipEntry(name))
                    file.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
        }
    }
}

internal val tripPids = linkedMapOf(
    "0C" to "rpm","0D" to "speed","05" to "coolant","01" to "monitor","03" to "fuelLoop",
    "04" to "load","06" to "stft","07" to "ltft","0A" to "fuelPressure","0B" to "map",
    "0E" to "timing","0F" to "iat","10" to "maf","11" to "throttle","14" to "o2B1S1",
    "15" to "o2B1S2","1F" to "engineRuntime","21" to "milDistance","2E" to "evapPurge",
    "2F" to "fuelLevel","30" to "warmUps","31" to "distanceSinceClear","33" to "barometricPressure",
    "3C" to "catalystB1S1","42" to "ecuVoltage","46" to "ambientTemp","49" to "acceleratorD",
    "5C" to "oilTemp","5E" to "fuelRate","A4" to "gearRatio","A6" to "odometer"
)

internal fun tripDecode(pid: String, b: List<Int>): Map<String,Double> {
    val key = tripPids[pid] ?: return emptyMap()
    if (b.isEmpty() || b.any { it !in 0..255 }) return emptyMap()
    val a = b[0]
    val word = if (b.size>=2) a*256+b[1] else null
    val value: Double = when (pid) {
        "01" -> return if (b.size<4) emptyMap() else mapOf("mil" to (a shr 7).toDouble(),"confirmedCount" to (a and 127).toDouble())
        "0C" -> word?.div(4.0)
        "05","0F","46","5C" -> a-40.0
        "04","11","2E","2F","49" -> a*100.0/255
        "06","07" -> (a-128)*100.0/128
        "0A" -> a*3.0
        "0E" -> a/2.0-64
        "10" -> word?.div(100.0)
        "14","15" -> a/200.0
        "1F","21","31" -> word?.toDouble()
        "3C" -> word?.let { it/10.0-40 }
        "42" -> word?.div(1000.0)
        "5E" -> word?.times(0.05)
        "A4" -> {
            if (b.size<4) return emptyMap()
            val out=mutableMapOf("gearFlags" to a.toDouble())
            if (a and 1 != 0) out["gearStatusRaw"]=b[1].toDouble()
            if (a and 2 != 0) out[key]=(b[2]*256+b[3])/1000.0
            return out
        }
        "A6" -> if (b.size>=4) b.take(4).fold(0L){ acc,x -> acc*256+x }/10.0 else null
        else -> a.toDouble()
    } ?: return emptyMap()
    return mapOf(key to value)
}

internal class TripSchedule(supported: Set<Int>) {
    private val advertised=0xA4 in supported
    private val active = tripPids.keys.filter { supported.isEmpty() || it.toInt(16) in supported }
    private val fast = listOf("10","5E","11","04","0B","06","07","49","03","05").filter { it in active || it=="05" }
    private val slow = active.filter { it !in fast && it !in listOf("0C","0D","A4") }
    private var i = 0
    private var j = 0
    fun cycle(index: Int): List<String> = buildList {
        add("0C"); add("0D")
        add(fast[i++ % fast.size])
        if (index%2==0 && slow.isNotEmpty()) add(slow[j++ % slow.size])
        if (advertised && index%4==0) add("A4")
        if (index%4==1 && "5E" !in active && "10" in active && "10" !in this) add("10")
    }
}

