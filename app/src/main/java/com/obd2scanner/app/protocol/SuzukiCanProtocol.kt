package com.obd2scanner.app.protocol

import com.obd2scanner.app.elm.Elm327Session

/**
 * SZ Viewer-style Suzuki CAN diagnostic protocol (ISO 15765-4, 11-bit CAN, 500 kbps / ATSP6).
 *
 * Covers ~2006+ CAN-equipped Suzuki models (Swift ZC31S/ZC32S/ZC33S/ZC72S, Jimny JB43/JB64/JB74,
 * Vitara / Grand Vitara, SX4 / S-Cross, Baleno, Ignis, Alto, Wagon R, Hustler).
 *
 * Uses explicit ELM327 CAN TX headers (ATSH), RX filters (ATCRA), and ISO-TP Flow Control
 * headers (ATFCSH/ATFCSD/ATFCSM) to address individual Suzuki ECUs and query UDS Service 0x19/0x14
 * and Mode 0x21/0x22 manufacturer PIDs.
 */
class SuzukiCanProtocol : DiagnosticProtocol {

    override val id: String = "suzuki_can"
    override val name: String = "Suzuki CAN (SZ Viewer)"
    override val subtitle: String = "ISO 15765-4 500k • ECM, TCM, ABS/ESP, BCM, SRS, EPS"
    override val manufacturer: String = "Suzuki"
    override val busType: BusType = BusType.CAN_11BIT_500K

    private fun canInit(tx: String, rx: String): List<String> = listOf(
        "ATSP6",          // ISO 15765-4 CAN 11-bit 500 kbps
        "ATCAF1",         // CAN Auto Formatting ON
        "ATH0",
        "ATS0",
        "ATSH$tx",        // Physical ECU request ID
        "ATCRA$rx",       // Physical ECU response filter
        "ATFCSH$tx",      // ISO-TP Flow Control TX header
        "ATFCSD300000",   // Flow Control: ContinueToSend, BS=0, STmin=0
        "ATFCSM1"         // User-defined Flow Control header & data
    )

    private val ecmEcu = EcuModule(
        id = "sz_can_ecm",
        name = "ECM (Engine Control)",
        shortName = "ECM",
        description = "Suzuki Engine ECU (CAN 0x7E0 -> 0x7E8)",
        txHeader = "7E0",
        rxFilter = "7E8",
        initCommands = canInit("7E0", "7E8"),
        pids = listOf(
            StandardObd2Protocol.STANDARD_PIDS[0], // RPM
            StandardObd2Protocol.STANDARD_PIDS[2], // Coolant
            StandardObd2Protocol.STANDARD_PIDS[1], // Speed
            StandardObd2Protocol.STANDARD_PIDS[5], // Voltage
            PidDefinition(
                id = "sz_ecm_vvt",
                name = "VVT Intake Angle",
                shortName = "VVT Int",
                command = "221101",
                expectedPrefix = "621101",
                unit = "°CA",
                minValue = 0.0,
                maxValue = 55.0,
                decimals = 1,
                defaultSelected = true,
                decode = { b -> if (b.size >= 4) b[3].toDouble() else null }
            ),
            PidDefinition(
                id = "sz_ecm_inj",
                name = "Injector Pulse Width",
                shortName = "Inj PW",
                command = "221102",
                expectedPrefix = "621102",
                unit = "ms",
                minValue = 0.0,
                maxValue = 15.0,
                decimals = 1,
                defaultSelected = true,
                decode = { b -> if (b.size >= 4) b[3] * 0.1 else null }
            ),
            PidDefinition(
                id = "sz_ecm_knock",
                name = "Knock Retard",
                shortName = "Knock",
                command = "221103",
                expectedPrefix = "621103",
                unit = "°",
                minValue = 0.0,
                maxValue = 15.0,
                decimals = 1,
                defaultSelected = true,
                decode = { b -> if (b.size >= 4) b[3] * 0.5 else null }
            ),
            PidDefinition(
                id = "sz_ecm_target_idle",
                name = "Target Idle RPM",
                shortName = "Tgt Idle",
                command = "221104",
                expectedPrefix = "621104",
                unit = "rpm",
                minValue = 500.0,
                maxValue = 1500.0,
                decimals = 0,
                defaultSelected = false,
                decode = { b -> if (b.size >= 5) ((b[3] * 256) + b[4]).toDouble() else null }
            ),
            PidDefinition(
                id = "sz_ecm_isc",
                name = "ISC / Throttle Duty",
                shortName = "ISC Duty",
                command = "221105",
                expectedPrefix = "621105",
                unit = "%",
                minValue = 0.0,
                maxValue = 100.0,
                decimals = 1,
                defaultSelected = true,
                decode = { b -> if (b.size >= 4) b[3].toDouble() else null }
            ),
            PidDefinition(
                id = "sz_ecm_fan",
                name = "Radiator Fan",
                shortName = "Rad Fan",
                command = "221106",
                expectedPrefix = "621106",
                unit = "",
                minValue = 0.0,
                maxValue = 1.0,
                decimals = 0,
                defaultSelected = false,
                decode = { b -> if (b.size >= 4) b[3].toDouble() else null },
                formatOverride = { v -> if (v >= 0.5) "ON" else "OFF" }
            )
        )
    )

    private val tcmEcu = EcuModule(
        id = "sz_can_tcm",
        name = "TCM (Transmission / CVT)",
        shortName = "TCM",
        description = "Suzuki AT/CVT Control Module (CAN 0x7E1 -> 0x7E9)",
        txHeader = "7E1",
        rxFilter = "7E9",
        initCommands = canInit("7E1", "7E9"),
        pids = listOf(
            PidDefinition(
                id = "sz_tcm_atf",
                name = "ATF / CVT Fluid Temp",
                shortName = "ATF Temp",
                command = "221201",
                expectedPrefix = "621201",
                unit = "°C",
                minValue = 0.0,
                maxValue = 140.0,
                decimals = 0,
                defaultSelected = true,
                decode = { b -> if (b.size >= 4) b[3] - 40.0 else null }
            ),
            PidDefinition(
                id = "sz_tcm_gear",
                name = "Current Gear",
                shortName = "Gear",
                command = "221202",
                expectedPrefix = "621202",
                unit = "",
                minValue = 0.0,
                maxValue = 6.0,
                decimals = 0,
                defaultSelected = true,
                decode = { b -> if (b.size >= 4) b[3].toDouble() else null },
                formatOverride = { v -> if (v.toInt() == 0) "N/P" else "G${v.toInt()}" }
            ),
            PidDefinition(
                id = "sz_tcm_turbine",
                name = "Turbine Shaft Speed",
                shortName = "Turbine",
                command = "221203",
                expectedPrefix = "621203",
                unit = "rpm",
                minValue = 0.0,
                maxValue = 6500.0,
                decimals = 0,
                defaultSelected = true,
                decode = { b -> if (b.size >= 5) ((b[3] * 256) + b[4]).toDouble() else null }
            ),
            PidDefinition(
                id = "sz_tcm_lockup",
                name = "TCC Lockup",
                shortName = "Lockup",
                command = "221204",
                expectedPrefix = "621204",
                unit = "",
                minValue = 0.0,
                maxValue = 1.0,
                decimals = 0,
                defaultSelected = true,
                decode = { b -> if (b.size >= 4) b[3].toDouble() else null },
                formatOverride = { v -> if (v >= 0.5) "LOCKED" else "OPEN" }
            )
        )
    )

    private val absEcu = EcuModule(
        id = "sz_can_abs",
        name = "ABS / ESP (Brakes)",
        shortName = "ABS/ESP",
        description = "Suzuki ABS/ESP Module (CAN 0x7D0 -> 0x7D8)",
        txHeader = "7D0",
        rxFilter = "7D8",
        initCommands = canInit("7D0", "7D8"),
        pids = listOf(
            PidDefinition(
                id = "sz_abs_fl",
                name = "Wheel Speed FL",
                shortName = "WSS FL",
                command = "221301",
                expectedPrefix = "621301",
                unit = "km/h",
                minValue = 0.0,
                maxValue = 200.0,
                decimals = 1,
                defaultSelected = true,
                decode = { b -> if (b.size >= 4) b[3] * 0.5 else null }
            ),
            PidDefinition(
                id = "sz_abs_fr",
                name = "Wheel Speed FR",
                shortName = "WSS FR",
                command = "221302",
                expectedPrefix = "621302",
                unit = "km/h",
                minValue = 0.0,
                maxValue = 200.0,
                decimals = 1,
                defaultSelected = true,
                decode = { b -> if (b.size >= 4) b[3] * 0.5 else null }
            ),
            PidDefinition(
                id = "sz_abs_rl",
                name = "Wheel Speed RL",
                shortName = "WSS RL",
                command = "221303",
                expectedPrefix = "621303",
                unit = "km/h",
                minValue = 0.0,
                maxValue = 200.0,
                decimals = 1,
                defaultSelected = true,
                decode = { b -> if (b.size >= 4) b[3] * 0.5 else null }
            ),
            PidDefinition(
                id = "sz_abs_rr",
                name = "Wheel Speed RR",
                shortName = "WSS RR",
                command = "221304",
                expectedPrefix = "621304",
                unit = "km/h",
                minValue = 0.0,
                maxValue = 200.0,
                decimals = 1,
                defaultSelected = true,
                decode = { b -> if (b.size >= 4) b[3] * 0.5 else null }
            ),
            PidDefinition(
                id = "sz_abs_press",
                name = "Master Cyl Pressure",
                shortName = "Brake P",
                command = "221305",
                expectedPrefix = "621305",
                unit = "bar",
                minValue = 0.0,
                maxValue = 150.0,
                decimals = 1,
                defaultSelected = true,
                decode = { b -> if (b.size >= 4) b[3].toDouble() else null }
            ),
            PidDefinition(
                id = "sz_abs_steer",
                name = "Steering Angle",
                shortName = "Steer",
                command = "221306",
                expectedPrefix = "621306",
                unit = "°",
                minValue = -180.0,
                maxValue = 180.0,
                decimals = 0,
                defaultSelected = true,
                decode = { b -> if (b.size >= 4) (b[3] - 128) * 1.5 else null }
            )
        )
    )

    private val bcmEcu = EcuModule(
        id = "sz_can_bcm",
        name = "BCM (Body & Keyless)",
        shortName = "BCM",
        description = "Suzuki Body Control & Immobilizer (CAN 0x750 -> 0x758)",
        txHeader = "750",
        rxFilter = "758",
        initCommands = canInit("750", "758"),
        pids = listOf(
            PidDefinition(
                id = "sz_bcm_volt",
                name = "Ignition Voltage",
                shortName = "IG Volt",
                command = "221401",
                expectedPrefix = "621401",
                unit = "V",
                minValue = 10.0,
                maxValue = 16.0,
                decimals = 1,
                defaultSelected = true,
                decode = { b -> if (b.size >= 4) b[3] * 0.1 else null }
            ),
            PidDefinition(
                id = "sz_bcm_doors",
                name = "Door Switches",
                shortName = "Doors",
                command = "221402",
                expectedPrefix = "621402",
                unit = "",
                minValue = 0.0,
                maxValue = 1.0,
                decimals = 0,
                defaultSelected = true,
                decode = { b -> if (b.size >= 4) b[3].toDouble() else null },
                formatOverride = { v -> if (v.toInt() == 0) "CLOSED" else "OPEN" }
            ),
            PidDefinition(
                id = "sz_bcm_immo",
                name = "Immobilizer Auth",
                shortName = "Immo",
                command = "221403",
                expectedPrefix = "621403",
                unit = "",
                minValue = 0.0,
                maxValue = 1.0,
                decimals = 0,
                defaultSelected = true,
                decode = { b -> if (b.size >= 4) b[3].toDouble() else null },
                formatOverride = { v -> if (v.toInt() == 1) "OK" else "LOCKED" }
            )
        )
    )

    private val srsEcu = EcuModule(
        id = "sz_can_srs",
        name = "SRS (Airbag)",
        shortName = "SRS",
        description = "Suzuki Supplemental Restraint System (CAN 0x740 -> 0x748)",
        txHeader = "740",
        rxFilter = "748",
        initCommands = canInit("740", "748"),
        pids = listOf(
            PidDefinition(
                id = "sz_srs_lamp",
                name = "SRS Warning Lamp",
                shortName = "SRS Lamp",
                command = "221501",
                expectedPrefix = "621501",
                unit = "",
                minValue = 0.0,
                maxValue = 1.0,
                decimals = 0,
                defaultSelected = true,
                decode = { b -> if (b.size >= 4) b[3].toDouble() else null },
                formatOverride = { v -> if (v.toInt() == 0) "OFF" else "ON" }
            ),
            PidDefinition(
                id = "sz_srs_drv",
                name = "Driver Squib Resistance",
                shortName = "Drv Squib",
                command = "221502",
                expectedPrefix = "621502",
                unit = "Ω",
                minValue = 0.0,
                maxValue = 5.0,
                decimals = 1,
                defaultSelected = true,
                decode = { b -> if (b.size >= 4) b[3] * 0.1 else null }
            ),
            PidDefinition(
                id = "sz_srs_pas",
                name = "Passenger Squib Resistance",
                shortName = "Pas Squib",
                command = "221503",
                expectedPrefix = "621503",
                unit = "Ω",
                minValue = 0.0,
                maxValue = 5.0,
                decimals = 1,
                defaultSelected = true,
                decode = { b -> if (b.size >= 4) b[3] * 0.1 else null }
            )
        )
    )

    private val epsEcu = EcuModule(
        id = "sz_can_eps",
        name = "EPS (Power Steering)",
        shortName = "EPS",
        description = "Suzuki Electric Power Steering (CAN 0x742 -> 0x74A)",
        txHeader = "742",
        rxFilter = "74A",
        initCommands = canInit("742", "74A"),
        pids = listOf(
            PidDefinition(
                id = "sz_eps_torque",
                name = "Steering Torque",
                shortName = "Torque",
                command = "221601",
                expectedPrefix = "621601",
                unit = "Nm",
                minValue = -15.0,
                maxValue = 15.0,
                decimals = 1,
                defaultSelected = true,
                decode = { b -> if (b.size >= 4) (b[3] - 128) * 0.1 else null }
            ),
            PidDefinition(
                id = "sz_eps_current",
                name = "EPS Motor Current",
                shortName = "Motor A",
                command = "221602",
                expectedPrefix = "621602",
                unit = "A",
                minValue = 0.0,
                maxValue = 60.0,
                decimals = 1,
                defaultSelected = true,
                decode = { b -> if (b.size >= 4) b[3].toDouble() else null }
            )
        )
    )

    override val ecus: List<EcuModule> = listOf(ecmEcu, tcmEcu, absEcu, bcmEcu, srsEcu, epsEcu)

    override suspend fun initEcu(session: Elm327Session, ecu: EcuModule): Result<String> {
        return session.runInitSequence(ecu.initCommands)
    }

    override suspend fun readDtcs(session: Elm327Session, ecu: EcuModule): Result<List<DtcCode>> {
        // Primary: UDS Service 0x19 subfunction 0x02 (reportDTCByStatusMask = 0xFF)
        val udsRes = session.sendHex("1902FF", expectedPrefixHex = "5902", timeoutMs = 4500L)
        if (udsRes.isSuccess) {
            return Result.success(DtcDecoder.parseUdsDtcs(udsRes.getOrThrow(), ecu))
        }

        // Fallback for older Suzuki CAN ECMs using Mode 03
        if (ecu.txHeader == "7E0") {
            val mode03 = session.sendHex("03", expectedPrefixHex = "43", timeoutMs = 4000L)
            if (mode03.isSuccess) {
                return Result.success(
                    DtcDecoder.parseObd2Dtcs(mode03.getOrThrow(), 0x43, DtcStatus.STORED, ecu)
                )
            }
        }

        // Fallback for KWP-over-CAN (18 00 FF 00 -> 58)
        val kwpRes = session.sendHex("1800FF00", expectedPrefixHex = "58", timeoutMs = 4000L)
        if (kwpRes.isSuccess) {
            return Result.success(DtcDecoder.parseKwp2000Dtcs(kwpRes.getOrThrow(), ecu))
        }

        val errMsg = udsRes.exceptionOrNull()?.message ?: "Unable to read Suzuki CAN DTCs"
        if (errMsg.contains("NO DATA", ignoreCase = true)) {
            return Result.success(emptyList())
        }
        return Result.failure(IllegalStateException(errMsg))
    }

    override suspend fun clearDtcs(session: Elm327Session, ecu: EcuModule): Result<Boolean> {
        // Primary: UDS ClearDiagnosticInformation (14 FF FF FF -> 54)
        val udsClear = session.sendHex("14FFFFFF", expectedPrefixHex = "54", timeoutMs = 5000L)
        if (udsClear.isSuccess) return Result.success(true)

        // Fallback: KWP Clear (14 FF 00 -> 54)
        val kwpClear = session.sendHex("14FF00", expectedPrefixHex = "54", timeoutMs = 4000L)
        if (kwpClear.isSuccess) return Result.success(true)

        // Fallback for ECM: OBD2 Mode 04
        if (ecu.txHeader == "7E0") {
            val obdClear = session.sendHex("04", expectedPrefixHex = "44", timeoutMs = 4000L)
            if (obdClear.isSuccess) return Result.success(true)
        }

        return Result.failure(udsClear.exceptionOrNull() ?: IllegalStateException("Clear DTC failed"))
    }
}
