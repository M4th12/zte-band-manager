package it.zteband.manager.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import it.zteband.manager.data.RouterPreferences
import it.zteband.manager.zte.BandPreset
import it.zteband.manager.zte.RouterProfile
import it.zteband.manager.zte.SignalSnapshot
import it.zteband.manager.zte.ZteApiException
import it.zteband.manager.zte.ZteBandUtils
import it.zteband.manager.zte.ZteRouterClient
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class BandManagerUiState(
    val routers: List<RouterProfile> = listOf(RouterProfile()),
    val activeRouterId: String = "default",
    val snapshot: SignalSnapshot? = null,
    val selectedBands: Set<Int> = emptySet(),
    val mainBand: Int? = null,
    val customExpression: String = "",
    val force4G: Boolean = false,
    val dnsAuto: Boolean = true,
    val dnsPrimary: String = "1.1.1.1",
    val dnsSecondary: String = "1.0.0.1",
    val autoRefresh: Boolean = true,
    val isConnected: Boolean = false,
    val isBusy: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val presets: List<BandPreset> = RouterPreferences.DEFAULT_PRESETS,
    val rsrpHistory: List<Float> = emptyList(),
    val rsrqHistory: List<Float> = emptyList(),
    val sinrHistory: List<Float> = emptyList(),
    val nrRsrpHistory: List<Float> = emptyList(),
    val nrRsrqHistory: List<Float> = emptyList(),
    val nrSinrHistory: List<Float> = emptyList(),
    val showManageRoutersDialog: Boolean = false,
    val editingRouter: RouterProfile? = null,
    val showInitialSetup: Boolean = false
) {
    val activeRouter: RouterProfile
        get() = routers.firstOrNull { it.id == activeRouterId } ?: routers.first()
}

class BandManagerViewModel(application: Application) : AndroidViewModel(application) {
    private val prefs = RouterPreferences(application)
    private val client = ZteRouterClient()

    private val _uiState = MutableStateFlow(createInitialState())
    val uiState: StateFlow<BandManagerUiState> = _uiState.asStateFlow()

    private var pollingJob: Job? = null
    private var initializedSelectionFromRouter = false
    private var initializedDnsFromRouter = false

    @Volatile
    private var authPaused = false

    init {
        client.updateConfig(_uiState.value.activeRouter.toConfig())
        startPolling()
    }

    private fun createInitialState(): BandManagerUiState {
        val routers = prefs.loadRouters()
        val activeId = prefs.loadActiveRouterId(routers)
        return BandManagerUiState(
            routers = routers,
            activeRouterId = activeId,
            presets = prefs.loadPresets(),
            showInitialSetup = !prefs.isSetupCompleted()
        )
    }

    fun startPolling() {
        pollingJob?.cancel()
        pollingJob = viewModelScope.launch {
            while (isActive) {
                val s = _uiState.value
                if (!s.showInitialSetup && s.autoRefresh && !s.isBusy && !authPaused) {
                    refreshOnce()
                }
                delay(2500L)
            }
        }
    }

    fun toggleAutoRefresh(enabled: Boolean) {
        if (enabled) authPaused = false
        _uiState.update { it.copy(autoRefresh = enabled) }
    }

    fun refreshNow() {
        authPaused = false
        viewModelScope.launch {
            client.evictIdleConnections()
            refreshOnce()
        }
    }

    fun onAppForegrounded() {
        client.evictIdleConnections()
        val s = _uiState.value
        if (!s.showInitialSetup && s.autoRefresh && !s.isBusy && !authPaused) {
            viewModelScope.launch {
                delay(200L)
                refreshOnce()
            }
        }
    }

    private suspend fun refreshOnce() {
        val result = client.fetchSnapshot()
        result.onSuccess { snap ->
            authPaused = false
            _uiState.update { state ->
                val wasInitialized = initializedSelectionFromRouter
                val newSelected = if (!wasInitialized && snap.allowedBands.isNotEmpty()) {
                    initializedSelectionFromRouter = true
                    snap.allowedBands.toSet()
                } else {
                    state.selectedBands
                }
                val newExpression = if (state.customExpression.isEmpty() && snap.allowedBands.isNotEmpty()) {
                    buildExpression(newSelected, state.mainBand)
                } else {
                    state.customExpression
                }
                val newForce4G = if (!wasInitialized) {
                    snap.networkMode == "Only_LTE"
                } else {
                    state.force4G
                }

                val wasDnsInit = initializedDnsFromRouter
                if (!wasDnsInit) {
                    initializedDnsFromRouter = true
                }
                val newDnsAuto = if (!wasDnsInit) !snap.dnsMode.equals("manual", ignoreCase = true) else state.dnsAuto
                val newDnsPrimary = if (!wasDnsInit && snap.preferDnsManual.isNotBlank()) snap.preferDnsManual else state.dnsPrimary
                val newDnsSecondary = if (!wasDnsInit && snap.standbyDnsManual.isNotBlank()) snap.standbyDnsManual else state.dnsSecondary

                state.copy(
                    snapshot = snap,
                    isConnected = true,
                    errorMessage = null,
                    selectedBands = newSelected,
                    customExpression = newExpression,
                    force4G = newForce4G,
                    dnsAuto = newDnsAuto,
                    dnsPrimary = newDnsPrimary,
                    dnsSecondary = newDnsSecondary,
                    rsrpHistory = appendMetric(state.rsrpHistory, snap.rsrp),
                    rsrqHistory = appendMetric(state.rsrqHistory, snap.rsrq),
                    sinrHistory = appendMetric(state.sinrHistory, snap.sinr),
                    nrRsrpHistory = appendMetric(state.nrRsrpHistory, snap.nrRsrp),
                    nrRsrqHistory = appendMetric(state.nrRsrqHistory, snap.nrRsrq),
                    nrSinrHistory = appendMetric(state.nrSinrHistory, snap.nrSinr)
                )
            }
        }.onFailure { err ->
            if (err is ZteApiException &&
                (err.code in setOf("AUTH_REQUIRED", "LOGIN_BAD_PWD", "LOGIN_LOCKED", "LOGIN_DUPLICATE") ||
                    err.code?.startsWith("LOGIN_") == true)
            ) {
                authPaused = true
            }
            _uiState.update { state ->
                state.copy(
                    isConnected = false,
                    errorMessage = err.message ?: "Errore di connessione al router ZTE"
                )
            }
        }
    }

    fun toggleBand(band: Int) {
        initializedSelectionFromRouter = true
        _uiState.update { state ->
            val updated = state.selectedBands.toMutableSet()
            var main = state.mainBand
            if (updated.contains(band)) {
                updated.remove(band)
                if (main == band) main = null
            } else {
                updated.add(band)
            }
            state.copy(
                selectedBands = updated,
                mainBand = main,
                customExpression = buildExpression(updated, main),
                errorMessage = null
            )
        }
    }

    fun toggleMainBand(band: Int) {
        initializedSelectionFromRouter = true
        _uiState.update { state ->
            val updated = state.selectedBands.toMutableSet()
            updated.add(band)
            val newMain = if (state.mainBand == band) null else band
            state.copy(
                selectedBands = updated,
                mainBand = newMain,
                customExpression = buildExpression(updated, newMain),
                errorMessage = null
            )
        }
    }

    fun onCustomExpressionChanged(text: String) {
        initializedSelectionFromRouter = true
        val (bands, main) = parseChipsFromExpression(text)
        _uiState.update { state ->
            state.copy(
                customExpression = text,
                selectedBands = bands,
                mainBand = main,
                errorMessage = null
            )
        }
    }

    fun setForce4G(enabled: Boolean) {
        _uiState.update { it.copy(force4G = enabled) }
    }

    fun applyCurrentSelection() {
        val expr = _uiState.value.customExpression.ifBlank {
            buildExpression(_uiState.value.selectedBands, _uiState.value.mainBand)
        }
        applyExpression(expr, _uiState.value.force4G)
    }

    fun applyAutoAll() {
        initializedSelectionFromRouter = true
        _uiState.update {
            it.copy(
                selectedBands = emptySet(),
                mainBand = null,
                customExpression = "AUTO"
            )
        }
        applyExpression("AUTO", _uiState.value.force4G)
    }

    fun applyPreset(preset: BandPreset) {
        val (bands, main) = parseChipsFromExpression(preset.expression)
        initializedSelectionFromRouter = true
        _uiState.update {
            it.copy(
                selectedBands = bands,
                mainBand = main,
                customExpression = preset.expression,
                force4G = preset.force4G
            )
        }
        applyExpression(preset.expression, preset.force4G)
    }

    fun applyNetworkMode(modeCode: String) {
        viewModelScope.launch {
            val label = ZteBandUtils.networkModeLabel(modeCode)
            _uiState.update {
                it.copy(
                    isBusy = true,
                    errorMessage = null,
                    statusMessage = "Cambio modalità rete ($label)..."
                )
            }
            val result = client.setNetworkMode(modeCode)
            result.onSuccess { applied ->
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        force4G = applied == "Only_LTE",
                        statusMessage = "Modalità rete impostata: $label",
                        errorMessage = null
                    )
                }
                delay(600L)
                refreshOnce()
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        statusMessage = null,
                        errorMessage = err.message ?: "Errore cambio modalità rete"
                    )
                }
            }
        }
    }

    fun onDnsAutoChanged(auto: Boolean) {
        initializedDnsFromRouter = true
        _uiState.update { it.copy(dnsAuto = auto, errorMessage = null) }
    }

    fun onDnsPrimaryChanged(value: String) {
        initializedDnsFromRouter = true
        _uiState.update { it.copy(dnsPrimary = value, dnsAuto = false, errorMessage = null) }
    }

    fun onDnsSecondaryChanged(value: String) {
        initializedDnsFromRouter = true
        _uiState.update { it.copy(dnsSecondary = value, dnsAuto = false, errorMessage = null) }
    }

    fun applyDnsPreset(primary: String, secondary: String) {
        initializedDnsFromRouter = true
        _uiState.update {
            it.copy(
                dnsAuto = false,
                dnsPrimary = primary,
                dnsSecondary = secondary,
                errorMessage = null
            )
        }
        applyDnsSettings(auto = false, primary = primary, secondary = secondary)
    }

    fun applyDnsAuto() {
        initializedDnsFromRouter = true
        _uiState.update { it.copy(dnsAuto = true, errorMessage = null) }
        applyDnsSettings(auto = true, primary = "", secondary = "")
    }

    fun applyCurrentDns() {
        val state = _uiState.value
        applyDnsSettings(state.dnsAuto, state.dnsPrimary, state.dnsSecondary)
    }

    private fun applyDnsSettings(auto: Boolean, primary: String, secondary: String) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isBusy = true,
                    errorMessage = null,
                    statusMessage = if (auto) "Ripristino DNS automatici..." else "Applicazione DNS ($primary)..."
                )
            }
            val result = client.setDnsSettings(auto, primary, secondary)
            result.onSuccess { plan ->
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        statusMessage = if (plan.dnsMode == "auto") {
                            "DNS impostati su Automatico (Provider)."
                        } else {
                            "DNS applicati: ${plan.preferDns}${if (plan.standbyDns.isNotEmpty()) ", ${plan.standbyDns}" else ""}"
                        },
                        errorMessage = null
                    )
                }
                delay(600L)
                refreshOnce()
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        statusMessage = null,
                        errorMessage = err.message ?: "Errore impostazione DNS"
                    )
                }
            }
        }
    }

    fun rebootRouter() {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isBusy = true,
                    errorMessage = null,
                    statusMessage = "Invio comando riavvio al router ZTE..."
                )
            }
            val result = client.rebootRouter()
            result.onSuccess {
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        isConnected = false,
                        statusMessage = "Riavvio router avviato. Attendi ~1-2 minuti per il ripristino del Wi-Fi.",
                        errorMessage = null
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        statusMessage = null,
                        errorMessage = err.message ?: "Errore riavvio router"
                    )
                }
            }
        }
    }

    fun saveCurrentAsPreset(name: String) {
        val cleanName = name.trim()
        val expr = _uiState.value.customExpression.trim()
        if (cleanName.isEmpty() || expr.isEmpty()) return
        runCatching { ZteBandUtils.parseBandExpression(expr) }
            .onFailure { err ->
                _uiState.update { it.copy(errorMessage = err.message) }
                return
            }
        val newPreset = BandPreset(
            id = "custom_${System.currentTimeMillis()}",
            name = cleanName,
            expression = expr,
            force4G = _uiState.value.force4G
        )
        val updated = _uiState.value.presets + newPreset
        prefs.savePresets(updated)
        _uiState.update {
            it.copy(
                presets = updated,
                statusMessage = "Preset '$cleanName' salvato."
            )
        }
    }

    fun deletePreset(id: String) {
        val updated = _uiState.value.presets.filterNot { it.id == id }
        prefs.savePresets(updated)
        _uiState.update { it.copy(presets = updated) }
    }

    fun openManageRoutersDialog() {
        _uiState.update { it.copy(showManageRoutersDialog = true) }
    }

    fun dismissManageRoutersDialog() {
        _uiState.update { it.copy(showManageRoutersDialog = false) }
    }

    fun openEditRouter(profile: RouterProfile) {
        _uiState.update { it.copy(editingRouter = profile) }
    }

    fun openEditActiveRouter() {
        _uiState.update { it.copy(editingRouter = it.activeRouter) }
    }

    fun openAddNewRouter() {
        val nextIndex = _uiState.value.routers.size + 1
        _uiState.update {
            it.copy(
                editingRouter = RouterProfile(
                    id = "router_${System.currentTimeMillis()}",
                    nickname = "ZTE $nextIndex",
                    baseUrl = "http://192.168.0.1",
                    username = "admin",
                    password = "",
                    rememberPassword = true
                )
            )
        }
    }

    fun dismissRouterDialog() {
        _uiState.update { it.copy(editingRouter = null) }
    }

    fun selectRouterProfile(routerId: String) {
        val target = _uiState.value.routers.firstOrNull { it.id == routerId } ?: return
        prefs.saveRouters(_uiState.value.routers, target.id)
        switchToRouterAndConnect(target, _uiState.value.routers)
    }

    fun saveRouterProfile(profile: RouterProfile, connectNow: Boolean = true) {
        val normalized = profile.copy(
            nickname = profile.nickname.trim().ifEmpty { "Router ZTE" },
            baseUrl = ZteRouterClient.normalizeBaseUrl(profile.baseUrl),
            username = profile.username.trim().ifEmpty { "admin" }
        )
        val current = _uiState.value.routers
        val exists = current.any { it.id == normalized.id }
        val updatedList = if (exists) {
            current.map { if (it.id == normalized.id) normalized else it }
        } else {
            current + normalized
        }

        if (connectNow || normalized.id == _uiState.value.activeRouterId) {
            prefs.saveRouters(updatedList, normalized.id)
            switchToRouterAndConnect(normalized, updatedList)
        } else {
            prefs.saveRouters(updatedList, _uiState.value.activeRouterId)
            _uiState.update {
                it.copy(
                    routers = updatedList,
                    editingRouter = null,
                    statusMessage = "Configurazione '${normalized.nickname}' salvata."
                )
            }
        }
    }

    fun deleteRouterProfile(routerId: String) {
        val current = _uiState.value.routers
        if (current.size <= 1) return
        val updated = current.filterNot { it.id == routerId }
        if (_uiState.value.activeRouterId == routerId) {
            val nextActive = updated.first()
            prefs.saveRouters(updated, nextActive.id)
            switchToRouterAndConnect(nextActive, updated)
        } else {
            prefs.saveRouters(updated, _uiState.value.activeRouterId)
            _uiState.update {
                it.copy(
                    routers = updated,
                    editingRouter = if (it.editingRouter?.id == routerId) null else it.editingRouter,
                    statusMessage = "Router eliminato."
                )
            }
        }
    }

    private fun switchToRouterAndConnect(target: RouterProfile, routers: List<RouterProfile>) {
        client.updateConfig(target.toConfig())
        client.resetSession()
        initializedSelectionFromRouter = false
        initializedDnsFromRouter = false
        authPaused = true
        _uiState.update {
            it.copy(
                routers = routers,
                activeRouterId = target.id,
                showManageRoutersDialog = false,
                editingRouter = null,
                snapshot = null,
                selectedBands = emptySet(),
                mainBand = null,
                customExpression = "",
                rsrpHistory = emptyList(),
                rsrqHistory = emptyList(),
                sinrHistory = emptyList(),
                nrRsrpHistory = emptyList(),
                nrRsrqHistory = emptyList(),
                nrSinrHistory = emptyList(),
                isConnected = false,
                isBusy = true,
                errorMessage = null,
                statusMessage = "Connessione a ${target.nickname} (${target.baseUrl})..."
            )
        }
        viewModelScope.launch {
            val loginRes = client.testConnectionAndLogin()
            loginRes.onSuccess {
                authPaused = false
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        isConnected = true,
                        statusMessage = "Connesso a ${target.nickname}!"
                    )
                }
                refreshOnce()
            }.onFailure { err ->
                authPaused = true
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        isConnected = false,
                        statusMessage = null,
                        errorMessage = err.message ?: "Connessione fallita"
                    )
                }
            }
        }
    }

    fun buildBackupJson(includePasswords: Boolean = true): String =
        prefs.exportBackupJson(includePasswords = includePasswords)

    fun notifyBackupExported(success: Boolean, error: String? = null) {
        _uiState.update {
            if (success) {
                it.copy(statusMessage = "Configurazione esportata con successo!", errorMessage = null)
            } else {
                it.copy(errorMessage = error ?: "Errore durante l'esportazione.")
            }
        }
    }

    fun completeInitialSetupWithRouter(profile: RouterProfile) {
        prefs.setSetupCompleted(true)
        _uiState.update { it.copy(showInitialSetup = false) }
        saveRouterProfile(profile, connectNow = true)
    }

    fun skipInitialSetup() {
        prefs.setSetupCompleted(true)
        _uiState.update { it.copy(showInitialSetup = false, errorMessage = null) }
        refreshNow()
    }

    fun importBackupJson(json: String) {
        runCatching {
            prefs.importBackupJson(json)
        }.onSuccess { imported ->
            val target = imported.routers.firstOrNull { it.id == imported.activeRouterId }
                ?: imported.routers.first()
            _uiState.update {
                it.copy(
                    showInitialSetup = false,
                    presets = imported.presets,
                    statusMessage = "Importati ${imported.routers.size} router e ${imported.presets.size} preset."
                )
            }
            switchToRouterAndConnect(target, imported.routers)
        }.onFailure { err ->
            _uiState.update {
                it.copy(errorMessage = "Importazione fallita: ${err.message}")
            }
        }
    }

    private fun applyExpression(expression: String, force4G: Boolean) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isBusy = true,
                    errorMessage = null,
                    statusMessage = "Invio configurazione bande ZTE..."
                )
            }
            val result = client.applyBandSelection(expression, force4G) { progress ->
                _uiState.update { it.copy(statusMessage = progress) }
            }
            result.onSuccess { plan ->
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        statusMessage = "Bande applicate: ${plan.normalizedExpression}",
                        errorMessage = null
                    )
                }
                delay(600L)
                refreshOnce()
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        statusMessage = null,
                        errorMessage = err.message ?: "Errore applicazione bande"
                    )
                }
            }
        }
    }

    private fun buildExpression(bands: Set<Int>, main: Int?): String {
        if (bands.isEmpty()) return ""
        return bands.sorted().joinToString("+") { band ->
            if (band == main) "${band}m" else band.toString()
        }
    }

    private fun parseChipsFromExpression(expression: String): Pair<Set<Int>, Int?> {
        val trimmed = expression.trim()
        if (trimmed.isEmpty() || trimmed.equals("AUTO", ignoreCase = true)) {
            return emptySet<Int>() to null
        }
        val bands = linkedSetOf<Int>()
        var main: Int? = null
        for (raw in trimmed.split("+")) {
            val token = raw.trim()
            if (token.isEmpty()) continue
            if (token.equals("AUTO", ignoreCase = true)) {
                return emptySet<Int>() to null
            }
            val isMain = token.endsWith("m", ignoreCase = true)
            val num = (if (isMain) token.dropLast(1).trim() else token).toIntOrNull()
            if (num != null && num in 1..90) {
                bands.add(num)
                if (isMain) main = num
            }
        }
        return bands to main
    }

    private fun appendMetric(history: List<Float>, raw: String?): List<Float> {
        val value = ZteBandUtils.parseNumericMetric(raw) ?: return history
        val next = history + value
        return if (next.size > 30) next.takeLast(30) else next
    }
}
