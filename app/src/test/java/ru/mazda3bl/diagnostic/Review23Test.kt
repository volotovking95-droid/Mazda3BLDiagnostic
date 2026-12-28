package ru.mazda3bl.diagnostic

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class Review23Test {
    private val off=mapOf("speed" to 0.0,"rpm" to 0.0,"ecuVoltage" to 12.5)
    private fun Review23.flags()=cards(110.0,12.0).map{it.flag}
    @Test fun noData(){assertTrue(Review23().flags().all{it==Flag.UNKNOWN})}
    @Test fun phases(){
        val r=Review23()
        r.sample(0,off,false)
        r.sample(250,off+mapOf("rpm" to 225.0,"ecuVoltage" to 10.1),false)
        r.sample(950,off+("rpm" to 850.0),false)
        r.sample(3000,off+mapOf("rpm" to 900.0,"ecuVoltage" to 14.2),false)
        val s=r.launchLine().replace(',','.')
        for(x in listOf("700 мс","225","12.50","10.10","14.20","2.40")) assertTrue(s,s.contains(x))
    }
    @Test fun disconnectBreaksStart(){
        val r=Review23()
        r.sample(0,off,false);r.reset()
        r.sample(300,off+("rpm" to 900.0),false)
        assertTrue(r.launchLine().contains("не зафиксирован"))
    }
    @Test fun shiftSource(){
        val r=Review23()
        val p=mapOf("rpm" to 1600.0,"speed" to 40.0)
        r.sample(0,p+("motionGear" to 1.0),false)
        r.sample(500,p+("gearEstimate" to 2.0),false)
        assertTrue(r.transmission().contains("вверх 0"))
        r.sample(1000,p+("gearEstimate" to 3.0),false)
        assertTrue(r.transmission().contains("вверх 1"))
        r.sample(5000,p+("gearEstimate" to 2.0),false)
        assertTrue(r.transmission().contains("вниз 0"))
    }
    @Test fun pairedThreshold(){
        val r=Review23()
        repeat(10){r.sample(it*500L,off+mapOf("rpm" to 850.0,"coolant" to 85.0,"ltft" to 18.0),true)}
        assertEquals(Flag.CHECK,r.flags()[0])
        assertEquals(Flag.CHECK,r.flags()[3])
        assertEquals(Flag.OK,r.flags()[4])
    }
    @Test fun alerts(){
        val r=Review23()
        r.sample(0,mapOf("coolant" to 110.0,"mil" to 1.0),false)
        assertEquals(Flag.ALERT,r.flags()[2])
        assertEquals(Flag.ALERT,r.flags()[6])
    }
    @Test fun periods(){
        val t=LocalDate.of(2026,1,1)
        val rows=listOf(0L,1L,4L,5L,-1L).map{FuelEntry(t.minusDays(it),1.0)}
        assertEquals(listOf(1.0,2.0,1.0),totals23(t,rows))
        assertTrue(totals23(t,emptyList()).all{it==null})
    }
    @Test fun link(){
        val a=AutoLink23()
        repeat(9){assertNull(a.observe(50,3))}
        assertTrue(a.observe(1000,0)!!.contains("9/10"))
        a.reset()
        repeat(9){assertNull(a.observe(50,3))}
        assertTrue(a.observe(50,3)!!.contains("10/10"))
    }
    @Test fun chartKeepsSpikes(){
        val chart=Plot23()
        repeat(100000){chart.add(it*100L,when(it){1234->999.0;1235-> -50.0;else->1.0})}
        val points=chart.finish()
        assertTrue(points.size<=2048)
        assertEquals(0L,points.first().first)
        assertEquals(9999900L,points.last().first)
        assertEquals(999.0,points.maxOf{it.second},0.0)
        assertEquals(-50.0,points.minOf{it.second},0.0)
        assertTrue(points.zipWithNext().all{it.first.first<=it.second.first})
    }
    @Test fun integration(){
        val r=TripReview()
        repeat(2){r.accept(it*1000L,off+mapOf("rpm" to 850.0,"fuelRate" to 3.6))}
        assertEquals(0.001,r.liters23!!,0.00001)
        assertFalse(r.estimate23)
    }
}