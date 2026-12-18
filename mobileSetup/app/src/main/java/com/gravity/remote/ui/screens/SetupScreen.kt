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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.text.input.PasswordVisualTransformation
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
import com.gravity.remote.security.BiometricLockHelper
import com.gravity.remote.service.PushWakeupManager
import com.gravity.remote.data.model.AgentMode
import com.gravity.remote.data.model.AppLanguage
import com.gravity.remote.data.model.RulePreset
import com.gravity.remote.data.model.ThemePreference
import com.gravity.remote.data.remote.MultiPcCoordinator
import com.gravity.remote.ui.components.DesktopIdentityBadge
import com.gravity.remote.ui.components.GravityOutlinedButton
import com.gravity.remote.ui.components.GravityPrimaryButton
import com.gravity.remote.ui.components.GravitySwitch
import com.gravity.remote.ui.components.GravityTonalButton
import com.gravity.remote.ui.components.SemanticBadge
import com.gravity.remote.ui.components.SemanticTone
import com.gravity.remote.ui.components.TransportModeBadge
import com.gravity.remote.ui.i18n.GravityStrings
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
    val strings = GravityStrings.current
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
    var pushEndpointDraft by remember(settings.pushEndpoint) { mutableStateOf(settings.pushEndpoint) }
    var pushAuthDraft by remember(settings.pushAuthToken) { mutableStateOf(settings.pushAuthToken) }
    val detectedDistributors = remember(context) { PushWakeupManager.detectUnifiedPushDistributors(context) }
    var codeFontDraft by remember(settings.codeFontSizeSp) { mutableIntStateOf(settings.codeFontSizeSp) }
    var showAddRule by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(palette.bgCanvas)
            .testTag("settings_list"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Appearance: System / Light / Dark
        item {
            SettingsCard(strings.settingsAppearance) {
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
                                .let { mod ->
                                    if (selected) mod.border(1.dp, palette.accentBorder, RoundedCornerShape(12.dp))
                                    else mod
                                }
                                .clickable { coordinator.setThemePreference(pref) }
                                .padding(vertical = 10.dp, horizontal = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = strings.themeLabel(pref),
                                fontSize = 13.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (selected) palette.onAccentContainer else palette.textPrimary,
                            )
                        }
                    }
                }
            }
        }

        // Language: System / Vietnamese / English
        item {
            SettingsCard(strings.settingsLanguage) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val langs = listOf(
                        AppLanguage.SYSTEM to strings.langSystem,
                        AppLanguage.VI to strings.langVi,
                        AppLanguage.EN to strings.langEn,
                    )
                    langs.forEach { (lang, label) ->
                        val selected = settings.language == lang
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (selected) palette.accentContainer else palette.panelElevated)
                                .let { mod ->
                                    if (selected) mod.border(1.dp, palette.accentBorder, RoundedCornerShape(12.dp))
                                    else mod
                                }
                                .clickable { coordinator.setLanguage(lang) }
                                .padding(vertical = 10.dp, horizontal = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = label,
                                fontSize = 13.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (selected) palette.onAccentContainer else palette.textPrimary,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }

        // App Update (GitHub Releases)
        item {
            SettingsCard(strings.settingsUpdates) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = strings.currentVersionLabel(BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE),
                        fontSize = 13.sp,
                        fontFamily = FontFamily.Monospace,
                        color = palette.textPrimary,
                    )
                    Text(
                        text = strings.updateManualHint,
                        fontSize = 12.sp,
                        color = palette.textMuted,
                    )

                    when (val st = updateState) {
                        is AppUpdateState.Idle -> {}
                        is AppUpdateState.Checking -> {
                            Text(strings.checkingUpdates, fontSize = 12.5.sp, color = palette.accent)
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
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(palette.okContainer)
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                            )
                        }
                        is AppUpdateState.Available -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(palette.warnContainer)
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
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
                                    GravityPrimaryButton(
                                        onClick = { resolvedUpdateManager.downloadAndInstall(st.info) },
                                    ) {
                                        Text(strings.downloadAndInstallApk, fontSize = 12.5.sp, maxLines = 1, softWrap = false)
                                    }
                                }
                                GravityOutlinedButton(
                                    onClick = {
                                        runCatching {
                                            context.startActivity(
                                                Intent(Intent.ACTION_VIEW, Uri.parse(st.info.releaseUrl))
                                            )
                                        }
                                    },
                                ) {
                                    Text(strings.viewOnGithub, color = palette.accent, fontSize = 12.5.sp, maxLines = 1, softWrap = false)
                                }
                            }
                        }
                        is AppUpdateState.Downloading -> {
                            val pctText = st.progress?.let { "${(it * 100).toInt()}%" } ?: "..."
                            Text(
                                text = strings.downloadingApk(st.info.apkName ?: "GravityRemote.apk", pctText),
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
                                text = strings.needUnknownSourcesPerm(st.info.latestVersion),
                                fontSize = 12.5.sp,
                                color = palette.onWarnContainer,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(palette.warnContainer)
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                            )
                            GravityPrimaryButton(
                                onClick = {
                                    unknownSourcesLauncher.launch(
                                        resolvedUpdateManager.buildUnknownSourcesSettingsIntent()
                                    )
                                },
                            ) {
                                Text(strings.grantPermAndInstall, fontSize = 12.5.sp, maxLines = 1, softWrap = false)
                            }
                        }
                        is AppUpdateState.ReadyToInstall -> {
                            Text(
                                text = strings.readyToInstallApk(st.info.latestVersion),
                                fontSize = 12.5.sp,
                                color = palette.onOkContainer,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(palette.okContainer)
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                            )
                            GravityPrimaryButton(
                                onClick = { resolvedUpdateManager.launchApkInstaller(File(st.apkPath)) },
                            ) {
                                Text(strings.openApkInstaller, fontSize = 12.5.sp, maxLines = 1, softWrap = false)
                            }
                        }
                        is AppUpdateState.Error -> {
                            Text(
                                text = st.message,
                                fontSize = 12.5.sp,
                                color = palette.onDangerContainer,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(palette.dangerContainer)
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GravityTonalButton(
                            enabled = updateState !is AppUpdateState.Checking && updateState !is AppUpdateState.Downloading,
                            loading = updateState is AppUpdateState.Checking,
                            onClick = { resolvedUpdateManager.checkForUpdates() },
                            modifier = Modifier.testTag("btn_check_app_update"),
                        ) {
                            Text(strings.checkForUpdatesBtn, color = palette.accent, fontSize = 12.5.sp, maxLines = 1, softWrap = false)
                        }
                        GravityOutlinedButton(
                            onClick = {
                                runCatching {
                                    context.startActivity(
                                        Intent(Intent.ACTION_VIEW, Uri.parse(AppUpdateManager.GITHUB_RELEASES_PAGE))
                                    )
                                }
                            },
                        ) {
                            Text(strings.githubReleasesBtn, fontSize = 12.5.sp, maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
        }

        // Default Execution Mode
        item {
            SettingsCard(strings.settingsDefaultMode) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AgentMode.entries.forEach { mode ->
                        val selected = settings.defaultMode == mode.cliValue
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (selected) palette.accentContainer else palette.panelElevated)
                                .let { mod ->
                                    if (selected) mod.border(1.dp, palette.accentBorder, RoundedCornerShape(14.dp))
                                    else mod
                                }
                                .clickable {
                                    scope.launch {
                                        coordinator.prefs.updateSettings { it.copy(defaultMode = mode.cliValue) }
                                    }
                                }
                                .padding(12.dp),
                        ) {
                            Text(
                                text = strings.modeLabel(mode),
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (selected) palette.onAccentContainer else palette.textPrimary,
                            )
                            Text(
                                text = strings.modeDescription(mode),
                                fontSize = 12.sp,
                                color = if (selected) palette.onAccentContainer.copy(alpha = 0.85f) else palette.textSecondary,
                            )
                        }
                    }
                }
            }
        }

        // Rule Presets
        item {
            SettingsCard(strings.settingsRules) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = strings.rulesDesc,
                        fontSize = 12.sp,
                        color = palette.textMuted,
                    )
                    settings.rulePresets.forEach { rule ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(palette.panelElevated)
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(strings.ruleTitle(rule.id, rule.title), fontSize = 13.5.sp, fontWeight = FontWeight.Medium, color = palette.textPrimary)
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
                    GravityTonalButton(onClick = { showAddRule = true }) {
                        Text("+ ${strings.addPersonalRuleBtn}", color = palette.accent, fontSize = 12.5.sp, maxLines = 1, softWrap = false)
                    }
                }
            }
        }

        // Notifications & Background Service
        item {
            SettingsCard(strings.settingsNotifications) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ToggleRow(strings.toggleBackgroundMonitor, settings.backgroundServiceEnabled) { v ->
                        scope.launch { coordinator.prefs.updateSettings { it.copy(backgroundServiceEnabled = v) } }
                    }
                    ToggleRow(strings.toggleVibrateApproval, settings.vibrateOnApproval) { v ->
                        scope.launch { coordinator.prefs.updateSettings { it.copy(vibrateOnApproval = v) } }
                    }
                    ToggleRow(strings.toggleSoundApproval, settings.soundOnApproval) { v ->
                        scope.launch { coordinator.prefs.updateSettings { it.copy(soundOnApproval = v) } }
                    }
                    ToggleRow(strings.toggleVibrateComplete, settings.vibrateOnComplete) { v ->
                        scope.launch { coordinator.prefs.updateSettings { it.copy(vibrateOnComplete = v) } }
                    }
                    ToggleRow(strings.toggleKeepScreenAwake, settings.keepScreenAwake) { v ->
                        scope.launch { coordinator.prefs.updateSettings { it.copy(keepScreenAwake = v) } }
                    }
                    ToggleRow(
                        label = if (strings.isVietnamese) "Gợi ý trả lời nhanh (Quick Reply Chips)" else "Quick Reply Suggestion Chips",
                        checked = settings.quickReplySuggestionsEnabled,
                    ) { v ->
                        scope.launch { coordinator.prefs.updateSettings { it.copy(quickReplySuggestionsEnabled = v) } }
                    }
                    ToggleRow(
                        label = if (strings.isVietnamese) "Khóa ứng dụng bằng Sinh trắc học / Mã khóa" else "Biometric / Device Lock",
                        checked = settings.biometricLockEnabled,
                    ) { v ->
                        if (v && !BiometricLockHelper.canUseBiometricOrDeviceCredential(context)) {
                            coordinator.showToast(
                                if (strings.isVietnamese) "Thiết bị chưa bật mật khẩu/vân tay khóa màn hình"
                                else "Set up screen lock or biometrics in Android Settings first",
                            )
                        } else {
                            scope.launch { coordinator.prefs.updateSettings { it.copy(biometricLockEnabled = v) } }
                        }
                    }
                }
            }
        }

        // Zero-Payload Push & Adaptive Battery (EC-76)
        item {
            SettingsCard(
                if (strings.isVietnamese) "Zero-Payload Push & Tiết kiệm pin" else "Zero-Payload Push & Battery",
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = if (strings.isVietnamese) {
                            "Chỉ gửi tín hiệu đánh thức tối giản (0 byte mã nguồn/prompt) qua UnifiedPush hoặc ntfy để đánh thức app khi màn hình tắt (MIUI/Doze)."
                        } else {
                            "Sends minimal wakeup signals only (0 bytes of source code or prompts) via UnifiedPush or ntfy to wake the app during Doze."
                        },
                        fontSize = 12.sp,
                        color = palette.textMuted,
                    )
                    ToggleRow(
                        label = if (strings.isVietnamese) "Bật đánh thức Push Zero-Payload" else "Enable Zero-Payload Push wakeup",
                        checked = settings.pushEnabled,
                    ) { v ->
                        scope.launch {
                            coordinator.updatePushSettings(
                                enabled = v,
                                endpoint = pushEndpointDraft,
                                authToken = pushAuthDraft,
                                adaptiveBatteryEnabled = settings.adaptiveBatteryEnabled,
                            )
                            if (v && PushWakeupManager.isValidPushEndpoint(pushEndpointDraft)) {
                                coordinator.syncPushSubscriptionToAllPcs()
                            }
                        }
                    }
                    ToggleRow(
                        label = if (strings.isVietnamese) "Ngủ socket nền sau 5 phút tắt màn hình khi rảnh" else "Sleep background WS after 5m idle screen-off",
                        checked = settings.adaptiveBatteryEnabled,
                    ) { v ->
                        scope.launch {
                            coordinator.updatePushSettings(
                                enabled = settings.pushEnabled,
                                endpoint = pushEndpointDraft,
                                authToken = pushAuthDraft,
                                adaptiveBatteryEnabled = v,
                            )
                        }
                    }
                    val distLabel = if (detectedDistributors.isEmpty()) {
                        if (strings.isVietnamese) "UnifiedPush: Chưa phát hiện app phân phối (dùng ntfy HTTPS bên dưới)" else "UnifiedPush: No distributor installed (use ntfy HTTPS below)"
                    } else {
                        val pkg = detectedDistributors.first()
                        if (strings.isVietnamese) "UnifiedPush sẵn sàng: $pkg" else "UnifiedPush detected: $pkg"
                    }
                    Text(distLabel, fontSize = 11.5.sp, color = if (detectedDistributors.isEmpty()) palette.textMuted else palette.ok)

                    OutlinedTextField(
                        value = pushEndpointDraft,
                        onValueChange = { pushEndpointDraft = it },
                        label = { Text(if (strings.isVietnamese) "Endpoint Push (HTTPS / ntfy)" else "Push Endpoint (HTTPS / ntfy)") },
                        singleLine = true,
                        colors = GravityTheme.textFieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = pushAuthDraft,
                        onValueChange = { pushAuthDraft = it },
                        label = { Text(if (strings.isVietnamese) "Bearer Token (tuỳ chọn)" else "Bearer Token (optional)") },
                        singleLine = true,
                        colors = GravityTheme.textFieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GravityTonalButton(
                            onClick = {
                                val generated = PushWakeupManager.generateRandomNtfyTopicUrl()
                                pushEndpointDraft = generated
                                scope.launch {
                                    coordinator.updatePushSettings(
                                        enabled = true,
                                        endpoint = generated,
                                        authToken = pushAuthDraft,
                                        adaptiveBatteryEnabled = settings.adaptiveBatteryEnabled,
                                    )
                                }
                            },
                        ) {
                            Text(
                                text = if (strings.isVietnamese) "Tạo topic ntfy 256-bit" else "New 256-bit ntfy",
                                fontSize = 12.sp,
                                color = palette.accent,
                                maxLines = 1,
                            )
                        }
                        if (detectedDistributors.isNotEmpty()) {
                            GravityTonalButton(
                                onClick = {
                                    PushWakeupManager.requestUnifiedPushRegistration(context, detectedDistributors.first())
                                    coordinator.showToast(
                                        if (strings.isVietnamese) "Đã gửi yêu cầu đăng ký UnifiedPush..." else "Requested UnifiedPush registration...",
                                    )
                                },
                            ) {
                                Text(
                                    text = if (strings.isVietnamese) "Đăng ký UnifiedPush" else "Register UP",
                                    fontSize = 12.sp,
                                    color = palette.accent,
                                    maxLines = 1,
                                )
                            }
                        } else {
                            GravityTonalButton(
                                onClick = {
                                    runCatching {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://ntfy.sh")))
                                    }
                                },
                            ) {
                                Text(
                                    text = if (strings.isVietnamese) "Hướng dẫn ntfy" else "ntfy Guide",
                                    fontSize = 12.sp,
                                    color = palette.accent,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                    GravityPrimaryButton(
                        enabled = PushWakeupManager.isValidPushEndpoint(pushEndpointDraft),
                        onClick = {
                            scope.launch {
                                coordinator.updatePushSettings(
                                    enabled = true,
                                    endpoint = pushEndpointDraft,
                                    authToken = pushAuthDraft,
                                    adaptiveBatteryEnabled = settings.adaptiveBatteryEnabled,
                                )
                                val synced = coordinator.syncPushSubscriptionToAllPcs()
                                val pcId = activePc?.profile?.id
                                val testRes = pcId?.let { coordinator.sendTestPush(it) }
                                val msg = when {
                                    synced == 0 -> if (strings.isVietnamese) "Đã lưu cục bộ (chưa đồng bộ được PC)" else "Saved locally (PC offline)"
                                    testRes?.isSuccess == true && testRes.getOrNull()?.delivered ?: 0 > 0 ->
                                        if (strings.isVietnamese) "Đã đồng bộ $synced PC & gửi Push thử thành công!" else "Synced $synced PC(s) & test push delivered!"
                                    else ->
                                        if (strings.isVietnamese) "Đã đồng bộ $synced PC" else "Synced $synced PC(s)"
                                }
                                coordinator.showToast(msg)
                            }
                        },
                    ) {
                        Text(
                            text = if (strings.isVietnamese) "Lưu, Đồng bộ & Gửi thử Push" else "Save, Sync & Test Push",
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
        }

        // Network & Code Display
        item {
            SettingsCard(strings.settingsNetworkCode) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    ToggleRow(strings.toggleAutoScan, settings.autoScanOnStart) { v ->
                        scope.launch { coordinator.prefs.updateSettings { it.copy(autoScanOnStart = v) } }
                    }
                    OutlinedTextField(
                        value = portsDraft,
                        onValueChange = { portsDraft = it },
                        label = { Text(strings.tcpPortsLabel) },
                        singleLine = true,
                        colors = GravityTheme.textFieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    GravityPrimaryButton(
                        onClick = {
                            scope.launch {
                                coordinator.prefs.updateSettings { it.copy(extraPortsCsv = portsDraft) }
                                coordinator.startLanScan()
                                coordinator.showToast(strings.savedPortsToast)
                            }
                        },
                    ) {
                        Text(strings.savePortsAndScanBtn, maxLines = 1, softWrap = false)
                    }
                    Text(strings.codeFontSizeLabel(codeFontDraft), fontSize = 13.sp, color = palette.textPrimary)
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
            SettingsCard(strings.settingsHostInfo) {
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
                                iconKey = activePc.profile.iconKey,
                            )
                            Text(activePc.profile.hostName, fontSize = 12.5.sp, color = palette.textSecondary)
                        }
                        Text("LAN: ${activePc.profile.lanUrl.ifBlank { "-" }}", fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = palette.accent)
                        if (!activePc.profile.tailscaleUrl.isNullOrBlank()) {
                            Text("Tailscale: ${activePc.profile.tailscaleUrl}", fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = palette.textSecondary)
                        }
                        if (!activePc.profile.pcNodeId.isNullOrBlank()) {
                            Text(
                                text = "Node ID: ${activePc.profile.pcNodeId.take(16)}...",
                                fontSize = 12.sp,
                                fontFamily = FontFamily.Monospace,
                                color = palette.textSecondary,
                            )
                        }
                        if (!activePc.profile.customRelayUrl.isNullOrBlank()) {
                            Text(
                                text = "Relay: ${activePc.profile.customRelayUrl}",
                                fontSize = 12.sp,
                                fontFamily = FontFamily.Monospace,
                                color = palette.textMuted,
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            TransportModeBadge(
                                mode = activePc.transportMode,
                                isOnline = activePc.isOnline,
                                isVietnamese = strings.isVietnamese,
                                rttMs = activePc.rttMs,
                            )
                            SemanticBadge(
                                text = if (coordinator.isIrohNativeAvailable) {
                                    "Iroh Native: OK"
                                } else {
                                    "Iroh Local (-SkipNativeBuild)"
                                },
                                tone = if (coordinator.isIrohNativeAvailable) SemanticTone.OK else SemanticTone.NEUTRAL,
                            )
                        }
                        Text("Antigravity CLI: ${activePc.agyVersion.ifBlank { "-" }}", fontSize = 12.sp, color = palette.textMuted)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                            GravityTonalButton(
                                onClick = { coordinator.triggerFailoverProbe() },
                            ) {
                                Text(
                                    text = if (strings.isVietnamese) "Kiểm tra Failover" else "Probe Transport",
                                    fontSize = 12.5.sp,
                                    color = palette.accent,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                            if (onManageProjects != null) {
                                GravityTonalButton(
                                    onClick = { onManageProjects(activePc.profile.id) },
                                ) {
                                    Text(strings.manageProjectsOnPcBtn(activePc.projects.size), fontSize = 12.5.sp, color = palette.accent, maxLines = 1, softWrap = false)
                                }
                            }
                        }
                    } else {
                        Text(strings.noPcSelected, fontSize = 12.sp, color = palette.textMuted)
                    }
                }
            }
        }

        // Optional Local Provider Translation Proxy (EC-98 · DPAPI + HTTPS-only)
        activePc?.takeIf { it.isOnline }?.let { onlinePc ->
            item {
                val proxyStatus by coordinator.providerProxyStatus.collectAsState()
                var proxyEnabled by remember(proxyStatus) { mutableStateOf(proxyStatus?.enabled ?: false) }
                var upstreamUrl by remember(proxyStatus) { mutableStateOf(proxyStatus?.upstream_url ?: "http://127.0.0.1:11434/v1") }
                var modelOverride by remember(proxyStatus) { mutableStateOf(proxyStatus?.model_override.orEmpty()) }
                var apiKeyInput by remember { mutableStateOf("") }

                LaunchedEffect(onlinePc.profile.id) {
                    coordinator.refreshProviderProxy(onlinePc.profile.id)
                }

                SettingsCard(
                    title = "Local Provider Proxy (DPAPI)",
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = if (strings.isVietnamese) "Chuyển dịch Anthropic <-> OpenAI/Ollama cục bộ, bảo vệ API key bằng DPAPI." else "Translate Anthropic <-> OpenAI/Ollama locally with DPAPI-encrypted API key.",
                            fontSize = 12.sp,
                            color = palette.textSecondary,
                        )
                        ToggleRow(
                            label = if (strings.isVietnamese) "Bật Proxy cho Claude Code" else "Enable Proxy for Claude Code",
                            checked = proxyEnabled,
                            onToggle = { proxyEnabled = it },
                        )
                        OutlinedTextField(
                            value = upstreamUrl,
                            onValueChange = { upstreamUrl = it },
                            label = { Text("Upstream URL (HTTPS / 127.0.0.1)") },
                            singleLine = true,
                            colors = GravityTheme.textFieldColors(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = modelOverride,
                            onValueChange = { modelOverride = it },
                            label = { Text("Model Override") },
                            singleLine = true,
                            colors = GravityTheme.textFieldColors(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = apiKeyInput,
                            onValueChange = { apiKeyInput = it },
                            label = { Text(proxyStatus?.masked_api_key?.let { "API Key ($it)" } ?: "API Key") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            colors = GravityTheme.textFieldColors(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        GravityPrimaryButton(
                            onClick = {
                                coordinator.configureProviderProxy(
                                    pcId = onlinePc.profile.id,
                                    enabled = proxyEnabled,
                                    upstreamUrl = upstreamUrl.trim(),
                                    modelOverride = modelOverride.trim().ifBlank { null },
                                    apiKey = apiKeyInput.trim().ifBlank { null },
                                )
                                apiKeyInput = ""
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(if (strings.isVietnamese) "Lưu cấu hình Proxy" else "Save Proxy Config", maxLines = 1)
                        }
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
            title = { Text(strings.addRuleDialogTitle, color = palette.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text(strings.ruleTitleLabel) },
                        singleLine = true,
                        colors = GravityTheme.textFieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = prefix,
                        onValueChange = { prefix = it },
                        label = { Text(strings.rulePromptLabel) },
                        minLines = 3,
                        colors = GravityTheme.textFieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                GravityPrimaryButton(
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
                ) {
                    Text(strings.addAction, maxLines = 1, softWrap = false)
                }
            },
            dismissButton = {
                GravityOutlinedButton(onClick = { showAddRule = false }) {
                    Text(strings.cancelAction, maxLines = 1, softWrap = false)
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
            .clip(RoundedCornerShape(22.dp))
            .background(palette.panelSurface)
            .border(0.75.dp, palette.border.copy(alpha = 0.65f), RoundedCornerShape(22.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = title,
            fontSize = 14.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = palette.textPrimary,
        )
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
