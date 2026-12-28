package ru.mazda3bl.diagnostic

import org.junit.Test
import org.junit.Assert.*

class TripBreakdownTest {
    private val idle=mapOf("speed" to 0.0,"rpm" to 800.0,"fuelRate" to 3.6)
    private val moving=idle+mapOf("speed" to 90.0,"rpm" to 2100.0)
    @Test fun split(){
        val b=TripBreakdown()
        b.add(0,idle,true)
        b.add(1000,idle,true)
        for(i in 2..7) b.add(i*1000L,moving,true)
        val lines=b.lines().joinToString().replace(',','.')
        assertTrue(lines.contains("на месте 0.001"))
        assertTrue(lines.contains("в движении 0.005"))
        assertTrue(lines.contains("переходы 0.001"))
        assertTrue(lines.contains("4.00 л/100"))
    }
    @Test fun disconnected(){
        val b=TripBreakdown()
        b.add(0,idle,true)
        b.reset()
        b.add(500,moving,true)
        b.add(3000,moving,true)
        b.add(3100,mapOf("rpm" to 1000.0),true)
        b.add(3300,moving,true)
        assertTrue(b.lines().isEmpty())
    }
    @Test fun estimation(){
        val b=TripBreakdown()
        val p=idle-"fuelRate"+("maf" to 3.0)
        b.add(0,p,false)
        b.add(500,p,true)
        assertTrue(b.lines().isEmpty())
        b.add(1000,p,true)
        assertTrue(b.lines().any{it.replace(',','.').contains("ДМРВ 0.5")})
    }
    @Test fun trims(){
        val b=TripBreakdown()
        repeat(5){b.add(it*1000L,idle+mapOf("ltft" to 15.0,"coolant" to 84.0),true)}
        repeat(4){b.add(5000L+it*1000,moving+("ltft" to 2.0),true)}
        assertFalse(b.lines().any{it.contains("LTFT")})
        b.add(9000,moving+("ltft" to 2.0),true)
        assertTrue(b.lines().any{it.contains("Разница LTFT")})
    }
    @Test fun retryBoundary(){
        assertFalse(canProbeA4(3,10,60009))
        assertTrue(canProbeA4(3,10,60010))
        assertTrue(canProbeA4(2,10,11))
    }
    @Test fun modules(){
        val s=moduleSummary(mapOf("TCM" to "Ответ NRC 11","IC" to "DTC: 0","BCM" to "Нет подтверждённого ответа"))
        assertTrue(s.contains("получен: 1"))
        assertTrue(s.contains("отказов: 1"))
        assertTrue(s.contains("осталось: 3"))
    }
}