package ru.mazda3bl.diagnostic
import org.junit.Assert.*
import org.junit.Test

class MazdaBLTest {
    @Test fun previousSettings() {
        for (s in listOf(null,"","0","201","abc")) assertEquals(55,MazdaBL.capacity(s))
        assertEquals(52,MazdaBL.capacity("52"))
    }
    @Test fun tankLevel() {
        assertEquals(37.4,MazdaBL.remaining(68.0,55)!!,0.00001)
        assertNull(MazdaBL.remaining(null,55))
        assertNull(MazdaBL.remaining(101.0,55))
        val log = DriveLog(km=100.0,liters=8.0)
        assertEquals(467,log.range(68.0,55))
        assertEquals(0,log.range(0.0,55))
        assertNull(DriveLog(km=0.9,liters=0.08).range(68.0,55))
        assertNull(log.range(Double.NaN,55))
    }
    @Test fun wheelsAndTransmission() {
        assertEquals("205/55 R16",MazdaBL.tire)
        assertEquals(631.9,MazdaBL.diameterMm,0.001)
        assertEquals(1.98517,MazdaBL.circumference,0.00001)
        assertEquals(2687.93,MazdaBL.shaftRpm(100.0,MazdaBL.forward[3]),0.02)
        assertEquals(2687.93,demoMotion("D",100.0,"D4",false).rpm,0.02)
    }
    @Test fun fuelSourcePriority() {
        assertNull(MazdaBL.mafRate(Double.NaN))
        val log = DriveLog().sample(0,85.0,2000.0,5.0,50.0)
        assertEquals(5.0,log.previous!!.rate!!,0.00001)
        assertFalse(log.estimated)
    }
}