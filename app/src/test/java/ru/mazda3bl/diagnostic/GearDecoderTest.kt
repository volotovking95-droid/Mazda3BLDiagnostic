package ru.mazda3bl.diagnostic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GearDecoderTest {
    @Test fun unsupportedGearReturnsNull() {
        assertNull(decodeActualGear(listOf(0x40, 0x10, 0x00, 0x00)))
    }

    @Test fun missingBytesReturnNull() {
        assertNull(decodeActualGear(emptyList()))
        assertNull(decodeActualGear(listOf(0x80)))
    }

    @Test fun zeroMeansNeutral() {
        assertEquals("N", decodeActualGear(listOf(0x80, 0x00, 0x00, 0x00)))
    }

    @Test fun highNibbleIsGearValue() {
        assertEquals("1/R", decodeActualGear(listOf(0x80, 0x10, 0x00, 0x00)))
        assertEquals("6", decodeActualGear(listOf(0x80, 0x60, 0x00, 0x00)))
        assertEquals("15", decodeActualGear(listOf(0x80, 0xF0, 0x00, 0x00)))
    }

    @Test fun invalidByteValuesReturnNull() {
        assertNull(decodeActualGear(listOf(0x180, 0x10)))
        assertNull(decodeActualGear(listOf(0x80, -1)))
    }
}
