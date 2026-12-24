package ru.mazda3bl.diagnostic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OBDResponseParserTest {
    @Test
    fun decodesPidBytesFromPlainElmResponse() {
        assertEquals(listOf(0x1A, 0xF8), decodeHexResponse("41 0C 1A F8", "41", "0C"))
    }

    @Test
    fun decodesPidBytesWhenCanHeaderIsPresent() {
        assertEquals(listOf(0x1A, 0xF8), decodeHexResponse("7E8 04 41 0C 1A F8", "41", "0C"))
    }

    @Test
    fun returnsEmptyListWhenPidIsMissingOrPayloadIsShort() {
        assertTrue(decodeHexResponse("NO DATA", "41", "0C").isEmpty())
        assertTrue(decodeHexResponse("41 0C", "41", "0C").isEmpty())
    }

    @Test
    fun decodesStoredPowertrainTroubleCode() {
        assertEquals(listOf("P0133"), decodeDtcResponse("43 01 33 00 00", "43"))
    }

    @Test
    fun decodesDifferentDtcSystems() {
        assertEquals(listOf("C1234", "B0123", "U0100"), decodeDtcResponse("43 52 34 81 23 C1 00", "43"))
    }

    @Test
    fun ignoresZeroPaddingAndDuplicateCodes() {
        assertEquals(listOf("P0133"), decodeDtcResponse("43 01 33 01 33 00 00", "43"))
    }

    @Test
    fun returnsEmptyListWhenPositiveResponseIsMissing() {
        assertTrue(decodeDtcResponse("NO DATA", "43").isEmpty())
    }
    @Test
    fun pidParserDoesNotMixResponsesFromMultipleEcus() {
        assertEquals(
            listOf(0x1A, 0xF8),
            decodeHexResponse("7E8 04 41 0C 1A F8\r\n7E9 04 41 0C 1B F9", "41", "0C")
        )
    }

    @Test
    fun dtcParserReadsOnlyFirstRespondingEcuFrame() {
        assertEquals(
            listOf("P0133"),
            decodeDtcResponse("7E8 03 43 01 33\r\n7E9 03 43 01 34", "43")
        )
    }

    @Test
    fun parsersAcceptLowercaseHexResponses() {
        assertEquals(listOf(0x1A, 0xF8), decodeHexResponse("41 0c 1a f8", "41", "0C"))
        assertEquals(listOf("P0133"), decodeDtcResponse("43 01 33 00 00", "43"))
    }

    @Test
    fun skipsHeaderOnlyEcuAndUsesFirstCompletePidResponse() {
        assertEquals(
            listOf(0x1A, 0xF8),
            decodeHexResponse("7E8 03 41 0C\r\n7E9 04 41 0C 1A F8", "41", "0C")
        )
    }

    @Test
    fun decodesPermanentTroubleCodes() {
        assertEquals(listOf("P0420"), decodeDtcResponse("4A 01 42 00 00", "4A"))
    }

    @Test
    fun skipsHeaderOnlyEcuAndUsesFirstCompleteDtcResponse() {
        assertEquals(
            listOf("P0133"),
            decodeDtcResponse("7E8 03 43\\r\\n7E9 03 43 01 33", "43")
        )
    }

    @Test
    fun ignoresIncompleteTrailingDtcBytes() {
        assertEquals(listOf("P0133"), decodeDtcResponse("43 01 33 FF", "43"))
    }

}
