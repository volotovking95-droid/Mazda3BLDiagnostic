package ru.mazda3bl.diagnostic

import org.junit.Assert.*
import org.junit.Test

class Road18Test {
    @Test fun stationaryNeedsContinuousEvidence() {
        val w=StopWindow()
        for(i in 0..7) assertFalse(w.update(i*1000L,0.0,750.0))
        assertTrue(w.update(8000,0.0,750.0))
        assertFalse(w.update(8200,null,750.0))
        assertFalse(w.update(8500,0.0,750.0))
        assertFalse(w.update(18000,0.0,750.0))
        assertFalse(w.update(18500,2.0,750.0))
    }
    @Test fun slipOnlyRetainedAfterConfirmation() {
        val g=MotionGear()
        val r=MazdaBL.shaftRpm(60.0,0.725)
        repeat(3) { assertNull(g.update(r*1.20,60.0,it*300L)) }
        repeat(3) { g.update(r,60.0,1000L+it*300) }
        assertEquals("≈4",g.update(r*1.20,60.0,1900))
        assertNull(g.update(r*1.25,60.0,2200))
        assertNull(g.update(r,0.0,2500))
    }
}
