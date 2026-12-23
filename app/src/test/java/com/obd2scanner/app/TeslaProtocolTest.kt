package com.obd2scanner.app

import com.obd2scanner.app.elm.Elm327Session
import com.obd2scanner.app.protocol.DtcDatabase
import com.obd2scanner.app.protocol.TeslaBroadcastProtocol
import com.obd2scanner.app.protocol.TeslaCanProtocol
import com.obd2scanner.app.transport.SimulatedElm327Transport
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TeslaProtocolTest {

    @Test
    fun teslaUdsReadsBmsLiveDataAndReadsClearsMultiEcuDtcs() = runTest {
        val session = Elm327Session()
        val sim = SimulatedElm327Transport(simulatedLatencyMs = 0L)
        session.attachAndInitialize(sim).getOrThrow()

        val proto = TeslaCanProtocol()
        assertEquals(5, proto.ecus.size)

        // BMS ECU (732 -> 73A)
        val bms = proto.ecus.first { it.shortName == "BMS" }
        assertTrue(proto.initEcu(session, bms).isSuccess)

        val bmsReadings = proto.readBatchPids(session, bms, bms.pids)
        assertEquals(bms.pids.size, bmsReadings.size)

        val hvVolt = bmsReadings.first { it.pid.id == "tesla_hv_volt" }.value
        val soc = bmsReadings.first { it.pid.id == "tesla_soc" }.value
        val cellMin = bmsReadings.first { it.pid.id == "tesla_cell_min" }.value
        val cellMax = bmsReadings.first { it.pid.id == "tesla_cell_max" }.value

        assertTrue("HV pack voltage should be ~368V, got $hvVolt", hvVolt in 350.0..390.0)
        assertTrue("SOC should be ~78%, got $soc", soc in 70.0..85.0)
        assertTrue("Cell max >= cell min", cellMax >= cellMin)

        // Read BMS UDS DTCs (P1B00, P0A7F)
        val bmsDtcsBefore = proto.readDtcs(session, bms).getOrThrow()
        assertTrue(bmsDtcsBefore.any { it.code == "P0A7F" })
        assertTrue(bmsDtcsBefore.any { it.code == "P1B00" })
        assertTrue(DtcDatabase.lookup("P0A7F").contains("Tesla"))

        // Clear BMS DTCs via UDS 14 FF FF FF
        assertTrue(proto.clearDtcs(session, bms).getOrThrow())
        assertTrue(proto.readDtcs(session, bms).getOrThrow().isEmpty())

        // Drive Inverter ECU (733 -> 73B)
        val drive = proto.ecus.first { it.shortName == "Drive" }
        assertTrue(proto.initEcu(session, drive).isSuccess)
        val driveDtcs = proto.readDtcs(session, drive).getOrThrow()
        assertEquals(listOf("P1A10"), driveDtcs.map { it.code })
    }

    @Test
    fun teslaBroadcastProtocolDecodesScanMyTeslaCanFrames() = runTest {
        val session = Elm327Session()
        val sim = SimulatedElm327Transport(simulatedLatencyMs = 0L)
        session.attachAndInitialize(sim).getOrThrow()

        val proto = TeslaBroadcastProtocol()
        val ecu = proto.ecus.first()
        assertTrue(proto.initEcu(session, ecu).isSuccess)

        val readings = proto.readBatchPids(session, ecu, ecu.pids)
        assertEquals(ecu.pids.size, readings.size)

        val byId = readings.associateBy { it.pid.id }
        assertTrue(byId["tsla_132_volt"]!!.value in 350.0..390.0)
        assertEquals(78.4, byId["tsla_292_soc"]!!.value, 0.2)
        assertEquals(75.2, byId["tsla_352_full"]!!.value, 0.2)
        assertEquals(58.9, byId["tsla_352_rem"]!!.value, 0.2)
        assertEquals(3.812, byId["tsla_332_cell_min"]!!.value, 0.002)
        assertEquals(3.822, byId["tsla_332_cell_max"]!!.value, 0.002)
        assertEquals(72.0, byId["tsla_257_speed"]!!.value, 0.5)
        assertEquals(24.5, byId["tsla_266_rear_kw"]!!.value, 0.1)
        assertEquals(8.5, byId["tsla_2e5_front_kw"]!!.value, 0.1)
        assertEquals(42850.5, byId["tsla_3b6_odo"]!!.value, 0.2)
    }
}
