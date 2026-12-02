package com.gravity.remote.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gravity.remote.BuildConfig
import com.gravity.remote.data.model.AgentMode
import com.gravity.remote.data.model.RulePreset
import com.gravity.remote.data.model.ThemePreference
import com.gravity.remote.data.remote.MultiPcCoordinator
import com.gravity.remote.ui.components.DesktopIdentityBadge
import com.gravity.remote.ui.components.GravitySwitch
import com.gravity.remote.ui.theme.GravityTheme
import com.gravity.remote.update.AppUpdateManager
import com.gravity.remote.update.AppUpdateState
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID

@Composable
fun SetupScreen(
    coordinator: MultiPcCoordinator,
    modifier: Modifier = Modifier,
    updateManager: AppUpdateManager? = null,
    onManageProjects: ((String) -> Unit)? = null,
) {
    val palette = GravityTheme.colors
    val context = LocalContext.current
    val resolvedUpdateManager = updateManager ?: remember(context) { AppUpdateManager(context) }
    val updateState by resolvedUpdateManager.state.collectAsState()
    val settings by coordinator.settings.collectAsState()
    val activePcId by coordinator.activePcId.collectAsState()
    val pcStates by coordinator.pcStates.collectAsState()
    val activePc = activePcId?.let { pcStates[it] }
    val scope = rememberCoroutineScope()

    val unknownSourcesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) {
        resolvedUpdateManager.retryPendingInstallIfAllowed()
    }

    var portsDraft by remember(settings.extraPortsCsv) { mutableStateOf(settings.extraPortsCsv) }
    var codeFontDraft by remember(settings.codeFontSizeSp) { mutableIntStateOf(settings.codeFontSizeSp) }
    var showAddRule by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(palette.bgCanvas),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Appearance: Light / Dark / System
        item {
            SettingsCard("Giao diện (Light / Dark Mode)") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ThemePreference.entries.forEach { pref ->
                        val selected = settings.themePreference == pref
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (selected) palette.accentContainer else palette.panelElevated)
                                .border(
                                    1.dp,
                                    if (selected) palette.accentBorder else palette.border,
                                    RoundedCornerShape(12.dp),
                                )
                                .clickable { coordinator.setThemePreference(pref) }
                                .padding(vertical = 10.dp, horizontal = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = when (pref) {
                                    ThemePreference.SYSTEM -> "Hệ thống"
                                    ThemePreference.LIGHT -> "Sáng"
                                    ThemePreference.DARK -> "Tối"
                                },
                                fontSize = 13.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (selected) palette.onAccentContainer else palette.textPrimary,
                            )
                        }
                    }
                }
            }
        }

        // App Update (Manual GitHub Releases check)
        item {
            SettingsCard("Cập nhật ứng dụng (GitHub Releases)") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Phiên bản hiện tại: v${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})",
                        fontSize = 13.sp,
                        fontFamily = FontFamily.Monospace,
                        color = palette.textPrimary,
                    )
                    Text(
                        text = "Chỉ kiểm tra phiên bản mới trên GitHub (Tiendat99/GravityRemote) khi bạn chủ động bấm nút.",
                        fontSize = 12.sp,
                        color = palette.textMuted,
                    )

                    when (val st = updateState) {
                        is AppUpdateState.Idle -> {}
                        is AppUpdateState.Checking -> {
                            Text("Đang kiểm tra bản phát hành mới từ GitHub...", fontSize = 12.5.sp, color = palette.accent)
                            LinearProgressIndicator(
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(99.dp)),
                                color = palette.accent,
                                trackColor = palette.panelElevated,
                            )
                        }
                        is AppUpdateState.UpToDate -> {
                            Text(
                                text = st.info.message,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = palette.onOkContainer,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(palette.okContainer)
                                    .border(1.dp, palette.okBorder, RoundedCornerShape(10.dp))
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                            )
                        }
                        is AppUpdateState.Available -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(palette.warnContainer)
                                    .border(1.dp, palette.warnBorder, RoundedCornerShape(10.dp))
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = "${st.info.message}${formatApkSizeSuffix(st.info.apkSizeBytes)}",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.onWarnContainer,
                                )
                                if (st.info.releaseNotes.isNotBlank()) {
                                    Text(
                                        text = st.info.releaseNotes.trim(),
                                        fontSize = 12.sp,
                                        color = palette.onWarnContainer.copy(alpha = 0.88f),
                                        maxLines = 6,
                                    )
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (!st.info.apkDownloadUrl.isNullOrBlank()) {
                                    Button(
                                        onClick = { resolvedUpdateManager.downloadAndInstall(st.info) },
                                        shape = RoundedCornerShape(12.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = palette.primaryButtonBg,
                                            contentColor = palette.primaryButtonText,
                                        ),
                                    ) {
                                        Text("Tải & Cài đặt APK", fontSize = 12.5.sp)
                                    }
                                }
                                OutlinedButton(
                                    onClick = {
                                        runCatching {
                                            context.startActivity(
                                                Intent(Intent.ACTION_VIEW, Uri.parse(st.info.releaseUrl))
                                            )
                                        }
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                ) {
                                    Text("Xem trên GitHub", color = palette.accent, fontSize = 12.5.sp)
                                }
                            }
                        }
                        is AppUpdateState.Downloading -> {
                            val pctText = st.progress?.let { "${(it * 100).toInt()}%" } ?: "..."
                            Text(
                                text = "Đang tải ${st.info.apkName ?: "GravityRemote.apk"} ($pctText)",
                                fontSize = 12.5.sp,
                                color = palette.accent,
                            )
                            val prog = st.progress
                            if (prog != null) {
                                LinearProgressIndicator(
                                    progress = { prog },
                                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(99.dp)),
                                    color = palette.accent,
                                    trackColor = palette.panelElevated,
                                )
                            } else {
                                LinearProgressIndicator(
                                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(99.dp)),
                                    color = palette.accent,
                                    trackColor = palette.panelElevated,
                                )
                            }
                        }
                        is AppUpdateState.NeedsInstallPermission -> {
                            Text(
                                text = "Đã tải xong v${st.info.latestVersion}. Cần bật quyền 'Cài đặt ứng dụng không xác định' cho Gravity Remote để cập nhật.",
                                fontSize = 12.5.sp,
                                color = palette.onWarnContainer,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(palette.warnContainer)
                                    .border(1.dp, palette.warnBorder, RoundedCornerShape(10.dp))
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                            )
                            Button(
                                onClick = {
                                    unknownSourcesLauncher.launch(
                                        resolvedUpdateManager.buildUnknownSourcesSettingsIntent()
                                    )
                                },
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = palette.primaryButtonBg,
                                    contentColor = palette.primaryButtonText,
                                ),
                            ) {
                                Text("Cấp quyền & Cài đặt APK", fontSize = 12.5.sp)
                            }
                        }
                        is AppUpdateState.ReadyToInstall -> {
                            Text(
                                text = "Đã tải và xác thực APK v${st.info.latestVersion}. Nếu trình cài đặt chưa mở, bấm nút bên dưới.",
                                fontSize = 12.5.sp,
                                color = palette.onOkContainer,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(palette.okContainer)
                                    .border(1.dp, palette.okBorder, RoundedCornerShape(10.dp))
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                            )
                            Button(
                                onClick = { resolvedUpdateManager.launchApkInstaller(File(st.apkPath)) },
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = palette.primaryButtonBg,
                                    contentColor = palette.primaryButtonText,
                                ),
                            ) {
                                Text("Mở trình cài đặt APK", fontSize = 12.5.sp)
                            }
                        }
                        is AppUpdateState.Error -> {
                            Text(
                                text = st.message,
                                fontSize = 12.5.sp,
                                color = palette.onDangerContainer,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(palette.dangerContainer)
                                    .border(1.dp, palette.dangerBorder, RoundedCornerShape(10.dp))
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            enabled = updateState !is AppUpdateState.Checking && updateState !is AppUpdateState.Downloading,
                            onClick = { resolvedUpdateManager.checkForUpdates() },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.testTag("btn_check_app_update"),
                        ) {
                            Text("Kiểm tra cập nhật", color = palette.accent, fontSize = 12.5.sp)
                        }
                        OutlinedButton(
                            onClick = {
                                runCatching {
                                    context.startActivity(
                                        Intent(Intent.ACTION_VIEW, Uri.parse(AppUpdateManager.GITHUB_RELEASES_PAGE))
                                    )
                                }
                            },
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Text("GitHub Releases", color = palette.textPrimary, fontSize = 12.5.sp)
                        }
                    }
                }
            }
        }

        // Default Execution Mode
        item {
            SettingsCard("Chế độ chạy mặc định (Agent Mode)") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AgentMode.entries.forEach { mode ->
                        val selected = settings.defaultMode == mode.cliValue
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (selected) palette.accentSoft else palette.panelElevated)
                                .border(
                                    1.dp,
                                    if (selected) palette.accent else palette.border,
                                    RoundedCornerShape(12.dp),
                                )
                                .clickable {
                                    scope.launch {
                                        coordinator.prefs.updateSettings { it.copy(defaultMode = mode.cliValue) }
                                    }
                                }
                                .padding(12.dp),
                        ) {
                            Text(
                                text = mode.label,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (selected) palette.accent else palette.textPrimary,
                            )
                            Text(mode.description, fontSize = 12.sp, color = palette.textSecondary)
                        }
                    }
                }
            }
        }

        // Rule Presets
        item {
            SettingsCard("Antigravity Rules & Prompt Presets") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Các rule được bật sẽ tự động đính kèm khi bạn gửi tin nhắn.",
                        fontSize = 12.sp,
                        color = palette.textMuted,
                    )
                    settings.rulePresets.forEach { rule ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(palette.panelElevated)
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(rule.title, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, color = palette.textPrimary)
                                Text(rule.promptPrefix, fontSize = 11.5.sp, color = palette.textMuted, maxLines = 2)
                            }
                            GravitySwitch(
                                checked = rule.enabled,
                                onCheckedChange = { checked ->
                                    scope.launch {
                                        coordinator.prefs.updateSettings { s ->
                                            s.copy(
                                                rulePresets = s.rulePresets.map {
                                                    if (it.id == rule.id) it.copy(enabled = checked) else it
                                                }
                                            )
                                        }
                                    }
                                },
                            )
                        }
                    }
                    OutlinedButton(onClick = { showAddRule = true }, shape = RoundedCornerShape(12.dp)) {
                        Text("+ Thêm Rule cá nhân", color = palette.accent, fontSize = 12.5.sp)
                    }
                }
            }
        }

        // Notifications & Background Service
        item {
            SettingsCard("Thông báo & Trải nghiệm") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ToggleRow("Giữ kết nối nền (Foreground Monitor)", settings.backgroundServiceEnabled) { v ->
                        scope.launch { coordinator.prefs.updateSettings { it.copy(backgroundServiceEnabled = v) } }
                    }
                    ToggleRow("Rung khi có yêu cầu Approve", settings.vibrateOnApproval) { v ->
                        scope.launch { coordinator.prefs.updateSettings { it.copy(vibrateOnApproval = v) } }
                    }
                    ToggleRow("Âm thanh thông báo Approve", settings.soundOnApproval) { v ->
                        scope.launch { coordinator.prefs.updateSettings { it.copy(soundOnApproval = v) } }
                    }
                    ToggleRow("Rung nhẹ khi Agent trả lời xong", settings.vibrateOnComplete) { v ->
                        scope.launch { coordinator.prefs.updateSettings { it.copy(vibrateOnComplete = v) } }
                    }
                    ToggleRow("Tự mở rộng khối suy luận", settings.autoExpandThinking) { v ->
                        scope.launch { coordinator.prefs.updateSettings { it.copy(autoExpandThinking = v) } }
                    }
                    ToggleRow("Giữ sáng màn hình khi đang stream", settings.keepScreenAwake) { v ->
                        scope.launch { coordinator.prefs.updateSettings { it.copy(keepScreenAwake = v) } }
                    }
                }
            }
        }

        // Network & Code Display
        item {
            SettingsCard("Mạng LAN & Cỡ chữ Code") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    ToggleRow("Tự tìm PC khi mở app", settings.autoScanOnStart) { v ->
                        scope.launch { coordinator.prefs.updateSettings { it.copy(autoScanOnStart = v) } }
                    }
                    OutlinedTextField(
                        value = portsDraft,
                        onValueChange = { portsDraft = it },
                        label = { Text("Cổng TCP quét (phân cách dấu phẩy)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        onClick = {
                            scope.launch {
                                coordinator.prefs.updateSettings { it.copy(extraPortsCsv = portsDraft) }
                                coordinator.startLanScan()
                                coordinator.showToast("Đã lưu cổng và bắt đầu quét LAN")
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.primaryButtonBg,
                            contentColor = palette.primaryButtonText,
                        ),
                    ) {
                        Text("Lưu cổng & Quét lại")
                    }
                    Text("Cỡ chữ Code & Diff: $codeFontDraft sp", fontSize = 13.sp, color = palette.textPrimary)
                    Slider(
                        value = codeFontDraft.toFloat(),
                        onValueChange = { valSp -> codeFontDraft = valSp.toInt() },
                        onValueChangeFinished = {
                            scope.launch {
                                coordinator.prefs.updateSettings { it.copy(codeFontSizeSp = codeFontDraft) }
                            }
                        },
                        valueRange = 10f..16f,
                        steps = 5,
                    )
                }
            }
        }

        // Host Info
        item {
            SettingsCard("Thông tin PC Host") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (activePc != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            DesktopIdentityBadge(
                                pcId = activePc.profile.id,
                                pcName = activePc.profile.displayName,
                                isOnline = activePc.isOnline,
                            )
                            Text(activePc.profile.hostName, fontSize = 12.5.sp, color = palette.textSecondary)
                        }
                        Text("LAN: ${activePc.profile.lanUrl}", fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = palette.accent)
                        if (!activePc.profile.tailscaleUrl.isNullOrBlank()) {
                            Text("Tailscale: ${activePc.profile.tailscaleUrl}", fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = palette.textSecondary)
                        }
                        Text("agy CLI: ${activePc.agyVersion.ifBlank { "-" }}", fontSize = 12.sp, color = palette.textMuted)
                        if (onManageProjects != null) {
                            OutlinedButton(
                                onClick = { onManageProjects(activePc.profile.id) },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.padding(top = 4.dp),
                            ) {
                                Text("Quản lý Project trên PC này (${activePc.projects.size})", fontSize = 12.5.sp, color = palette.accent)
                            }
                        }
                    } else {
                        Text("Chưa chọn PC.", fontSize = 12.sp, color = palette.textMuted)
                    }
                }
            }
        }
    }

    if (showAddRule) {
        var title by remember { mutableStateOf("") }
        var prefix by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddRule = false },
            containerColor = palette.panelSurface,
            title = { Text("Thêm Rule Preset", color = palette.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text("Tên ngắn") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = prefix,
                        onValueChange = { prefix = it },
                        label = { Text("Nội dung hướng dẫn gửi kèm prompt") },
                        minLines = 3,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = title.isNotBlank() && prefix.isNotBlank(),
                    onClick = {
                        val rule = RulePreset(
                            id = "custom_${UUID.randomUUID().toString().take(6)}",
                            title = title.trim(),
                            promptPrefix = prefix.trim(),
                            enabled = true,
                        )
                        scope.launch {
                            coordinator.prefs.updateSettings { it.copy(rulePresets = it.rulePresets + rule) }
                        }
                        showAddRule = false
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.primaryButtonBg,
                        contentColor = palette.primaryButtonText,
                    ),
                ) {
                    Text("Thêm")
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { showAddRule = false }) {
                    Text("Hủy", color = palette.textPrimary)
                }
            },
        )
    }
}

@Composable
private fun SettingsCard(title: String, content: @Composable () -> Unit) {
    val palette = GravityTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(palette.panelSurface)
            .border(1.dp, palette.border, RoundedCornerShape(16.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
        content()
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onToggle: (Boolean) -> Unit) {
    val palette = GravityTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, fontSize = 13.sp, color = palette.textPrimary, modifier = Modifier.weight(1f).padding(end = 8.dp))
        GravitySwitch(checked = checked, onCheckedChange = onToggle)
    }
}

private fun formatApkSizeSuffix(sizeBytes: Long): String {
    if (sizeBytes <= 0L) return ""
    val mb = sizeBytes.toDouble() / (1024.0 * 1024.0)
    return " (%.1f MB)".format(mb)
}
