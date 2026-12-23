package com.obd2scanner.app.protocol

import com.obd2scanner.app.elm.Elm327Session

/**
 * SZ Viewer-style Suzuki K-Line diagnostic protocol (ISO 14230-4 KWP2000 / SDL - Suzuki Diagnostic Line).
 *
 * Covers K-Line equipped Suzuki models (~1999–2010: Swift, Jimny JB23/JB43, Grand Vitara,
 * Alto, Wagon R, Ignis, Liana, Carry, Every, Aerio, SX4 early).
 *
 * Uses physical KWP2000 headers `81 <ECU_ADDR> F1`, TesterPresent wakeup keepalive
 * `ATWM 81 <ECU_ADDR> F1 3E`, Fast Init (`ATSP5` + `ATFI`) or 5-Baud Slow Init (`ATSP4` + `ATSI`),
 * batched Mode `21 01`/`21 02` local data block reads, and KWP2000 Mode `18 00 FF 00` / `14 FF 00` DTC commands.
 */
class SuzukiKLineProtocol(
    private val useSlowFiveBaudInit: Boolean = false
) : DiagnosticProtocol {

    override val id: String = if (useSlowFiveBaudInit) "suzuki_kline_5baud" else "suzuki_kline_fast"
    override val name: String = if (useSlowFiveBaudInit) {
        "Suzuki K-Line 5-Baud (SDL)"
    } else {
        "Suzuki K-Line KWP2000 (SZ Viewer)"
    }
    override val subtitle: String = if (useSlowFiveBaudInit) {
        "ISO 14230-4 5-Baud (ATSP4) • Older SDL ECUs"
    } else {
        "ISO 14230-4 Fast Init (ATSP5) • ECM, TCM, ABS, BCM, SRS"
    }
    override val manufacturer: String = "Suzuki"
    override val busType: BusType = if (useSlowFiveBaudInit) {
        BusType.KLINE_KWP_5BAUD
    } else {
        BusType.KLINE_KWP_FAST
    }

    private fun klineInit(ecuAddressHex: String): List<String> = buildList {
        add(if (useSlowFiveBaudInit) "ATSP4" else "ATSP5")
        add("ATH0")
        add("ATS0")
        add("ATST32")                             // 200ms timeout tuned for K-Line
        add("ATSH81${ecuAddressHex}F1")           // KWP2000 physical header: fmt=81, tgt=ECU, src=F1
        add("ATWM81${ecuAddressHex}F13E")         // Keepalive TesterPresent (0x3E)
        if (useSlowFiveBaudInit) {
            add("ATIIA$ecuAddressHex")            // 5-baud ISO init address
            add("ATSI")                           // Slow Init
        } else {
            add("ATFI")                           // Fast Init
        }
        add("1081")                               // KWP2000 StartDiagnosticSession (Standard)
    }

    // Notice how all ECM PIDs in block 2101 share command "2101":
    // DiagnosticProtocol.readBatchPids() sends "2101" ONCE and decodes every sensor in the block!
    private val ecmEcu = EcuModule(
        id = "sz_kline_ecm",
        name = "ECM (K-Line 0x12)",
        shortName = "ECM",
        description = "Suzuki K-Line Engine ECU (Header 81 12 F1)",
        txHeader = "8112F1",
        rxFilter = "12",
        initCommands = klineInit("12"),
        pids = listOf(
            PidDefinition(
                id = "sz_kl_rpm",
                name = "Engine RPM",
                shortName = "RPM",
                command = "2101",
                expectedPrefix = "6101",
                unit = "rpm",
                minValue = 0.0,
                maxValue = 7500.0,
                decimals = 0,
                defaultSelected = true,
                decode = { b -> if (b.size >= 4) ((b[2] * 256) + b[3]).toDouble() else null }
            ),
            PidDefinition(
                id = "sz_kl_ect",
                name = "Coolant Temp",
                shortName = "Coolant",
                command = "2101",
                expectedPrefix = "6101",
                unit = "°C",
                minValue = -20.0,
                maxValue = 130.0,
                decimals = 0,
                defaultSelected = true,
                decode = { b -> if (b.size >= 5) b[4] - 40.0 else null }
            ),
            PidDefinition(
                id = "sz_kl_iat",
                name = "Intake Air Temp",
                shortName = "IAT",
                command = "2101",
                expectedPrefix = "6101",
                unit = "°C",
                minValue = -20.0,
                maxValue = 90.0,
                decimals = 0,
                defaultSelected = true,
                decode = { b -> if (b.size >= 6) b[5] - 40.0 else null }
            ),
            PidDefinition(
                id = "sz_kl_vss",
                name = "Vehicle Speed",
                shortName = "Speed",
                command = "2101",
                expectedPrefix = "6101",
                unit = "km/h",
                minValue = 0.0,
                maxValue = 200.0,
                decimals = 0,
                defaultSelected = true,
                decode = { b -> if (b.size >= 7) b[6].toDouble() else null }
            ),
            PidDefinition(
                id = "sz_kl_tps",
                name = "Throttle Position",
                shortName = "TPS",
                command = "2101",
                expectedPrefix = "6101",
                unit = "%",
                minValue = 0.0,
                maxValue = 100.0,
                decimals = 1,
                defaultSelected = true,
                decode = { b -> if (b.size >= 8) b[7] * 100.0 / 255.0 else null }
            ),
            PidDefinition(
                id = "sz_kl_batt",
                name = "Battery Voltage",
                shortName = "Battery",
                command = "2101",
                expectedPrefix = "6101",
                unit = "V",
                minValue = 10.0,
                maxValue = 16.0,
                decimals = 1,
                defaultSelected = true,
                decode = { b -> if (b.size >= 9) b[8] * 0.1 else null }
            ),
            PidDefinition(
                id = "sz_kl_isc",
                name = "ISC Valve Duty",
                shortName = "ISC",
                command = "2101",
                expectedPrefix = "6101",
                unit = "%",
                minValue = 0.0,
                maxValue = 100.0,
                decimals = 0,
                defaultSelected = true,
                decode = { b -> if (b.size >= 10) b[9].toDouble() else null }
            ),
            PidDefinition(
                id = "sz_kl_adv",
                name = "Ignition Advance",
                shortName = "Timing",
                command = "2101",
                expectedPrefix = "6101",
                unit = "°",
                minValue = -15.0,
                maxValue = 50.0,
                decimals = 1,
                defaultSelected = true,
                decode = { b -> if (b.size >= 11) (b[10] / 2.0) - 64.0 else null }
            ),
            PidDefinition(
                id = "sz_kl_inj",
                name = "Injector Pulse",
                shortName = "Inj PW",
                command = "2102",
                expectedPrefix = "6102",
                unit = "ms",
                minValue = 0.0,
                maxValue = 15.0,
                decimals = 1,
                defaultSelected = false,
                decode = { b -> if (b.size >= 3) b[2] * 0.1 else null }
            ),
            PidDefinition(
                id = "sz_kl_o2",
                name = "O2 Sensor B1S1",
                shortName = "O2 S1",
                command = "2102",
                expectedPrefix = "6102",
                unit = "V",
                minValue = 0.0,
                maxValue = 1.2,
                decimals = 2,
                defaultSelected = false,
                decode = { b -> if (b.size >= 4) b[3] * 0.005 else null }
            )
        )
    )

    private val tcmEcu = EcuModule(
        id = "sz_kline_tcm",
        name = "TCM (K-Line 0x18)",
        shortName = "TCM",
        description = "Suzuki K-Line Automatic Transmission (Header 81 18 F1)",
        txHeader = "8118F1",
        rxFilter = "18",
        initCommands = klineInit("18"),
        pids = listOf(
            PidDefinition(
                id = "sz_kl_atf",
                name = "ATF Temp",
                shortName = "ATF Temp",
                command = "2101",
                expectedPrefix = "6101",
                unit = "°C",
                minValue = 0.0,
                maxValue = 140.0,
                decimals = 0,
                defaultSelected = true,
                decode = { b -> if (b.size >= 3) b[2] - 40.0 else null }
            ),
            PidDefinition(
                id = "sz_kl_gear",
                name = "Gear",
                shortName = "Gear",
                command = "2101",
                expectedPrefix = "6101",
                unit = "",
                minValue = 0.0,
                maxValue = 5.0,
                decimals = 0,
                defaultSelected = true,
                decode = { b -> if (b.size >= 4) b[3].toDouble() else null },
                formatOverride = { v -> if (v.toInt() == 0) "N/P" else "G${v.toInt()}" }
            ),
            PidDefinition(
                id = "sz_kl_out_rpm",
                name = "Output Shaft Speed",
                shortName = "Out RPM",
                command = "2101",
                expectedPrefix = "6101",
                unit = "rpm",
                minValue = 0.0,
                maxValue = 6000.0,
                decimals = 0,
                defaultSelected = true,
                decode = { b -> if (b.size >= 6) ((b[4] * 256) + b[5]).toDouble() else null }
            )
        )
    )

    private val absEcu = EcuModule(
        id = "sz_kline_abs",
        name = "ABS (K-Line 0x28)",
        shortName = "ABS",
        description = "Suzuki K-Line ABS Module (Header 81 28 F1)",
        txHeader = "8128F1",
        rxFilter = "28",
        initCommands = klineInit("28"),
        pids = listOf(
            PidDefinition(
                id = "sz_kl_abs_fl", name = "Wheel FL", shortName = "WSS FL",
                command = "2101", expectedPrefix = "6101", unit = "km/h",
                minValue = 0.0, maxValue = 200.0, decimals = 0, defaultSelected = true,
                decode = { b -> if (b.size >= 3) b[2].toDouble() else null }
            ),
            PidDefinition(
                id = "sz_kl_abs_fr", name = "Wheel FR", shortName = "WSS FR",
                command = "2101", expectedPrefix = "6101", unit = "km/h",
                minValue = 0.0, maxValue = 200.0, decimals = 0, defaultSelected = true,
                decode = { b -> if (b.size >= 4) b[3].toDouble() else null }
            ),
            PidDefinition(
                id = "sz_kl_abs_rl", name = "Wheel RL", shortName = "WSS RL",
                command = "2101", expectedPrefix = "6101", unit = "km/h",
                minValue = 0.0, maxValue = 200.0, decimals = 0, defaultSelected = true,
                decode = { b -> if (b.size >= 5) b[4].toDouble() else null }
            ),
            PidDefinition(
                id = "sz_kl_abs_rr", name = "Wheel RR", shortName = "WSS RR",
                command = "2101", expectedPrefix = "6101", unit = "km/h",
                minValue = 0.0, maxValue = 200.0, decimals = 0, defaultSelected = true,
                decode = { b -> if (b.size >= 6) b[5].toDouble() else null }
            )
        )
    )

    private val bcmEcu = EcuModule(
        id = "sz_kline_bcm",
        name = "BCM / Immo (K-Line 0x40)",
        shortName = "BCM",
        description = "Suzuki K-Line Body / Immobilizer (Header 81 40 F1)",
        txHeader = "8140F1",
        rxFilter = "40",
        initCommands = klineInit("40"),
        pids = listOf(
            PidDefinition(
                id = "sz_kl_bcm_v", name = "BCM Voltage", shortName = "BCM V",
                command = "2101", expectedPrefix = "6101", unit = "V",
                minValue = 10.0, maxValue = 16.0, decimals = 1, defaultSelected = true,
                decode = { b -> if (b.size >= 3) b[2] * 0.1 else null }
            ),
            PidDefinition(
                id = "sz_kl_bcm_immo", name = "Immobilizer", shortName = "Immo",
                command = "2101", expectedPrefix = "6101", unit = "",
                minValue = 0.0, maxValue = 1.0, decimals = 0, defaultSelected = true,
                decode = { b -> if (b.size >= 5) b[4].toDouble() else null },
                formatOverride = { v -> if (v.toInt() == 1) "OK" else "LOCKED" }
            )
        )
    )

    private val srsEcu = EcuModule(
        id = "sz_kline_srs",
        name = "SRS Airbag (K-Line 0x58)",
        shortName = "SRS",
        description = "Suzuki K-Line Airbag Module (Header 81 58 F1)",
        txHeader = "8158F1",
        rxFilter = "58",
        initCommands = klineInit("58"),
        pids = listOf(
            PidDefinition(
                id = "sz_kl_srs_lamp", name = "Airbag Lamp", shortName = "SRS Lamp",
                command = "2101", expectedPrefix = "6101", unit = "",
                minValue = 0.0, maxValue = 1.0, decimals = 0, defaultSelected = true,
                decode = { b -> if (b.size >= 3) b[2].toDouble() else null },
                formatOverride = { v -> if (v.toInt() == 0) "OFF" else "ON" }
            ),
            PidDefinition(
                id = "sz_kl_srs_drv", name = "Driver Squib", shortName = "Drv Ω",
                command = "2101", expectedPrefix = "6101", unit = "Ω",
                minValue = 0.0, maxValue = 5.0, decimals = 1, defaultSelected = true,
                decode = { b -> if (b.size >= 4) b[3] * 0.1 else null }
            )
        )
    )

    override val ecus: List<EcuModule> = listOf(ecmEcu, tcmEcu, absEcu, bcmEcu, srsEcu)

    override suspend fun initEcu(session: Elm327Session, ecu: EcuModule): Result<String> {
        return session.runInitSequence(ecu.initCommands)
    }

    override suspend fun readDtcs(session: Elm327Session, ecu: EcuModule): Result<List<DtcCode>> {
        // KWP2000 ReadDTCByStatus (18 00 FF 00 -> 58 <count> <hi> <lo> <status>...)
        val res = session.sendHex("1800FF00", expectedPrefixHex = "58", timeoutMs = 4500L)
        if (res.isSuccess) {
            return Result.success(DtcDecoder.parseKwp2000Dtcs(res.getOrThrow(), ecu))
        }
        val msg = res.exceptionOrNull()?.message ?: "Unable to read K-Line DTCs"
        if (msg.contains("NO DATA", ignoreCase = true)) {
            return Result.success(emptyList())
        }
        return Result.failure(IllegalStateException(msg))
    }

    override suspend fun clearDtcs(session: Elm327Session, ecu: EcuModule): Result<Boolean> {
        // KWP2000 ClearDiagnosticInformation (14 FF 00 -> 54)
        val res = session.sendHex("14FF00", expectedPrefixHex = "54", timeoutMs = 5000L)
        return res.map { true }
    }
}
