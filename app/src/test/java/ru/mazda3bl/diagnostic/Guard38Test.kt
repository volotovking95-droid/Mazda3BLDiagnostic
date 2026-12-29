package ru.mazda3bl.diagnostic
import org.junit.Test
import org.junit.Assert.*
import java.io.*
import kotlinx.coroutines.runBlocking

class Guard38Test {
    @Test fun tcmParity(){
        for(v in listOf("7E9065901FF000000","7E9065901FF000000FFFFFFFF","7E906590100000000","7E9037F1911","7E9065901FF00000","7E8065901FF000001","7E9 59 01 FF 00 00 01")){
            val e=Evidence36()
            e.add("ATSH7E1",12,"OK")
            e.add("1901FF",23,v)
            val s=moduleCount(v,0x7E1)
            assertEquals(v,s.startsWith("DTC:"),e.report().contains("ответов 7E9 1"))
            assertEquals(v,s.startsWith("Ответ NRC"),e.report().contains("отказов 1"))
        }
    }
    @Test fun partialIds(){
        val results=moduleTargets.keys.associateWith{"DTC: 0"}
        val ids=moduleTargets.entries.associate{(n,i)->"$n (${i.toString(16).uppercase()})" to "Номер F187 • AB\nПО F189 • 42"}
        assertTrue(pending38(results,ids).isEmpty())
        for(v in listOf("NRC 31","команда отклонена ELM","нет подтверждённого ответа 7E9","неполный или неожиданный ответ 7E9","")){
            assertEquals(setOf("TCM"),pending38(results,ids+("TCM (7E1)" to "Номер F187 • AB\nПО F189 • $v")))
        }
        assertEquals(setOf("IC","TCM"),pending38(results-"IC",ids-"TCM (7E1)"))
    }
    @Test fun baseline(){
        assertFalse(matches38(null,null))
        assertFalse(matches38("aa","bb"))
        assertTrue(matches38("aa","AA"))
    }
    @Test fun pcmAge(){
        val p=Pair37()
        p.observed("010C",10,"410C0C80")
        p.observed("010D",200,"410D1E")
        p.sample(250,"speed",30.0);p.sample(250,"rpm",800.0)
        p.observed("010D",500,"410D00") // a separate standstill query is not a new sample cycle
        p.capture(0,2010,"01");p.capture(0,2011,"02")
        p.reset()
        p.sample(2100,"speed",30.0);p.sample(2100,"rpm",800.0)
        p.capture(0,2200,"03")
        assertTrue(p.report(),p.report().contains("в движении 1, без свежей пары 2"))
    }
    @Test fun linkBreakAndRecovery(){
        val broken=object:InputStream(){
            override fun available()=1
            override fun read():Int=throw IOException("disconnect")
        }
        repeat(50){
            assertThrows(IOException::class.java){runBlocking{readElmFrame(broken,3000){0L}}}
            assertEquals("OK",runBlocking{readElmFrame("OK>".byteInputStream(),3000){0L}})
        }
        assertEquals(listOf(3,6,12,12,12),(1..5).map(::reconnectDelay38))
    }
    @Test fun fourHourSimulation(){
        val p=Pair37()
        repeat(14400){i->
            val t=i*1000L
            p.observed("010C",t,"410C0C80");p.observed("010D",t+50,"410D1E")
            p.sample(t+60,"speed",30.0);p.sample(t+60,"rpm",800.0)
            p.capture(0,t+100,"01")
        }
        assertTrue(p.report(),p.report().contains("в движении 14400, без свежей пары 0"))
    }
    @Test fun watchdog(){
        val latch=java.util.concurrent.CountDownLatch(1)
        assertThrows(IOException::class.java){
            runBlocking {guardExchange38(50,{latch.countDown()}){
                assertTrue(latch.await(5,java.util.concurrent.TimeUnit.SECONDS))
                "late"
            }}
        }
        var closed=false
        runBlocking {
            assertEquals("OK",guardExchange38(100,{closed=true}){"OK"})
            kotlinx.coroutines.delay(150)
        }
        assertFalse(closed)
    }
}
