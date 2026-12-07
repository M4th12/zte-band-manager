package it.zteband.manager.zte

import it.zteband.manager.data.JsonCodec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

class InMemoryCookieJar : CookieJar {
    private val store = ConcurrentHashMap<String, MutableList<Cookie>>()

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        val list = store.getOrPut(url.host) { mutableListOf() }
        synchronized(list) {
            for (cookie in cookies) {
                list.removeAll { it.name == cookie.name }
                list.add(cookie)
            }
        }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val list = store[url.host] ?: return emptyList()
        synchronized(list) {
            return list.toList()
        }
    }

    fun isEmpty(): Boolean = store.isEmpty()

    fun clear() {
        store.clear()
    }
}

class ZteRouterClient {
    private val cookieJar = InMemoryCookieJar()
    private val client = OkHttpClient.Builder()
        .cookieJar(cookieJar)
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .writeTimeout(8, TimeUnit.SECONDS)
        .build()

    private val authMutex = Mutex()

    @Volatile
    private var config = RouterConfig()

    @Volatile
    private var lastKnownLteBandMask: String = ZteBandUtils.AUTO_BANDS_HEX

    @Volatile
    private var cachedWebConfig: ZteWebConfig? = null

    private data class ZteWebConfig(
        val sha256Mode: String?,
        val multiUser: Boolean,
        val adUsesSha256: Boolean = false,
        val loginSendsAd: Boolean? = null,
        val source: String = "none"
    )

    fun updateConfig(newConfig: RouterConfig) {
        val normalizedUrl = normalizeBaseUrl(newConfig.baseUrl)
        val updated = newConfig.copy(baseUrl = normalizedUrl)
        if (updated.baseUrl != config.baseUrl || updated.username != config.username || updated.password != config.password) {
            cookieJar.clear()
            cachedWebConfig = null
        }
        config = updated
    }

    fun resetSession() {
        cookieJar.clear()
        cachedWebConfig = null
        client.connectionPool.evictAll()
    }

    fun evictIdleConnections() {
        client.connectionPool.evictAll()
    }

    suspend fun testConnectionAndLogin(): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            resetSession()
            ensureAuthenticated(forceLogin = true)
        }
    }

    suspend fun fetchSnapshot(): Result<SignalSnapshot> = withContext(Dispatchers.IO) {
        runCatching {
            ensureAuthenticated(forceLogin = false)
            var data = getCmdMap(STATUS_CMD_FIELDS)

            // If session expired mid-flight and router returns empty loginfo != ok when password is set
            val loginfo = data.str("loginfo")
            if (config.password.isNotEmpty() && loginfo.isNotEmpty() && !isLoggedInFlag(loginfo)) {
                ensureAuthenticated(forceLogin = true)
                data = getCmdMap(STATUS_CMD_FIELDS)
            }

            val zEnbId = data.str("Z_eNB_id")
            val zCellId = data.str("Z_CELL_ID")
            val enbId = ZteBandUtils.computeEnbId(zEnbId, zCellId)
            val mcc = data.str("mcc")
            val mnc = data.str("mnc")
            val plmn = (mcc + mnc).trim()
            val lteItalyUrl = ZteBandUtils.buildLteItalyUrl(mcc, mnc, enbId)

            val scellList = ZteBandUtils.parseScellInfo(data.str("lte_ca_scell_info"))
            val networkType = data.str("network_type").ifEmpty { "--" }
            val wanLteCa = data.str("wan_lte_ca")
            val is4GPlus = wanLteCa.equals("ca_activated", ignoreCase = true) ||
                networkType.equals("LTE_A", ignoreCase = true) ||
                scellList.isNotEmpty()

            val rawMask = data.str("lte_band_lock")
            if (rawMask.isNotEmpty()) {
                lastKnownLteBandMask = rawMask
            }
            val allowedBands = ZteBandUtils.decodeLteBands(rawMask)

            val nrRsrpRaw = data.str("Z5g_rsrp").ifEmpty { data.str("nr5g_rsrp") }
            val nrRsrqRaw = data.str("Z5g_rsrq").ifEmpty { data.str("nr5g_rsrq") }
            val nrSinrRaw = data.str("Z5g_SINR").ifEmpty { data.str("nr5g_snr") }

            val nrRsrp = nrRsrpRaw.takeIf { it.isNotEmpty() }?.let { ZteBandUtils.formatSignalMetric(it, "dBm") }
            val nrRsrq = nrRsrqRaw.takeIf { it.isNotEmpty() }?.let { ZteBandUtils.formatSignalMetric(it, "dB") }
            val nrSinr = nrSinrRaw.takeIf { it.isNotEmpty() }?.let { ZteBandUtils.formatSignalMetric(it, "dB") }

            val pcellBand = data.str("lte_ca_pcell_band").removePrefix("B").ifEmpty { "--" }
            val pcellBwRaw = data.str("lte_ca_pcell_bandwidth")
            val pcellBandwidth = when {
                pcellBwRaw.isEmpty() -> "--"
                pcellBwRaw.contains("MHz", ignoreCase = true) -> pcellBwRaw
                else -> "${pcellBwRaw}MHz"
            }

            val rsrqRaw = data.str("rsrq").ifEmpty { data.str("Z_rsrq") }
            val pciVal = data.str("lte_pci").ifEmpty { data.str("nr5g_pci") }.takeIf { it.isNotEmpty() }
            val netMode = data.str("net_select").ifEmpty { "NETWORK_auto" }
            val has5G = nrRsrp != null || networkType.contains("5G", ignoreCase = true) || netMode.contains("5G", ignoreCase = true)

            SignalSnapshot(
                rsrp = ZteBandUtils.formatSignalMetric(data.str("lte_rsrp"), "dBm"),
                rsrq = ZteBandUtils.formatSignalMetric(rsrqRaw, "dB"),
                sinr = ZteBandUtils.formatSignalMetric(data.str("Z_SINR"), "dB"),
                rssi = ZteBandUtils.formatSignalMetric(data.str("rssi"), "dBm"),
                nrRsrp = nrRsrp,
                nrRsrq = nrRsrq,
                nrSinr = nrSinr,
                pcellBand = pcellBand,
                pcellBandwidth = pcellBandwidth,
                scellList = scellList,
                pcellArfcn = data.str("lte_ca_pcell_arfcn").takeIf { it.isNotEmpty() },
                scellArfcn = data.str("lte_ca_scell_arfcn").takeIf { it.isNotEmpty() },
                pci = pciVal,
                networkType = networkType,
                is4GPlus = is4GPlus,
                cellId = zEnbId.ifEmpty { zCellId }.ifEmpty { "--" },
                enbId = enbId,
                plmn = plmn,
                operatorName = data.str("network_provider").takeIf { it.isNotEmpty() },
                connectionStatus = ZteBandUtils.mapPppStatus(data.str("ppp_status")),
                lteItalyUrl = lteItalyUrl,
                wanIp = data.str("wan_ipaddr").takeIf { it.isNotEmpty() },
                ipv6WanIp = data.str("ipv6_wan_ipaddr").takeIf { it.isNotEmpty() },
                dnsMode = data.str("dns_mode").ifEmpty { "auto" },
                preferDnsManual = data.str("prefer_dns_manual"),
                standbyDnsManual = data.str("standby_dns_manual"),
                allowedBands = allowedBands,
                rawLteBandMask = rawMask,
                networkMode = netMode,
                supportedNetworkModes = ZteBandUtils.defaultNetworkModes(include5G = has5G),
                connectTimeSeconds = data.str("realtime_time").toLongOrNull(),
                dlRateBytesPerSec = data.str("realtime_rx_thrpt").toLongOrNull(),
                ulRateBytesPerSec = data.str("realtime_tx_thrpt").toLongOrNull(),
                sessionDlBytes = data.str("realtime_rx_bytes").toLongOrNull(),
                sessionUlBytes = data.str("realtime_tx_bytes").toLongOrNull(),
                totalDlBytes = data.str("monthly_rx_bytes").toLongOrNull(),
                totalUlBytes = data.str("monthly_tx_bytes").toLongOrNull()
            )
        }
    }

    suspend fun applyBandSelection(
        expression: String,
        force4G: Boolean,
        onProgress: ((String) -> Unit)? = null
    ): Result<BandSelectionPlan> = withContext(Dispatchers.IO) {
        runCatching {
            val plan = ZteBandUtils.parseBandExpression(expression)
            ensureAuthenticated(forceLogin = false)

            if (force4G) {
                onProgress?.invoke("Impostazione Solo 4G (Only_LTE)...")
                postSetWithAd(
                    goformId = "SET_BEARER_PREFERENCE",
                    params = mapOf("BearerPreference" to "Only_LTE")
                )
            }

            if (plan.mainBandHex != null) {
                onProgress?.invoke("Blocco banda principale...")
                postSetWithAd(
                    goformId = "SET_LTE_BAND_LOCK",
                    params = mapOf("lte_band_lock" to plan.mainBandHex)
                )
                onProgress?.invoke("Attesa aggregazione (2s)...")
                delay(2000L)
            }

            onProgress?.invoke("Applicazione bande (${plan.normalizedExpression})...")
            postSetWithAd(
                goformId = "SET_LTE_BAND_LOCK",
                params = mapOf("lte_band_lock" to plan.lteBandHex)
            )
            lastKnownLteBandMask = plan.lteBandHex
            plan
        }
    }

    suspend fun setNetworkMode(modeCode: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            ensureAuthenticated(forceLogin = false)
            val cleanMode = modeCode.trim()
            postSetWithAd(
                goformId = "SET_BEARER_PREFERENCE",
                params = mapOf("BearerPreference" to cleanMode)
            )
            cleanMode
        }
    }

    suspend fun setDnsSettings(
        autoMode: Boolean,
        primaryDns: String,
        secondaryDns: String
    ): Result<DnsConfigPlan> = withContext(Dispatchers.IO) {
        runCatching {
            val plan = ZteBandUtils.parseDnsInput(autoMode, primaryDns, secondaryDns)
            ensureAuthenticated(forceLogin = false)
            postSetWithAd(
                goformId = "ROUTER_DNS_SETTING",
                params = mapOf(
                    "dns_mode" to plan.dnsMode,
                    "prefer_dns_manual" to plan.preferDns,
                    "standby_dns_manual" to plan.standbyDns
                )
            )
            plan
        }
    }

    suspend fun rebootRouter(): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            ensureAuthenticated(forceLogin = false)
            postSetWithAd(goformId = "REBOOT_DEVICE", params = emptyMap())
            resetSession()
        }
    }

    private suspend fun ensureAuthenticated(forceLogin: Boolean) = authMutex.withLock {
        if (forceLogin) {
            cookieJar.clear()
            cachedWebConfig = null
        }

        // Initialize session cookies on GoAhead web servers when starting a fresh session.
        var indexHtml = ""
        if (cookieJar.isEmpty() || cachedWebConfig == null) {
            indexHtml = runCatching { executeGetText("/index.html") }.getOrDefault("")
        }

        val stateMap = fetchLoginStateWithRetry()
        val loginfo = stateMap.str("loginfo")
        val ld = stateMap.str("LD")
        val rd = stateMap.str("RD")
        val wa = stateMap.str("wa_inner_version")
        val cr = stateMap.str("cr_version")
        val pswFail = stateMap.str("psw_fail_num_str")
        val lockTime = stateMap.str("login_lock_time")

        if (!forceLogin && isLoggedInFlag(loginfo)) {
            return@withLock
        }

        if (isLoggedInFlag(loginfo) && config.password.isEmpty()) {
            return@withLock
        }

        if (config.password.isEmpty()) {
            throw ZteApiException(
                "AUTH_REQUIRED",
                "Login richiesto dal router ZTE: inserisci la password nelle impostazioni."
            )
        }

        val lockSec = lockTime.toIntOrNull()
        val failRemaining = pswFail.toIntOrNull()
        val isActuallyLocked = lockSec != null && lockSec > 0 && (failRemaining == null || failRemaining <= 0)
        if (isActuallyLocked) {
            throw ZteApiException(
                "LOGIN_LOCKED",
                "Router bloccato per troppi tentativi falliti: attendi $lockSec secondi (oppure riavvia il router per sbloccarlo subito). [pswFail=$pswFail, lockTime=$lockTime, wa=$wa]"
            )
        }

        val webConfig = cachedWebConfig ?: fetchWebConfig(indexHtml).also { cachedWebConfig = it }
        val adToken = computeAd(wa, cr, rd, webConfig.adUsesSha256)

        val attempts = buildLoginAttempts(
            password = config.password,
            username = config.username.ifBlank { "admin" },
            ld = ld,
            adToken = adToken,
            webConfig = webConfig,
            maxUnknownAttempts = if (failRemaining != null && failRemaining <= 2) 1 else 2
        )

        val triedLabels = mutableListOf<String>()
        var lastResult = ""
        for ((index, attempt) in attempts.withIndex()) {
            triedLabels.add(attempt.label)
            val fields = linkedMapOf(
                "isTest" to "false",
                "goformId" to attempt.goformId
            )
            if (attempt.username != null) {
                fields["user"] = attempt.username
            }
            fields["password"] = attempt.encodedPassword
            if (attempt.adToken.isNotEmpty()) {
                fields["AD"] = attempt.adToken
            }

            val resp = executePostForm("/goform/goform_set_cmd_process", fields)
            val result = extractResultCode(resp)
            if (result == null || isSuccessResult(result)) {
                return@withLock
            }
            lastResult = result

            // Stop immediately on lockout or active duplicate session.
            if (result == "4") {
                throw ZteApiException(
                    "LOGIN_LOCKED",
                    "Troppi tentativi di login falliti: attendi qualche minuto o riavvia il router (codice 4). [pswFail=$pswFail, wa=$wa]"
                )
            }
            if (result == "2") {
                throw ZteApiException(
                    "LOGIN_DUPLICATE",
                    "Un altro utente è già connesso al router (codice 2)."
                )
            }
            // If config.js explicitly identified the exact mode and password failed with "3", don't retry other encodings.
            if (result == "3" && webConfig.sha256Mode != null) {
                throw ZteApiException(
                    "LOGIN_BAD_PWD",
                    "Password del router errata (codice 3). [sha256=${webConfig.sha256Mode}, multi=${webConfig.multiUser}, src=${webConfig.source}, wa=$wa]"
                )
            }
            // Never burn the router's final remaining attempt automatically.
            if (index < attempts.lastIndex) {
                val postFail = runCatching { getCmdMap("psw_fail_num_str").str("psw_fail_num_str").toIntOrNull() }.getOrNull()
                if (postFail != null && postFail <= 1) {
                    break
                }
            }
        }

        val diag = "sha256=${webConfig.sha256Mode ?: "unk"}, multi=${webConfig.multiUser}, src=${webConfig.source}, hasLd=${ld.isNotEmpty()}, hasRd=${rd.isNotEmpty()}, pswFail=$pswFail, lockTime=$lockTime, wa=$wa, tried=${triedLabels.joinToString(">")}"
        when (lastResult) {
            "3" -> throw ZteApiException("LOGIN_BAD_PWD", "Password del router errata (codice 3). [$diag]")
            else -> throw ZteApiException("LOGIN_ERR_$lastResult", "Login ZTE fallito (risultato: $lastResult). [$diag]")
        }
    }

    private data class LoginAttempt(
        val label: String,
        val goformId: String,
        val username: String?,
        val encodedPassword: String,
        val adToken: String
    )

    private fun buildLoginAttempts(
        password: String,
        username: String,
        ld: String,
        adToken: String,
        webConfig: ZteWebConfig,
        maxUnknownAttempts: Int = 2
    ): List<LoginAttempt> {
        val list = mutableListOf<LoginAttempt>()
        val sha256Ld = if (ld.isNotEmpty()) ZteCrypto.encodePasswordSha256WithLd(password, ld) else null
        val sha256LdUpper = if (ld.isNotEmpty() && ld.uppercase() != ld) {
            ZteCrypto.encodePasswordSha256WithLd(password, ld.uppercase())
        } else {
            null
        }
        val sha256Base64 = ZteCrypto.encodePasswordSha256OfBase64(password)
        val plainBase64 = ZteCrypto.base64(password)
        val primaryGoform = if (webConfig.multiUser) "LOGIN_MULTI_USER" else "LOGIN"
        val primaryUser = if (webConfig.multiUser) username else null
        val preferAd = webConfig.loginSendsAd ?: true

        when (webConfig.sha256Mode) {
            "0" -> {
                if (preferAd && adToken.isNotEmpty()) {
                    list += LoginAttempt("B64+AD", primaryGoform, primaryUser, plainBase64, adToken)
                    list += LoginAttempt("B64", primaryGoform, primaryUser, plainBase64, "")
                } else {
                    list += LoginAttempt("B64", primaryGoform, primaryUser, plainBase64, "")
                    if (adToken.isNotEmpty()) {
                        list += LoginAttempt("B64+AD", primaryGoform, primaryUser, plainBase64, adToken)
                    }
                }
            }
            "1" -> {
                if (preferAd && adToken.isNotEmpty()) {
                    list += LoginAttempt("SHA256_B64+AD", primaryGoform, primaryUser, sha256Base64, adToken)
                    list += LoginAttempt("SHA256_B64", primaryGoform, primaryUser, sha256Base64, "")
                } else {
                    list += LoginAttempt("SHA256_B64", primaryGoform, primaryUser, sha256Base64, "")
                    if (adToken.isNotEmpty()) {
                        list += LoginAttempt("SHA256_B64+AD", primaryGoform, primaryUser, sha256Base64, adToken)
                    }
                }
            }
            "2" -> {
                if (sha256Ld != null) {
                    if (preferAd && adToken.isNotEmpty()) {
                        list += LoginAttempt("SHA256_LD+AD", primaryGoform, primaryUser, sha256Ld, adToken)
                        list += LoginAttempt("SHA256_LD", primaryGoform, primaryUser, sha256Ld, "")
                    } else {
                        list += LoginAttempt("SHA256_LD", primaryGoform, primaryUser, sha256Ld, "")
                        if (adToken.isNotEmpty()) {
                            list += LoginAttempt("SHA256_LD+AD", primaryGoform, primaryUser, sha256Ld, adToken)
                        }
                    }
                } else {
                    list += LoginAttempt("SHA256_B64", primaryGoform, primaryUser, sha256Base64, adToken)
                }
                if (sha256LdUpper != null) {
                    list += LoginAttempt("SHA256_LDU+AD", primaryGoform, primaryUser, sha256LdUpper, adToken)
                }
            }
            else -> {
                // Unknown config.js: keep fallback list tightly bounded to avoid router lockout.
                val unknownCandidates = mutableListOf<LoginAttempt>()
                if (sha256Ld != null) {
                    unknownCandidates += LoginAttempt("SHA256_LD+AD", primaryGoform, primaryUser, sha256Ld, adToken)
                    unknownCandidates += LoginAttempt("SHA256_B64", primaryGoform, primaryUser, sha256Base64, "")
                    if (adToken.isNotEmpty()) {
                        unknownCandidates += LoginAttempt("SHA256_LD", primaryGoform, primaryUser, sha256Ld, "")
                    }
                } else {
                    unknownCandidates += LoginAttempt("SHA256_B64", primaryGoform, primaryUser, sha256Base64, "")
                    unknownCandidates += LoginAttempt("B64", primaryGoform, primaryUser, plainBase64, "")
                }
                list.addAll(unknownCandidates.take(maxUnknownAttempts.coerceAtLeast(1)))
            }
        }

        return list.distinctBy { Triple(it.goformId, it.encodedPassword, it.adToken) }
    }

    private fun fetchWebConfig(indexHtml: String = ""): ZteWebConfig {
        val html = indexHtml.ifEmpty { runCatching { executeGetText("/index.html") }.getOrDefault("") }
        val discoveredScripts = Regex("""(?:src|data-main)\s*=\s*["']([^"']+\.js(?:\?[^"']*)?)["']""", RegexOption.IGNORE_CASE)
            .findAll(html)
            .map { match ->
                val raw = match.groupValues[1].trim()
                if (raw.startsWith("/")) raw else "/$raw"
            }
            .toList()

        val candidatePaths = (
            listOf(
                "/js/config/config.js",
                "/config/config.js",
                "/js/config/config.json",
                "/js/config/global.js"
            ) + discoveredScripts
        ).distinct()

        var sha256Mode: String? = null
        var multiUser = false
        var source = "none"

        for (path in candidatePaths) {
            val body = runCatching { executeGetText(path) }.getOrNull() ?: continue
            if (body.isBlank()) continue
            val shaMatch = Regex("""WEB_ATTR_IF_SUPPORT_SHA256\s*[:=]\s*["']?([012])["']?""").find(body)
            val multiMatch = Regex("""HAS_MULTI_USER\s*[:=]\s*(true|1|"1"|'1')""", RegexOption.IGNORE_CASE).find(body)
            if (shaMatch != null || multiMatch != null) {
                sha256Mode = shaMatch?.groupValues?.get(1) ?: sha256Mode
                if (multiMatch != null) multiUser = true
                source = path
                if (sha256Mode != null) break
            }
        }

        var adUsesSha256 = false
        var loginSendsAd: Boolean? = null
        val servicePaths = (listOf("/js/service.js", "/js/login.js") + discoveredScripts.filter { it.contains("service", ignoreCase = true) || it.contains("main", ignoreCase = true) }).distinct()
        for (path in servicePaths) {
            val body = runCatching { executeGetText(path) }.getOrNull() ?: continue
            if (body.isBlank()) continue
            if (body.contains("wa_inner_version") && body.contains("RD")) {
                adUsesSha256 = !body.contains("hex_md5") && (body.contains("sha256", ignoreCase = true) || body.contains("SHA256"))
            }
            val loginBlock = Regex("""goformId\s*:\s*["']LOGIN(?:_MULTI_USER)?["'][\s\S]{0,250}""").find(body)?.value
            if (loginBlock != null) {
                loginSendsAd = Regex("""\bAD\s*:""").containsMatchIn(loginBlock)
                break
            }
        }

        return ZteWebConfig(
            sha256Mode = sha256Mode,
            multiUser = multiUser,
            adUsesSha256 = adUsesSha256,
            loginSendsAd = loginSendsAd,
            source = source
        )
    }

    private fun executeGetText(path: String): String {
        val request = Request.Builder()
            .url(buildUrl(path))
            .get()
            .header("Referer", refererUrl())
            .build()
        client.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IOException("HTTP ${resp.code} su $path")
            }
            return resp.body?.string().orEmpty()
        }
    }

    private suspend fun fetchLoginStateWithRetry(): Map<String, Any?> {
        var lastError: Throwable? = null
        val delays = longArrayOf(200L, 450L)
        for (attempt in 0..delays.size) {
            try {
                return getCmdMap("loginfo,LD,RD,wa_inner_version,cr_version,psw_fail_num_str,login_lock_time")
            } catch (t: IOException) {
                lastError = t
                if (attempt < delays.size) {
                    client.connectionPool.evictAll()
                    delay(delays[attempt])
                }
            }
        }
        throw lastError ?: IOException("Connessione al router ZTE non riuscita.")
    }

    private suspend fun postSetWithAd(goformId: String, params: Map<String, String>): String {
        val resp = executeSetWithAd(goformId, params)
        val result = extractResultCode(resp)
        if (result != null && !isSuccessResult(result)) {
            if (isSessionExpiredResult(result)) {
                ensureAuthenticated(forceLogin = true)
                val retryResp = executeSetWithAd(goformId, params)
                val retryRes = extractResultCode(retryResp)
                if (retryRes != null && !isSuccessResult(retryRes)) {
                    throw ZteApiException("CMD_ERR_$retryRes", mapCommandError(goformId, retryRes))
                }
                return retryResp
            }
            throw ZteApiException("CMD_ERR_$result", mapCommandError(goformId, result))
        }
        return resp
    }

    private fun executeSetWithAd(goformId: String, params: Map<String, String>): String {
        val adToken = fetchAdToken()
        val form = linkedMapOf<String, String>()
        form["isTest"] = "false"
        form["goformId"] = goformId
        form.putAll(params)
        if (adToken.isNotEmpty()) {
            form["AD"] = adToken
        }
        return executePostForm("/goform/goform_set_cmd_process", form)
    }

    private fun fetchAdToken(): String {
        val data = getCmdMap("wa_inner_version,cr_version,RD")
        val wa = data.str("wa_inner_version")
        val cr = data.str("cr_version")
        val rd = data.str("RD")
        return computeAd(wa, cr, rd, cachedWebConfig?.adUsesSha256 == true)
    }

    private fun computeAd(wa: String, cr: String, rd: String, useSha256: Boolean): String {
        if (wa.isEmpty() && cr.isEmpty() && rd.isEmpty()) return ""
        return if (useSha256) {
            ZteCrypto.computeAdTokenSha256(wa, cr, rd)
        } else {
            ZteCrypto.computeAdToken(wa, cr, rd)
        }
    }

    private fun getCmdMap(cmd: String): Map<String, Any?> {
        val baseHttpUrl = config.baseUrl.toHttpUrlOrNull()
            ?: throw ZteApiException("INVALID_URL", "Indirizzo router non valido: ${config.baseUrl}")
        val url = baseHttpUrl.newBuilder()
            .addPathSegments("goform/goform_get_cmd_process")
            .addQueryParameter("isTest", "false")
            .addQueryParameter("cmd", cmd)
            .addQueryParameter("multi_data", "1")
            .build()

        val request = Request.Builder()
            .url(url)
            .get()
            .header("Referer", refererUrl())
            .header("X-Requested-With", "XMLHttpRequest")
            .build()

        client.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IOException("HTTP ${resp.code} su goform_get_cmd_process")
            }
            val body = resp.body?.string().orEmpty()
            return JsonCodec.parseObjectOrNull(body)
                ?: throw ZteApiException("INVALID_JSON", "Risposta non JSON dal router ZTE.")
        }
    }

    private fun executePostForm(path: String, fields: Map<String, String>): String {
        val url = buildUrl(path)
        val bodyBuilder = FormBody.Builder(Charsets.UTF_8)
        for ((k, v) in fields) {
            bodyBuilder.add(k, v)
        }
        val request = Request.Builder()
            .url(url)
            .post(bodyBuilder.build())
            .header("Referer", refererUrl())
            .header("Origin", config.baseUrl.trimEnd('/'))
            .header("X-Requested-With", "XMLHttpRequest")
            .build()

        client.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IOException("HTTP ${resp.code} su $path")
            }
            return resp.body?.string().orEmpty()
        }
    }

    private fun buildUrl(path: String): String {
        val base = config.baseUrl.trimEnd('/')
        val cleanPath = if (path.startsWith("/")) path else "/$path"
        return "$base$cleanPath"
    }

    private fun refererUrl(): String = "${config.baseUrl.trimEnd('/')}/index.html"

    private fun extractResultCode(rawResponse: String): String? {
        val trimmed = rawResponse.trim()
        if (trimmed.isEmpty()) return null
        val obj = JsonCodec.parseObjectOrNull(trimmed) ?: return null
        val value = obj["result"] ?: return null
        return value.toString().trim()
    }

    private fun isLoggedInFlag(loginfo: String): Boolean =
        loginfo.equals("ok", ignoreCase = true)

    private fun isSuccessResult(result: String): Boolean =
        result.equals("success", ignoreCase = true) || result == "0"

    private fun isSessionExpiredResult(result: String): Boolean =
        result.equals("need_login", ignoreCase = true) || result == "3"

    private fun mapCommandError(goformId: String, result: String): String = when {
        result.equals("failure", ignoreCase = true) || result == "1" ->
            "Comando $goformId rifiutato dal router (controlla bande supportate o sessione)."
        result == "3" ->
            "Sessione scaduta o non autorizzata durante $goformId."
        else -> "Errore ZTE su $goformId (risultato: $result)."
    }

    private fun Map<String, Any?>.str(key: String): String {
        val value = this[key] ?: return ""
        return value.toString().trim()
    }

    companion object {
        private val STATUS_CMD_FIELDS = listOf(
            "dns_mode",
            "prefer_dns_manual",
            "standby_dns_manual",
            "network_type",
            "mcc",
            "mnc",
            "rssi",
            "rsrq",
            "lte_rsrp",
            "wan_lte_ca",
            "lte_ca_pcell_band",
            "lte_ca_pcell_bandwidth",
            "lte_ca_scell_band",
            "lte_ca_scell_bandwidth",
            "lte_ca_pcell_arfcn",
            "lte_ca_scell_arfcn",
            "Z_SINR",
            "Z_CELL_ID",
            "Z_eNB_id",
            "Z_rsrq",
            "lte_ca_scell_info",
            "wan_ipaddr",
            "ipv6_wan_ipaddr",
            "static_wan_ipaddr",
            "opms_wan_mode",
            "opms_wan_auto_mode",
            "ppp_status",
            "loginfo",
            "lte_band_lock",
            "net_select",
            "network_provider",
            "lte_pci",
            "Z5g_rsrp",
            "Z5g_rsrq",
            "Z5g_SINR",
            "nr5g_pci",
            "realtime_time",
            "realtime_rx_thrpt",
            "realtime_tx_thrpt",
            "realtime_rx_bytes",
            "realtime_tx_bytes",
            "monthly_rx_bytes",
            "monthly_tx_bytes"
        ).joinToString(",")

        fun normalizeBaseUrl(raw: String): String {
            val trimmed = raw.trim().trimEnd('/')
            if (trimmed.isEmpty()) return "http://192.168.0.1"
            return if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
                trimmed
            } else {
                "http://$trimmed"
            }
        }
    }
}
