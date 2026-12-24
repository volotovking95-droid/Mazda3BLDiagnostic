package ru.mazda3bl.diagnostic

import org.junit.Assert.*
import org.junit.Test

class DashboardChecksTest {
    @Test fun shiftAndHold() {
        var gear = "D1"
        var previous = 800.0
        var shifts = 0
        for (i in 0..120) {
            val p = demoMotion("D",i.toDouble(),gear,true)
            if (gear != p.gear) { shifts++; assertTrue(p.rpm < previous) }
            previous=p.rpm
            gear=p.gear
        }
        assertEquals(3,shifts)
        assertEquals("D4",demoMotion("D",71.0,"D4",false).gear)
        assertEquals("D3",demoMotion("D",65.0,"D4",false).gear)
        assertEquals("D1",demoMotion("D",0.0,"D4",false).gear)
    }
    @Test fun selector() {
        for(mode in listOf("P","N")) assertEquals(0.0,demoMotion(mode,95.0,"D4",false).speed,0.0)
        assertEquals(15.0,demoMotion("R",95.0,"D4",false).speed,0.0)
        assertEquals("M3",demoMotion("M",55.0,"M2",true).gear)
    }
    @Test fun adapter() {
        val samples = listOf(20L,11L,21L,10L,12L).map { "ELM327 v1.5" to it }
        val report = adapterReport("ELM327 v1.5","A6","12.5V",samples)
        assertTrue(report.contains("5/5") && report.contains("12 мс") && report.contains("21 мс"))
        assertTrue(adapterReport("ELM327 v1.5","?","?",samples).contains("Часть команд"))
        assertTrue(adapterReport("?","A6","12V",samples).contains("0/5"))
        assertTrue(adapterReport("ELM327 v1.5","6","12V",samples.drop(1)+("?" to 15L)).contains("4/5"))
    }
}
