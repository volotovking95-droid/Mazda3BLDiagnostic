package ru.mazda3bl.diagnostic

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.zip.ZipInputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TripCaptureTest {
    @get:Rule val folder=TemporaryFolder()

    @Test fun decodedValues() {
        assertEquals(2000.0,tripDecode("0C",listOf(31,64))["rpm"]!!,0.01)
        assertEquals(13.8,tripDecode("42",listOf(53,232))["ecuVoltage"]!!,0.01)
        assertEquals(90.0,tripDecode("05",listOf(130))["coolant"]!!,0.01)
        assertTrue(tripDecode("0C",listOf(31)).isEmpty())
        assertTrue(tripDecode("A4",listOf(0,0,1,1))["gearRatio"]==null)
        assertEquals(1.0,tripDecode("A4",listOf(3,3,3,232))["gearRatio"]!!,0.001)
        assertEquals(2.0,tripDecode("01",listOf(130,0,0,0))["confirmedCount"]!!,0.01)
    }
    @Test fun schedule() {
        val schedule=TripSchedule(setOf(0x10,0x0C,0x0D,0x05,0x2F,0x03,0xA4))
        val cycles=(0..60).map { schedule.cycle(it) }
        assertTrue(cycles.all { "0C" in it && "0D" in it && "5E" !in it && it.distinct()==it })
        assertTrue(cycles.any { "2F" in it } && cycles.any { "A4" in it })
    }
    @Test fun captureAndRecovery() = runBlocking {
        var t=0L
        val trace=mutableListOf<String>()
        val dir=File(folder.root,"trip_123")
        val store=TripFiles(dir)
        val states=mutableListOf<TripState>()
        val engine=TripEngine(store,{t},{states.add(it)})
        var moving=false
        suspend fun reply(cmd:String):String {
            trace+=cmd
            t+=50
            return when(cmd) {
                "ATDPN" -> "A6"
                "ATDP" -> "ISO CAN"
                "ATRV" -> "14.1V"
                "0100" -> "410008180000"
                "010D" -> if(moving) "410D28" else "410D00"
                "010C" -> "410C1F40"
                "0105" -> "410582"
                "03" -> "4300"
                else -> if(cmd.startsWith("AT")) "OK" else "NO DATA"
            }
        }
        try {
            engine.connected({cmd ->
                if(engine.count==3) throw IOException("drop")
                reply(cmd)
            },{false})
            fail("Expected a disconnect")
        } catch (_:IOException) {}
        assertEquals(3,engine.count)
        assertTrue(states.any { it.ready })
        assertTrue("1901FF" in trace)
        moving=true
        val pos=trace.size
        t+=7000
        engine.connected({ reply(it) },{engine.count>=9})
        assertFalse(trace.drop(pos).any { it.startsWith("19") || it=="03" })
        assertFalse(trace.any { it=="04" || it.startsWith("2E") || it.startsWith("14") })
        engine.summary("done")
        File(dir,"private.txt").writeText("ignored")
        val bytes=ByteArrayOutputStream()
        TripFiles.zip(TripFiles.list(folder.root).single(),bytes)
        val files=mutableMapOf<String,String>()
        ZipInputStream(bytes.toByteArray().inputStream()).use { z ->
            while(true) {
                val entry=z.nextEntry ?: break
                files[entry.name]=z.readBytes().toString(Charsets.UTF_8)
            }
        }
        assertEquals(setOf("elm.tsv","samples.csv","report.txt"),files.keys)
        assertTrue(files.getValue("elm.tsv").contains("IO_ERROR"))
        assertTrue(files.getValue("samples.csv").contains("speed,40.0"))
        assertTrue(files.getValue("report.txt").contains("done"))
    }
    @Test fun interruptedTripCanExport() {
        val dir=File(folder.root,"trip_124")
        val recorder=TripFiles(dir)
        repeat(1602){ recorder.command(it.toLong(),"010D",8,"41 0D 00") }
        val out=ByteArrayOutputStream()
        TripFiles.zip(dir,out)
        assertEquals(1603,File(dir,"elm.tsv").readLines().size)
        assertTrue(out.size()>0)
    }
}
