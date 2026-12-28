package ru.mazda3bl.diagnostic
import org.junit.Test
import org.junit.Assert.*
class Review30Test {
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
