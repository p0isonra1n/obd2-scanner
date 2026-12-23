package com.obd2scanner.app.protocol

import com.obd2scanner.app.elm.Elm327Session

enum class BusType(val label: String) {
    AUTO_OBD2("Auto OBD2"),
    CAN_11BIT_500K("CAN 11-bit 500k"),
    KLINE_KWP_FAST("K-Line KWP Fast"),
    KLINE_KWP_5BAUD("K-Line KWP 5-Baud"),
    CUSTOM("Custom Protocol")
}

enum class DtcStatus(val label: String) {
    STORED("Stored"),
    PENDING("Pending"),
    PERMANENT("Permanent"),
    UDS_CONFIRMED("Confirmed"),
    UDS_PENDING("Pending (UDS)"),
    UDS_HISTORIC("History")
}

data class DtcCode(
    val code: String,
    val description: String,
    val status: DtcStatus,
    val ecuName: String,
    val ecuId: String,
    val rawHex: String = ""
)

data class PidDefinition(
    val id: String,
    val name: String,
    val shortName: String,
    val command: String,
    val expectedPrefix: String,
    val unit: String,
    val minValue: Double = 0.0,
    val maxValue: Double = 100.0,
    val decimals: Int = 1,
    val defaultSelected: Boolean = true,
    val decode: (List<Int>) -> Double?,
    val formatOverride: ((Double) -> String)? = null
) {
    fun format(value: Double): String {
        formatOverride?.let { return it(value) }
        return if (decimals <= 0) {
            "%.0f".format(value)
        } else {
            "%.${decimals}f".format(value)
        }
    }
}

data class PidReading(
    val pid: PidDefinition,
    val value: Double,
    val formattedValue: String,
    val timestampMs: Long = System.currentTimeMillis()
)

data class EcuModule(
    val id: String,
    val name: String,
    val shortName: String,
    val description: String,
    val txHeader: String,
    val rxFilter: String,
    val initCommands: List<String>,
    val pids: List<PidDefinition>
)

/**
 * Pluggable vehicle diagnostic protocol interface.
 * Implement this interface to add OEM-specific protocols (e.g. Suzuki CAN, Suzuki K-Line/SDL,
 * Subaru SSM, Toyota Enhanced, etc.) without touching transport or UI code.
 */
interface DiagnosticProtocol {
    val id: String
    val name: String
    val subtitle: String
    val manufacturer: String
    val busType: BusType
    val ecus: List<EcuModule>

    suspend fun initEcu(session: Elm327Session, ecu: EcuModule): Result<String>
    suspend fun readDtcs(session: Elm327Session, ecu: EcuModule): Result<List<DtcCode>>
    suspend fun clearDtcs(session: Elm327Session, ecu: EcuModule): Result<Boolean>

    suspend fun readPid(
        session: Elm327Session,
        ecu: EcuModule,
        pid: PidDefinition
    ): Result<PidReading> {
        val bytesResult = session.sendHex(pid.command, expectedPrefixHex = pid.expectedPrefix)
        if (bytesResult.isFailure) {
            return Result.failure(bytesResult.exceptionOrNull()!!)
        }
        val bytes = bytesResult.getOrThrow()
        val decoded = pid.decode(bytes)
            ?: return Result.failure(IllegalStateException("Unable to decode PID ${pid.shortName}"))
        return Result.success(
            PidReading(
                pid = pid,
                value = decoded,
                formattedValue = pid.format(decoded)
            )
        )
    }

    /**
     * Batches PIDs that share the exact same request command (such as KWP2000 Mode 21 blocks
     * in SZ Viewer) so one bus round-trip populates all values from that block.
     */
    suspend fun readBatchPids(
        session: Elm327Session,
        ecu: EcuModule,
        pids: List<PidDefinition>
    ): List<PidReading> {
        val grouped = pids.groupBy { it.command to it.expectedPrefix }
        val results = mutableListOf<PidReading>()
        for ((key, groupPids) in grouped) {
            val (command, expectedPrefix) = key
            val bytes = session.sendHex(command, expectedPrefixHex = expectedPrefix).getOrNull()
                ?: continue
            val now = System.currentTimeMillis()
            for (pid in groupPids) {
                val v = pid.decode(bytes) ?: continue
                results.add(
                    PidReading(
                        pid = pid,
                        value = v,
                        formattedValue = pid.format(v),
                        timestampMs = now
                    )
                )
            }
        }
        return results
    }
}
