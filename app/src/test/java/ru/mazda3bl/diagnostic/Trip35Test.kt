package ru.mazda3bl.diagnostic
import org.junit.Test
import org.junit.Assert.*
class Trip35Test {
    @Test fun delayedRpm() {
        val w=StartWindow()
        listOf(12.089,10.319,10.11,10.432,14.403,14.24).forEachIndexed { i,u ->
            w.sample(i*250L,mapOf("speed" to 0.0,"rpm" to (if(i<4)0.0 else 1200.0),"ecuVoltage" to u))
        }
        val s=w.latest.orEmpty().replace(',','.')
        for(v in listOf("12.09","10.11","1.98"))assertTrue(s,s.contains(v))
    }
    @Test fun rawOnly(){
        assertEquals("03B0",raw35("1E1C","62 1E 1C 03 B0"))
        assertEquals("01",raw35("1E12","621E1201"))
        assertNull(raw35("1E12","7F2231"))
        assertNull(raw35("1E12","621E120102"))
        assertNull(raw35("1E12","621E1C01"))
    }
}