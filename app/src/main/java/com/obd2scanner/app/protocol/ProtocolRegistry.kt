package com.obd2scanner.app.protocol

import com.obd2scanner.app.elm.Elm327Session

/**
 * User-configurable special protocol profile so users can add new manufacturer/ECU protocols
 * (custom ELM327 AT init sequence, TX header, RX filter, DTC read/clear hex, and custom PIDs)
 * right from the app without modifying source code.
 */
data class CustomProtocolSpec(
    val id: String,
    val name: String,
    val manufacturer: String,
    val elmProtocolCmd: String = "ATSP6",
    val txHeader: String = "7E0",
    val rxFilter: String = "7E8",
    val extraInitCommands: List<String> = emptyList(),
    val dtcReadCommand: String = "1902FF",
    val dtcClearCommand: String = "14FFFFFF",
    val customPidName: String = "Custom Sensor",
    val customPidCommand: String = "010C",
    val customPidPrefix: String = "410C",
    val customPidUnit: String = "raw",
    val customPidByteOffset: Int = 2,
    val customPidByteCount: Int = 2,
    val customPidScale: Double = 0.25,
    val customPidOffset: Double = 0.0
)

class CustomDiagnosticProtocol(
    val spec: CustomProtocolSpec
) : DiagnosticProtocol {

    override val id: String = spec.id
    override val name: String = spec.name
    override val subtitle: String = "${spec.elmProtocolCmd} • TX ${spec.txHeader} / RX ${spec.rxFilter.ifBlank { "ANY" }}"
    override val manufacturer: String = spec.manufacturer
    override val busType: BusType = BusType.CUSTOM

    private val customPid = PidDefinition(
        id = "${spec.id}_pid_1",
        name = spec.customPidName,
        shortName = spec.customPidName.take(10),
        command = spec.customPidCommand.replace(" ", "").uppercase(),
        expectedPrefix = spec.customPidPrefix.replace(" ", "").uppercase(),
        unit = spec.customPidUnit,
        minValue = 0.0,
        maxValue = 1000.0,
        decimals = 2,
        defaultSelected = true,
        decode = { bytes ->
            val off = spec.customPidByteOffset
            if (spec.customPidByteCount == 2 && bytes.size > off + 1) {
                (((bytes[off] * 256) + bytes[off + 1]) * spec.customPidScale) + spec.customPidOffset
            } else if (bytes.size > off) {
                (bytes[off] * spec.customPidScale) + spec.customPidOffset
            } else {
                null
            }
        }
    )

    private val customEcu = EcuModule(
        id = "${spec.id}_ecu",
        name = "${spec.name} ECU",
        shortName = spec.txHeader.take(6).ifBlank { "ECU" },
        description = "Custom TX=${spec.txHeader} RX=${spec.rxFilter.ifBlank { "Auto" }}",
        txHeader = spec.txHeader,
        rxFilter = spec.rxFilter,
        initCommands = buildList {
            add(spec.elmProtocolCmd.trim())
            add("ATH0")
            add("ATS0")
            if (spec.txHeader.isNotBlank()) add("ATSH${spec.txHeader.trim()}")
            if (spec.rxFilter.isNotBlank()) add("ATCRA${spec.rxFilter.trim()}") else add("ATCRA")
            addAll(spec.extraInitCommands.map { it.trim() }.filter { it.isNotEmpty() })
        },
        pids = listOf(customPid) + StandardObd2Protocol.STANDARD_PIDS.take(4)
    )

    override val ecus: List<EcuModule> = listOf(customEcu)

    override suspend fun initEcu(session: Elm327Session, ecu: EcuModule): Result<String> {
        return session.runInitSequence(ecu.initCommands)
    }

    override suspend fun readDtcs(session: Elm327Session, ecu: EcuModule): Result<List<DtcCode>> {
        val cmd = spec.dtcReadCommand.replace(" ", "").uppercase()
        val expectedPrefix = when {
            cmd.startsWith("1902") -> "5902"
            cmd.startsWith("18") -> "58"
            cmd.startsWith("03") -> "43"
            else -> null
        }
        val res = session.sendHex(cmd, expectedPrefixHex = expectedPrefix, timeoutMs = 4500L)
        if (res.isFailure) {
            val msg = res.exceptionOrNull()?.message ?: "Custom DTC read failed"
            return if (msg.contains("NO DATA", ignoreCase = true)) {
                Result.success(emptyList())
            } else {
                Result.failure(IllegalStateException(msg))
            }
        }
        val bytes = res.getOrThrow()
        val parsed = when {
            bytes.size >= 2 && bytes[0] == 0x59 && bytes[1] == 0x02 -> DtcDecoder.parseUdsDtcs(bytes, ecu)
            bytes.isNotEmpty() && bytes[0] == 0x58 -> DtcDecoder.parseKwp2000Dtcs(bytes, ecu)
            bytes.isNotEmpty() && bytes[0] == 0x43 -> DtcDecoder.parseObd2Dtcs(bytes, 0x43, DtcStatus.STORED, ecu)
            else -> emptyList()
        }
        return Result.success(parsed)
    }

    override suspend fun clearDtcs(session: Elm327Session, ecu: EcuModule): Result<Boolean> {
        val cmd = spec.dtcClearCommand.replace(" ", "").uppercase()
        val expected = when {
            cmd.startsWith("14") -> "54"
            cmd.startsWith("04") -> "44"
            else -> null
        }
        return session.sendHex(cmd, expectedPrefixHex = expected, timeoutMs = 5000L).map { true }
    }
}

/**
 * Registry of built-in and user-added diagnostic protocols.
 */
class ProtocolRegistry {
    private val _protocols = mutableListOf<DiagnosticProtocol>(
        StandardObd2Protocol(),
        SuzukiCanProtocol(),
        SuzukiKLineProtocol(useSlowFiveBaudInit = false),
        SuzukiKLineProtocol(useSlowFiveBaudInit = true),
        TeslaCanProtocol(),
        TeslaBroadcastProtocol()
    )

    val protocols: List<DiagnosticProtocol> get() = _protocols.toList()

    fun findById(id: String): DiagnosticProtocol? = _protocols.firstOrNull { it.id == id }

    fun registerCustomProtocol(spec: CustomProtocolSpec): DiagnosticProtocol {
        val protocol = CustomDiagnosticProtocol(spec)
        val idx = _protocols.indexOfFirst { it.id == spec.id }
        if (idx >= 0) {
            _protocols[idx] = protocol
        } else {
            _protocols.add(protocol)
        }
        return protocol
    }
}
