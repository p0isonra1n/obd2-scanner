package com.obd2scanner.app

import com.obd2scanner.app.elm.Elm327Session
import com.obd2scanner.app.protocol.CustomDiagnosticProtocol
import com.obd2scanner.app.protocol.CustomProtocolSpec
import com.obd2scanner.app.protocol.StandardObd2Protocol
import com.obd2scanner.app.protocol.SuzukiCanProtocol
import com.obd2scanner.app.protocol.SuzukiKLineProtocol
import com.obd2scanner.app.transport.SimulatedElm327Transport
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticProtocolsEndToEndTest {

    @Test
    fun standardObd2ReadsLivePidsAndReadsClearsDtcs() = runTest {
        val session = Elm327Session()
        val sim = SimulatedElm327Transport(simulatedLatencyMs = 0L)
        val info = session.attachAndInitialize(sim).getOrThrow()

        assertTrue(info.elmVersion.contains("ELM327"))
        assertEquals("JS2ZC33S0K6100428", info.vin)

        val proto = StandardObd2Protocol()
        val ecu = proto.ecus.first()
        assertTrue(proto.initEcu(session, ecu).isSuccess)

        // Live PIDs
        val readings = proto.readBatchPids(session, ecu, ecu.pids.take(6))
        assertEquals(6, readings.size)
        val rpm = readings.first { it.pid.id == "obd_rpm" }.value
        assertTrue("RPM in realistic range: $rpm", rpm in 500.0..7000.0)

        // Read DTCs (stored + pending + permanent)
        val dtcsBefore = proto.readDtcs(session, ecu).getOrThrow()
        assertTrue(dtcsBefore.any { it.code == "P0300" })
        assertTrue(dtcsBefore.any { it.code == "P0171" })
        assertTrue(dtcsBefore.any { it.code == "P0420" })

        // Clear DTCs (Mode 04 clears stored & pending)
        assertTrue(proto.clearDtcs(session, ecu).getOrThrow())
        val dtcsAfter = proto.readDtcs(session, ecu).getOrThrow()
        assertFalse(dtcsAfter.any { it.code == "P0300" })
        assertFalse(dtcsAfter.any { it.code == "P0420" })
    }

    @Test
    fun suzukiCanProtocolScansMultipleEcusReadsLiveDataAndClearsDtcs() = runTest {
        val session = Elm327Session()
        val sim = SimulatedElm327Transport(simulatedLatencyMs = 0L)
        session.attachAndInitialize(sim).getOrThrow()

        val proto = SuzukiCanProtocol()
        assertEquals(6, proto.ecus.size)

        // Check ABS/ESP ECU (7D0 / 7D8)
        val absEcu = proto.ecus.first { it.shortName == "ABS/ESP" }
        assertTrue(proto.initEcu(session, absEcu).isSuccess)

        val absReadings = proto.readBatchPids(session, absEcu, absEcu.pids)
        assertEquals(absEcu.pids.size, absReadings.size)
        assertNotNull(absReadings.firstOrNull { it.pid.id == "sz_abs_fl" })

        val absDtcsBefore = proto.readDtcs(session, absEcu).getOrThrow()
        assertTrue(absDtcsBefore.any { it.code == "C1028" })
        assertTrue(absDtcsBefore.any { it.code == "C1015" })

        // Clear ABS DTCs via UDS 14 FF FF FF
        assertTrue(proto.clearDtcs(session, absEcu).getOrThrow())
        val absDtcsAfter = proto.readDtcs(session, absEcu).getOrThrow()
        assertTrue(absDtcsAfter.isEmpty())

        // Check BCM ECU (750 / 758)
        val bcmEcu = proto.ecus.first { it.shortName == "BCM" }
        assertTrue(proto.initEcu(session, bcmEcu).isSuccess)
        val bcmDtcs = proto.readDtcs(session, bcmEcu).getOrThrow()
        assertEquals(listOf("B1142"), bcmDtcs.map { it.code })
    }

    @Test
    fun suzukiKLineProtocolUsesBatchedMode21AndKwp2000Dtcs() = runTest {
        val session = Elm327Session()
        val sim = SimulatedElm327Transport(simulatedLatencyMs = 0L)
        session.attachAndInitialize(sim).getOrThrow()

        val proto = SuzukiKLineProtocol(useSlowFiveBaudInit = false)
        val ecmEcu = proto.ecus.first { it.shortName == "ECM" }
        assertTrue(proto.initEcu(session, ecmEcu).isSuccess)

        // All 8 default ECM PIDs come from a single Mode 21 01 request
        val defaultPids = ecmEcu.pids.filter { it.defaultSelected }
        val logBefore = session.consoleLog.value.size
        val readings = proto.readBatchPids(session, ecmEcu, defaultPids)
        val logDelta = session.consoleLog.value.size - logBefore

        assertEquals(8, readings.size)
        assertEquals("All 8 K-Line PIDs should decode from 1 batched '2101' command", 1, logDelta)

        // Read & clear KWP2000 DTCs (18 00 FF 00 -> 58, 14 FF 00 -> 54)
        val dtcsBefore = proto.readDtcs(session, ecmEcu).getOrThrow()
        assertEquals(listOf("P0135", "P1510"), dtcsBefore.map { it.code })

        assertTrue(proto.clearDtcs(session, ecmEcu).getOrThrow())
        val dtcsAfter = proto.readDtcs(session, ecmEcu).getOrThrow()
        assertTrue(dtcsAfter.isEmpty())
    }

    @Test
    fun customProtocolCanAddressAlternateSuzukiAbsHeader() = runTest {
        val session = Elm327Session()
        val sim = SimulatedElm327Transport(simulatedLatencyMs = 0L)
        session.attachAndInitialize(sim).getOrThrow()

        val custom = CustomDiagnosticProtocol(
            CustomProtocolSpec(
                id = "custom_sz_abs",
                name = "Suzuki ABS Alt",
                manufacturer = "Suzuki",
                elmProtocolCmd = "ATSP6",
                txHeader = "760",
                rxFilter = "768",
                dtcReadCommand = "1902FF",
                dtcClearCommand = "14FFFFFF",
                customPidName = "Wheel FL",
                customPidCommand = "221301",
                customPidPrefix = "621301",
                customPidUnit = "km/h",
                customPidByteOffset = 3,
                customPidByteCount = 1,
                customPidScale = 0.5
            )
        )
        val ecu = custom.ecus.first()
        assertTrue(custom.initEcu(session, ecu).isSuccess)
        val dtcs = custom.readDtcs(session, ecu).getOrThrow()
        assertTrue(dtcs.any { it.code == "C1028" })
        val reading = custom.readPid(session, ecu, ecu.pids.first()).getOrThrow()
        assertTrue(reading.value >= 0.0)
    }
}
