package com.gravity.remote

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.DataUsage
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import com.gravity.remote.data.model.AgentMode
import com.gravity.remote.data.model.ThemePreference
import com.gravity.remote.data.remote.DeepLinkTarget
import com.gravity.remote.data.remote.MultiPcCoordinator
import com.gravity.remote.data.remote.SessionKey
import com.gravity.remote.security.BiometricLockHelper
import com.gravity.remote.service.ApprovalNotifier
import com.gravity.remote.ui.components.GravityPrimaryButton
import com.gravity.remote.ui.components.HistoryDrawerContent
import com.gravity.remote.ui.components.ProjectManagerSheet
import com.gravity.remote.ui.i18n.GravityStrings
import com.gravity.remote.ui.screens.DiffScreen
import com.gravity.remote.ui.screens.PcFleetScreen
import com.gravity.remote.ui.screens.QuotaSessionsScreen
import com.gravity.remote.ui.screens.SchedulesScreen
import com.gravity.remote.ui.screens.SetupScreen
import com.gravity.remote.ui.screens.WorkspaceScreen
import com.gravity.remote.ui.theme.GravityRemoteTheme
import com.gravity.remote.ui.theme.GravityTheme
import com.gravity.remote.update.AppUpdateManager

private enum class SecondaryView {
    CHAT,
    PCS,
    DIFF,
    USAGE,
    SCHEDULES,
    SETTINGS,
}

class MainActivity : ComponentActivity() {
    companion object {
        const val EXTRA_LAUNCH_VOICE = "extra_launch_voice"
    }

    private var unlockedSession by mutableStateOf(false)
    private var lastBackgroundAtMs: Long = 0L

    private val notifPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val app = application as GravityRemoteApp
        handleNotificationIntent(intent, app.coordinator)

        setContent {
            val settings by app.coordinator.settings.collectAsState()
            val isHydrated by app.coordinator.isHydrated.collectAsState()
            val sessions by app.coordinator.sessionStates.collectAsState()
            val anyRunning = sessions.values.any { it.isRunning }

            // Once hydrated, if biometric lock is disabled, mark current session unlocked so
            // enabling the switch inside Settings does not lock the user out immediately.
            LaunchedEffect(isHydrated, settings.biometricLockEnabled) {
                if (isHydrated && !settings.biometricLockEnabled) {
                    unlockedSession = true
                }
            }

            GravityRemoteTheme(
                themePreference = settings.themePreference,
                language = settings.language,
            ) {
                val palette = GravityTheme.colors
                val strings = GravityStrings.current
                val view = LocalView.current
                val systemDark = isSystemInDarkTheme()
                val isDark = when (settings.themePreference) {
                    ThemePreference.SYSTEM -> systemDark
                    ThemePreference.LIGHT -> false
                    ThemePreference.DARK -> true
                }

                if (!view.isInEditMode) {
                    SideEffect {
                        val window = (view.context as? android.app.Activity)?.window
                        if (window != null) {
                            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                                @Suppress("DEPRECATION")
                                window.statusBarColor = palette.bgCanvas.toArgb()
                                @Suppress("DEPRECATION")
                                window.navigationBarColor = palette.bgCanvas.toArgb()
                            }
                            val controller = WindowCompat.getInsetsController(window, view)
                            controller.isAppearanceLightStatusBars = !isDark
                            controller.isAppearanceLightNavigationBars = !isDark
                        }
                    }
                }

                LaunchedEffect(Unit) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        val granted = ContextCompat.checkSelfPermission(
                            this@MainActivity,
                            Manifest.permission.POST_NOTIFICATIONS,
                        ) == PackageManager.PERMISSION_GRANTED
                        if (!granted) {
                            runCatching {
                                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        }
                    }
                }

                LaunchedEffect(settings.keepScreenAwake, anyRunning) {
                    if (settings.keepScreenAwake && anyRunning) {
                        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    } else {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    }
                }

                val showBiometricLock = settings.biometricLockEnabled && !unlockedSession
                Box(modifier = Modifier.fillMaxSize()) {
                    GravityMainShell(app.coordinator, app.updateManager)
                    if (showBiometricLock) {
                        BiometricLockOverlay(
                            activity = this@MainActivity,
                            isVietnamese = strings.isVietnamese,
                            onUnlocked = { unlockedSession = true },
                        )
                    }
                }
            }
        }
    }

    override fun onPause() {
        super.onPause()
        lastBackgroundAtMs = System.currentTimeMillis()
    }

    override fun onResume() {
        super.onResume()
        val app = application as? GravityRemoteApp
        if (app != null) {
            if (BiometricLockHelper.shouldRelockAfterBackground(
                    lockEnabled = app.coordinator.settings.value.biometricLockEnabled,
                    lastBackgroundMs = lastBackgroundAtMs,
                    nowMs = System.currentTimeMillis(),
                )
            ) {
                unlockedSession = false
            }
            app.coordinator.onAppForegrounded()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val app = application as GravityRemoteApp
        handleNotificationIntent(intent, app.coordinator)
    }

    private fun handleNotificationIntent(intent: Intent?, coordinator: MultiPcCoordinator) {
        if (intent?.getBooleanExtra(EXTRA_LAUNCH_VOICE, false) == true) {
            intent.removeExtra(EXTRA_LAUNCH_VOICE)
            coordinator.requestVoiceLaunch()
        }
        val pcId = intent?.getStringExtra(ApprovalNotifier.EXTRA_PC_ID)?.takeIf { it.isNotBlank() } ?: return
        val providerId = intent.getStringExtra(ApprovalNotifier.EXTRA_PROVIDER_ID)?.takeIf { it.isNotBlank() }
        val sessionId = intent.getStringExtra(ApprovalNotifier.EXTRA_SESSION_ID)?.takeIf { it.isNotBlank() }
        val conversationId = intent.getStringExtra(ApprovalNotifier.EXTRA_CONVERSATION_ID)?.takeIf { it.isNotBlank() }
        val projectId = intent.getStringExtra(ApprovalNotifier.EXTRA_PROJECT_ID)?.takeIf { it.isNotBlank() }
        val nonce = intent.getStringExtra(ApprovalNotifier.EXTRA_NAV_NONCE)?.takeIf { it.isNotBlank() }
            ?: "${pcId}:${sessionId ?: conversationId ?: ""}"

        intent.removeExtra(ApprovalNotifier.EXTRA_PC_ID)
        intent.removeExtra(ApprovalNotifier.EXTRA_PROVIDER_ID)
        intent.removeExtra(ApprovalNotifier.EXTRA_SESSION_ID)
        intent.removeExtra(ApprovalNotifier.EXTRA_CONVERSATION_ID)
        intent.removeExtra(ApprovalNotifier.EXTRA_PROJECT_ID)
        intent.removeExtra(ApprovalNotifier.EXTRA_NAV_NONCE)

        coordinator.requestDeepLinkNavigation(
            DeepLinkTarget(
                pcId = pcId,
                sessionId = sessionId,
                conversationId = conversationId ?: sessionId,
                projectId = projectId,
                providerId = providerId,
                nonce = nonce,
            )
        )
    }
}

@Composable
private fun GravityMainShell(
    coordinator: MultiPcCoordinator,
    updateManager: AppUpdateManager,
) {
    val palette = GravityTheme.colors
    val strings = GravityStrings.current
    var currentView by remember { mutableStateOf(SecondaryView.CHAT) }
    var drawerOpen by remember { mutableStateOf(false) }
    var projectManagerPcId by remember { mutableStateOf<String?>(null) }

    val pendingAlerts by coordinator.pendingApprovals.collectAsState()
    val activeSessionKey by coordinator.activeSessionKey.collectAsState()
    val activeConversationId by coordinator.activeConversationId.collectAsState()
    val activePcId by coordinator.activePcId.collectAsState()
    val activeProviderId by coordinator.activeProviderId.collectAsState()
    val activeProjectId by coordinator.activeProjectId.collectAsState()
    val pcStates by coordinator.pcStates.collectAsState()
    val sessionStates by coordinator.sessionStates.collectAsState()
    val conversations by coordinator.conversations.collectAsState()
    val settings by coordinator.settings.collectAsState()
    val workspaceState by coordinator.workspaceState.collectAsState()
    val searchHits by coordinator.searchHits.collectAsState()
    val searchDurationMs by coordinator.searchDurationMs.collectAsState()
    val busyActions by coordinator.busyActions.collectAsState()
    val pendingNav by coordinator.pendingNavigationEvent.collectAsState()
    val toastMsg by coordinator.toastMessage.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(pendingNav?.nonce) {
        if (pendingNav != null) {
            drawerOpen = false
            projectManagerPcId = null
            currentView = SecondaryView.CHAT
            coordinator.consumeNavigationEvent()
        }
    }

    LaunchedEffect(toastMsg) {
        val msg = toastMsg ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        coordinator.clearToast()
    }

    val activePc = activePcId?.let { pcStates[it] }
    val activeProject = activePc?.projects?.firstOrNull { it.id == activeProjectId }
        ?: activePc?.projects?.firstOrNull()

    BackHandler(enabled = drawerOpen || currentView != SecondaryView.CHAT) {
        when {
            drawerOpen -> drawerOpen = false
            currentView != SecondaryView.CHAT -> currentView = SecondaryView.CHAT
        }
    }

    val backgroundAlert = pendingAlerts.firstOrNull { alert ->
        currentView != SecondaryView.CHAT ||
            activeSessionKey?.pcId != alert.pcId ||
            activeSessionKey?.sessionId != alert.sessionId
    }

    val currentViewTitle = when (currentView) {
        SecondaryView.CHAT -> strings.viewChat
        SecondaryView.PCS -> strings.viewPcs
        SecondaryView.DIFF -> strings.viewDiff
        SecondaryView.USAGE -> strings.viewUsage
        SecondaryView.SCHEDULES -> if (strings.isVietnamese) "Lịch & /loop" else "Schedules & /loop"
        SecondaryView.SETTINGS -> strings.viewSettings
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.bgCanvas)
            .safeDrawingPadding(),
    ) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = palette.bgCanvas,
            snackbarHost = {
                SnackbarHost(snackbarHostState) { data ->
                    Snackbar(
                        snackbarData = data,
                        containerColor = palette.snackbarBg,
                        contentColor = palette.snackbarText,
                        actionColor = palette.snackbarAction,
                        shape = RoundedCornerShape(14.dp),
                    )
                }
            },
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                if (backgroundAlert != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 6.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(palette.warnContainer)
                            .clickable {
                                coordinator.selectSession(SessionKey(backgroundAlert.pcId, backgroundAlert.sessionId))
                                currentView = SecondaryView.CHAT
                            }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "${backgroundAlert.pcName} · ${backgroundAlert.projectName}: ${backgroundAlert.approval.title.ifBlank { strings.approvalDefaultTitle }}",
                            color = palette.onWarnContainer,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(end = 10.dp),
                        )
                        Text(
                            text = strings.approveBannerAction,
                            color = palette.primaryButtonText,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(99.dp))
                                .background(palette.primaryButtonBg)
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }

                if (currentView != SecondaryView.CHAT) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(palette.bgCanvas)
                            .padding(horizontal = 6.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(onClick = { currentView = SecondaryView.CHAT }) {
                            Icon(
                                Icons.AutoMirrored.Outlined.ArrowBack,
                                contentDescription = strings.backToChat,
                                tint = palette.textPrimary,
                            )
                        }
                        Text(
                            text = currentViewTitle,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textPrimary,
                            modifier = Modifier.testTag("secondary_screen_title"),
                        )
                    }
                }

                Crossfade(
                    targetState = currentView,
                    animationSpec = tween(180),
                    label = "screen_crossfade",
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                ) { view ->
                    when (view) {
                        SecondaryView.CHAT -> WorkspaceScreen(
                            coordinator = coordinator,
                            onOpenDrawer = {
                                coordinator.refreshConversations(force = false)
                                drawerOpen = true
                            },
                            onOpenDiff = { currentView = SecondaryView.DIFF },
                            onJumpToPcs = { currentView = SecondaryView.PCS },
                            onOpenProjectManager = {
                                val targetPc = activePcId ?: pcStates.keys.firstOrNull()
                                if (targetPc != null) projectManagerPcId = targetPc
                                else currentView = SecondaryView.PCS
                            },
                            modifier = Modifier.fillMaxSize(),
                        )
                        SecondaryView.PCS -> PcFleetScreen(
                            coordinator = coordinator,
                            onOpenWorkspace = { currentView = SecondaryView.CHAT },
                            onManageProjects = { pcId -> projectManagerPcId = pcId },
                            modifier = Modifier.fillMaxSize(),
                        )
                        SecondaryView.DIFF -> DiffScreen(
                            coordinator = coordinator,
                            onAskAboutFile = { filePath ->
                                val pc = activePc
                                val proj = activeProject
                                if (pc != null && proj != null) {
                                    coordinator.sendPrompt(
                                        pcId = pc.profile.id,
                                        projectId = proj.id,
                                        rawText = strings.askAiPromptForFile(filePath),
                                        selectedModel = pc.profile.preferredModelId ?: pc.defaultModel.ifBlank { null },
                                        selectedMode = AgentMode.fromCli(pc.profile.preferredMode),
                                    )
                                    currentView = SecondaryView.CHAT
                                }
                            },
                            modifier = Modifier.fillMaxSize(),
                        )
                        SecondaryView.USAGE -> QuotaSessionsScreen(
                            coordinator = coordinator,
                            onJumpToChat = { currentView = SecondaryView.CHAT },
                            onJumpToPcs = { currentView = SecondaryView.PCS },
                            modifier = Modifier.fillMaxSize(),
                        )
                        SecondaryView.SCHEDULES -> SchedulesScreen(
                            coordinator = coordinator,
                            modifier = Modifier.fillMaxSize(),
                        )
                        SecondaryView.SETTINGS -> SetupScreen(
                            coordinator = coordinator,
                            updateManager = updateManager,
                            onManageProjects = { pcId -> projectManagerPcId = pcId },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }

                val isImeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
                val showFloatingNav = !isImeVisible &&
                    currentView in setOf(SecondaryView.PCS, SecondaryView.DIFF, SecondaryView.USAGE)
                if (showFloatingNav) {
                    FloatingPillBottomNav(
                        currentView = currentView,
                        isVietnamese = strings.isVietnamese,
                        onSelectView = { currentView = it },
                    )
                }
            }
        }

        // Left-edge swipe-to-open strip on the main Chat screen
        if (!drawerOpen && currentView == SecondaryView.CHAT) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .width(20.dp)
                    .fillMaxHeight()
                    .pointerInput(Unit) {
                        var dragTotal = 0f
                        detectHorizontalDragGestures(
                            onDragStart = { dragTotal = 0f },
                            onHorizontalDrag = { _, dragAmount ->
                                dragTotal += dragAmount
                                if (dragTotal > 32f) {
                                    coordinator.refreshConversations(force = false)
                                    drawerOpen = true
                                }
                            },
                        )
                    },
            )
        }

        AnimatedVisibility(
            visible = drawerOpen,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(150)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.45f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { drawerOpen = false },
                    ),
            )
        }

        AnimatedVisibility(
            visible = drawerOpen,
            enter = slideInHorizontally(spring(stiffness = Spring.StiffnessMediumLow)) { -it },
            exit = slideOutHorizontally(tween(180)) { -it },
            modifier = Modifier.align(Alignment.CenterStart),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .semantics { paneTitle = strings.navigationMenuPane }
                    .pointerInput(Unit) {
                        var dragTotal = 0f
                        detectHorizontalDragGestures(
                            onDragStart = { dragTotal = 0f },
                            onHorizontalDrag = { _, dragAmount ->
                                dragTotal += dragAmount
                                if (dragTotal < -48f) {
                                    drawerOpen = false
                                }
                            },
                        )
                    },
            ) {
                HistoryDrawerContent(
                    conversations = conversations,
                    activeConversationId = activeConversationId ?: activeSessionKey?.sessionId,
                    activePc = activePc,
                    pcStates = pcStates,
                    onSelectPc = { pcId -> coordinator.selectPc(pcId) },
                    activeProviderId = activeProviderId,
                    drawerScopeAllProviders = workspaceState.drawerScopeAllProviders,
                    onSelectSubAccount = { pcId, provId -> coordinator.selectSubAccount(pcId, provId) },
                    onToggleDrawerScopeAllProviders = { all -> coordinator.setDrawerScopeAllProviders(all) },
                    themePreference = settings.themePreference,
                    dirtyFilesCount = if (activeProject?.dirty == true) 1 else 0,
                    pendingApprovals = pendingAlerts,
                    drawerViewMode = workspaceState.drawerViewMode,
                    collapsedProjectIds = activePcId?.let { workspaceState.collapsedProjectIdsByPc[it] }.orEmpty(),
                    busyActions = busyActions,
                    onChangeViewMode = { mode -> coordinator.setDrawerViewMode(mode) },
                    onToggleProjectCollapsed = { projId ->
                        activePcId?.let { coordinator.toggleProjectCollapsed(it, projId) }
                    },
                    onToggleAllProjectsCollapsed = { projIds, collapse ->
                        activePcId?.let { coordinator.setAllProjectsCollapsed(it, projIds, collapse) }
                    },
                    onNewChatInProject = { projId ->
                        activePcId?.let { coordinator.selectProject(it, projId) }
                        coordinator.startNewChat()
                        currentView = SecondaryView.CHAT
                        drawerOpen = false
                    },
                    onNewChat = {
                        coordinator.startNewChat()
                        currentView = SecondaryView.CHAT
                        drawerOpen = false
                    },
                    onSelectConversation = { conv ->
                        coordinator.openConversationWithAutoProject(conv)
                        currentView = SecondaryView.CHAT
                        drawerOpen = false
                    },
                    onDeleteConversation = { conv ->
                        coordinator.deleteConversation(conv.pcId, conv.id)
                    },
                    onRefreshSync = {
                        coordinator.refreshConversations(force = true)
                        coordinator.showToast(strings.syncingHistoryToast)
                    },
                    onCycleTheme = {
                        coordinator.cycleThemePreference()
                    },
                    onOpenPcs = {
                        currentView = SecondaryView.PCS
                        drawerOpen = false
                    },
                    onOpenDiff = {
                        currentView = SecondaryView.DIFF
                        drawerOpen = false
                    },
                    onOpenUsage = {
                        currentView = SecondaryView.USAGE
                        drawerOpen = false
                    },
                    onOpenSettings = {
                        currentView = SecondaryView.SETTINGS
                        drawerOpen = false
                    },
                    onCloseDrawer = { drawerOpen = false },
                    activeProjectId = activeProject?.id,
                    onOpenProjectManager = {
                        drawerOpen = false
                        val targetPc = activePcId ?: pcStates.keys.firstOrNull()
                        if (targetPc != null) projectManagerPcId = targetPc
                        else currentView = SecondaryView.PCS
                    },
                    fullTextSearchHits = searchHits,
                    searchDurationMs = searchDurationMs,
                    onSearchQueryChanged = { q, prov -> coordinator.searchHistoryAcrossClis(activePcId, q, prov) },
                    onOpenSchedules = {
                        currentView = SecondaryView.SCHEDULES
                        drawerOpen = false
                    },
                )
            }
        }

        val pmPc = projectManagerPcId
        if (pmPc != null) {
            ProjectManagerSheet(
                coordinator = coordinator,
                initialPcId = pmPc,
                onDismiss = { projectManagerPcId = null },
                onSelectProjectAndClose = { pcId, projId ->
                    coordinator.selectProject(pcId, projId)
                    currentView = SecondaryView.CHAT
                    projectManagerPcId = null
                },
            )
        }
    }
}

@Composable
private fun FloatingPillBottomNav(
    currentView: SecondaryView,
    isVietnamese: Boolean,
    onSelectView: (SecondaryView) -> Unit,
) {
    val palette = GravityTheme.colors
    val items = listOf(
        Triple(SecondaryView.CHAT, Icons.Outlined.ChatBubbleOutline, "Chat"),
        Triple(SecondaryView.PCS, Icons.Outlined.Computer, "PC"),
        Triple(SecondaryView.DIFF, Icons.Outlined.Code, "Code"),
        Triple(SecondaryView.USAGE, Icons.Outlined.DataUsage, if (isVietnamese) "Hạn mức" else "Usage"),
    )
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(99.dp))
                .background(palette.panelSurface)
                .padding(horizontal = 6.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items.forEach { (view, icon, label) ->
                val selected = currentView == view
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(99.dp))
                        .background(if (selected) palette.panelElevated else Color.Transparent)
                        .clickable { onSelectView(view) }
                        .padding(horizontal = 13.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = label,
                        tint = if (selected) palette.textPrimary else palette.textMuted,
                        modifier = Modifier.size(17.dp),
                    )
                    if (selected) {
                        Text(
                            text = label,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textPrimary,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BiometricLockOverlay(
    activity: android.app.Activity,
    isVietnamese: Boolean,
    onUnlocked: () -> Unit,
) {
    val palette = GravityTheme.colors
    var errorMsg by remember { mutableStateOf<String?>(null) }

    fun triggerAuth() {
        errorMsg = null
        BiometricLockHelper.authenticate(
            activity = activity,
            title = if (isVietnamese) "Mở khóa Gravity Remote" else "Unlock Gravity Remote",
            subtitle = if (isVietnamese) "Xác thực sinh trắc học hoặc mã khóa thiết bị" else "Authenticate with biometrics or device credentials",
            cancelLabel = if (isVietnamese) "Hủy" else "Cancel",
            onSuccess = onUnlocked,
            onError = { msg -> if (msg.isNotBlank()) errorMsg = msg },
        )
    }

    LaunchedEffect(Unit) {
        triggerAuth()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.bgCanvas)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            )
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.Fingerprint,
                contentDescription = null,
                tint = palette.accent,
                modifier = Modifier.size(56.dp),
            )
            Text(
                text = "Gravity Remote",
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.textPrimary,
            )
            Text(
                text = if (isVietnamese) "Ứng dụng đang được khóa bảo mật" else "App is locked for security",
                fontSize = 13.5.sp,
                color = palette.textSecondary,
            )
            if (!errorMsg.isNullOrBlank()) {
                Text(
                    text = errorMsg.orEmpty(),
                    fontSize = 12.sp,
                    color = palette.danger,
                )
            }
            GravityPrimaryButton(onClick = { triggerAuth() }) {
                Text(
                    text = if (isVietnamese) "Mở khóa ngay" else "Unlock",
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}
