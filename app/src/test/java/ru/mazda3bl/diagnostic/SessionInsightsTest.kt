package ru.mazda3bl.diagnostic

import java.io.File
import java.nio.file.Files
import org.junit.Test
import org.junit.Assert.*

class SessionInsightsTest {
    private fun sample(r: Int) = mapOf("speed" to 0.0, "rpm" to r.toDouble(), "ecuVoltage" to 12.2)

    @Test fun startNeedsConfirmation() {
        val window=StartWindow()
        window.sample(0,sample(0))
        window.sample(300,sample(180))
        window.sample(600,sample(1200))
        assertEquals(0,window.captured)
        window.sample(900,sample(1050))
        assertEquals(1,window.captured)
        window.sample(1000,sample(0))
        window.sample(5000,sample(950))
        window.sample(5300,sample(950))
        assertEquals(1,window.captured)
    }

    @Test fun adapterAndEcuRemainSeparate() {
        val window=StartWindow()
        window.sample(0,sample(0)+("adapterVoltage" to 12.4))
        window.sample(300,sample(180)+("adapterVoltage" to 10.1))
        window.sample(600,sample(1200))
        window.sample(900,sample(1050))
        val report=window.latest.orEmpty().replace(',','.')
        assertTrue(report.contains("10.10 В"))
        assertTrue(report.contains("12.20 В"))
        assertTrue(report.contains("12.40 В"))
    }

    @Test fun noSyntheticRestart() {
        val r=TripReview()
        r.accept(0,sample(0))
        r.disconnect()
        r.accept(100,sample(800))
        r.accept(200,sample(800))
        assertEquals(0,r.insights.start.captured)
    }

    @Test fun pcmMustMatch() {
        assertTrue(pcmProbe("1E1C","7E805621E1C03E8").contains("03E8"))
        assertFalse(pcmProbe("1E1C","7E905621E1C03E8").contains("03E8"))
        assertTrue(pcmProbe("1E12","7E8037F2231").contains("NRC 31"))
        assertTrue(pcmProbe("1E12","7E805621E120001").contains("длина"))
        assertTrue(pcmProbe("1E12","7E804621E1301").contains("не совпадает"))
    }

    @Test fun preservesPeaks() {
        val series=(0..12000).map { it.toLong() to if (it==5931) 99.0 else 0.0 }
        val points=thinPlot(series)
        assertTrue(points.size<=2000)
        assertTrue(points.contains(5931L to 99.0))
    }

    @Test fun bookValidation() {
        val row="2020-04-04\tМасло\t81000 км\tСледующее ТО при 90000 км\t1234.0 ₽"
        assertEquals(listOf(row),bookRows(BOOK_HEADER+"\n"+row+"\n"))
        assertTrue(runCatching { bookRows(BOOK_HEADER+"\n"+row+"\ninvalid") }.isFailure)
        assertEquals(0,newBookRows(listOf(row),listOf(row,row)).size)
        assertEquals(1,newBookRows(emptyList(),listOf(row,row)).size)
    }

    @Test fun eventBoundaries() {
        val dir=Files.createTempDirectory("events").toFile()
        try {
            File(dir,"samples.csv").writeText("0,9999,rpm,800\n0,10000,rpm,810\n0,70000,mil,1\n0,72000,mil,1\n0,100000,rpm,820\n0,100001,rpm,830\n")
            val stream=java.io.ByteArrayOutputStream()
            assertEquals(1,eventCsv(dir,stream))
            val text=stream.toString("UTF-8")
            assertFalse(text.contains("9999,"))
            assertTrue(text.contains("10000,rpm,810"))
            assertTrue(text.contains("100000,rpm,820"))
            assertFalse(text.contains("100001,"))
        } finally { dir.deleteRecursively() }
    }
}
