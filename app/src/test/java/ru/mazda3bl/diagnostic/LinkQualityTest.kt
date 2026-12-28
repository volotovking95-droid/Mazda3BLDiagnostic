package ru.mazda3bl.diagnostic

import java.io.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class LinkQualityTest {
    @Test fun emptyResponse()=runBlocking {
        assertEquals("",readElmFrame("\r>".byteInputStream(),1000){0L})
    }
    @Test fun limitAccepted()=runBlocking {
        val raw="A".repeat(32768)
        assertEquals(raw,readElmFrame((raw+">").byteInputStream(),1000){0L})
    }
    @Test fun splitPrompt()=runBlocking {
        val data="A".repeat(1024)
        assertEquals(data,readElmFrame((data+">junk").byteInputStream(),1000){0L})
    }
    @Test fun incomplete(){
        var now=0L
        assertThrows(IOException::class.java){runBlocking{ readElmFrame("41 0C".byteInputStream(),2){now++} }}
    }
    @Test fun oversize(){
        assertThrows(IOException::class.java){runBlocking{readElmFrame(("A".repeat(32769)+">").byteInputStream(),1000){0L}}}
    }
    @Test fun quality(){
        val q=CycleQuality()
        q.add(0.0,0.0,100)
        q.add(null,null,200)
        q.add(750.0,null,300)
        q.add(null,2.0,400)
        val r=q.report()
        assertTrue(r.contains("1/4 (25%)"))
        assertTrue(r.contains("250 / 400"))
        assertTrue(r.contains("подряд: 2"))
    }
}