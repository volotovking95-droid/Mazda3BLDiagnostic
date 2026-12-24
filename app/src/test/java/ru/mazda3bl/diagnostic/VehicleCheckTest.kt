package ru.mazda3bl.diagnostic

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class VehicleCheckTest {
    @Test fun singleAndMultiFrame() {
        val one = "768 07 59 02 FF 40 35 00 09"
        assertTrue(udsDetails(one,0x760,1,true).single().startsWith("C0035-00 [09]"))
        assertTrue(udsDetails(one,0x737,1,true).isEmpty())
        assertTrue(udsDetails(one,0x760,2,true).isEmpty())
        val raw = "768100B5902FF030000\r7E82109070100040000\r7682109070100040000"
        val list = udsDetails(raw,0x760,2,true)
        assertEquals(2,list.size)
        assertTrue(list.last().startsWith("P0701-00"))
        assertTrue(udsDetails(raw.replace("76821","76822"),0x760,2,true).isEmpty())
        assertTrue(udsDetails(raw.substringBefore("76821"),0x760,2,true).isEmpty())
        assertTrue(udsDetails("768037F1911",0x760,1,true).isEmpty())
    }

    @Test fun restoreAfterError() = runBlocking {
        val commands = mutableListOf<String>()
        val failed = runCatching {
            scanModules({ cmd ->
                commands += cmd
                when(cmd) {
                    "ATDPN" -> "A6"
                    "1901FF" -> error("disconnect")
                    else -> "OK"
                }
            },{_,_->},{fail()})
        }
        assertTrue(failed.isFailure)
        assertEquals(listOf("ATSH7DF","ATH0"),commands.takeLast(2))
    }

    @Test fun readOnlyAndRecovery() = runBlocking {
        var recovery = false
        var results = 0
        val attempt = runCatching {
            scanModules({ cmd ->
                when {
                    cmd=="ATDPN" -> "6"
                    cmd=="ATH0" -> "?"
                    cmd.startsWith("AT") -> "OK"
                    cmd=="1901FF" -> "NO DATA"
                    else -> error(cmd)
                }
            }, {_,_->results++}, { recovery=true })
        }
        assertTrue(attempt.isFailure && recovery)
        assertEquals(6,results)
    }

    @Test fun detailedRead() = runBlocking {
        val output=readModuleDetails(0x760) { if(it=="1901FF") "768065901FF000001" else "768075902FF40350009" }
        assertTrue(output.contains("C0035-00"))
        assertEquals("DTC: 0",readModuleDetails(0x760){check(it=="1901FF"); "768065901FF000000"})
    }

    @Test fun ratioOnlyWhileMoving() {
        assertNull(blGear(listOf(2,0,3,232),0))
        assertNull(blGear(listOf(1,3,3,232),35))
        assertEquals("≈3",blGear(listOf(2,0,3,232),35))
        assertEquals("≈4",blGear(listOf(3,0,2,213),85))
        assertNull(blGear(listOf(3,1,255,255),50))
        assertNull(blGear(listOf(2,1),50))
    }

    @Test fun traceAndTrim() {
        val trace = ExchangeHistory(2)
        trace.add(0,"ATI",20,"v1")
        trace.add(1,"010C",20,"A\r\nB")
        trace.add(2,"010D",30,"C")
        assertFalse(trace.export().contains("ATI"))
        assertTrue(trace.export().contains("A | B"))
        trace.clear()
        assertFalse(trace.export().contains("010C"))
        assertFalse(trimNote(12.0,5.0,1).contains("MAF"))
        assertTrue(trimNote(12.0,5.0,2).contains("+17.0"))
    }
    @Test fun noFalseFuelEstimate() {
        for (loop in listOf(1,4,8,16)) assertNull(usableMaf(3.0,loop))
        assertNull(usableMaf(0.0,2))
        assertEquals(3.0,usableMaf(3.0,2)!!,0.0)
        assertEquals(3.0,usableMaf(3.0,null)!!,0.0)
    }
}
