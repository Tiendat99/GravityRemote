package com.gravity.remote.ui.screens

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gravity.remote.data.model.DiscoveredPc
import com.gravity.remote.data.remote.MultiPcCoordinator
import com.gravity.remote.data.remote.PcRuntimeState
import com.gravity.remote.discovery.QrPayloadParser
import com.gravity.remote.ui.components.QrScannerDialog
import com.gravity.remote.ui.components.SemanticBadge
import com.gravity.remote.ui.components.SemanticTone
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
    val scanState by coordinator.scanState.collectAsState()
    val pcStates by coordinator.pcStates.collectAsState()
    val activePcId by coordinator.activePcId.collectAsState()
    val pendingAlerts by coordinator.pendingApprovals.collectAsState()
    val scope = rememberCoroutineScope()

    var showQrScanner by remember { mutableStateOf(false) }
    var pairTargetUrl by remember { mutableStateOf<String?>(null) }
    var pairTargetTsUrl by remember { mutableStateOf<String?>(null) }
    var pairTargetName by remember { mutableStateOf("") }
    var pairInitialPin by remember { mutableStateOf("") }
    var showManualAdd by remember { mutableStateOf(false) }
    var editPcState by remember { mutableStateOf<PcRuntimeState?>(null) }
    var devicesPcId by remember { mutableStateOf<String?>(null) }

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
        // Quick Action Strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = scanState.activeSubnets.joinToString(" · "),
                fontSize = 12.sp,
                color = palette.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedButton(
                    onClick = { showQrScanner = true },
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Icon(Icons.Outlined.QrCodeScanner, null, modifier = Modifier.size(16.dp), tint = palette.accent)
                    Spacer(Modifier.width(5.dp))
                    Text("Quét QR", fontSize = 12.sp, color = palette.textPrimary)
                }
                IconButton(onClick = { showManualAdd = true }) {
                    Icon(Icons.Outlined.Add, "Thêm thủ công", tint = palette.textPrimary)
                }
                IconButton(onClick = { coordinator.startLanScan() }) {
                    if (scanState.isScanning) {
                        ScanningPulseIcon()
                    } else {
                        Icon(
                            Icons.Outlined.Refresh,
                            "Quét Wi-Fi",
                            tint = palette.textPrimary,
                        )
                    }
                }
            }
        }

        if (scanState.isScanning && scanState.totalTargets > 0) {
            val pct = (scanState.scannedCount.toFloat() / scanState.totalTargets.toFloat()).coerceIn(0f, 1f)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 4.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.panelSurface)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Đang tìm PC trong Wi-Fi...",
                        fontSize = 12.sp,
                        color = palette.accent,
                    )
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
            contentPadding = PaddingValues(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (displayDevices.isEmpty() && !scanState.isScanning) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(palette.panelSurface)
                            .border(1.dp, palette.border, RoundedCornerShape(18.dp))
                            .padding(20.dp),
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
                            text = "Chưa thấy PC nào trong Wi-Fi",
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 15.sp,
                            color = palette.textPrimary,
                        )
                        Text(
                            text = "Hãy bật Gravity Remote Agent trên PC và đảm bảo điện thoại dùng chung Wi-Fi (hoặc nhập địa chỉ Tailscale).",
                            fontSize = 13.sp,
                            color = palette.textSecondary,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { coordinator.startLanScan() },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = palette.primaryButtonBg,
                                    contentColor = palette.primaryButtonText,
                                ),
                            ) {
                                Text("Quét lại Wi-Fi")
                            }
                            OutlinedButton(onClick = { showQrScanner = true }) {
                                Text("Quét QR", color = palette.textPrimary)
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
                    coordinator.showToast("Mã QR không đúng định dạng Gravity Remote")
                } else if (!parsed.pin.isNullOrBlank()) {
                    scope.launch {
                        val res = coordinator.pairAndSavePc(
                            rawUrl = parsed.baseUrl,
                            pin = parsed.pin,
                            extraTailscaleUrl = parsed.tailscaleUrl,
                        )
                        res.onSuccess {
                            coordinator.showToast("Đã ghép đôi ${it.displayName}")
                            onOpenWorkspace()
                        }.onFailure { err ->
                            pairTargetUrl = parsed.baseUrl
                            pairTargetTsUrl = parsed.tailscaleUrl
                            pairTargetName = parsed.baseUrl
                            pairInitialPin = parsed.pin
                            coordinator.showToast("Ghép đôi QR lỗi: ${err.message}")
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
            onSave = { name, tsUrl ->
                coordinator.updatePcMetadata(rt.profile.id, name, tsUrl)
                editPcState = null
            },
        )
    }

    devicesPcId?.let { pid ->
        val rt = pcStates[pid]
        if (rt != null) {
            AlertDialog(
                onDismissRequest = { devicesPcId = null },
                containerColor = palette.panelSurface,
                title = { Text("Thiết bị đã ghép · ${rt.profile.displayName}", fontSize = 16.sp, color = palette.textPrimary) },
                text = {
                    if (rt.devices.isEmpty()) {
                        Text("Chưa có dữ liệu thiết bị.", fontSize = 13.sp, color = palette.textMuted)
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            rt.devices.forEach { d ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(palette.panelElevated)
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(d.device_name, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                                        Text("IP: ${d.last_ip.ifBlank { "-" }}", fontSize = 11.sp, color = palette.textMuted)
                                    }
                                    IconButton(onClick = { coordinator.revokeDevice(pid, d.token_id) }) {
                                        Icon(Icons.Outlined.DeleteOutline, "Thu hồi", tint = palette.danger, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    OutlinedButton(onClick = { devicesPcId = null }) {
                        Text("Đóng", color = palette.textPrimary)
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
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val palette = GravityTheme.colors
    val isPaired = dev.savedProfile?.hasValidToken == true && runtime?.tokenExpired != true
    val isOnline = dev.isOnline || runtime?.isOnline == true
    val dotColor = when {
        !isOnline -> palette.textMuted
        isPaired -> palette.ok
        else -> palette.warn
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(palette.panelSurface)
            .border(
                width = if (isSelected) 1.5.dp else 1.dp,
                color = if (isSelected) palette.accent else palette.border,
                shape = RoundedCornerShape(16.dp),
            )
            .clickable(enabled = isOnline) { onConnect() }
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(modifier = Modifier.size(9.dp).clip(CircleShape).background(dotColor))
                Text(
                    text = runtime?.profile?.displayName ?: dev.hostName,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp,
                    color = palette.textPrimary,
                )
                if (dev.isTailscale) {
                    SemanticBadge("Tailscale", SemanticTone.INFO)
                }
            }
            if (isOnline && dev.latencyMs > 0) {
                Text(
                    text = "${dev.latencyMs}ms",
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    color = palette.ok,
                )
            } else if (!isOnline) {
                Text(text = "Offline", fontSize = 11.sp, color = palette.textMuted)
            }
        }

        Text(
            text = "${runtime?.activeUrl?.ifBlank { dev.baseUrl } ?: dev.baseUrl} · agy ${dev.agyVersion.ifBlank { "?" }}",
            fontSize = 12.sp,
            fontFamily = FontFamily.Monospace,
            color = palette.textMuted,
        )

        if (runtime != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SemanticBadge("${runtime.projects.size} dự án", SemanticTone.NEUTRAL)
                if (pendingAlerts > 0) {
                    SemanticBadge("$pendingAlerts chờ duyệt", SemanticTone.WARN)
                }
                if (runtime.tokenExpired) {
                    SemanticBadge("Cần ghép lại PIN", SemanticTone.DANGER)
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (isPaired && isOnline) {
                Button(
                    onClick = onConnect,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.primaryButtonBg,
                        contentColor = palette.primaryButtonText,
                    ),
                ) {
                    Text(if (isSelected) "Mở Chat" else "Chọn PC này", fontSize = 13.sp)
                }
                OutlinedButton(onClick = onPair, shape = RoundedCornerShape(12.dp)) {
                    Text("Đổi PIN", fontSize = 12.sp, color = palette.textPrimary)
                }
            } else if (!isOnline && runtime?.profile?.macAddress != null) {
                OutlinedButton(
                    onClick = onWake,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Icon(Icons.Outlined.PowerSettingsNew, null, tint = palette.accent, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Đánh thức PC (WoL)", fontSize = 12.5.sp, color = palette.accent)
                }
            } else {
                Button(
                    onClick = onPair,
                    enabled = isOnline,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.primaryButtonBg,
                        contentColor = palette.primaryButtonText,
                    ),
                ) {
                    Text("Ghép đôi bằng PIN 6 số", fontSize = 13.sp)
                }
            }

            if (runtime != null) {
                if (onProjects != null && isOnline && isPaired) {
                    IconButton(onClick = onProjects, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Outlined.FolderOpen, "Quản lý Project", tint = palette.accent, modifier = Modifier.size(18.dp))
                    }
                }
                if (isOnline && isPaired) {
                    IconButton(onClick = onDevices, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Outlined.Devices, "Thiết bị", tint = palette.textMuted, modifier = Modifier.size(18.dp))
                    }
                }
                IconButton(onClick = onEdit, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Outlined.Edit, "Sửa", tint = palette.textMuted, modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Outlined.DeleteOutline, "Xóa", tint = palette.danger, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
private fun ScanningPulseIcon() {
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
        "Đang quét Wi-Fi",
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
    var pin by remember { mutableStateOf(initialPin) }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        containerColor = palette.panelSurface,
        title = { Text("Ghép đôi với $targetName", color = palette.textPrimary, fontSize = 17.sp) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(targetUrl, fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = palette.accent)
                OutlinedTextField(
                    value = pin,
                    onValueChange = { v -> pin = v.filter { it.isDigit() }.take(6) },
                    label = { Text("PIN 6 chữ số trên PC") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                err?.let { Text(it, color = palette.danger, fontSize = 12.sp) }
            }
        },
        confirmButton = {
            Button(
                enabled = !busy && pin.length == 6,
                onClick = {
                    busy = true
                    err = null
                    scope.launch {
                        val msg = onPair(targetUrl, pin)
                        busy = false
                        if (msg != null) err = msg
                    }
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = palette.primaryButtonBg,
                    contentColor = palette.primaryButtonText,
                ),
            ) {
                Text(if (busy) "Đang kết nối..." else "Kết nối")
            }
        },
        dismissButton = {
            OutlinedButton(enabled = !busy, onClick = onDismiss) {
                Text("Hủy", color = palette.textPrimary)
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
    var url by remember { mutableStateOf("http://192.168.1.") }
    var alias by remember { mutableStateOf("") }
    var pin by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        containerColor = palette.panelSurface,
        title = { Text("Thêm PC thủ công (LAN / Tailscale)", color = palette.textPrimary, fontSize = 16.sp) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("URL hoặc IP:Port") },
                    placeholder = { Text("http://192.168.1.25:8765") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = alias,
                    onValueChange = { alias = it },
                    label = { Text("Tên gợi nhớ (tùy chọn)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = pin,
                    onValueChange = { v -> pin = v.filter { it.isDigit() }.take(6) },
                    label = { Text("PIN 6 số") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                err?.let { Text(it, color = palette.danger, fontSize = 12.sp) }
            }
        },
        confirmButton = {
            Button(
                enabled = !busy && pin.length == 6 && url.isNotBlank(),
                onClick = {
                    busy = true
                    err = null
                    scope.launch {
                        val msg = onPair(url, pin, alias)
                        busy = false
                        if (msg != null) err = msg
                    }
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = palette.primaryButtonBg,
                    contentColor = palette.primaryButtonText,
                ),
            ) {
                Text(if (busy) "Đang ghép..." else "Ghép đôi")
            }
        },
        dismissButton = {
            OutlinedButton(enabled = !busy, onClick = onDismiss) {
                Text("Đóng", color = palette.textPrimary)
            }
        },
    )
}

@Composable
private fun EditPcDialog(
    runtime: PcRuntimeState,
    onDismiss: () -> Unit,
    onSave: (String, String?) -> Unit,
) {
    val palette = GravityTheme.colors
    var name by remember { mutableStateOf(runtime.profile.displayName) }
    var tsUrl by remember { mutableStateOf(runtime.profile.tailscaleUrl.orEmpty()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.panelSurface,
        title = { Text("Chỉnh sửa PC", color = palette.textPrimary, fontSize = 16.sp) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Tên hiển thị") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = tsUrl,
                    onValueChange = { tsUrl = it },
                    label = { Text("Tailscale URL (100.x.y.z:8765)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(name, tsUrl) },
                colors = ButtonDefaults.buttonColors(
                    containerColor = palette.primaryButtonBg,
                    contentColor = palette.primaryButtonText,
                ),
            ) {
                Text("Lưu")
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss) {
                Text("Hủy", color = palette.textPrimary)
            }
        },
    )
}
