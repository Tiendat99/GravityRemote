package com.gravity.remote.ui.screens

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Monitor
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SystemUpdateAlt
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gravity.remote.data.model.DiscoveredPc
import com.gravity.remote.data.model.HostUpdateInfoResponse
import com.gravity.remote.data.model.TransportPathMode
import com.gravity.remote.data.remote.MultiPcCoordinator
import com.gravity.remote.data.remote.PairV2UiState
import com.gravity.remote.data.remote.PcRuntimeState
import com.gravity.remote.discovery.QrPayloadParser
import com.gravity.remote.ui.components.GravityOutlinedButton
import com.gravity.remote.ui.components.GravityPrimaryButton
import com.gravity.remote.ui.components.GravityTonalButton
import com.gravity.remote.ui.components.PairV2ProgressDialog
import com.gravity.remote.ui.components.PcAvatarIcon
import com.gravity.remote.ui.components.PcIdentityCatalog
import com.gravity.remote.ui.components.QrScannerDialog
import com.gravity.remote.ui.components.SemanticBadge
import com.gravity.remote.ui.components.SemanticTone
import com.gravity.remote.ui.components.TransportModeBadge
import com.gravity.remote.ui.i18n.GravityStrings
import com.gravity.remote.ui.theme.GravityTheme
import kotlinx.coroutines.launch

@Composable
fun PcFleetScreen(
    coordinator: MultiPcCoordinator,
    onOpenWorkspace: () -> Unit,
    onManageProjects: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val palette = GravityTheme.colors
    val strings = GravityStrings.current
    val scanState by coordinator.scanState.collectAsState()
    val pcStates by coordinator.pcStates.collectAsState()
    val activePcId by coordinator.activePcId.collectAsState()
    val pendingAlerts by coordinator.pendingApprovals.collectAsState()
    val pairV2State by coordinator.pairV2State.collectAsState()
    val scope = rememberCoroutineScope()

    var showQrScanner by remember { mutableStateOf(false) }
    var pairTargetUrl by remember { mutableStateOf<String?>(null) }
    var pairTargetTsUrl by remember { mutableStateOf<String?>(null) }
    var pairTargetName by remember { mutableStateOf("") }
    var pairInitialPin by remember { mutableStateOf("") }
    var showManualAdd by remember { mutableStateOf(false) }
    var editPcState by remember { mutableStateOf<PcRuntimeState?>(null) }
    var devicesPcId by remember { mutableStateOf<String?>(null) }
    var hostUpdatePcId by remember { mutableStateOf<String?>(null) }

    val displayDevices = remember(scanState.devices, pcStates) {
        val seenSavedIds = scanState.devices.mapNotNull { it.savedProfile?.id }.toSet()
        val offlineSaved = pcStates.values
            .filter { it.profile.id !in seenSavedIds }
            .map { rt ->
                val url = rt.activeUrl.ifBlank { rt.profile.lanUrl }
                val uri = runCatching { java.net.URI(url) }.getOrNull()
                val host = uri?.host.orEmpty()
                val port = if ((uri?.port ?: -1) > 0) uri!!.port else rt.profile.port
                DiscoveredPc(
                    key = "saved:${rt.profile.id}",
                    hostName = rt.profile.displayName,
                    baseUrl = url,
                    ip = host,
                    port = port,
                    agyVersion = rt.agyVersion,
                    latencyMs = rt.latencyMs,
                    isTailscale = url == rt.profile.tailscaleUrl && !rt.profile.tailscaleUrl.isNullOrBlank(),
                    isOnline = rt.isOnline,
                    macAddress = rt.profile.macAddress,
                    savedProfile = rt.profile,
                )
            }
        (scanState.devices + offlineSaved).distinctBy { it.key }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(palette.bgCanvas),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            val subnetText = scanState.activeSubnets.ifEmpty { listOf(strings.noLanSubnet) }.joinToString(" · ")
            Text(
                text = subnetText,
                fontSize = 12.sp,
                color = palette.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                GravityTonalButton(
                    onClick = { showQrScanner = true },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Icon(Icons.Outlined.QrCodeScanner, null, modifier = Modifier.size(16.dp), tint = palette.accent)
                    Spacer(Modifier.width(5.dp))
                    Text(strings.scanQr, fontSize = 12.5.sp, maxLines = 1, softWrap = false)
                }
                IconButton(onClick = { showManualAdd = true }) {
                    Icon(Icons.Outlined.Add, strings.addManualCd, tint = palette.textPrimary)
                }
                IconButton(onClick = { coordinator.startLanScan() }) {
                    if (scanState.isScanning) {
                        ScanningPulseIcon(strings.scanWifiCd)
                    } else {
                        Icon(Icons.Outlined.Refresh, strings.scanWifiCd, tint = palette.textPrimary)
                    }
                }
            }
        }

        if (scanState.isScanning && scanState.totalTargets > 0) {
            val pct = (scanState.scannedCount.toFloat() / scanState.totalTargets.toFloat()).coerceIn(0f, 1f)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(palette.panelSurface)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(text = strings.scanningWifi, fontSize = 12.sp, color = palette.accent)
                    Text(
                        text = "${scanState.scannedCount}/${scanState.totalTargets}",
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        color = palette.textMuted,
                    )
                }
                LinearProgressIndicator(
                    progress = { pct },
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(99.dp)),
                    color = palette.accent,
                    trackColor = palette.panelElevated,
                )
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (displayDevices.isEmpty() && !scanState.isScanning) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(20.dp))
                            .background(palette.panelSurface)
                            .padding(22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            Icons.Outlined.Wifi,
                            contentDescription = null,
                            tint = palette.accent,
                            modifier = Modifier.size(34.dp),
                        )
                        Text(
                            text = strings.noPcFoundTitle,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 16.sp,
                            color = palette.textPrimary,
                        )
                        Text(
                            text = strings.noPcFoundBody,
                            fontSize = 13.sp,
                            color = palette.textSecondary,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            GravityPrimaryButton(onClick = { coordinator.startLanScan() }) {
                                Text(strings.rescanWifi, maxLines = 1, softWrap = false)
                            }
                            GravityOutlinedButton(onClick = { showQrScanner = true }) {
                                Text(strings.scanQr, maxLines = 1, softWrap = false)
                            }
                        }
                    }
                }
            }

            items(displayDevices, key = { it.key }) { dev ->
                val runtime = dev.savedProfile?.id?.let { pcStates[it] }
                val alertsOnPc = runtime?.let { rt ->
                    pendingAlerts.count { it.pcId == rt.profile.id }
                } ?: 0
                PcDeviceCard(
                    dev = dev,
                    runtime = runtime,
                    isSelected = runtime != null && runtime.profile.id == activePcId,
                    pendingAlerts = alertsOnPc,
                    onConnect = {
                        val prof = dev.savedProfile
                        if (prof != null && prof.hasValidToken && runtime?.tokenExpired != true) {
                            coordinator.selectPc(prof.id)
                            onOpenWorkspace()
                        } else {
                            pairTargetUrl = dev.baseUrl
                            pairTargetTsUrl = null
                            pairTargetName = dev.hostName
                            pairInitialPin = ""
                        }
                    },
                    onPair = {
                        pairTargetUrl = dev.baseUrl
                        pairTargetTsUrl = null
                        pairTargetName = dev.hostName
                        pairInitialPin = ""
                    },
                    onWake = { runtime?.let { coordinator.wakePc(it.profile.id) } },
                    onProjects = if (runtime != null && onManageProjects != null) {
                        { onManageProjects(runtime.profile.id) }
                    } else null,
                    onDevices = {
                        runtime?.let {
                            coordinator.refreshDevices(it.profile.id)
                            devicesPcId = it.profile.id
                        }
                    },
                    onToggleFocus = {
                        runtime?.let { rt ->
                            coordinator.setFocusMode(rt.profile.id, !rt.focusMode, turnOffDisplay = !rt.focusMode)
                        }
                    },
                    onTurnOffDisplay = {
                        runtime?.let { rt -> coordinator.turnOffHostDisplay(rt.profile.id) }
                    },
                    onHostUpdate = {
                        runtime?.let { rt -> hostUpdatePcId = rt.profile.id }
                    },
                    onEdit = { runtime?.let { editPcState = it } },
                    onDelete = { runtime?.let { coordinator.forgetPc(it.profile.id) } },
                )
            }
        }
    }

    if (showQrScanner) {
        QrScannerDialog(
            onQrDetected = { raw ->
                showQrScanner = false
                val parsed = QrPayloadParser.parse(raw)
                if (parsed == null) {
                    coordinator.showToast(strings.invalidQrToast)
                } else if (parsed.isPairV2) {
                    coordinator.beginPairV2(parsed) {
                        coordinator.showToast(strings.pairedPcToast(it.displayName))
                        onOpenWorkspace()
                    }
                } else if (!parsed.pin.isNullOrBlank()) {
                    scope.launch {
                        val res = coordinator.pairAndSavePc(
                            rawUrl = parsed.baseUrl,
                            pin = parsed.pin,
                            extraTailscaleUrl = parsed.tailscaleUrl,
                        )
                        res.onSuccess {
                            coordinator.showToast(strings.pairedPcToast(it.displayName))
                            onOpenWorkspace()
                        }.onFailure { err ->
                            pairTargetUrl = parsed.baseUrl
                            pairTargetTsUrl = parsed.tailscaleUrl
                            pairTargetName = parsed.baseUrl
                            pairInitialPin = parsed.pin
                            coordinator.showToast(strings.qrPairFailedToast(err.message ?: strings.genericError))
                        }
                    }
                } else {
                    pairTargetUrl = parsed.baseUrl
                    pairTargetTsUrl = parsed.tailscaleUrl
                    pairTargetName = parsed.baseUrl
                    pairInitialPin = ""
                }
            },
            onDismiss = { showQrScanner = false },
        )
    }

    if (pairV2State !is PairV2UiState.Idle) {
        PairV2ProgressDialog(
            state = pairV2State,
            isVietnamese = strings.isVietnamese,
            onDismiss = { coordinator.cancelPairV2() },
        )
    }

    if (pairTargetUrl != null) {
        PairPinDialog(
            targetUrl = pairTargetUrl!!,
            targetName = pairTargetName,
            initialPin = pairInitialPin,
            onDismiss = { pairTargetUrl = null },
            onPair = { url, pin ->
                val res = coordinator.pairAndSavePc(url, pin, extraTailscaleUrl = pairTargetTsUrl)
                if (res.isSuccess) {
                    pairTargetUrl = null
                    onOpenWorkspace()
                }
                res.exceptionOrNull()?.message
            },
        )
    }

    if (showManualAdd) {
        ManualPcDialog(
            onDismiss = { showManualAdd = false },
            onPair = { url, pin, alias ->
                val res = coordinator.pairAndSavePc(url, pin, alias)
                if (res.isSuccess) {
                    showManualAdd = false
                    onOpenWorkspace()
                }
                res.exceptionOrNull()?.message
            },
        )
    }

    editPcState?.let { rt ->
        EditPcDialog(
            runtime = rt,
            onDismiss = { editPcState = null },
            onSave = { name, tsUrl, iconKey ->
                coordinator.updatePcMetadata(rt.profile.id, name, tsUrl, iconKey)
                editPcState = null
            },
        )
    }

    hostUpdatePcId?.let { pid ->
        val rt = pcStates[pid]
        if (rt != null) {
            HostUpdateDialog(
                runtime = rt,
                coordinator = coordinator,
                onDismiss = { hostUpdatePcId = null },
            )
        }
    }

    devicesPcId?.let { pid ->
        val rt = pcStates[pid]
        if (rt != null) {
            AlertDialog(
                onDismissRequest = { devicesPcId = null },
                containerColor = palette.panelSurface,
                title = { Text(strings.pairedDevicesTitle(rt.profile.displayName), fontSize = 16.sp, color = palette.textPrimary) },
                text = {
                    if (rt.devices.isEmpty()) {
                        Text(strings.noDevicesData, fontSize = 13.sp, color = palette.textMuted)
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            rt.devices.forEach { d ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(palette.panelElevated)
                                        .padding(horizontal = 12.dp, vertical = 9.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(d.device_name, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                                        Text("IP: ${d.last_ip.ifBlank { "-" }}", fontSize = 11.sp, color = palette.textMuted)
                                    }
                                    IconButton(onClick = { coordinator.revokeDevice(pid, d.token_id) }) {
                                        Icon(Icons.Outlined.DeleteOutline, strings.revokeCd, tint = palette.danger, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    GravityOutlinedButton(onClick = { devicesPcId = null }) {
                        Text(strings.closeAction, maxLines = 1, softWrap = false)
                    }
                },
            )
        }
    }
}

@Composable
private fun PcDeviceCard(
    dev: DiscoveredPc,
    runtime: PcRuntimeState?,
    isSelected: Boolean,
    pendingAlerts: Int,
    onConnect: () -> Unit,
    onPair: () -> Unit,
    onWake: () -> Unit,
    onProjects: (() -> Unit)?,
    onDevices: () -> Unit,
    onToggleFocus: () -> Unit,
    onTurnOffDisplay: () -> Unit,
    onHostUpdate: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val palette = GravityTheme.colors
    val strings = GravityStrings.current
    val isPaired = dev.savedProfile?.hasValidToken == true && runtime?.tokenExpired != true
    val isOnline = dev.isOnline || runtime?.isOnline == true
    val dotColor = when {
        !isOnline -> palette.textMuted
        isPaired -> palette.ok
        else -> palette.warn
    }
    var menuExpanded by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(palette.panelSurface)
            .let { m ->
                if (isSelected) m.border(1.5.dp, palette.accentBorder, RoundedCornerShape(20.dp))
                else m
            }
            .clickable(enabled = isOnline) { onConnect() }
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Tier 1: Name + status + More menu
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f),
            ) {
                PcAvatarIcon(
                    pcId = runtime?.profile?.id ?: dev.key,
                    iconKey = runtime?.profile?.iconKey.orEmpty(),
                    isOnline = isOnline,
                    size = 36.dp,
                    cornerRadius = 11.dp,
                )
                Text(
                    text = runtime?.profile?.displayName ?: dev.hostName,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 16.sp,
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (dev.isTailscale) {
                    SemanticBadge("Tailscale", SemanticTone.INFO)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (runtime?.isLoading == true) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 2.dp,
                        color = palette.accent,
                    )
                } else if (isOnline && dev.latencyMs > 0) {
                    Text(
                        text = "${dev.latencyMs}ms",
                        fontSize = 11.5.sp,
                        fontFamily = FontFamily.Monospace,
                        color = palette.ok,
                    )
                } else if (!isOnline) {
                    Text(text = strings.statusOffline, fontSize = 11.5.sp, color = palette.textMuted)
                }
                if (runtime != null) {
                    Box {
                        IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Outlined.MoreVert, strings.moreActionsCd, tint = palette.textSecondary, modifier = Modifier.size(19.dp))
                        }
                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false },
                            containerColor = palette.panelElevated,
                        ) {
                            if (onProjects != null && isOnline && isPaired) {
                                DropdownMenuItem(
                                    text = { Text(strings.manageProjectsAction, color = palette.textPrimary) },
                                    leadingIcon = { Icon(Icons.Outlined.FolderOpen, null, tint = palette.accent) },
                                    onClick = {
                                        menuExpanded = false
                                        onProjects()
                                    },
                                )
                            }
                            if (isOnline && isPaired) {
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            if (runtime.focusMode) {
                                                if (strings.isVietnamese) "Tắt Focus Mode" else "Disable Focus Mode"
                                            } else {
                                                if (strings.isVietnamese) "Bật Focus Mode (Tắt màn hình PC)" else "Enable Focus Mode (Display off)"
                                            },
                                            color = palette.accent,
                                        )
                                    },
                                    leadingIcon = { Icon(Icons.Outlined.Bedtime, null, tint = palette.accent) },
                                    onClick = {
                                        menuExpanded = false
                                        onToggleFocus()
                                    },
                                )
                                if (runtime.focusMode) {
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                if (strings.isVietnamese) "Tắt lại màn hình PC" else "Turn off PC display",
                                                color = palette.textPrimary,
                                            )
                                        },
                                        leadingIcon = { Icon(Icons.Outlined.Monitor, null, tint = palette.textSecondary) },
                                        onClick = {
                                            menuExpanded = false
                                            onTurnOffDisplay()
                                        },
                                    )
                                }
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            if (strings.isVietnamese) "Cập nhật Host (GitHub)" else "Update Host (GitHub)",
                                            color = palette.textPrimary,
                                        )
                                    },
                                    leadingIcon = { Icon(Icons.Outlined.SystemUpdateAlt, null, tint = palette.accent) },
                                    onClick = {
                                        menuExpanded = false
                                        onHostUpdate()
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text(strings.pairedDevicesAction, color = palette.textPrimary) },
                                    leadingIcon = { Icon(Icons.Outlined.Devices, null, tint = palette.textSecondary) },
                                    onClick = {
                                        menuExpanded = false
                                        onDevices()
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text(strings.changePinAction, color = palette.textPrimary) },
                                    leadingIcon = { Icon(Icons.Outlined.Key, null, tint = palette.textSecondary) },
                                    onClick = {
                                        menuExpanded = false
                                        onPair()
                                    },
                                )
                            }
                            DropdownMenuItem(
                                text = { Text(strings.editAction, color = palette.textPrimary) },
                                leadingIcon = { Icon(Icons.Outlined.Edit, null, tint = palette.textSecondary) },
                                onClick = {
                                    menuExpanded = false
                                    onEdit()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(strings.deleteAction, color = palette.danger) },
                                leadingIcon = { Icon(Icons.Outlined.DeleteOutline, null, tint = palette.danger) },
                                onClick = {
                                    menuExpanded = false
                                    onDelete()
                                },
                            )
                        }
                    }
                }
            }
        }

        // Tier 2: Endpoint + concise badges
        val urlText = if (runtime?.transportMode?.isIrohTunnel == true) {
            "iroh://${runtime.profile.pcNodeId?.take(12).orEmpty()}... (E2EE)"
        } else {
            runtime?.activeUrl?.ifBlank { dev.baseUrl } ?: dev.baseUrl
        }
        val agyVer = dev.agyVersion.ifBlank { "?" }
        val hostVerPart = runtime?.agentVersion?.takeIf { it.isNotBlank() }?.let { " · host v$it" }.orEmpty()
        Text(
            text = "$urlText$hostVerPart · agy $agyVer",
            fontSize = 12.sp,
            fontFamily = FontFamily.Monospace,
            color = palette.textMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )

        if (runtime != null) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState()),
            ) {
                TransportModeBadge(
                    mode = runtime.transportMode,
                    isOnline = isOnline,
                    isVietnamese = strings.isVietnamese,
                    rttMs = runtime.rttMs,
                )
                if (runtime.remotePaused) {
                    SemanticBadge(
                        text = if (strings.isVietnamese) "Remote tạm khóa" else "Remote Paused",
                        tone = SemanticTone.WARN,
                    )
                }
                SemanticBadge(strings.pcProjectsCount(runtime.projects.size), SemanticTone.NEUTRAL)
                if (runtime.focusMode) {
                    SemanticBadge("Focus Mode", SemanticTone.ACCENT)
                }
                if (runtime.gamingMode) {
                    SemanticBadge(if (strings.isVietnamese) "Chế độ Game" else "Gaming Mode", SemanticTone.INFO)
                }
                if (runtime.hostUpdateStatus in setOf("downloading", "installing", "restarting")) {
                    SemanticBadge(if (strings.isVietnamese) "Đang cập nhật Host..." else "Updating Host...", SemanticTone.WARN)
                }
                if (pendingAlerts > 0) {
                    SemanticBadge(strings.pcPendingAlerts(pendingAlerts), SemanticTone.WARN)
                }
                if (runtime.tokenExpired) {
                    SemanticBadge(strings.pcNeedsRepair, SemanticTone.DANGER)
                }
            }
        }

        // Quick Host Actions row (Focus Mode + Remote Update) for paired online PCs
        if (isPaired && isOnline && runtime != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                GravityOutlinedButton(
                    onClick = onToggleFocus,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 7.dp),
                ) {
                    Icon(
                        Icons.Outlined.Bedtime,
                        null,
                        tint = if (runtime.focusMode) palette.accent else palette.textSecondary,
                        modifier = Modifier.size(15.dp),
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = if (runtime.focusMode) {
                            if (strings.isVietnamese) "Focus: BẬT" else "Focus: ON"
                        } else {
                            "Focus Mode"
                        },
                        fontSize = 12.sp,
                        fontWeight = if (runtime.focusMode) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (runtime.focusMode) palette.accent else palette.textPrimary,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
                GravityOutlinedButton(
                    onClick = if (runtime.focusMode) onTurnOffDisplay else onHostUpdate,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 7.dp),
                ) {
                    Icon(
                        if (runtime.focusMode) Icons.Outlined.Monitor else Icons.Outlined.SystemUpdateAlt,
                        null,
                        tint = palette.textSecondary,
                        modifier = Modifier.size(15.dp),
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = if (runtime.focusMode) {
                            if (strings.isVietnamese) "Tắt màn hình" else "Display off"
                        } else {
                            if (strings.isVietnamese) "Cập nhật Host" else "Update Host"
                        },
                        fontSize = 12.sp,
                        color = palette.textPrimary,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }

        // Tier 3: Single wide primary button (never crushed!)
        if (isPaired && isOnline) {
            GravityPrimaryButton(
                onClick = onConnect,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = if (isSelected) strings.openChatAction else strings.selectPcAction,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        } else if (!isOnline && runtime?.profile?.macAddress != null) {
            GravityOutlinedButton(
                onClick = onWake,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Outlined.PowerSettingsNew, null, tint = palette.accent, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(strings.wakePc, fontSize = 13.sp, color = palette.accent, maxLines = 1, softWrap = false)
            }
        } else {
            GravityPrimaryButton(
                onClick = onPair,
                enabled = isOnline,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(strings.pairPinAction, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
            }
        }
    }
}

@Composable
private fun ScanningPulseIcon(cd: String) {
    val palette = GravityTheme.colors
    val pulse = rememberInfiniteTransition(label = "radar")
    val radarAlpha by pulse.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(750), RepeatMode.Reverse),
        label = "alpha",
    )
    Icon(
        Icons.Outlined.Refresh,
        cd,
        tint = palette.accent,
        modifier = Modifier.alpha(radarAlpha),
    )
}

@Composable
private fun PairPinDialog(
    targetUrl: String,
    targetName: String,
    initialPin: String,
    onDismiss: () -> Unit,
    onPair: suspend (String, String) -> String?,
) {
    val palette = GravityTheme.colors
    val strings = GravityStrings.current
    var pin by remember { mutableStateOf(initialPin) }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        containerColor = palette.panelSurface,
        title = { Text(strings.pairDialogTitle(targetName), color = palette.textPrimary, fontSize = 17.sp) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(targetUrl, fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = palette.accent)
                OutlinedTextField(
                    value = pin,
                    onValueChange = { v -> pin = v.filter { it.isDigit() }.take(6) },
                    label = { Text(strings.pin6DigitsLabel) },
                    singleLine = true,
                    colors = GravityTheme.textFieldColors(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                err?.let { Text(it, color = palette.danger, fontSize = 12.sp) }
            }
        },
        confirmButton = {
            GravityPrimaryButton(
                enabled = !busy && pin.length == 6,
                loading = busy,
                onClick = {
                    busy = true
                    err = null
                    scope.launch {
                        val msg = onPair(targetUrl, pin)
                        busy = false
                        if (msg != null) err = msg
                    }
                },
            ) {
                Text(if (busy) strings.connectingLabel else strings.connectAction, maxLines = 1, softWrap = false)
            }
        },
        dismissButton = {
            GravityOutlinedButton(enabled = !busy, onClick = onDismiss) {
                Text(strings.cancelAction, maxLines = 1, softWrap = false)
            }
        },
    )
}

@Composable
private fun ManualPcDialog(
    onDismiss: () -> Unit,
    onPair: suspend (String, String, String) -> String?,
) {
    val palette = GravityTheme.colors
    val strings = GravityStrings.current
    var url by remember { mutableStateOf("http://192.168.1.") }
    var alias by remember { mutableStateOf("") }
    var pin by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        containerColor = palette.panelSurface,
        title = { Text(strings.manualPcTitle, color = palette.textPrimary, fontSize = 16.sp) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text(strings.urlOrIpPortLabel) },
                    placeholder = { Text("http://192.168.1.25:8765") },
                    singleLine = true,
                    colors = GravityTheme.textFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = alias,
                    onValueChange = { alias = it },
                    label = { Text(strings.aliasOptionalLabel) },
                    singleLine = true,
                    colors = GravityTheme.textFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = pin,
                    onValueChange = { v -> pin = v.filter { it.isDigit() }.take(6) },
                    label = { Text(strings.pin6ShortLabel) },
                    singleLine = true,
                    colors = GravityTheme.textFieldColors(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                err?.let { Text(it, color = palette.danger, fontSize = 12.sp) }
            }
        },
        confirmButton = {
            GravityPrimaryButton(
                enabled = !busy && pin.length == 6 && url.isNotBlank(),
                loading = busy,
                onClick = {
                    busy = true
                    err = null
                    scope.launch {
                        val msg = onPair(url, pin, alias)
                        busy = false
                        if (msg != null) err = msg
                    }
                },
            ) {
                Text(if (busy) strings.pairingLabel else strings.pairAction, maxLines = 1, softWrap = false)
            }
        },
        dismissButton = {
            GravityOutlinedButton(enabled = !busy, onClick = onDismiss) {
                Text(strings.closeAction, maxLines = 1, softWrap = false)
            }
        },
    )
}

@Composable
private fun EditPcDialog(
    runtime: PcRuntimeState,
    onDismiss: () -> Unit,
    onSave: (String, String?, String) -> Unit,
) {
    val palette = GravityTheme.colors
    val strings = GravityStrings.current
    var name by remember { mutableStateOf(runtime.profile.displayName) }
    var tsUrl by remember { mutableStateOf(runtime.profile.tailscaleUrl.orEmpty()) }
    var selectedIconKey by remember {
        mutableStateOf(
            PcIdentityCatalog.resolveOption(runtime.profile.id, runtime.profile.iconKey).key
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.panelSurface,
        title = { Text(strings.editPcTitle, color = palette.textPrimary, fontSize = 16.sp) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = strings.pcIconLabel,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textMuted,
                )
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PcIdentityCatalog.options.forEach { opt ->
                        val isSel = opt.key == selectedIconKey
                        val (bg, fg) = GravityTheme.desktopTagColors(runtime.profile.id, palette)
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(11.dp))
                                .background(if (isSel) bg else palette.panelElevated)
                                .let { mod ->
                                    if (isSel) mod.border(1.5.dp, palette.accent, RoundedCornerShape(11.dp))
                                    else mod
                                }
                                .clickable { selectedIconKey = opt.key },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = opt.icon,
                                contentDescription = opt.key,
                                tint = if (isSel) fg else palette.textSecondary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(strings.displayNameLabel) },
                    singleLine = true,
                    colors = GravityTheme.textFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = tsUrl,
                    onValueChange = { tsUrl = it },
                    label = { Text(strings.tailscaleUrlLabel) },
                    singleLine = true,
                    colors = GravityTheme.textFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            GravityPrimaryButton(onClick = { onSave(name, tsUrl, selectedIconKey) }) {
                Text(strings.saveAction, maxLines = 1, softWrap = false)
            }
        },
        dismissButton = {
            GravityOutlinedButton(onClick = onDismiss) {
                Text(strings.cancelAction, maxLines = 1, softWrap = false)
            }
        },
    )
}

@Composable
private fun HostUpdateDialog(
    runtime: PcRuntimeState,
    coordinator: MultiPcCoordinator,
    onDismiss: () -> Unit,
) {
    val palette = GravityTheme.colors
    val strings = GravityStrings.current
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(true) }
    var applying by remember { mutableStateOf(false) }
    var info by remember(runtime.profile.id) { mutableStateOf<HostUpdateInfoResponse?>(runtime.hostUpdateInfo) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var confirmRunningCount by remember { mutableStateOf<Int?>(null) }

    val liveStatus = runtime.hostUpdateStatus
    val isUpdatingLive = liveStatus in setOf("downloading", "installing", "restarting")

    LaunchedEffect(runtime.profile.id) {
        checking = true
        errorMsg = null
        coordinator.checkHostUpdate(runtime.profile.id, refresh = true)
            .onSuccess { info = it }
            .onFailure { errorMsg = it.message }
        checking = false
    }

    fun triggerApply(force: Boolean) {
        scope.launch {
            applying = true
            errorMsg = null
            coordinator.applyHostUpdate(runtime.profile.id, force = force)
                .onSuccess { resp ->
                    if (resp.requires_force) {
                        confirmRunningCount = resp.running_sessions_count.coerceAtLeast(1)
                    } else {
                        confirmRunningCount = null
                    }
                }
                .onFailure { errorMsg = it.message }
            applying = false
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.panelSurface,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.SystemUpdateAlt, null, tint = palette.accent, modifier = Modifier.size(20.dp))
                Text(
                    text = if (strings.isVietnamese) "Cập nhật PC Host · ${runtime.profile.displayName}" else "Update PC Host · ${runtime.profile.displayName}",
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary,
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (checking) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = palette.accent)
                        Text(
                            text = if (strings.isVietnamese) "Đang kiểm tra bản phát hành mới nhất từ GitHub..." else "Checking latest GitHub release...",
                            fontSize = 13.sp,
                            color = palette.textSecondary,
                        )
                    }
                } else {
                    info?.let { u ->
                        val curVer = u.current_version.ifBlank { runtime.agentVersion.ifBlank { "?" } }
                        val latestVer = u.latest_version.ifBlank { curVer }
                        Text(
                            text = if (strings.isVietnamese) "Hiện tại: v$curVer  →  Mới nhất: v$latestVer" else "Current: v$curVer  →  Latest: v$latestVer",
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = FontFamily.Monospace,
                            color = if (u.update_available) palette.accent else palette.ok,
                        )
                        if (u.message.isNotBlank()) {
                            Text(text = u.message, fontSize = 12.5.sp, color = palette.textSecondary)
                        }
                        if (u.asset_size > 0L) {
                            val mb = u.asset_size / (1024.0 * 1024.0)
                            val shaLabel = if (u.has_checksum) " · SHA-256 ✓" else ""
                            Text(
                                text = String.format(java.util.Locale.US, "%.1f MB%s", mb, shaLabel),
                                fontSize = 11.5.sp,
                                fontFamily = FontFamily.Monospace,
                                color = palette.textMuted,
                            )
                        }
                        if (u.release_notes.isNotBlank()) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 160.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(palette.panelElevated)
                                    .verticalScroll(rememberScrollState())
                                    .padding(10.dp),
                            ) {
                                Text(
                                    text = u.release_notes,
                                    fontSize = 11.5.sp,
                                    color = palette.textSecondary,
                                )
                            }
                        }
                    }
                }

                if (isUpdatingLive) {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth(),
                        color = palette.accent,
                        trackColor = palette.panelElevated,
                    )
                    Text(
                        text = runtime.hostUpdateMessage
                            ?: if (strings.isVietnamese) "Đang tải & cài đặt bản cập nhật trên PC..." else "Downloading & installing update on PC...",
                        fontSize = 12.5.sp,
                        color = palette.accent,
                    )
                }

                confirmRunningCount?.let { cnt ->
                    Text(
                        text = if (strings.isVietnamese) {
                            "PC đang có $cnt phiên AI đang chạy. Cập nhật sẽ khởi động lại Host Agent. Bạn vẫn muốn tiếp tục?"
                        } else {
                            "PC has $cnt running AI session(s). Updating will restart Host Agent. Continue anyway?"
                        },
                        fontSize = 12.5.sp,
                        color = palette.warn,
                    )
                }

                errorMsg?.let { err ->
                    Text(text = err, fontSize = 12.5.sp, color = palette.danger)
                }
            }
        },
        confirmButton = {
            when {
                isUpdatingLive -> {
                    GravityOutlinedButton(onClick = onDismiss) {
                        Text(if (strings.isVietnamese) "Chạy nền" else "Hide", maxLines = 1, softWrap = false)
                    }
                }
                confirmRunningCount != null -> {
                    GravityPrimaryButton(
                        enabled = !applying,
                        onClick = { triggerApply(force = true) },
                    ) {
                        Text(
                            if (strings.isVietnamese) "Vẫn cập nhật" else "Force Update",
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
                info?.update_available == true -> {
                    GravityPrimaryButton(
                        enabled = !checking && !applying,
                        onClick = { triggerApply(force = false) },
                    ) {
                        Text(
                            if (strings.isVietnamese) "Cập nhật Host ngay" else "Update Host Now",
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
                else -> {
                    GravityOutlinedButton(
                        enabled = !checking,
                        onClick = {
                            scope.launch {
                                checking = true
                                errorMsg = null
                                coordinator.checkHostUpdate(runtime.profile.id, refresh = true)
                                    .onSuccess { info = it }
                                    .onFailure { errorMsg = it.message }
                                checking = false
                            }
                        },
                    ) {
                        Text(if (strings.isVietnamese) "Kiểm tra lại" else "Check again", maxLines = 1, softWrap = false)
                    }
                }
            }
        },
        dismissButton = {
            if (!isUpdatingLive) {
                GravityOutlinedButton(onClick = onDismiss) {
                    Text(strings.closeAction, maxLines = 1, softWrap = false)
                }
            }
        },
    )
}
