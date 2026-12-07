package it.zteband.manager.zte

import java.nio.charset.StandardCharsets
import java.security.MessageDigest

object ZteCrypto {
    private const val BASE64_ALPHABET =
        "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

    fun md5Hex(input: String): String {
        val digest = MessageDigest.getInstance("MD5")
            .digest(input.toByteArray(StandardCharsets.UTF_8))
        return bytesToHex(digest, uppercase = false)
    }

    fun sha256HexUpper(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(input.toByteArray(StandardCharsets.UTF_8))
        return bytesToHex(digest, uppercase = true)
    }

    /**
     * ZTE GoForm AD token used by zte-v3.0b.min.txt:
     * hex_md5(hex_md5(wa_inner_version + cr_version) + RD)
     */
    fun computeAdToken(waInnerVersion: String, crVersion: String, rd: String): String {
        val versionHash = md5Hex(waInnerVersion + crVersion)
        return md5Hex(versionHash + rd)
    }

    /**
     * Alternative SHA-256 AD token used by newer MC888/MC889 firmware:
     * SHA256_LOWER(SHA256_LOWER(wa_inner_version + cr_version) + RD)
     */
    fun computeAdTokenSha256(waInnerVersion: String, crVersion: String, rd: String): String {
        val versionHash = sha256HexLower(waInnerVersion + crVersion)
        return sha256HexLower(versionHash + rd)
    }

    fun sha256HexLower(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(input.toByteArray(StandardCharsets.UTF_8))
        return bytesToHex(digest, uppercase = false)
    }

    /**
     * ZTE challenge-response password encoding for modern firmware with LD nonce (WEB_ATTR_IF_SUPPORT_SHA256=2):
     * SHA256_UPPER(SHA256_UPPER(password) + LD)
     */
    fun encodePasswordSha256WithLd(password: String, ld: String): String {
        val pwdHash = sha256HexUpper(password)
        return sha256HexUpper(pwdHash + ld)
    }

    /**
     * ZTE MF286D / WEB_ATTR_IF_SUPPORT_SHA256=1 password encoding:
     * SHA256_UPPER(Base64(password))
     */
    fun encodePasswordSha256OfBase64(password: String): String {
        return sha256HexUpper(base64(password))
    }

    fun base64(input: String): String =
        base64Bytes(input.toByteArray(StandardCharsets.UTF_8))

    private fun base64Bytes(bytes: ByteArray): String {
        val sb = StringBuilder(((bytes.size + 2) / 3) * 4)
        var i = 0
        while (i < bytes.size) {
            val b0 = bytes[i].toInt() and 0xFF
            val b1 = if (i + 1 < bytes.size) bytes[i + 1].toInt() and 0xFF else 0
            val b2 = if (i + 2 < bytes.size) bytes[i + 2].toInt() and 0xFF else 0
            val triplet = (b0 shl 16) or (b1 shl 8) or b2

            sb.append(BASE64_ALPHABET[(triplet ushr 18) and 0x3F])
            sb.append(BASE64_ALPHABET[(triplet ushr 12) and 0x3F])
            sb.append(if (i + 1 < bytes.size) BASE64_ALPHABET[(triplet ushr 6) and 0x3F] else '=')
            sb.append(if (i + 2 < bytes.size) BASE64_ALPHABET[triplet and 0x3F] else '=')
            i += 3
        }
        return sb.toString()
    }

    fun bytesToHex(bytes: ByteArray, uppercase: Boolean = false): String {
        val fmt = if (uppercase) "%02X" else "%02x"
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            sb.append(String.format(fmt, b))
        }
        return sb.toString()
    }
}
