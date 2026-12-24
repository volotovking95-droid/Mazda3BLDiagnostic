package ru.mazda3bl.diagnostic

import java.io.File
import java.util.zip.ZipFile
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TripArchiveTest {
    @get:Rule val folder=TemporaryFolder()
    @Test fun roundTripAndCacheRecovery() {
        val dir=File(folder.root,"trip_99")
        val store=TripFiles(dir)
        store.sample(50,mapOf("speed" to 54.0,"rpm" to 1700.0,"coolant" to 84.0,"gearRatio" to 1.0))
        store.command(50,"010D",43,"410D36")
        File(dir,"extra.txt").writeText("private")
        val cache=folder.newFolder("cache")
        val archive=TripArchive.prepare(dir,cache)
        assertTrue(TripArchive.overview(dir).contains("54 км/ч"))
        assertTrue(TripArchive.overview(dir).contains("84 °C"))
        archive.writeText("interrupted")
        ZipFile(TripArchive.prepare(dir,cache)).use { zip ->
            assertEquals(3,zip.size())
            assertNull(zip.getEntry("extra.txt"))
            for (name in listOf("report.txt","samples.csv","elm.tsv")) {
                assertArrayEquals(File(dir,name).readBytes(), zip.getInputStream(zip.getEntry(name)).use { it.readBytes() })
            }
        }
        archive.delete()
        assertTrue(TripArchive.prepare(dir,cache).length()>0)
        store.event(500,"end")
        ZipFile(TripArchive.prepare(dir,cache)).use { z ->
            assertTrue(z.getInputStream(z.getEntry("report.txt")).bufferedReader().use { it.readText().contains("end") })
        }
    }
    @Test fun missingData() {
        val dir=File(folder.root,"trip_100")
        val data=TripFiles(dir)
        assertTrue(TripArchive.overview(dir).startsWith("Нет измерений"))
        data.sample(100,mapOf("rpm" to 810.0))
        assertFalse(TripArchive.overview(dir).contains("км/ч"))
        File(dir,"elm.tsv").delete()
        assertTrue(runCatching { TripArchive.prepare(dir,folder.root) }.isFailure)
        assertTrue(runCatching { TripArchive.prepare(folder.root,folder.root) }.isFailure)
    }
}
