package ru.mazda3bl.diagnostic

import java.io.File
import java.nio.file.Files
import org.junit.Test
import org.junit.Assert.*

class ReplayTest {
    @Test fun archivedFramesAndGaps() {
        val dir=Files.createTempDirectory("replay").toFile()
        try {
            val file=File(dir,"samples.csv")
            file.writeText("unix_ms,elapsed_ms,parameter,value\n0,100,coolant,54\n0,100,maf,3.76\n0,100,rpm,953\n0,100,speed,0\n0,400,rpm,946.5\n0,400,speed,0\n0,6000,rpm,730\n0,6000,speed,NaN\n")
            val frames=replayFrames(dir)
            assertEquals(3,frames.size)
            assertEquals(54.0,frames[1].coolant!!,0.0)
            assertEquals(0,frameIndex(frames,300))
            assertEquals(1,frameIndex(frames,400))
            assertTrue(frames[2].gap)
            assertNull(frames[2].speed)
            assertNull(frames[2].coolant)
            assertNull(frames[2].maf)
            assertEquals(2,frameIndex(frames,9999))
        } finally { dir.deleteRecursively() }
    }

    @Test fun forwardGearRecomputedOnlyAfterStableFrames() {
        val dir=Files.createTempDirectory("motion").toFile()
        try {
            File(dir,"samples.csv").writeText(listOf(100,400,700).joinToString("") { "0,$it,rpm,1680\n0,$it,speed,60\n" })
            val frames=replayFrames(dir)
            assertNull(frames.first().gear)
            assertEquals("≈4",frames.last().gear)
        } finally { dir.deleteRecursively() }
    }

    @Test fun calibrationLimits() {
        assertNull(fuelFactor(40.0,0.0,9.0))
        assertNull(fuelFactor(Double.NaN,450.0,8.0))
        assertNull(fuelFactor(100.0,100.0,8.0))
        assertEquals(1.1,fuelFactor(44.0,500.0,8.0)!!,0.00001)
    }
}
