package com.obd2scanner.app.protocol

import com.obd2scanner.app.elm.Elm327Session

/**
 * Standard SAE J1979 / ISO 15031-5 OBD2 protocol (Auto protocol search via ATSP0).
 */
class StandardObd2Protocol : DiagnosticProtocol {

    override val id: String = "standard_obd2"
    override val name: String = "Standard OBD2 (Generic)"
    override val subtitle: String = "SAE J1979 • Auto CAN / ISO / KWP / PWM / VPW"
    override val manufacturer: String = "Generic (All Makes)"
    override val busType: BusType = BusType.AUTO_OBD2

    companion object {
        val STANDARD_PIDS: List<PidDefinition> = listOf(
            PidDefinition(
                id = "obd_rpm",
                name = "Engine RPM",
                shortName = "RPM",
                command = "010C",
                expectedPrefix = "410C",
                unit = "rpm",
                minValue = 0.0,
                maxValue = 7500.0,
                decimals = 0,
                defaultSelected = true,
                decode = { b -> if (b.size >= 4) ((b[2] * 256) + b[3]) / 4.0 else null }
            ),
            PidDefinition(
                id = "obd_speed",
                name = "Vehicle Speed",
                shortName = "Speed",
                command = "010D",
                expectedPrefix = "410D",
                unit = "km/h",
                minValue = 0.0,
                maxValue = 220.0,
                decimals = 0,
                defaultSelected = true,
                decode = { b -> if (b.size >= 3) b[2].toDouble() else null }
            ),
            PidDefinition(
                id = "obd_coolant",
                name = "Coolant Temp",
                shortName = "Coolant",
                command = "0105",
                expectedPrefix = "4105",
                unit = "°C",
                minValue = -20.0,
                maxValue = 130.0,
                decimals = 0,
                defaultSelected = true,
                decode = { b -> if (b.size >= 3) b[2] - 40.0 else null }
            ),
            PidDefinition(
                id = "obd_load",
                name = "Engine Load",
                shortName = "Load",
                command = "0104",
                expectedPrefix = "4104",
                unit = "%",
                minValue = 0.0,
                maxValue = 100.0,
                decimals = 1,
                defaultSelected = true,
                decode = { b -> if (b.size >= 3) b[2] * 100.0 / 255.0 else null }
            ),
            PidDefinition(
                id = "obd_throttle",
                name = "Throttle Position",
                shortName = "Throttle",
                command = "0111",
                expectedPrefix = "4111",
                unit = "%",
                minValue = 0.0,
                maxValue = 100.0,
                decimals = 1,
                defaultSelected = true,
                decode = { b -> if (b.size >= 3) b[2] * 100.0 / 255.0 else null }
            ),
            PidDefinition(
                id = "obd_voltage",
                name = "ECU Voltage",
                shortName = "Voltage",
                command = "0142",
                expectedPrefix = "4142",
                unit = "V",
                minValue = 10.0,
                maxValue = 16.0,
                decimals = 2,
                defaultSelected = true,
                decode = { b -> if (b.size >= 4) ((b[2] * 256) + b[3]) / 1000.0 else null }
            ),
            PidDefinition(
                id = "obd_iat",
                name = "Intake Air Temp",
                shortName = "IAT",
                command = "010F",
                expectedPrefix = "410F",
                unit = "°C",
                minValue = -20.0,
                maxValue = 90.0,
                decimals = 0,
                defaultSelected = true,
                decode = { b -> if (b.size >= 3) b[2] - 40.0 else null }
            ),
            PidDefinition(
                id = "obd_maf",
                name = "MAF Air Flow",
                shortName = "MAF",
                command = "0110",
                expectedPrefix = "4110",
                unit = "g/s",
                minValue = 0.0,
                maxValue = 150.0,
                decimals = 2,
                defaultSelected = true,
                decode = { b -> if (b.size >= 4) ((b[2] * 256) + b[3]) / 100.0 else null }
            ),
            PidDefinition(
                id = "obd_map",
                name = "Intake MAP",
                shortName = "MAP",
                command = "010B",
                expectedPrefix = "410B",
                unit = "kPa",
                minValue = 0.0,
                maxValue = 255.0,
                decimals = 0,
                defaultSelected = false,
                decode = { b -> if (b.size >= 3) b[2].toDouble() else null }
            ),
            PidDefinition(
                id = "obd_timing",
                name = "Timing Advance",
                shortName = "Timing",
                command = "010E",
                expectedPrefix = "410E",
                unit = "°",
                minValue = -20.0,
                maxValue = 50.0,
                decimals = 1,
                defaultSelected = false,
                decode = { b -> if (b.size >= 3) (b[2] / 2.0) - 64.0 else null }
            ),
            PidDefinition(
                id = "obd_stft",
                name = "Short Fuel Trim B1",
                shortName = "STFT B1",
                command = "0106",
                expectedPrefix = "4106",
                unit = "%",
                minValue = -25.0,
                maxValue = 25.0,
                decimals = 1,
                defaultSelected = false,
                decode = { b -> if (b.size >= 3) (b[2] - 128.0) * 100.0 / 128.0 else null }
            ),
            PidDefinition(
                id = "obd_ltft",
                name = "Long Fuel Trim B1",
                shortName = "LTFT B1",
                command = "0107",
                expectedPrefix = "4107",
                unit = "%",
                minValue = -25.0,
                maxValue = 25.0,
                decimals = 1,
                defaultSelected = false,
                decode = { b -> if (b.size >= 3) (b[2] - 128.0) * 100.0 / 128.0 else null }
            ),
            PidDefinition(
                id = "obd_o2",
                name = "O2 Sensor B1S1",
                shortName = "O2 B1S1",
                command = "0114",
                expectedPrefix = "4114",
                unit = "V",
                minValue = 0.0,
                maxValue = 1.2,
                decimals = 3,
                defaultSelected = false,
                decode = { b -> if (b.size >= 3) b[2] * 0.005 else null }
            ),
            PidDefinition(
                id = "obd_fuel_level",
                name = "Fuel Tank Level",
                shortName = "Fuel",
                command = "012F",
                expectedPrefix = "412F",
                unit = "%",
                minValue = 0.0,
                maxValue = 100.0,
                decimals = 0,
                defaultSelected = false,
                decode = { b -> if (b.size >= 3) b[2] * 100.0 / 255.0 else null }
            ),
            PidDefinition(
                id = "obd_ambient",
                name = "Ambient Air Temp",
                shortName = "Ambient",
                command = "0146",
                expectedPrefix = "4146",
                unit = "°C",
                minValue = -20.0,
                maxValue = 60.0,
                decimals = 0,
                defaultSelected = false,
                decode = { b -> if (b.size >= 3) b[2] - 40.0 else null }
            ),
            PidDefinition(
                id = "obd_baro",
                name = "Barometric Pressure",
                shortName = "Baro",
                command = "0133",
                expectedPrefix = "4133",
                unit = "kPa",
                minValue = 70.0,
                maxValue = 110.0,
                decimals = 0,
                defaultSelected = false,
                decode = { b -> if (b.size >= 3) b[2].toDouble() else null }
            )
        )
    }

    private val defaultEcu = EcuModule(
        id = "obd_ecm",
        name = "Engine / Powertrain (OBD2)",
        shortName = "OBD2",
        description = "Standard functional broadcast (0x7DF / Auto protocol)",
        txHeader = "7DF",
        rxFilter = "",
        initCommands = listOf("ATSP0", "ATSH7DF", "ATCRA", "ATH0", "ATS0"),
        pids = STANDARD_PIDS
    )

    override val ecus: List<EcuModule> = listOf(defaultEcu)

    override suspend fun initEcu(session: Elm327Session, ecu: EcuModule): Result<String> {
        return session.runInitSequence(ecu.initCommands)
    }

    override suspend fun readDtcs(session: Elm327Session, ecu: EcuModule): Result<List<DtcCode>> {
        val all = mutableListOf<DtcCode>()
        var anySucceeded = false
        var lastError: Throwable? = null

        // Mode 03: Stored DTCs
        session.sendHex("03", expectedPrefixHex = "43", timeoutMs = 4500L)
            .onSuccess { bytes ->
                anySucceeded = true
                all += DtcDecoder.parseObd2Dtcs(bytes, 0x43, DtcStatus.STORED, ecu)
            }
            .onFailure { err ->
                if (err.message?.contains("NO DATA", ignoreCase = true) == true) {
                    anySucceeded = true
                } else {
                    lastError = err
                }
            }

        // Mode 07: Pending DTCs
        session.sendHex("07", expectedPrefixHex = "47", timeoutMs = 4000L)
            .onSuccess { bytes ->
                anySucceeded = true
                all += DtcDecoder.parseObd2Dtcs(bytes, 0x47, DtcStatus.PENDING, ecu)
            }
            .onFailure { err ->
                if (err.message?.contains("NO DATA", ignoreCase = true) == true) anySucceeded = true
            }

        // Mode 0A: Permanent DTCs (optional on older ECUs)
        session.sendHex("0A", expectedPrefixHex = "4A", timeoutMs = 3500L)
            .onSuccess { bytes ->
                anySucceeded = true
                all += DtcDecoder.parseObd2Dtcs(bytes, 0x4A, DtcStatus.PERMANENT, ecu)
            }

        return if (anySucceeded) {
            Result.success(all)
        } else {
            Result.failure(lastError ?: IllegalStateException("Failed to read OBD2 DTCs"))
        }
    }

    override suspend fun clearDtcs(session: Elm327Session, ecu: EcuModule): Result<Boolean> {
        val res = session.sendHex("04", expectedPrefixHex = "44", timeoutMs = 5000L)
        return res.map { true }
    }
}
