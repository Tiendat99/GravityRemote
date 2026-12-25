package com.gravity.remote.data.remote

import android.content.Context
import android.os.Build
import com.gravity.remote.data.local.AppPreferencesRepository
import java.io.File
import com.gravity.remote.data.model.AgentMode
import com.gravity.remote.data.model.AiProvider
import com.gravity.remote.data.model.AppLanguage
import com.gravity.remote.data.model.AppSettings
import com.gravity.remote.data.model.AsideQueryRequest
import com.gravity.remote.data.model.ChatItem
import com.gravity.remote.data.model.ConversationDto
import com.gravity.remote.data.model.ConversationRecord
import com.gravity.remote.data.model.CreateProjectRequest
import com.gravity.remote.data.model.CrossPcAlert
import com.gravity.remote.data.model.DesktopProjectDto
import com.gravity.remote.data.model.DiscoveredPc
import com.gravity.remote.data.model.DrawerViewMode
import com.gravity.remote.data.model.FileTreeEntryDto
import com.gravity.remote.data.model.ForkSessionRequest
import com.gravity.remote.data.model.GitBranchesResponse
import com.gravity.remote.data.model.HostUpdateApplyResponse
import com.gravity.remote.data.model.HostUpdateInfoResponse
import com.gravity.remote.data.model.ModelInfoDto
import com.gravity.remote.data.model.PairedDeviceDto
import com.gravity.remote.data.model.PatchProjectRequest
import com.gravity.remote.data.model.PcProfile
import com.gravity.remote.data.model.PlanStepItem
import com.gravity.remote.data.model.ProjectCapabilitiesResponse
import com.gravity.remote.data.model.ProjectDiffResponse
import com.gravity.remote.data.model.ProjectDto
import com.gravity.remote.data.model.ProjectFileResponse
import com.gravity.remote.data.model.ProjectTaskDto
import com.gravity.remote.data.model.PromptImageAttachment
import com.gravity.remote.data.model.PushSubscriptionRequest
import com.gravity.remote.data.model.PushTestResponse
import com.gravity.remote.data.model.RunTaskResponse
import com.gravity.remote.data.model.SessionSummaryDto
import com.gravity.remote.data.model.SteerRequest
import com.gravity.remote.data.model.*
import com.gravity.remote.data.model.ThemePreference
import com.gravity.remote.data.model.TransportPathMode
import com.gravity.remote.data.model.UsageResponse
import com.gravity.remote.data.model.WorktreeCarryResponse
import com.gravity.remote.data.model.WorktreeDeleteResponse
import com.gravity.remote.data.model.WorktreeFactsResponse
import com.gravity.remote.data.model.WorktreeMergeResponse
import com.gravity.remote.data.model.WorkspaceSessionState
import com.gravity.remote.data.model.WsEvent
import com.gravity.remote.data.model.WsProtocol
import com.gravity.remote.discovery.LanScanSnapshot
import com.gravity.remote.discovery.LanScanner
import com.gravity.remote.discovery.NetworkMonitor
import com.gravity.remote.discovery.NetworkTransportKind
import com.gravity.remote.discovery.NsdHelper
import com.gravity.remote.discovery.ParsedPairingQr
import com.gravity.remote.discovery.QrPayloadParser
import com.gravity.remote.discovery.TransportFailoverPolicy
import com.gravity.remote.discovery.WolSender
import com.gravity.remote.service.AgentMonitorService
import com.gravity.remote.service.ApprovalNotifier
import com.gravity.remote.service.PushWakeupManager
import com.gravity.remote.service.ZeroPayloadEnvelope
import com.gravity.remote.tunnel.NativeTunnelBridge
import com.gravity.remote.tunnel.TunnelBridgeBackend
import com.gravity.remote.ui.components.PcIdentityCatalog
import com.gravity.remote.ui.components.parseConversationEpochMs
import com.gravity.remote.ui.i18n.AppStrings
import com.gravity.remote.widget.GravityStatusWidgetProvider
import com.gravity.remote.widget.WidgetSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.URI
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class MultiPcCoordinator(
    private val appContext: Context,
    val prefs: AppPreferencesRepository,
    val apiClient: GravityApiClient = GravityApiClient(),
    private val tunnelBridge: TunnelBridgeBackend = NativeTunnelBridge.backend,
    private val failoverPolicy: TransportFailoverPolicy = TransportFailoverPolicy(),
    private val pairV2PollIntervalMs: Long = 1_200L,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val scanner = LanScanner(apiClient)
    private val nsdHelper = NsdHelper(appContext)
    private val networkMonitor = NetworkMonitor(appContext)

    private val _scanState = MutableStateFlow(
        LanScanSnapshot(false, 0, 0, emptyList(), emptyList())
    )
    val scanState: StateFlow<LanScanSnapshot> = _scanState.asStateFlow()

    private val _pcStates = MutableStateFlow<Map<String, PcRuntimeState>>(emptyMap())
    val pcStates: StateFlow<Map<String, PcRuntimeState>> = _pcStates.asStateFlow()

    private val _sessionStates = MutableStateFlow<Map<SessionKey, SessionLiveState>>(emptyMap())
    val sessionStates: StateFlow<Map<SessionKey, SessionLiveState>> = _sessionStates.asStateFlow()

    private val _conversations = MutableStateFlow<List<ConversationRecord>>(emptyList())
    val conversations: StateFlow<List<ConversationRecord>> = _conversations.asStateFlow()

    private val _projectFiles = MutableStateFlow<Map<String, List<FileTreeEntryDto>>>(emptyMap())
    val projectFiles: StateFlow<Map<String, List<FileTreeEntryDto>>> = _projectFiles.asStateFlow()

    private val _projectCapabilities = MutableStateFlow<Map<String, ProjectCapabilitiesResponse>>(emptyMap())
    val projectCapabilities: StateFlow<Map<String, ProjectCapabilitiesResponse>> = _projectCapabilities.asStateFlow()

    private val _desktopProjects = MutableStateFlow<Map<String, List<DesktopProjectDto>>>(emptyMap())
    val desktopProjects: StateFlow<Map<String, List<DesktopProjectDto>>> = _desktopProjects.asStateFlow()

    private val _pendingApprovals = MutableStateFlow<List<CrossPcAlert>>(emptyList())
    val pendingApprovals: StateFlow<List<CrossPcAlert>> = _pendingApprovals.asStateFlow()

    private val _activePcId = MutableStateFlow<String?>(null)
    val activePcId: StateFlow<String?> = _activePcId.asStateFlow()

    private val _activeProviderId = MutableStateFlow(AiProvider.ANTIGRAVITY.id)
    val activeProviderId: StateFlow<String> = _activeProviderId.asStateFlow()

    private val _smartStartupNotice = MutableStateFlow<SmartStartupNotice?>(null)
    val smartStartupNotice: StateFlow<SmartStartupNotice?> = _smartStartupNotice.asStateFlow()

    private var smartStartupResolved = false
    private var softAutoSwitchedFromPcId: String? = null
    private var softAutoSwitchedFromPcName: String? = null

    private val _activeProjectId = MutableStateFlow<String?>(null)
    val activeProjectId: StateFlow<String?> = _activeProjectId.asStateFlow()

    private val _activeSessionKey = MutableStateFlow<SessionKey?>(null)
    val activeSessionKey: StateFlow<SessionKey?> = _activeSessionKey.asStateFlow()

    /** Scoped active PC flow to prevent cross-PC recomposition storms (BUG-09 / EC-35). */
    val activePcFlow: StateFlow<PcRuntimeState?> = combine(_activePcId, _pcStates) { id, map ->
        id?.let { map[it] }
    }.distinctUntilChanged().stateIn(scope, SharingStarted.Eagerly, null)

    /** Scoped active session flow so background session deltas never recompose active chat (BUG-09 / EC-35). */
    val activeSessionFlow: StateFlow<SessionLiveState?> = combine(_activeSessionKey, _sessionStates) { key, map ->
        key?.let { map[it] }
    }.distinctUntilChanged().stateIn(scope, SharingStarted.Eagerly, null)

    private val _activeConversationId = MutableStateFlow<String?>(null)
    val activeConversationId: StateFlow<String?> = _activeConversationId.asStateFlow()

    private val _settings = MutableStateFlow(AppSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()
    private val pendingSettingsWrites = AtomicInteger(0)

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    private val _workspaceState = MutableStateFlow(WorkspaceSessionState())
    val workspaceState: StateFlow<WorkspaceSessionState> = _workspaceState.asStateFlow()
    private val workspaceStateStore = WorkspaceStateStore(prefs, scope, _workspaceState)

    private val _isHydrated = MutableStateFlow(false)
    val isHydrated: StateFlow<Boolean> = _isHydrated.asStateFlow()

    private val _busyActions = MutableStateFlow<Set<String>>(emptySet())
    val busyActions: StateFlow<Set<String>> = _busyActions.asStateFlow()

    private val _pendingNavigationEvent = MutableStateFlow<DeepLinkTarget?>(null)
    val pendingNavigationEvent: StateFlow<DeepLinkTarget?> = _pendingNavigationEvent.asStateFlow()

    private val _pendingVoiceLaunchNonce = MutableStateFlow<String?>(null)
    val pendingVoiceLaunchNonce: StateFlow<String?> = _pendingVoiceLaunchNonce.asStateFlow()

    private val _powerSaveSleeping = MutableStateFlow(false)
    val powerSaveSleeping: StateFlow<Boolean> = _powerSaveSleeping.asStateFlow()

    private val _useWorktreeForNewSession = MutableStateFlow(false)
    val useWorktreeForNewSession: StateFlow<Boolean> = _useWorktreeForNewSession.asStateFlow()

    private val _carryChangesForNewSession = MutableStateFlow(false)
    val carryChangesForNewSession: StateFlow<Boolean> = _carryChangesForNewSession.asStateFlow()

    fun setNewSessionWorktreeOptions(useWorktree: Boolean, carryChanges: Boolean) {
        _useWorktreeForNewSession.value = useWorktree || carryChanges
        _carryChangesForNewSession.value = carryChanges
    }

    fun requestVoiceLaunch(nonce: String = UUID.randomUUID().toString()) {
        _pendingVoiceLaunchNonce.value = nonce
    }

    fun consumeVoiceLaunch() {
        _pendingVoiceLaunchNonce.value = null
    }

    private val taskTerminalController = TaskTerminalController(
        apiClient = apiClient,
        scope = scope,
        genericErrorLabel = { strings().genericError },
        fallbackRestRunner = { pcId, projectId, taskId -> runProjectTask(pcId, projectId, taskId) },
    )
    val taskTerminalState: StateFlow<TaskTerminalState?> = taskTerminalController.state

    private val _smartRunContract = MutableStateFlow<SmartRunContractResponse?>(null)
    val smartRunContract: StateFlow<SmartRunContractResponse?> = _smartRunContract.asStateFlow()

    private val _smartRunRuns = MutableStateFlow<List<SmartRunStatusDto>>(emptyList())
    val smartRunRuns: StateFlow<List<SmartRunStatusDto>> = _smartRunRuns.asStateFlow()

    private val _projectTerminals = MutableStateFlow<List<TerminalSummaryDto>>(emptyList())
    val projectTerminals: StateFlow<List<TerminalSummaryDto>> = _projectTerminals.asStateFlow()

    private val _schedules = MutableStateFlow<List<ScheduledTaskDto>>(emptyList())
    val schedules: StateFlow<List<ScheduledTaskDto>> = _schedules.asStateFlow()

    private val _engineHolds = MutableStateFlow<List<EngineHoldDto>>(emptyList())
    val engineHolds: StateFlow<List<EngineHoldDto>> = _engineHolds.asStateFlow()

    private val _searchHits = MutableStateFlow<List<SearchHitDto>>(emptyList())
    val searchHits: StateFlow<List<SearchHitDto>> = _searchHits.asStateFlow()

    private val _searchDurationMs = MutableStateFlow(0L)
    val searchDurationMs: StateFlow<Long> = _searchDurationMs.asStateFlow()

    private val _providerProxyStatus = MutableStateFlow<ProviderProxyStatusDto?>(null)
    val providerProxyStatus: StateFlow<ProviderProxyStatusDto?> = _providerProxyStatus.asStateFlow()

    private var searchJob: Job? = null

    private val wsClients = ConcurrentHashMap<SessionKey, WsSessionClient>()
    private val wsJobs = ConcurrentHashMap<SessionKey, Job>()
    private val pcEventClients = ConcurrentHashMap<String, WsSessionClient>()
    private val pcEventJobs = ConcurrentHashMap<String, Job>()
    private val pcSyncVersions = ConcurrentHashMap<String, PcSyncVersions>()
    private val deltaBuffers = ConcurrentHashMap<SessionKey, DeltaBuffer>()
    private val promptMirrors = ConcurrentHashMap<SessionKey, SessionStreamStore.PromptMirror>()
    private val pendingOutgoing = ConcurrentHashMap<SessionKey, MutableList<PendingOutgoingPrompt>>()
    private val lastSessionByScope = ConcurrentHashMap<String, SessionKey>()
    private val projectContextFetchedAt = ConcurrentHashMap<String, Long>()
    private val projectContextInFlight = ConcurrentHashMap.newKeySet<String>()
    private val consumedDeepLinkNonces = ConcurrentHashMap.newKeySet<String>()

    @Volatile
    private var queuedDeepLink: DeepLinkTarget? = null
    private var restoredInitialConversation = false

    private val _networkKind = MutableStateFlow(NetworkTransportKind.WIFI_OR_LAN)
    val networkKind: StateFlow<NetworkTransportKind> = _networkKind.asStateFlow()

    private val _pairV2State = MutableStateFlow<PairV2UiState>(PairV2UiState.Idle)
    val pairV2State: StateFlow<PairV2UiState> = _pairV2State.asStateFlow()

    val isIrohNativeAvailable: Boolean
        get() = tunnelBridge.isNativeAvailable()

    val mobileIrohNodeId: String?
        get() = tunnelBridge.mobileNodeId()

    private var pairV2Job: Job? = null
    private var scanJob: Job? = null
    private var nsdJob: Job? = null
    private var networkJob: Job? = null
    private val monitorServiceRequested = AtomicBoolean(false)

    init {
        scope.launch(Dispatchers.IO) {
            runCatching { File(appContext.filesDir, "gravity_conversations").deleteRecursively() }
        }
        scope.launch {
            prefs.settingsFlow.collect { s ->
                if (pendingSettingsWrites.get() == 0) {
                    _settings.value = s
                }
                syncForegroundServiceState()
            }
        }
        // Deterministic cold-start hydration combining profiles + workspaceState + legacy activePcId (EC-01..EC-06)
        scope.launch {
            combine(
                prefs.profilesFlow,
                prefs.workspaceStateFlow,
                prefs.activePcIdFlow,
            ) { profiles, wsState, legacyActivePcId ->
                Triple(profiles, wsState, legacyActivePcId)
            }.collect { (profiles, wsState, legacyActivePcId) ->
                _workspaceState.value = wsState
                _pcStates.update { current ->
                    val next = LinkedHashMap<String, PcRuntimeState>()
                    for (p in profiles) {
                        val existing = current[p.id]
                        next[p.id] = existing?.copy(profile = p) ?: PcRuntimeState(profile = p)
                    }
                    next
                }
                for ((scopeKey, convId) in wsState.lastConversationByScope) {
                    val pcPart = scopeKey.substringBefore(':', "")
                    if (pcPart.isNotBlank() && convId.isNotBlank() && !lastSessionByScope.containsKey(scopeKey)) {
                        lastSessionByScope[scopeKey] = SessionKey(pcPart, convId)
                    }
                }

                val firstHydration = !_isHydrated.value
                val deepLinkPending = queuedDeepLink
                if (firstHydration) {
                    val savedPcId = wsState.lastActivePcId?.takeIf { id -> profiles.any { it.id == id } }
                        ?: legacyActivePcId?.takeIf { id -> profiles.any { it.id == id } }
                        ?: profiles.firstOrNull()?.id
                    val savedProviderId = AiProvider.fromId(wsState.lastActiveProviderId).id
                    _activeProviderId.value = savedProviderId

                    if (deepLinkPending == null && savedPcId != null) {
                        _activePcId.value = savedPcId
                        val savedProj = wsState.lastProjectBySubAccount["$savedPcId:$savedProviderId"]
                            ?: wsState.lastProjectByPc[savedPcId]
                            ?: profiles.firstOrNull { it.id == savedPcId }?.preferredProjectId
                        if (!savedProj.isNullOrBlank()) {
                            _activeProjectId.value = savedProj
                        }
                        val savedConvId = wsState.lastActiveConversationId
                            ?: savedProj?.let { wsState.lastConversationByScope["$savedPcId:$it"] }
                        if (!savedConvId.isNullOrBlank()) {
                            _activeConversationId.value = savedConvId
                        }
                    }
                    _isHydrated.value = true
                    if (deepLinkPending != null) {
                        queuedDeepLink = null
                        executeDeepLinkNavigation(deepLinkPending)
                    }
                } else {
                    val curActive = _activePcId.value
                    if (curActive == null || profiles.none { it.id == curActive }) {
                        val fallback = wsState.lastActivePcId?.takeIf { id -> profiles.any { it.id == id } }
                            ?: profiles.firstOrNull()?.id
                        _activePcId.value = fallback
                        if (fallback == null) {
                            _activeProjectId.value = null
                            _activeSessionKey.value = null
                            _activeConversationId.value = null
                        }
                    }
                }
            }
        }

        // Keep Android Home Screen Widget synced with live PC status, approvals, and primary quota %
        scope.launch {
            combine(_pcStates, _activePcId, _pendingApprovals, _settings) { pcs, activeId, alerts, cfg ->
                val activePc = activeId?.let { pcs[it] } ?: pcs.values.firstOrNull()
                val firstBucket = activePc?.usage?.parsed?.groups?.firstOrNull()?.buckets?.firstOrNull()
                val quotaPct = firstBucket?.let { (it.remaining_fraction * 100.0).toInt().coerceIn(0, 100) }
                val firstAlert = alerts.firstOrNull()
                val isVi = when (cfg.language) {
                    AppLanguage.VI -> true
                    AppLanguage.EN -> false
                    AppLanguage.SYSTEM -> java.util.Locale.getDefault().language.equals("vi", ignoreCase = true)
                }
                WidgetSnapshot(
                    pcName = activePc?.profile?.displayName ?: "Gravity Remote",
                    isOnline = activePc?.isOnline == true || pcs.values.any { it.isOnline },
                    pendingApprovals = alerts.size,
                    quotaPercent = quotaPct,
                    isVietnamese = isVi,
                    alertPcId = firstAlert?.pcId,
                    alertSessionId = firstAlert?.sessionId,
                )
            }.distinctUntilChanged().collect { snap ->
                GravityStatusWidgetProvider.updateSnapshot(appContext, snap)
            }
        }
    }

    private fun setBusyAction(actionKey: String, busy: Boolean) {
        _busyActions.update { cur -> if (busy) cur + actionKey else cur - actionKey }
    }

    fun isBusy(actionKey: String): Boolean = _busyActions.value.contains(actionKey)

    private fun persistCurrentWorkspaceScope(
        pcId: String? = _activePcId.value,
        projectId: String? = _activeProjectId.value,
        conversationId: String? = _activeConversationId.value,
        model: String? = null,
        mode: String? = null,
        providerId: String? = _activeProviderId.value,
        effort: String? = null,
    ) = workspaceStateStore.persistScope(pcId, projectId, conversationId, model, mode, providerId, effort)

    fun setDrawerViewMode(mode: DrawerViewMode) = workspaceStateStore.setDrawerViewMode(mode)

    fun setDrawerScopeAllProviders(all: Boolean) = workspaceStateStore.setDrawerScopeAllProviders(all)

    fun setAutoSwitchToOnlinePcOnStart(enabled: Boolean) =
        workspaceStateStore.setAutoSwitchToOnlinePcOnStart(enabled)

    fun dismissSmartStartupNotice() {
        _smartStartupNotice.value = null
    }

    fun returnToPreviousStartupPc() {
        val prevId = softAutoSwitchedFromPcId ?: _smartStartupNotice.value?.previousPcId ?: return
        softAutoSwitchedFromPcId = null
        softAutoSwitchedFromPcName = null
        _smartStartupNotice.value = null
        selectPc(prevId)
    }

    fun selectSubAccount(pcId: String, providerId: String) {
        val normProv = AiProvider.fromId(providerId).id
        softAutoSwitchedFromPcId = null
        _smartStartupNotice.value = null
        val pcChanged = _activePcId.value != pcId
        _activePcId.value = pcId
        _activeProviderId.value = normProv
        val pc = _pcStates.value[pcId]
        val savedProj = _workspaceState.value.lastProjectBySubAccount["$pcId:$normProv"]
            ?: _workspaceState.value.lastProjectByPc[pcId]
        val resolvedProj = savedProj?.takeIf { pid -> pc?.projects?.any { it.id == pid } == true }
            ?: resolveDefaultProjectIdForPc(pcId, pc)
        _activeProjectId.value = resolvedProj
        if (pcChanged) {
            restoreScopeSessionOrClear(pcId, resolvedProj)
        } else {
            val activeSess = _activeSessionKey.value?.let { _sessionStates.value[it] }
            if (activeSess != null && !activeSess.provider.equals(normProv, ignoreCase = true)) {
                _activeSessionKey.value = null
                _activeConversationId.value = null
            }
        }
        persistCurrentWorkspaceScope(pcId, resolvedProj, _activeConversationId.value, providerId = normProv)
        if (resolvedProj != null) {
            refreshProjectContext(pcId, resolvedProj, force = true)
        }
    }

    fun refreshProviders(pcId: String, refresh: Boolean = true) {
        scope.launch {
            val profile = _pcStates.value[pcId]?.profile ?: return@launch
            if (!profile.hasValidToken) return@launch
            val base = resolveReachableBaseUrl(profile)
            runCatching { apiClient.getProviders(base, profile.accessToken, refresh) }
                .onSuccess { resp ->
                    _pcStates.update { map ->
                        val cur = map[pcId] ?: return@update map
                        map + (pcId to cur.copy(
                            providers = resp.providers,
                            defaultProvider = resp.effective_default_provider?.takeIf { it.isNotBlank() }
                                ?: resp.default_provider,
                        ))
                    }
                }
        }
    }

    suspend fun handoffActiveSession(
        targetProvider: AiProvider,
        model: String? = null,
        mode: String? = null,
    ): Result<SessionKey> {
        val activeKey = _activeSessionKey.value
            ?: return Result.failure(IllegalStateException("No active session to hand off"))
        val pcId = activeKey.pcId
        val pcState = _pcStates.value[pcId]
            ?: return Result.failure(IllegalStateException(strings().errPcNotFound))
        val profile = pcState.profile
        val base = resolveReachableBaseUrl(profile)
        val busyKey = "handoff:${activeKey.sessionId}"
        setBusyAction(busyKey, true)
        return try {
            runCatching {
                val res = apiClient.handoffSession(
                    baseUrl = base,
                    token = profile.accessToken,
                    sessionId = activeKey.sessionId,
                    targetProvider = targetProvider.id,
                    model = model,
                    mode = mode,
                )
                val summary = SessionSummaryDto(
                    id = res.session_id,
                    project_id = res.project_id,
                    project_name = res.project_name.ifBlank { res.project_id },
                    model = res.model,
                    mode = res.mode,
                    status = res.status.ifBlank { "idle" },
                    title = res.title.ifBlank { "Handoff" },
                    provider = res.provider,
                )
                val newKey = SessionKey(pcId, res.session_id)
                _pcStates.update { map ->
                    val cur = map[pcId] ?: return@update map
                    map + (pcId to cur.copy(sessions = listOf(summary) + cur.sessions.filterNot { it.id == summary.id }))
                }
                _activeProviderId.value = res.provider
                _activeSessionKey.value = newKey
                _activeConversationId.value = res.session_id
                persistCurrentWorkspaceScope(
                    pcId = pcId,
                    projectId = res.project_id,
                    conversationId = res.session_id,
                    model = res.model,
                    mode = res.mode,
                    providerId = res.provider,
                )
                ensureSessionSocketConnected(pcId, summary)
                newKey
            }
        } finally {
            setBusyAction(busyKey, false)
        }
    }

    fun toggleProjectCollapsed(pcId: String, projectId: String) =
        workspaceStateStore.toggleProjectCollapsed(pcId, projectId)

    fun setAllProjectsCollapsed(pcId: String, projectIds: Set<String>, collapse: Boolean) =
        workspaceStateStore.setAllProjectsCollapsed(pcId, projectIds, collapse)

    fun saveComposerDraft(scopeKey: String, draft: String) =
        workspaceStateStore.saveComposerDraft(scopeKey, draft)

    fun getComposerDraft(scopeKey: String): String =
        workspaceStateStore.getComposerDraft(scopeKey)

    fun resolvePreferredModelForScope(pcId: String, projectId: String?): String =
        workspaceStateStore.resolvePreferredModel(
            pcId = pcId,
            projectId = projectId,
            activeSession = _activeSessionKey.value?.let { _sessionStates.value[it] },
            pcState = _pcStates.value[pcId],
            settings = _settings.value,
        )

    fun resolvePreferredModeForScope(pcId: String, projectId: String?): AgentMode =
        workspaceStateStore.resolvePreferredMode(
            pcId = pcId,
            projectId = projectId,
            activeSession = _activeSessionKey.value?.let { _sessionStates.value[it] },
            pcState = _pcStates.value[pcId],
            settings = _settings.value,
        )

    fun requestDeepLinkNavigation(target: DeepLinkTarget) {
        if (!consumedDeepLinkNonces.add(target.nonce)) {
            return
        }
        _pendingNavigationEvent.value = target
        if (!_isHydrated.value) {
            queuedDeepLink = target
            return
        }
        executeDeepLinkNavigation(target)
    }

    fun consumeNavigationEvent() {
        _pendingNavigationEvent.value = null
    }

    private fun executeDeepLinkNavigation(target: DeepLinkTarget) {
        restoredInitialConversation = true
        _activePcId.value = target.pcId
        val targetProv = target.providerId?.takeIf { it.isNotBlank() }?.let { AiProvider.fromId(it).id }
        if (targetProv != null) {
            _activeProviderId.value = targetProv
        }
        if (!target.projectId.isNullOrBlank()) {
            _activeProjectId.value = target.projectId
        }
        val targetConvId = target.sessionId ?: target.conversationId
        if (!targetConvId.isNullOrBlank()) {
            _activeConversationId.value = targetConvId
        }
        persistCurrentWorkspaceScope(
            pcId = target.pcId,
            projectId = target.projectId ?: _activeProjectId.value,
            conversationId = targetConvId,
            providerId = targetProv ?: _activeProviderId.value,
        )

        if (targetConvId.isNullOrBlank()) return
        val key = SessionKey(target.pcId, targetConvId)

        // 1. Already live in sessionStates
        if (_sessionStates.value.containsKey(key)) {
            selectSession(key)
            return
        }

        // 2. Known in conversations list -> openConversation
        val knownConv = _conversations.value.firstOrNull {
            it.pcId == target.pcId && (it.id == targetConvId || it.activeSessionId == targetConvId || it.acpSessionId == targetConvId)
        }
        if (knownConv != null) {
            openConversation(knownConv)
            return
        }

        // 3. Cold-start / dormant / not yet loaded -> hydrate directly from PC over HTTP
        scope.launch {
            val pcState = _pcStates.value[target.pcId]
            val pcName = pcState?.profile?.displayName ?: target.pcId
            val projId = target.projectId ?: _activeProjectId.value.orEmpty()
            _sessionStates.update { map ->
                if (map.containsKey(key)) map
                else map + (key to SessionLiveState(
                    key = key,
                    pcName = pcName,
                    projectId = projId,
                    projectName = pcState?.projects?.firstOrNull { it.id == projId }?.name ?: projId,
                    provider = targetProv ?: _activeProviderId.value,
                    model = pcState?.defaultModel.orEmpty(),
                    mode = pcState?.profile?.preferredMode ?: AgentMode.DEFAULT.cliValue,
                    isHistoryLoading = true,
                ))
            }
            _activeSessionKey.value = key

            // Wait briefly for PC to come online if cold-starting, or probe directly
            var livePc = _pcStates.value[target.pcId]
            if (livePc != null && !livePc.isOnline && livePc.profile.hasValidToken) {
                val base = resolveReachableBaseUrl(livePc.profile)
                val probe = runCatching { apiClient.health(base, 2500L) }.getOrNull()
                if (probe != null) {
                    _pcStates.update { map ->
                        val cur = map[target.pcId] ?: return@update map
                        map + (target.pcId to cur.copy(isOnline = true, latencyMs = probe.second, activeUrl = base, gamingMode = probe.first.gaming_mode))
                    }
                    livePc = _pcStates.value[target.pcId]
                }
            }
            if (livePc != null && livePc.isOnline && livePc.profile.hasValidToken) {
                val base = resolveReachableBaseUrl(livePc.profile)
                runCatching { apiClient.openConversation(base, livePc.profile.accessToken, targetConvId) }
                    .onSuccess { opened ->
                        val realKey = SessionKey(target.pcId, opened.session_id)
                        val openedProvider = opened.provider.ifBlank { targetProv ?: _activeProviderId.value }
                        val summary = SessionSummaryDto(
                            id = opened.session_id,
                            project_id = opened.project_id,
                            project_name = opened.project_name,
                            provider = openedProvider,
                            model = opened.model,
                            mode = opened.mode,
                            status = opened.status,
                            title = opened.title,
                            acp_session_id = opened.acp_session_id,
                            canonical_id = opened.canonical_id,
                            access_mode = opened.access_mode,
                            resume_capable = opened.resume_capable,
                            resume_error = opened.resume_error,
                            sync_revision = opened.sync_revision,
                        )
                        _activeProviderId.value = AiProvider.fromId(openedProvider).id
                        _activeProjectId.value = summary.project_id
                        _activeSessionKey.value = realKey
                        _activeConversationId.value = summary.id
                        val syncRev = hydrateOpenedConversation(
                            pcId = target.pcId,
                            profile = livePc.profile,
                            base = base,
                            opened = opened,
                            summary = summary,
                            tentativeKey = key,
                        )
                        lastSessionByScope["${target.pcId}:${summary.project_id}"] = realKey
                        persistCurrentWorkspaceScope(target.pcId, summary.project_id, summary.id, summary.model, summary.mode, providerId = summary.provider)
                        ensureSessionSocketConnected(target.pcId, summary, initialLastEventId = syncRev)
                        refreshProjectContext(target.pcId, summary.project_id)
                    }
                    .onFailure {
                        _sessionStates.update { map ->
                            val cur = map[key] ?: return@update map
                            map + (key to cur.copy(isHistoryLoading = false))
                        }
                    }
            } else {
                _sessionStates.update { map ->
                    val cur = map[key] ?: return@update map
                    map + (key to cur.copy(isHistoryLoading = false))
                }
            }
        }
    }

    /** Called on Activity.onResume to catch up immediately after Android Doze / backgrounding (EC-16). */
    fun onAppForegrounded() {
        _powerSaveSleeping.value = false
        scope.launch {
            tunnelBridge.notifyNetworkChanged()
            val pcs = _pcStates.value
            val needsProbe = pcs.values.any { !it.isOnline || it.profile.hasRemoteTunnelConfig }
            if (needsProbe) {
                probeSavedPcsFailover(_networkKind.value)
            }
            for ((pcId, pc) in pcs) {
                if (!pc.profile.hasValidToken) continue
                val evClient = pcEventClients[pcId]
                if (evClient != null && evClient.connectionState.value == WsConnectionState.ONLINE) {
                    evClient.sendPing()
                    val v = pcSyncVersions[pcId] ?: PcSyncVersions()
                    evClient.sendSyncHello(v.projectsV, v.conversationsV, v.sessionsV, v.configV)
                } else if (evClient != null && evClient.connectionState.value == WsConnectionState.RECONNECTING) {
                    evClient.reconnectNow()
                } else if (pc.isOnline) {
                    ensurePcEventsSocketConnected(pcId, resolveReachableBaseUrl(pc.profile))
                }
            }
            _activeSessionKey.value?.let { key ->
                val sessClient = wsClients[key]
                if (sessClient != null && sessClient.connectionState.value == WsConnectionState.RECONNECTING) {
                    sessClient.reconnectNow()
                }
            }
        }
    }

    fun clearToast() {
        _toastMessage.value = null
    }

    fun showToast(msg: String) {
        _toastMessage.value = msg
    }

    private fun strings(): AppStrings = AppStrings.resolve(_settings.value.language)

    private fun mutateSettings(transform: (AppSettings) -> AppSettings) {
        pendingSettingsWrites.incrementAndGet()
        _settings.update(transform)
        scope.launch {
            try {
                prefs.updateSettings(transform)
            } finally {
                pendingSettingsWrites.decrementAndGet()
            }
        }
    }

    fun setLanguage(language: AppLanguage) {
        mutateSettings { it.copy(language = language) }
    }

    fun setThemePreference(pref: ThemePreference) {
        mutateSettings { it.copy(themePreference = pref) }
    }

    fun cycleThemePreference() {
        val next = when (_settings.value.themePreference) {
            ThemePreference.SYSTEM -> ThemePreference.LIGHT
            ThemePreference.LIGHT -> ThemePreference.DARK
            ThemePreference.DARK -> ThemePreference.SYSTEM
        }
        setThemePreference(next)
    }

    fun startInitialDiscoveryIfConfigured() {
        startNsdListener()
        startNetworkMonitor()
        scope.launch {
            val s = prefs.getSettingsOnce()
            val savedProfiles = prefs.getProfilesOnce()
            if (savedProfiles.isNotEmpty()) {
                // Lightweight startup (Sprint 5): probe saved PCs + passive mDNS without /24 sweep storm
                probeSavedPcsFailover()
            } else if (s.autoScanOnStart) {
                startLanScan()
            }
        }
    }

    private fun startNetworkMonitor() {
        if (networkJob?.isActive == true) return
        networkJob = scope.launch {
            var first = true
            networkMonitor.observeTransportChanges().collect { kind ->
                _networkKind.value = kind
                if (first) {
                    first = false
                    return@collect
                }
                if (kind != NetworkTransportKind.OFFLINE) {
                    tunnelBridge.notifyNetworkChanged()
                    probeSavedPcsFailover(kind)
                } else {
                    _pcStates.update { map ->
                        map.mapValues { (_, st) ->
                            st.copy(isOnline = false, transportMode = TransportPathMode.OFFLINE)
                        }
                    }
                }
            }
        }
    }

    fun triggerFailoverProbe() {
        scope.launch {
            tunnelBridge.notifyNetworkChanged()
            probeSavedPcsFailover(_networkKind.value)
        }
    }

    private suspend fun ensureIrohBridgeStarted(customRelayUrl: String? = null): String? {
        tunnelBridge.mobileNodeId()?.let { return it }
        if (!tunnelBridge.isNativeAvailable()) return null
        val seed32 = runCatching { prefs.getOrCreateMobileIrohSeed32() }.getOrNull() ?: return null
        return withContext(Dispatchers.IO) {
            runCatching { tunnelBridge.start(seed32, customRelayUrl) }.getOrNull()
                ?: tunnelBridge.mobileNodeId()
        }
    }

    private fun probeSavedPcsFailover(currentKind: NetworkTransportKind = _networkKind.value) {
        scope.launch {
            val profiles = prefs.getProfilesOnce()
            for (p in profiles) {
                val decision = failoverPolicy.resolveForPc(
                    profile = p,
                    networkKind = currentKind,
                    probeHealth = { url, timeoutMs ->
                        runCatching { apiClient.health(url, timeoutMs) }.getOrNull()
                    },
                    openIrohProxy = { prof ->
                        val nid = prof.pcNodeId?.takeIf { it.isNotBlank() } ?: return@resolveForPc null
                        if (ensureIrohBridgeStarted(prof.customRelayUrl) == null) {
                            null
                        } else {
                            withContext(Dispatchers.IO) {
                                runCatching {
                                    tunnelBridge.openLocalProxyForPc(nid, emptyList(), prof.customRelayUrl)
                                }.getOrNull()
                            }
                        }
                    },
                    getPeerStatus = { nid -> tunnelBridge.getPeerStatus(nid) },
                )

                if (decision != null) {
                    val healthResp = decision.health
                    // Remote unauth /api/health returns redacted "status":"ok" only (EC-72);
                    // keep existing PC name/version rather than overwriting with "unknown"/"windows-pc".
                    val agyVer = healthResp.agy_version
                        .takeIf { it.isNotBlank() && it != "unknown" }
                        ?: p.lastAgyVersion
                    val mac = healthResp.mac_addresses.firstOrNull() ?: p.macAddress
                    val secStatus = if (p.hasValidToken) {
                        runCatching { apiClient.getSecurityStatus(decision.activeUrl, p.accessToken) }.getOrNull()
                    } else null
                    val updatedAllowLan = secStatus?.allow_lan ?: p.allowLan
                    val updatedRelay = secStatus?.custom_relay_url ?: p.customRelayUrl
                    val updatedFp = healthResp.pc_fingerprint?.takeIf { it.isNotBlank() } ?: p.pcFingerprint
                    val updatedProf = if (
                        (mac != null && mac != p.macAddress) ||
                        updatedAllowLan != p.allowLan ||
                        updatedRelay != p.customRelayUrl ||
                        updatedFp != p.pcFingerprint
                    ) {
                        p.copy(
                            macAddress = mac,
                            lastAgyVersion = agyVer,
                            lastSeenAtMs = System.currentTimeMillis(),
                            allowLan = updatedAllowLan,
                            customRelayUrl = updatedRelay,
                            pcFingerprint = updatedFp,
                        ).also { prefs.upsertProfile(it) }
                    } else {
                        p
                    }
                    _pcStates.update { map ->
                        val cur = map[p.id] ?: PcRuntimeState(updatedProf)
                        map + (p.id to cur.copy(
                            profile = updatedProf,
                            isOnline = true,
                            latencyMs = decision.latencyMs,
                            activeUrl = decision.activeUrl,
                            transportMode = decision.mode,
                            rttMs = decision.rttMs,
                            remotePaused = secStatus?.remote_paused ?: false,
                            agentVersion = healthResp.agent_version.ifBlank { cur.agentVersion },
                            agyVersion = agyVer,
                            gamingMode = healthResp.gaming_mode,
                            focusMode = healthResp.focus_mode,
                            blackOverlayActive = healthResp.black_overlay_active,
                            focusStartedAt = healthResp.focus_started_at,
                            powerWarnings = healthResp.power_warnings,
                            hostUpdateStatus = healthResp.host_update_status.ifBlank { cur.hostUpdateStatus },
                            providers = healthResp.providers.takeIf { it.isNotEmpty() } ?: cur.providers,
                            defaultProvider = healthResp.effective_default_provider?.takeIf { it.isNotBlank() }
                                ?: healthResp.default_provider.ifBlank { cur.defaultProvider },
                            runningSessionsCount = healthResp.running_sessions_count,
                            lastActivityAt = healthResp.last_activity_at ?: cur.lastActivityAt,
                            lastError = null,
                        ))
                    }
                    // Anti-Surprise Rule (EC-61): if preferred PC wakes up later after soft auto-switch,
                    // do NOT yank screen back; show gentle return chip instead.
                    if (SmartStartupResolver.shouldOfferLateOnlineChip(
                            softSwitchedFromPcId = softAutoSwitchedFromPcId,
                            activePcId = _activePcId.value,
                            newlyOnlinePcId = p.id,
                        )
                    ) {
                        val curPc = _activePcId.value?.let { _pcStates.value[it]?.profile }
                        _smartStartupNotice.value = SmartStartupNotice(
                            kind = "preferred_online",
                            previousPcId = p.id,
                            previousPcName = p.displayName,
                            currentPcId = curPc?.id.orEmpty(),
                            currentPcName = curPc?.displayName.orEmpty(),
                        )
                    }
                    if (updatedProf.hasValidToken) {
                        refreshPcWorkspace(p.id, autoConnectSessions = false)
                        reconnectSocketsForPc(p.id, decision.activeUrl)
                    }
                } else {
                    _pcStates.update { map ->
                        val cur = map[p.id] ?: return@update map
                        map + (p.id to cur.copy(isOnline = false, transportMode = TransportPathMode.OFFLINE))
                    }
                }
            }
        }
        // Smart Startup Grace Window (1.5s, EC-58..EC-60)
        if (!smartStartupResolved && _pcStates.value.size > 1) {
            scope.launch {
                delay(SmartStartupResolver.GRACE_WINDOW_MS)
                if (smartStartupResolved) return@launch
                smartStartupResolved = true
                val ws = _workspaceState.value
                val candidates = _pcStates.value.values.map { st ->
                    val availProvs = st.providers
                        .filter { it.enabled && it.installed }
                        .map { it.id }
                        .ifEmpty { listOf(st.defaultProvider) }
                    val hasPending = _pendingApprovals.value.any { it.pcId == st.profile.id }
                    StartupPcCandidate(
                        pcId = st.profile.id,
                        pcName = st.profile.displayName,
                        isOnline = st.isOnline,
                        hasPendingApproval = hasPending,
                        runningSessionsCount = st.runningSessionsCount,
                        lastInteractionAtMs = ws.lastInteractionAtByPc[st.profile.id] ?: st.profile.lastSeenAtMs,
                        lastServerActivityMs = parseConversationEpochMs(st.lastActivityAt.orEmpty()),
                        availableProviders = availProvs,
                        effectiveDefaultProvider = st.defaultProvider.takeIf { it.isNotBlank() },
                    )
                }
                when (
                    val decision = SmartStartupResolver.resolve(
                        preferredPcId = ws.lastActivePcId ?: _activePcId.value,
                        preferredProviderId = ws.lastActiveProviderId,
                        candidates = candidates,
                        autoSwitchEnabled = ws.autoSwitchToOnlinePcOnStart,
                        hasPendingDeepLink = queuedDeepLink != null || _pendingNavigationEvent.value != null,
                        lastInteractionBySubAccount = ws.lastInteractionAtBySubAccount,
                    )
                ) {
                    is SmartStartupDecision.SoftAutoSwitch -> {
                        // Soft switch WITHOUT overwriting preferredLastPcId in DataStore!
                        softAutoSwitchedFromPcId = decision.previousPcId
                        softAutoSwitchedFromPcName = decision.previousPcName
                        _activePcId.value = decision.targetPcId
                        _activeProviderId.value = decision.targetProviderId
                        val targetPc = _pcStates.value[decision.targetPcId]
                        val targetProj = ws.lastProjectBySubAccount["${decision.targetPcId}:${decision.targetProviderId}"]
                            ?: ws.lastProjectByPc[decision.targetPcId]
                            ?: resolveDefaultProjectIdForPc(decision.targetPcId, targetPc)
                        _activeProjectId.value = targetProj
                        restoreScopeSessionOrClear(decision.targetPcId, targetProj)
                        _smartStartupNotice.value = SmartStartupNotice(
                            kind = "auto_switched",
                            previousPcId = decision.previousPcId,
                            previousPcName = decision.previousPcName,
                            currentPcId = decision.targetPcId,
                            currentPcName = decision.targetPcName,
                        )
                    }
                    is SmartStartupDecision.KeepPreferred -> {
                        if (decision.isOnline) {
                            _activeProviderId.value = decision.providerId
                        }
                    }
                    SmartStartupDecision.DeferredToDeepLink -> Unit
                }
            }
        }
    }

    private fun reconnectSocketsForPc(pcId: String, newBaseUrl: String) {
        ensurePcEventsSocketConnected(pcId, newBaseUrl)
        val activeKey = _activeSessionKey.value?.takeIf { it.pcId == pcId } ?: return
        val existing = wsClients[activeKey]
        if (existing != null && existing.currentBaseUrl.equals(newBaseUrl, ignoreCase = true)) {
            return
        }
        val prevLastEventId = existing?.currentLastEventId() ?: 0L
        val summary = _pcStates.value[pcId]?.sessions?.firstOrNull { it.id == activeKey.sessionId } ?: return
        disconnectSessionSocket(activeKey)
        ensureSessionSocketConnected(pcId, summary, initialLastEventId = prevLastEventId)
    }

    private fun startNsdListener() {
        if (nsdJob?.isActive == true) return
        nsdJob = scope.launch(Dispatchers.IO) {
            nsdHelper.discoverServices().collect { ep ->
                runCatching {
                    val (health, latency) = apiClient.health(ep.baseUrl, 900L)
                    val profiles = prefs.getProfilesOnce()
                    val matched = profiles.firstOrNull {
                        it.hostName.equals(health.host_name, true) && it.port == ep.port
                    }
                    val discovered = DiscoveredPc(
                        key = "${health.host_name.lowercase()}:${ep.port}",
                        hostName = health.host_name,
                        baseUrl = ep.baseUrl,
                        ip = ep.host,
                        port = ep.port,
                        agyVersion = health.agy_version,
                        latencyMs = latency,
                        isTailscale = QrPayloadParser.isTailscaleIp(ep.host),
                        isOnline = true,
                        macAddress = health.mac_addresses.firstOrNull(),
                        savedProfile = matched,
                    )
                    _scanState.update { snap ->
                        val withoutOld = snap.devices.filterNot { it.key == discovered.key }
                        snap.copy(devices = listOf(discovered) + withoutOld)
                    }
                    if (matched != null) {
                        reconcileOnlineSavedPc(discovered)
                    }
                }
            }
        }
    }

    fun startLanScan() {
        scanJob?.cancel()
        scanJob = scope.launch {
            val saved = prefs.getProfilesOnce()
            val curSettings = _settings.value
            val ports = LanScanner.parsePortCsv(curSettings.extraPortsCsv)
            val timeoutMs = curSettings.scanTimeoutMs.toLong().coerceIn(200L, 2000L)
            val reconciledKeys = HashSet<String>()

            scanner.scanFlow(appContext, saved, ports, timeoutMs).collect { snap ->
                _scanState.value = snap
                for (dev in snap.devices) {
                    if (dev.isOnline && dev.savedProfile != null) {
                        val sig = "${dev.savedProfile.id}|${dev.baseUrl}|${dev.agyVersion}|${dev.macAddress.orEmpty()}"
                        if (reconciledKeys.add(sig) || !snap.isScanning) {
                            reconcileOnlineSavedPc(dev)
                        }
                    }
                }
            }
        }
    }

    private suspend fun reconcileOnlineSavedPc(dev: DiscoveredPc) {
        val profile = dev.savedProfile ?: return
        val newMac = dev.macAddress ?: profile.macAddress
        val newLanUrl = if (!dev.isTailscale) dev.baseUrl else profile.lanUrl
        val newTsUrl = if (dev.isTailscale && profile.tailscaleUrl.isNullOrBlank()) dev.baseUrl else profile.tailscaleUrl
        val changed = newLanUrl != profile.lanUrl || newTsUrl != profile.tailscaleUrl || newMac != profile.macAddress

        val updatedProfile = profile.copy(
            lanUrl = newLanUrl,
            tailscaleUrl = newTsUrl,
            macAddress = newMac,
            lastAgyVersion = dev.agyVersion,
            lastSeenAtMs = System.currentTimeMillis(),
        )
        if (changed) {
            prefs.upsertProfile(updatedProfile)
        }

        val keepRemoteTransport = failoverPolicy.isHysteresisActive(profile.id) ||
            (_pcStates.value[profile.id]?.transportMode?.isIrohTunnel == true && !profile.allowLan)
        val wasOnline = _pcStates.value[profile.id]?.isOnline == true
        _pcStates.update { map ->
            val prev = map[profile.id] ?: PcRuntimeState(updatedProfile)
            map + (profile.id to prev.copy(
                profile = updatedProfile,
                isOnline = true,
                latencyMs = if (keepRemoteTransport) prev.latencyMs else dev.latencyMs,
                activeUrl = if (keepRemoteTransport && prev.activeUrl.isNotBlank()) prev.activeUrl else dev.baseUrl,
                transportMode = if (keepRemoteTransport) prev.transportMode
                else if (dev.isTailscale) TransportPathMode.TAILSCALE
                else TransportPathMode.DIRECT_LAN,
                agyVersion = dev.agyVersion,
                lastError = null,
            ))
        }
        if (!wasOnline && updatedProfile.hasValidToken) {
            refreshPcWorkspace(profile.id, autoConnectSessions = false)
        }
    }

    suspend fun probeSinglePc(rawUrl: String): Result<DiscoveredPc> {
        val normalized = normalizeBaseUrl(rawUrl) ?: return Result.failure(IllegalArgumentException(strings().errInvalidUrl))
        return runCatching {
            val (health, latency) = apiClient.health(normalized, 1800L)
            val uri = URI(normalized)
            val host = uri.host.orEmpty()
            val port = if (uri.port in 1..65535) uri.port else health.port
            val matched = prefs.getProfilesOnce().firstOrNull {
                it.hostName.equals(health.host_name, true) && it.port == port
            }
            DiscoveredPc(
                key = "${health.host_name.lowercase()}:$port",
                hostName = health.host_name,
                baseUrl = normalized,
                ip = host,
                port = port,
                agyVersion = health.agy_version,
                latencyMs = latency,
                isTailscale = QrPayloadParser.isTailscaleIp(host),
                isOnline = true,
                macAddress = health.mac_addresses.firstOrNull(),
                savedProfile = matched,
            )
        }
    }

    fun cancelPairV2() {
        pairV2Job?.cancel()
        pairV2Job = null
        _pairV2State.value = PairV2UiState.Idle
    }

    /**
     * Executes `gravity://pair/v2` OTPT + SAS pairing flow (PLAN Sprint 17b):
     * 1. Sends signed HMAC-SHA256 proof via Embedded Iroh (`ALPN_PAIR`) or LAN HTTP fallback.
     * 2. Verifies server SAS matches locally derived `XXX-XXX` code.
     * 3. Polls `/api/pair/v2/poll/{challenge_id}` until PC confirms or rejects/expires.
     * 4. Persists `PcProfile` with `pcNodeId` + sealed tokens and activates Iroh proxy/failover.
     */
    fun beginPairV2(
        parsed: ParsedPairingQr,
        deviceName: String = "${Build.MANUFACTURER} ${Build.MODEL}".trim().ifBlank { "Android Device" },
        onPaired: ((PcProfile) -> Unit)? = null,
    ) {
        pairV2Job?.cancel()
        val pcNid = parsed.pcNodeId?.takeIf { it.isNotBlank() }
        val secret = parsed.decodeOtptSecretBytes()
        val label = parsed.pcName?.takeIf { it.isNotBlank() } ?: pcNid?.take(12) ?: "Gravity-PC"
        if (!parsed.isPairV2 || pcNid == null || secret == null) {
            _pairV2State.value = PairV2UiState.Failed(label, strings().invalidQrToast)
            return
        }
        if (parsed.isExpired()) {
            _pairV2State.value = PairV2UiState.Failed(
                label,
                if (strings().isVietnamese) "Mã QR Pair v2 đã hết hạn (quá 120 giây)." else "Pair v2 QR code expired (120s window closed).",
            )
            return
        }

        pairV2Job = scope.launch {
            _pairV2State.value = PairV2UiState.Connecting(label)
            val irohMobileNid = ensureIrohBridgeStarted(parsed.customRelayUrl)
            val useIroh = irohMobileNid != null
            val lanFallbackUrl = parsed.baseUrl.takeIf { it.isNotBlank() }

            if (!useIroh && lanFallbackUrl == null) {
                _pairV2State.value = PairV2UiState.Failed(
                    label,
                    if (strings().isVietnamese) {
                        "Bản build local chưa kèm libgravity_tunnel.so và QR không có địa chỉ LAN."
                    } else {
                        "Local build omits libgravity_tunnel.so and QR has no LAN address."
                    },
                )
                return@launch
            }

            val seedHex = runCatching {
                prefs.getOrCreateMobileIrohSeed32().joinToString("") { "%02x".format(it) }
            }.getOrDefault("fallback")
            val mobileNid = irohMobileNid ?: "android-lan-${seedHex.take(24)}"
            val proof = QrPayloadParser.computePairV2Proof(secret, pcNid, mobileNid)
            val expectedSas = QrPayloadParser.computePairV2Sas(secret, pcNid, mobileNid)

            val helloRes = runCatching {
                if (useIroh) {
                    withContext(Dispatchers.IO) {
                        tunnelBridge.pairHello(pcNid, proof, deviceName, emptyList(), parsed.customRelayUrl)
                            ?: error("Iroh pair_hello returned null")
                    }
                } else {
                    val r = apiClient.pairV2Hello(lanFallbackUrl!!, mobileNid, proof, deviceName)
                    if (!r.error.isNullOrBlank()) error(r.error)
                    com.gravity.remote.tunnel.NativePairHelloResult(r.status, r.challenge_id, r.sas)
                }
            }

            val hello = helloRes.getOrElse { err ->
                _pairV2State.value = PairV2UiState.Failed(label, err.message ?: strings().genericError)
                return@launch
            }
            if (hello.challengeId.isBlank() || !hello.sas.equals(expectedSas, ignoreCase = true)) {
                _pairV2State.value = PairV2UiState.Failed(
                    label,
                    if (strings().isVietnamese) "Mã SAS không khớp — đã hủy ghép nối." else "SAS verification mismatch — pairing aborted.",
                )
                return@launch
            }

            _pairV2State.value = PairV2UiState.WaitingPcConfirm(
                pcName = label,
                sas = expectedSas,
                challengeId = hello.challengeId,
                expiresAtUnix = parsed.expiresAtUnix ?: (System.currentTimeMillis() / 1000L + 120L),
                overIroh = useIroh,
            )

            // Poll until approved / rejected / expired
            while (!parsed.isExpired()) {
                delay(pairV2PollIntervalMs)
                val poll = runCatching {
                    if (useIroh) {
                        withContext(Dispatchers.IO) {
                            tunnelBridge.pairPoll(pcNid, hello.challengeId, emptyList(), parsed.customRelayUrl)
                        }
                    } else {
                        val r = apiClient.pairV2Poll(lanFallbackUrl!!, hello.challengeId)
                        if (!r.error.isNullOrBlank()) error(r.error)
                        com.gravity.remote.tunnel.NativePairPollResult(
                            status = r.status,
                            sas = r.sas,
                            accessToken = r.access_token,
                            refreshToken = r.refresh_token,
                            expiresAt = r.expires_at,
                            tokenId = r.token_id,
                            scopes = r.scopes,
                        )
                    }
                }.getOrElse { err ->
                    _pairV2State.value = PairV2UiState.Failed(label, err.message ?: strings().genericError)
                    return@launch
                } ?: continue

                when (poll.status.lowercase()) {
                    "rejected" -> {
                        _pairV2State.value = PairV2UiState.Failed(
                            label,
                            if (strings().isVietnamese) "Máy tính đã từ chối yêu cầu ghép nối." else "PC rejected the pairing request.",
                        )
                        return@launch
                    }
                    "approved" -> {
                        val token = poll.accessToken?.takeIf { it.isNotBlank() }
                        if (token == null) {
                            _pairV2State.value = PairV2UiState.Failed(label, "Missing access_token in Pair v2 approval")
                            return@launch
                        }
                        val profile = finalizePairV2Profile(
                            parsed = parsed,
                            pcNodeId = pcNid,
                            pcLabel = label,
                            accessToken = token,
                            refreshToken = poll.refreshToken.orEmpty(),
                            expiresAt = poll.expiresAt.orEmpty(),
                        )
                        _pairV2State.value = PairV2UiState.Approved(profile.displayName, profile.id)
                        onPaired?.invoke(profile)
                        return@launch
                    }
                }
            }

            _pairV2State.value = PairV2UiState.Failed(
                label,
                if (strings().isVietnamese) "Hết thời gian xác nhận trên PC (120s)." else "PC confirmation timed out (120s).",
            )
        }
    }

    private suspend fun finalizePairV2Profile(
        parsed: ParsedPairingQr,
        pcNodeId: String,
        pcLabel: String,
        accessToken: String,
        refreshToken: String,
        expiresAt: String,
    ): PcProfile {
        val allSaved = prefs.getProfilesOnce()
        val lanNorm = parsed.baseUrl.takeIf { it.isNotBlank() }?.let { normalizeBaseUrl(it) }.orEmpty()
        val uri = lanNorm.takeIf { it.isNotBlank() }?.let { runCatching { URI(it) }.getOrNull() }
        val port = uri?.port?.takeIf { it in 1..65535 } ?: 8765
        val existing = allSaved.firstOrNull {
            it.pcNodeId.equals(pcNodeId, ignoreCase = true) ||
                (lanNorm.isNotBlank() && it.lanUrl.equals(lanNorm, ignoreCase = true))
        }
        val id = existing?.id ?: "iroh-${pcNodeId.take(10)}-${UUID.randomUUID().toString().take(6)}"
        val iconKey = existing?.iconKey?.takeIf { it.isNotBlank() }
            ?: PcIdentityCatalog.pickNextUnusedIconKey(allSaved)
        val initialProfile = PcProfile(
            id = id,
            displayName = existing?.displayName ?: pcLabel,
            hostName = existing?.hostName ?: pcLabel,
            lanUrl = lanNorm.ifBlank { existing?.lanUrl.orEmpty() },
            tailscaleUrl = existing?.tailscaleUrl,
            port = port,
            accessToken = accessToken,
            refreshToken = refreshToken,
            tokenExpiresAt = expiresAt,
            lastAgyVersion = existing?.lastAgyVersion.orEmpty(),
            lastSeenAtMs = System.currentTimeMillis(),
            preferredProjectId = existing?.preferredProjectId,
            preferredModelId = existing?.preferredModelId,
            preferredMode = existing?.preferredMode ?: _settings.value.defaultMode,
            macAddress = existing?.macAddress,
            iconKey = iconKey,
            pcNodeId = pcNodeId,
            customRelayUrl = parsed.customRelayUrl ?: existing?.customRelayUrl,
            allowLan = lanNorm.isNotBlank() || (existing?.allowLan ?: true),
        )
        prefs.upsertProfile(initialProfile)
        prefs.setActivePcId(initialProfile.id)
        _activePcId.value = initialProfile.id
        _pcStates.update { map ->
            map + (initialProfile.id to PcRuntimeState(
                profile = initialProfile,
                isOnline = true,
                activeUrl = lanNorm.ifBlank { existing?.activeBaseUrl.orEmpty() },
                transportMode = TransportPathMode.CONNECTING,
                tokenExpired = false,
            ))
        }
        probeSavedPcsFailover(_networkKind.value)
        return initialProfile
    }

    fun updatePcMetadata(
        pcId: String,
        displayName: String,
        macAddress: String?,
        iconKey: String? = null,
    ) {
        scope.launch {
            val cur = _pcStates.value[pcId]?.profile ?: return@launch
            val updated = cur.copy(
                displayName = displayName.trim().ifBlank { cur.hostName },
                macAddress = macAddress?.trim()?.takeIf { it.isNotBlank() },
                iconKey = iconKey?.trim() ?: cur.iconKey,
            )
            prefs.upsertProfile(updated)
        }
    }

    fun forgetPc(pcId: String) {
        scope.launch {
            _pcStates.value[pcId]?.profile?.pcNodeId?.let { nid ->
                tunnelBridge.closeLocalProxy(nid)
            }
            failoverPolicy.reset(pcId)
            wsClients.keys.filter { it.pcId == pcId }.forEach { disconnectSessionSocket(it) }
            pcEventJobs.remove(pcId)?.cancel()
            pcEventClients.remove(pcId)?.close()
            _sessionStates.update { map -> map.filterKeys { it.pcId != pcId } }
            _conversations.update { list -> list.filterNot { it.pcId == pcId } }
            rebuildPendingAlerts()
            prefs.removeProfile(pcId)
        }
    }

    fun wakePc(pcId: String) {
        scope.launch {
            val s = strings()
            val profile = _pcStates.value[pcId]?.profile ?: return@launch
            val mac = profile.macAddress
            if (mac.isNullOrBlank()) {
                _toastMessage.value = s.errNoMacAddress(profile.displayName)
                return@launch
            }
            val sent = WolSender.sendWakeOnLan(mac)
            if (sent.isFailure) {
                _toastMessage.value = s.errWolFailed(sent.exceptionOrNull()?.message ?: s.genericError)
                return@launch
            }
            _toastMessage.value = s.toastWolSent(profile.displayName)
            repeat(8) {
                delay(2000L)
                val probe = runCatching { apiClient.health(resolveReachableBaseUrl(profile), 1200L) }.getOrNull()
                if (probe != null) {
                    refreshPcWorkspace(pcId, autoConnectSessions = false)
                    _toastMessage.value = "${profile.displayName} · ${s.statusOnline}"
                    return@launch
                }
            }
        }
    }

    fun selectPc(pcId: String) {
        rememberActiveScopeSession()
        _activePcId.value = pcId
        val st = _pcStates.value[pcId]
        val nextProjId = _workspaceState.value.lastProjectByPc[pcId]
            ?.takeIf { pid -> st == null || st.projects.isEmpty() || st.projects.any { it.id == pid } }
            ?: resolveDefaultProjectIdForPc(pcId, st)
        _activeProjectId.value = nextProjId
        restoreScopeSessionOrClear(pcId, nextProjId)
        persistCurrentWorkspaceScope(pcId, nextProjId, _activeConversationId.value)
        scope.launch {
            prefs.setActivePcId(pcId)
            if (st != null && st.projects.isEmpty() && st.profile.hasValidToken) {
                refreshPcWorkspace(pcId, autoConnectSessions = false)
            } else if (nextProjId != null) {
                refreshProjectContext(pcId, nextProjId)
            }
        }
    }

    fun selectProject(pcId: String, projectId: String) {
        rememberActiveScopeSession()
        _activePcId.value = pcId
        _activeProjectId.value = projectId
        restoreScopeSessionOrClear(pcId, projectId)
        persistCurrentWorkspaceScope(pcId, projectId, _activeConversationId.value)
        scope.launch {
            val prof = _pcStates.value[pcId]?.profile
            if (prof != null) {
                prefs.upsertProfile(prof.copy(preferredProjectId = projectId))
            }
            refreshProjectContext(pcId, projectId)
        }
    }

    fun startNewChat() {
        val pcId = _activePcId.value
        val projId = _activeProjectId.value
        if (pcId != null && projId != null) {
            lastSessionByScope.remove("$pcId:$projId")
        }
        _activeSessionKey.value = null
        _activeConversationId.value = null
        persistCurrentWorkspaceScope(pcId, projId, null)
    }

    fun selectSession(key: SessionKey) {
        _activePcId.value = key.pcId
        _activeSessionKey.value = key
        _activeConversationId.value = key.sessionId
        val st = _sessionStates.value[key]
        if (st != null) {
            _activeProjectId.value = st.projectId
            lastSessionByScope["${key.pcId}:${st.projectId}"] = key
            persistCurrentWorkspaceScope(key.pcId, st.projectId, key.sessionId, st.model, st.mode)
            refreshProjectContext(key.pcId, st.projectId)
        } else {
            val summary = _pcStates.value[key.pcId]?.sessions?.firstOrNull { it.id == key.sessionId }
            if (summary != null) {
                _activeProjectId.value = summary.project_id
                lastSessionByScope["${key.pcId}:${summary.project_id}"] = key
                persistCurrentWorkspaceScope(key.pcId, summary.project_id, key.sessionId, summary.model, summary.mode)
                ensureSessionSocketConnected(key.pcId, summary)
                refreshProjectContext(key.pcId, summary.project_id)
            } else {
                val knownConv = _conversations.value.firstOrNull {
                    it.pcId == key.pcId && (it.id == key.sessionId || it.activeSessionId == key.sessionId)
                }
                if (knownConv != null) {
                    openConversation(knownConv)
                } else {
                    persistCurrentWorkspaceScope(key.pcId, _activeProjectId.value, key.sessionId)
                }
            }
        }
    }

    private fun rememberActiveScopeSession() {
        val curKey = _activeSessionKey.value ?: return
        val curSess = _sessionStates.value[curKey] ?: return
        lastSessionByScope["${curKey.pcId}:${curSess.projectId}"] = curKey
    }

    private fun restoreScopeSessionOrClear(pcId: String, projectId: String?) {
        if (projectId == null) {
            _activeSessionKey.value = null
            _activeConversationId.value = null
            return
        }
        val remembered = lastSessionByScope["$pcId:$projectId"]
        if (remembered != null && _sessionStates.value.containsKey(remembered)) {
            _activeSessionKey.value = remembered
            _activeConversationId.value = remembered.sessionId
        } else {
            val curKey = _activeSessionKey.value
            val curSess = curKey?.let { _sessionStates.value[it] }
            if (curKey == null || curKey.pcId != pcId || curSess?.projectId != projectId) {
                _activeSessionKey.value = null
                _activeConversationId.value = null
            }
        }
    }

    private fun resolveDefaultProjectIdForPc(pcId: String, pc: PcRuntimeState?): String? {
        if (pc == null) return null
        val preferred = pc.profile.preferredProjectId
        return pc.projects.firstOrNull { it.id == preferred }?.id
            ?: pc.projects.firstOrNull()?.id
    }

    fun openConversation(conv: ConversationRecord) {
        val convProv = AiProvider.fromId(conv.provider).id
        _activePcId.value = conv.pcId
        _activeProviderId.value = convProv
        _activeProjectId.value = conv.projectId
        _activeConversationId.value = conv.id
        persistCurrentWorkspaceScope(conv.pcId, conv.projectId, conv.id, conv.model, conv.mode, providerId = convProv)

        val busyKey = "open_conv:${conv.id}"
        scope.launch {
            setBusyAction(busyKey, true)
            try {
                val pcState = _pcStates.value[conv.pcId]
                val tentativeSid = conv.activeSessionId ?: conv.id
                val tentativeKey = SessionKey(conv.pcId, tentativeSid)

                _sessionStates.update { map ->
                    val existing = map[tentativeKey]
                    if (existing != null) map + (tentativeKey to existing.copy(isHistoryLoading = pcState?.isOnline == true))
                    else map + (tentativeKey to SessionLiveState(
                        key = tentativeKey,
                        pcName = conv.pcName,
                        projectId = conv.projectId,
                        projectName = conv.projectName,
                        title = conv.title,
                        provider = convProv,
                        model = conv.model.ifBlank { pcState?.defaultModelByProvider?.get(convProv) ?: pcState?.defaultModel.orEmpty() },
                        mode = conv.mode,
                        isHistoryLoading = pcState?.isOnline == true,
                    ))
                }
                _activeSessionKey.value = tentativeKey

                if (pcState == null || !pcState.isOnline || !pcState.profile.hasValidToken) {
                    _sessionStates.update { map ->
                        val cur = map[tentativeKey] ?: return@update map
                        map + (tentativeKey to cur.copy(isHistoryLoading = false))
                    }
                    return@launch
                }

                val base = resolveReachableBaseUrl(pcState.profile)
                runCatching { apiClient.openConversation(base, pcState.profile.accessToken, conv.id) }
                    .onSuccess { opened ->
                        val realKey = SessionKey(conv.pcId, opened.session_id)
                        val openedProv = opened.provider.ifBlank { convProv }
                        val summary = SessionSummaryDto(
                            id = opened.session_id,
                            project_id = opened.project_id,
                            project_name = opened.project_name.ifBlank { conv.projectName },
                            provider = openedProv,
                            model = opened.model.ifBlank { conv.model },
                            mode = opened.mode.ifBlank { conv.mode },
                            status = opened.status,
                            title = opened.title.ifBlank { conv.title },
                            acp_session_id = opened.acp_session_id,
                            canonical_id = opened.canonical_id,
                            access_mode = opened.access_mode,
                            resume_capable = opened.resume_capable,
                            resume_error = opened.resume_error,
                            sync_revision = opened.sync_revision,
                        )
                        _activeProviderId.value = AiProvider.fromId(openedProv).id
                        val syncRev = hydrateOpenedConversation(
                            pcId = conv.pcId,
                            profile = pcState.profile,
                            base = base,
                            opened = opened,
                            summary = summary,
                            tentativeKey = tentativeKey,
                        )
                        _activeSessionKey.value = realKey
                        lastSessionByScope["${conv.pcId}:${summary.project_id}"] = realKey
                        persistCurrentWorkspaceScope(conv.pcId, summary.project_id, summary.id, summary.model, summary.mode, providerId = summary.provider)
                        ensureSessionSocketConnected(conv.pcId, summary, initialLastEventId = syncRev)
                        refreshProjectContext(conv.pcId, summary.project_id)
                    }
                    .onFailure { err ->
                        _sessionStates.update { map ->
                            val cur = map[tentativeKey] ?: return@update map
                            map + (tentativeKey to cur.copy(isHistoryLoading = false))
                        }
                        if (err is ApiException.Unauthorized) markTokenExpired(conv.pcId, err.message)
                        else _toastMessage.value = err.message ?: strings().errOpenConversation
                    }
            } finally {
                setBusyAction(busyKey, false)
            }
        }
    }

    fun refreshConversations(pcId: String? = null, force: Boolean = false) {
        scope.launch {
            val targets = if (pcId != null) {
                listOfNotNull(_pcStates.value[pcId])
            } else {
                _pcStates.value.values.filter { it.isOnline && it.profile.hasValidToken }
            }
            for (pc in targets) {
                val base = resolveReachableBaseUrl(pc.profile)
                if (base.isBlank() || !pc.profile.hasValidToken) continue
                val busyKey = "sync_convs:${pc.profile.id}"
                setBusyAction(busyKey, true)
                try {
                    runCatching { apiClient.getConversations(base, pc.profile.accessToken, force) }
                        .onSuccess { resp ->
                            mergeConversationsForPc(pc.profile, resp.conversations)
                            if (resp.gaming_mode != pc.gamingMode) {
                                _pcStates.update { m ->
                                    val c = m[pc.profile.id] ?: return@update m
                                    m + (pc.profile.id to c.copy(gamingMode = resp.gaming_mode))
                                }
                            }
                        }
                        .onFailure { e ->
                            if (e is ApiException.Unauthorized) markTokenExpired(pc.profile.id, e.message)
                        }
                } finally {
                    setBusyAction(busyKey, false)
                }
            }
        }
    }

    private suspend fun mergeConversationsForPc(profile: PcProfile, dtos: List<ConversationDto>) {
        val mapped = dtos.map { dto ->
            ConversationRecord(
                id = dto.id,
                pcId = profile.id,
                pcName = profile.displayName,
                acpSessionId = dto.acp_session_id,
                title = dto.title.ifBlank { dto.project_name.ifBlank { strings().defaultConvTitle } },
                projectId = dto.project_id,
                projectName = dto.project_name.ifBlank { dto.project_id },
                cwd = dto.cwd,
                model = dto.model,
                mode = dto.mode,
                provider = dto.provider.ifBlank { AiProvider.ANTIGRAVITY.id },
                status = dto.status,
                source = dto.source,
                appDataDir = dto.app_data_dir,
                updatedAt = dto.updated_at,
                inAllowedRoots = dto.in_allowed_roots,
                activeSessionId = dto.active_session_id,
            )
        }
        val merged = (_conversations.value.filterNot { it.pcId == profile.id } + mapped)
            .sortedByDescending { parseConversationEpochMs(it.updatedAt) }
        _conversations.value = merged
    }

    private suspend fun hydrateOpenedConversation(
        pcId: String,
        profile: PcProfile,
        base: String,
        opened: OpenConversationResponse,
        summary: SessionSummaryDto,
        tentativeKey: SessionKey,
    ): Long {
        val canonicalId = opened.canonical_id?.takeIf { it.isNotBlank() } ?: opened.session_id
        val page = runCatching {
            apiClient.getConversationMessages(base, profile.accessToken, canonicalId, limit = 80)
        }.getOrNull()
        val imgLabel = strings().imageAttached
        val hydratedItems = if (page != null) {
            val parsedEvents = page.events.mapNotNull { WsProtocol.parseObject(it) }
            withContext(Dispatchers.Default) {
                SessionStreamStore.buildChatItemsFromEvents(parsedEvents, imageAttachedLabel = imgLabel)
            }
        } else {
            null
        }
        val effectiveRev = maxOf(opened.sync_revision, page?.sync_revision ?: 0L)
        val realKey = SessionKey(pcId, opened.session_id)
        _sessionStates.update { map ->
            val prev = map[realKey] ?: map[tentativeKey]
            val cleaned = if (tentativeKey != realKey) map - tentativeKey else map
            cleaned + (realKey to SessionLiveState(
                key = realKey,
                pcName = profile.displayName,
                projectId = summary.project_id,
                projectName = summary.project_name.ifBlank { summary.project_id },
                title = summary.title,
                provider = summary.provider,
                model = summary.model,
                mode = summary.mode,
                isRunning = summary.status == "running",
                isHistoryLoading = false,
                chatItems = hydratedItems ?: prev?.chatItems.orEmpty(),
                planSteps = prev?.planSteps.orEmpty(),
                pendingApproval = prev?.pendingApproval,
                canonicalId = page?.canonical_id?.ifBlank { canonicalId } ?: canonicalId,
                accessMode = page?.access_mode ?: opened.access_mode,
                resumeCapable = page?.resume_capable ?: opened.resume_capable,
                resumeError = page?.resume_error ?: opened.resume_error,
                hasOlderMessages = page?.has_more ?: false,
                oldestLoadedSeq = page?.oldest_seq,
                syncRevision = effectiveRev,
            ))
        }
        return effectiveRev
    }

    fun loadOlderMessages(key: SessionKey) {
        val cur = _sessionStates.value[key] ?: return
        val beforeSeq = cur.oldestLoadedSeq ?: return
        if (!cur.hasOlderMessages || cur.isLoadingOlder || beforeSeq <= 0L) return
        val profile = _pcStates.value[key.pcId]?.profile ?: return
        if (!profile.hasValidToken) return
        val base = resolveReachableBaseUrl(profile)
        if (base.isBlank()) return

        _sessionStates.update { map ->
            val existing = map[key] ?: return@update map
            map + (key to existing.copy(isLoadingOlder = true))
        }
        scope.launch {
            runCatching {
                apiClient.getConversationMessages(
                    baseUrl = base,
                    token = profile.accessToken,
                    convId = cur.canonicalId,
                    beforeSeq = beforeSeq,
                    limit = 80,
                )
            }.onSuccess { page ->
                val imgLabel = strings().imageAttached
                val parsed = page.events.mapNotNull { WsProtocol.parseObject(it) }
                val olderItems = withContext(Dispatchers.Default) {
                    SessionStreamStore.buildChatItemsFromEvents(parsed, imageAttachedLabel = imgLabel)
                }
                _sessionStates.update { map ->
                    val latest = map[key] ?: return@update map
                    val existingIds = latest.chatItems.mapTo(HashSet()) { it.id }
                    val dedupedOlder = olderItems.filter { it.id !in existingIds }
                    map + (key to latest.copy(
                        chatItems = dedupedOlder + latest.chatItems,
                        hasOlderMessages = page.has_more,
                        oldestLoadedSeq = page.oldest_seq,
                        isLoadingOlder = false,
                    ))
                }
            }.onFailure { err ->
                _sessionStates.update { map ->
                    val latest = map[key] ?: return@update map
                    map + (key to latest.copy(isLoadingOlder = false))
                }
                if (err is ApiException.Unauthorized) markTokenExpired(key.pcId, err.message)
                else _toastMessage.value = err.message ?: strings().genericError
            }
        }
    }

    fun trustProjectFromConversation(key: SessionKey) {
        val cur = _sessionStates.value[key] ?: return
        val profile = _pcStates.value[key.pcId]?.profile ?: return
        val base = resolveReachableBaseUrl(profile)
        if (base.isBlank() || !profile.hasValidToken) return
        val busyKey = "trust_conv:${cur.canonicalId}"
        scope.launch {
            setBusyAction(busyKey, true)
            try {
                runCatching {
                    apiClient.trustProjectFromConversation(base, profile.accessToken, cur.canonicalId)
                }.onSuccess { summary ->
                    _sessionStates.update { map ->
                        val latest = map[key] ?: return@update map
                        map + (key to latest.copy(
                            projectId = summary.project_id,
                            projectName = summary.project_name.ifBlank { summary.project_id },
                            accessMode = summary.access_mode.ifBlank { "ready" },
                            resumeCapable = summary.resume_capable,
                            resumeError = summary.resume_error,
                        ))
                    }
                    _activeProjectId.value = summary.project_id
                    refreshProjects(key.pcId)
                    refreshConversations(key.pcId, force = false)
                    _toastMessage.value = if (strings().isVietnamese) {
                        "Đã tin cậy thư mục — có thể tiếp tục trò chuyện!"
                    } else {
                        "Folder trusted — ready to continue chatting!"
                    }
                }.onFailure { err ->
                    if (err is ApiException.Unauthorized) markTokenExpired(key.pcId, err.message)
                    else _toastMessage.value = err.message ?: strings().genericError
                }
            } finally {
                setBusyAction(busyKey, false)
            }
        }
    }

    fun continueConversationWithContext(key: SessionKey) {
        val cur = _sessionStates.value[key] ?: return
        val profile = _pcStates.value[key.pcId]?.profile ?: return
        val base = resolveReachableBaseUrl(profile)
        if (base.isBlank() || !profile.hasValidToken) return
        val busyKey = "continue_ctx:${cur.canonicalId}"
        scope.launch {
            setBusyAction(busyKey, true)
            try {
                runCatching {
                    apiClient.continueConversationWithContext(base, profile.accessToken, cur.canonicalId)
                }.onSuccess { summary ->
                    val newKey = SessionKey(key.pcId, summary.id)
                    val carriedNotice = ChatItem.SystemNotice(
                        id = "ctx_carried_${summary.id}",
                        text = if (strings().isVietnamese) {
                            "Đã tạo phiên nối ngữ cảnh từ hội thoại trước."
                        } else {
                            "Created context-linked continuation session from previous chat."
                        },
                        isError = false,
                    )
                    _sessionStates.update { map ->
                        map + (newKey to SessionLiveState(
                            key = newKey,
                            pcName = profile.displayName,
                            projectId = summary.project_id,
                            projectName = summary.project_name.ifBlank { summary.project_id },
                            title = summary.title,
                            provider = summary.provider.ifBlank { cur.provider },
                            model = summary.model.ifBlank { cur.model },
                            mode = summary.mode.ifBlank { cur.mode },
                            isRunning = summary.status == "running",
                            canonicalId = summary.canonical_id ?: summary.id,
                            accessMode = summary.access_mode.ifBlank { "ready" },
                            resumeCapable = true,
                            chatItems = listOf(carriedNotice),
                            syncRevision = summary.sync_revision,
                        ))
                    }
                    _activeProjectId.value = summary.project_id
                    _activeSessionKey.value = newKey
                    _activeConversationId.value = summary.id
                    lastSessionByScope["${key.pcId}:${summary.project_id}"] = newKey
                    persistCurrentWorkspaceScope(key.pcId, summary.project_id, summary.id, summary.model, summary.mode, providerId = summary.provider)
                    ensureSessionSocketConnected(key.pcId, summary, initialLastEventId = summary.sync_revision)
                    refreshConversations(key.pcId, force = false)
                }.onFailure { err ->
                    if (err is ApiException.Unauthorized) markTokenExpired(key.pcId, err.message)
                    else _toastMessage.value = err.message ?: strings().genericError
                }
            } finally {
                setBusyAction(busyKey, false)
            }
        }
    }

    fun refreshPcStatus(pcId: String) {
        scope.launch {
            val st = _pcStates.value[pcId] ?: return@launch
            val profile = st.profile
            val base = resolveReachableBaseUrl(profile)
            if (base.isBlank() || !profile.hasValidToken) {
                _toastMessage.value = strings().errNoPcSelected
                return@launch
            }
            val busyKey = "refresh_pc:$pcId"
            setBusyAction(busyKey, true)
            try {
                val probe = runCatching { apiClient.health(base, 3000L) }.getOrNull()
                if (probe != null) {
                    _pcStates.update { map ->
                        val cur = map[pcId] ?: return@update map
                        map + (pcId to cur.copy(
                            isOnline = true,
                            latencyMs = probe.second,
                            activeUrl = base,
                            gamingMode = probe.first.gaming_mode,
                            focusMode = probe.first.focus_mode,
                            blackOverlayActive = probe.first.black_overlay_active,
                            powerWarnings = probe.first.power_warnings,
                        ))
                    }
                    refreshPcWorkspace(pcId)
                } else {
                    _toastMessage.value = if (strings().isVietnamese) {
                        "PC vẫn đang ngoại tuyến — thử gửi Wake-on-LAN nếu có MAC."
                    } else {
                        "PC is still offline — try Wake-on-LAN if MAC is configured."
                    }
                }
            } finally {
                setBusyAction(busyKey, false)
            }
        }
    }

    fun refreshPcWorkspace(pcId: String, autoConnectSessions: Boolean = false) {
        scope.launch {
            val pcState = _pcStates.value[pcId] ?: return@launch
            val profile = pcState.profile
            val baseUrl = resolveReachableBaseUrl(profile)
            if (baseUrl.isBlank() || !profile.hasValidToken) return@launch

            _pcStates.update { map ->
                val cur = map[pcId] ?: return@update map
                map + (pcId to cur.copy(isLoading = true, lastError = null))
            }

            try {
                val projectsResp = apiClient.getProjects(baseUrl, profile.accessToken)
                val projects = projectsResp.projects
                val modelsResp = apiClient.getModels(baseUrl, profile.accessToken)
                val sessions = apiClient.getSessions(baseUrl, profile.accessToken).sessions
                val providersResp = runCatching { apiClient.getProviders(baseUrl, profile.accessToken, false) }.getOrNull()
                // Sprint 5: Do NOT fetch /api/usage eagerly here; Quota screen loads it lazily!
                val convsResp = runCatching { apiClient.getConversations(baseUrl, profile.accessToken, false) }.getOrNull()

                _pcStates.update { map ->
                    val cur = map[pcId] ?: return@update map
                    map + (pcId to cur.copy(
                        isOnline = true,
                        activeUrl = baseUrl,
                        gamingMode = projectsResp.gaming_mode || (convsResp?.gaming_mode == true),
                        projects = projects,
                        models = modelsResp.models,
                        defaultModel = modelsResp.default_model,
                        modelsByProvider = modelsResp.models_by_provider.ifEmpty { cur.modelsByProvider },
                        defaultModelByProvider = modelsResp.default_model_by_provider.ifEmpty { cur.defaultModelByProvider },
                        providers = providersResp?.providers?.takeIf { it.isNotEmpty() } ?: cur.providers,
                        defaultProvider = providersResp?.default_provider ?: cur.defaultProvider,
                        sessions = sessions,
                        tokenExpired = false,
                        isLoading = false,
                        lastError = null,
                    ))
                }

                ensurePcEventsSocketConnected(pcId, baseUrl)
                convsResp?.let { mergeConversationsForPc(profile, it.conversations) }

                for (sess in sessions) {
                    if (sess.pending_approval != null || (autoConnectSessions && sess.status == "running")) {
                        ensureSessionSocketConnected(pcId, sess)
                    }
                }
                if (_activePcId.value == pcId) {
                    syncDefaultProjectForPc(pcId)
                    // Silently reconnect restored conversation if active on this PC and not yet WS-connected (EC-01/EC-02)
                    val targetConvId = _activeConversationId.value
                    if (!targetConvId.isNullOrBlank()) {
                        val activeKey = SessionKey(pcId, targetConvId)
                        val alreadyConnected = wsClients[activeKey]?.connectionState?.value == WsConnectionState.ONLINE
                        if (!alreadyConnected) {
                            val matchingConv = _conversations.value.firstOrNull {
                                it.pcId == pcId && (it.id == targetConvId || it.activeSessionId == targetConvId)
                            }
                            if (matchingConv != null) {
                                openConversation(matchingConv)
                            } else {
                                val matchingSess = sessions.firstOrNull { it.id == targetConvId }
                                if (matchingSess != null) {
                                    ensureSessionSocketConnected(pcId, matchingSess)
                                } else if (convsResp != null && _sessionStates.value[activeKey]?.chatItems.isNullOrEmpty()) {
                                    // Conversation was deleted on PC while app was closed (EC-02): safe fallback
                                    _activeSessionKey.value = null
                                    _activeConversationId.value = null
                                    persistCurrentWorkspaceScope(pcId, _activeProjectId.value, null)
                                }
                            }
                        }
                    }
                }
            } catch (unauth: ApiException.Unauthorized) {
                _pcStates.update { map ->
                    val cur = map[pcId] ?: return@update map
                    map + (pcId to cur.copy(tokenExpired = true, isLoading = false, lastError = unauth.message))
                }
            } catch (e: Exception) {
                _pcStates.update { map ->
                    val cur = map[pcId] ?: return@update map
                    map + (pcId to cur.copy(isLoading = false, lastError = e.message))
                }
            }
        }
    }

    fun refreshProjectContext(pcId: String, projectId: String, force: Boolean = false) {
        val cacheKey = "$pcId:$projectId"
        val now = System.currentTimeMillis()
        val lastAt = projectContextFetchedAt[cacheKey] ?: 0L
        if (!force && (now - lastAt) < 25_000L && _projectFiles.value.containsKey(cacheKey)) {
            return
        }
        if (!projectContextInFlight.add(cacheKey)) return

        scope.launch {
            try {
                val profile = _pcStates.value[pcId]?.profile ?: return@launch
                val base = resolveReachableBaseUrl(profile)
                if (base.isBlank() || !profile.hasValidToken) return@launch
                launch {
                    runCatching { apiClient.getProjectTree(base, profile.accessToken, projectId) }
                        .onSuccess { resp ->
                            _projectFiles.update { it + (cacheKey to resp.files) }
                            projectContextFetchedAt[cacheKey] = System.currentTimeMillis()
                        }
                }
                launch {
                    val activeProv = _activeProviderId.value
                    runCatching { apiClient.getProjectCapabilities(base, profile.accessToken, projectId, activeProv) }
                        .onSuccess { caps ->
                            _projectCapabilities.update { it + (cacheKey to caps) }
                            projectContextFetchedAt[cacheKey] = System.currentTimeMillis()
                        }
                }
            } finally {
                projectContextInFlight.remove(cacheKey)
            }
        }
    }

    fun refreshProjects(pcId: String) {
        scope.launch {
            val profile = _pcStates.value[pcId]?.profile ?: return@launch
            val base = resolveReachableBaseUrl(profile)
            if (base.isBlank() || !profile.hasValidToken) return@launch
            runCatching { apiClient.getProjects(base, profile.accessToken) }
                .onSuccess { resp ->
                    _pcStates.update { map ->
                        val cur = map[pcId] ?: return@update map
                        map + (pcId to cur.copy(projects = resp.projects))
                    }
                    if (_activePcId.value == pcId) {
                        syncDefaultProjectForPc(pcId)
                    }
                }
                .onFailure { e ->
                    if (e is ApiException.Unauthorized) markTokenExpired(pcId, e.message)
                }
        }
    }

    fun refreshDesktopProjects(pcId: String) {
        scope.launch {
            val profile = _pcStates.value[pcId]?.profile ?: return@launch
            val base = resolveReachableBaseUrl(profile)
            if (base.isBlank() || !profile.hasValidToken) return@launch
            runCatching { apiClient.getDesktopProjects(base, profile.accessToken) }
                .onSuccess { resp ->
                    _desktopProjects.update { it + (pcId to resp.desktop_projects) }
                }
                .onFailure { e ->
                    if (e is ApiException.Unauthorized) markTokenExpired(pcId, e.message)
                    else _toastMessage.value = strings().errScanDesktopProjects(e.message ?: strings().genericError)
                }
        }
    }

    suspend fun addProject(
        pcId: String,
        path: String,
        name: String? = null,
        source: String = "custom",
        defaultModel: String? = null,
        defaultMode: String? = null,
        pinned: Boolean = false,
        createIfMissing: Boolean = false,
        initGit: Boolean = false,
    ): Result<ProjectDto> {
        val profile = _pcStates.value[pcId]?.profile
            ?: return Result.failure(IllegalStateException(strings().errNoPcSelected))
        val base = resolveReachableBaseUrl(profile)
        return runCatching {
            val res = apiClient.createProject(
                base,
                profile.accessToken,
                CreateProjectRequest(
                    path = path.trim(),
                    name = name?.trim()?.takeIf { it.isNotBlank() },
                    source = source,
                    default_model = defaultModel?.takeIf { it.isNotBlank() },
                    default_mode = defaultMode?.takeIf { it.isNotBlank() },
                    pinned = pinned,
                    create_if_missing = createIfMissing,
                    init_git = initGit,
                ),
            ).project
            refreshProjects(pcId)
            refreshDesktopProjects(pcId)
            refreshConversations(pcId, force = false)
            selectProject(pcId, res.id)
            res
        }.onFailure {
            if (it is ApiException.Unauthorized) markTokenExpired(pcId, it.message)
        }
    }

    suspend fun editProject(
        pcId: String,
        projectId: String,
        name: String? = null,
        path: String? = null,
        defaultModel: String? = null,
        defaultMode: String? = null,
        pinned: Boolean? = null,
    ): Result<ProjectDto> {
        val profile = _pcStates.value[pcId]?.profile
            ?: return Result.failure(IllegalStateException(strings().errNoPcSelected))
        val base = resolveReachableBaseUrl(profile)
        return runCatching {
            val res = apiClient.patchProject(
                base,
                profile.accessToken,
                projectId,
                PatchProjectRequest(
                    name = name?.trim(),
                    path = path?.trim()?.takeIf { it.isNotBlank() },
                    default_model = defaultModel,
                    default_mode = defaultMode,
                    pinned = pinned,
                ),
            ).project
            refreshProjects(pcId)
            refreshConversations(pcId, force = false)
            res
        }.onFailure {
            if (it is ApiException.Unauthorized) markTokenExpired(pcId, it.message)
        }
    }

    suspend fun deleteProject(pcId: String, projectId: String): Result<Unit> {
        val profile = _pcStates.value[pcId]?.profile
            ?: return Result.failure(IllegalStateException(strings().errNoPcSelected))
        val base = resolveReachableBaseUrl(profile)
        return runCatching {
            apiClient.deleteProject(base, profile.accessToken, projectId)
            lastSessionByScope.remove("$pcId:$projectId")
            _pcStates.update { map ->
                val cur = map[pcId] ?: return@update map
                map + (pcId to cur.copy(projects = cur.projects.filterNot { it.id == projectId }))
            }
            if (_activePcId.value == pcId && _activeProjectId.value == projectId) {
                val fallback = _pcStates.value[pcId]?.projects?.firstOrNull()?.id
                _activeProjectId.value = fallback
                restoreScopeSessionOrClear(pcId, fallback)
            }
            refreshProjects(pcId)
            refreshDesktopProjects(pcId)
            refreshConversations(pcId, force = false)
            Unit
        }.onFailure {
            if (it is ApiException.Unauthorized) markTokenExpired(pcId, it.message)
        }
    }

    fun openConversationWithAutoProject(conv: ConversationRecord) {
        openConversation(conv)
    }

    suspend fun fetchProjectFile(pcId: String, projectId: String, path: String): Result<ProjectFileResponse> {
        val profile = _pcStates.value[pcId]?.profile
            ?: return Result.failure(IllegalStateException(strings().errNoPcSelected))
        val base = resolveReachableBaseUrl(profile)
        return runCatching { apiClient.getProjectFile(base, profile.accessToken, projectId, path) }
            .onFailure { if (it is ApiException.Unauthorized) markTokenExpired(pcId, it.message) }
    }

    suspend fun fetchProjectTree(pcId: String, projectId: String): Result<ProjectTreeResponse> {
        val profile = _pcStates.value[pcId]?.profile
            ?: return Result.failure(IllegalStateException(strings().errNoPcSelected))
        val base = resolveReachableBaseUrl(profile)
        return runCatching { apiClient.getProjectTree(base, profile.accessToken, projectId) }
            .onFailure { if (it is ApiException.Unauthorized) markTokenExpired(pcId, it.message) }
    }

    suspend fun fetchProjectCapabilities(
        pcId: String,
        projectId: String,
        provider: String? = null,
    ): Result<ProjectCapabilitiesResponse> {
        val profile = _pcStates.value[pcId]?.profile
            ?: return Result.failure(IllegalStateException(strings().errNoPcSelected))
        val base = resolveReachableBaseUrl(profile)
        return runCatching { apiClient.getProjectCapabilities(base, profile.accessToken, projectId, provider) }
            .onFailure { if (it is ApiException.Unauthorized) markTokenExpired(pcId, it.message) }
    }

    suspend fun approveProjectMcp(pcId: String, projectId: String): Result<ApproveMcpResponse> {
        val profile = _pcStates.value[pcId]?.profile
            ?: return Result.failure(IllegalStateException(strings().errNoPcSelected))
        val base = resolveReachableBaseUrl(profile)
        return runCatching { apiClient.approveProjectMcp(base, profile.accessToken, projectId) }
            .onFailure { if (it is ApiException.Unauthorized) markTokenExpired(pcId, it.message) }
    }

    suspend fun listArenas(pcId: String): Result<List<ArenaRunDto>> {
        val profile = _pcStates.value[pcId]?.profile
            ?: return Result.failure(IllegalStateException(strings().errNoPcSelected))
        val base = resolveReachableBaseUrl(profile)
        return runCatching { apiClient.listArenas(base, profile.accessToken).arenas }
            .onFailure { if (it is ApiException.Unauthorized) markTokenExpired(pcId, it.message) }
    }

    suspend fun startArena(
        pcId: String,
        projectId: String,
        prompt: String,
        providers: List<String>,
        carryChanges: Boolean = false,
    ): Result<ArenaRunDto> {
        val profile = _pcStates.value[pcId]?.profile
            ?: return Result.failure(IllegalStateException(strings().errNoPcSelected))
        val base = resolveReachableBaseUrl(profile)
        return runCatching {
            apiClient.startArena(
                base,
                profile.accessToken,
                ArenaStartRequest(
                    project_id = projectId,
                    prompt = prompt,
                    providers = providers,
                    carry_changes = carryChanges,
                ),
            )
        }.onFailure { if (it is ApiException.Unauthorized) markTokenExpired(pcId, it.message) }
    }

    suspend fun refreshArena(pcId: String, arenaId: String): Result<ArenaRunDto> {
        val profile = _pcStates.value[pcId]?.profile
            ?: return Result.failure(IllegalStateException(strings().errNoPcSelected))
        val base = resolveReachableBaseUrl(profile)
        return runCatching { apiClient.getArena(base, profile.accessToken, arenaId) }
            .onFailure { if (it is ApiException.Unauthorized) markTokenExpired(pcId, it.message) }
    }

    suspend fun pickArenaWinner(
        pcId: String,
        arenaId: String,
        winner: String,
        dryRun: Boolean = false,
    ): Result<ArenaPickResponse> {
        val profile = _pcStates.value[pcId]?.profile
            ?: return Result.failure(IllegalStateException(strings().errNoPcSelected))
        val base = resolveReachableBaseUrl(profile)
        return runCatching { apiClient.pickArenaWinner(base, profile.accessToken, arenaId, winner, dryRun) }
            .onFailure { if (it is ApiException.Unauthorized) markTokenExpired(pcId, it.message) }
    }

    suspend fun deleteArena(pcId: String, arenaId: String): Result<ArenaRunDto> {
        val profile = _pcStates.value[pcId]?.profile
            ?: return Result.failure(IllegalStateException(strings().errNoPcSelected))
        val base = resolveReachableBaseUrl(profile)
        return runCatching { apiClient.deleteArena(base, profile.accessToken, arenaId) }
            .onFailure { if (it is ApiException.Unauthorized) markTokenExpired(pcId, it.message) }
    }

    fun refreshUsage(pcId: String) {
        val busyKey = "refresh_usage:$pcId"
        scope.launch {
            val profile = _pcStates.value[pcId]?.profile ?: return@launch
            val base = resolveReachableBaseUrl(profile)
            if (base.isBlank() || !profile.hasValidToken) return@launch
            setBusyAction(busyKey, true)
            try {
                runCatching { apiClient.getUsage(base, profile.accessToken) }
                    .onSuccess { u ->
                        _pcStates.update { map ->
                            val cur = map[pcId] ?: return@update map
                            map + (pcId to cur.copy(usage = u))
                        }
                    }
                    .onFailure { e ->
                        if (e is ApiException.Unauthorized) markTokenExpired(pcId, e.message)
                        else _toastMessage.value = strings().errFetchUsage(e.message ?: strings().genericError)
                    }
                runCatching { apiClient.getStatsInsights(base, profile.accessToken) }
                    .onSuccess { ins ->
                        _pcStates.update { map ->
                            val cur = map[pcId] ?: return@update map
                            map + (pcId to cur.copy(costInsights = ins))
                        }
                    }
            } finally {
                setBusyAction(busyKey, false)
            }
        }
    }

    fun triageStopSession(pcId: String, sessionId: String) {
        val busyKey = "triage_stop:$sessionId"
        scope.launch {
            val profile = _pcStates.value[pcId]?.profile ?: return@launch
            val base = resolveReachableBaseUrl(profile)
            if (base.isBlank() || !profile.hasValidToken) return@launch
            setBusyAction(busyKey, true)
            try {
                runCatching { apiClient.triageStopSession(base, profile.accessToken, sessionId) }
                    .onSuccess {
                        _toastMessage.value = if (strings().isVietnamese) {
                            "Đã dừng phiên $sessionId để tiết kiệm quota"
                        } else {
                            "Stopped session $sessionId for quota triage"
                        }
                        refreshConversations(pcId, force = false)
                    }
                    .onFailure { e ->
                        _toastMessage.value = e.message ?: strings().genericError
                    }
            } finally {
                setBusyAction(busyKey, false)
            }
        }
    }

    fun refreshModels(pcId: String) {
        val busyKey = "refresh_models:$pcId"
        scope.launch {
            val profile = _pcStates.value[pcId]?.profile ?: return@launch
            val base = resolveReachableBaseUrl(profile)
            if (base.isBlank() || !profile.hasValidToken) return@launch
            setBusyAction(busyKey, true)
            try {
                runCatching { apiClient.getModels(base, profile.accessToken) }
                    .onSuccess { resp ->
                        _pcStates.update { map ->
                            val cur = map[pcId] ?: return@update map
                            map + (pcId to cur.copy(models = resp.models, defaultModel = resp.default_model))
                        }
                    }
                    .onFailure { e ->
                        if (e is ApiException.Unauthorized) markTokenExpired(pcId, e.message)
                        else _toastMessage.value = strings().errFetchModels(e.message ?: strings().genericError)
                    }
            } finally {
                setBusyAction(busyKey, false)
            }
        }
    }

    fun refreshDevices(pcId: String) {
        scope.launch {
            val profile = _pcStates.value[pcId]?.profile ?: return@launch
            val base = resolveReachableBaseUrl(profile)
            if (base.isBlank() || !profile.hasValidToken) return@launch
            runCatching { apiClient.getDevices(base, profile.accessToken) }
                .onSuccess { resp ->
                    _pcStates.update { map ->
                        val cur = map[pcId] ?: return@update map
                        map + (pcId to cur.copy(devices = resp.devices))
                    }
                }
        }
    }

    fun revokeDevice(pcId: String, tokenId: String) {
        scope.launch {
            val profile = _pcStates.value[pcId]?.profile ?: return@launch
            val base = resolveReachableBaseUrl(profile)
            runCatching { apiClient.revokeDevice(base, profile.accessToken, tokenId) }
                .onSuccess {
                    refreshDevices(pcId)
                    _toastMessage.value = strings().toastDeviceRevoked
                }
                .onFailure { _toastMessage.value = it.message }
        }
    }

    suspend fun fetchDiff(pcId: String, projectId: String, file: String? = null): Result<ProjectDiffResponse> {
        val profile = _pcStates.value[pcId]?.profile
            ?: return Result.failure(IllegalStateException(strings().errNoPcSelected))
        val base = resolveReachableBaseUrl(profile)
        return runCatching { apiClient.getProjectDiff(base, profile.accessToken, projectId, file) }
            .onFailure { if (it is ApiException.Unauthorized) markTokenExpired(pcId, it.message) }
    }

    suspend fun fetchSessionDiff(pcId: String, sessionId: String, file: String? = null): Result<ProjectDiffResponse> {
        val profile = _pcStates.value[pcId]?.profile
            ?: return Result.failure(IllegalStateException(strings().errNoPcSelected))
        val base = resolveReachableBaseUrl(profile)
        return runCatching { apiClient.getSessionDiff(base, profile.accessToken, sessionId, file) }
            .onFailure { if (it is ApiException.Unauthorized) markTokenExpired(pcId, it.message) }
    }

    suspend fun fetchWorktreeFacts(pcId: String, sessionId: String): Result<WorktreeFactsResponse> {
        val profile = _pcStates.value[pcId]?.profile
            ?: return Result.failure(IllegalStateException(strings().errNoPcSelected))
        val base = resolveReachableBaseUrl(profile)
        return runCatching { apiClient.getWorktreeFacts(base, profile.accessToken, sessionId) }
            .onFailure { if (it is ApiException.Unauthorized) markTokenExpired(pcId, it.message) }
    }

    suspend fun mergeWorktree(
        pcId: String,
        sessionId: String,
        dryRun: Boolean = true,
        confirm: Boolean = false,
    ): Result<WorktreeMergeResponse> {
        val profile = _pcStates.value[pcId]?.profile
            ?: return Result.failure(IllegalStateException(strings().errNoPcSelected))
        val base = resolveReachableBaseUrl(profile)
        return runCatching {
            apiClient.mergeWorktree(base, profile.accessToken, sessionId, dryRun, confirm)
        }.onSuccess { res ->
            if (res.merged) {
                refreshPcWorkspace(pcId, autoConnectSessions = false)
            }
        }.onFailure { if (it is ApiException.Unauthorized) markTokenExpired(pcId, it.message) }
    }

    suspend fun deleteWorktree(pcId: String, sessionId: String): Result<WorktreeDeleteResponse> {
        val profile = _pcStates.value[pcId]?.profile
            ?: return Result.failure(IllegalStateException(strings().errNoPcSelected))
        val base = resolveReachableBaseUrl(profile)
        return runCatching {
            apiClient.deleteWorktree(base, profile.accessToken, sessionId)
        }.onSuccess { res ->
            val key = SessionKey(pcId, sessionId)
            if (res.removed || res.handed_over_to != null) {
                _sessionStates.update { map ->
                    val cur = map[key] ?: return@update map
                    map + (key to cur.copy(worktreePath = null, worktreeBranch = null, worktreeOwnerSessionId = null))
                }
                _pcStates.update { map ->
                    val cur = map[pcId] ?: return@update map
                    map + (pcId to cur.copy(sessions = cur.sessions.map { s ->
                        if (s.id == sessionId) s.copy(worktree_path = null, worktree_branch = null, worktree_owner_session_id = null)
                        else s
                    }))
                }
            }
        }.onFailure { if (it is ApiException.Unauthorized) markTokenExpired(pcId, it.message) }
    }

    suspend fun carryActiveSessionToWorktree(): Result<WorktreeCarryResponse> {
        val key = _activeSessionKey.value
            ?: return Result.failure(IllegalStateException(strings().errCreateSession("no active session")))
        val profile = _pcStates.value[key.pcId]?.profile
            ?: return Result.failure(IllegalStateException(strings().errPcNotFound))
        val base = resolveReachableBaseUrl(profile)
        val busyKey = "carry_wt:${key.sessionId}"
        setBusyAction(busyKey, true)
        return try {
            runCatching {
                apiClient.carrySessionToWorktree(base, profile.accessToken, key.sessionId)
            }.onSuccess { created ->
                val pcState = _pcStates.value[key.pcId]
                val projName = pcState?.projects?.firstOrNull { it.id == created.project_id }?.name ?: created.project_id
                val summary = SessionSummaryDto(
                    id = created.session_id,
                    project_id = created.project_id,
                    project_name = projName,
                    model = created.model,
                    mode = created.mode,
                    status = created.status.ifBlank { "idle" },
                    title = created.title.ifBlank { strings().defaultConvTitle },
                    cwd = created.cwd,
                    provider = created.provider,
                    worktree_path = created.worktree_path,
                    worktree_branch = created.worktree_branch,
                    worktree_owner_session_id = created.worktree_owner_session_id,
                )
                val newKey = SessionKey(key.pcId, created.session_id)
                _pcStates.update { map ->
                    val cur = map[key.pcId] ?: return@update map
                    map + (key.pcId to cur.copy(sessions = listOf(summary) + cur.sessions.filterNot { it.id == summary.id }))
                }
                _activeSessionKey.value = newKey
                _activeConversationId.value = created.session_id
                lastSessionByScope["${key.pcId}:${created.project_id}"] = newKey
                ensureSessionSocketConnected(key.pcId, summary)
            }.onFailure {
                if (it is ApiException.Unauthorized) markTokenExpired(key.pcId, it.message)
            }
        } finally {
            setBusyAction(busyKey, false)
        }
    }

    suspend fun gitStage(pcId: String, projectId: String, paths: List<String> = emptyList()): Result<String> {
        val profile = _pcStates.value[pcId]?.profile ?: return Result.failure(IllegalStateException(strings().errNoPcSelected))
        val base = resolveReachableBaseUrl(profile)
        return runCatching { apiClient.gitStage(base, profile.accessToken, projectId, paths).message }
    }

    suspend fun gitCommit(pcId: String, projectId: String, message: String): Result<String> {
        val profile = _pcStates.value[pcId]?.profile ?: return Result.failure(IllegalStateException(strings().errNoPcSelected))
        val base = resolveReachableBaseUrl(profile)
        return runCatching { apiClient.gitCommit(base, profile.accessToken, projectId, message).message }
    }

    suspend fun gitPull(pcId: String, projectId: String): Result<String> {
        val profile = _pcStates.value[pcId]?.profile ?: return Result.failure(IllegalStateException(strings().errNoPcSelected))
        val base = resolveReachableBaseUrl(profile)
        return runCatching { apiClient.gitPull(base, profile.accessToken, projectId).message }
    }

    suspend fun gitPush(pcId: String, projectId: String): Result<String> {
        val profile = _pcStates.value[pcId]?.profile ?: return Result.failure(IllegalStateException(strings().errNoPcSelected))
        val base = resolveReachableBaseUrl(profile)
        return runCatching { apiClient.gitPush(base, profile.accessToken, projectId).message }
    }

    suspend fun fetchGitBranches(pcId: String, projectId: String): Result<GitBranchesResponse> {
        val profile = _pcStates.value[pcId]?.profile ?: return Result.failure(IllegalStateException(strings().errNoPcSelected))
        val base = resolveReachableBaseUrl(profile)
        return runCatching { apiClient.getGitBranches(base, profile.accessToken, projectId) }
    }

    suspend fun gitCheckout(pcId: String, projectId: String, branch: String): Result<String> {
        val profile = _pcStates.value[pcId]?.profile ?: return Result.failure(IllegalStateException(strings().errNoPcSelected))
        val base = resolveReachableBaseUrl(profile)
        return runCatching { apiClient.gitCheckout(base, profile.accessToken, projectId, branch).output }
    }

    suspend fun suggestCommitMessage(pcId: String, projectId: String): Result<String> {
        val profile = _pcStates.value[pcId]?.profile ?: return Result.failure(IllegalStateException(strings().errNoPcSelected))
        val base = resolveReachableBaseUrl(profile)
        return runCatching { apiClient.gitSuggestCommit(base, profile.accessToken, projectId).message }
    }

    suspend fun fetchProjectTasks(pcId: String, projectId: String): Result<List<ProjectTaskDto>> {
        val profile = _pcStates.value[pcId]?.profile ?: return Result.failure(IllegalStateException(strings().errNoPcSelected))
        val base = resolveReachableBaseUrl(profile)
        return runCatching { apiClient.getProjectTasks(base, profile.accessToken, projectId).tasks }
    }

    suspend fun runProjectTask(pcId: String, projectId: String, taskId: String): Result<RunTaskResponse> {
        val profile = _pcStates.value[pcId]?.profile ?: return Result.failure(IllegalStateException(strings().errNoPcSelected))
        val base = resolveReachableBaseUrl(profile)
        return runCatching { apiClient.runProjectTask(base, profile.accessToken, projectId, taskId) }
    }

    suspend fun fetchTimeline(pcId: String, projectId: String, sessionId: String? = null): Result<List<com.gravity.remote.data.model.TimelineIndexEntryDto>> {
        val profile = _pcStates.value[pcId]?.profile ?: return Result.failure(IllegalStateException(strings().errNoPcSelected))
        val base = resolveReachableBaseUrl(profile)
        return runCatching { apiClient.getProjectTimeline(base, profile.accessToken, projectId, sessionId).entries }
    }

    suspend fun fetchTimelineEntry(pcId: String, projectId: String, entryId: String): Result<com.gravity.remote.data.model.TimelineEntryDetailDto> {
        val profile = _pcStates.value[pcId]?.profile ?: return Result.failure(IllegalStateException(strings().errNoPcSelected))
        val base = resolveReachableBaseUrl(profile)
        return runCatching { apiClient.getProjectTimelineEntry(base, profile.accessToken, projectId, entryId).entry }
    }

    suspend fun previewSessionRewind(
        pcId: String,
        sessionId: String,
        projectId: String,
        entryId: String,
        tier: Int,
    ): Result<com.gravity.remote.data.model.RewindPreviewDto> {
        val profile = _pcStates.value[pcId]?.profile ?: return Result.failure(IllegalStateException(strings().errNoPcSelected))
        val base = resolveReachableBaseUrl(profile)
        return runCatching {
            apiClient.previewSessionRewind(
                base,
                profile.accessToken,
                sessionId,
                com.gravity.remote.data.model.RewindPreviewRequest(entry_id = entryId, tier = tier, project_id = projectId),
            )
        }
    }

    suspend fun executeSessionRewind(
        pcId: String,
        sessionId: String,
        projectId: String,
        entryId: String,
        tier: Int,
        forceOverwrite: Boolean,
    ): Result<com.gravity.remote.data.model.RewindExecuteResponse> {
        val profile = _pcStates.value[pcId]?.profile ?: return Result.failure(IllegalStateException(strings().errNoPcSelected))
        val base = resolveReachableBaseUrl(profile)
        return runCatching {
            apiClient.executeSessionRewind(
                base,
                profile.accessToken,
                sessionId,
                com.gravity.remote.data.model.RewindPreviewRequest(
                    entry_id = entryId,
                    tier = tier,
                    force_overwrite = forceOverwrite,
                    project_id = projectId,
                ),
            )
        }
    }

    suspend fun fetchGitHunks(pcId: String, projectId: String): Result<List<com.gravity.remote.data.model.DiffHunkDto>> {
        val profile = _pcStates.value[pcId]?.profile ?: return Result.failure(IllegalStateException(strings().errNoPcSelected))
        val base = resolveReachableBaseUrl(profile)
        return runCatching { apiClient.getGitHunks(base, profile.accessToken, projectId).hunks }
    }

    suspend fun partialHunkCommit(
        pcId: String,
        projectId: String,
        hunkIds: List<String>,
        message: String,
        ignoreWarnings: Boolean = false,
    ): Result<com.gravity.remote.data.model.PartialCommitResponse> {
        val profile = _pcStates.value[pcId]?.profile ?: return Result.failure(IllegalStateException(strings().errNoPcSelected))
        val base = resolveReachableBaseUrl(profile)
        return runCatching {
            apiClient.partialHunkCommit(
                base,
                profile.accessToken,
                projectId,
                com.gravity.remote.data.model.PartialCommitRequest(hunkIds, message, ignoreWarnings),
            )
        }
    }

    suspend fun recoverGitPush(pcId: String, projectId: String, action: String): Result<com.gravity.remote.data.model.PushRecoverResponse> {
        val profile = _pcStates.value[pcId]?.profile ?: return Result.failure(IllegalStateException(strings().errNoPcSelected))
        val base = resolveReachableBaseUrl(profile)
        return runCatching {
            apiClient.recoverGitPush(base, profile.accessToken, projectId, com.gravity.remote.data.model.PushRecoverRequest(action))
        }
    }

    suspend fun startProjectReview(pcId: String, projectId: String, sessionId: String? = null): Result<com.gravity.remote.data.model.CodeReviewSnapshotDto> {
        val profile = _pcStates.value[pcId]?.profile ?: return Result.failure(IllegalStateException(strings().errNoPcSelected))
        val base = resolveReachableBaseUrl(profile)
        return runCatching { apiClient.startProjectReview(base, profile.accessToken, projectId, sessionId).review }
    }

    fun startProjectTaskStream(pcId: String, projectId: String, task: ProjectTaskDto) {
        val profile = _pcStates.value[pcId]?.profile ?: run {
            _toastMessage.value = strings().errNoPcSelected
            return
        }
        val base = resolveReachableBaseUrl(profile)
        taskTerminalController.start(pcId, base, profile.accessToken, projectId, task)
    }

    fun stopProjectTaskStream() = taskTerminalController.stop()

    fun clearTaskTerminal() = taskTerminalController.clear()

    fun setPcGamingMode(pcId: String, enabled: Boolean) {
        scope.launch {
            val profile = _pcStates.value[pcId]?.profile ?: return@launch
            val base = resolveReachableBaseUrl(profile)
            runCatching { apiClient.setGamingMode(base, profile.accessToken, enabled) }
                .onSuccess { resp ->
                    _pcStates.update { map ->
                        val cur = map[pcId] ?: return@update map
                        map + (pcId to cur.copy(gamingMode = resp.gaming_mode))
                    }
                }
                .onFailure { _toastMessage.value = it.message }
        }
    }

    fun exportConversationMarkdown(key: SessionKey): String {
        val st = _sessionStates.value[key] ?: return ""
        return SessionStreamStore.exportSessionMarkdown(st)
    }

    fun submitChoicePrompt(key: SessionKey, itemId: String, summaryText: String) {
        val st = _sessionStates.value[key] ?: return
        _sessionStates.update { map ->
            val cur = map[key] ?: return@update map
            val next = cur.chatItems.map {
                if (it is ChatItem.ChoicePrompt && it.id == itemId) it.copy(submittedSummary = summaryText) else it
            }
            map + (key to cur.copy(chatItems = next))
        }
        sendPrompt(
            pcId = key.pcId,
            projectId = st.projectId,
            rawText = summaryText,
            selectedModel = st.model.ifBlank { null },
            selectedMode = AgentMode.fromCli(st.mode),
        )
    }

    suspend fun updateSessionConfig(
        pcId: String,
        model: String?,
        mode: AgentMode?,
        reasoningEffort: String? = null,
    ) {
        val profile = _pcStates.value[pcId]?.profile ?: return
        val projId = _activeProjectId.value
        persistCurrentWorkspaceScope(
            pcId = pcId,
            projectId = projId,
            conversationId = _activeConversationId.value,
            model = model,
            mode = mode?.cliValue,
            effort = reasoningEffort,
        )
        prefs.upsertProfile(
            profile.copy(
                preferredModelId = model ?: profile.preferredModelId,
                preferredMode = mode?.cliValue ?: profile.preferredMode,
            )
        )
        val activeKey = _activeSessionKey.value?.takeIf { it.pcId == pcId } ?: return
        val busyKey = "patch_cfg:${activeKey.sessionId}"
        setBusyAction(busyKey, true)
        try {
            val base = resolveReachableBaseUrl(profile)
            runCatching {
                apiClient.patchSession(base, profile.accessToken, activeKey.sessionId, model, mode?.cliValue, reasoningEffort)
            }.onSuccess { updated ->
                _sessionStates.update { map ->
                    val cur = map[activeKey] ?: return@update map
                    map + (activeKey to cur.copy(
                        model = updated.model.ifBlank { cur.model },
                        mode = updated.mode.ifBlank { cur.mode },
                        reasoningEffort = updated.reasoning_effort ?: reasoningEffort ?: cur.reasoningEffort,
                    ))
                }
            }.onFailure { err ->
                _toastMessage.value = strings().errPatchSession(err.message ?: strings().genericError)
            }
        } finally {
            setBusyAction(busyKey, false)
        }
    }

    suspend fun createSession(
        pcId: String,
        projectId: String,
        model: String?,
        mode: String?,
        provider: String? = _activeProviderId.value,
        reasoningEffort: String? = null,
        useWorktree: Boolean = false,
        carryChanges: Boolean = false,
    ): Result<SessionKey> {
        val pcState = _pcStates.value[pcId]
            ?: return Result.failure(IllegalStateException(strings().errPcNotFound))
        val profile = pcState.profile
        val base = resolveReachableBaseUrl(profile)
        val chosenProvider = AiProvider.fromId(provider).id
        return runCatching {
            val created = apiClient.createSession(
                baseUrl = base,
                token = profile.accessToken,
                projectId = projectId,
                model = model,
                mode = mode,
                provider = chosenProvider,
                reasoningEffort = reasoningEffort,
                useWorktree = useWorktree,
                carryChanges = carryChanges,
            )
            val projName = pcState.projects.firstOrNull { it.id == projectId }?.name ?: projectId
            val summary = SessionSummaryDto(
                id = created.session_id,
                project_id = created.project_id,
                project_name = projName,
                model = created.model,
                mode = created.mode,
                status = created.status.ifBlank { "idle" },
                title = created.title.ifBlank { strings().defaultConvTitle },
                cwd = created.cwd,
                provider = created.provider,
                reasoning_effort = created.reasoning_effort,
                worktree_path = created.worktree_path,
                worktree_branch = created.worktree_branch,
                worktree_owner_session_id = created.worktree_owner_session_id,
            )
            prefs.upsertProfile(
                profile.copy(
                    preferredProjectId = projectId,
                    preferredModelId = created.model,
                    preferredMode = created.mode,
                )
            )
            val key = SessionKey(pcId, created.session_id)
            _pcStates.update { map ->
                val cur = map[pcId] ?: return@update map
                map + (pcId to cur.copy(sessions = listOf(summary) + cur.sessions.filterNot { it.id == summary.id }))
            }
            _activePcId.value = pcId
            _activeProviderId.value = created.provider
            _activeProjectId.value = projectId
            _activeSessionKey.value = key
            _activeConversationId.value = created.session_id
            lastSessionByScope["$pcId:$projectId"] = key
            persistCurrentWorkspaceScope(
                pcId = pcId,
                projectId = projectId,
                conversationId = created.session_id,
                model = created.model,
                mode = created.mode,
                providerId = created.provider,
                effort = created.reasoning_effort,
            )
            ensureSessionSocketConnected(pcId, summary)
            key
        }.onFailure {
            if (it is ApiException.Unauthorized) markTokenExpired(pcId, it.message)
        }
    }

    fun deleteConversation(pcId: String, convId: String) {
        val busyKey = "delete_conv:$convId"
        scope.launch {
            setBusyAction(busyKey, true)
            try {
                val profile = _pcStates.value[pcId]?.profile
                if (profile != null && profile.hasValidToken) {
                    val base = resolveReachableBaseUrl(profile)
                    runCatching { apiClient.deleteSession(base, profile.accessToken, convId) }
                }
                val key = SessionKey(pcId, convId)
                disconnectSessionSocket(key)
                _sessionStates.update { it - key }
                _pcStates.update { map ->
                    val cur = map[pcId] ?: return@update map
                    map + (pcId to cur.copy(sessions = cur.sessions.filterNot { s -> s.id == convId || s.acp_session_id == convId }))
                }
                val nextConvs = _conversations.value.filterNot { it.pcId == pcId && (it.id == convId || it.activeSessionId == convId) }
                _conversations.value = nextConvs
                if (_activeSessionKey.value == key || _activeConversationId.value == convId) {
                    startNewChat()
                }
                rebuildPendingAlerts()
            } finally {
                setBusyAction(busyKey, false)
            }
        }
    }

    fun closeSession(pcId: String, sessionId: String) {
        deleteConversation(pcId, sessionId)
    }

    fun sendPrompt(
        pcId: String,
        projectId: String,
        rawText: String,
        selectedModel: String?,
        selectedMode: AgentMode,
        images: List<PromptImageAttachment> = emptyList(),
    ) {
        val text = rawText.trim()
        if (text.isEmpty() && images.isEmpty()) return
        val existingKey = _activeSessionKey.value?.takeIf { it.pcId == pcId }
        val existingSession = existingKey?.let { _sessionStates.value[it] }
        if (existingSession != null && existingSession.projectId == projectId) {
            if (existingSession.accessMode != "ready") {
                _toastMessage.value = if (strings().isVietnamese) {
                    if (existingSession.accessMode == "needs_trust") {
                        "Hãy bấm 'Tin cậy thư mục & Tiếp tục chat' trước khi gửi."
                    } else {
                        "Hội thoại ở chế độ Chỉ đọc vì thư mục không còn trên PC."
                    }
                } else {
                    if (existingSession.accessMode == "needs_trust") {
                        "Tap 'Trust folder & continue' before sending."
                    } else {
                        "Conversation is read-only because the folder is missing on PC."
                    }
                }
                return
            }
            if (!existingSession.resumeCapable) {
                _toastMessage.value = if (strings().isVietnamese) {
                    "Phiên cũ không hỗ trợ resume trực tiếp — hãy bấm 'Tiếp tục bằng phiên nối ngữ cảnh'."
                } else {
                    "Direct resume is unavailable — tap 'Continue with context link'."
                }
                return
            }
        }
        scope.launch {
            var key = _activeSessionKey.value?.takeIf { it.pcId == pcId }
            val currentSession = key?.let { _sessionStates.value[it] }
            if (key == null || currentSession == null || currentSession.projectId != projectId) {
                val created = createSession(
                    pcId = pcId,
                    projectId = projectId,
                    model = selectedModel,
                    mode = selectedMode.cliValue,
                    useWorktree = _useWorktreeForNewSession.value,
                    carryChanges = _carryChangesForNewSession.value,
                )
                if (created.isFailure) {
                    _toastMessage.value = strings().errCreateSession(created.exceptionOrNull()?.message ?: strings().genericError)
                    return@launch
                }
                _carryChangesForNewSession.value = false
                key = created.getOrThrow()
            }

            val enabledPrefixes = _settings.value.rulePresets
                .filter { it.enabled && it.promptPrefix.isNotBlank() }
                .joinToString("\n") { it.promptPrefix.trim() }
            val finalPrompt = if (enabledPrefixes.isNotBlank() && !text.startsWith("/") && text.isNotBlank()) {
                "$enabledPrefixes\n\n$text"
            } else {
                text
            }

            val clientMsgId = "c_${UUID.randomUUID()}"
            val client = wsClients[key]
            val sent = client?.connectionState?.value == WsConnectionState.ONLINE &&
                client.sendPrompt(finalPrompt, images, clientMsgId)

            val displayText = if (images.isNotEmpty() && text.isBlank()) strings().attachedImagesLabel(images.size) else text
            promptMirrors.getOrPut(key) { SessionStreamStore.PromptMirror() }
                .recordOutbound(clientMsgId, displayText)
            appendUserItem(key, displayText, clientMsgId, isPending = !sent, hasImages = images.isNotEmpty())

            if (!sent) {
                val q = pendingOutgoing.getOrPut(key) { mutableListOf() }
                q.add(PendingOutgoingPrompt(finalPrompt, images, clientMsgId))
                if (client == null) {
                    val summary = _pcStates.value[pcId]?.sessions?.firstOrNull { it.id == key.sessionId }
                    if (summary != null) ensureSessionSocketConnected(pcId, summary)
                }
            }
        }
    }

    fun cancelActiveTurn(key: SessionKey) {
        wsClients[key]?.sendCancel()
    }

    fun resolveApproval(pcId: String, sessionId: String, requestId: String, decision: String) {
        scope.launch {
            resolveApprovalWithRestFallback(pcId, sessionId, requestId, decision)
        }
    }

    suspend fun resolveApprovalWithRestFallback(
        pcId: String,
        sessionId: String,
        requestId: String,
        decision: String,
    ): Boolean {
        val key = SessionKey(pcId, sessionId)
        _sessionStates.update { map ->
            val cur = map[key] ?: return@update map
            map + (key to cur.copy(isSendingApproval = true))
        }
        val sentViaWs = wsClients[key]?.sendApproval(requestId, decision) == true
        val ok = if (sentViaWs) {
            true
        } else {
            val profile = _pcStates.value[pcId]?.profile
                ?: prefs.getProfilesOnce().firstOrNull { it.id == pcId }
            if (profile != null && profile.hasValidToken) {
                val base = resolveReachableBaseUrl(profile)
                runCatching {
                    apiClient.resolveApprovalRest(base, profile.accessToken, sessionId, requestId, decision).resolved
                }.getOrDefault(false)
            } else {
                false
            }
        }

        if (ok) {
            val s = strings()
            _sessionStates.update { map ->
                val st = map[key] ?: return@update map
                if (st.pendingApproval?.requestId != requestId) return@update map + (key to st.copy(isSendingApproval = false))
                val label = when {
                    decision == "allow_once" -> s.noticeAllowedOnce
                    decision == "allow_always" -> s.noticeAllowedAlways
                    decision == "deny" || decision.contains("reject", ignoreCase = true) -> s.noticeDenied
                    else -> "${s.noticeAllowedOnce} ($decision)"
                }
                map + (key to st.copy(
                    pendingApproval = null,
                    isSendingApproval = false,
                    chatItems = st.chatItems + ChatItem.SystemNotice(
                        id = "appr_${UUID.randomUUID()}",
                        text = label,
                        isError = decision == "deny" || decision.contains("reject", ignoreCase = true),
                    ),
                ))
            }
            ApprovalNotifier.cancelApprovalNotification(appContext, pcId, sessionId, requestId)
            rebuildPendingAlerts()
        } else {
            _sessionStates.update { map ->
                val cur = map[key] ?: return@update map
                map + (key to cur.copy(isSendingApproval = false))
            }
            _toastMessage.value = strings().errSendApprovalWs
        }
        return ok
    }

    private fun ensurePcEventsSocketConnected(pcId: String, baseUrl: String) {
        val profile = _pcStates.value[pcId]?.profile ?: return
        if (!profile.hasValidToken || baseUrl.isBlank()) return
        val existing = pcEventClients[pcId]
        // Fix EC-17: reconnect if baseUrl changed (LAN <-> Tailscale or new DHCP IP)
        if (existing != null && existing.currentBaseUrl.equals(baseUrl, ignoreCase = true)) {
            if (existing.connectionState.value == WsConnectionState.ONLINE) {
                val v = pcSyncVersions[pcId] ?: PcSyncVersions()
                existing.sendSyncHello(v.projectsV, v.conversationsV, v.sessionsV, v.configV)
            }
            return
        }
        existing?.close()
        pcEventJobs.remove(pcId)?.cancel()

        val client = WsSessionClient(
            httpClient = apiClient.httpClient(),
            baseUrl = baseUrl,
            sessionId = "_pc_events",
            token = profile.accessToken,
            scope = scope,
            pathOverride = "/ws/events",
        )
        pcEventClients[pcId] = client
        syncForegroundServiceState()
        pcEventJobs[pcId] = scope.launch {
            launch {
                client.connectionState.collect { st ->
                    if (st == WsConnectionState.ONLINE) {
                        val v = pcSyncVersions[pcId] ?: PcSyncVersions()
                        client.sendSyncHello(v.projectsV, v.conversationsV, v.sessionsV, v.configV)
                    } else if (st == WsConnectionState.UNAUTHORIZED) {
                        markTokenExpired(pcId, strings().errTokenExpired)
                    }
                }
            }
            launch {
                client.events.collect { ev ->
                    handleTopLevelPcEvent(pcId, ev)
                }
            }
        }
        client.connect()
    }

    /** Handles BOTH PcEventEnvelope and top-level PC broadcast events (fixes EC-14 dead-code bug). */
    private fun handleTopLevelPcEvent(pcId: String, ev: WsEvent) {
        when (ev) {
            is WsEvent.PcEventEnvelope -> handlePcMultiplexEvent(pcId, ev)
            is WsEvent.ProjectsUpdated -> {
                pcSyncVersions.compute(pcId) { _, cur ->
                    (cur ?: PcSyncVersions()).copy(projectsV = maxOf(cur?.projectsV ?: 0L, ev.syncVersion))
                }
                refreshProjects(pcId)
                refreshConversations(pcId, force = false)
            }
            is WsEvent.ConversationsUpdated -> {
                pcSyncVersions.compute(pcId) { _, cur ->
                    (cur ?: PcSyncVersions()).copy(conversationsV = maxOf(cur?.conversationsV ?: 0L, ev.syncVersion))
                }
                refreshConversations(pcId, force = false)
            }
            is WsEvent.SessionCreated, is WsEvent.SessionClosed -> {
                refreshConversations(pcId, force = false)
                refreshProjects(pcId)
            }
            is WsEvent.ProjectGitUpdated -> {
                _pcStates.update { map ->
                    val cur = map[pcId] ?: return@update map
                    val nextProjects = cur.projects.map { p ->
                        if (p.id == ev.projectId) p.copy(git_branch = ev.branch.ifBlank { p.git_branch }, dirty = true) else p
                    }
                    map + (pcId to cur.copy(projects = nextProjects))
                }
            }
            is WsEvent.PcStatusUpdated -> {
                _pcStates.update { map ->
                    val cur = map[pcId] ?: return@update map
                    map + (pcId to cur.copy(
                        gamingMode = ev.gamingMode,
                        focusMode = ev.focusMode ?: cur.focusMode,
                        blackOverlayActive = ev.blackOverlayActive ?: cur.blackOverlayActive,
                    ))
                }
            }
            is WsEvent.FocusModeChanged -> {
                _pcStates.update { map ->
                    val cur = map[pcId] ?: return@update map
                    map + (pcId to cur.copy(
                        focusMode = ev.enabled,
                        blackOverlayActive = ev.blackOverlayActive ?: (if (ev.enabled) cur.blackOverlayActive else false),
                        focusStartedAt = ev.startedAt,
                        gamingMode = if (ev.enabled) false else cur.gamingMode,
                    ))
                }
            }
            is WsEvent.HostUpdateStatus -> {
                _pcStates.update { map ->
                    val cur = map[pcId] ?: return@update map
                    map + (pcId to cur.copy(
                        hostUpdateStatus = ev.status,
                        hostUpdateMessage = ev.error ?: ev.message.takeIf { it.isNotBlank() },
                    ))
                }
            }
            is WsEvent.PcConfigUpdated -> {
                refreshProjects(pcId)
            }
            is WsEvent.ProvidersUpdated -> {
                pcSyncVersions.compute(pcId) { _, cur ->
                    (cur ?: PcSyncVersions()).copy(providersV = maxOf(cur?.providersV ?: 0L, ev.syncVersion))
                }
                refreshProviders(pcId, refresh = false)
                refreshModels(pcId)
            }
            is WsEvent.QuotaNearLimit -> {
                if (ev.message.isNotBlank()) {
                    _toastMessage.value = ev.message
                }
                refreshUsage(pcId)
            }
            is WsEvent.SyncDelta -> {
                pcSyncVersions[pcId] = PcSyncVersions(
                    projectsV = ev.projectsV,
                    conversationsV = ev.conversationsV,
                    sessionsV = ev.sessionsV,
                    configV = ev.configV,
                    providersV = ev.providersV,
                )
                _pcStates.update { map ->
                    val cur = map[pcId] ?: return@update map
                    map + (pcId to cur.copy(gamingMode = ev.gamingMode))
                }
                if (ev.projectsChanged || ev.configChanged) refreshProjects(pcId)
                if (ev.conversationsChanged || ev.sessionsChanged) refreshConversations(pcId, force = false)
                if (ev.providersChanged) refreshProviders(pcId, refresh = false)
            }
            else -> Unit
        }
    }

    private fun handlePcMultiplexEvent(pcId: String, env: WsEvent.PcEventEnvelope) {
        val key = SessionKey(pcId, env.sessionId)
        val pcName = _pcStates.value[pcId]?.profile?.displayName ?: pcId
        when (val inner = env.inner) {
            is WsEvent.ApprovalRequired -> {
                if (_activeSessionKey.value != key) {
                    _sessionStates.update { map ->
                        val cur = map[key] ?: SessionLiveState(
                            key = key,
                            pcName = pcName,
                            projectId = env.projectId,
                            projectName = env.projectName,
                            title = env.title,
                            model = "",
                            mode = "default",
                        )
                        map + (key to cur.copy(pendingApproval = inner))
                    }
                    rebuildPendingAlerts()
                    ApprovalNotifier.showApprovalNotification(
                        appContext,
                        CrossPcAlert(pcId, pcName, env.sessionId, env.projectName, inner),
                        withSound = _settings.value.soundOnApproval,
                        withVibration = _settings.value.vibrateOnApproval,
                        strings = strings(),
                    )
                    // Ensure session WS is connected so user can approve from notification/banner right away
                    val summary = _pcStates.value[pcId]?.sessions?.firstOrNull { it.id == env.sessionId }
                        ?: SessionSummaryDto(
                            id = env.sessionId,
                            project_id = env.projectId,
                            project_name = env.projectName,
                            title = env.title,
                        )
                    ensureSessionSocketConnected(pcId, summary)
                }
            }
            is WsEvent.ApprovalResolved -> {
                if (_activeSessionKey.value != key) {
                    _sessionStates.update { map ->
                        val cur = map[key] ?: return@update map
                        map + (key to cur.copy(pendingApproval = null))
                    }
                    ApprovalNotifier.cancelApprovalNotification(appContext, pcId, env.sessionId, inner.requestId)
                    rebuildPendingAlerts()
                }
            }
            is WsEvent.TurnComplete -> {
                if (_activeSessionKey.value != key) {
                    ApprovalNotifier.notifyTurnComplete(
                        context = appContext,
                        pcName = pcName,
                        projectName = env.projectName.ifBlank { "Workspace" },
                        vibrate = _settings.value.vibrateOnComplete,
                        strings = strings(),
                        pcId = pcId,
                        sessionId = env.sessionId,
                        conversationId = env.sessionId,
                        projectId = env.projectId,
                        title = env.title,
                    )
                }
            }
            is WsEvent.ProjectsUpdated -> {
                refreshProjects(pcId)
                refreshConversations(pcId, force = false)
            }
            else -> {}
        }
    }

    private fun ensureSessionSocketConnected(
        pcId: String,
        summary: SessionSummaryDto,
        initialLastEventId: Long = 0L,
    ) {
        val key = SessionKey(pcId, summary.id)
        val pcState = _pcStates.value[pcId] ?: return
        val baseUrl = resolveReachableBaseUrl(pcState.profile)
        if (baseUrl.isBlank() || !pcState.profile.hasValidToken) return

        val initialPending = summary.pending_approval?.let { WsProtocol.parseApprovalObject(it) }
        _sessionStates.update { map ->
            if (map.containsKey(key)) map
            else map + (key to SessionLiveState(
                key = key,
                pcName = pcState.profile.displayName,
                projectId = summary.project_id,
                projectName = summary.project_name.ifBlank { summary.project_id },
                title = summary.title,
                provider = summary.provider.ifBlank { AiProvider.ANTIGRAVITY.id },
                model = summary.model,
                mode = summary.mode,
                reasoningEffort = summary.reasoning_effort,
                isRunning = summary.status == "running",
                pendingApproval = initialPending,
                contextUsed = summary.context_used,
                contextSize = summary.context_size,
                worktreePath = summary.worktree_path,
                worktreeBranch = summary.worktree_branch,
                worktreeOwnerSessionId = summary.worktree_owner_session_id,
                burnForecast = summary.burn_forecast,
            ))
        }
        if (initialPending != null) {
            rebuildPendingAlerts()
        }

        if (wsClients.containsKey(key)) return
        val client = WsSessionClient(
            httpClient = apiClient.httpClient(),
            baseUrl = baseUrl,
            sessionId = summary.id,
            token = pcState.profile.accessToken,
            scope = scope,
        )
        if (initialLastEventId > 0L) {
            client.setLastEventId(initialLastEventId)
        }
        wsClients[key] = client
        wsJobs[key] = scope.launch {
            launch {
                client.connectionState.collect { st ->
                    _sessionStates.update { map ->
                        val cur = map[key] ?: return@update map
                        map + (key to cur.copy(wsState = st))
                    }
                    if (st == WsConnectionState.ONLINE) {
                        flushPendingOutgoing(key, client)
                    }
                    if (st == WsConnectionState.UNAUTHORIZED) {
                        markTokenExpired(pcId, strings().errTokenExpired)
                    }
                    syncForegroundServiceState()
                }
            }
            launch {
                client.events.collect { ev ->
                    handleWsEvent(key, ev)
                }
            }
        }
        client.connect()
    }

    private fun flushPendingOutgoing(key: SessionKey, client: WsSessionClient) {
        val queue = pendingOutgoing[key] ?: return
        if (queue.isEmpty()) return
        val copy = queue.toList()
        queue.clear()
        for (item in copy) {
            val ok = client.sendPrompt(item.finalPrompt, item.images, item.clientMsgId)
            if (ok) {
                _sessionStates.update { map ->
                    val cur = map[key] ?: return@update map
                    val nextItems = cur.chatItems.map { ci ->
                        if (ci is ChatItem.UserMessage && ci.clientMsgId == item.clientMsgId) {
                            ci.copy(isPending = false)
                        } else ci
                    }
                    map + (key to cur.copy(chatItems = nextItems, isRunning = true))
                }
            } else {
                queue.add(item)
            }
        }
    }

    private fun disconnectSessionSocket(key: SessionKey) {
        deltaBuffers.remove(key)?.let { buf ->
            synchronized(buf.lock) { buf.flushJob?.cancel() }
        }
        wsJobs.remove(key)?.cancel()
        wsClients.remove(key)?.close()
        syncForegroundServiceState()
    }

    private fun appendUserItem(
        key: SessionKey,
        displayText: String,
        clientMsgId: String,
        isPending: Boolean,
        hasImages: Boolean,
    ) {
        _sessionStates.update { map ->
            val cur = map[key] ?: return@update map
            val finalized = finalizeStreamingItems(cur.chatItems)
            val newTitle = if (
                cur.title.isBlank() ||
                cur.title == "Cuộc trò chuyện mới" ||
                cur.title == "Cuộc trò chuyện" ||
                cur.title == "New chat" ||
                cur.title == "Conversation"
            ) {
                displayText.lines().firstOrNull()?.trim()?.take(60).orEmpty()
            } else cur.title
            map + (key to cur.copy(
                isRunning = !isPending,
                title = newTitle,
                chatItems = finalized + ChatItem.UserMessage(
                    id = "usr_$clientMsgId",
                    text = displayText,
                    clientMsgId = clientMsgId,
                    isPending = isPending,
                    hasImages = hasImages,
                ),
            ))
        }
    }

    private fun scheduleDeltaFlush(key: SessionKey) {
        val buf = deltaBuffers.getOrPut(key) { DeltaBuffer() }
        synchronized(buf.lock) {
            if (buf.flushJob?.isActive == true) return
            val tailLen = (_sessionStates.value[key]?.chatItems?.lastOrNull() as? ChatItem.AssistantMessage)?.text?.length ?: 0
            val delayMs = if (tailLen > 3000) 85L else 50L
            buf.flushJob = scope.launch {
                delay(delayMs)
                flushDeltaBuffer(key, flushAll = false)
            }
        }
    }

    private fun flushDeltaBuffer(key: SessionKey, flushAll: Boolean = true) {
        val buf = deltaBuffers[key] ?: return
        val thoughtChunk: String
        val textChunk: String
        synchronized(buf.lock) {
            buf.flushJob?.cancel()
            buf.flushJob = null
            thoughtChunk = buf.thought.toString()
            buf.thought.clear()
            val rawText = buf.text.toString()
            val (emitText, holdBack) = SessionStreamStore.smoothWordBoundarySplit(rawText, flushAll = flushAll)
            textChunk = emitText
            buf.text.clear()
            if (holdBack.isNotEmpty()) {
                buf.text.append(holdBack)
            }
        }
        if (thoughtChunk.isEmpty() && textChunk.isEmpty()) return

        _sessionStates.update { map ->
            val cur = map[key] ?: return@update map
            val items = applyCoalescedDeltas(cur.chatItems, thoughtChunk, textChunk)
            map + (key to cur.copy(chatItems = items))
        }
    }

    /**
     * Suspends sequentially within each session's event collector so heavy operations like
     * [WsEvent.HistoryReplace] complete on [Dispatchers.Default] before subsequent live deltas
     * are processed (BUG-11 / EC-36).
     */
    internal suspend fun handleWsEvent(key: SessionKey, ev: WsEvent) {
        val pcName = _pcStates.value[key.pcId]?.profile?.displayName ?: key.pcId
        when (ev) {
            is WsEvent.ThoughtDelta -> {
                if (ev.text.isEmpty()) return
                val buf = deltaBuffers.getOrPut(key) { DeltaBuffer() }
                synchronized(buf.lock) { buf.thought.append(ev.text) }
                scheduleDeltaFlush(key)
            }
            is WsEvent.TextDelta -> {
                if (ev.text.isEmpty()) return
                val buf = deltaBuffers.getOrPut(key) { DeltaBuffer() }
                synchronized(buf.lock) { buf.text.append(ev.text) }
                scheduleDeltaFlush(key)
            }
            is WsEvent.HistoryReplace -> {
                deltaBuffers.remove(key)?.let { buf ->
                    synchronized(buf.lock) {
                        buf.flushJob?.cancel()
                        buf.thought.clear()
                        buf.text.clear()
                    }
                }
                val imgLabel = strings().imageAttached
                val rebuilt = withContext(Dispatchers.Default) {
                    buildChatItemsFromEvents(ev.events, imageAttachedLabel = imgLabel)
                }
                _sessionStates.update { map ->
                    val cur = map[key] ?: return@update map
                    map + (key to cur.copy(chatItems = rebuilt))
                }
            }
            is WsEvent.UserMessageEvent -> {
                flushDeltaBuffer(key)
                val isMirrorEcho = promptMirrors[key]?.consumeIfEcho(ev.clientMsgId, ev.text) == true
                _sessionStates.update { map ->
                    val cur = map[key] ?: return@update map
                    val existingIdx = ev.clientMsgId?.let { cid ->
                        cur.chatItems.indexOfFirst { it is ChatItem.UserMessage && it.clientMsgId == cid }
                    } ?: -1
                    val nextItems = if (existingIdx >= 0) {
                        val list = cur.chatItems.toMutableList()
                        val item = list[existingIdx] as ChatItem.UserMessage
                        list[existingIdx] = item.copy(
                            isPending = false,
                            attachments = ev.attachments.ifEmpty { item.attachments },
                        )
                        list
                    } else if (isMirrorEcho) {
                        val lastUserIdx = cur.chatItems.indexOfLast { it is ChatItem.UserMessage && it.text.trim() == ev.text.trim() }
                        if (lastUserIdx >= 0) {
                            val list = cur.chatItems.toMutableList()
                            val item = list[lastUserIdx] as ChatItem.UserMessage
                            list[lastUserIdx] = item.copy(isPending = false)
                            list
                        } else cur.chatItems
                    } else {
                        finalizeStreamingItems(cur.chatItems) + ChatItem.UserMessage(
                            id = "usr_${ev.eventId}_${UUID.randomUUID()}",
                            text = ev.text.ifBlank { if (ev.hasImages) strings().imageAttached else "" },
                            clientMsgId = ev.clientMsgId,
                            isPending = false,
                            hasImages = ev.hasImages,
                            attachments = ev.attachments,
                        )
                    }
                    map + (key to cur.copy(chatItems = nextItems, wrapUpCard = null))
                }
            }
            is WsEvent.SessionState -> {
                _sessionStates.update { map ->
                    val cur = map[key] ?: return@update map
                    map + (key to cur.copy(
                        isRunning = ev.status == "running" || ev.status == "cancelling",
                        model = ev.model.ifBlank { cur.model },
                        mode = ev.mode.ifBlank { cur.mode },
                        title = ev.title.ifBlank { cur.title },
                        contextUsed = ev.contextUsed ?: cur.contextUsed,
                        contextSize = ev.contextSize ?: cur.contextSize,
                    ))
                }
            }
            is WsEvent.SessionConfigUpdated -> {
                _sessionStates.update { map ->
                    val cur = map[key] ?: return@update map
                    map + (key to cur.copy(
                        model = ev.model.ifBlank { cur.model },
                        mode = ev.mode.ifBlank { cur.mode },
                    ))
                }
            }
            is WsEvent.CommandsUpdated -> {
                val projId = _sessionStates.value[key]?.projectId ?: _activeProjectId.value ?: return
                val cacheKey = "${key.pcId}:$projId"
                _projectCapabilities.update { map ->
                    val prev = map[cacheKey] ?: ProjectCapabilitiesResponse()
                    map + (cacheKey to prev.copy(acp_commands = ev.commands))
                }
            }
            is WsEvent.ContextUsage -> {
                _sessionStates.update { map ->
                    val cur = map[key] ?: return@update map
                    map + (key to cur.copy(contextUsed = ev.used, contextSize = ev.size))
                }
            }
            is WsEvent.ToolCall -> {
                flushDeltaBuffer(key)
                _sessionStates.update { map ->
                    val cur = map[key] ?: return@update map
                    val items = finalizeStreamingItems(cur.chatItems).toMutableList()
                    val idx = if (ev.callId.isNotBlank()) {
                        items.indexOfLast { it is ChatItem.ToolCallItem && it.callId == ev.callId }
                    } else -1
                    val updatedItem = ChatItem.ToolCallItem(
                        id = if (idx >= 0) items[idx].id else "tc_${UUID.randomUUID()}",
                        callId = ev.callId,
                        name = ev.name,
                        argsPretty = ev.argsPretty,
                        status = ev.status,
                        kind = ev.kind,
                        locations = ev.locations,
                        diffOld = ev.diffOld,
                        diffNew = ev.diffNew,
                        outputPreview = ev.outputPreview,
                    )
                    if (idx >= 0) items[idx] = updatedItem else items += updatedItem
                    map + (key to cur.copy(chatItems = items, activeToolCallId = ev.callId))
                }
            }
            is WsEvent.MediaBlockEvent -> {
                flushDeltaBuffer(key)
                _sessionStates.update { map ->
                    val cur = map[key] ?: return@update map
                    map + (key to cur.copy(
                        chatItems = finalizeStreamingItems(cur.chatItems) + ChatItem.MediaBlock(
                            id = "med_${ev.eventId}_${UUID.randomUUID()}",
                            url = ev.url,
                            mimeType = ev.mimeType,
                            alt = ev.alt,
                            role = ev.role,
                        )
                    ))
                }
            }
            is WsEvent.ResourceCardEvent -> {
                flushDeltaBuffer(key)
                _sessionStates.update { map ->
                    val cur = map[key] ?: return@update map
                    map + (key to cur.copy(
                        chatItems = finalizeStreamingItems(cur.chatItems) + ChatItem.ResourceCard(
                            id = "res_${ev.eventId}_${UUID.randomUUID()}",
                            uri = ev.uri,
                            name = ev.name,
                            mimeType = ev.mimeType,
                            previewText = ev.previewText,
                        )
                    ))
                }
            }
            is WsEvent.PlanUpdated -> {
                _sessionStates.update { map ->
                    val cur = map[key] ?: return@update map
                    map + (key to cur.copy(planSteps = ev.steps))
                }
            }
            is WsEvent.ChoicePromptEvent -> {
                flushDeltaBuffer(key)
                _sessionStates.update { map ->
                    val cur = map[key] ?: return@update map
                    val cleanQs = SessionStreamStore.sanitizeChoiceQuestions(ev.questions)
                    if (cleanQs.isEmpty()) return@update map
                    val fp = SessionStreamStore.choicePromptFingerprint(ev.callId, cleanQs)
                    val finalized = finalizeStreamingItems(cur.chatItems).toMutableList()
                    val existingIdx = finalized.indexOfLast {
                        it is ChatItem.ChoicePrompt &&
                            SessionStreamStore.choicePromptFingerprint(it.callId, it.questions) == fp
                    }
                    if (existingIdx >= 0) {
                        val existing = finalized[existingIdx] as ChatItem.ChoicePrompt
                        finalized[existingIdx] = existing.copy(
                            callId = ev.callId.ifBlank { existing.callId },
                            questions = cleanQs,
                        )
                    } else {
                        finalized += ChatItem.ChoicePrompt(
                            id = "choice_${ev.eventId}_${UUID.randomUUID()}",
                            callId = ev.callId,
                            questions = cleanQs,
                        )
                    }
                    map + (key to cur.copy(chatItems = finalized))
                }
            }
            is WsEvent.ApprovalRequired -> {
                flushDeltaBuffer(key)
                _sessionStates.update { map ->
                    val cur = map[key] ?: return@update map
                    map + (key to cur.copy(pendingApproval = ev))
                }
                rebuildPendingAlerts()
                val curSession = _sessionStates.value[key]
                val alert = CrossPcAlert(
                    pcId = key.pcId,
                    pcName = pcName,
                    sessionId = key.sessionId,
                    projectName = curSession?.projectName ?: key.sessionId,
                    approval = ev,
                )
                ApprovalNotifier.showApprovalNotification(
                    appContext,
                    alert,
                    withSound = _settings.value.soundOnApproval,
                    withVibration = _settings.value.vibrateOnApproval,
                    strings = strings(),
                )
            }
            is WsEvent.ApprovalResolved -> {
                val resolvedReqId = ev.requestId
                _sessionStates.update { map ->
                    val cur = map[key] ?: return@update map
                    val clear = if (cur.pendingApproval?.requestId == resolvedReqId) null else cur.pendingApproval
                    map + (key to cur.copy(pendingApproval = clear))
                }
                ApprovalNotifier.cancelApprovalNotification(appContext, key.pcId, key.sessionId, resolvedReqId)
                rebuildPendingAlerts()
            }
            is WsEvent.TurnComplete -> {
                flushDeltaBuffer(key)
                val curSession = _sessionStates.value[key]
                _sessionStates.update { map ->
                    val cur = map[key] ?: return@update map
                    map + (key to cur.copy(
                        isRunning = false,
                        chatItems = finalizeStreamingItems(cur.chatItems),
                    ))
                }
                refreshConversations(key.pcId, force = false)
                ApprovalNotifier.notifyTurnComplete(
                    context = appContext,
                    pcName = pcName,
                    projectName = curSession?.projectName ?: "Workspace",
                    vibrate = _settings.value.vibrateOnComplete,
                    strings = strings(),
                    pcId = key.pcId,
                    sessionId = key.sessionId,
                    conversationId = _activeConversationId.value?.takeIf { _activeSessionKey.value == key } ?: key.sessionId,
                    projectId = curSession?.projectId.orEmpty(),
                    title = curSession?.title.orEmpty(),
                )
            }
            is WsEvent.ErrorEvent -> {
                flushDeltaBuffer(key)
                _sessionStates.update { map ->
                    val cur = map[key] ?: return@update map
                    map + (key to cur.copy(
                        isRunning = false,
                        chatItems = finalizeStreamingItems(cur.chatItems) + ChatItem.SystemNotice(
                            id = "err_${UUID.randomUUID()}",
                            text = ev.message,
                            isError = true,
                        ),
                    ))
                }
            }
            is WsEvent.ProjectsUpdated,
            is WsEvent.ConversationsUpdated,
            is WsEvent.SessionCreated,
            is WsEvent.SessionClosed,
            is WsEvent.ProjectGitUpdated,
            is WsEvent.PcStatusUpdated,
            is WsEvent.FocusModeChanged,
            is WsEvent.HostUpdateStatus,
            is WsEvent.PcConfigUpdated,
            is WsEvent.ProvidersUpdated,
            is WsEvent.QuotaNearLimit,
            is WsEvent.RateLimitsUpdated,
            is WsEvent.SyncDelta,
            is WsEvent.Pong,
            is WsEvent.PcEventEnvelope -> Unit
            is WsEvent.StateReconcile -> {
                _sessionStates.update { map ->
                    val cur = map[key] ?: return@update map
                    val pendingCleared = if (cur.pendingApproval != null &&
                        ev.cancelledGateIds.contains(cur.pendingApproval.requestId)
                    ) null else cur.pendingApproval
                    map + (key to cur.copy(
                        effectiveStatus = ev.effectiveStatus,
                        statusEpoch = ev.epoch,
                        isRunning = ev.baseActivity == "running" || ev.baseActivity == "cancelling",
                        pendingApproval = pendingCleared,
                        planSteps = if (ev.planSteps.isNotEmpty()) ev.planSteps else cur.planSteps,
                        queuedPrompts = ev.queue,
                        queuePaused = ev.queuePaused,
                        steers = ev.steers,
                        codeReview = ev.codeReview ?: cur.codeReview,
                    ))
                }
            }
            is WsEvent.WrapUpCard -> {
                _sessionStates.update { map ->
                    val cur = map[key] ?: return@update map
                    map + (key to cur.copy(
                        wrapUpCard = com.gravity.remote.data.model.WrapUpCardDto(
                            run_id = ev.runId,
                            summary = ev.summary,
                            question = ev.question,
                            actions = ev.actions,
                        )
                    ))
                }
            }
            is WsEvent.CodeReviewReport -> {
                _sessionStates.update { map ->
                    val cur = map[key] ?: return@update map
                    map + (key to cur.copy(codeReview = ev.review))
                }
            }
            is WsEvent.AsideReply -> {
                _sessionStates.update { map ->
                    val cur = map[key] ?: return@update map
                    val exists = cur.asides.any { it.aside_id == ev.aside.aside_id }
                    val next = if (exists) cur.asides else cur.asides + ev.aside
                    map + (key to cur.copy(asides = next))
                }
            }
            is WsEvent.SteerUpdated -> {
                _sessionStates.update { map ->
                    val cur = map[key] ?: return@update map
                    map + (key to cur.copy(steers = ev.steers))
                }
            }
            is WsEvent.QueueUpdated -> {
                _sessionStates.update { map ->
                    val cur = map[key] ?: return@update map
                    map + (key to cur.copy(queuedPrompts = ev.queue, queuePaused = ev.paused))
                }
            }
            is WsEvent.PromptUnsent -> {
                _sessionStates.update { map ->
                    val cur = map[key] ?: return@update map
                    val trimmedItems = cur.chatItems.dropLastWhile {
                        it is ChatItem.UserMessage &&
                            ((ev.clientMsgId != null && it.clientMsgId == ev.clientMsgId) || it.text.trim() == ev.text.trim())
                    }
                    map + (key to cur.copy(
                        chatItems = trimmedItems,
                        unsentPromptRestore = ev.text,
                    ))
                }
            }
            is WsEvent.ForkContext -> {
                _sessionStates.update { map ->
                    val cur = map[key] ?: return@update map
                    val note = "Forked from turn #${ev.turnIndex + 1} (${ev.sourceProvider} -> ${ev.targetProvider}, ${ev.carryBytes} B carry)"
                    map + (key to cur.copy(
                        chatItems = cur.chatItems + ChatItem.SystemNotice(
                            id = "fork_${ev.eventId}_${UUID.randomUUID()}",
                            text = note,
                            isError = false,
                        )
                    ))
                }
            }
            is WsEvent.HistorySyncDelta -> {
                val curCheck = _sessionStates.value[key] ?: return
                if (ev.syncRevision > 0L && ev.syncRevision <= curCheck.syncRevision) return
                val imgLabel = strings().imageAttached
                val newItems = withContext(Dispatchers.Default) {
                    SessionStreamStore.buildChatItemsFromEvents(ev.events, imageAttachedLabel = imgLabel)
                }
                _sessionStates.update { map ->
                    val cur = map[key] ?: return@update map
                    if (ev.syncRevision > 0L && ev.syncRevision <= cur.syncRevision) return@update map
                    val existingIds = cur.chatItems.mapTo(HashSet()) { it.id }
                    val deduped = newItems.filter { it.id !in existingIds }
                    map + (key to cur.copy(
                        chatItems = cur.chatItems + deduped,
                        syncRevision = maxOf(cur.syncRevision, ev.syncRevision),
                    ))
                }
            }
            is WsEvent.ResumeUnavailable -> {
                _sessionStates.update { map ->
                    val cur = map[key] ?: return@update map
                    map + (key to cur.copy(
                        resumeCapable = false,
                        resumeError = ev.reason,
                    ))
                }
            }
            is WsEvent.SessionAccessUpdated -> {
                _sessionStates.update { map ->
                    val cur = map[key] ?: return@update map
                    map + (key to cur.copy(accessMode = ev.accessMode))
                }
            }
        }
    }

    fun setFocusMode(pcId: String, enabled: Boolean, blackOverlay: Boolean = false) {
        scope.launch {
            val st = _pcStates.value[pcId] ?: return@launch
            val profile = st.profile
            val base = resolveReachableBaseUrl(profile)
            if (base.isBlank() || !profile.hasValidToken) return@launch
            val busyKey = "focus:$pcId"
            setBusyAction(busyKey, true)
            try {
                val resp = apiClient.setFocusMode(base, profile.accessToken, enabled, blackOverlay)
                _pcStates.update { map ->
                    val cur = map[pcId] ?: return@update map
                    map + (pcId to cur.copy(
                        focusMode = resp.focus_mode,
                        blackOverlayActive = resp.black_overlay_active,
                        focusStartedAt = resp.started_at,
                        gamingMode = resp.gaming_mode,
                        powerWarnings = resp.power_warnings,
                    ))
                }
                val warnSuffix = resp.power_warnings.firstOrNull()?.let { " · $it" }.orEmpty()
                _toastMessage.value = if (resp.focus_mode) {
                    if (strings().isVietnamese) {
                        "Đã bật Focus Mode — Giữ PC luôn thức$warnSuffix"
                    } else {
                        "Focus Mode enabled — Keeping PC awake$warnSuffix"
                    }
                } else {
                    if (strings().isVietnamese) "Đã tắt Focus Mode trên PC" else "Focus Mode disabled on PC"
                }
            } catch (e: ApiException.Unauthorized) {
                markTokenExpired(pcId, e.message)
            } catch (e: Exception) {
                _toastMessage.value = e.message
            } finally {
                setBusyAction(busyKey, false)
            }
        }
    }

    fun setFocusOverlay(pcId: String, enabled: Boolean) {
        scope.launch {
            val st = _pcStates.value[pcId] ?: return@launch
            val profile = st.profile
            val base = resolveReachableBaseUrl(profile)
            if (base.isBlank() || !profile.hasValidToken) return@launch
            runCatching { apiClient.setFocusOverlay(base, profile.accessToken, enabled) }
                .onSuccess { resp ->
                    _pcStates.update { map ->
                        val cur = map[pcId] ?: return@update map
                        map + (pcId to cur.copy(
                            focusMode = resp.focus_mode,
                            blackOverlayActive = resp.black_overlay_active,
                            powerWarnings = resp.power_warnings,
                        ))
                    }
                    _toastMessage.value = if (resp.black_overlay_active) {
                        if (strings().isVietnamese) "Đã bật màn hình đen chống chói trên PC" else "PC Black Overlay enabled"
                    } else {
                        if (strings().isVietnamese) "Đã tắt màn hình đen PC" else "PC Black Overlay disabled"
                    }
                }
                .onFailure { err ->
                    if (err is ApiException.Unauthorized) markTokenExpired(pcId, err.message)
                    else _toastMessage.value = err.message
                }
        }
    }

    fun turnOffHostDisplay(pcId: String) {
        setFocusOverlay(pcId, true)
    }

    suspend fun checkHostUpdate(pcId: String, refresh: Boolean = true): Result<HostUpdateInfoResponse> {
        val st = _pcStates.value[pcId]
            ?: return Result.failure(IllegalStateException("PC not found"))
        val profile = st.profile
        val base = resolveReachableBaseUrl(profile)
        if (base.isBlank() || !profile.hasValidToken) {
            return Result.failure(
                IllegalStateException(
                    if (strings().isVietnamese) "PC chưa được ghép đôi." else "PC is not paired."
                )
            )
        }
        val busyKey = "host_update_check:$pcId"
        setBusyAction(busyKey, true)
        return try {
            val info = apiClient.checkHostUpdate(base, profile.accessToken, refresh)
            _pcStates.update { map ->
                val cur = map[pcId] ?: return@update map
                map + (pcId to cur.copy(
                    agentVersion = info.current_version.ifBlank { cur.agentVersion },
                    hostUpdateInfo = info,
                    hostUpdateStatus = info.state,
                    hostUpdateMessage = info.error ?: info.message.takeIf { it.isNotBlank() },
                ))
            }
            Result.success(info)
        } catch (e: ApiException.Unauthorized) {
            markTokenExpired(pcId, e.message)
            Result.failure(e)
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            setBusyAction(busyKey, false)
        }
    }

    suspend fun applyHostUpdate(pcId: String, force: Boolean = false): Result<HostUpdateApplyResponse> {
        val st = _pcStates.value[pcId]
            ?: return Result.failure(IllegalStateException("PC not found"))
        val profile = st.profile
        val base = resolveReachableBaseUrl(profile)
        if (base.isBlank() || !profile.hasValidToken) {
            return Result.failure(
                IllegalStateException(
                    if (strings().isVietnamese) "PC chưa được ghép đôi." else "PC is not paired."
                )
            )
        }
        val oldVersion = st.agentVersion.ifBlank { st.hostUpdateInfo?.current_version.orEmpty() }
        val busyKey = "host_update_apply:$pcId"
        setBusyAction(busyKey, true)
        return try {
            val resp = apiClient.applyHostUpdate(base, profile.accessToken, force)
            if (resp.requires_force) {
                return Result.success(resp)
            }
            _pcStates.update { map ->
                val cur = map[pcId] ?: return@update map
                map + (pcId to cur.copy(
                    hostUpdateStatus = resp.status.ifBlank { "downloading" },
                    hostUpdateMessage = resp.message.takeIf { it.isNotBlank() } ?: resp.error,
                ))
            }
            if (resp.status == "downloading" || resp.status == "installing" || resp.status == "restarting") {
                watchHostRestartAfterUpdate(pcId, base, oldVersion, resp.target_version)
            }
            Result.success(resp)
        } catch (e: ApiException.Unauthorized) {
            markTokenExpired(pcId, e.message)
            Result.failure(e)
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            setBusyAction(busyKey, false)
        }
    }

    private fun watchHostRestartAfterUpdate(
        pcId: String,
        baseUrl: String,
        oldVersion: String,
        targetVersion: String,
    ) {
        scope.launch {
            var sawOffline = false
            // Poll up to ~60s (30 iterations x 2s) waiting for download + installer restart
            for (attempt in 1..30) {
                delay(2_000L)
                val curStatus = _pcStates.value[pcId]?.hostUpdateStatus
                if (curStatus == "error") return@launch
                val probe = runCatching { apiClient.health(baseUrl, 1_500L) }.getOrNull()
                if (probe == null) {
                    sawOffline = true
                    _pcStates.update { map ->
                        val cur = map[pcId] ?: return@update map
                        map + (pcId to cur.copy(
                            isOnline = false,
                            hostUpdateStatus = "restarting",
                            hostUpdateMessage = if (strings().isVietnamese) {
                                "PC Agent đang khởi động lại lên v$targetVersion..."
                            } else {
                                "PC Agent restarting into v$targetVersion..."
                            },
                        ))
                    }
                    continue
                }
                val newVer = probe.first.agent_version
                val versionChanged = newVer.isNotBlank() && oldVersion.isNotBlank() && newVer != oldVersion
                if (versionChanged || (sawOffline && attempt >= 3)) {
                    _pcStates.update { map ->
                        val cur = map[pcId] ?: return@update map
                        map + (pcId to cur.copy(
                            isOnline = true,
                            latencyMs = probe.second,
                            agentVersion = newVer.ifBlank { targetVersion },
                            agyVersion = probe.first.agy_version,
                            focusMode = probe.first.focus_mode,
                            blackOverlayActive = probe.first.black_overlay_active,
                            powerWarnings = probe.first.power_warnings,
                            gamingMode = probe.first.gaming_mode,
                            hostUpdateStatus = "idle",
                            hostUpdateInfo = null,
                            hostUpdateMessage = null,
                        ))
                    }
                    refreshPcWorkspace(pcId, autoConnectSessions = false)
                    reconnectSocketsForPc(pcId, baseUrl)
                    val verLabel = newVer.ifBlank { targetVersion }
                    _toastMessage.value = if (strings().isVietnamese) {
                        "Đã cập nhật PC Host lên v$verLabel thành công!"
                    } else {
                        "PC Host updated to v$verLabel!"
                    }
                    return@launch
                }
            }
        }
    }

    private fun rebuildPendingAlerts() {
        val alerts = _sessionStates.value.values.mapNotNull { st ->
            val appr = st.pendingApproval ?: return@mapNotNull null
            CrossPcAlert(
                pcId = st.key.pcId,
                pcName = _pcStates.value[st.key.pcId]?.profile?.displayName ?: st.pcName,
                sessionId = st.key.sessionId,
                projectName = st.projectName,
                approval = appr,
            )
        }
        _pendingApprovals.value = alerts
    }

    private fun syncDefaultProjectForPc(pcId: String) {
        val pc = _pcStates.value[pcId] ?: return
        val preferredProj = pc.profile.preferredProjectId
        val chosenProj = pc.projects.firstOrNull { it.id == preferredProj }?.id
            ?: pc.projects.firstOrNull()?.id
        if (_activePcId.value == pcId) {
            if (_activeProjectId.value == null || pc.projects.none { it.id == _activeProjectId.value }) {
                _activeProjectId.value = chosenProj
            }
            _activeProjectId.value?.let { refreshProjectContext(pcId, it) }
        }
    }

    private fun markTokenExpired(pcId: String, reason: String?) {
        _pcStates.update { map ->
            val cur = map[pcId] ?: return@update map
            map + (pcId to cur.copy(tokenExpired = true, isLoading = false, lastError = reason))
        }
    }

    private fun syncForegroundServiceState() {
        val enabled = _settings.value.backgroundServiceEnabled
        val hasOnlineWs = wsClients.isNotEmpty() || pcEventClients.isNotEmpty()
        val shouldRun = enabled && (hasOnlineWs || _powerSaveSleeping.value)
        if (shouldRun) {
            monitorServiceRequested.set(true)
            AgentMonitorService.syncRunningState(appContext, true)
        } else if (monitorServiceRequested.getAndSet(false)) {
            AgentMonitorService.syncRunningState(appContext, false)
        }
    }

    fun pauseBackgroundSocketsForPowerSave() {
        val hasRunning = _sessionStates.value.values.any { it.isRunning } ||
            _pcStates.value.values.any { it.runningSessionsCount > 0 }
        if (hasRunning || _pendingApprovals.value.isNotEmpty()) return
        _powerSaveSleeping.value = true
        pcEventJobs.values.forEach { it.cancel() }
        pcEventJobs.clear()
        pcEventClients.values.forEach { it.close() }
        pcEventClients.clear()
        wsJobs.values.forEach { it.cancel() }
        wsJobs.clear()
        wsClients.values.forEach { it.close() }
        wsClients.clear()
        syncForegroundServiceState()
    }

    fun resumeBackgroundSocketsAfterPowerSave() {
        if (_powerSaveSleeping.getAndUpdate { false }) {
            onAppForegrounded()
            syncForegroundServiceState()
        }
    }

    suspend fun updatePushSettings(
        enabled: Boolean,
        endpoint: String,
        authToken: String,
        distributorPackage: String = _settings.value.pushDistributorPackage,
        adaptiveBatteryEnabled: Boolean = _settings.value.adaptiveBatteryEnabled,
    ) {
        val cleanEndpoint = endpoint.trim()
        val cleanToken = authToken.trim()
        withContext(Dispatchers.IO) {
            prefs.updateSettings {
                it.copy(
                    pushEnabled = enabled,
                    pushEndpoint = cleanEndpoint,
                    pushAuthToken = cleanToken,
                    pushDistributorPackage = distributorPackage.trim(),
                    adaptiveBatteryEnabled = adaptiveBatteryEnabled,
                )
            }
        }
        _settings.update {
            it.copy(
                pushEnabled = enabled,
                pushEndpoint = cleanEndpoint,
                pushAuthToken = cleanToken,
                pushDistributorPackage = distributorPackage.trim(),
                adaptiveBatteryEnabled = adaptiveBatteryEnabled,
            )
        }
    }

    suspend fun onUnifiedPushEndpointReceived(endpoint: String) {
        val cur = _settings.value
        updatePushSettings(
            enabled = true,
            endpoint = endpoint,
            authToken = cur.pushAuthToken,
            distributorPackage = cur.pushDistributorPackage,
            adaptiveBatteryEnabled = cur.adaptiveBatteryEnabled,
        )
        syncPushSubscriptionToAllPcs()
    }

    suspend fun onUnifiedPushUnregistered() {
        val cur = _settings.value
        updatePushSettings(
            enabled = false,
            endpoint = "",
            authToken = "",
            distributorPackage = "",
            adaptiveBatteryEnabled = cur.adaptiveBatteryEnabled,
        )
    }

    suspend fun syncPushSubscriptionToPc(pcId: String): Result<Unit> = withContext(Dispatchers.IO) {
        val st = _settings.value
        if (!st.pushEnabled || !PushWakeupManager.isValidPushEndpoint(st.pushEndpoint)) {
            return@withContext Result.failure(IllegalArgumentException(strings().errInvalidUrl))
        }
        val pc = _pcStates.value[pcId]?.profile
            ?: prefs.getProfilesOnce().firstOrNull { it.id == pcId }
            ?: return@withContext Result.failure(IllegalStateException(strings().errPcNotFound))
        if (!pc.hasValidToken) {
            return@withContext Result.failure(IllegalStateException(strings().errTokenExpired))
        }
        val base = resolveReachableBaseUrl(pc).ifBlank { pc.activeBaseUrl }
        if (base.isBlank()) {
            return@withContext Result.failure(IllegalStateException(strings().errCannotConnectPc))
        }
        runCatching {
            val resp = apiClient.registerPushSubscription(
                baseUrl = base,
                token = pc.accessToken,
                request = PushSubscriptionRequest(
                    channel = "unified_push",
                    endpoint = st.pushEndpoint,
                    auth_token = st.pushAuthToken.takeIf { it.isNotBlank() },
                    device_name = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
                ),
            )
            if (resp.pc_fingerprint.isNotBlank() && resp.pc_fingerprint != pc.pcFingerprint) {
                val updated = pc.copy(pcFingerprint = resp.pc_fingerprint)
                prefs.upsertProfile(updated)
                _pcStates.update { map ->
                    val cur = map[pcId] ?: return@update map
                    map + (pcId to cur.copy(profile = updated))
                }
            }
        }
    }

    suspend fun syncPushSubscriptionToAllPcs(): Int {
        val profiles = prefs.getProfilesOnce().filter { it.hasValidToken }
        var okCount = 0
        for (p in profiles) {
            if (syncPushSubscriptionToPc(p.id).isSuccess) okCount++
        }
        return okCount
    }

    suspend fun sendTestPush(pcId: String): Result<PushTestResponse> = withContext(Dispatchers.IO) {
        val pc = _pcStates.value[pcId]?.profile
            ?: prefs.getProfilesOnce().firstOrNull { it.id == pcId }
            ?: return@withContext Result.failure(IllegalStateException(strings().errPcNotFound))
        val base = resolveReachableBaseUrl(pc).ifBlank { pc.activeBaseUrl }
        if (base.isBlank() || !pc.hasValidToken) {
            return@withContext Result.failure(IllegalStateException(strings().errCannotConnectPc))
        }
        runCatching { apiClient.sendTestPush(base, pc.accessToken) }
    }

    suspend fun handlePushWakeup(envelope: ZeroPayloadEnvelope) {
        _powerSaveSleeping.value = false
        tunnelBridge.notifyNetworkChanged()
        val profiles = prefs.getProfilesOnce().filter { it.hasValidToken }
        val targetProfile = profiles.firstOrNull { p ->
            envelope.pc_fp.isNotBlank() && p.pcFingerprint.equals(envelope.pc_fp, ignoreCase = true)
        } ?: profiles.singleOrNull()
        if (targetProfile == null) return

        if (resolveReachableBaseUrl(targetProfile).isBlank() || _pcStates.value[targetProfile.id]?.isOnline != true) {
            probeSavedPcsFailover(_networkKind.value)
        }
        val base = resolveReachableBaseUrl(_pcStates.value[targetProfile.id]?.profile ?: targetProfile)
            .ifBlank { targetProfile.activeBaseUrl }
        val st = strings()
        val sessions = if (base.isNotBlank()) {
            runCatching { apiClient.getSessions(base, targetProfile.accessToken).sessions }.getOrNull()
        } else null
        val matchedSess = sessions?.firstOrNull {
            envelope.session_id.isNotBlank() && it.id == envelope.session_id
        } ?: sessions?.firstOrNull { it.pending_approval != null }

        when (envelope.kind) {
            "approval_required" -> {
                val pendingObj = matchedSess?.pending_approval
                val parsed = pendingObj?.let { WsProtocol.parseObject(it) as? WsEvent.ApprovalRequired }
                if (matchedSess != null && parsed != null) {
                    ApprovalNotifier.showApprovalNotification(
                        context = appContext,
                        alert = CrossPcAlert(
                            pcId = targetProfile.id,
                            pcName = targetProfile.displayName,
                            sessionId = matchedSess.id,
                            projectName = matchedSess.project_name.ifBlank { matchedSess.project_id },
                            approval = parsed,
                        ),
                        withSound = _settings.value.soundOnApproval,
                        withVibration = _settings.value.vibrateOnApproval,
                        strings = st,
                        providerId = envelope.provider,
                    )
                } else {
                    ApprovalNotifier.notifyPushAttention(
                        context = appContext,
                        pcName = targetProfile.displayName,
                        title = st.approvalDefaultTitle,
                        body = if (st.isVietnamese) "Phiên đang chờ xác nhận trên PC." else "A session needs your approval on PC.",
                        pcId = targetProfile.id,
                        sessionId = envelope.session_id,
                        providerId = envelope.provider,
                        highPriority = true,
                        vibrate = _settings.value.vibrateOnApproval,
                        strings = st,
                    )
                }
            }
            "turn_complete" -> {
                ApprovalNotifier.notifyTurnComplete(
                    context = appContext,
                    pcName = targetProfile.displayName,
                    projectName = matchedSess?.project_name?.ifBlank { matchedSess.project_id } ?: "Workspace",
                    vibrate = _settings.value.vibrateOnComplete,
                    strings = st,
                    pcId = targetProfile.id,
                    sessionId = matchedSess?.id ?: envelope.session_id,
                    conversationId = matchedSess?.id ?: envelope.session_id,
                    projectId = matchedSess?.project_id.orEmpty(),
                    title = matchedSess?.title.orEmpty(),
                    providerId = matchedSess?.provider ?: envelope.provider,
                )
            }
            "session_error" -> {
                ApprovalNotifier.notifyPushAttention(
                    context = appContext,
                    pcName = targetProfile.displayName,
                    title = if (st.isVietnamese) "Phiên gặp lỗi" else "Session error",
                    body = matchedSess?.title?.takeIf { it.isNotBlank() }
                        ?: if (st.isVietnamese) "Mở ứng dụng để kiểm tra chi tiết." else "Open app to inspect details.",
                    pcId = targetProfile.id,
                    sessionId = envelope.session_id,
                    providerId = envelope.provider,
                    highPriority = true,
                    vibrate = _settings.value.vibrateOnApproval,
                    strings = st,
                )
            }
            "quota_near_limit" -> {
                ApprovalNotifier.notifyPushAttention(
                    context = appContext,
                    pcName = targetProfile.displayName,
                    title = if (st.isVietnamese) "Hạn mức CLI sắp chạm ngưỡng" else "CLI quota near limit",
                    body = if (st.isVietnamese) "Mở mục Hạn mức để kiểm tra và tạm dừng phiên nếu cần." else "Open Quota to review active sessions.",
                    pcId = targetProfile.id,
                    providerId = envelope.provider,
                    strings = st,
                )
            }
            "schedule_attention" -> {
                ApprovalNotifier.notifyPushAttention(
                    context = appContext,
                    pcName = targetProfile.displayName,
                    title = if (st.isVietnamese) "Tác vụ định kỳ cần chú ý" else "Scheduled task needs attention",
                    body = if (st.isVietnamese) "Mở ứng dụng để xem kết quả chạy lịch." else "Open app to review scheduled run.",
                    pcId = targetProfile.id,
                    sessionId = envelope.session_id,
                    providerId = envelope.provider,
                    highPriority = true,
                    strings = st,
                )
            }
            "test_wakeup" -> {
                ApprovalNotifier.notifyPushAttention(
                    context = appContext,
                    pcName = targetProfile.displayName,
                    title = if (st.isVietnamese) "Push Zero-Payload hoạt động" else "Zero-Payload Push OK",
                    body = if (st.isVietnamese) "Đã đánh thức thiết bị thành công (0 byte mã nguồn)." else "Device wakeup verified (0 bytes of source code).",
                    pcId = targetProfile.id,
                    providerId = envelope.provider,
                    strings = st,
                )
            }
        }
    }

    fun consumeUnsentPromptRestore(key: SessionKey) {
        _sessionStates.update { map ->
            val cur = map[key] ?: return@update map
            map + (key to cur.copy(unsentPromptRestore = null))
        }
    }

    fun dismissWrapUpCard(key: SessionKey) {
        _sessionStates.update { map ->
            val cur = map[key] ?: return@update map
            map + (key to cur.copy(wrapUpCard = null))
        }
    }

    fun sendAsideQuery(
        key: SessionKey,
        question: String,
        anchorMessageId: String? = null,
        anchorSnippet: String? = null,
        simpleMode: Boolean = true,
        breakDown: Boolean = false,
    ) {
        val q = question.trim()
        if (q.isEmpty()) return
        scope.launch {
            val pc = _pcStates.value[key.pcId] ?: return@launch
            val baseUrl = resolveReachableBaseUrl(pc.profile)
            if (baseUrl.isBlank()) return@launch
            runCatching {
                apiClient.sendAside(
                    baseUrl = baseUrl,
                    token = pc.profile.accessToken,
                    sessionId = key.sessionId,
                    req = AsideQueryRequest(
                        anchor_message_id = anchorMessageId,
                        anchor_snippet = anchorSnippet,
                        question = q,
                        simple_mode = simpleMode,
                        break_down = breakDown,
                    ),
                )
            }.onSuccess { resp ->
                _sessionStates.update { map ->
                    val cur = map[key] ?: return@update map
                    val exists = cur.asides.any { it.aside_id == resp.aside.aside_id }
                    val next = if (exists) cur.asides else cur.asides + resp.aside
                    map + (key to cur.copy(asides = next))
                }
            }.onFailure { err ->
                _toastMessage.value = err.message ?: "Side chat failed"
            }
        }
    }

    fun loadAsides(key: SessionKey) {
        scope.launch {
            val pc = _pcStates.value[key.pcId] ?: return@launch
            val baseUrl = resolveReachableBaseUrl(pc.profile)
            if (baseUrl.isBlank()) return@launch
            runCatching {
                apiClient.listAsides(baseUrl, pc.profile.accessToken, key.sessionId)
            }.onSuccess { resp ->
                _sessionStates.update { map ->
                    val cur = map[key] ?: return@update map
                    map + (key to cur.copy(asides = resp.asides))
                }
            }
        }
    }

    fun steerSession(key: SessionKey, text: String, mode: String = "next_stop") {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        val ws = wsClients[key]
        if (ws != null && ws.connectionState.value == WsConnectionState.ONLINE && ws.sendSteer(trimmed, mode)) {
            return
        }
        scope.launch {
            val pc = _pcStates.value[key.pcId] ?: return@launch
            val baseUrl = resolveReachableBaseUrl(pc.profile)
            if (baseUrl.isBlank()) return@launch
            runCatching {
                apiClient.steerSession(
                    baseUrl,
                    pc.profile.accessToken,
                    key.sessionId,
                    SteerRequest(action = "steer", text = trimmed, mode = mode),
                )
            }
        }
    }

    fun withdrawSteer(key: SessionKey, steerId: String) {
        val ws = wsClients[key]
        if (ws != null && ws.connectionState.value == WsConnectionState.ONLINE && ws.sendSteerWithdraw(steerId)) {
            return
        }
        scope.launch {
            val pc = _pcStates.value[key.pcId] ?: return@launch
            val baseUrl = resolveReachableBaseUrl(pc.profile)
            if (baseUrl.isBlank()) return@launch
            runCatching {
                apiClient.steerSession(
                    baseUrl,
                    pc.profile.accessToken,
                    key.sessionId,
                    SteerRequest(action = "withdraw", steer_id = steerId),
                )
            }
        }
    }

    fun sendSteerNow(key: SessionKey, steerId: String) {
        val ws = wsClients[key]
        if (ws != null && ws.connectionState.value == WsConnectionState.ONLINE && ws.sendSteerSendNow(steerId)) {
            return
        }
        scope.launch {
            val pc = _pcStates.value[key.pcId] ?: return@launch
            val baseUrl = resolveReachableBaseUrl(pc.profile)
            if (baseUrl.isBlank()) return@launch
            runCatching {
                apiClient.steerSession(
                    baseUrl,
                    pc.profile.accessToken,
                    key.sessionId,
                    SteerRequest(action = "send_now", steer_id = steerId),
                )
            }
        }
    }

    fun queueAction(
        key: SessionKey,
        action: String,
        text: String? = null,
        queueId: String? = null,
        direction: String? = null,
    ) {
        val wsType = "queue_$action"
        val ws = wsClients[key]
        if (ws != null && ws.connectionState.value == WsConnectionState.ONLINE &&
            ws.sendQueueAction(wsType, text, queueId, direction)
        ) {
            return
        }
        scope.launch {
            val pc = _pcStates.value[key.pcId] ?: return@launch
            val baseUrl = resolveReachableBaseUrl(pc.profile)
            if (baseUrl.isBlank()) return@launch
            runCatching {
                apiClient.steerSession(
                    baseUrl,
                    pc.profile.accessToken,
                    key.sessionId,
                    SteerRequest(
                        action = wsType,
                        text = text,
                        queue_id = queueId,
                        direction = direction,
                    ),
                )
            }
        }
    }

    fun forkSessionAtTurn(
        key: SessionKey,
        turnIndex: Int,
        targetProvider: String? = null,
        useWorktree: Boolean = false,
    ) {
        scope.launch {
            val pc = _pcStates.value[key.pcId] ?: return@launch
            val baseUrl = resolveReachableBaseUrl(pc.profile)
            if (baseUrl.isBlank()) return@launch
            runCatching {
                apiClient.forkSession(
                    baseUrl = baseUrl,
                    token = pc.profile.accessToken,
                    sessionId = key.sessionId,
                    req = ForkSessionRequest(
                        turn_index = turnIndex,
                        target_provider = targetProvider,
                        use_worktree = useWorktree,
                    ),
                )
            }.onSuccess { forked ->
                refreshConversations(key.pcId, force = false)
                val summary = SessionSummaryDto(
                    id = forked.session_id,
                    project_id = forked.project_id,
                    project_name = _sessionStates.value[key]?.projectName ?: forked.project_id,
                    model = forked.model,
                    mode = forked.mode,
                    title = forked.title,
                    status = forked.status.ifBlank { "idle" },
                    provider = forked.provider.ifBlank { AiProvider.ANTIGRAVITY.id },
                )
                ensureSessionSocketConnected(key.pcId, summary)
                _activeSessionKey.value = SessionKey(key.pcId, forked.session_id)
                _toastMessage.value = "Forked turn #${turnIndex + 1} -> ${forked.provider} (${forked.carry_bytes} B)"
            }.onFailure { err ->
                _toastMessage.value = err.message ?: "Fork failed"
            }
        }
    }

    fun shutdown() {
        searchJob?.cancel()
        scanJob?.cancel()
        nsdJob?.cancel()
        networkJob?.cancel()
        pairV2Job?.cancel()
        wsClients.values.forEach { runCatching { it.close() } }
        wsClients.clear()
        pcEventClients.values.forEach { runCatching { it.close() } }
        pcEventClients.clear()
        scope.cancel()
    }

    fun refreshSmartRun(pcId: String, projectId: String) {
        scope.launch {
            val profile = _pcStates.value[pcId]?.profile ?: return@launch
            val base = resolveReachableBaseUrl(profile)
            runCatching { apiClient.getSmartRunContract(base, profile.accessToken, projectId) }
                .onSuccess { _smartRunContract.value = it }
            runCatching { apiClient.listSmartRunRuns(base, profile.accessToken, projectId) }
                .onSuccess { _smartRunRuns.value = it.runs }
        }
    }

    fun startSmartRun(pcId: String, projectId: String, stepId: String) {
        scope.launch {
            val profile = _pcStates.value[pcId]?.profile ?: return@launch
            val base = resolveReachableBaseUrl(profile)
            runCatching { apiClient.startSmartRun(base, profile.accessToken, projectId, stepId) }
                .onSuccess { res ->
                    taskTerminalController.startSmartRunStream(base, profile.accessToken, res.run)
                    runCatching { apiClient.listSmartRunRuns(base, profile.accessToken, projectId) }
                        .onSuccess { _smartRunRuns.value = it.runs }
                }
                .onFailure { _toastMessage.value = it.message ?: "Smart Run failed" }
        }
    }

    fun stopSmartRun(pcId: String, runId: String) {
        scope.launch {
            val profile = _pcStates.value[pcId]?.profile ?: return@launch
            val base = resolveReachableBaseUrl(profile)
            runCatching { apiClient.stopSmartRun(base, profile.accessToken, runId) }
                .onSuccess { _toastMessage.value = "Stopped ${it.run.label}" }
        }
    }

    fun restartSmartRun(pcId: String, runId: String) {
        scope.launch {
            val profile = _pcStates.value[pcId]?.profile ?: return@launch
            val base = resolveReachableBaseUrl(profile)
            runCatching { apiClient.restartSmartRun(base, profile.accessToken, runId) }
                .onSuccess { res ->
                    taskTerminalController.startSmartRunStream(base, profile.accessToken, res.run)
                }
        }
    }

    fun sendSmartRunStdin(pcId: String, runId: String, input: String) {
        taskTerminalController.sendSmartRunStdin(input)
        scope.launch {
            val profile = _pcStates.value[pcId]?.profile ?: return@launch
            val base = resolveReachableBaseUrl(profile)
            runCatching { apiClient.sendSmartRunStdin(base, profile.accessToken, runId, input) }
        }
    }

    fun refreshTerminals(pcId: String, projectId: String) {
        scope.launch {
            val profile = _pcStates.value[pcId]?.profile ?: return@launch
            val base = resolveReachableBaseUrl(profile)
            runCatching { apiClient.listTerminals(base, profile.accessToken, projectId) }
                .onSuccess { _projectTerminals.value = it.terminals }
        }
    }

    fun openTerminal(pcId: String, projectId: String, title: String? = null) {
        scope.launch {
            val profile = _pcStates.value[pcId]?.profile ?: return@launch
            val base = resolveReachableBaseUrl(profile)
            runCatching { apiClient.openTerminal(base, profile.accessToken, projectId, title) }
                .onSuccess { res ->
                    _projectTerminals.update { it + res.terminal }
                    taskTerminalController.connectTerminalStream(base, profile.accessToken, res.terminal)
                }
                .onFailure { _toastMessage.value = it.message ?: "Failed opening terminal" }
        }
    }

    fun connectTerminal(pcId: String, terminal: TerminalSummaryDto) {
        val profile = _pcStates.value[pcId]?.profile ?: return
        val base = resolveReachableBaseUrl(profile)
        taskTerminalController.connectTerminalStream(base, profile.accessToken, terminal)
    }

    fun sendTerminalCommand(pcId: String, terminalId: String, command: String) {
        taskTerminalController.sendTerminalCommand(command)
        scope.launch {
            val profile = _pcStates.value[pcId]?.profile ?: return@launch
            val base = resolveReachableBaseUrl(profile)
            runCatching {
                apiClient.sendTerminalInput(base, profile.accessToken, terminalId, TerminalInputRequest(command = command))
            }
        }
    }

    fun closeTerminal(pcId: String, projectId: String, terminalId: String) {
        scope.launch {
            val profile = _pcStates.value[pcId]?.profile ?: return@launch
            val base = resolveReachableBaseUrl(profile)
            runCatching { apiClient.closeTerminal(base, profile.accessToken, terminalId) }
                .onSuccess { refreshTerminals(pcId, projectId) }
        }
    }

    fun fetchTerminalSnippet(pcId: String, terminalId: String, onLoaded: (String) -> Unit) {
        scope.launch {
            val profile = _pcStates.value[pcId]?.profile ?: return@launch
            val base = resolveReachableBaseUrl(profile)
            runCatching { apiClient.getTerminalBuffer(base, profile.accessToken, terminalId, 0L) }
                .onSuccess { buf ->
                    val clipped = buf.output.takeLast(1800).trim()
                    onLoaded(clipped)
                }
        }
    }

    fun refreshSchedules(pcId: String) {
        scope.launch {
            val profile = _pcStates.value[pcId]?.profile ?: return@launch
            val base = resolveReachableBaseUrl(profile)
            runCatching { apiClient.listSchedules(base, profile.accessToken) }
                .onSuccess {
                    _schedules.value = it.schedules
                    _engineHolds.value = it.holds
                }
        }
    }

    fun createSchedule(pcId: String, req: CreateScheduleRequest) {
        scope.launch {
            val profile = _pcStates.value[pcId]?.profile ?: return@launch
            val base = resolveReachableBaseUrl(profile)
            runCatching { apiClient.createSchedule(base, profile.accessToken, req) }
                .onSuccess { refreshSchedules(pcId) }
                .onFailure { _toastMessage.value = it.message ?: "Failed creating schedule" }
        }
    }

    fun toggleSchedule(pcId: String, id: String, enabled: Boolean) {
        scope.launch {
            val profile = _pcStates.value[pcId]?.profile ?: return@launch
            val base = resolveReachableBaseUrl(profile)
            runCatching { apiClient.patchSchedule(base, profile.accessToken, id, PatchScheduleRequest(enabled = enabled)) }
                .onSuccess { refreshSchedules(pcId) }
        }
    }

    fun runScheduleNow(pcId: String, id: String) {
        scope.launch {
            val profile = _pcStates.value[pcId]?.profile ?: return@launch
            val base = resolveReachableBaseUrl(profile)
            runCatching { apiClient.runScheduleNow(base, profile.accessToken, id) }
                .onSuccess {
                    _toastMessage.value = "Triggered schedule"
                    refreshSchedules(pcId)
                }
                .onFailure { _toastMessage.value = it.message ?: "Failed running schedule" }
        }
    }

    fun deleteSchedule(pcId: String, id: String) {
        scope.launch {
            val profile = _pcStates.value[pcId]?.profile ?: return@launch
            val base = resolveReachableBaseUrl(profile)
            runCatching { apiClient.deleteSchedule(base, profile.accessToken, id) }
                .onSuccess { refreshSchedules(pcId) }
        }
    }

    fun clearEngineHold(pcId: String, provider: String) {
        scope.launch {
            val profile = _pcStates.value[pcId]?.profile ?: return@launch
            val base = resolveReachableBaseUrl(profile)
            runCatching { apiClient.clearEngineHold(base, profile.accessToken, provider) }
                .onSuccess { refreshSchedules(pcId) }
        }
    }

    fun sendPeerMessage(pcId: String, fromSessionId: String, toSessionId: String, message: String) {
        scope.launch {
            val profile = _pcStates.value[pcId]?.profile ?: return@launch
            val base = resolveReachableBaseUrl(profile)
            runCatching {
                apiClient.sendPeerMessage(base, profile.accessToken, fromSessionId, PeerMessageRequest(toSessionId, message))
            }.onSuccess {
                _toastMessage.value = "Sent message to $toSessionId"
            }.onFailure {
                _toastMessage.value = it.message ?: "Peer message blocked"
            }
        }
    }

    fun searchHistoryAcrossClis(pcId: String?, query: String, providerFilter: String? = null) {
        searchJob?.cancel()
        val trimmed = query.trim()
        if (pcId == null || trimmed.length < 2) {
            _searchHits.value = emptyList()
            _searchDurationMs.value = 0L
            return
        }
        searchJob = scope.launch {
            delay(100)
            val profile = _pcStates.value[pcId]?.profile ?: return@launch
            val base = resolveReachableBaseUrl(profile)
            runCatching {
                apiClient.searchConversations(base, profile.accessToken, trimmed, providerFilter, 25, "android_$pcId")
            }.onSuccess { resp ->
                if (!resp.cancelled) {
                    _searchHits.value = resp.hits
                    _searchDurationMs.value = resp.duration_ms
                }
            }
        }
    }

    fun refreshProviderProxy(pcId: String) {
        scope.launch {
            val profile = _pcStates.value[pcId]?.profile ?: return@launch
            val base = resolveReachableBaseUrl(profile)
            runCatching { apiClient.getProviderProxy(base, profile.accessToken) }
                .onSuccess { _providerProxyStatus.value = it.proxy }
        }
    }

    fun configureProviderProxy(
        pcId: String,
        enabled: Boolean,
        upstreamUrl: String,
        modelOverride: String?,
        apiKey: String?,
    ) {
        scope.launch {
            val profile = _pcStates.value[pcId]?.profile ?: return@launch
            val base = resolveReachableBaseUrl(profile)
            runCatching {
                apiClient.configureProviderProxy(
                    base,
                    profile.accessToken,
                    ConfigureProviderProxyRequest(
                        enabled = enabled,
                        upstream_url = upstreamUrl,
                        model_override = modelOverride?.ifBlank { null },
                        api_key = apiKey?.ifBlank { null },
                        allow_insecure_http_remote = false,
                    ),
                )
            }.onSuccess {
                _providerProxyStatus.value = it.proxy
                _toastMessage.value = if (it.proxy.enabled) "Proxy enabled" else "Proxy disabled"
            }.onFailure {
                _toastMessage.value = it.message ?: "Proxy config rejected"
            }
        }
    }

    private fun resolveReachableBaseUrl(profile: PcProfile): String =
        PcFleetStore.resolveReachableBaseUrl(profile, _pcStates.value, _scanState.value)

    private fun normalizeBaseUrl(raw: String): String? =
        PcFleetStore.normalizeBaseUrl(raw)

    companion object {
        fun finalizeStreamingItems(
            items: List<ChatItem>,
            nowMs: Long = System.currentTimeMillis(),
            computeDuration: Boolean = true,
        ): List<ChatItem> = SessionStreamStore.finalizeStreamingItems(items, nowMs, computeDuration)

        fun applyCoalescedDeltas(
            existing: List<ChatItem>,
            thoughtChunk: String,
            textChunk: String,
            nowMs: Long = System.currentTimeMillis(),
        ): List<ChatItem> = SessionStreamStore.applyCoalescedDeltas(existing, thoughtChunk, textChunk, nowMs)

        fun buildChatItemsFromEvents(
            events: List<WsEvent>,
            imageAttachedLabel: String = "[Image]",
        ): List<ChatItem> = SessionStreamStore.buildChatItemsFromEvents(events, imageAttachedLabel)
    }
}
