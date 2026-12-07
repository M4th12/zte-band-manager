package it.zteband.manager.zte

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class ZteBandUtilsTest {

    @Test
    fun parseBandExpression_autoMatchesZteV30bMask() {
        val plan = ZteBandUtils.parseBandExpression("auto")
        assertEquals("0x20080800C5", plan.lteBandHex)
        assertNull(plan.mainBandHex)
        assertEquals("AUTO", plan.normalizedExpression)
    }

    @Test
    fun parseBandExpression_singleAndMultipleBandsWith0xPrefix() {
        // B1 (1) + B3 (4) + B20 (0x80000) -> 0x80005
        val plan = ZteBandUtils.parseBandExpression("1+3+20")
        assertEquals("0x80005", plan.lteBandHex)
        assertNull(plan.mainBandHex)
        assertEquals("1+3+20", plan.normalizedExpression)
    }

    @Test
    fun parseBandExpression_withMainBand() {
        val plan = ZteBandUtils.parseBandExpression("3m+1+7")
        assertEquals("0x4", plan.mainBandHex)
        assertEquals("0x45", plan.lteBandHex)
        assertEquals("3m+1+7", plan.normalizedExpression)
    }

    @Test
    fun decodeLteBands_decodesZteV30bAllBandsMask() {
        val decoded = ZteBandUtils.decodeLteBands("0x20080800C5")
        assertEquals(listOf(1, 3, 7, 8, 20, 28, 38), decoded)
        assertEquals("B1+B3+B7+B8+B20+B28+B38", ZteBandUtils.formatLteBands(decoded))
    }

    @Test
    fun parseScellInfo_matchesZteV30bFormat() {
        val scells = ZteBandUtils.parseScellInfo("1,100,3,1300,20;2,101,7,3100,15;")
        assertEquals(2, scells.size)
        assertEquals("B3 (@20MHz)", scells[0].formatLabel())
        assertEquals("B7 (@15MHz)", scells[1].formatLabel())
    }

    @Test
    fun computeEnbId_matchesTruncDiv256() {
        // 123456 * 256 + 12 = 31604748 -> 31604748 / 256 = 123456
        assertEquals("123456", ZteBandUtils.computeEnbId("31604748"))
        assertEquals("6699", ZteBandUtils.computeEnbId("", "1715004"))
    }

    @Test
    fun buildLteItalyUrl_normalizesItalianPlmns() {
        assertEquals(
            "https://lteitaly.it/internal/map.php#bts=2221.12345",
            ZteBandUtils.buildLteItalyUrl("222", "01", "12345")
        )
        assertEquals(
            "https://lteitaly.it/internal/map.php#bts=22288.12345",
            ZteBandUtils.buildLteItalyUrl("222", "99", "12345")
        )
        assertEquals(
            "https://lteitaly.it/internal/map.php#bts=22288.123456",
            ZteBandUtils.buildLteItalyUrl("222", "50", "123456")
        )
    }

    @Test
    fun parseDnsInput_validatesAutoAndManual() {
        val auto = ZteBandUtils.parseDnsInput(true, "", "")
        assertEquals("auto", auto.dnsMode)

        val manual = ZteBandUtils.parseDnsInput(false, "1.1.1.1", "1.0.0.1")
        assertEquals("manual", manual.dnsMode)
        assertEquals("1.1.1.1", manual.preferDns)
        assertEquals("1.0.0.1", manual.standbyDns)

        assertThrows(IllegalArgumentException::class.java) {
            ZteBandUtils.parseDnsInput(false, "invalid-ip", "")
        }
    }
}
