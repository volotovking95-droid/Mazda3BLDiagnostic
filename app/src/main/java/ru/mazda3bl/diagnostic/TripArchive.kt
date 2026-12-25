package ru.mazda3bl.diagnostic

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.zip.ZipFile
import java.util.zip.CRC32

internal object TripArchive {
    private val sources = setOf("report.txt", "samples.csv", "elm.tsv")

    // Only the three diagnostics streams may leave private storage.
    @Synchronized fun prepare(dir: File, cache: File): File {
        require(dir.name.matches(Regex("trip_[0-9]+")))
        val inputs = sources.map { File(dir,it) }
        check(inputs.all { it.isFile }) { "Неполная запись поездки" }
        val root = File(cache,"trip_exports")
        check(root.isDirectory || root.mkdirs()) { "Нет доступа к кэшу" }
        val output = File(root,"Mazda-${dir.name}.zip")
        if (output.isFile && inputs.all { it.lastModified() <= output.lastModified() } && matches(output,dir)) return output
        val tmp = File.createTempFile("assembling-", ".part",root)
        try {
            TripFiles.zip(dir,tmp.outputStream())
            check(matches(tmp,dir)) { "Ошибка проверки архива" }
            Files.move(tmp.toPath(),output.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
            return output
        } finally { tmp.delete() }
    }

    private fun matches(zip:File, dir:File):Boolean = runCatching {
        ZipFile(zip).use { z ->
            if(z.size()!=sources.size) return@use false
            val buf=ByteArray(32768)
            sources.all { name ->
                val entry=z.getEntry(name) ?: return@all false
                val source=File(dir,name)
                if (entry.size!=source.length()) return@all false
                val crc=CRC32()
                z.getInputStream(entry).use { input ->
                    while(true) {
                        val count=input.read(buf)
                        if(count<0) break
                        crc.update(buf,0,count)
                    }
                }
                if (crc.value!=entry.crc) return@all false
                crc.reset()
                source.inputStream().use { input ->
                    while(true) {
                        val count=input.read(buf)
                        if(count<0) break
                        crc.update(buf,0,count)
                    }
                }
                crc.value==entry.crc
            }
        }
    }.getOrDefault(false)

    fun overview(dir: File): String {
        val groups=linkedMapOf("coolant" to "ОЖ, °C","ecuVoltage" to "ЭБУ, В","stft" to "STFT, %","ltft" to "LTFT, %","cycleMs" to "Опрос, мс")
        val stats=groups.mapValues { java.util.DoubleSummaryStatistics() }
        var usable=0
        var maxSpeed:Double?=null
        var minVoltage:Double?=null
        var peakTemp:Double?=null
        var gearSamples=0
        File(dir,"samples.csv").useLines { rows ->
            rows.drop(1).forEach { line ->
                val f=line.split(',',limit=4)
                if(f.size!=4) return@forEach
                val value=f[3].toDoubleOrNull()?.takeIf { it.isFinite() } ?: return@forEach
                stats[f[2]]?.accept(value)
                when(f[2]) {
                    "rpm" -> usable++
                    "speed" -> { usable++; maxSpeed=maxOf(maxSpeed ?: value,value) }
                    "ecuVoltage" -> minVoltage=minOf(minVoltage ?: value,value)
                    "coolant" -> peakTemp=maxOf(peakTemp ?: value,value)
                    "gearRatio" -> gearSamples++
                }
            }
        }
        if(usable==0) return "Нет измерений скорости и оборотов. Журнал поможет проверить соединение."
        val ranges=groups.mapNotNull { (k,title) ->
            val s=stats.getValue(k)
            if(s.count<2) null else "$title • %.2f / %.2f / %.2f".format(s.min,s.average,s.max)
        }
        val alerts=listOf("stft","ltft").mapNotNull { k ->
            val s=stats.getValue(k)
            if(s.count>=10 && kotlin.math.abs(s.average)>=10) "Проверить ${k.uppercase()}: среднее по всем режимам за пределами ±10% (ориентир, не заводской допуск)" else null
        }
        return listOfNotNull("Измерений скорости и оборотов: $usable",
            maxSpeed?.let { "Макс. скорость: ${it.toInt()} км/ч" },
            peakTemp?.let { "Макс. температура ОЖ: ${it.toInt()} °C" },
            minVoltage?.let { "Мин. напряжение ЭБУ: %.2f В".format(it) },
            "Ответов с передаточным числом A4: $gearSamples", if(ranges.isEmpty()) null else "Мин. / среднее / макс.", *ranges.toTypedArray(), *alerts.toTypedArray()).joinToString("\n")
    }
}

