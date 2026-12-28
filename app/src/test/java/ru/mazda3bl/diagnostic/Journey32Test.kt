package ru.mazda3bl.diagnostic
import org.junit.Test
import org.junit.Assert.assertTrue

class Journey32Test {
    @Test fun history(){
        val j=Journey32()
        j.restore(sequenceOf("[+10] DTC32 IC U0164"))
        assertTrue(j.module("IC","Нет ответа").isEmpty())
        assertTrue(j.module("IC","DTC: 0").contains("ранее U0164"))
    }
    @Test fun gaps(){
        val j=Journey32()
        for(t in listOf(1L,1001L,8001L)) j.sample(t,10.0,900.0,82.0,3.6,emptyMap(),null,null)
        assertTrue(j.report().replace(',','.').contains("0.001 л"))
    }
}