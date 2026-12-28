package ru.mazda3bl.diagnostic

import java.io.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class LinkQualityTest {
    @Test fun overflowWhileSending(){
        val q=DeliveryBuffer(3)
        repeat(3){q.offer("same")}
        val old=q.batch()
        repeat(2){q.offer("same")}
        q.confirm(old.last().id)
        q.confirm(old.last().id)
        assertEquals(listOf(4L,5L),q.batch().map{it.id})
        assertEquals(2L,q.evicted())
    }
    @Test fun batches(){
        val q=DeliveryBuffer()
        repeat(1050){q.offer(it.toString())}
        assertEquals(1000,q.size())
        assertEquals(100,q.batch().size)
        repeat(10){q.confirm(q.batch().last().id)}
        assertEquals(0,q.size())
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