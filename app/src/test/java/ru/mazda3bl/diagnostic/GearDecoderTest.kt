package ru.mazda3bl.diagnostic
import org.junit.Assert.*
import org.junit.Test
class GearDecoderTest {
    @Test fun ratioUsesLastTwoBytes() {
        assertEquals(3.5, decodeActualGearRatio(listOf(3, 0x20, 0x0D, 0xAC))!!, 0.000001)
    }
    @Test fun statusUsesHighNibble() {
        assertEquals(2, decodeActualGearStatus(listOf(3, 0x20, 0x0D, 0xAC)))
    }
    @Test fun independentSupportFlags() {
        assertNull(decodeActualGearRatio(listOf(1, 0x20, 0, 0)))
        assertNull(decodeActualGearStatus(listOf(2, 0x20, 0, 0)))
    }
    @Test fun invalidFrames() {
        assertNull(decodeActualGearRatio(listOf(3, 0x20)))
        assertNull(decodeActualGearStatus(listOf(3, 256, 0, 0)))
    }
}
