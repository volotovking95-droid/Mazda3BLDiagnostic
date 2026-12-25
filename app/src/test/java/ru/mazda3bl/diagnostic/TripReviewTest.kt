package ru.mazda3bl.diagnostic

import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files
import java.io.File

class TripReviewTest {
    @Test fun replaySpeedWithoutFuel() {
        val review = TripReview()
        val ms = listOf(0,436,765,1207,1650,2081,2391,2812,3222,3661,3968)
        val speeds = listOf(0,1,2,2,3,3,3,3,4,4,5)
        for(i in ms.indices) review.accept(ms[i].toLong(),mapOf("speed" to speeds[i].toDouble()))
        assertEquals(0.0029893055555555554,review.distance,1e-10)
        assertEquals(3968L,review.speedMs)
    }

    @Test fun gapsAndReconnections() {
        val r = TripReview()
        val v = mapOf("speed" to 36.0,"rpm" to 1200.0)
        r.accept(0,v)
        r.accept(1000,v)
        r.accept(4000,v)
        r.disconnect()
        r.accept(4200,v)
        assertEquals(0.01,r.distance,1e-8)
        assertEquals(3000L,r.skippedMs)
        assertEquals(1000L,r.runningMs)
    }

    @Test fun readOldCsv() {
        val dir = Files.createTempDirectory("review").toFile()
        try {
            File(dir,"samples.csv").writeText("unix_ms,elapsed_ms,parameter,value\n0,0,rpm,750\n0,0,speed,0\n0,1,speed,NaN\n0,1000,rpm,760\n0,1000,speed,0\n")
            assertEquals(1000L,TripReview.read(dir).idleMs)
        } finally { dir.deleteRecursively() }
    }

    @Test fun requireStoppedEngineAndNoConflictingReplies() {
        assertTrue(stationaryReplies("41 0D 00","41 0C 00 00"))
        assertFalse(stationaryReplies("410D00","410C1000"))
        assertFalse(stationaryReplies("410D01","410C0000"))
        assertFalse(stationaryReplies("NO DATA","410C0000"))
        assertFalse(stationaryReplies("410D00\n410D01","410C0000"))
    }

    @Test fun retryAfterCooldown() {
        val policy = OptionalPidRetry()
        repeat(5) { policy.observe("0D",false,0L); policy.observe("0C",false,0L) }
        assertTrue(policy.allowed("0D",10))
        assertTrue(policy.allowed("0C",10))
        repeat(3) { policy.observe("42",false,0L) }
        assertFalse(policy.allowed("42",59999))
        assertTrue(policy.allowed("42",60000))
        policy.observe("42",true,60000)
        assertFalse(policy.observe("42",false,60001))
    }
}
