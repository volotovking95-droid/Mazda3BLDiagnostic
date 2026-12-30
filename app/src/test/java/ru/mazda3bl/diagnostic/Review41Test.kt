package ru.mazda3bl.diagnostic
import org.junit.Test
import org.junit.Assert.*
import java.io.File
import java.nio.file.Files

class Review41Test {
    private fun data(v:Double)=mapOf("ecuVoltage" to v,"rpm" to 900.0,"speed" to 0.0)
    @Test fun sparse(){
        val p=Power41()
        for(i in 0..2)p.sample(i*7000L,data(12.7))
        assertTrue(p.report(),p.report().contains("Одиночных точек: 3 • серий: 0"))
    }
    @Test fun boost(){
        val p=Power41()
        p.sample(0,data(12.6))
        assertFalse(p.due(299,false));assertTrue(p.due(300,false));assertFalse(p.due(300,true))
        p.sample(400,data(12.7));p.sample(800,data(14.4))
        assertTrue(p.report().contains("400 мс"))
        p.reset();p.sample(1000,data(12.3))
        assertTrue(p.report().contains("Одиночных точек: 1 • серий: 1"))
    }
    @Test fun start(){
        val p=Power41()
        p.sample(0,data(12.5)+("rpm" to 0.0))
        p.sample(230,data(10.2)+("rpm" to 150.0))
        p.sample(500,data(14.0))
        assertTrue(p.report().replace(',','.').contains("10.20"))
    }
    @Test fun noHistoryLeak(){
        val h=History41()
        h.restore(sequenceOf("[+100 мс] DTC32 IC U0164 • первое чтение","[+200 мс] DTC32 IC — • ранее U0164"))
        h.module("IC","Нет ответа")
        assertTrue(h.report().contains("0 из 1"))
        assertTrue(h.report().contains("нет полного"))
    }
    @Test fun recurring(){
        val h=History41()
        h.restore(sequenceOf("[+100 мс] DTC32 IC U0164 • первое чтение"))
        h.module("IC","DTC: 1\nU0164-00 [0A]")
        assertTrue(h.report().contains("повторился"))
    }
    @Test fun gear(){
        val a=Transmission41()
        val r=mapOf("rpm" to 1700.0,"speed" to 60.0,"motionGear" to 4.0)
        a.sample(0,r);a.sample(400,r);a.capture(0,600,4);a.capture(0,1500,3)
        a.capture(1,1800,65535)
        a.reset();a.capture(0,800,2)
        assertTrue(a.report().contains("Код 4 • 1/1"))
        assertFalse(a.report().contains("Код 3"));assertFalse(a.report().contains("1E1C"))
    }
    @Test fun previousOnly(){
        val root=Files.createTempDirectory("road41").toFile()
        try{
            (1..25).forEach{TripFiles(File(root,"trip_${100+it}"))}
            File(root,"trip_122/recording").createNewFile()
            val old=prior41(root,File(root,"trip_123"))
            assertEquals(20,old.size);assertEquals("trip_121",old.last().name)
        }finally{root.deleteRecursively()}
    }
    @Test fun bcm(){
        val d=mapOf("BCM" to "DTC: 0")
        assertFalse(bcm41(d,emptyMap()).contains("Оба идентификатора"))
        assertTrue(bcm41(d,mapOf("BCM (726)" to "Номер F187 • XY\nПО F189 • 002")).contains("Оба идентификатора"))
    }
    @Test fun bcmVerified(){
        val replies=mutableListOf("72E0562F1874142","72E0562F1874142","72E0562F1874142","72E0562F1874143")
        kotlinx.coroutines.runBlocking{
            assertEquals("AB",bcmId41("F187"){replies.removeAt(0)})
            assertFalse(validId41(bcmId41("F187"){replies.removeAt(0)}))
            assertFalse(validId41(bcmId41("F189"){"NO DATA"}))
        }
    }
}
