package ru.mazda3bl.diagnostic

import org.junit.Assert.*
import org.junit.Test

class FrameValuesTest {
    @Test fun invalidFrames() {
        for (pid in frameLabels.keys) {
            assertNull(frameValue(pid, listOf(1, 120, 10)))
            assertNull(frameValue(pid, listOf(0)))
            assertNull(frameValue(pid, listOf(0, 256)))
        }
        for (pid in listOf("0C", "10", "42")) assertNull(frameValue(pid, listOf(0, 30)))
        assertNull(frameValue("FF", listOf(0, 2)))
    }
    @Test fun measurements() {
        assertEquals("2000.00 об/мин", frameValue("0C", listOf(0, 31, 64)))
        assertEquals("13.80 В", frameValue("42", listOf(0, 53, 232)))
        assertEquals("4.00 г/с", frameValue("10", listOf(0, 1, 144)))
        assertEquals("-12.50 %", frameValue("06", listOf(0, 112)))
        assertEquals("100.00 %", frameValue("11", listOf(0, 255)))
        assertEquals("-20 °C", frameValue("0F", listOf(0, 20)))
    }
    @Test fun gearCadence() {
        val cycles = 0 until 80
        assertEquals(listOf(0, 40), cycles.filter { shouldReadGear(it, setOf(12), null) })
        assertEquals(20, cycles.count { shouldReadGear(it, setOf(0xA4), null) })
        assertEquals(20, cycles.count { shouldReadGear(it, emptySet(), "код 1") })
    }
}
