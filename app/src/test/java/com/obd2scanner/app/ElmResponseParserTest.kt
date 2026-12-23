package com.obd2scanner.app

import com.obd2scanner.app.elm.ElmParseResult
import com.obd2scanner.app.elm.ElmResponseParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ElmResponseParserTest {

    @Test
    fun parsesSingleFrameHexWithEchoAndSearching() {
        val raw = "010C\rSEARCHING...\r41 0C 1A F8\r\r>"
        val result = ElmResponseParser.parseHexResponse(raw, echoedCommand = "010C", expectedPrefixHex = "410C")
        assertTrue(result is ElmParseResult.Success)
        val bytes = (result as ElmParseResult.Success).bytes
        assertEquals(listOf(0x41, 0x0C, 0x1A, 0xF8), bytes)
    }

    @Test
    fun reassemblesIsoTpMultiFrameVinResponse() {
        val raw = "014\r0: 49 02 01 4A 53 32\r1: 5A 43 33 33 53 30 4B\r2: 36 31 30 30 34 32 38\r\r>"
        val result = ElmResponseParser.parseHexResponse(raw, expectedPrefixHex = "4902")
        assertTrue(result is ElmParseResult.Success)
        val bytes = (result as ElmParseResult.Success).bytes
        assertEquals(20, bytes.size)
        val vin = bytes.drop(3).map { it.toChar() }.joinToString("")
        assertEquals("JS2ZC33S0K6100428", vin)
    }

    @Test
    fun detectsElmErrorsAndUdsNegativeResponses() {
        val noData = ElmResponseParser.parseHexResponse("NO DATA\r\r>")
        assertTrue(noData is ElmParseResult.Error)
        assertEquals("NO DATA", (noData as ElmParseResult.Error).reason)

        val nrc = ElmResponseParser.parseHexResponse("7F 19 11\r\r>")
        assertTrue(nrc is ElmParseResult.Error)
        assertTrue((nrc as ElmParseResult.Error).reason.contains("Service Not Supported"))
    }
}
