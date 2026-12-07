package it.zteband.manager.zte

import org.junit.Assert.assertEquals
import org.junit.Test

class ZteCryptoTest {

    @Test
    fun computeAdToken_matchesDoubleMd5Formula() {
        val wa = "BD_MF286DV1.0.0B01"
        val cr = "CR_MF286DV1.0.0B01"
        val rd = "1234567890abcdef"
        val expected = ZteCrypto.md5Hex(ZteCrypto.md5Hex(wa + cr) + rd)
        assertEquals(32, expected.length)
        assertEquals(expected, ZteCrypto.computeAdToken(wa, cr, rd))
        // Known vector: md5(md5("ab") + "c")
        val known = ZteCrypto.md5Hex(ZteCrypto.md5Hex("ab") + "c")
        assertEquals(known, ZteCrypto.computeAdToken("a", "b", "c"))
    }

    @Test
    fun encodePasswordSha256WithLd_produces64CharUppercaseHex() {
        val ld = "ABCD1234"
        val encoded = ZteCrypto.encodePasswordSha256WithLd("admin123", ld)
        val expected = ZteCrypto.sha256HexUpper(ZteCrypto.sha256HexUpper("admin123") + ld)
        assertEquals(64, encoded.length)
        assertEquals(encoded.uppercase(), encoded)
        assertEquals(expected, encoded)
    }

    @Test
    fun encodePasswordSha256OfBase64_matchesMf286dSpec() {
        val encoded = ZteCrypto.encodePasswordSha256OfBase64("admin123")
        val expected = ZteCrypto.sha256HexUpper(ZteCrypto.base64("admin123"))
        assertEquals(64, encoded.length)
        assertEquals(expected, encoded)
    }

    @Test
    fun base64_encodesStandardStrings() {
        assertEquals("YWRtaW4=", ZteCrypto.base64("admin"))
    }
}
