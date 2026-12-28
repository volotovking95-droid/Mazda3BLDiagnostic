package ru.mazda3bl.diagnostic
import org.junit.Test
import org.junit.Assert.*
class Options34Test {
    private fun read(raw:String)=identify34(raw,0x7E0,"F187")
    @Test fun single(){
        assertEquals("ABC",read("7E8 06 62 F1 87 41 42 43 00"))
        assertEquals("NRC 31",read("7E8037F2231"))
        assertFalse(read("7E90662F187414243")=="ABC")
        assertFalse(read("7E80662F189414243")=="ABC")
    }
    @Test fun multi(){
        val first="7E8100A62F187414243\r"
        assertEquals("ABCDEFG",read(first+"7E82144454647000000"))
        assertFalse(read(first+"7E82244454647000000")=="ABCDEFG")
        assertTrue(read(first).contains("неполный"))
    }
    @Test fun notes(){
        val r=report34(emptyMap(),mapOf("Круиз-контроль" to "Нет оборудования"),"")
        assertTrue(r.contains("Круиз-контроль • Нет оборудования"))
        assertTrue(r.contains("Автосвет • Не проверено"))
    }
}