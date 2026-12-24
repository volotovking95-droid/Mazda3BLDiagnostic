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
    @Test fun truncatedRpmFallsThroughToValidReply() {
        assertEquals(listOf(0x1A, 0xF8), decodeHexResponse("41 0C FF\r41 0C 1A F8", "41", "0C"))
    }
    @Test fun canPaddingIsNotPayload() {
        assertEquals(listOf(0x1A, 0xF8), decodeHexResponse("7E8 04 41 0C 1A F8 00 00 00", "41", "0C"))
    }
    @Test fun incompleteCanFrameIsRejected() {
        assertTrue(decodeHexResponse("7E8 04 41 0C 1A", "41", "0C").isEmpty())
    }
    @Test fun unrelatedPayloadDoesNotBecomePid() {
        assertTrue(decodeHexResponse("62 01 41 0C 1A F8", "41", "0C").isEmpty())
    }
    @Test fun negativeReplyIsNotData() {
        assertTrue(decodeHexResponse("7E8 03 7F 01 12", "41", "0C").isEmpty())
    }
    @Test fun zeroSpeedIsValid() {
        assertEquals(listOf(0), decodeHexResponse("41 0D 00", "41", "0D"))
    }
}
