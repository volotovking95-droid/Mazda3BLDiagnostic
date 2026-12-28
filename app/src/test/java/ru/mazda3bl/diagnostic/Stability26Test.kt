package ru.mazda3bl.diagnostic

import java.io.*
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class Stability26Test {
    @Test fun fourHoursAndReconnect(){
        val r=TripReview()
        val frame=mapOf("speed" to 60.0,"rpm" to 2000.0,"fuelRate" to 6.0)
        for(i in 0..144000) r.accept(i*100L,frame)
        r.disconnect()
        r.accept(14400100L,frame)
        assertEquals(240.0,r.distance,1e-6)
        assertEquals(24.0,requireNotNull(r.liters23),1e-6)
        assertEquals(14400000L,r.runningMs)
        assertNull(MotionGear().update(null,60.0,0L))
        assertNull(MotionGear().update(800.0,0.0,100L))
    }

    @Test fun serialFrames() {
        runBlocking {
            var t=0L
            val slow=object:ByteArrayInputStream("41 0D 28\r>".toByteArray()){
                override fun available()=minOf(1,super.available())
            }
            assertEquals("41 0D 28",readElmFrame(slow,100){t++})
            for(data in listOf("","41 0D","a".repeat(32769)+">")){
                try {
                    readElmFrame(data.byteInputStream(),50){t+=if(data.length>100)1L else 10L; t}
                    fail("Invalid frame")
                } catch(_:IOException){}
            }
            assertEquals("NO DATA",readElmFrame("NO DATA>".byteInputStream(),100){t++})
        }
    }

    @Test fun truncatedCsvRoundTrip(){
        val root=Files.createTempDirectory("recovery").toFile()
        try {
            val dir=File(root,"trip_1700000000000").apply { mkdir() }
            File(dir,"recording").createNewFile()
            File(dir,"report.txt").writeText("Mazda 3 BL\n")
            File(dir,"elm.tsv").writeText("unix_ms\telapsed_ms\tcommand\tlatency_ms\tresponse\n")
            val csv=File(dir,"samples.csv")
            val good="unix_ms,elapsed_ms,parameter,value\n1700000000000,0,rpm,800\n"
            csv.writeText(good+"bad\n17000")
            assertTrue(runCatching { TripRestore.recover(dir,root) }.isFailure)
            assertEquals(good+"bad\n17000",csv.readText())
            csv.writeText(good+"170000")
            val zip=TripRestore.recover(dir,root)
            assertEquals(good+"170000",File(dir,"samples.csv.bak").readText())
            val result=zip.inputStream().use { TripRestore.restore(File(root,"restored"),it) }
            assertEquals(good,File(result.dir,"samples.csv").readText())
        } finally { root.deleteRecursively() }
    }
}