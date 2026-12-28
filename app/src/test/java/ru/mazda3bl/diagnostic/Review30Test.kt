package ru.mazda3bl.diagnostic
import org.junit.Test
import org.junit.Assert.*
class Review30Test {
    @Test fun can31(){
        assertEquals("0342",answer31("7E805621E1C0342","7E8","621E1C",4))
        assertNull(answer31("7E905621E1C0342","7E8","621E1C",4))
        assertNull(answer31("NO DATA","7E9","4100",8))
        assertEquals("01",answer31("7E8 04 62 1E 12 01","7E8","621E12",2))
    }
    @Test fun retryPcm31(){
        val replies=mapOf("ATSH7E1" to "OK","ATSH7E0" to "OK","221E1C" to "7E805621E1C0342","221E12" to "7E804621E1201")
        val response=kotlinx.coroutines.runBlocking{retry31{replies[it] ?: "NO DATA"}}
        assertTrue(response.contains("1E1C=0342") && response.contains("1E12=01"))
    }
    @Test fun idleAndVoltage(){
        val review=Review30()
        val frame=mapOf("speed" to 0.0,"rpm" to 700.0,"estimatedLph" to 1.0,"ecuVoltage" to 12.3)
        review.observe(0,frame)
        review.resetPair()
        review.observe(900,frame)
        assertFalse(review.report().contains("л/ч"))
        review.observe(1700,frame)
        assertTrue(review.report().contains("л/ч"))
        assertTrue(review.report().contains("3 из 3"))
        assertTrue(advice30("U0164-00 NRC 11").contains("SRS"))
    }
}
