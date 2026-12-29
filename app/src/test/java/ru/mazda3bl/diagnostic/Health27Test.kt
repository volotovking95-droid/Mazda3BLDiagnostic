package ru.mazda3bl.diagnostic
import org.junit.Assert.*
import org.junit.Test

class Health27Test {
    @Test fun stress12h(){
        val review=TripReview()
        val frame=mapOf("speed" to 60.0,"rpm" to 1800.0,"fuelRate" to 6.0,"cycleMs" to 100.0,"ecuVoltage" to 14.0)
        for(i in 0..432000)review.accept(i*100L,frame)
        assertEquals(720.0,review.distance,0.00001)
        assertEquals(72.0,requireNotNull(review.liters23),0.00001)
        assertEquals(43200000L,review.runningMs)
        assertTrue(review.health27.report().contains("432001"))
    }
    @Test fun scenarios(){
        listOf("ОЖ -15","колебания","термостат","от 5 с — 1","неполных 34").forEachIndexed{i,token->
            val result=simulate27(i).report()
            assertTrue(result,result.contains(token))
        }
        assertFalse(Health27().report().contains("проскальзывание"))
        val cold=Health27()
        for(i in 0..5)cold.feed(i*1000L,mapOf("speed" to 0.0,"rpm" to 0.0,"coolant" to -10.0,"ecuVoltage" to (if(i==0)12.0 else 0.0)),false)
        cold.feed(6000L,mapOf("speed" to 0.0,"rpm" to 900.0,"coolant" to -8.0),false)
        assertTrue(cold.report().contains("ОЖ -10 °C • последний замер при 0 об/мин —"))
        val h=Health27()
        for(i in 0..20){
            if(i%4==0)h.reset()
            h.feed(i*1000L,mapOf("speed" to 65.0,"rpm" to 2500.0,"gearEstimate" to 4.0,"shaftGap24" to 500.0),false)
        }
        assertFalse(h.report().contains("проскальзывание"))
    }
    @Test fun trendNeedsThree(){
        val rows=listOf(13.0,13.4,14.0).map{listOf(it)}
        assertTrue(trends27(rows).contains("перепроверьте"))
        assertFalse(trends27(rows.reversed()).contains("перепроверьте"))
        assertFalse(trends27(rows.take(2)).contains("перепроверьте"))
    }
}