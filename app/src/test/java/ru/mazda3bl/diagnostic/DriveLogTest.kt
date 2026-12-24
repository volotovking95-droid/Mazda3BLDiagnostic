package ru.mazda3bl.diagnostic
import org.junit.Assert.*
import org.junit.Test

class DriveLogTest {
    @Test fun tripAndRange() {
        var log = DriveLog()
        for (i in 0..120) log=log.sample(i*1000L,60.0,1500.0,6.0,null)
        assertEquals(2.0,log.km,0.00001)
        assertEquals(10.0,log.average!!,0.00001)
        assertTrue(log.range(50.0,50)!! in 249..250)
        assertNull(log.range(null,50))
        assertTrue(log.history.size<=61)
        assertEquals(log.km,log.sample(150000L,60.0,1500.0,6.0,null).km,0.0)
    }
    @Test fun idleAndLoss() {
        val a=DriveLog().sample(0,0.0,800.0,null,3.0).sample(1000,0.0,800.0,null,3.0)
        assertNull(a.average)
        assertTrue(a.estimated && a.liters>0)
        assertNull(a.sample(2000,null,0.0,null,null).previous)
        assertEquals(0.0,a.sample(2000,60.0,1200.0,null,null).km,0.0)
    }
    @Test fun moduleFrames() {
        assertEquals("DTC: 3",moduleCount("768 06 59 01 FF 01 00 03",0x760))
        assertEquals("DTC: 0",moduleCount("73F065901FF01000000",0x737))
        assertEquals("Ответ NRC 11",moduleCount("72E037F1911",0x726))
        for (raw in listOf("768065901FF01","769065901FF010001","NO DATA","76806590100010001"))
            assertFalse(moduleCount(raw,0x760).startsWith("DTC:"))
    }
    @Test fun wideClearance() {
        for(i in 148..450) {
            val l=ClusterLayout(i.toFloat(),100f)
            assertTrue(l.wide && l.tempX>l.miniR*1.1f)
            assertTrue(l.left-l.tempX>(l.mainR+l.miniR)*1.1f)
        }
    }
}
