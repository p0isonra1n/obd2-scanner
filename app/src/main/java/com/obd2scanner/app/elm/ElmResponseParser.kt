package com.obd2scanner.app.elm

sealed class ElmParseResult {
    data class Success(val bytes: List<Int>, val rawCleaned: String) : ElmParseResult()
    data class Error(val reason: String, val raw: String) : ElmParseResult()
}

/**
 * Cleans ELM327 responses, detects adapter/ECU errors (including UDS/KWP2000 0x7F negative
 * responses), and reassembles ISO-TP (ISO 15765-2) multi-frame payloads.
 */
object ElmResponseParser {

    private val ELM_ERRORS = listOf(
        "UNABLE TO CONNECT",
        "NO DATA",
        "CAN ERROR",
        "BUS ERROR",
        "BUS INIT: ERROR",
        "BUS INIT: ...ERROR",
        "DATA ERROR",
        "FB ERROR",
        "BUFFER FULL",
        "STOPPED",
        "ACT ALERT",
        "ERROR",
        "?"
    )

    private val INDEXED_LINE_REGEX = Regex("^([0-9A-Fa-f]{1,2}):\\s*(.+)$")
    private val HEX_ONLY_REGEX = Regex("^[0-9A-Fa-f\\s]+$")

    fun cleanLines(raw: String, echoedCommand: String? = null): List<String> {
        val echoCompact = echoedCommand?.replace(" ", "")?.uppercase()
        return raw
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .split('\n')
            .map { it.replace(">", "").trim() }
            .filter { line ->
                if (line.isEmpty()) return@filter false
                val upper = line.uppercase()
                if (upper == "SEARCHING..." || upper.startsWith("BUS INIT:") && upper.endsWith("OK")) {
                    return@filter false
                }
                if (echoCompact != null && upper.replace(" ", "") == echoCompact) {
                    return@filter false
                }
                true
            }
    }

    fun detectElmError(lines: List<String>): String? {
        for (line in lines) {
            val upper = line.uppercase().trim()
            for (err in ELM_ERRORS) {
                if (upper == err || (err.length > 2 && upper.contains(err))) {
                    return err
                }
            }
        }
        return null
    }

    /**
     * Parses raw ELM327 text into payload bytes, handling:
     *  - Single-frame responses (spaced or compact hex)
     *  - ELM327 ISO-TP multi-frame responses with optional 3-hex-digit length line & "0:", "1:", ...
     *  - Optional expected positive response prefix (e.g. "410C", "5902", "6101", "58")
     */
    fun parseHexResponse(
        raw: String,
        echoedCommand: String? = null,
        expectedPrefixHex: String? = null
    ): ElmParseResult {
        val lines = cleanLines(raw, echoedCommand)
        if (lines.isEmpty()) {
            return ElmParseResult.Error("Empty response", raw)
        }

        val err = detectElmError(lines)
        if (err != null) {
            return ElmParseResult.Error(err, raw)
        }

        // Check for ISO-TP multi-frame indexed lines ("0: ...", "1: ...")
        val indexedMatches = lines.mapNotNull { line ->
            INDEXED_LINE_REGEX.matchEntire(line)?.let { m ->
                val seq = m.groupValues[1].toIntOrNull(16) ?: 0
                seq to m.groupValues[2]
            }
        }

        val assembledBytes: List<Int> = if (indexedMatches.isNotEmpty()) {
            // Optional preceding 3-hex-digit byte-length line (e.g. "014" -> 20 bytes)
            val declaredLength = lines
                .firstOrNull { !it.contains(':') && it.trim().matches(Regex("^[0-9A-Fa-f]{3}$")) }
                ?.trim()
                ?.toIntOrNull(16)

            val rawBytes = indexedMatches
                .sortedBy { it.first }
                .flatMap { hexToBytes(it.second) }

            if (declaredLength != null && declaredLength in 1..rawBytes.size) {
                rawBytes.take(declaredLength)
            } else {
                rawBytes
            }
        } else {
            // Single-frame or multi-ECU lines
            val hexLines = lines.filter { HEX_ONLY_REGEX.matches(it) }
            if (hexLines.isEmpty()) {
                return ElmParseResult.Error("Non-hex response: ${lines.joinToString(" | ")}", raw)
            }
            val prefixBytes = expectedPrefixHex?.let { hexToBytes(it) }
            val parsedLines = hexLines.map { stripOptionalCanHeader(hexToBytes(it), prefixBytes) }

            if (prefixBytes != null) {
                // Pick the line starting with the expected service response if multiple ECUs replied
                parsedLines.firstOrNull { startsWithBytes(it, prefixBytes) }
                    ?: parsedLines.first()
            } else {
                // Concatenate if KWP2000 split across lines, otherwise first line
                if (parsedLines.size == 1) parsedLines.first() else parsedLines.flatten()
            }
        }

        if (assembledBytes.isEmpty()) {
            return ElmParseResult.Error("No hex bytes parsed", raw)
        }

        // Check for UDS / KWP2000 Negative Response (0x7F <service> <nrc>)
        if (assembledBytes.size >= 3 && assembledBytes[0] == 0x7F) {
            val rejectedSid = assembledBytes[1]
            val nrc = assembledBytes[2]
            return ElmParseResult.Error(
                "ECU Negative Response (SID 0x%02X, NRC 0x%02X: %s)".format(
                    rejectedSid, nrc, describeNrc(nrc)
                ),
                raw
            )
        }

        // Verify expected prefix if specified
        if (expectedPrefixHex != null) {
            val expected = hexToBytes(expectedPrefixHex)
            if (!startsWithBytes(assembledBytes, expected)) {
                // Sometimes an ECU prepends a single length/PCI byte; try matching at offset 1
                val offsetMatch = assembledBytes.size > expected.size &&
                    startsWithBytes(assembledBytes.drop(1), expected)
                if (offsetMatch) {
                    val trimmed = assembledBytes.drop(1)
                    return ElmParseResult.Success(trimmed, bytesToHex(trimmed))
                }
                return ElmParseResult.Error(
                    "Unexpected response prefix: got ${bytesToHex(assembledBytes.take(4))}, expected $expectedPrefixHex",
                    raw
                )
            }
        }

        return ElmParseResult.Success(assembledBytes, bytesToHex(assembledBytes))
    }

    fun hexToBytes(hex: String): List<Int> {
        val compact = hex.replace(Regex("[^0-9A-Fa-f]"), "")
        if (compact.length < 2) return emptyList()
        val result = ArrayList<Int>(compact.length / 2)
        var i = 0
        while (i + 1 < compact.length) {
            val byteVal = compact.substring(i, i + 2).toIntOrNull(16)
            if (byteVal != null) result.add(byteVal)
            i += 2
        }
        return result
    }

    fun bytesToHex(bytes: List<Int>, spaced: Boolean = true): String =
        bytes.joinToString(if (spaced) " " else "") { "%02X".format(it and 0xFF) }

    private fun stripOptionalCanHeader(bytes: List<Int>, expectedPrefix: List<Int>?): List<Int> {
        if (expectedPrefix == null || expectedPrefix.isEmpty()) return bytes
        if (startsWithBytes(bytes, expectedPrefix)) return bytes
        // If ATH1 is enabled, 11-bit CAN header + PCI length can precede payload
        for (offset in 1..minOf(4, bytes.size - expectedPrefix.size)) {
            if (startsWithBytes(bytes.subList(offset, bytes.size), expectedPrefix)) {
                return bytes.subList(offset, bytes.size)
            }
        }
        return bytes
    }

    private fun startsWithBytes(data: List<Int>, prefix: List<Int>): Boolean {
        if (data.size < prefix.size) return false
        for (i in prefix.indices) {
            if (data[i] != prefix[i]) return false
        }
        return true
    }

    fun describeNrc(nrc: Int): String = when (nrc) {
        0x10 -> "General Reject"
        0x11 -> "Service Not Supported"
        0x12 -> "Sub-Function Not Supported"
        0x13 -> "Incorrect Message Length"
        0x21 -> "Busy Repeat Request"
        0x22 -> "Conditions Not Correct"
        0x24 -> "Request Sequence Error"
        0x31 -> "Request Out of Range"
        0x33 -> "Security Access Denied"
        0x78 -> "Response Pending"
        0x7E -> "Sub-Function Not Supported in Active Session"
        0x7F -> "Service Not Supported in Active Session"
        else -> "Unknown NRC"
    }
}
