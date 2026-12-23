package com.obd2scanner.app.protocol

/**
 * Decodes SAE J2012 Diagnostic Trouble Codes from:
 *  - Standard OBD2 Mode 03 (0x43), Mode 07 (0x47), Mode 0A (0x4A)
 *  - UDS ISO 14229 Service 0x19 02 (response 0x59 02) used by Suzuki CAN ECUs
 *  - KWP2000 ISO 14230 Service 0x18 (response 0x58) used by Suzuki K-Line / SDL ECUs
 */
object DtcDecoder {

    private val PREFIX_LETTERS = charArrayOf('P', 'C', 'B', 'U')

    /**
     * Decodes a standard 2-byte SAE J2012 DTC (e.g. 0x03, 0x00 -> "P0300", 0x50, 0x28 -> "C1028").
     * Returns null for 0x0000 padding bytes.
     */
    fun decodeTwoByteDtc(highByte: Int, lowByte: Int): String? {
        val hi = highByte and 0xFF
        val lo = lowByte and 0xFF
        if (hi == 0 && lo == 0) return null

        val prefix = PREFIX_LETTERS[(hi shr 6) and 0x03]
        val secondDigit = (hi shr 4) and 0x03
        val thirdHex = hi and 0x0F
        val fourthHex = (lo shr 4) and 0x0F
        val fifthHex = lo and 0x0F

        return "%c%d%X%X%X".format(prefix, secondDigit, thirdHex, fourthHex, fifthHex)
    }

    /**
     * Parses standard OBD2 Mode 03 / 07 / 0A response bytes.
     * Supports both CAN format (`43 <count> <hi> <lo>...`) and legacy K-Line/PWM format (`43 <hi> <lo>...`).
     */
    fun parseObd2Dtcs(
        bytes: List<Int>,
        expectedServiceResponse: Int,
        status: DtcStatus,
        ecu: EcuModule
    ): List<DtcCode> {
        if (bytes.isEmpty() || bytes[0] != expectedServiceResponse) return emptyList()
        if (bytes.size == 1) return emptyList()
        if (bytes.size == 2 && bytes[1] == 0x00) return emptyList()

        // CAN ISO 15765-4 includes a DTC count byte right after 0x43/0x47/0x4A:
        // e.g. [43, 02, 03, 00, 01, 71] -> size 6, bytes[1] = 2, (6 - 2) == 2 * 2
        val hasCountByte = bytes.size >= 2 &&
            ((bytes.size - 2) == bytes[1] * 2 || (bytes.size % 2 == 0 && bytes[1] <= 0x20))

        val startIndex = if (hasCountByte) 2 else 1
        val dtcs = mutableListOf<DtcCode>()
        var i = startIndex
        while (i + 1 < bytes.size) {
            val hi = bytes[i]
            val lo = bytes[i + 1]
            val code = decodeTwoByteDtc(hi, lo)
            if (code != null) {
                dtcs.add(
                    DtcCode(
                        code = code,
                        description = DtcDatabase.lookup(code),
                        status = status,
                        ecuName = ecu.shortName,
                        ecuId = ecu.id,
                        rawHex = "%02X%02X".format(hi, lo)
                    )
                )
            }
            i += 2
        }
        return dtcs.distinctBy { it.code to it.status }
    }

    /**
     * Parses UDS ReadDTCInformation response (59 02 <availabilityMask> [<hi> <lo> <ftb> <status>]...).
     */
    fun parseUdsDtcs(bytes: List<Int>, ecu: EcuModule): List<DtcCode> {
        if (bytes.size < 3 || bytes[0] != 0x59 || bytes[1] != 0x02) return emptyList()
        val dtcs = mutableListOf<DtcCode>()
        var i = 3
        while (i + 3 < bytes.size) {
            val hi = bytes[i]
            val lo = bytes[i + 1]
            val ftb = bytes[i + 2]
            val statusByte = bytes[i + 3]
            val code = decodeTwoByteDtc(hi, lo)
            if (code != null) {
                val status = when {
                    (statusByte and 0x08) != 0 -> DtcStatus.UDS_CONFIRMED
                    (statusByte and 0x04) != 0 -> DtcStatus.UDS_PENDING
                    (statusByte and 0x01) != 0 -> DtcStatus.STORED
                    else -> DtcStatus.UDS_HISTORIC
                }
                val suffix = if (ftb != 0x00) " (FTB %02X)".format(ftb) else ""
                dtcs.add(
                    DtcCode(
                        code = code,
                        description = DtcDatabase.lookup(code) + suffix,
                        status = status,
                        ecuName = ecu.shortName,
                        ecuId = ecu.id,
                        rawHex = "%02X%02X%02X-%02X".format(hi, lo, ftb, statusByte)
                    )
                )
            }
            i += 4
        }
        return dtcs.distinctBy { it.code to it.ecuId }
    }

    /**
     * Parses KWP2000 ReadDTCByStatus response (58 <count> [<hi> <lo> <status>]...).
     * Used on Suzuki K-Line (SDL / ISO 14230-4) ECUs.
     */
    fun parseKwp2000Dtcs(bytes: List<Int>, ecu: EcuModule): List<DtcCode> {
        if (bytes.size < 2 || bytes[0] != 0x58) return emptyList()
        val count = bytes[1]
        if (count == 0) return emptyList()

        val dtcs = mutableListOf<DtcCode>()
        var i = 2
        while (i + 2 < bytes.size && dtcs.size < count) {
            val hi = bytes[i]
            val lo = bytes[i + 1]
            val statusByte = bytes[i + 2]
            val code = decodeTwoByteDtc(hi, lo)
            if (code != null) {
                val status = when {
                    (statusByte and 0x80) != 0 || (statusByte and 0x20) != 0 -> DtcStatus.STORED
                    (statusByte and 0x40) != 0 -> DtcStatus.PENDING
                    else -> DtcStatus.UDS_HISTORIC
                }
                dtcs.add(
                    DtcCode(
                        code = code,
                        description = DtcDatabase.lookup(code),
                        status = status,
                        ecuName = ecu.shortName,
                        ecuId = ecu.id,
                        rawHex = "%02X%02X-%02X".format(hi, lo, statusByte)
                    )
                )
            }
            i += 3
        }
        return dtcs
    }
}
