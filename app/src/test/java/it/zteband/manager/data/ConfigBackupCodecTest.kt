package it.zteband.manager.data

import it.zteband.manager.zte.AppBackupConfig
import it.zteband.manager.zte.BandPreset
import it.zteband.manager.zte.RouterProfile
import org.junit.Assert.assertEquals
import org.junit.Test

class ConfigBackupCodecTest {

    @Test
    fun roundTripMultipleRoutersWithNicknamesAndPresets() {
        val original = AppBackupConfig(
            activeRouterId = "r2",
            routers = listOf(
                RouterProfile(
                    id = "r1",
                    nickname = "Casa \"MF286D\"",
                    baseUrl = "http://192.168.0.1",
                    username = "admin",
                    password = "p@ss\\word\n1",
                    rememberPassword = true
                ),
                RouterProfile(
                    id = "r2",
                    nickname = "Ufficio MC801A",
                    baseUrl = "http://192.168.1.1",
                    username = "admin",
                    password = "secret2",
                    rememberPassword = false
                )
            ),
            presets = listOf(
                BandPreset("p1", "Gaming", "3m+1+7", force4G = true),
                BandPreset("p2", "AUTO", "AUTO", force4G = false)
            )
        )

        val json = ConfigBackupCodec.encode(original, includePasswords = true)
        val decoded = ConfigBackupCodec.decode(json)

        assertEquals("r2", decoded.activeRouterId)
        assertEquals(2, decoded.routers.size)
        assertEquals("Casa \"MF286D\"", decoded.routers[0].nickname)
        assertEquals("p@ss\\word\n1", decoded.routers[0].password)
        // rememberPassword=false strips password on export
        assertEquals("", decoded.routers[1].password)
        assertEquals(2, decoded.presets.size)
        assertEquals("Gaming", decoded.presets[0].name)
        assertEquals("3m+1+7", decoded.presets[0].expression)
        assertEquals(true, decoded.presets[0].force4G)
    }
}
