package com.obd2scanner.app.transport

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.sin

/**
 * Built-in ELM327 v1.5 + multi-ECU vehicle simulator.
 * Supports:
 *  - Standard OBD2 (Mode 01 live PIDs, Mode 03/07/0A DTCs, Mode 04 Clear, Mode 09 VIN)
 *  - Suzuki CAN (ISO 15765-4, ATSP6): ECM (7E0), TCM (7E1), ABS/ESP (7D0), BCM (750), SRS (740), EPS (742)
 *    with UDS 19 02 / 14 FF FF FF DTCs and Mode 21/22 extended PIDs
 *  - Suzuki K-Line (KWP2000 / SDL, ATSP5 / ATSP4): ECM (12), TCM (18), ABS (28), BCM (40), SRS (58)
 *    with KWP2000 Mode 18 / Mode 14 DTCs and Mode 21 data blocks
 */
class SimulatedElm327Transport(
    private val simulatedLatencyMs: Long = 25L
) : ObdTransport {

    override val type: TransportType = TransportType.SIMULATOR
    override val displayName: String = "ELM327 Simulator (OBD2 / Suzuki / Tesla)"

    private val _state = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
    override val state: StateFlow<ConnectionState> = _state.asStateFlow()

    private var protocolCode: String = "0"
    private var txHeader: String = "7DF"
    private var rxFilter: String = ""
    private var headersOn: Boolean = false
    private var spacesOn: Boolean = true
    private var echoOn: Boolean = true
    private val startTimeMs = System.currentTimeMillis()

    // Mutable simulated DTC tables so Clear Codes actually clears them!
    private val obdStoredDtcs = mutableListOf("0300", "0171") // P0300, P0171
    private val obdPendingDtcs = mutableListOf("0420")        // P0420
    private val obdPermanentDtcs = mutableListOf("0171")

    // Suzuki CAN UDS DTCs (3-byte DTC + 1-byte status: 0x09 = testFailed|confirmed, 0x04 = pending)
    private val suzukiCanDtcs = mutableMapOf(
        "7E0" to mutableListOf("03000009", "14500009", "04200004"), // P0300, P1450, P0420(pending)
        "7E1" to mutableListOf("17000009"),                         // P1700
        "7D0" to mutableListOf("50280009", "50150004"),             // C1028, C1015
        "750" to mutableListOf("91420009"),                         // B1142
        "740" to mutableListOf(),                                   // SRS clean
        "742" to mutableListOf("55100009")                          // C1510 EPS
    )

    // Suzuki K-Line KWP2000 DTCs (2-byte DTC + 1-byte status)
    private val suzukiKLineDtcs = mutableMapOf(
        "12" to mutableListOf("0135E0", "151060"),  // P0135, P1510
        "18" to mutableListOf("0705E0"),            // P0705
        "28" to mutableListOf("5025E0"),            // C1025
        "40" to mutableListOf("9614E0"),            // B1614
        "58" to mutableListOf()                     // SRS clean
    )

    // Tesla CAN UDS DTCs (3-byte DTC + 1-byte status)
    private val teslaCanDtcs = mutableMapOf(
        "732" to mutableListOf("1B000004", "0A7F0009"),             // P1B00 (pending), P0A7F (BMS_a066)
        "733" to mutableListOf("1A100009"),                         // P1A10 (DI_a138)
        "734" to mutableListOf("1A220004"),                         // P1A22 (Octovalve)
        "752" to mutableListOf(),                                   // PCS clean
        "736" to mutableListOf("C1110004")                          // U0111 (pending)
    )

    override suspend fun connect() {
        _state.value = ConnectionState.Connecting(displayName)
        if (simulatedLatencyMs > 0) delay(simulatedLatencyMs * 4)
        _state.value = ConnectionState.Connected(displayName, type)
    }

    override suspend fun disconnect() {
        _state.value = ConnectionState.Disconnected
    }

    fun resetSimulatedFaults() {
        obdStoredDtcs.clear(); obdStoredDtcs.addAll(listOf("0300", "0171"))
        obdPendingDtcs.clear(); obdPendingDtcs.addAll(listOf("0420"))
        obdPermanentDtcs.clear(); obdPermanentDtcs.addAll(listOf("0171"))
        suzukiCanDtcs["7E0"] = mutableListOf("03000009", "14500009", "04200004")
        suzukiCanDtcs["7E1"] = mutableListOf("17000009")
        suzukiCanDtcs["7D0"] = mutableListOf("50280009", "50150004")
        suzukiCanDtcs["750"] = mutableListOf("91420009")
        suzukiCanDtcs["742"] = mutableListOf("55100009")
        suzukiKLineDtcs["12"] = mutableListOf("0135E0", "151060")
        suzukiKLineDtcs["18"] = mutableListOf("0705E0")
        suzukiKLineDtcs["28"] = mutableListOf("5025E0")
        suzukiKLineDtcs["40"] = mutableListOf("9614E0")
        teslaCanDtcs["732"] = mutableListOf("1B000004", "0A7F0009")
        teslaCanDtcs["733"] = mutableListOf("1A100009")
        teslaCanDtcs["734"] = mutableListOf("1A220004")
        teslaCanDtcs["752"] = mutableListOf()
        teslaCanDtcs["736"] = mutableListOf("C1110004")
    }

    override suspend fun sendRaw(command: String, timeoutMs: Long): String {
        if (simulatedLatencyMs > 0) delay(simulatedLatencyMs)
        val rawCmd = command.trim().uppercase()
        val compact = rawCmd.replace(" ", "")

        val body = when {
            compact.startsWith("AT") -> handleAtCommand(compact)
            else -> handleObdCommand(compact)
        }
        return "$body\r\r>"
    }

    private fun handleAtCommand(cmd: String): String = when {
        cmd == "ATZ" -> {
            protocolCode = "0"
            txHeader = "7DF"
            rxFilter = ""
            headersOn = false
            spacesOn = true
            echoOn = true
            "ELM327 v1.5"
        }
        cmd == "ATI" -> "ELM327 v1.5"
        cmd == "ATE0" -> { echoOn = false; "OK" }
        cmd == "ATE1" -> { echoOn = true; "OK" }
        cmd == "ATL0" || cmd == "ATL1" -> "OK"
        cmd == "ATS0" -> { spacesOn = false; "OK" }
        cmd == "ATS1" -> { spacesOn = true; "OK" }
        cmd == "ATH0" -> { headersOn = false; "OK" }
        cmd == "ATH1" -> { headersOn = true; "OK" }
        cmd == "ATAT0" || cmd == "ATAT1" || cmd == "ATAT2" -> "OK"
        cmd == "ATAL" || cmd == "ATCAF1" || cmd == "ATCAF0" -> "OK"
        cmd == "ATD" -> { protocolCode = "0"; txHeader = "7DF"; rxFilter = ""; "OK" }
        cmd == "ATFI" || cmd == "ATSI" -> "BUS INIT: OK"
        cmd == "ATRV" -> {
            val v = 13.8 + 0.3 * sin(elapsedSec() * 0.7)
            String.format("%.1fV", v)
        }
        cmd == "ATDP" -> when (protocolCode) {
            "6" -> "ISO 15765-4 (CAN 11/500)"
            "5" -> "ISO 14230-4 (KWP FAST)"
            "4" -> "ISO 14230-4 (KWP 5BAUD)"
            "3" -> "ISO 9141-2"
            else -> "AUTO, ISO 15765-4 (CAN 11/500)"
        }
        cmd == "ATDPN" -> "A$protocolCode"
        cmd.startsWith("ATSP") -> {
            protocolCode = cmd.removePrefix("ATSP").ifEmpty { "0" }
            "OK"
        }
        cmd.startsWith("ATSH") -> {
            txHeader = cmd.removePrefix("ATSH")
            "OK"
        }
        cmd.startsWith("ATCRA") -> {
            rxFilter = cmd.removePrefix("ATCRA")
            "OK"
        }
        cmd == "ATMA" -> handleTeslaCanBroadcast(elapsedSec())
        cmd.startsWith("ATST") || cmd.startsWith("ATWM") || cmd.startsWith("ATIIA") ||
            cmd.startsWith("ATFCSH") || cmd.startsWith("ATFCSD") || cmd.startsWith("ATFCSM") ||
            cmd.startsWith("ATSW") || cmd.startsWith("ATKW") -> "OK"
        else -> "?"
    }

    private fun handleObdCommand(cmd: String): String {
        val t = elapsedSec()
        val isKLine = protocolCode == "5" || protocolCode == "4" || protocolCode == "3" || txHeader.length == 6
        if (isKLine) {
            return handleSuzukiKLineCommand(cmd, t)
        }
        // Check if directed to a Tesla UDS ECU
        if (txHeader in setOf("732", "733", "734", "752", "736")) {
            val teslaResp = handleTeslaUdsCommand(cmd, t)
            if (teslaResp != null) return teslaResp
        }
        // Check if directed to a specific Suzuki CAN ECU
        if (txHeader in setOf("7E0", "7E1", "7D0", "760", "750", "740", "742")) {
            val suzukiResp = handleSuzukiCanCommand(cmd, t)
            if (suzukiResp != null) return suzukiResp
        }
        return handleStandardObd2(cmd, t)
    }

    private fun handleStandardObd2(cmd: String, t: Double): String = when (cmd) {
        "0100" -> formatHex("41 00 BE 3F A8 13")
        "0101" -> {
            val count = obdStoredDtcs.size
            val milByte = if (count > 0) (0x80 or count) else 0x00
            formatHex("41 01 %02X 07 65 00".format(milByte))
        }
        "0104" -> formatHex("41 04 %02X".format(((28 + 18 * sin(t * 0.6)) * 2.55).toInt().coerceIn(0, 255))) // Engine Load %
        "0105" -> formatHex("41 05 %02X".format((87 + 3 * sin(t * 0.2) + 40).toInt()))                        // Coolant Temp C
        "0106" -> formatHex("41 06 %02X".format(((1.5 * sin(t * 0.9) + 100.0) * 1.28).toInt()))              // STFT %
        "0107" -> formatHex("41 07 %02X".format(((2.3 + 100.0) * 1.28).toInt()))                             // LTFT %
        "010B" -> formatHex("41 0B %02X".format((36 + 22 * sin(t * 0.8)).toInt().coerceIn(20, 105)))         // MAP kPa
        "010C" -> {
            val rpm = (1850 + 950 * sin(t * 0.75)).toInt().coerceIn(720, 6200)
            val raw = rpm * 4
            formatHex("41 0C %02X %02X".format((raw shr 8) and 0xFF, raw and 0xFF))
        }
        "010D" -> formatHex("41 0D %02X".format((54 + 26 * sin(t * 0.5)).toInt().coerceIn(0, 140)))          // Speed km/h
        "010E" -> formatHex("41 0E %02X".format(((16.5 + 8 * sin(t * 0.7) + 64) * 2).toInt()))               // Timing Advance
        "010F" -> formatHex("41 0F %02X".format((29 + 2 * sin(t * 0.15) + 40).toInt()))                      // Intake Air Temp
        "0110" -> {
            val maf = ((14.2 + 8.5 * sin(t * 0.75)) * 100).toInt().coerceAtLeast(250)
            formatHex("41 10 %02X %02X".format((maf shr 8) and 0xFF, maf and 0xFF))
        }
        "0111" -> formatHex("41 11 %02X".format(((24 + 18 * sin(t * 0.75)) * 2.55).toInt().coerceIn(0, 255))) // Throttle %
        "0114" -> formatHex("41 14 %02X 80".format(((0.45 + 0.35 * sin(t * 2.1)) / 0.005).toInt().coerceIn(10, 190)))
        "011F" -> {
            val runtime = (340 + t.toInt()).coerceAtMost(65535)
            formatHex("41 1F %02X %02X".format((runtime shr 8) and 0xFF, runtime and 0xFF))
        }
        "012F" -> formatHex("41 2F %02X".format((68 * 2.55).toInt()))                                        // Fuel Level 68%
        "0133" -> formatHex("41 33 %02X".format(101))                                                        // Barometric 101 kPa
        "0142" -> {
            val mv = (14050 + (220 * sin(t * 0.4)).toInt())
            formatHex("41 42 %02X %02X".format((mv shr 8) and 0xFF, mv and 0xFF))
        }
        "0146" -> formatHex("41 46 %02X".format(22 + 40))                                                    // Ambient 22 C
        "03" -> encodeObdDtcs("43", obdStoredDtcs)
        "07" -> encodeObdDtcs("47", obdPendingDtcs)
        "0A" -> encodeObdDtcs("4A", obdPermanentDtcs)
        "04" -> {
            obdStoredDtcs.clear()
            obdPendingDtcs.clear()
            formatHex("44")
        }
        "0902" -> {
            // VIN: JS2ZC33S0K6100428 (Suzuki Swift Sport ZC33S) as ISO-TP multi-frame
            "014\r0: 49 02 01 4A 53 32\r1: 5A 43 33 33 53 30 4B\r2: 36 31 30 30 34 32 38"
        }
        else -> "NO DATA"
    }

    private fun handleSuzukiCanCommand(cmd: String, t: Double): String? {
        val ecuKey = if (txHeader == "760") "7D0" else txHeader
        // UDS ReadDTCInformation (19 02 FF)
        if (cmd.startsWith("1902")) {
            val dtcs = suzukiCanDtcs[ecuKey].orEmpty()
            if (dtcs.isEmpty()) return formatHex("59 02 FF")
            val payloadBytes = mutableListOf("59", "02", "FF")
            dtcs.forEach { entry ->
                payloadBytes.add(entry.substring(0, 2))
                payloadBytes.add(entry.substring(2, 4))
                payloadBytes.add(entry.substring(4, 6))
                payloadBytes.add(entry.substring(6, 8))
            }
            return formatMultiFrameIfNeeded(payloadBytes)
        }
        // UDS ClearDiagnosticInformation (14 FF FF FF)
        if (cmd.startsWith("14")) {
            suzukiCanDtcs[ecuKey]?.clear()
            if (ecuKey == "7E0") {
                obdStoredDtcs.clear()
                obdPendingDtcs.clear()
            }
            return formatHex("54")
        }
        // UDS Tester Present / Session Control
        if (cmd == "3E00" || cmd == "3E") return formatHex("7E 00")
        if (cmd.startsWith("10")) return formatHex("50 ${cmd.drop(2)} 00 32 01 F4")

        // ECU-specific Suzuki Mode 21 / Mode 22 PIDs
        return when (ecuKey) {
            "7E0" -> when (cmd) {
                "2101" -> { // Composite ECM snapshot or individual PIDs
                    val rpm = (1650 + 700 * sin(t * 0.7)).toInt()
                    val vvt = (14 + 10 * sin(t * 0.9)).toInt().coerceIn(0, 45)
                    val inj = (24 + 12 * sin(t * 0.8)).toInt().coerceIn(10, 90) // x0.1 ms
                    val knock = (if (sin(t * 1.4) > 0.7) 4 else 0)               // x0.5 deg
                    formatHex("61 01 %02X %02X %02X %02X %02X".format(
                        (rpm shr 8) and 0xFF, rpm and 0xFF, vvt, inj, knock
                    ))
                }
                "221101" -> formatHex("62 11 01 %02X".format((12 + 11 * sin(t * 0.9)).toInt().coerceIn(0, 50))) // VVT Intake
                "221102" -> formatHex("62 11 02 %02X".format((26 + 14 * sin(t * 0.75)).toInt().coerceIn(12, 120))) // Inj PW
                "221103" -> formatHex("62 11 03 %02X".format((if (sin(t * 1.2) > 0.6) 5 else 0))) // Knock Retard
                "221104" -> formatHex("62 11 04 %02X %02X".format(0x02, 0xEE)) // Target Idle 750 RPM
                "221105" -> formatHex("62 11 05 %02X".format((32 + 12 * sin(t * 0.5)).toInt())) // ISC Duty
                "221106" -> formatHex("62 11 06 %02X".format(if (sin(t * 0.3) > 0) 0x01 else 0x00)) // Fan State
                else -> null
            }
            "7E1" -> when (cmd) {
                "2101", "221201" -> formatHex( // ATF Temp C (A - 40)
                    (if (cmd.startsWith("22")) "62 12 01 " else "61 01 ") + "%02X".format(74 + 40 + (3 * sin(t * 0.2)).toInt())
                )
                "221202" -> formatHex("62 12 02 %02X".format(3 + (sin(t * 0.4) > 0.3).compareTo(false))) // Gear 3/4
                "221203" -> {
                    val trpm = (1820 + 600 * sin(t * 0.6)).toInt()
                    formatHex("62 12 03 %02X %02X".format((trpm shr 8) and 0xFF, trpm and 0xFF))
                }
                "221204" -> formatHex("62 12 04 %02X".format(if (sin(t * 0.4) > 0) 0x01 else 0x00)) // Lockup
                else -> "NO DATA"
            }
            "7D0" -> {
                val baseSpeed = (52 + 20 * sin(t * 0.5)).coerceAtLeast(0.0)
                when (cmd) {
                    "2101" -> { // 4 wheel speeds x0.5 km/h
                        val fl = (baseSpeed * 2).toInt()
                        val fr = ((baseSpeed + 0.3) * 2).toInt()
                        val rl = ((baseSpeed - 0.2) * 2).toInt()
                        val rr = (baseSpeed * 2).toInt()
                        formatHex("61 01 %02X %02X %02X %02X".format(fl, fr, rl, rr))
                    }
                    "221301" -> formatHex("62 13 01 %02X".format((baseSpeed * 2).toInt()))
                    "221302" -> formatHex("62 13 02 %02X".format(((baseSpeed + 0.4) * 2).toInt()))
                    "221303" -> formatHex("62 13 03 %02X".format(((baseSpeed - 0.3) * 2).toInt()))
                    "221304" -> formatHex("62 13 04 %02X".format((baseSpeed * 2).toInt()))
                    "221305" -> formatHex("62 13 05 %02X".format((12 + 10 * sin(t * 0.8)).toInt().coerceIn(0, 120))) // Brake bar
                    "221306" -> formatHex("62 13 06 %02X".format((128 + 25 * sin(t * 0.6)).toInt())) // Steering angle
                    else -> "NO DATA"
                }
            }
            "750" -> when (cmd) {
                "221401" -> formatHex("62 14 01 %02X".format(139)) // Ignition 13.9V
                "221402" -> formatHex("62 14 02 00")               // All doors closed
                "221403" -> formatHex("62 14 03 01")               // Immobilizer Authenticated
                else -> "NO DATA"
            }
            "740" -> when (cmd) {
                "221501" -> formatHex("62 15 01 00")               // SRS Lamp OFF
                "221502" -> formatHex("62 15 02 %02X".format(22))  // Driver Squib 2.2 Ohm
                "221503" -> formatHex("62 15 03 %02X".format(23))  // Passenger Squib 2.3 Ohm
                else -> "NO DATA"
            }
            "742" -> when (cmd) {
                "221601" -> formatHex("62 16 01 %02X".format((128 + 16 * sin(t * 0.9)).toInt())) // Steering torque
                "221602" -> formatHex("62 16 02 %02X".format((8 + 6 * sin(t * 0.9)).toInt().coerceIn(0, 60))) // EPS current
                else -> "NO DATA"
            }
            else -> null
        }
    }

    private fun handleSuzukiKLineCommand(cmd: String, t: Double): String {
        // Extract target ECU address from 3-byte KWP2000 header (e.g., 8112F1 -> 12)
        val ecuAddr = if (txHeader.length == 6) txHeader.substring(2, 4) else "12"

        // KWP2000 StartDiagnosticSession (10 81) / TesterPresent (3E)
        if (cmd.startsWith("10")) return formatHex("50 ${cmd.drop(2)}")
        if (cmd == "3E") return formatHex("7E")

        // KWP2000 ReadDTCByStatus (18 00 FF 00)
        if (cmd.startsWith("18")) {
            val dtcs = suzukiKLineDtcs[ecuAddr].orEmpty()
            val bytes = mutableListOf("58", "%02X".format(dtcs.size))
            dtcs.forEach { d ->
                bytes.add(d.substring(0, 2))
                bytes.add(d.substring(2, 4))
                bytes.add(d.substring(4, 6))
            }
            return formatHex(bytes.joinToString(" "))
        }

        // KWP2000 ClearDiagnosticInformation (14 FF 00)
        if (cmd.startsWith("14")) {
            suzukiKLineDtcs[ecuAddr]?.clear()
            return formatHex("54 FF 00")
        }

        // Suzuki KWP2000 Mode 21 Local Identifier blocks (SZ Viewer K-Line style)
        return when (ecuAddr) {
            "12" -> when (cmd) { // K-Line ECM
                "2101" -> {
                    val rpm = (1150 + 550 * sin(t * 0.7)).toInt()
                    val coolant = (84 + 40 + (2 * sin(t * 0.2)).toInt())
                    val iat = (28 + 40)
                    val speed = (38 + 18 * sin(t * 0.45)).toInt().coerceIn(0, 120)
                    val tps = ((19 + 14 * sin(t * 0.7)) * 2.55).toInt().coerceIn(0, 255)
                    val batt = (138 + (3 * sin(t * 0.3)).toInt())
                    val isc = (38 + 8 * sin(t * 0.6)).toInt()
                    val adv = ((14 + 5 * sin(t * 0.7) + 64) * 2).toInt()
                    // 61 01 [RPM_H] [RPM_L] [ECT] [IAT] [VSS] [TPS] [BATT*10] [ISC] [ADV]
                    formatHex("61 01 %02X %02X %02X %02X %02X %02X %02X %02X %02X".format(
                        (rpm shr 8) and 0xFF, rpm and 0xFF, coolant, iat, speed, tps, batt, isc, adv
                    ))
                }
                "2102" -> {
                    val inj = (28 + 9 * sin(t * 0.7)).toInt()
                    val o2 = (92 + 60 * sin(t * 2.0)).toInt().coerceIn(10, 180)
                    formatHex("61 02 %02X %02X 01 00".format(inj, o2))
                }
                else -> "NO DATA"
            }
            "18" -> when (cmd) { // K-Line TCM
                "2101" -> {
                    val atf = 71 + 40 + (2 * sin(t * 0.2)).toInt()
                    val gear = 3
                    val outRpm = (1500 + 400 * sin(t * 0.5)).toInt()
                    formatHex("61 01 %02X %02X %02X %02X".format(
                        atf, gear, (outRpm shr 8) and 0xFF, outRpm and 0xFF
                    ))
                }
                else -> "NO DATA"
            }
            "28" -> when (cmd) { // K-Line ABS
                "2101" -> {
                    val spd = (40 + 16 * sin(t * 0.5)).toInt().coerceAtLeast(0)
                    formatHex("61 01 %02X %02X %02X %02X".format(spd, spd, spd, spd))
                }
                else -> "NO DATA"
            }
            "40" -> when (cmd) { // K-Line BCM
                "2101" -> formatHex("61 01 8A 00 01") // 13.8V, doors closed, immo ok
                else -> "NO DATA"
            }
            "58" -> when (cmd) { // K-Line SRS
                "2101" -> formatHex("61 01 00 16 17") // lamp off, 2.2 ohm, 2.3 ohm
                else -> "NO DATA"
            }
            else -> "NO DATA"
        }
    }

    private fun handleTeslaUdsCommand(cmd: String, t: Double): String? {
        if (cmd.startsWith("1902")) {
            val dtcs = teslaCanDtcs[txHeader].orEmpty()
            if (dtcs.isEmpty()) return formatHex("59 02 FF")
            val payloadBytes = mutableListOf("59", "02", "FF")
            dtcs.forEach { entry ->
                payloadBytes.add(entry.substring(0, 2))
                payloadBytes.add(entry.substring(2, 4))
                payloadBytes.add(entry.substring(4, 6))
                payloadBytes.add(entry.substring(6, 8))
            }
            return formatMultiFrameIfNeeded(payloadBytes)
        }
        if (cmd.startsWith("14")) {
            teslaCanDtcs[txHeader]?.clear()
            return formatHex("54")
        }
        if (cmd == "3E00" || cmd == "3E") return formatHex("7E 00")

        val hvVolts = 368.4 + 4.2 * sin(t * 0.4)
        val hvAmps = 48.0 + 36.0 * sin(t * 0.7) // positive discharge, negative regen
        val powerKw = (hvVolts * hvAmps) / 1000.0
        val soc = (78.4 - 0.02 * (t % 60)).coerceIn(5.0, 100.0)

        return when (txHeader) {
            "732" -> when (cmd) { // BMS
                "222001" -> {
                    val vRaw = (hvVolts * 100).toInt()
                    formatHex("62 20 01 %02X %02X".format((vRaw shr 8) and 0xFF, vRaw and 0xFF))
                }
                "222002" -> {
                    val aRaw = (hvAmps * 10).toInt() and 0xFFFF
                    formatHex("62 20 02 %02X %02X".format((aRaw shr 8) and 0xFF, aRaw and 0xFF))
                }
                "222003" -> {
                    val sRaw = (soc * 10).toInt()
                    formatHex("62 20 03 %02X %02X".format((sRaw shr 8) and 0xFF, sRaw and 0xFF))
                }
                "222004" -> {
                    val pRaw = (powerKw * 10).toInt() and 0xFFFF
                    formatHex("62 20 04 %02X %02X".format((pRaw shr 8) and 0xFF, pRaw and 0xFF))
                }
                "222005" -> { // Cell Min 3.812V -> 3812 mV
                    val mv = (3812 + (8 * sin(t * 0.5)).toInt())
                    formatHex("62 20 05 %02X %02X".format((mv shr 8) and 0xFF, mv and 0xFF))
                }
                "222006" -> { // Cell Max 3.822V -> 3822 mV
                    val mv = (3822 + (8 * sin(t * 0.5)).toInt())
                    formatHex("62 20 06 %02X %02X".format((mv shr 8) and 0xFF, mv and 0xFF))
                }
                "222007" -> formatHex("62 20 07 00 0A") // 10 mV delta
                "222008" -> formatHex("62 20 08 %02X".format((29 + 2 * sin(t * 0.2) + 40).toInt()))
                "222009" -> formatHex("62 20 09 %02X %02X".format((752 shr 8) and 0xFF, 752 and 0xFF)) // 75.2 kWh
                "22200A" -> formatHex("62 20 0A %02X %02X".format((589 shr 8) and 0xFF, 589 and 0xFF)) // 58.9 kWh
                else -> "NO DATA"
            }
            "733" -> when (cmd) { // Drive Inverter
                "222101" -> {
                    val kw = (powerKw * 0.92 * 10).toInt() and 0xFFFF
                    formatHex("62 21 01 %02X %02X".format((kw shr 8) and 0xFF, kw and 0xFF))
                }
                "222102" -> {
                    val nm = (115 + 75 * sin(t * 0.7)).toInt() and 0xFFFF
                    formatHex("62 21 02 %02X %02X".format((nm shr 8) and 0xFF, nm and 0xFF))
                }
                "222103" -> formatHex("62 21 03 %02X".format((44 + 4 * sin(t * 0.3) + 40).toInt()))
                "222104" -> formatHex("62 21 04 %02X".format((62 + 6 * sin(t * 0.3) + 40).toInt()))
                "222105" -> formatHex("62 21 05 %02X".format((68 + 22 * sin(t * 0.5)).toInt().coerceIn(0, 140)))
                "222106" -> formatHex("62 21 06 %02X".format(130)) // 65.0 kW regen limit
                else -> "NO DATA"
            }
            "734" -> when (cmd) { // Thermal / Heat Pump
                "222201" -> formatHex("62 22 01 %02X".format((26 + 40)))
                "222202" -> formatHex("62 22 02 %02X".format((38 + 40)))
                "222203" -> formatHex("62 22 03 %02X".format((21 + 40)))
                "222204" -> {
                    val watts = (850 + 300 * sin(t * 0.4)).toInt()
                    formatHex("62 22 04 %02X %02X".format((watts shr 8) and 0xFF, watts and 0xFF))
                }
                else -> "NO DATA"
            }
            "752" -> when (cmd) { // PCS / Charger
                "222301" -> { // 15.65V Li-Ion LV aux battery
                    val lv = 1565
                    formatHex("62 23 01 %02X %02X".format((lv shr 8) and 0xFF, lv and 0xFF))
                }
                "222302" -> formatHex("62 23 02 00 F0") // 240V AC
                "222303" -> formatHex("62 23 03 40")    // 32.0A AC
                "222304" -> formatHex("62 23 04 00 4C") // 7.6 kW
                else -> "NO DATA"
            }
            "736" -> when (cmd) { // Gateway / VCFRONT
                "222401" -> { // 42,850 km
                    val odo = 42850
                    formatHex("62 24 01 %02X %02X %02X".format((odo shr 16) and 0xFF, (odo shr 8) and 0xFF, odo and 0xFF))
                }
                "222402" -> formatHex("62 24 02 01") // HV Contactors CLOSED
                else -> "NO DATA"
            }
            else -> null
        }
    }

    private fun handleTeslaCanBroadcast(t: Double): String {
        val hvVoltsRaw = ((368.4 + 4.0 * sin(t * 0.4)) * 100).toInt()
        val hvAmpsRaw = ((45.0 + 30.0 * sin(t * 0.7)) * 10).toInt() and 0xFFFF
        val filter = rxFilter.uppercase()
        return when (filter) {
            "132" -> {
                val b0 = hvVoltsRaw and 0xFF
                val b1 = (hvVoltsRaw shr 8) and 0xFF
                val b2 = hvAmpsRaw and 0xFF
                val b3 = (hvAmpsRaw shr 8) and 0xFF
                formatHex("132 %02X %02X %02X %02X 00 00 00 00".format(b0, b1, b2, b3))
            }
            "292" -> { // UI SOC 78.4% -> raw10 = 784 = 0x310; bits 10..19
                val raw10 = 784
                val b1 = (raw10 and 0x3F) shl 2
                val b2 = (raw10 shr 6) and 0x0F
                formatHex("292 00 %02X %02X 00 00 00 00 00".format(b1, b2))
            }
            "352" -> { // Full 75.2 kWh (752 = 0x2F0) in bits 0..10, Rem 58.9 kWh (589 = 0x24D) in bits 11..21
                val full = 752
                val rem = 589
                val b0 = full and 0xFF
                val b1 = ((full shr 8) and 0x07) or ((rem and 0x1F) shl 3)
                val b2 = (rem shr 5) and 0x3F
                formatHex("352 %02X %02X %02X 00 00 00 00 00".format(b0, b1, b2))
            }
            "332" -> { // Cell Min 3812 mV (0x0EE4) in bytes 2..3 LE, Max 3822 mV (0x0EEE) in bytes 4..5 LE
                formatHex("332 00 00 E4 0E EE 0E 00 00")
            }
            "257" -> { // Speed ~72 km/h -> raw12 = (72 + 40) / 0.08 = 1400 = 0x578
                val raw12 = 1400
                val b1 = (raw12 and 0x0F) shl 4
                val b2 = (raw12 shr 4) and 0xFF
                formatHex("257 00 %02X %02X 00 00 00 00 00".format(b1, b2))
            }
            "266" -> { // Rear Inverter 24.5 kW -> raw11 = 49 = 0x031
                formatHex("266 31 00 00 00 00 00 00 00")
            }
            "2E5" -> { // Front Inverter 8.5 kW -> raw11 = 17 = 0x011
                formatHex("2E5 11 00 00 00 00 00 00 00")
            }
            "3B6" -> { // Odometer 42,850.5 km -> 42850500 = 0x028DD8C4 LE
                formatHex("3B6 C4 D8 8D 02 00 00 00 00")
            }
            else -> "NO DATA"
        }
    }

    private fun encodeObdDtcs(responseService: String, dtcs: List<String>): String {
        if (dtcs.isEmpty()) return formatHex("$responseService 00")
        val bytes = mutableListOf(responseService, "%02X".format(dtcs.size))
        dtcs.forEach { hex4 ->
            bytes.add(hex4.substring(0, 2))
            bytes.add(hex4.substring(2, 4))
        }
        return formatMultiFrameIfNeeded(bytes)
    }

    private fun formatMultiFrameIfNeeded(bytes: List<String>): String {
        if (bytes.size <= 7) {
            return formatHex(bytes.joinToString(" "))
        }
        val sb = StringBuilder()
        sb.append("%03X\r".format(bytes.size))
        val first = bytes.take(6).joinToString(if (spacesOn) " " else "")
        sb.append("0: $first")
        var idx = 6
        var seq = 1
        while (idx < bytes.size) {
            val end = (idx + 7).coerceAtMost(bytes.size)
            val slice = bytes.subList(idx, end).joinToString(if (spacesOn) " " else "")
            sb.append("\r${seq and 0xF}: $slice")
            idx = end
            seq++
        }
        return sb.toString()
    }

    private fun formatHex(spaced: String): String =
        if (spacesOn) spaced else spaced.replace(" ", "")

    private fun elapsedSec(): Double = (System.currentTimeMillis() - startTimeMs) / 1000.0
}
