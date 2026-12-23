package com.obd2scanner.app

import com.obd2scanner.app.protocol.DtcDatabase
import com.obd2scanner.app.protocol.DtcDecoder
import com.obd2scanner.app.protocol.DtcStatus
import com.obd2scanner.app.protocol.EcuModule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DtcDecoderTest {

    private val testEcu = EcuModule(
        id = "test_ecu",
        name = "Test ECU",
        shortName = "ECM",
        description = "",
        txHeader = "7E0",
        rxFilter = "7E8",
        initCommands = emptyList(),
        pids = emptyList()
    )

    @Test
    fun decodesAllFourSaeJ2012PrefixesAndIgnoresPadding() {
        assertEquals("P0300", DtcDecoder.decodeTwoByteDtc(0x03, 0x00))
        assertEquals("P1450", DtcDecoder.decodeTwoByteDtc(0x14, 0x50))
        assertEquals("C1028", DtcDecoder.decodeTwoByteDtc(0x50, 0x28))
        assertEquals("B1142", DtcDecoder.decodeTwoByteDtc(0x91, 0x42))
        assertEquals("U0100", DtcDecoder.decodeTwoByteDtc(0xC1, 0x00))
        assertNull(DtcDecoder.decodeTwoByteDtc(0x00, 0x00))
    }

    @Test
    fun parsesCanAndLegacyObd2Mode03Responses() {
        // CAN format with count byte (2 DTCs: P0300, P0171)
        val canBytes = listOf(0x43, 0x02, 0x03, 0x00, 0x01, 0x71)
        val canDtcs = DtcDecoder.parseObd2Dtcs(canBytes, 0x43, DtcStatus.STORED, testEcu)
        assertEquals(listOf("P0300", "P0171"), canDtcs.map { it.code })

        // Legacy K-Line format without count byte (P0420 + 0000 padding)
        val legacyBytes = listOf(0x43, 0x04, 0x20, 0x00, 0x00)
        val legacyDtcs = DtcDecoder.parseObd2Dtcs(legacyBytes, 0x43, DtcStatus.STORED, testEcu)
        assertEquals(listOf("P0420"), legacyDtcs.map { it.code })
    }

    @Test
    fun parsesSuzukiCanUdsAndKLineKwp2000Dtcs() {
        // UDS 59 02 FF [50 28 00 09 (C1028 confirmed)] [50 15 00 04 (C1015 pending)]
        val udsBytes = listOf(0x59, 0x02, 0xFF, 0x50, 0x28, 0x00, 0x09, 0x50, 0x15, 0x00, 0x04)
        val udsDtcs = DtcDecoder.parseUdsDtcs(udsBytes, testEcu)
        assertEquals(2, udsDtcs.size)
        assertEquals("C1028", udsDtcs[0].code)
        assertEquals(DtcStatus.UDS_CONFIRMED, udsDtcs[0].status)
        assertTrue(udsDtcs[0].description.contains("Suzuki ESP"))
        assertEquals("C1015", udsDtcs[1].code)
        assertEquals(DtcStatus.UDS_PENDING, udsDtcs[1].status)

        // KWP2000 58 02 [01 35 E0] [15 10 60]
        val kwpBytes = listOf(0x58, 0x02, 0x01, 0x35, 0xE0, 0x15, 0x10, 0x60)
        val kwpDtcs = DtcDecoder.parseKwp2000Dtcs(kwpBytes, testEcu)
        assertEquals(listOf("P0135", "P1510"), kwpDtcs.map { it.code })
        assertTrue(DtcDatabase.lookup("P1510").contains("Suzuki"))
    }
}
