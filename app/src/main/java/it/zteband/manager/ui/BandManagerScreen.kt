package it.zteband.manager.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.viewmodel.compose.viewModel
import it.zteband.manager.R
import it.zteband.manager.zte.BandPreset
import it.zteband.manager.zte.NetworkModeOption
import it.zteband.manager.zte.RouterProfile
import it.zteband.manager.zte.SignalSnapshot
import it.zteband.manager.zte.ZteBandUtils

private val COMMON_LTE_BANDS = listOf(1, 3, 7, 8, 20, 28, 32, 38, 40, 41, 42, 43)
private val COMMON_ZTE_IPS = listOf("192.168.0.1", "192.168.1.1", "192.168.32.1", "192.168.8.1")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BandManagerScreen(viewModel: BandManagerViewModel = viewModel()) {
    val state by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val isCompactWidth = LocalConfiguration.current.screenWidthDp < 520
    val lifecycleOwner = LocalLifecycleOwner.current
    var showSavePresetDialog by remember { mutableStateOf(false) }
    var showRebootDialog by remember { mutableStateOf(false) }
    var showRouterMenu by remember { mutableStateOf(false) }
    var wasPaused by remember { mutableStateOf(false) }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            runCatching {
                val json = viewModel.buildBackupJson(includePasswords = true)
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(json.toByteArray(Charsets.UTF_8))
                } ?: error("Impossibile aprire il file di destinazione")
            }.onSuccess {
                viewModel.notifyBackupExported(success = true)
            }.onFailure { err ->
                viewModel.notifyBackupExported(success = false, error = err.message)
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    input.bufferedReader(Charsets.UTF_8).readText()
                } ?: error("Impossibile leggere il file selezionato")
            }.onSuccess { json ->
                viewModel.importBackupJson(json)
            }.onFailure { err ->
                viewModel.notifyBackupExported(success = false, error = err.message)
            }
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> wasPaused = true
                Lifecycle.Event.ON_START -> {
                    if (wasPaused) {
                        wasPaused = false
                        viewModel.onAppForegrounded()
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    if (state.showInitialSetup) {
        InitialSetupScreen(
            initialProfile = state.activeRouter,
            errorMessage = state.errorMessage,
            isBusy = state.isBusy,
            onSaveAndConnect = viewModel::completeInitialSetupWithRouter,
            onImportBackup = { importLauncher.launch(arrayOf("application/json", "*/*")) },
            onSkip = viewModel::skipInitialSetup
        )
        return
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    val hostText = state.activeRouter.baseUrl
                        .removePrefix("http://")
                        .removePrefix("https://")
                    val subtitleText = if (isCompactWidth) {
                        "${state.activeRouter.nickname} • $hostText"
                    } else {
                        "${state.activeRouter.nickname} • $hostText • ${if (state.isConnected) "Connesso" else "Non connesso"}"
                    }

                    Box {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { showRouterMenu = true }
                                .padding(horizontal = 4.dp, vertical = 2.dp)
                        ) {
                            Image(
                                painter = painterResource(id = R.drawable.ic_logo_raw),
                                contentDescription = null,
                                modifier = Modifier.size(26.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f, fill = false)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = if (isCompactWidth) "ZBM" else "ZTE Band Manager",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Icon(
                                        imageVector = Icons.Default.ArrowDropDown,
                                        contentDescription = "Cambia router",
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(
                                                if (state.isConnected) MaterialTheme.colorScheme.primary
                                                else MaterialTheme.colorScheme.error
                                            )
                                    )
                                    Spacer(modifier = Modifier.width(5.dp))
                                    Text(
                                        text = subtitleText,
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            fontSize = if (isCompactWidth) 11.sp else 12.sp
                                        ),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        DropdownMenu(
                            expanded = showRouterMenu,
                            onDismissRequest = { showRouterMenu = false }
                        ) {
                            state.routers.forEach { router ->
                                val isActive = router.id == state.activeRouter.id
                                DropdownMenuItem(
                                    text = {
                                        Column {
                                            Text(
                                                text = router.nickname,
                                                fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium
                                            )
                                            Text(
                                                text = router.baseUrl.removePrefix("http://"),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = if (isActive) Icons.Default.Check else Icons.Default.Router,
                                            contentDescription = null,
                                            tint = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    },
                                    onClick = {
                                        showRouterMenu = false
                                        if (!isActive) {
                                            viewModel.selectRouterProfile(router.id)
                                        }
                                    }
                                )
                            }
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text("Gestisci router & backup") },
                                leadingIcon = { Icon(Icons.Default.Settings, contentDescription = null) },
                                onClick = {
                                    showRouterMenu = false
                                    viewModel.openManageRoutersDialog()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Aggiungi nuovo router") },
                                leadingIcon = { Icon(Icons.Default.Add, contentDescription = null) },
                                onClick = {
                                    showRouterMenu = false
                                    viewModel.openAddNewRouter()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Riavvia router attuale") },
                                leadingIcon = {
                                    Icon(
                                        Icons.Default.PowerSettingsNew,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                },
                                onClick = {
                                    showRouterMenu = false
                                    showRebootDialog = true
                                }
                            )
                        }
                    }
                },
                actions = {
                    IconButton(onClick = { viewModel.toggleAutoRefresh(!state.autoRefresh) }) {
                        Icon(
                            imageVector = if (state.autoRefresh) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = "Auto-aggiornamento"
                        )
                    }
                    IconButton(onClick = { viewModel.refreshNow() }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Aggiorna ora")
                    }
                    if (!isCompactWidth) {
                        IconButton(
                            onClick = { showRebootDialog = true },
                            enabled = !state.isBusy
                        ) {
                            Icon(
                                Icons.Default.PowerSettingsNew,
                                contentDescription = "Riavvia router",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                    IconButton(onClick = { viewModel.openManageRoutersDialog() }) {
                        Icon(Icons.Default.Settings, contentDescription = "Impostazioni e router")
                    }
                }
            )
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (state.errorMessage != null) {
                ErrorBanner(
                    message = state.errorMessage!!,
                    onOpenSettings = { viewModel.openEditActiveRouter() }
                )
            }

            if (state.statusMessage != null) {
                StatusBanner(
                    message = state.statusMessage!!,
                    isBusy = state.isBusy
                )
            }

            SignalDashboardCard(
                snapshot = state.snapshot,
                rsrpHistory = state.rsrpHistory,
                rsrqHistory = state.rsrqHistory,
                sinrHistory = state.sinrHistory,
                nrRsrpHistory = state.nrRsrpHistory,
                nrRsrqHistory = state.nrRsrqHistory,
                nrSinrHistory = state.nrSinrHistory,
                onOpenLteItaly = { url ->
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                    context.startActivity(intent)
                }
            )

            TrafficStatsCard(snapshot = state.snapshot)

            NetworkModeCard(
                currentMode = state.snapshot?.networkMode ?: "NETWORK_auto",
                modes = state.snapshot?.supportedNetworkModes
                    ?: ZteBandUtils.defaultNetworkModes(include5G = false),
                isBusy = state.isBusy,
                onSelectMode = viewModel::applyNetworkMode
            )

            BandSelectionCard(
                selectedBands = state.selectedBands,
                mainBand = state.mainBand,
                customExpression = state.customExpression,
                force4G = state.force4G,
                isBusy = state.isBusy,
                onToggleBand = viewModel::toggleBand,
                onToggleMainBand = viewModel::toggleMainBand,
                onExpressionChanged = viewModel::onCustomExpressionChanged,
                onForce4GChanged = viewModel::setForce4G,
                onApply = viewModel::applyCurrentSelection,
                onApplyAuto = viewModel::applyAutoAll
            )

            DnsSettingsCard(
                snapshot = state.snapshot,
                dnsAuto = state.dnsAuto,
                primaryDns = state.dnsPrimary,
                secondaryDns = state.dnsSecondary,
                isBusy = state.isBusy,
                onAutoChanged = viewModel::onDnsAutoChanged,
                onPrimaryChanged = viewModel::onDnsPrimaryChanged,
                onSecondaryChanged = viewModel::onDnsSecondaryChanged,
                onApplyDns = viewModel::applyCurrentDns,
                onApplyAuto = viewModel::applyDnsAuto,
                onApplyPreset = viewModel::applyDnsPreset
            )

            PresetsCard(
                presets = state.presets,
                isBusy = state.isBusy,
                onApplyPreset = viewModel::applyPreset,
                onDeletePreset = viewModel::deletePreset,
                onRequestSavePreset = { showSavePresetDialog = true }
            )

            Spacer(modifier = Modifier.height(16.dp))
        }
    }

    if (state.showManageRoutersDialog) {
        ManageRoutersDialog(
            routers = state.routers,
            activeRouterId = state.activeRouter.id,
            isBusy = state.isBusy,
            onDismiss = { viewModel.dismissManageRoutersDialog() },
            onSelectRouter = { routerId ->
                viewModel.dismissManageRoutersDialog()
                viewModel.selectRouterProfile(routerId)
            },
            onEditRouter = { profile ->
                viewModel.openEditRouter(profile)
            },
            onDeleteRouter = { routerId ->
                viewModel.deleteRouterProfile(routerId)
            },
            onAddNewRouter = {
                viewModel.openAddNewRouter()
            },
            onExportBackup = {
                exportLauncher.launch("zte-band-backup.json")
            },
            onImportBackup = {
                importLauncher.launch(arrayOf("application/json", "*/*"))
            },
            onRebootActive = {
                viewModel.dismissManageRoutersDialog()
                showRebootDialog = true
            }
        )
    }

    state.editingRouter?.let { editing ->
        val isExisting = state.routers.any { it.id == editing.id }
        val isActiveProfile = editing.id == state.activeRouter.id
        RouterSettingsDialog(
            initialProfile = editing,
            isExisting = isExisting,
            isActiveProfile = isActiveProfile,
            canDelete = isExisting && state.routers.size > 1,
            onDismiss = { viewModel.dismissRouterDialog() },
            onSave = { profile, connectNow ->
                viewModel.saveRouterProfile(profile, connectNow = connectNow)
            },
            onDelete = {
                viewModel.deleteRouterProfile(editing.id)
            }
        )
    }

    if (showSavePresetDialog) {
        SavePresetDialog(
            expression = state.customExpression,
            onDismiss = { showSavePresetDialog = false },
            onSave = { name ->
                viewModel.saveCurrentAsPreset(name)
                showSavePresetDialog = false
            }
        )
    }

    if (showRebootDialog) {
        RebootConfirmDialog(
            onDismiss = { showRebootDialog = false },
            onConfirm = {
                showRebootDialog = false
                viewModel.rebootRouter()
            }
        )
    }
}

@Composable
private fun ErrorBanner(message: String, onOpenSettings: (() -> Unit)? = null) {
    val clipboard = LocalClipboardManager.current
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onErrorContainer
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (onOpenSettings != null) {
                    TextButton(
                        onClick = onOpenSettings,
                        contentPadding = PaddingValues(0.dp)
                    ) {
                        Text("Configura IP / Password")
                    }
                }
                TextButton(
                    onClick = { clipboard.setText(AnnotatedString(message)) },
                    contentPadding = PaddingValues(0.dp)
                ) {
                    Text("Copia errore")
                }
            }
        }
    }
}

@Composable
private fun StatusBanner(message: String, isBusy: Boolean) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isBusy) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                Spacer(modifier = Modifier.width(10.dp))
            }
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer
            )
        }
    }
}

@Composable
private fun SignalDashboardCard(
    snapshot: SignalSnapshot?,
    rsrpHistory: List<Float>,
    rsrqHistory: List<Float>,
    sinrHistory: List<Float>,
    nrRsrpHistory: List<Float>,
    nrRsrqHistory: List<Float>,
    nrSinrHistory: List<Float>,
    onOpenLteItaly: (String) -> Unit
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Segnale & Cella",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (snapshot?.is4GPlus == true) {
                        StatusBadge(
                            text = "4G+ CA",
                            containerColor = MaterialTheme.colorScheme.tertiary,
                            contentColor = MaterialTheme.colorScheme.onTertiary
                        )
                    } else if (snapshot != null) {
                        StatusBadge(
                            text = snapshot.networkType.takeIf { it != "--" } ?: "4G",
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                    if (snapshot?.nrRsrp != null) {
                        StatusBadge(
                            text = "5G NR",
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                MetricTile(
                    label = "RSRP",
                    value = snapshot?.rsrp ?: "--",
                    history = rsrpHistory,
                    min = -130f,
                    max = -60f,
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    label = "RSRQ",
                    value = snapshot?.rsrq ?: "--",
                    history = rsrqHistory,
                    min = -16f,
                    max = -3f,
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    label = "SINR",
                    value = snapshot?.sinr ?: "--",
                    history = sinrHistory,
                    min = 0f,
                    max = 24f,
                    modifier = Modifier.weight(1f)
                )
            }

            if (snapshot?.nrRsrp != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    MetricTile(
                        label = "NR RSRP",
                        value = snapshot.nrRsrp,
                        history = nrRsrpHistory,
                        min = -130f,
                        max = -60f,
                        modifier = Modifier.weight(1f)
                    )
                    MetricTile(
                        label = "NR RSRQ",
                        value = snapshot.nrRsrq ?: "--",
                        history = nrRsrqHistory,
                        min = -16f,
                        max = -3f,
                        modifier = Modifier.weight(1f)
                    )
                    MetricTile(
                        label = "NR SINR",
                        value = snapshot.nrSinr ?: "--",
                        history = nrSinrHistory,
                        min = 0f,
                        max = 24f,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            val mainBandInfo = if (snapshot != null && snapshot.pcellBand != "--") {
                if (snapshot.pcellBandwidth != "--") {
                    "B${snapshot.pcellBand} (${snapshot.pcellBandwidth})"
                } else {
                    "B${snapshot.pcellBand}"
                }
            } else {
                "--"
            }
            val caText = snapshot?.scellList
                ?.takeIf { it.isNotEmpty() }
                ?.joinToString(" + ") { it.formatLabel() }
                ?: "--"
            val allowedText = snapshot?.let { ZteBandUtils.formatLteBands(it.allowedBands) } ?: "--"

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val operatorLine = listOfNotNull(
                    snapshot?.operatorName,
                    snapshot?.connectionStatus?.takeIf { it != "--" }
                ).joinToString(" • ").ifEmpty { "--" }
                InfoRow("Operatore • Stato", operatorLine)
                InfoRow("Banda Principale", mainBandInfo)
                InfoRow("Aggregazione CA", caText)
                InfoRow("Bande Bloccate", allowedText)
                InfoRow("RSSI • WAN IP", "${snapshot?.rssi ?: "--"} • ${snapshot?.wanIp ?: "--"}")
                InfoRow("eNB ID • Cell ID", "${snapshot?.enbId ?: "--"} • ${snapshot?.cellId ?: "--"}")
                if (snapshot?.pci != null || snapshot?.pcellArfcn != null) {
                    InfoRow("PCI • EARFCN", "${snapshot.pci ?: "--"} • ${snapshot.pcellArfcn ?: "--"}")
                }
            }

            snapshot?.lteItalyUrl?.let { url ->
                OutlinedButton(
                    onClick = { onOpenLteItaly(url) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Apri BTS su LTE Italy (eNB ${snapshot.enbId})")
                }
            }
        }
    }
}

@Composable
private fun TrafficStatsCard(snapshot: SignalSnapshot?) {
    if (snapshot == null) return
    val hasTraffic = snapshot.dlRateBytesPerSec != null ||
        snapshot.sessionDlBytes != null ||
        snapshot.totalDlBytes != null
    if (!hasTraffic) return

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Traffico & Velocità",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                snapshot.connectTimeSeconds?.let { sec ->
                    Text(
                        text = ZteBandUtils.formatDuration(sec),
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .padding(10.dp)
                ) {
                    Text("Download", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        text = snapshot.dlRateBytesPerSec?.let { ZteBandUtils.formatBitrate(it) } ?: "--",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .padding(10.dp)
                ) {
                    Text("Upload", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        text = snapshot.ulRateBytesPerSec?.let { ZteBandUtils.formatBitrate(it) } ?: "--",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (snapshot.sessionDlBytes != null && snapshot.sessionUlBytes != null) {
                    InfoRow(
                        "Sessione (DL / UL)",
                        "${ZteBandUtils.formatBytes(snapshot.sessionDlBytes)} / ${ZteBandUtils.formatBytes(snapshot.sessionUlBytes)}"
                    )
                }
                if (snapshot.totalDlBytes != null && snapshot.totalUlBytes != null) {
                    InfoRow(
                        "Mensile Totale",
                        ZteBandUtils.formatBytes(snapshot.totalDlBytes + snapshot.totalUlBytes)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NetworkModeCard(
    currentMode: String,
    modes: List<NetworkModeOption>,
    isBusy: Boolean,
    onSelectMode: (String) -> Unit
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Modalità Rete",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = ZteBandUtils.networkModeLabel(currentMode),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold
                )
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                modes.forEach { mode ->
                    FilterChip(
                        selected = currentMode.equals(mode.code, ignoreCase = true),
                        onClick = { if (!isBusy) onSelectMode(mode.code) },
                        enabled = !isBusy,
                        label = { Text(mode.label) }
                    )
                }
            }
        }
    }
}

@Composable
private fun StatusBadge(text: String, containerColor: Color, contentColor: Color) {
    Surface(
        color = containerColor,
        shape = RoundedCornerShape(8.dp)
    ) {
        Text(
            text = text,
            color = contentColor,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
private fun MetricTile(
    label: String,
    value: String,
    history: List<Float>,
    min: Float,
    max: Float,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(8.dp)
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
        Spacer(modifier = Modifier.height(4.dp))
        SignalSparkline(history = history, min = min, max = max, modifier = Modifier.fillMaxWidth().height(22.dp))
    }
}

@Composable
private fun SignalSparkline(
    history: List<Float>,
    min: Float,
    max: Float,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        if (history.isEmpty()) return@Canvas
        val barWidth = size.width / 30f
        val range = (max - min).coerceAtLeast(1f)
        history.forEachIndexed { idx, raw ->
            val clamped = raw.coerceIn(min, max)
            val norm = (clamped - min) / range
            val barHeight = (norm * size.height).coerceAtLeast(2f)
            val color = when {
                norm < 0.45f -> Color(0xFFE53935)
                norm < 0.75f -> Color(0xFFFB8C00)
                else -> Color(0xFF43A047)
            }
            drawRect(
                color = color,
                topLeft = Offset(idx * barWidth, size.height - barHeight),
                size = Size((barWidth - 1f).coerceAtLeast(1f), barHeight)
            )
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            fontFamily = FontFamily.Monospace,
            textAlign = TextAlign.End,
            modifier = Modifier
                .weight(1f)
                .padding(start = 12.dp)
        )
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
private fun BandSelectionCard(
    selectedBands: Set<Int>,
    mainBand: Int?,
    customExpression: String,
    force4G: Boolean,
    isBusy: Boolean,
    onToggleBand: (Int) -> Unit,
    onToggleMainBand: (Int) -> Unit,
    onExpressionChanged: (String) -> Unit,
    onForce4GChanged: (Boolean) -> Unit,
    onApply: () -> Unit,
    onApplyAuto: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Seleziona Bande LTE",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "Tocca per attivare/disattivare • Tieni premuto per impostare la banda primaria (m)",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                for (band in COMMON_LTE_BANDS) {
                    val isSelected = selectedBands.contains(band)
                    val isMain = mainBand == band
                    val bgColor = when {
                        isMain -> MaterialTheme.colorScheme.tertiaryContainer
                        isSelected -> MaterialTheme.colorScheme.primaryContainer
                        else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                    }
                    val borderColor = when {
                        isMain -> MaterialTheme.colorScheme.tertiary
                        isSelected -> MaterialTheme.colorScheme.primary
                        else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
                    }
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(bgColor)
                            .border(1.dp, borderColor, RoundedCornerShape(10.dp))
                            .combinedClickable(
                                onClick = { onToggleBand(band) },
                                onLongClick = { onToggleMainBand(band) }
                            )
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (isMain) {
                            Icon(
                                Icons.Default.Star,
                                contentDescription = "Primaria",
                                modifier = Modifier.size(14.dp),
                                tint = MaterialTheme.colorScheme.tertiary
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                        } else if (isSelected) {
                            Icon(
                                Icons.Default.Check,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                        }
                        Text(
                            text = if (isMain) "B${band}m" else "B$band",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (isSelected || isMain) FontWeight.Bold else FontWeight.Normal
                        )
                    }
                }
            }

            OutlinedTextField(
                value = customExpression,
                onValueChange = onExpressionChanged,
                label = { Text("Espressione bande (es. 1m+3+7+20 oppure AUTO)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Force 4G", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    Text(
                        "Imposta Solo LTE prima di applicare le bande (Only_LTE)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = force4G, onCheckedChange = onForce4GChanged)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onApply,
                    enabled = !isBusy,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("APPLICA BANDE")
                }
                FilledTonalButton(
                    onClick = onApplyAuto,
                    enabled = !isBusy,
                    colors = ButtonDefaults.filledTonalButtonColors()
                ) {
                    Text("AUTO")
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DnsSettingsCard(
    snapshot: SignalSnapshot?,
    dnsAuto: Boolean,
    primaryDns: String,
    secondaryDns: String,
    isBusy: Boolean,
    onAutoChanged: (Boolean) -> Unit,
    onPrimaryChanged: (String) -> Unit,
    onSecondaryChanged: (String) -> Unit,
    onApplyDns: () -> Unit,
    onApplyAuto: () -> Unit,
    onApplyPreset: (String, String) -> Unit
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Default.Dns,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "DNS Router",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                val currentDnsSummary = when {
                    snapshot == null -> "--"
                    snapshot.dnsMode.equals("manual", ignoreCase = true) ->
                        listOf(snapshot.preferDnsManual, snapshot.standbyDnsManual)
                            .filter { it.isNotBlank() }
                            .joinToString(", ")
                            .ifEmpty { "Manuale" }
                    else -> "Auto"
                }
                Text(
                    text = currentDnsSummary,
                    style = MaterialTheme.typography.labelMedium,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("DNS Automatici (Provider)", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    Text(
                        "Disattiva per usare server DNS personalizzati",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = dnsAuto, onCheckedChange = onAutoChanged)
            }

            if (!dnsAuto) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = primaryDns == "1.1.1.1" && secondaryDns == "1.0.0.1",
                        onClick = { if (!isBusy) onApplyPreset("1.1.1.1", "1.0.0.1") },
                        enabled = !isBusy,
                        label = { Text("Cloudflare (1.1.1.1)") }
                    )
                    FilterChip(
                        selected = primaryDns == "8.8.8.8" && secondaryDns == "8.8.4.4",
                        onClick = { if (!isBusy) onApplyPreset("8.8.8.8", "8.8.4.4") },
                        enabled = !isBusy,
                        label = { Text("Google (8.8.8.8)") }
                    )
                    FilterChip(
                        selected = primaryDns == "9.9.9.9" && secondaryDns == "149.112.112.112",
                        onClick = { if (!isBusy) onApplyPreset("9.9.9.9", "149.112.112.112") },
                        enabled = !isBusy,
                        label = { Text("Quad9 (9.9.9.9)") }
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = primaryDns,
                        onValueChange = onPrimaryChanged,
                        label = { Text("DNS Primario") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = secondaryDns,
                        onValueChange = onSecondaryChanged,
                        label = { Text("DNS Secondario") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onApplyDns,
                    enabled = !isBusy,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(if (dnsAuto) "IMPOSTA DNS AUTO" else "APPLICA DNS")
                }
                if (!dnsAuto) {
                    FilledTonalButton(
                        onClick = onApplyAuto,
                        enabled = !isBusy
                    ) {
                        Text("AUTO")
                    }
                }
            }
        }
    }
}

@Composable
private fun PresetsCard(
    presets: List<BandPreset>,
    isBusy: Boolean,
    onApplyPreset: (BandPreset) -> Unit,
    onDeletePreset: (String) -> Unit,
    onRequestSavePreset: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Preset Rapidi (1 Tap)",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                TextButton(onClick = onRequestSavePreset) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Salva")
                }
            }

            presets.forEach { preset ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(preset.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        Text(
                            text = "${preset.expression}${if (preset.force4G) " • Force 4G" else ""}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { onDeletePreset(preset.id) }) {
                            Icon(
                                Icons.Default.Delete,
                                contentDescription = "Elimina preset",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        FilledTonalButton(
                            onClick = { onApplyPreset(preset) },
                            enabled = !isBusy
                        ) {
                            Text("Applica")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ManageRoutersDialog(
    routers: List<RouterProfile>,
    activeRouterId: String,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onSelectRouter: (String) -> Unit,
    onEditRouter: (RouterProfile) -> Unit,
    onDeleteRouter: (String) -> Unit,
    onAddNewRouter: () -> Unit,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
    onRebootActive: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Impostazioni & Router") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Router salvati (tocca per connetterti)",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                routers.forEach { router ->
                    val isActive = router.id == activeRouterId
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                if (isActive) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                                else MaterialTheme.colorScheme.surfaceContainerHigh
                            )
                            .clickable(enabled = !isBusy) { onSelectRouter(router.id) }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (isActive) Icons.Default.Check else Icons.Default.Router,
                            contentDescription = null,
                            tint = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = router.nickname,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (isActive) {
                                    Text(
                                        text = "Attivo",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                            Text(
                                text = router.baseUrl.removePrefix("http://"),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(onClick = { onEditRouter(router) }) {
                            Icon(
                                Icons.Default.Edit,
                                contentDescription = "Modifica ${router.nickname}",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        if (routers.size > 1) {
                            IconButton(onClick = { onDeleteRouter(router.id) }) {
                                Icon(
                                    Icons.Default.Delete,
                                    contentDescription = "Elimina ${router.nickname}",
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }

                FilledTonalButton(
                    onClick = onAddNewRouter,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Aggiungi nuovo router")
                }

                HorizontalDivider()
                Text(
                    text = "Backup configurazione (Router + Preset)",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onExportBackup,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Upload, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Esporta")
                    }
                    OutlinedButton(
                        onClick = onImportBackup,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Importa")
                    }
                }

                HorizontalDivider()
                OutlinedButton(
                    onClick = onRebootActive,
                    enabled = !isBusy,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        Icons.Default.PowerSettingsNew,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Riavvia router attuale", color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Chiudi")
            }
        }
    )
}

@Composable
private fun InitialSetupScreen(
    initialProfile: RouterProfile,
    errorMessage: String?,
    isBusy: Boolean,
    onSaveAndConnect: (RouterProfile) -> Unit,
    onImportBackup: () -> Unit,
    onSkip: () -> Unit
) {
    var nickname by remember(initialProfile.id) { mutableStateOf(initialProfile.nickname) }
    var baseUrl by remember(initialProfile.id) { mutableStateOf(initialProfile.baseUrl) }
    var username by remember(initialProfile.id) { mutableStateOf(initialProfile.username.ifBlank { "admin" }) }
    var password by remember(initialProfile.id) { mutableStateOf(initialProfile.password) }
    var rememberPwd by remember(initialProfile.id) { mutableStateOf(initialProfile.rememberPassword) }
    var showPassword by remember { mutableStateOf(false) }
    var showAdvancedUser by remember(initialProfile.id) {
        mutableStateOf(initialProfile.username.isNotBlank() && initialProfile.username != "admin")
    }

    Scaffold { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(modifier = Modifier.height(8.dp))
            Image(
                painter = painterResource(id = R.drawable.ic_logo_raw),
                contentDescription = null,
                modifier = Modifier.size(64.dp)
            )
            Text(
                text = "Benvenuto in ZTE Band Manager",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
            Text(
                text = "Imposta il tuo router ZTE per iniziare oppure ripristina un backup JSON già esportato.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )

            if (errorMessage != null) {
                ErrorBanner(message = errorMessage)
            }

            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Configura Router ZTE",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    RouterProfileFields(
                        nickname = nickname,
                        onNicknameChange = { nickname = it },
                        baseUrl = baseUrl,
                        onBaseUrlChange = { baseUrl = it },
                        username = username,
                        onUsernameChange = { username = it },
                        password = password,
                        onPasswordChange = { password = it },
                        rememberPwd = rememberPwd,
                        onRememberPwdChange = { rememberPwd = it },
                        showPassword = showPassword,
                        onToggleShowPassword = { showPassword = !showPassword },
                        showAdvancedUser = showAdvancedUser,
                        onToggleAdvancedUser = { showAdvancedUser = !showAdvancedUser }
                    )
                    Button(
                        onClick = {
                            onSaveAndConnect(
                                RouterProfile(
                                    id = initialProfile.id,
                                    nickname = nickname.ifBlank { "Router ZTE" },
                                    baseUrl = baseUrl,
                                    username = username.ifBlank { "admin" },
                                    password = password,
                                    rememberPassword = rememberPwd
                                )
                            )
                        },
                        enabled = !isBusy,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Salva e Connetti")
                    }
                }
            }

            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Hai già un backup?",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Importa un file .json per ripristinare in un attimo tutti i router salvati e i tuoi preset.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FilledTonalButton(
                        onClick = onImportBackup,
                        enabled = !isBusy,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Importa backup (.json)")
                    }
                }
            }

            TextButton(onClick = onSkip, enabled = !isBusy) {
                Text("Salta e configura più tardi")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RouterProfileFields(
    nickname: String,
    onNicknameChange: (String) -> Unit,
    baseUrl: String,
    onBaseUrlChange: (String) -> Unit,
    username: String,
    onUsernameChange: (String) -> Unit,
    password: String,
    onPasswordChange: (String) -> Unit,
    rememberPwd: Boolean,
    onRememberPwdChange: (Boolean) -> Unit,
    showPassword: Boolean,
    onToggleShowPassword: () -> Unit,
    showAdvancedUser: Boolean,
    onToggleAdvancedUser: () -> Unit
) {
    OutlinedTextField(
        value = nickname,
        onValueChange = onNicknameChange,
        label = { Text("Nickname Router") },
        placeholder = { Text("es. Casa MF286D / MC801A") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )
    Text(
        text = "IP rapidi ZTE",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    val normalizedHost = baseUrl.trim().removePrefix("http://").removePrefix("https://").trimEnd('/')
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        COMMON_ZTE_IPS.forEach { ip ->
            FilterChip(
                selected = normalizedHost == ip,
                onClick = { onBaseUrlChange("http://$ip") },
                label = { Text(ip) }
            )
        }
    }
    OutlinedTextField(
        value = baseUrl,
        onValueChange = onBaseUrlChange,
        label = { Text("Indirizzo IP / URL Router") },
        placeholder = { Text("http://192.168.0.1") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        modifier = Modifier.fillMaxWidth()
    )
    OutlinedTextField(
        value = password,
        onValueChange = onPasswordChange,
        label = { Text("Password Router") },
        placeholder = { Text("La stessa dell'interfaccia web") },
        singleLine = true,
        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = {
            IconButton(onClick = onToggleShowPassword) {
                Icon(
                    if (showPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                    contentDescription = "Mostra password"
                )
            }
        },
        modifier = Modifier.fillMaxWidth()
    )
    Text(
        text = "I router ZTE (MF286D, MF289F, MC801A, MC888...) di solito usano 192.168.0.1, 192.168.1.1 o 192.168.32.1 e solo la password.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    TextButton(
        onClick = onToggleAdvancedUser,
        contentPadding = PaddingValues(0.dp)
    ) {
        Text(if (showAdvancedUser) "Nascondi username avanzato" else "Cambia username (opzionale)")
    }
    if (showAdvancedUser) {
        OutlinedTextField(
            value = username,
            onValueChange = onUsernameChange,
            label = { Text("Username") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = rememberPwd, onCheckedChange = onRememberPwdChange)
        Text("Salva password sul dispositivo", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun RouterSettingsDialog(
    initialProfile: RouterProfile,
    isExisting: Boolean,
    isActiveProfile: Boolean,
    canDelete: Boolean,
    onDismiss: () -> Unit,
    onSave: (RouterProfile, Boolean) -> Unit,
    onDelete: () -> Unit
) {
    var nickname by remember(initialProfile.id) { mutableStateOf(initialProfile.nickname) }
    var baseUrl by remember(initialProfile.id) { mutableStateOf(initialProfile.baseUrl) }
    var username by remember(initialProfile.id) { mutableStateOf(initialProfile.username.ifBlank { "admin" }) }
    var password by remember(initialProfile.id) { mutableStateOf(initialProfile.password) }
    var rememberPwd by remember(initialProfile.id) { mutableStateOf(initialProfile.rememberPassword) }
    var showPassword by remember { mutableStateOf(false) }
    var showAdvancedUser by remember(initialProfile.id) {
        mutableStateOf(initialProfile.username.isNotBlank() && initialProfile.username != "admin")
    }

    fun buildProfile() = RouterProfile(
        id = initialProfile.id,
        nickname = nickname.ifBlank { "Router ZTE" },
        baseUrl = baseUrl,
        username = username.ifBlank { "admin" },
        password = password,
        rememberPassword = rememberPwd
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isExisting) "Modifica Router" else "Nuovo Router") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                RouterProfileFields(
                    nickname = nickname,
                    onNicknameChange = { nickname = it },
                    baseUrl = baseUrl,
                    onBaseUrlChange = { baseUrl = it },
                    username = username,
                    onUsernameChange = { username = it },
                    password = password,
                    onPasswordChange = { password = it },
                    rememberPwd = rememberPwd,
                    onRememberPwdChange = { rememberPwd = it },
                    showPassword = showPassword,
                    onToggleShowPassword = { showPassword = !showPassword },
                    showAdvancedUser = showAdvancedUser,
                    onToggleAdvancedUser = { showAdvancedUser = !showAdvancedUser }
                )
                if (canDelete) {
                    TextButton(
                        onClick = onDelete,
                        contentPadding = PaddingValues(0.dp)
                    ) {
                        Text("Elimina questo router", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (isExisting && !isActiveProfile) {
                    OutlinedButton(onClick = { onSave(buildProfile(), false) }) {
                        Text("Salva")
                    }
                }
                Button(onClick = { onSave(buildProfile(), true) }) {
                    Text(if (isExisting && !isActiveProfile) "Connetti" else "Salva e Connetti")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Annulla")
            }
        }
    )
}

@Composable
private fun SavePresetDialog(
    expression: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Salva Preset") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Espressione: ${expression.ifBlank { "(vuota)" }}", style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Nome preset (es. Gaming Sera)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(name) },
                enabled = name.isNotBlank() && expression.isNotBlank()
            ) {
                Text("Salva")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Annulla")
            }
        }
    )
}

@Composable
private fun RebootConfirmDialog(
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Riavviare il router?") },
        text = {
            Text("Il router ZTE verrà riavviato. La connessione Wi-Fi e Internet cadrà temporaneamente per circa 1-2 minuti.")
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError
                )
            ) {
                Text("Riavvia")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Annulla")
            }
        }
    )
}
