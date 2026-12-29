package ru.mazda3bl.diagnostic

import org.junit.Test
import org.junit.Assert.*

class Road40Test {
    @Test fun replay(){
        val a=Road40()
        val row=mapOf("speed" to 60.0,"rpm" to 1600.0,"motionGear" to 4.0,"estimatedLph" to 6.0)
        assertNull(a.sample(0,row))
        assertNotNull(a.sample(1000,row+("ecuVoltage" to 12.6)))
        a.capture(0,1200,4)
        a.capture(0,2100,3)
        a.capture(1,2200,362)
        a.capture(1,2300,1053)
        a.reset()
        a.capture(0,1300,3)
        a.sample(2400,row)
        assertTrue(a.report().contains("1/1"))
        assertTrue(a.report().contains("362…1053"))
        assertTrue(a.report().contains("• 1 с"))
    }
    @Test fun climate(){
        val e=Evidence36()
        e.module("IC","U0164-00 [0A]")
        assertTrue(e.report().contains("текущее состояние неизвестно"))
        assertTrue(lockCheck40(mapOf("BCM" to "DTC: 0"),emptyMap()).contains("получен ответ"))
    }
}
