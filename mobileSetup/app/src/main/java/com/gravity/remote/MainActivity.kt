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
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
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
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import com.gravity.remote.ui.components.ProjectManagerSheet
import com.gravity.remote.ui.components.QuickSwitcherSheet
import com.gravity.remote.data.model.ThemePreference
import com.gravity.remote.data.remote.MultiPcCoordinator
import com.gravity.remote.data.remote.SessionKey
import com.gravity.remote.service.ApprovalNotifier
import com.gravity.remote.ui.components.HistoryDrawerContent
import com.gravity.remote.ui.screens.DiffScreen
import com.gravity.remote.ui.screens.PcFleetScreen
import com.gravity.remote.ui.screens.QuotaSessionsScreen
import com.gravity.remote.ui.screens.SetupScreen
import com.gravity.remote.ui.screens.WorkspaceScreen
import com.gravity.remote.ui.theme.GravityRemoteTheme
import com.gravity.remote.ui.theme.GravityTheme
import com.gravity.remote.update.AppUpdateManager

private enum class SecondaryView(val title: String) {
    CHAT("Antigravity"),
    PCS("Máy tính & Kết nối"),
    DIFF("Git Diff & Tệp"),
    USAGE("Hạn mức & Models"),
    SETTINGS("Cài đặt"),
}

class MainActivity : ComponentActivity() {
    private val notifPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val app = application as GravityRemoteApp
        handleNotificationIntent(intent, app.coordinator)

        setContent {
            val settings by app.coordinator.settings.collectAsState()
            val sessions by app.coordinator.sessionStates.collectAsState()
            val anyRunning = sessions.values.any { it.isRunning }

            GravityRemoteTheme(themePreference = settings.themePreference) {
                val palette = GravityTheme.colors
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
                            window.statusBarColor = palette.bgCanvas.toArgb()
                            window.navigationBarColor = palette.bgCanvas.toArgb()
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

                GravityMainShell(app.coordinator, app.updateManager)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val app = application as GravityRemoteApp
        handleNotificationIntent(intent, app.coordinator)
    }

    private fun handleNotificationIntent(intent: Intent?, coordinator: MultiPcCoordinator) {
        val pcId = intent?.getStringExtra(ApprovalNotifier.EXTRA_PC_ID) ?: return
        val sessionId = intent.getStringExtra(ApprovalNotifier.EXTRA_SESSION_ID) ?: return
        coordinator.selectSession(SessionKey(pcId, sessionId))
    }
}

@Composable
private fun GravityMainShell(
    coordinator: MultiPcCoordinator,
    updateManager: AppUpdateManager,
) {
    val palette = GravityTheme.colors
    var currentView by remember { mutableStateOf(SecondaryView.CHAT) }
    var drawerOpen by remember { mutableStateOf(false) }
    var showQuickSwitcher by remember { mutableStateOf(false) }
    var projectManagerPcId by remember { mutableStateOf<String?>(null) }

    val pendingAlerts by coordinator.pendingApprovals.collectAsState()
    val activeSessionKey by coordinator.activeSessionKey.collectAsState()
    val activeConversationId by coordinator.activeConversationId.collectAsState()
    val activePcId by coordinator.activePcId.collectAsState()
    val activeProjectId by coordinator.activeProjectId.collectAsState()
    val pcStates by coordinator.pcStates.collectAsState()
    val conversations by coordinator.conversations.collectAsState()
    val settings by coordinator.settings.collectAsState()
    val toastMsg by coordinator.toastMessage.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }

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
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(palette.warnContainer)
                            .border(1.dp, palette.warnBorder, RoundedCornerShape(12.dp))
                            .clickable {
                                coordinator.selectSession(SessionKey(backgroundAlert.pcId, backgroundAlert.sessionId))
                                currentView = SecondaryView.CHAT
                            }
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "[${backgroundAlert.pcName}] ${backgroundAlert.projectName}: ${backgroundAlert.approval.title}",
                            color = palette.onWarnContainer,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f).padding(end = 8.dp),
                        )
                        Text(
                            text = "DUYỆT →",
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(99.dp))
                                .background(palette.warn)
                                .padding(horizontal = 9.dp, vertical = 4.dp),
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
                                contentDescription = "Quay lại Chat",
                                tint = palette.textPrimary,
                            )
                        }
                        Text(
                            text = currentView.title,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textPrimary,
                            modifier = Modifier.testTag("secondary_screen_title"),
                        )
                    }
                }

                when (currentView) {
                    SecondaryView.CHAT -> WorkspaceScreen(
                        coordinator = coordinator,
                        onOpenDrawer = {
                            coordinator.refreshConversations(force = false)
                            drawerOpen = true
                        },
                        onOpenDiff = { currentView = SecondaryView.DIFF },
                        onJumpToPcs = { currentView = SecondaryView.PCS },
                        onOpenQuickSwitcher = { showQuickSwitcher = true },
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
                                    rawText = "Hãy xem xét và giải thích file @$filePath giúp tôi.",
                                    selectedModel = pc.profile.preferredModelId ?: pc.defaultModel.ifBlank { null },
                                    selectedMode = com.gravity.remote.data.model.AgentMode.fromCli(pc.profile.preferredMode),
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
                    SecondaryView.SETTINGS -> SetupScreen(
                        coordinator = coordinator,
                        updateManager = updateManager,
                        onManageProjects = { pcId -> projectManagerPcId = pcId },
                        modifier = Modifier.fillMaxSize(),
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
            enter = slideInHorizontally(tween(220)) { -it },
            exit = slideOutHorizontally(tween(170)) { -it },
            modifier = Modifier.align(Alignment.CenterStart),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .semantics { paneTitle = "Navigation menu" }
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
                    themePreference = settings.themePreference,
                    dirtyFilesCount = if (activeProject?.dirty == true) 1 else 0,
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
                        coordinator.showToast("Đang đồng bộ lịch sử từ PC...")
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
                    activeProjectId = activeProject?.id,
                    onOpenProjectManager = {
                        drawerOpen = false
                        val targetPc = activePcId ?: pcStates.keys.firstOrNull()
                        if (targetPc != null) projectManagerPcId = targetPc
                        else currentView = SecondaryView.PCS
                    },
                    onOpenQuickSwitcher = {
                        drawerOpen = false
                        showQuickSwitcher = true
                    },
                )
            }
        }

        if (showQuickSwitcher) {
            QuickSwitcherSheet(
                coordinator = coordinator,
                onDismiss = { showQuickSwitcher = false },
                onOpenProjectManager = { pcId ->
                    showQuickSwitcher = false
                    val targetPc = pcId ?: activePcId ?: pcStates.keys.firstOrNull()
                    if (targetPc != null) projectManagerPcId = targetPc
                    else currentView = SecondaryView.PCS
                },
                onOpenConversation = { conv ->
                    coordinator.openConversationWithAutoProject(conv)
                    currentView = SecondaryView.CHAT
                    showQuickSwitcher = false
                },
            )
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
