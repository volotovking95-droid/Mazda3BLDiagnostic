package ru.mazda3bl.diagnostic
import org.junit.Assert.*
import org.junit.Test

class DiagnosticRegressionTest {
    @Test fun mergesSupportFromMultipleResponders() {
        assertEquals(setOf(1, 2, 32), decodeSupportedPids("7E8 06 41 00 80 00 00 00\r7E9 06 41 00 40 00 00 01", 0))
    }
    @Test fun ignoresIncompleteSupportFrames() {
        assertEquals(setOf(1), decodeSupportedPids("41 00 FF\r41 00 80 00 00 00", 0))
    }
    @Test fun noDataIsNotZero() {
        assertTrue(decodeHexResponse("NO DATA\r>", "41", "0C").isEmpty())
    }
    @Test fun invalidPageIsRejected() {
        assertTrue(decodeSupportedPids("41 00 FF FF FF FF", 1).isEmpty())
    }
}
