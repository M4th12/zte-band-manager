package it.zteband.manager.zte

import java.math.BigInteger
import java.util.Locale

data class BandSelectionPlan(
    val lteBandHex: String,
    val mainBandHex: String?,
    val normalizedExpression: String
)

data class DnsConfigPlan(
    val dnsMode: String,
    val preferDns: String,
    val standbyDns: String
)

object ZteBandUtils {
    /**
     * Exact all-bands mask from miononno zte-v3.0b.min.txt ("0x20080800C5": B1+B3+B7+B8+B20+B28+B38).
     */
    const val AUTO_BANDS_HEX = "0x20080800C5"
    private const val MAX_BAND = 90

    /**
     * Parses a miononno ZTE band expression such as "AUTO", "1+3+20", or "3m+1+7".
     * Formats hex masks with "0x" prefix as required by SET_LTE_BAND_LOCK.
     */
    fun parseBandExpression(input: String): BandSelectionPlan {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) {
            throw IllegalArgumentException("Inserisci almeno una banda (es. 1+3+20 o AUTO).")
        }
        if (trimmed.equals("AUTO", ignoreCase = true)) {
            return BandSelectionPlan(
                lteBandHex = AUTO_BANDS_HEX,
                mainBandHex = null,
                normalizedExpression = "AUTO"
            )
        }

        val tokens = trimmed.split("+").map { it.trim() }.filter { it.isNotEmpty() }
        if (tokens.isEmpty()) {
            throw IllegalArgumentException("Formato bande non valido.")
        }

        var mainBandNumber: Int? = null
        var isAuto = false
        var mask = BigInteger.ZERO
        val uniqueBands = linkedSetOf<Int>()

        for (rawToken in tokens) {
            if (rawToken.equals("AUTO", ignoreCase = true)) {
                isAuto = true
                break
            }
            val hasMainSuffix = rawToken.endsWith("m", ignoreCase = true)
            val numericPart = if (hasMainSuffix) rawToken.dropLast(1).trim() else rawToken
            val bandNum = numericPart.toIntOrNull()
                ?: throw IllegalArgumentException("Banda non valida: '$rawToken'")
            if (bandNum !in 1..MAX_BAND) {
                throw IllegalArgumentException("Banda fuori intervallo (1-$MAX_BAND): B$bandNum")
            }
            if (hasMainSuffix) {
                mainBandNumber = bandNum
            }
            if (uniqueBands.add(bandNum)) {
                mask = mask.or(BigInteger.ONE.shiftLeft(bandNum - 1))
            }
        }

        if (isAuto) {
            return BandSelectionPlan(
                lteBandHex = AUTO_BANDS_HEX,
                mainBandHex = null,
                normalizedExpression = "AUTO"
            )
        }

        val lteHex = "0x" + mask.toString(16)
        val mainHex = mainBandNumber?.let { "0x" + BigInteger.ONE.shiftLeft(it - 1).toString(16) }
        val normalized = uniqueBands.joinToString("+") { band ->
            if (band == mainBandNumber) "${band}m" else band.toString()
        }

        return BandSelectionPlan(
            lteBandHex = lteHex,
            mainBandHex = mainHex,
            normalizedExpression = normalized
        )
    }

    fun decodeLteBands(hexMask: String?): List<Int> {
        val clean = hexMask?.trim()?.removePrefix("0x")?.removePrefix("0X").orEmpty()
        if (clean.isEmpty()) return emptyList()
        val mask = runCatching { BigInteger(clean, 16) }.getOrNull() ?: return emptyList()
        val bands = mutableListOf<Int>()
        for (bit in 0 until MAX_BAND) {
            if (mask.testBit(bit)) {
                bands.add(bit + 1)
            }
        }
        return bands
    }

    fun formatLteBands(bands: List<Int>): String {
        if (bands.isEmpty()) return "--"
        return bands.joinToString("+") { "B$it" }
    }

    /**
     * Parses ZTE lte_ca_scell_info string (e.g. "1,2,3,4,20;1,2,7,4,15;") matching zte-v3.0b.min.txt:
     * d[2] = band number, d[4] = bandwidth MHz.
     */
    fun parseScellInfo(raw: String?): List<SecondaryCellInfo> {
        val clean = raw?.trim()?.trimEnd(';').orEmpty()
        if (clean.isEmpty()) return emptyList()
        return clean.split(";")
            .mapNotNull { entry ->
                val parts = entry.split(",")
                if (parts.size < 5) return@mapNotNull null
                val band = parts[2].trim()
                val bw = parts[4].trim()
                if (band.isEmpty()) null else SecondaryCellInfo(band = band, bandwidthMhz = bw)
            }
    }

    /**
     * Computes eNB ID using ZTE zte-v3.0b.min.txt logic: Math.trunc(Z_eNB_id / 256),
     * falling back to Z_CELL_ID (hex or decimal) if Z_eNB_id is missing.
     */
    fun computeEnbId(zEnbId: String?, zCellId: String? = null): String? {
        val rawEnb = zEnbId?.trim().orEmpty()
        if (rawEnb.isNotEmpty()) {
            val dec = rawEnb.toLongOrNull()
            if (dec != null && dec > 0) {
                return (dec / 256L).toString()
            }
        }
        val rawCell = zCellId?.trim().orEmpty()
        if (rawCell.isEmpty()) return null
        val cellDec = rawCell.toLongOrNull()
        if (cellDec != null && cellDec > 0) {
            return (cellDec / 256L).toString()
        }
        val cellHex = rawCell.removePrefix("0x").removePrefix("0X").toLongOrNull(16)
        if (cellHex != null && cellHex > 0) {
            return (cellHex / 256L).toString()
        }
        return null
    }

    /**
     * Builds the LTE Italy BTS URL, including Italian PLMN normalization from zte-v3.0b.min.txt.
     */
    fun buildLteItalyUrl(mcc: String?, mnc: String?, enbId: String?): String? {
        val cleanMcc = mcc?.trim().orEmpty()
        val cleanMnc = mnc?.trim().orEmpty()
        val rawEnb = enbId?.trim().orEmpty()
        if (cleanMcc.isEmpty() || cleanMnc.isEmpty() || rawEnb.isEmpty()) return null

        val rawPlmn = cleanMcc + cleanMnc
        val normalizedPlmn = when {
            rawPlmn == "22201" -> "2221"
            rawPlmn == "22299" -> "22288"
            rawPlmn == "22250" && rawEnb.length == 6 -> "22288"
            else -> rawPlmn
        }
        return "https://lteitaly.it/internal/map.php#bts=$normalizedPlmn.$rawEnb"
    }

    fun parseDnsInput(autoMode: Boolean, primary: String, secondary: String): DnsConfigPlan {
        if (autoMode) {
            return DnsConfigPlan(dnsMode = "auto", preferDns = "", standbyDns = "")
        }
        val dns1 = primary.trim()
        val dns2 = secondary.trim()
        if (dns1.isEmpty()) {
            throw IllegalArgumentException("Inserisci almeno il DNS primario (es. 1.1.1.1).")
        }
        if (!isValidIpAddress(dns1)) {
            throw IllegalArgumentException("DNS primario non valido: $dns1")
        }
        if (dns2.isNotEmpty() && !isValidIpAddress(dns2)) {
            throw IllegalArgumentException("DNS secondario non valido: $dns2")
        }
        return DnsConfigPlan(dnsMode = "manual", preferDns = dns1, standbyDns = dns2)
    }

    private fun isValidIpAddress(ip: String): Boolean {
        val parts = ip.split(".")
        if (parts.size == 4) {
            return parts.all { part ->
                val num = part.toIntOrNull()
                num != null && num in 0..255
            }
        }
        return ip.contains(":") && ip.length >= 3
    }

    fun formatSignalMetric(raw: String?, unit: String): String {
        val clean = raw?.trim().orEmpty()
        if (clean.isEmpty() || clean == "--") return "--"
        return if (clean.endsWith("dBm", ignoreCase = true) || clean.endsWith("dB", ignoreCase = true)) {
            clean
        } else {
            "$clean$unit"
        }
    }

    fun parseNumericMetric(raw: String?): Float? {
        if (raw.isNullOrBlank()) return null
        val match = Regex("""-?\d+(\.\d+)?""").find(raw) ?: return null
        return match.value.toFloatOrNull()
    }

    fun formatDuration(totalSeconds: Long): String {
        val safe = totalSeconds.coerceAtLeast(0L)
        val hours = safe / 3600
        val minutes = (safe % 3600) / 60
        val seconds = safe % 60
        return String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    }

    fun formatBitrate(bytesPerSec: Long): String {
        val bitsPerSec = bytesPerSec.coerceAtLeast(0L) * 8.0
        return when {
            bitsPerSec >= 1_000_000.0 -> String.format(Locale.US, "%.2f Mbps", bitsPerSec / 1_000_000.0)
            bitsPerSec >= 1_000.0 -> String.format(Locale.US, "%.0f Kbps", bitsPerSec / 1_000.0)
            else -> String.format(Locale.US, "%.0f bps", bitsPerSec)
        }
    }

    fun formatBytes(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L).toDouble()
        val kb = 1024.0
        val mb = kb * 1024.0
        val gb = mb * 1024.0
        return when {
            safe >= gb -> String.format(Locale.US, "%.2f GB", safe / gb)
            safe >= mb -> String.format(Locale.US, "%.1f MB", safe / mb)
            else -> String.format(Locale.US, "%.0f KB", safe / kb)
        }
    }

    fun mapPppStatus(status: String?): String = when (status?.trim()?.lowercase(Locale.US)) {
        "ppp_connected", "ipv4_ipv6_connected", "ipv6_connected", "connected" -> "Connesso"
        "ppp_connecting", "connecting" -> "Connessione..."
        "ppp_disconnected", "disconnected" -> "Disconnesso"
        "" -> "--"
        else -> status?.trim().orEmpty().ifEmpty { "--" }
    }

    fun defaultNetworkModes(include5G: Boolean): List<NetworkModeOption> {
        val modes = mutableListOf(
            NetworkModeOption("NETWORK_auto", "Auto"),
            NetworkModeOption("Only_LTE", "Solo 4G"),
            NetworkModeOption("WCDMA_AND_LTE", "4G + 3G"),
            NetworkModeOption("Only_WCDMA", "Solo 3G"),
            NetworkModeOption("Only_GSM", "Solo 2G")
        )
        if (include5G) {
            modes.add(1, NetworkModeOption("4G_AND_5G", "5G + 4G"))
            modes.add(2, NetworkModeOption("Only_5G", "Solo 5G"))
        }
        return modes
    }

    fun networkModeLabel(code: String): String = when (code.trim()) {
        "NETWORK_auto", "auto", "" -> "Auto"
        "Only_LTE", "LTE_ONLY" -> "Solo 4G"
        "4G_AND_5G", "LTE_AND_5G" -> "5G + 4G"
        "Only_5G", "NR_ONLY" -> "Solo 5G"
        "WCDMA_AND_LTE", "WL_AND_LTE" -> "4G + 3G"
        "Only_WCDMA", "WCDMA_ONLY" -> "Solo 3G"
        "Only_GSM", "GSM_ONLY" -> "Solo 2G"
        else -> code
    }
}
