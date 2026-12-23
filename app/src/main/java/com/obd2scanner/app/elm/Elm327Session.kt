package com.obd2scanner.app.elm

import com.obd2scanner.app.transport.ConnectionState
import com.obd2scanner.app.transport.ObdTransport
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class AdapterInfo(
    val elmVersion: String = "Unknown",
    val activeProtocol: String = "Not initialized",
    val batteryVoltage: String = "--",
    val vin: String? = null
)

data class ConsoleEntry(
    val id: Long,
    val timestampMs: Long,
    val command: String,
    val response: String,
    val isError: Boolean = false
)

/**
 * Thread-safe ELM327 command controller.
 * Serializes all adapter I/O through a Mutex so live polling and on-demand commands
 * (DTC reads, clears, ECU switching, raw terminal commands) never collide.
 */
class Elm327Session {

    companion object {
        private const val MAX_LOG_ENTRIES = 250
    }

    private val ioMutex = Mutex()
    private var transport: ObdTransport? = null
    private var logSequence = 0L

    private val _connectionState = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
    val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    private val _adapterInfo = MutableStateFlow(AdapterInfo())
    val adapterInfo: StateFlow<AdapterInfo> = _adapterInfo.asStateFlow()

    private val _consoleLog = MutableStateFlow<List<ConsoleEntry>>(emptyList())
    val consoleLog: StateFlow<List<ConsoleEntry>> = _consoleLog.asStateFlow()

    val currentTransport: ObdTransport? get() = transport

    suspend fun attachAndInitialize(newTransport: ObdTransport): Result<AdapterInfo> {
        disconnect()
        transport = newTransport
        _connectionState.value = ConnectionState.Connecting(newTransport.displayName)

        return try {
            newTransport.connect()
            _connectionState.value = ConnectionState.Connected(newTransport.displayName, newTransport.type)
            val info = initializeElm327()
            _adapterInfo.value = info
            Result.success(info)
        } catch (e: Exception) {
            runCatching { newTransport.disconnect() }
            transport = null
            val msg = e.message ?: "Connection failed"
            _connectionState.value = ConnectionState.Error(msg)
            appendLog("CONNECT", msg, isError = true)
            Result.failure(e)
        }
    }

    suspend fun disconnect() {
        ioMutex.withLock {
            runCatching { transport?.disconnect() }
            transport = null
            _connectionState.value = ConnectionState.Disconnected
            _adapterInfo.value = AdapterInfo()
        }
    }

    private suspend fun initializeElm327(): AdapterInfo {
        val resetResp = sendCommand("ATZ", timeoutMs = 4500L).getOrDefault("ELM327")
        val versionLine = ElmResponseParser.cleanLines(resetResp, "ATZ")
            .firstOrNull { it.contains("ELM", ignoreCase = true) }
            ?: ElmResponseParser.cleanLines(resetResp, "ATZ").firstOrNull()
            ?: "ELM327"

        // Standard quiet/fast ELM327 setup
        sendCommand("ATE0")  // Echo off
        sendCommand("ATL0")  // Linefeeds off
        sendCommand("ATS0")  // Spaces off for faster throughput
        sendCommand("ATH0")  // Headers off by default
        sendCommand("ATAT1") // Adaptive timing auto-1
        sendCommand("ATSP0") // Auto protocol search

        val voltageRaw = sendCommand("ATRV").getOrDefault("--")
        val voltage = ElmResponseParser.cleanLines(voltageRaw, "ATRV").firstOrNull() ?: "--"

        val protoRaw = sendCommand("ATDP").getOrDefault("AUTO")
        val proto = ElmResponseParser.cleanLines(protoRaw, "ATDP").firstOrNull() ?: "AUTO"

        // Attempt Mode 09 PID 02 (VIN) opportunistically
        val vin = readVinOrNull()

        return AdapterInfo(
            elmVersion = versionLine,
            activeProtocol = proto,
            batteryVoltage = voltage,
            vin = vin
        )
    }

    suspend fun refreshAdapterStatus(): AdapterInfo {
        val voltageRaw = sendCommand("ATRV").getOrNull()
        val protoRaw = sendCommand("ATDP").getOrNull()
        val updated = _adapterInfo.value.copy(
            batteryVoltage = voltageRaw?.let { ElmResponseParser.cleanLines(it, "ATRV").firstOrNull() }
                ?: _adapterInfo.value.batteryVoltage,
            activeProtocol = protoRaw?.let { ElmResponseParser.cleanLines(it, "ATDP").firstOrNull() }
                ?: _adapterInfo.value.activeProtocol
        )
        _adapterInfo.value = updated
        return updated
    }

    suspend fun runInitSequence(commands: List<String>): Result<String> {
        var lastResponse = "OK"
        for (cmd in commands) {
            val trimmed = cmd.trim()
            if (trimmed.isEmpty()) continue
            val timeout = if (trimmed.equals("ATFI", true) || trimmed.equals("ATSI", true) || trimmed.equals("ATZ", true)) {
                5000L
            } else {
                3000L
            }
            val result = sendCommand(trimmed, timeoutMs = timeout)
            if (result.isFailure) {
                return Result.failure(result.exceptionOrNull() ?: IllegalStateException("Init failed at $trimmed"))
            }
            val raw = result.getOrThrow()
            val cleaned = ElmResponseParser.cleanLines(raw, trimmed)
            val err = ElmResponseParser.detectElmError(cleaned)
            // Note: Some ELM clones return '?' for optional AT commands like ATFCSH/ATWM; tolerate non-fatal '?'
            if (err != null && err != "?" && err != "NO DATA") {
                return Result.failure(IllegalStateException("$trimmed -> $err"))
            }
            lastResponse = cleaned.joinToString(" ")
        }
        refreshAdapterStatus()
        return Result.success(lastResponse)
    }

    suspend fun sendCommand(command: String, timeoutMs: Long = 3500L): Result<String> {
        val activeTransport = transport ?: return Result.failure(IllegalStateException("Not connected"))
        return ioMutex.withLock {
            try {
                val raw = activeTransport.sendRaw(command.trim(), timeoutMs)
                val cleanedPreview = ElmResponseParser.cleanLines(raw, command.trim())
                    .joinToString(" | ")
                    .ifBlank { raw.trim() }
                val isErr = ElmResponseParser.detectElmError(ElmResponseParser.cleanLines(raw, command.trim())) != null
                appendLog(command.trim(), cleanedPreview, isError = isErr)
                Result.success(raw)
            } catch (e: Exception) {
                appendLog(command.trim(), "ERR: ${e.message ?: "I/O Error"}", isError = true)
                Result.failure(e)
            }
        }
    }

    suspend fun sendHex(
        command: String,
        expectedPrefixHex: String? = null,
        timeoutMs: Long = 3500L
    ): Result<List<Int>> {
        val rawResult = sendCommand(command, timeoutMs)
        if (rawResult.isFailure) {
            return Result.failure(rawResult.exceptionOrNull()!!)
        }
        return when (
            val parsed = ElmResponseParser.parseHexResponse(
                raw = rawResult.getOrThrow(),
                echoedCommand = command,
                expectedPrefixHex = expectedPrefixHex
            )
        ) {
            is ElmParseResult.Success -> Result.success(parsed.bytes)
            is ElmParseResult.Error -> Result.failure(IllegalStateException(parsed.reason))
        }
    }

    fun clearConsoleLog() {
        _consoleLog.value = emptyList()
    }

    private suspend fun readVinOrNull(): String? {
        val bytes = sendHex("0902", expectedPrefixHex = "4902", timeoutMs = 2500L).getOrNull()
            ?: return null
        // Format: 49 02 01 [17 ASCII bytes]
        val asciiStart = if (bytes.size >= 20) 3 else 2
        val ascii = bytes.drop(asciiStart)
            .filter { it in 0x20..0x7E }
            .map { it.toChar() }
            .joinToString("")
            .trim()
        return ascii.takeIf { it.length in 11..17 }
    }

    private fun appendLog(command: String, response: String, isError: Boolean) {
        val entry = ConsoleEntry(
            id = ++logSequence,
            timestampMs = System.currentTimeMillis(),
            command = command,
            response = response,
            isError = isError
        )
        val current = _consoleLog.value
        _consoleLog.value = (current + entry).takeLast(MAX_LOG_ENTRIES)
    }
}
