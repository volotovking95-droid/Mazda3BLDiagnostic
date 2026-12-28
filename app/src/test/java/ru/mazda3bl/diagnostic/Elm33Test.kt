package ru.mazda3bl.diagnostic
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

class Elm33Test {
    @Test fun formats(){
        assertEquals("6",can33("ATDPN\rA6"))
        assertEquals("8",can33("a8"))
        assertEquals("6",can33("?","AUTO, ISO 15765-4 CAN (11 bit, 500 kbaud)"))
        assertEquals("6",can33("?","CAN 11/500"))
        assertEquals("",can33("A7","CAN 11/500"))
        assertEquals("",can33("?","CAN 29/500"))
    }
    @Test fun stats(){
        assertTrue(link33(emptyList(),5).contains("0/5"))
        assertTrue(link33(listOf(200L,10L,40L,20L),5).contains("медиана 30 мс • максимум 200 мс"))
    }
}