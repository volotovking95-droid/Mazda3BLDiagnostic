package ru.mazda3bl.diagnostic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GearDecoderTest {
    @Test fun decodesTransmissionRatioInThousandths() {
        assertEquals(3.5, decodeActualGearRatio(listOf(0x0D, 0xAC))!!, 0.000001)
        assertEquals(1.0, decodeActualGearRatio(listOf(0x03, 0xE8))!!, 0.000001)
    }

    @Test fun rejectsMissingOrInvalidBytes() {
        assertNull(decodeActualGearRatio(emptyList()))
        assertNull(decodeActualGearRatio(listOf(0x0D)))
        assertNull(decodeActualGearRatio(listOf(0x100, 0x00)))
        assertNull(decodeActualGearRatio(listOf(0x0D, -1)))
    }

    @Test fun rejectsUnavailableOrInvalidSentinelValues() {
        assertNull(decodeActualGearRatio(listOf(0x00, 0x00)))
        assertNull(decodeActualGearRatio(listOf(0xFF, 0xFF)))
    }
}
