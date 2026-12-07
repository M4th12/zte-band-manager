package it.zteband.manager.zte

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.URLDecoder

class ZteRouterClientTest {
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun loginFetchSnapshotApplyBandsDnsAndReboot() = runTest {
        var loggedIn = false
        val postedForms = mutableListOf<Map<String, String>>()
        val referers = mutableListOf<String?>()

        val wa = "BD_MF286DV1.0"
        val cr = "CR_MF286DV1.0"
        val rd = "RD987654"
        val ld = "LD_NONCE_1"
        val expectedAd = ZteCrypto.computeAdToken(wa, cr, rd)
        val expectedLoginPwd = ZteCrypto.encodePasswordSha256WithLd("secret", ld)

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                referers.add(request.getHeader("Referer"))
                val url = request.requestUrl!!
                if (url.encodedPath == "/goform/goform_get_cmd_process") {
                    val cmd = url.queryParameter("cmd").orEmpty()
                    return when {
                        cmd.startsWith("loginfo,LD") -> {
                            val flag = if (loggedIn) "ok" else ""
                            MockResponse().setBody(
                                """{"loginfo":"$flag","LD":"$ld","RD":"$rd","wa_inner_version":"$wa","cr_version":"$cr","psw_fail_num_str":"5","login_lock_time":"-1"}"""
                            )
                        }
                        cmd == "wa_inner_version,cr_version,RD" -> {
                            MockResponse().setBody("""{"wa_inner_version":"$wa","cr_version":"$cr","RD":"$rd"}""")
                        }
                        cmd.contains("lte_rsrp") -> {
                            MockResponse().setBody(
                                """
                                {
                                  "loginfo":"ok",
                                  "dns_mode":"manual",
                                  "prefer_dns_manual":"1.1.1.1",
                                  "standby_dns_manual":"1.0.0.1",
                                  "network_type":"LTE_A",
                                  "mcc":"222",
                                  "mnc":"01",
                                  "rssi":"-63",
                                  "rsrq":"-7",
                                  "lte_rsrp":"-88",
                                  "wan_lte_ca":"ca_activated",
                                  "lte_ca_pcell_band":"3",
                                  "lte_ca_pcell_bandwidth":"20",
                                  "lte_ca_scell_info":"1,100,7,3100,20;2,101,1,100,15;",
                                  "lte_ca_pcell_arfcn":"1300",
                                  "Z_SINR":"17.5",
                                  "Z_CELL_ID":"1715004",
                                  "Z_eNB_id":"31604748",
                                  "wan_ipaddr":"10.12.34.56",
                                  "ppp_status":"ppp_connected",
                                  "lte_band_lock":"0x80045",
                                  "net_select":"NETWORK_auto",
                                  "network_provider":"TIM",
                                  "lte_pci":"142",
                                  "realtime_time":"3665",
                                  "realtime_rx_thrpt":"2500000",
                                  "realtime_tx_thrpt":"500000",
                                  "realtime_rx_bytes":"104857600",
                                  "realtime_tx_bytes":"10485760",
                                  "monthly_rx_bytes":"2147483648",
                                  "monthly_tx_bytes":"536870912"
                                }
                                """.trimIndent()
                            )
                        }
                        else -> MockResponse().setBody("{}")
                    }
                } else if (url.encodedPath == "/goform/goform_set_cmd_process") {
                    val form = parseForm(request.body.readUtf8())
                    postedForms.add(form)
                    if (form["goformId"] == "LOGIN") {
                        assertEquals(expectedLoginPwd, form["password"])
                        loggedIn = true
                    }
                    return MockResponse().setBody("""{"result":"success"}""")
                }
                return MockResponse().setResponseCode(404)
            }
        }

        val client = ZteRouterClient()
        client.updateConfig(
            RouterConfig(
                baseUrl = server.url("/").toString(),
                username = "admin",
                password = "secret"
            )
        )

        val snap = client.fetchSnapshot().getOrThrow()
        assertEquals("-88dBm", snap.rsrp)
        assertEquals("-7dB", snap.rsrq)
        assertEquals("17.5dB", snap.sinr)
        assertEquals(true, snap.is4GPlus)
        assertEquals("3", snap.pcellBand)
        assertEquals("20MHz", snap.pcellBandwidth)
        assertEquals(2, snap.scellList.size)
        assertEquals("B7 (@20MHz)", snap.scellList[0].formatLabel())
        assertEquals(listOf(1, 3, 7, 20), snap.allowedBands)
        assertEquals("123456", snap.enbId)
        assertEquals("https://lteitaly.it/internal/map.php#bts=2221.123456", snap.lteItalyUrl)
        assertEquals("TIM", snap.operatorName)
        assertEquals("Connesso", snap.connectionStatus)
        assertEquals("1.1.1.1", snap.preferDnsManual)

        val plan = client.applyBandSelection("3m+1+7", force4G = true).getOrThrow()
        assertEquals("3m+1+7", plan.normalizedExpression)
        // postedForms[0] = LOGIN, [1] = SET_BEARER_PREFERENCE, [2] = SET_LTE_BAND_LOCK (0x4), [3] = SET_LTE_BAND_LOCK (0x45)
        assertEquals("SET_BEARER_PREFERENCE", postedForms[1]["goformId"])
        assertEquals("Only_LTE", postedForms[1]["BearerPreference"])
        assertEquals(expectedAd, postedForms[1]["AD"])

        assertEquals("SET_LTE_BAND_LOCK", postedForms[2]["goformId"])
        assertEquals("0x4", postedForms[2]["lte_band_lock"])
        assertEquals(expectedAd, postedForms[2]["AD"])

        assertEquals("SET_LTE_BAND_LOCK", postedForms[3]["goformId"])
        assertEquals("0x45", postedForms[3]["lte_band_lock"])
        assertEquals(expectedAd, postedForms[3]["AD"])

        assertTrue(client.setDnsSettings(false, "8.8.8.8", "8.8.4.4").isSuccess)
        assertEquals("ROUTER_DNS_SETTING", postedForms[4]["goformId"])
        assertEquals("manual", postedForms[4]["dns_mode"])
        assertEquals("8.8.8.8", postedForms[4]["prefer_dns_manual"])
        assertEquals("8.8.4.4", postedForms[4]["standby_dns_manual"])

        assertTrue(client.rebootRouter().isSuccess)
        assertEquals("REBOOT_DEVICE", postedForms[5]["goformId"])

        assertTrue(referers.all { it?.endsWith("/index.html") == true })
    }

    @Test
    fun supportsMf286dSha256OfBase64WhenConfigJsSetsMode1OrFallback() = runTest {
        val expectedPwd = ZteCrypto.encodePasswordSha256OfBase64("secret")
        var seenAd: String? = null
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val url = request.requestUrl!!
                return when (url.encodedPath) {
                    "/index.html" -> MockResponse().setBody("<html></html>")
                    "/js/config/config.js" -> MockResponse().setBody("define({ WEB_ATTR_IF_SUPPORT_SHA256: 1 });")
                    "/goform/goform_get_cmd_process" -> MockResponse().setBody(
                        """{"loginfo":"","LD":"IGNORED_LD","RD":"RD1","wa_inner_version":"WA1","cr_version":"CR1"}"""
                    )
                    "/goform/goform_set_cmd_process" -> {
                        val form = parseForm(request.body.readUtf8())
                        seenAd = form["AD"]
                        if (form["password"] == expectedPwd) {
                            MockResponse().setBody("""{"result":"0"}""")
                        } else {
                            MockResponse().setBody("""{"result":"1"}""")
                        }
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val client = ZteRouterClient()
        client.updateConfig(RouterConfig(baseUrl = server.url("/").toString(), password = "secret"))
        val res = client.testConnectionAndLogin()
        assertTrue(res.isSuccess)
        assertEquals(ZteCrypto.computeAdToken("WA1", "CR1", "RD1"), seenAd)
    }

    @Test
    fun fallsBackToSha256OfBase64WhenConfigJsAbsentAndSha256LdReturns1() = runTest {
        val expectedPwd = ZteCrypto.encodePasswordSha256OfBase64("secret")
        val triedPasswords = mutableListOf<String?>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val url = request.requestUrl!!
                return when (url.encodedPath) {
                    "/goform/goform_get_cmd_process" -> MockResponse().setBody(
                        """{"loginfo":"","LD":"SOME_LD","RD":"RD1","wa_inner_version":"WA1","cr_version":"CR1"}"""
                    )
                    "/goform/goform_set_cmd_process" -> {
                        val form = parseForm(request.body.readUtf8())
                        triedPasswords.add(form["password"])
                        if (form["password"] == expectedPwd) {
                            MockResponse().setBody("""{"result":"success"}""")
                        } else {
                            MockResponse().setBody("""{"result":"1"}""")
                        }
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val client = ZteRouterClient()
        client.updateConfig(RouterConfig(baseUrl = server.url("/").toString(), password = "secret"))
        val res = client.testConnectionAndLogin()
        assertTrue(res.isSuccess)
        assertEquals(2, triedPasswords.size)
    }

    @Test
    fun ignoresPositiveLockTimeWhenAttemptsRemainAndBlocksOnlyWhenZero() = runTest {
        val expectedPwd = ZteCrypto.encodePasswordSha256OfBase64("secret")
        var failRemaining = "5"
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val url = request.requestUrl!!
                return when (url.encodedPath) {
                    "/index.html" -> MockResponse().setBody("<html></html>")
                    "/js/config/config.js" -> MockResponse().setBody("define({ WEB_ATTR_IF_SUPPORT_SHA256: 1 });")
                    "/goform/goform_get_cmd_process" -> MockResponse().setBody(
                        """{"loginfo":"","LD":"","RD":"RD1","wa_inner_version":"WA1","cr_version":"CR1","psw_fail_num_str":"$failRemaining","login_lock_time":"4737"}"""
                    )
                    "/goform/goform_set_cmd_process" -> {
                        val form = parseForm(request.body.readUtf8())
                        if (form["password"] == expectedPwd) {
                            MockResponse().setBody("""{"result":"0"}""")
                        } else {
                            MockResponse().setBody("""{"result":"3"}""")
                        }
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val client = ZteRouterClient()
        client.updateConfig(RouterConfig(baseUrl = server.url("/").toString(), password = "secret"))
        assertTrue(client.testConnectionAndLogin().isSuccess)

        failRemaining = "0"
        val lockedResult = client.testConnectionAndLogin()
        assertTrue(lockedResult.isFailure)
        val err = lockedResult.exceptionOrNull() as ZteApiException
        assertEquals("LOGIN_LOCKED", err.code)
    }

    @Test
    fun rejectsBadPasswordWithZteApiException() = runTest {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val url = request.requestUrl!!
                return when (url.encodedPath) {
                    "/goform/goform_get_cmd_process" -> MockResponse().setBody("""{"loginfo":"","LD":"LD1"}""")
                    "/goform/goform_set_cmd_process" -> MockResponse().setBody("""{"result":"3"}""")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val client = ZteRouterClient()
        client.updateConfig(RouterConfig(baseUrl = server.url("/").toString(), password = "wrong"))
        val result = client.testConnectionAndLogin()
        assertTrue(result.isFailure)
        val err = result.exceptionOrNull() as ZteApiException
        assertEquals("LOGIN_BAD_PWD", err.code)
    }

    private fun parseForm(raw: String): Map<String, String> {
        if (raw.isBlank()) return emptyMap()
        return raw.split("&").associate { pair ->
            val idx = pair.indexOf('=')
            if (idx == -1) {
                URLDecoder.decode(pair, "UTF-8") to ""
            } else {
                URLDecoder.decode(pair.substring(0, idx), "UTF-8") to
                    URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
            }
        }
    }
}
