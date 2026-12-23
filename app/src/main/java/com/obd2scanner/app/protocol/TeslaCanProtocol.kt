package com.obd2scanner.app.protocol

import com.obd2scanner.app.elm.Elm327Session
import com.obd2scanner.app.elm.ElmResponseParser

/**
 * Tesla Model 3 / Y / S / X Active UDS Diagnostic Protocol (ISO 15765-4 CAN 11-bit 500 kbps).
 *
 * Connects via a Tesla OBD2 diagnostic harness (Model 3/Y rear center console or Model S/X
 * center console diagnostic port) using any Bluetooth Classic, BLE, or Wi-Fi ELM327 / OBDLink adapter.
 *
 * Covers multi-ECU UDS fault reading/clearing (Service 0x19 02 FF / 0x14 FF FF FF) and
 * live EV telemetry across BMS, Drive Inverter, Thermal/Heat Pump, PCS/Charger, and Gateway.
 */
class TeslaCanProtocol : DiagnosticProtocol {

    override val id: String = "tesla_uds_can"
    override val name: String = "Tesla (Model 3/Y/S/X UDS)"
    override val subtitle: String = "CAN 500k UDS • BMS, Drive Inverter, Thermal, PCS, Gateway"
    override val manufacturer: String = "Tesla"
    override val busType: BusType = BusType.CAN_11BIT_500K

    private fun udsCanInit(tx: String, rx: String): List<String> = listOf(
        "ATSP6",          // ISO 15765-4 CAN 11-bit 500 kbps (Tesla Vehicle CAN)
        "ATCAF1",         // CAN Auto Formatting ON
        "ATH0",
        "ATS0",
        "ATSH$tx",        // Physical ECU TX arbitration ID
        "ATCRA$rx",       // Physical ECU RX filter
        "ATFCSH$tx",      // ISO-TP Flow Control TX header
        "ATFCSD300000",   // Flow Control: CTS, BS=0, STmin=0
        "ATFCSM1"
    )

    private val bmsEcu = EcuModule(
        id = "tesla_bms",
        name = "BMS (HV Battery Pack)",
        shortName = "BMS",
        description = "Tesla Battery Management System (CAN 0x732 -> 0x73A)",
        txHeader = "732",
        rxFilter = "73A",
        initCommands = udsCanInit("732", "73A"),
        pids = listOf(
            PidDefinition(
                id = "tesla_hv_volt",
                name = "HV Pack Voltage",
                shortName = "HV Volt",
                command = "222001",
                expectedPrefix = "622001",
                unit = "V",
                minValue = 280.0,
                maxValue = 420.0,
                decimals = 1,
                defaultSelected = true,
                decode = { b -> if (b.size >= 5) ((b[3] * 256) + b[4]) * 0.01 else null }
            ),
            PidDefinition(
                id = "tesla_hv_curr",
                name = "HV Pack Current",
                shortName = "HV Amps",
                command = "222002",
                expectedPrefix = "622002",
                unit = "A",
                minValue = -250.0,
                maxValue = 600.0,
                decimals = 1,
                defaultSelected = true,
                decode = { b ->
                    if (b.size >= 5) {
                        val signed = toSigned16((b[3] shl 8) or b[4])
                        signed * 0.1
                    } else null
                }
            ),
            PidDefinition(
                id = "tesla_soc",
                name = "Battery SOC (Usable)",
                shortName = "SOC",
                command = "222003",
                expectedPrefix = "622003",
                unit = "%",
                minValue = 0.0,
                maxValue = 100.0,
                decimals = 1,
                defaultSelected = true,
                decode = { b -> if (b.size >= 5) ((b[3] * 256) + b[4]) * 0.1 else null }
            ),
            PidDefinition(
                id = "tesla_pack_power",
                name = "HV Pack Power",
                shortName = "Power",
                command = "222004",
                expectedPrefix = "622004",
                unit = "kW",
                minValue = -100.0,
                maxValue = 350.0,
                decimals = 1,
                defaultSelected = true,
                decode = { b ->
                    if (b.size >= 5) toSigned16((b[3] shl 8) or b[4]) * 0.1 else null
                }
            ),
            PidDefinition(
                id = "tesla_cell_min",
                name = "Cell Min Voltage",
                shortName = "Cell Min",
                command = "222005",
                expectedPrefix = "622005",
                unit = "V",
                minValue = 2.8,
                maxValue = 4.25,
                decimals = 3,
                defaultSelected = true,
                decode = { b -> if (b.size >= 5) ((b[3] * 256) + b[4]) * 0.001 else null }
            ),
            PidDefinition(
                id = "tesla_cell_max",
                name = "Cell Max Voltage",
                shortName = "Cell Max",
                command = "222006",
                expectedPrefix = "622006",
                unit = "V",
                minValue = 2.8,
                maxValue = 4.25,
                decimals = 3,
                defaultSelected = true,
                decode = { b -> if (b.size >= 5) ((b[3] * 256) + b[4]) * 0.001 else null }
            ),
            PidDefinition(
                id = "tesla_cell_delta",
                name = "Cell Imbalance",
                shortName = "Cell Δ",
                command = "222007",
                expectedPrefix = "622007",
                unit = "mV",
                minValue = 0.0,
                maxValue = 100.0,
                decimals = 0,
                defaultSelected = true,
                decode = { b -> if (b.size >= 5) ((b[3] * 256) + b[4]).toDouble() else null }
            ),
            PidDefinition(
                id = "tesla_pack_temp",
                name = "HV Pack Temp",
                shortName = "Pack °C",
                command = "222008",
                expectedPrefix = "622008",
                unit = "°C",
                minValue = -20.0,
                maxValue = 65.0,
                decimals = 1,
                defaultSelected = true,
                decode = { b -> if (b.size >= 4) (b[3] - 40.0) else null }
            ),
            PidDefinition(
                id = "tesla_full_pack_kwh",
                name = "Nominal Full Pack",
                shortName = "Full kWh",
                command = "222009",
                expectedPrefix = "622009",
                unit = "kWh",
                minValue = 40.0,
                maxValue = 105.0,
                decimals = 1,
                defaultSelected = false,
                decode = { b -> if (b.size >= 5) ((b[3] * 256) + b[4]) * 0.1 else null }
            ),
            PidDefinition(
                id = "tesla_rem_kwh",
                name = "Nominal Remaining",
                shortName = "Rem kWh",
                command = "22200A",
                expectedPrefix = "62200A",
                unit = "kWh",
                minValue = 0.0,
                maxValue = 105.0,
                decimals = 1,
                defaultSelected = false,
                decode = { b -> if (b.size >= 5) ((b[3] * 256) + b[4]) * 0.1 else null }
            )
        )
    )

    private val driveInverterEcu = EcuModule(
        id = "tesla_di",
        name = "Drive Inverter (Motor)",
        shortName = "Drive",
        description = "Tesla Rear / Front Drive Inverter (CAN 0x733 -> 0x73B)",
        txHeader = "733",
        rxFilter = "73B",
        initCommands = udsCanInit("733", "73B"),
        pids = listOf(
            PidDefinition(
                id = "tesla_di_power",
                name = "Rear Motor Power",
                shortName = "Motor kW",
                command = "222101",
                expectedPrefix = "622101",
                unit = "kW",
                minValue = -80.0,
                maxValue = 280.0,
                decimals = 1,
                defaultSelected = true,
                decode = { b -> if (b.size >= 5) toSigned16((b[3] shl 8) or b[4]) * 0.1 else null }
            ),
            PidDefinition(
                id = "tesla_di_torque",
                name = "Motor Torque",
                shortName = "Torque",
                command = "222102",
                expectedPrefix = "622102",
                unit = "Nm",
                minValue = -200.0,
                maxValue = 500.0,
                decimals = 0,
                defaultSelected = true,
                decode = { b -> if (b.size >= 5) toSigned16((b[3] shl 8) or b[4]).toDouble() else null }
            ),
            PidDefinition(
                id = "tesla_di_inv_temp",
                name = "Inverter Temp",
                shortName = "Inv °C",
                command = "222103",
                expectedPrefix = "622103",
                unit = "°C",
                minValue = 0.0,
                maxValue = 110.0,
                decimals = 0,
                defaultSelected = true,
                decode = { b -> if (b.size >= 4) b[3] - 40.0 else null }
            ),
            PidDefinition(
                id = "tesla_di_stator_temp",
                name = "Stator Temp",
                shortName = "Stator °C",
                command = "222104",
                expectedPrefix = "622104",
                unit = "°C",
                minValue = 0.0,
                maxValue = 160.0,
                decimals = 0,
                defaultSelected = true,
                decode = { b -> if (b.size >= 4) b[3] - 40.0 else null }
            ),
            PidDefinition(
                id = "tesla_di_speed",
                name = "Vehicle Speed",
                shortName = "Speed",
                command = "222105",
                expectedPrefix = "622105",
                unit = "km/h",
                minValue = 0.0,
                maxValue = 260.0,
                decimals = 0,
                defaultSelected = true,
                decode = { b -> if (b.size >= 4) b[3].toDouble() else null }
            ),
            PidDefinition(
                id = "tesla_di_regen_limit",
                name = "Regen Limit",
                shortName = "Regen Max",
                command = "222106",
                expectedPrefix = "622106",
                unit = "kW",
                minValue = 0.0,
                maxValue = 100.0,
                decimals = 1,
                defaultSelected = true,
                decode = { b -> if (b.size >= 4) b[3] * 0.5 else null }
            )
        )
    )

    private val thermalEcu = EcuModule(
        id = "tesla_thermal",
        name = "Thermal / Heat Pump",
        shortName = "Thermal",
        description = "Tesla Octovalve / Superbottle Thermal System (CAN 0x734 -> 0x73C)",
        txHeader = "734",
        rxFilter = "73C",
        initCommands = udsCanInit("734", "73C"),
        pids = listOf(
            PidDefinition(
                id = "tesla_th_batt_in",
                name = "Battery Coolant Inlet",
                shortName = "Batt In",
                command = "222201",
                expectedPrefix = "622201",
                unit = "°C",
                minValue = -10.0,
                maxValue = 65.0,
                decimals = 1,
                defaultSelected = true,
                decode = { b -> if (b.size >= 4) b[3] - 40.0 else null }
            ),
            PidDefinition(
                id = "tesla_th_pt_in",
                name = "Powertrain Coolant",
                shortName = "PT Cool",
                command = "222202",
                expectedPrefix = "622202",
                unit = "°C",
                minValue = -10.0,
                maxValue = 80.0,
                decimals = 1,
                defaultSelected = true,
                decode = { b -> if (b.size >= 4) b[3] - 40.0 else null }
            ),
            PidDefinition(
                id = "tesla_th_cabin",
                name = "Cabin Temperature",
                shortName = "Cabin",
                command = "222203",
                expectedPrefix = "622203",
                unit = "°C",
                minValue = 0.0,
                maxValue = 50.0,
                decimals = 1,
                defaultSelected = true,
                decode = { b -> if (b.size >= 4) (b[3] - 40.0) else null }
            ),
            PidDefinition(
                id = "tesla_th_comp",
                name = "Heat Pump Compressor",
                shortName = "Comp W",
                command = "222204",
                expectedPrefix = "622204",
                unit = "W",
                minValue = 0.0,
                maxValue = 5000.0,
                decimals = 0,
                defaultSelected = true,
                decode = { b -> if (b.size >= 5) ((b[3] * 256) + b[4]).toDouble() else null }
            )
        )
    )

    private val pcsChargerEcu = EcuModule(
        id = "tesla_pcs",
        name = "PCS (Charger & DC-DC)",
        shortName = "PCS",
        description = "Tesla Power Conversion System & LV DC-DC (CAN 0x752 -> 0x75A)",
        txHeader = "752",
        rxFilter = "75A",
        initCommands = udsCanInit("752", "75A"),
        pids = listOf(
            PidDefinition(
                id = "tesla_pcs_lv_volt",
                name = "LV Aux Battery (12V/16V)",
                shortName = "LV Volt",
                command = "222301",
                expectedPrefix = "622301",
                unit = "V",
                minValue = 11.0,
                maxValue = 16.5,
                decimals = 2,
                defaultSelected = true,
                decode = { b -> if (b.size >= 5) ((b[3] * 256) + b[4]) * 0.01 else null }
            ),
            PidDefinition(
                id = "tesla_pcs_ac_volt",
                name = "AC Charge Voltage",
                shortName = "AC Volt",
                command = "222302",
                expectedPrefix = "622302",
                unit = "V",
                minValue = 0.0,
                maxValue = 260.0,
                decimals = 0,
                defaultSelected = true,
                decode = { b -> if (b.size >= 5) ((b[3] * 256) + b[4]).toDouble() else null }
            ),
            PidDefinition(
                id = "tesla_pcs_ac_curr",
                name = "AC Charge Current",
                shortName = "AC Amps",
                command = "222303",
                expectedPrefix = "622303",
                unit = "A",
                minValue = 0.0,
                maxValue = 48.0,
                decimals = 1,
                defaultSelected = true,
                decode = { b -> if (b.size >= 4) b[3] * 0.5 else null }
            ),
            PidDefinition(
                id = "tesla_pcs_chg_kw",
                name = "Charge Power",
                shortName = "Chg kW",
                command = "222304",
                expectedPrefix = "622304",
                unit = "kW",
                minValue = 0.0,
                maxValue = 250.0,
                decimals = 1,
                defaultSelected = true,
                decode = { b -> if (b.size >= 5) ((b[3] * 256) + b[4]) * 0.1 else null }
            )
        )
    )

    private val gatewayEcu = EcuModule(
        id = "tesla_gtw",
        name = "Gateway / VCFRONT",
        shortName = "GTW",
        description = "Tesla Vehicle Controller & Gateway (CAN 0x736 -> 0x73E)",
        txHeader = "736",
        rxFilter = "73E",
        initCommands = udsCanInit("736", "73E"),
        pids = listOf(
            PidDefinition(
                id = "tesla_gtw_odo",
                name = "Odometer",
                shortName = "Odo",
                command = "222401",
                expectedPrefix = "622401",
                unit = "km",
                minValue = 0.0,
                maxValue = 500000.0,
                decimals = 0,
                defaultSelected = true,
                decode = { b ->
                    if (b.size >= 6) ((b[3] shl 16) or (b[4] shl 8) or b[5]).toDouble() else null
                }
            ),
            PidDefinition(
                id = "tesla_gtw_contactor",
                name = "HV Contactors",
                shortName = "HV Relay",
                command = "222402",
                expectedPrefix = "622402",
                unit = "",
                minValue = 0.0,
                maxValue = 1.0,
                decimals = 0,
                defaultSelected = true,
                decode = { b -> if (b.size >= 4) b[3].toDouble() else null },
                formatOverride = { v -> if (v.toInt() == 1) "CLOSED" else "OPEN" }
            )
        )
    )

    override val ecus: List<EcuModule> = listOf(
        bmsEcu,
        driveInverterEcu,
        thermalEcu,
        pcsChargerEcu,
        gatewayEcu
    )

    override suspend fun initEcu(session: Elm327Session, ecu: EcuModule): Result<String> {
        return session.runInitSequence(ecu.initCommands)
    }

    override suspend fun readDtcs(session: Elm327Session, ecu: EcuModule): Result<List<DtcCode>> {
        val udsRes = session.sendHex("1902FF", expectedPrefixHex = "5902", timeoutMs = 4500L)
        if (udsRes.isSuccess) {
            return Result.success(DtcDecoder.parseUdsDtcs(udsRes.getOrThrow(), ecu))
        }
        val msg = udsRes.exceptionOrNull()?.message ?: "Unable to read Tesla UDS DTCs"
        if (msg.contains("NO DATA", ignoreCase = true)) {
            return Result.success(emptyList())
        }
        return Result.failure(IllegalStateException(msg))
    }

    override suspend fun clearDtcs(session: Elm327Session, ecu: EcuModule): Result<Boolean> {
        val clearRes = session.sendHex("14FFFFFF", expectedPrefixHex = "54", timeoutMs = 5000L)
        return clearRes.map { true }
    }

    companion object {
        internal fun toSigned16(unsigned16: Int): Int =
            if (unsigned16 >= 0x8000) unsigned16 - 0x10000 else unsigned16
    }
}

/**
 * Tesla Model 3 / Y Passive CAN Broadcast Protocol ("Scan My Tesla" mode).
 *
 * Uses ELM327 CAN receive filtering (`ATSP6`, `ATH1`, `ATCAF0`, `ATCRA <CAN_ID>`, `ATMA`) to
 * capture real-time 11-bit 500 kbps Tesla Vehicle CAN broadcast frames directly off the bus:
 *  - `0x132` (ID132HVBattAmpVolt): HV Pack Voltage, HV Current, Pack Power
 *  - `0x292` (ID292BMS_socStatus): Usable / UI SOC %
 *  - `0x352` (ID352BMS_energyStatus): Nominal Full Pack kWh & Remaining kWh
 *  - `0x332` (ID332BMS_bmbMinMax): Cell Min/Max Voltage & Cell Delta
 *  - `0x257` (ID257DIspeed): Vehicle Speed
 *  - `0x266` (ID266RearInverterPower): Rear Inverter Power
 *  - `0x2E5` (ID2E5FrontInverterPower): Front Inverter Power (AWD)
 *  - `0x3B6` (ID3B6Odometer): Odometer
 */
class TeslaBroadcastProtocol : DiagnosticProtocol {

    override val id: String = "tesla_can_broadcast"
    override val name: String = "Tesla CAN Bus (Scan My Tesla)"
    override val subtitle: String = "Passive 500k CAN Sniff • 0x132, 0x292, 0x352, 0x332, 0x266"
    override val manufacturer: String = "Tesla"
    override val busType: BusType = BusType.CAN_11BIT_500K

    private val broadcastInit = listOf(
        "ATSP6",   // ISO 15765-4 CAN 11-bit 500 kbps
        "ATCAF0",  // Raw CAN frames (no ISO-TP formatting)
        "ATH1",    // Include 3-hex-digit 11-bit CAN ID header
        "ATS0"
    )

    private val canBusEcu = EcuModule(
        id = "tesla_veh_can",
        name = "Tesla Vehicle CAN (500 kbps)",
        shortName = "VehCAN",
        description = "Passive 11-bit CAN Broadcast Frames (Model 3 / Y / S / X)",
        txHeader = "CAN",
        rxFilter = "FILTERED",
        initCommands = broadcastInit,
        pids = listOf(
            // 0x132: ID132HVBattAmpVolt — bytes 0..1 LE * 0.01V, bytes 2..3 signed LE * 0.1A
            PidDefinition(
                id = "tsla_132_volt",
                name = "HV Pack Voltage (0x132)",
                shortName = "HV Volt",
                command = "132",
                expectedPrefix = "132",
                unit = "V",
                minValue = 280.0,
                maxValue = 420.0,
                decimals = 1,
                defaultSelected = true,
                decode = { d ->
                    if (d.size >= 2) ((d[1] shl 8) or d[0]) * 0.01 else null
                }
            ),
            PidDefinition(
                id = "tsla_132_curr",
                name = "HV Pack Current (0x132)",
                shortName = "HV Amps",
                command = "132",
                expectedPrefix = "132",
                unit = "A",
                minValue = -250.0,
                maxValue = 600.0,
                decimals = 1,
                defaultSelected = true,
                decode = { d ->
                    if (d.size >= 4) TeslaCanProtocol.toSigned16((d[3] shl 8) or d[2]) * 0.1 else null
                }
            ),
            PidDefinition(
                id = "tsla_132_power",
                name = "HV Pack Power (0x132)",
                shortName = "Power",
                command = "132",
                expectedPrefix = "132",
                unit = "kW",
                minValue = -100.0,
                maxValue = 350.0,
                decimals = 1,
                defaultSelected = true,
                decode = { d ->
                    if (d.size >= 4) {
                        val v = ((d[1] shl 8) or d[0]) * 0.01
                        val a = TeslaCanProtocol.toSigned16((d[3] shl 8) or d[2]) * 0.1
                        (v * a) / 1000.0
                    } else null
                }
            ),
            // 0x292: ID292BMS_socStatus — UI SOC in bits 10..19 (10-bit LE * 0.1%)
            PidDefinition(
                id = "tsla_292_soc",
                name = "UI Battery SOC (0x292)",
                shortName = "UI SOC",
                command = "292",
                expectedPrefix = "292",
                unit = "%",
                minValue = 0.0,
                maxValue = 100.0,
                decimals = 1,
                defaultSelected = true,
                decode = { d ->
                    if (d.size >= 3) {
                        val raw10 = ((d[1] shr 2) or ((d[2] and 0x0F) shl 6)) and 0x3FF
                        raw10 * 0.1
                    } else null
                }
            ),
            // 0x352: ID352BMS_energyStatus — Nominal Full Pack (bits 0..10 * 0.1 kWh) & Remaining (bits 11..21 * 0.1 kWh)
            PidDefinition(
                id = "tsla_352_full",
                name = "Full Pack Energy (0x352)",
                shortName = "Full kWh",
                command = "352",
                expectedPrefix = "352",
                unit = "kWh",
                minValue = 40.0,
                maxValue = 105.0,
                decimals = 1,
                defaultSelected = true,
                decode = { d ->
                    if (d.size >= 2) {
                        val fullRaw = (d[0] or ((d[1] and 0x07) shl 8))
                        fullRaw * 0.1
                    } else null
                }
            ),
            PidDefinition(
                id = "tsla_352_rem",
                name = "Energy Remaining (0x352)",
                shortName = "Rem kWh",
                command = "352",
                expectedPrefix = "352",
                unit = "kWh",
                minValue = 0.0,
                maxValue = 105.0,
                decimals = 1,
                defaultSelected = true,
                decode = { d ->
                    if (d.size >= 3) {
                        val remRaw = ((d[1] shr 3) or ((d[2] and 0x3F) shl 5)) and 0x7FF
                        remRaw * 0.1
                    } else null
                }
            ),
            // 0x332: ID332BMS_bmbMinMax — Cell Max/Min voltage (mV) in bytes 2..5 LE
            PidDefinition(
                id = "tsla_332_cell_min",
                name = "Cell Min Volt (0x332)",
                shortName = "Cell Min",
                command = "332",
                expectedPrefix = "332",
                unit = "V",
                minValue = 2.8,
                maxValue = 4.25,
                decimals = 3,
                defaultSelected = true,
                decode = { d ->
                    if (d.size >= 4) ((d[3] shl 8) or d[2]) * 0.001 else null
                }
            ),
            PidDefinition(
                id = "tsla_332_cell_max",
                name = "Cell Max Volt (0x332)",
                shortName = "Cell Max",
                command = "332",
                expectedPrefix = "332",
                unit = "V",
                minValue = 2.8,
                maxValue = 4.25,
                decimals = 3,
                defaultSelected = true,
                decode = { d ->
                    if (d.size >= 6) ((d[5] shl 8) or d[4]) * 0.001 else null
                }
            ),
            // 0x257: ID257DIspeed — Speed (bytes 1..2 bits * 0.08 km/h - 40)
            PidDefinition(
                id = "tsla_257_speed",
                name = "Vehicle Speed (0x257)",
                shortName = "Speed",
                command = "257",
                expectedPrefix = "257",
                unit = "km/h",
                minValue = 0.0,
                maxValue = 260.0,
                decimals = 0,
                defaultSelected = false,
                decode = { d ->
                    if (d.size >= 3) {
                        val raw12 = ((d[1] shr 4) or (d[2] shl 4)) and 0xFFF
                        (raw12 * 0.08 - 40.0).coerceAtLeast(0.0)
                    } else null
                }
            ),
            // 0x266: ID266RearInverterPower — Rear Inverter Power (11-bit signed * 0.5 kW)
            PidDefinition(
                id = "tsla_266_rear_kw",
                name = "Rear Inverter (0x266)",
                shortName = "Rear kW",
                command = "266",
                expectedPrefix = "266",
                unit = "kW",
                minValue = -80.0,
                maxValue = 280.0,
                decimals = 1,
                defaultSelected = false,
                decode = { d ->
                    if (d.size >= 2) {
                        val raw11 = (d[0] or ((d[1] and 0x07) shl 8))
                        val signed11 = if (raw11 >= 1024) raw11 - 2048 else raw11
                        signed11 * 0.5
                    } else null
                }
            ),
            // 0x2E5: ID2E5FrontInverterPower — Front Inverter Power (11-bit signed * 0.5 kW)
            PidDefinition(
                id = "tsla_2e5_front_kw",
                name = "Front Inverter (0x2E5)",
                shortName = "Front kW",
                command = "2E5",
                expectedPrefix = "2E5",
                unit = "kW",
                minValue = -60.0,
                maxValue = 180.0,
                decimals = 1,
                defaultSelected = false,
                decode = { d ->
                    if (d.size >= 2) {
                        val raw11 = (d[0] or ((d[1] and 0x07) shl 8))
                        val signed11 = if (raw11 >= 1024) raw11 - 2048 else raw11
                        signed11 * 0.5
                    } else null
                }
            ),
            // 0x3B6: ID3B6Odometer — 32-bit LE * 0.001 km
            PidDefinition(
                id = "tsla_3b6_odo",
                name = "Odometer (0x3B6)",
                shortName = "Odo",
                command = "3B6",
                expectedPrefix = "3B6",
                unit = "km",
                minValue = 0.0,
                maxValue = 500000.0,
                decimals = 1,
                defaultSelected = false,
                decode = { d ->
                    if (d.size >= 4) {
                        val raw = (d[0].toLong() and 0xFF) or
                            ((d[1].toLong() and 0xFF) shl 8) or
                            ((d[2].toLong() and 0xFF) shl 16) or
                            ((d[3].toLong() and 0xFF) shl 24)
                        raw * 0.001
                    } else null
                }
            )
        )
    )

    override val ecus: List<EcuModule> = listOf(canBusEcu)

    override suspend fun initEcu(session: Elm327Session, ecu: EcuModule): Result<String> {
        return session.runInitSequence(ecu.initCommands)
    }

    override suspend fun readBatchPids(
        session: Elm327Session,
        ecu: EcuModule,
        pids: List<PidDefinition>
    ): List<PidReading> {
        val groupedByCanId = pids.groupBy { it.command.uppercase() }
        val results = mutableListOf<PidReading>()

        for ((canId, groupPids) in groupedByCanId) {
            val payload = captureBroadcastFrame(session, canId) ?: continue
            val now = System.currentTimeMillis()
            for (pid in groupPids) {
                val decoded = pid.decode(payload) ?: continue
                results.add(
                    PidReading(
                        pid = pid,
                        value = decoded,
                        formattedValue = pid.format(decoded),
                        timestampMs = now
                    )
                )
            }
        }
        return results
    }

    override suspend fun readDtcs(session: Elm327Session, ecu: EcuModule): Result<List<DtcCode>> {
        // Temporarily switch to Tesla BMS UDS mode to read faults, then restore broadcast mode
        val uds = TeslaCanProtocol()
        val bms = uds.ecus.first()
        uds.initEcu(session, bms)
        val dtcs = uds.readDtcs(session, bms)
        initEcu(session, ecu)
        return dtcs
    }

    override suspend fun clearDtcs(session: Elm327Session, ecu: EcuModule): Result<Boolean> {
        val uds = TeslaCanProtocol()
        val bms = uds.ecus.first()
        uds.initEcu(session, bms)
        val cleared = uds.clearDtcs(session, bms)
        initEcu(session, ecu)
        return cleared
    }

    private suspend fun captureBroadcastFrame(session: Elm327Session, canId: String): List<Int>? {
        session.sendCommand("ATCRA$canId", timeoutMs = 1500L).getOrNull() ?: return null
        val raw = session.sendCommand("ATMA", timeoutMs = 400L).getOrNull() ?: return null
        // On hardware ELM327, if ATMA didn't return '>' cleanly, send a benign AT to exit monitor mode
        if (!raw.contains('>')) {
            session.sendCommand("", timeoutMs = 500L)
        }
        val lines = ElmResponseParser.cleanLines(raw, "ATMA")
        for (line in lines) {
            val compact = line.replace(" ", "").uppercase()
            if (compact.startsWith(canId) && compact.length >= canId.length + 4) {
                val dataHex = compact.removePrefix(canId)
                val bytes = ElmResponseParser.hexToBytes(dataHex)
                if (bytes.isNotEmpty()) return bytes
            }
        }
        return null
    }
}
