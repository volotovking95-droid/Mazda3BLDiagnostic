package ru.mazda3bl.diagnostic

import org.junit.Assert.*
import org.junit.Test
import kotlinx.coroutines.runBlocking

class Analysis19Test {
    @Test fun warmOnly() {
        val a=TripReview()
        val v=mapOf("coolant" to 85.0,"ltft" to 20.0,"speed" to 0.0,"rpm" to 750.0,"fuelLoop" to 2.0)
        repeat(5) { a.accept(it*500L,v+("fuelLoop" to 1.0)) }
        assertFalse(a.report().contains("за ориентиром"))
        repeat(5) { a.accept(3000+it*500L,v) }
        assertTrue(a.report().contains("за ориентиром"))
        assertTrue(a.analysis.compare(a.analysis).contains("п. п."))
    }
    @Test fun freshRatioOnly() {
        val a=TripReview()
        val v=mapOf("speed" to 60.0,"rpm" to 1750.0,"gearEstimate" to 4.0)
        a.accept(0,v)
        a.disconnect()
        a.accept(100,v)
        a.accept(3000,v)
        assertFalse(a.report().contains("пик расхождения"))
        a.accept(3400,v)
        assertTrue(a.report().contains("пик расхождения"))
    }
    @Test fun coldStart() {
        val a=TripReview()
        listOf(0.0,200.0,950.0,1000.0).forEachIndexed { i,r ->
            a.accept(i*500L,mapOf("speed" to 0.0,"rpm" to r,"coolant" to -18.0))
        }
        assertTrue(a.report().contains("морозный запуск"))
    }
    @Test fun retryOnce() = runBlocking {
        var n=0
        assertEquals("DTC: 0",readModuleDetails(0x760) { if(++n==1) "NO DATA" else "768065901FF000000" })
        assertEquals(2,n)
    }
}
