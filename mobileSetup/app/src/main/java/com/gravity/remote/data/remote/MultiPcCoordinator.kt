package com.gravity.remote.data.remote

import android.content.Context
import com.gravity.remote.data.local.AppPreferencesRepository
import com.gravity.remote.data.local.ConversationCacheRepository
import com.gravity.remote.data.model.AgentMode
import com.gravity.remote.data.model.AppLanguage
import com.gravity.remote.data.model.AppSettings
import com.gravity.remote.data.model.ChatItem
import com.gravity.remote.data.model.ConversationDto
import com.gravity.remote.data.model.ConversationRecord
import com.gravity.remote.data.model.CreateProjectRequest
import com.gravity.remote.data.model.CrossPcAlert
import com.gravity.remote.data.model.DesktopProjectDto
import com.gravity.remote.data.model.DiscoveredPc
import com.gravity.remote.data.model.FileTreeEntryDto
import com.gravity.remote.data.model.ModelInfoDto
import com.gravity.remote.data.model.PairedDeviceDto
import com.gravity.remote.data.model.PatchProjectRequest
import com.gravity.remote.data.model.PcProfile
import com.gravity.remote.data.model.ProjectCapabilitiesResponse
import com.gravity.remote.data.model.ProjectDiffResponse
import com.gravity.remote.data.model.ProjectDto
import com.gravity.remote.data.model.ProjectFileResponse
import com.gravity.remote.data.model.PromptImageAttachment
import com.gravity.remote.data.model.SessionSummaryDto
import com.gravity.remote.data.model.ThemePreference
import com.gravity.remote.data.model.UsageResponse
import com.gravity.remote.data.model.WsEvent
import com.gravity.remote.data.model.WsProtocol
import com.gravity.remote.discovery.LanScanSnapshot
import com.gravity.remote.discovery.LanScanner
import com.gravity.remote.discovery.NetworkMonitor
import com.gravity.remote.discovery.NetworkTransportKind
import com.gravity.remote.discovery.NsdHelper
import com.gravity.remote.discovery.QrPayloadParser
import com.gravity.remote.discovery.WolSender
import com.gravity.remote.service.AgentMonitorService
import com.gravity.remote.service.ApprovalNotifier
import com.gravity.remote.ui.components.PcIdentityCatalog
import com.gravity.remote.ui.components.parseConversationEpochMs
import com.gravity.remote.ui.i18n.AppStrings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.net.URI
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

data class SessionKey(
    val pcId: String,
    val sessionId: String,
)

data class PcRuntimeState(
    val profile: PcProfile,
    val isOnline: Boolean = false,
    val latencyMs: Long = -1L,
    val activeUrl: String = profile.activeBaseUrl,
    val agyVersion: String = profile.lastAgyVersion,
    val projects: List<ProjectDto> = emptyList(),
    val models: List<ModelInfoDto> = emptyList(),
    val defaultModel: String = "",
    val usage: UsageResponse? = null,
    val sessions: List<SessionSummaryDto> = emptyList(),
    val devices: List<PairedDeviceDto> = emptyList(),
    val tokenExpired: Boolean = false,
    val isLoading: Boolean = false,
    val lastError: String? = null,
)

data class SessionLiveState(
    val key: SessionKey,
    val pcName: String,
    val projectId: String,
    val projectName: String,
    val title: String = "",
    val model: String,
    val mode: String,
    val wsState: WsConnectionState = WsConnectionState.DISCONNECTED,
    val isRunning: Boolean = false,
    val chatItems: List<ChatItem> = emptyList(),
    val pendingApproval: WsEvent.ApprovalRequired? = null,
    val activeToolCallId: String? = null,
    val contextUsed: Long? = null,
    val contextSize: Long? = null,
)

private data class PendingOutgoingPrompt(
    val finalPrompt: String,
    val images: List<PromptImageAttachment>,
    val clientMsgId: String,
)

private class DeltaBuffer {
    val lock = Any()
    val thought = StringBuilder()
    val text = StringBuilder()
    var flushJob: Job? = null
}

class MultiPcCoordinator(
    private val appContext: Context,
    val prefs: AppPreferencesRepository,
    val apiClient: GravityApiClient = GravityApiClient(),
    val conversationCache: ConversationCacheRepository = ConversationCacheRepository(appContext),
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

    private val _activeProjectId = MutableStateFlow<String?>(null)
    val activeProjectId: StateFlow<String?> = _activeProjectId.asStateFlow()

    private val _activeSessionKey = MutableStateFlow<SessionKey?>(null)
    val activeSessionKey: StateFlow<SessionKey?> = _activeSessionKey.asStateFlow()

    private val _activeConversationId = MutableStateFlow<String?>(null)
    val activeConversationId: StateFlow<String?> = _activeConversationId.asStateFlow()

    private val _settings = MutableStateFlow(AppSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()
    private val pendingSettingsWrites = AtomicInteger(0)

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    private val wsClients = ConcurrentHashMap<SessionKey, WsSessionClient>()
    private val wsJobs = ConcurrentHashMap<SessionKey, Job>()
    private val pcEventClients = ConcurrentHashMap<String, WsSessionClient>()
    private val pcEventJobs = ConcurrentHashMap<String, Job>()
    private val deltaBuffers = ConcurrentHashMap<SessionKey, DeltaBuffer>()
    private val pendingOutgoing = ConcurrentHashMap<SessionKey, MutableList<PendingOutgoingPrompt>>()
    private val lastSessionByScope = ConcurrentHashMap<String, SessionKey>()
    private val projectContextFetchedAt = ConcurrentHashMap<String, Long>()
    private val projectContextInFlight = ConcurrentHashMap.newKeySet<String>()

    private var scanJob: Job? = null
    private var nsdJob: Job? = null
    private var networkJob: Job? = null
    private val monitorServiceRequested = AtomicBoolean(false)

    init {
        scope.launch {
            val cachedConvs = conversationCache.loadConversations()
            if (cachedConvs.isNotEmpty()) {
                _conversations.value = cachedConvs
            }
        }
        scope.launch {
            prefs.settingsFlow.collect { s ->
                if (pendingSettingsWrites.get() == 0) {
                    _settings.value = s
                }
                syncForegroundServiceState()
            }
        }
        scope.launch {
            prefs.profilesFlow.collect { profiles ->
                _pcStates.update { current ->
                    val next = LinkedHashMap<String, PcRuntimeState>()
                    for (p in profiles) {
                        val existing = current[p.id]
                        next[p.id] = existing?.copy(profile = p) ?: PcRuntimeState(profile = p)
                    }
                    next
                }
                if (_activePcId.value == null || profiles.none { it.id == _activePcId.value }) {
                    _activePcId.value = profiles.firstOrNull()?.id
                }
            }
        }
        scope.launch {
            prefs.activePcIdFlow.collect { savedActive ->
                if (!savedActive.isNullOrBlank() && _pcStates.value.containsKey(savedActive)) {
                    _activePcId.value = savedActive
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
            if (s.autoScanOnStart) {
                startLanScan()
            } else {
                probeSavedPcsFailover()
            }
        }
    }

    private fun startNetworkMonitor() {
        if (networkJob?.isActive == true) return
        networkJob = scope.launch {
            var first = true
            networkMonitor.observeTransportChanges().collect { kind ->
                if (first) {
                    first = false
                    return@collect
                }
                if (kind != NetworkTransportKind.OFFLINE) {
                    probeSavedPcsFailover()
                }
            }
        }
    }

    private fun probeSavedPcsFailover() {
        scope.launch {
            val profiles = prefs.getProfilesOnce()
            for (p in profiles) {
                val candidates = listOfNotNull(
                    p.lanUrl.takeIf { it.isNotBlank() },
                    p.tailscaleUrl?.takeIf { it.isNotBlank() },
                ).distinct()
                var connectedUrl: String? = null
                var latency = -1L
                var agyVer = p.lastAgyVersion
                var mac: String? = p.macAddress
                for (url in candidates) {
                    val res = runCatching { apiClient.health(url, 1500L) }.getOrNull()
                    if (res != null) {
                        connectedUrl = url
                        latency = res.second
                        agyVer = res.first.agy_version
                        mac = res.first.mac_addresses.firstOrNull() ?: mac
                        break
                    }
                }
                if (connectedUrl != null) {
                    val updatedProf = if (mac != null && mac != p.macAddress) {
                        p.copy(macAddress = mac, lastAgyVersion = agyVer, lastSeenAtMs = System.currentTimeMillis())
                            .also { prefs.upsertProfile(it) }
                    } else p
                    _pcStates.update { map ->
                        val cur = map[p.id] ?: PcRuntimeState(updatedProf)
                        map + (p.id to cur.copy(
                            profile = updatedProf,
                            isOnline = true,
                            latencyMs = latency,
                            activeUrl = connectedUrl,
                            agyVersion = agyVer,
                            lastError = null,
                        ))
                    }
                    if (updatedProf.hasValidToken) {
                        refreshPcWorkspace(p.id, autoConnectSessions = false)
                        reconnectSocketsForPc(p.id, connectedUrl)
                    }
                } else {
                    _pcStates.update { map ->
                        val cur = map[p.id] ?: return@update map
                        map + (p.id to cur.copy(isOnline = false))
                    }
                }
            }
        }
    }

    private fun reconnectSocketsForPc(pcId: String, newBaseUrl: String) {
        ensurePcEventsSocketConnected(pcId, newBaseUrl)
        val activeKey = _activeSessionKey.value?.takeIf { it.pcId == pcId } ?: return
        val summary = _pcStates.value[pcId]?.sessions?.firstOrNull { it.id == activeKey.sessionId } ?: return
        disconnectSessionSocket(activeKey)
        ensureSessionSocketConnected(pcId, summary)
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

        val wasOnline = _pcStates.value[profile.id]?.isOnline == true
        _pcStates.update { map ->
            val prev = map[profile.id] ?: PcRuntimeState(updatedProfile)
            map + (profile.id to prev.copy(
                profile = updatedProfile,
                isOnline = true,
                latencyMs = dev.latencyMs,
                activeUrl = dev.baseUrl,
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

    suspend fun pairAndSavePc(
        rawUrl: String,
        pin: String,
        customDisplayName: String? = null,
        extraTailscaleUrl: String? = null,
    ): Result<PcProfile> {
        val normalized = normalizeBaseUrl(rawUrl)
            ?: return Result.failure(IllegalArgumentException(strings().errInvalidPcAddress))
        val cleanPin = pin.trim()
        if (cleanPin.length != 6 || !cleanPin.all { it.isDigit() }) {
            return Result.failure(IllegalArgumentException(strings().errInvalidPin))
        }

        return runCatching {
            val (health, latency) = apiClient.health(normalized, 2500L)
            val pairResp = apiClient.pair(normalized, cleanPin)
            val uri = URI(normalized)
            val host = uri.host.orEmpty()
            val port = if (uri.port in 1..65535) uri.port else health.port
            val isTs = QrPayloadParser.isTailscaleIp(host)
            val normalizedTs = extraTailscaleUrl?.let { normalizeBaseUrl(it) }

            val allSaved = prefs.getProfilesOnce()
            val existing = allSaved.firstOrNull {
                it.hostName.equals(health.host_name, true) && it.port == port
            }
            val id = existing?.id ?: "${health.host_name.lowercase()}-$port-${UUID.randomUUID().toString().take(6)}"
            val chosenIconKey = existing?.iconKey?.takeIf { it.isNotBlank() }
                ?: PcIdentityCatalog.pickNextUnusedIconKey(allSaved)
            val profile = PcProfile(
                id = id,
                displayName = customDisplayName?.takeIf { it.isNotBlank() }
                    ?: existing?.displayName
                    ?: health.host_name,
                hostName = health.host_name,
                lanUrl = if (!isTs) normalized else existing?.lanUrl.orEmpty(),
                tailscaleUrl = normalizedTs ?: if (isTs) normalized else existing?.tailscaleUrl,
                port = port,
                accessToken = pairResp.access_token,
                tokenExpiresAt = pairResp.expires_at,
                lastAgyVersion = health.agy_version,
                lastSeenAtMs = System.currentTimeMillis(),
                preferredProjectId = existing?.preferredProjectId,
                preferredModelId = existing?.preferredModelId,
                preferredMode = existing?.preferredMode ?: _settings.value.defaultMode,
                macAddress = health.mac_addresses.firstOrNull() ?: existing?.macAddress,
                iconKey = chosenIconKey,
            )
            prefs.upsertProfile(profile)
            prefs.setActivePcId(profile.id)
            _activePcId.value = profile.id
            _pcStates.update { map ->
                map + (profile.id to PcRuntimeState(
                    profile = profile,
                    isOnline = true,
                    latencyMs = latency,
                    activeUrl = normalized,
                    agyVersion = health.agy_version,
                    tokenExpired = false,
                ))
            }
            refreshPcWorkspace(profile.id, autoConnectSessions = false)
            startLanScan()
            profile
        }
    }

    fun updatePcMetadata(
        pcId: String,
        displayName: String,
        tailscaleUrl: String?,
        iconKey: String? = null,
    ) {
        scope.launch {
            val cur = _pcStates.value[pcId]?.profile ?: return@launch
            val updated = cur.copy(
                displayName = displayName.trim().ifBlank { cur.hostName },
                tailscaleUrl = tailscaleUrl?.trim()?.takeIf { it.isNotBlank() }?.let { normalizeBaseUrl(it) },
                iconKey = iconKey?.trim() ?: cur.iconKey,
            )
            prefs.upsertProfile(updated)
        }
    }

    fun forgetPc(pcId: String) {
        scope.launch {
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
        val nextProjId = resolveDefaultProjectIdForPc(pcId, st)
        _activeProjectId.value = nextProjId
        restoreScopeSessionOrClear(pcId, nextProjId)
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
    }

    fun selectSession(key: SessionKey) {
        _activePcId.value = key.pcId
        _activeSessionKey.value = key
        _activeConversationId.value = key.sessionId
        val st = _sessionStates.value[key]
        if (st != null) {
            _activeProjectId.value = st.projectId
            lastSessionByScope["${key.pcId}:${st.projectId}"] = key
            refreshProjectContext(key.pcId, st.projectId)
        } else {
            val summary = _pcStates.value[key.pcId]?.sessions?.firstOrNull { it.id == key.sessionId }
            if (summary != null) {
                _activeProjectId.value = summary.project_id
                lastSessionByScope["${key.pcId}:${summary.project_id}"] = key
                ensureSessionSocketConnected(key.pcId, summary)
                refreshProjectContext(key.pcId, summary.project_id)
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
        _activePcId.value = conv.pcId
        _activeProjectId.value = conv.projectId
        _activeConversationId.value = conv.id

        scope.launch {
            val pcState = _pcStates.value[conv.pcId]
            val cachedItems = conversationCache.loadMessages(conv.pcId, conv.id)
            val tentativeSid = conv.activeSessionId ?: conv.id
            val tentativeKey = SessionKey(conv.pcId, tentativeSid)

            if (cachedItems.isNotEmpty() || _sessionStates.value.containsKey(tentativeKey)) {
                _sessionStates.update { map ->
                    val existing = map[tentativeKey]
                    if (existing != null && existing.chatItems.isNotEmpty()) map
                    else map + (tentativeKey to SessionLiveState(
                        key = tentativeKey,
                        pcName = conv.pcName,
                        projectId = conv.projectId,
                        projectName = conv.projectName,
                        title = conv.title,
                        model = conv.model.ifBlank { pcState?.defaultModel.orEmpty() },
                        mode = conv.mode,
                        chatItems = cachedItems,
                    ))
                }
                _activeSessionKey.value = tentativeKey
            }

            if (pcState == null || !pcState.isOnline || !pcState.profile.hasValidToken) {
                return@launch
            }

            val base = resolveReachableBaseUrl(pcState.profile)
            runCatching { apiClient.openConversation(base, pcState.profile.accessToken, conv.id) }
                .onSuccess { opened ->
                    val realKey = SessionKey(conv.pcId, opened.session_id)
                    val summary = SessionSummaryDto(
                        id = opened.session_id,
                        project_id = opened.project_id,
                        project_name = opened.project_name.ifBlank { conv.projectName },
                        model = opened.model.ifBlank { conv.model },
                        mode = opened.mode.ifBlank { conv.mode },
                        status = opened.status,
                        title = opened.title.ifBlank { conv.title },
                        acp_session_id = opened.acp_session_id,
                    )
                    _sessionStates.update { map ->
                        val prev = map[realKey] ?: map[tentativeKey]
                        map + (realKey to SessionLiveState(
                            key = realKey,
                            pcName = pcState.profile.displayName,
                            projectId = summary.project_id,
                            projectName = summary.project_name,
                            title = summary.title,
                            model = summary.model,
                            mode = summary.mode,
                            isRunning = summary.status == "running",
                            chatItems = prev?.chatItems ?: cachedItems,
                            pendingApproval = prev?.pendingApproval,
                        ))
                    }
                    _activeSessionKey.value = realKey
                    lastSessionByScope["${conv.pcId}:${summary.project_id}"] = realKey
                    ensureSessionSocketConnected(conv.pcId, summary)
                    refreshProjectContext(conv.pcId, summary.project_id)
                }
                .onFailure { err ->
                    if (err is ApiException.Unauthorized) markTokenExpired(conv.pcId, err.message)
                    else _toastMessage.value = err.message ?: strings().errOpenConversation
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
                runCatching { apiClient.getConversations(base, pc.profile.accessToken, force) }
                    .onSuccess { resp ->
                        mergeConversationsForPc(pc.profile, resp.conversations)
                    }
                    .onFailure { e ->
                        if (e is ApiException.Unauthorized) markTokenExpired(pc.profile.id, e.message)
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
        conversationCache.saveConversations(merged)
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
                val projects = apiClient.getProjects(baseUrl, profile.accessToken).projects
                val modelsResp = apiClient.getModels(baseUrl, profile.accessToken)
                val sessions = apiClient.getSessions(baseUrl, profile.accessToken).sessions
                val usage = runCatching { apiClient.getUsage(baseUrl, profile.accessToken) }.getOrNull()
                val convsResp = runCatching { apiClient.getConversations(baseUrl, profile.accessToken, false) }.getOrNull()

                _pcStates.update { map ->
                    val cur = map[pcId] ?: return@update map
                    map + (pcId to cur.copy(
                        isOnline = true,
                        activeUrl = baseUrl,
                        projects = projects,
                        models = modelsResp.models,
                        defaultModel = modelsResp.default_model,
                        sessions = sessions,
                        usage = usage ?: cur.usage,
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
                    runCatching { apiClient.getProjectCapabilities(base, profile.accessToken, projectId) }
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
        if (conv.inAllowedRoots || conv.cwd.isBlank()) {
            openConversation(conv)
            return
        }
        scope.launch {
            val added = addProject(
                pcId = conv.pcId,
                path = conv.cwd,
                name = conv.projectName,
                source = if (conv.source == "desktop") "desktop" else "custom",
            )
            added.onSuccess { proj ->
                openConversation(conv.copy(projectId = proj.id, projectName = proj.name, inAllowedRoots = true))
            }.onFailure { err ->
                _toastMessage.value = err.message ?: strings().errOpenProject
            }
        }
    }

    suspend fun fetchProjectFile(pcId: String, projectId: String, path: String): Result<ProjectFileResponse> {
        val profile = _pcStates.value[pcId]?.profile
            ?: return Result.failure(IllegalStateException(strings().errNoPcSelected))
        val base = resolveReachableBaseUrl(profile)
        return runCatching { apiClient.getProjectFile(base, profile.accessToken, projectId, path) }
            .onFailure { if (it is ApiException.Unauthorized) markTokenExpired(pcId, it.message) }
    }

    fun refreshUsage(pcId: String) {
        scope.launch {
            val profile = _pcStates.value[pcId]?.profile ?: return@launch
            val base = resolveReachableBaseUrl(profile)
            if (base.isBlank() || !profile.hasValidToken) return@launch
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
        }
    }

    fun refreshModels(pcId: String) {
        scope.launch {
            val profile = _pcStates.value[pcId]?.profile ?: return@launch
            val base = resolveReachableBaseUrl(profile)
            if (base.isBlank() || !profile.hasValidToken) return@launch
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

    suspend fun updateSessionConfig(
        pcId: String,
        model: String?,
        mode: AgentMode?,
    ) {
        val profile = _pcStates.value[pcId]?.profile ?: return
        prefs.upsertProfile(
            profile.copy(
                preferredModelId = model ?: profile.preferredModelId,
                preferredMode = mode?.cliValue ?: profile.preferredMode,
            )
        )
        val activeKey = _activeSessionKey.value?.takeIf { it.pcId == pcId } ?: return
        val base = resolveReachableBaseUrl(profile)
        runCatching {
            apiClient.patchSession(base, profile.accessToken, activeKey.sessionId, model, mode?.cliValue)
        }.onSuccess { updated ->
            _sessionStates.update { map ->
                val cur = map[activeKey] ?: return@update map
                map + (activeKey to cur.copy(
                    model = updated.model.ifBlank { cur.model },
                    mode = updated.mode.ifBlank { cur.mode },
                ))
            }
        }.onFailure { err ->
            _toastMessage.value = strings().errPatchSession(err.message ?: strings().genericError)
        }
    }

    suspend fun createSession(
        pcId: String,
        projectId: String,
        model: String?,
        mode: String?,
    ): Result<SessionKey> {
        val pcState = _pcStates.value[pcId]
            ?: return Result.failure(IllegalStateException(strings().errPcNotFound))
        val profile = pcState.profile
        val base = resolveReachableBaseUrl(profile)
        return runCatching {
            val created = apiClient.createSession(base, profile.accessToken, projectId, model, mode)
            val projName = pcState.projects.firstOrNull { it.id == projectId }?.name ?: projectId
            val summary = SessionSummaryDto(
                id = created.session_id,
                project_id = created.project_id,
                project_name = projName,
                model = created.model,
                mode = created.mode,
                status = created.status.ifBlank { "idle" },
                title = created.title.ifBlank { strings().defaultConvTitle },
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
            _activeProjectId.value = projectId
            _activeSessionKey.value = key
            _activeConversationId.value = created.session_id
            lastSessionByScope["$pcId:$projectId"] = key
            ensureSessionSocketConnected(pcId, summary)
            key
        }.onFailure {
            if (it is ApiException.Unauthorized) markTokenExpired(pcId, it.message)
        }
    }

    fun deleteConversation(pcId: String, convId: String) {
        scope.launch {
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
            conversationCache.saveConversations(nextConvs)
            conversationCache.removeConversation(pcId, convId)
            if (_activeSessionKey.value == key || _activeConversationId.value == convId) {
                startNewChat()
            }
            rebuildPendingAlerts()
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
        scope.launch {
            var key = _activeSessionKey.value?.takeIf { it.pcId == pcId }
            val currentSession = key?.let { _sessionStates.value[it] }
            if (key == null || currentSession == null || currentSession.projectId != projectId) {
                val created = createSession(pcId, projectId, selectedModel, selectedMode.cliValue)
                if (created.isFailure) {
                    _toastMessage.value = strings().errCreateSession(created.exceptionOrNull()?.message ?: strings().genericError)
                    return@launch
                }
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
            appendUserItem(key, displayText, clientMsgId, isPending = !sent, hasImages = images.isNotEmpty())

            if (!sent) {
                val q = pendingOutgoing.getOrPut(key) { mutableListOf() }
                q.add(PendingOutgoingPrompt(finalPrompt, images, clientMsgId))
                if (client == null) {
                    val summary = _pcStates.value[pcId]?.sessions?.firstOrNull { it.id == key.sessionId }
                    if (summary != null) ensureSessionSocketConnected(pcId, summary)
                }
            }
            persistSessionItems(key)
        }
    }

    fun cancelActiveTurn(key: SessionKey) {
        wsClients[key]?.sendCancel()
    }

    fun resolveApproval(pcId: String, sessionId: String, requestId: String, decision: String) {
        val key = SessionKey(pcId, sessionId)
        val sent = wsClients[key]?.sendApproval(requestId, decision) == true
        if (sent) {
            val s = strings()
            _sessionStates.update { map ->
                val st = map[key] ?: return@update map
                if (st.pendingApproval?.requestId != requestId) return@update map
                val label = when (decision) {
                    "allow_once" -> s.noticeAllowedOnce
                    "allow_always" -> s.noticeAllowedAlways
                    else -> s.noticeDenied
                }
                map + (key to st.copy(
                    pendingApproval = null,
                    chatItems = st.chatItems + ChatItem.SystemNotice(
                        id = "appr_${UUID.randomUUID()}",
                        text = label,
                        isError = decision == "deny",
                    ),
                ))
            }
            ApprovalNotifier.cancelApprovalNotification(appContext, pcId, sessionId, requestId)
            rebuildPendingAlerts()
        } else {
            _toastMessage.value = strings().errSendApprovalWs
        }
    }

    private fun ensurePcEventsSocketConnected(pcId: String, baseUrl: String) {
        val profile = _pcStates.value[pcId]?.profile ?: return
        if (!profile.hasValidToken || baseUrl.isBlank()) return
        if (pcEventClients.containsKey(pcId)) return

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
            client.events.collect { ev ->
                if (ev is WsEvent.PcEventEnvelope) {
                    handlePcMultiplexEvent(pcId, ev)
                }
            }
        }
        client.connect()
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
                        appContext,
                        pcName,
                        env.projectName.ifBlank { "Workspace" },
                        vibrate = _settings.value.vibrateOnComplete,
                        strings = strings(),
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

    private fun ensureSessionSocketConnected(pcId: String, summary: SessionSummaryDto) {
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
                model = summary.model,
                mode = summary.mode,
                isRunning = summary.status == "running",
                pendingApproval = initialPending,
                contextUsed = summary.context_used,
                contextSize = summary.context_size,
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
                flushDeltaBuffer(key)
            }
        }
    }

    private fun flushDeltaBuffer(key: SessionKey) {
        val buf = deltaBuffers[key] ?: return
        val thoughtChunk: String
        val textChunk: String
        synchronized(buf.lock) {
            buf.flushJob?.cancel()
            buf.flushJob = null
            thoughtChunk = buf.thought.toString()
            textChunk = buf.text.toString()
            buf.thought.clear()
            buf.text.clear()
        }
        if (thoughtChunk.isEmpty() && textChunk.isEmpty()) return

        _sessionStates.update { map ->
            val cur = map[key] ?: return@update map
            val items = applyCoalescedDeltas(cur.chatItems, thoughtChunk, textChunk)
            map + (key to cur.copy(chatItems = items))
        }
    }

    private fun handleWsEvent(key: SessionKey, ev: WsEvent) {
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
                scope.launch(Dispatchers.Default) {
                    val rebuilt = buildChatItemsFromEvents(ev.events, imageAttachedLabel = strings().imageAttached)
                    _sessionStates.update { map ->
                        val cur = map[key] ?: return@update map
                        map + (key to cur.copy(chatItems = rebuilt))
                    }
                    persistSessionItems(key)
                }
            }
            is WsEvent.UserMessageEvent -> {
                flushDeltaBuffer(key)
                _sessionStates.update { map ->
                    val cur = map[key] ?: return@update map
                    val existingIdx = ev.clientMsgId?.let { cid ->
                        cur.chatItems.indexOfFirst { it is ChatItem.UserMessage && it.clientMsgId == cid }
                    } ?: -1
                    val nextItems = if (existingIdx >= 0) {
                        val list = cur.chatItems.toMutableList()
                        val item = list[existingIdx] as ChatItem.UserMessage
                        list[existingIdx] = item.copy(isPending = false)
                        list
                    } else {
                        finalizeStreamingItems(cur.chatItems) + ChatItem.UserMessage(
                            id = "usr_${ev.eventId}_${UUID.randomUUID()}",
                            text = ev.text.ifBlank { if (ev.hasImages) strings().imageAttached else "" },
                            clientMsgId = ev.clientMsgId,
                            isPending = false,
                            hasImages = ev.hasImages,
                        )
                    }
                    map + (key to cur.copy(chatItems = nextItems))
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
                    )
                    if (idx >= 0) items[idx] = updatedItem else items += updatedItem
                    map + (key to cur.copy(chatItems = items, activeToolCallId = ev.callId))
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
                persistSessionItems(key)
                refreshConversations(key.pcId, force = false)
                ApprovalNotifier.notifyTurnComplete(
                    appContext,
                    pcName,
                    curSession?.projectName ?: "Workspace",
                    vibrate = _settings.value.vibrateOnComplete,
                    strings = strings(),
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
                persistSessionItems(key)
            }
            is WsEvent.ProjectsUpdated -> Unit
            is WsEvent.PcEventEnvelope -> Unit
        }
    }

    private fun persistSessionItems(key: SessionKey) {
        val items = _sessionStates.value[key]?.chatItems ?: return
        val convId = _activeConversationId.value?.takeIf { _activeSessionKey.value == key } ?: key.sessionId
        scope.launch {
            conversationCache.saveMessages(key.pcId, convId, items)
            if (convId != key.sessionId) {
                conversationCache.saveMessages(key.pcId, key.sessionId, items)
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
        val shouldRun = enabled && hasOnlineWs
        if (shouldRun) {
            monitorServiceRequested.set(true)
            AgentMonitorService.syncRunningState(appContext, true)
        } else if (monitorServiceRequested.getAndSet(false)) {
            AgentMonitorService.syncRunningState(appContext, false)
        }
    }

    private fun resolveReachableBaseUrl(profile: PcProfile): String {
        val runtimeActive = _pcStates.value[profile.id]?.activeUrl
        if (!runtimeActive.isNullOrBlank() && _pcStates.value[profile.id]?.isOnline == true) {
            return runtimeActive.trimEnd('/')
        }
        val scanned = _scanState.value.devices.firstOrNull {
            it.isOnline && (it.savedProfile?.id == profile.id ||
                (it.hostName.equals(profile.hostName, true) && it.port == profile.port))
        }
        return scanned?.baseUrl ?: profile.activeBaseUrl
    }

    private fun normalizeBaseUrl(raw: String): String? {
        val trimmed = raw.trim().trimEnd('/')
        if (trimmed.isEmpty()) return null
        val withScheme = if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) {
            trimmed
        } else {
            "http://$trimmed"
        }
        val uri = runCatching { URI(withScheme) }.getOrNull() ?: return null
        if (uri.host.isNullOrBlank()) return null
        val port = if (uri.port in 1..65535) ":${uri.port}" else ":8765"
        return "${uri.scheme?.lowercase()}://${uri.host}$port"
    }

    companion object {
        fun finalizeStreamingItems(items: List<ChatItem>): List<ChatItem> {
            val hasStreaming = items.any {
                (it is ChatItem.ThoughtBlock && it.isStreaming) ||
                    (it is ChatItem.AssistantMessage && it.isStreaming)
            }
            if (!hasStreaming) return items
            return items.map { item ->
                when (item) {
                    is ChatItem.ThoughtBlock -> if (item.isStreaming) item.copy(isStreaming = false) else item
                    is ChatItem.AssistantMessage -> if (item.isStreaming) item.copy(isStreaming = false) else item
                    else -> item
                }
            }
        }

        fun applyCoalescedDeltas(
            existing: List<ChatItem>,
            thoughtChunk: String,
            textChunk: String,
        ): List<ChatItem> {
            val items = existing.toMutableList()
            if (thoughtChunk.isNotEmpty()) {
                val last = items.lastOrNull()
                if (last is ChatItem.ThoughtBlock && last.isStreaming) {
                    items[items.lastIndex] = last.copy(text = last.text + thoughtChunk)
                } else {
                    items += ChatItem.ThoughtBlock(id = "th_${UUID.randomUUID()}", text = thoughtChunk)
                }
            }
            if (textChunk.isNotEmpty()) {
                val last = items.lastOrNull()
                if (last is ChatItem.ThoughtBlock && last.isStreaming) {
                    items[items.lastIndex] = last.copy(isStreaming = false)
                }
                val lastAfter = items.lastOrNull()
                if (lastAfter is ChatItem.AssistantMessage && lastAfter.isStreaming) {
                    items[items.lastIndex] = lastAfter.copy(text = lastAfter.text + textChunk)
                } else {
                    items += ChatItem.AssistantMessage(id = "as_${UUID.randomUUID()}", text = textChunk)
                }
            }
            return items
        }

        fun buildChatItemsFromEvents(
            events: List<WsEvent>,
            imageAttachedLabel: String = "[Image]",
        ): List<ChatItem> {
            var items = emptyList<ChatItem>()
            for (ev in events) {
                when (ev) {
                    is WsEvent.UserMessageEvent -> {
                        items = finalizeStreamingItems(items) + ChatItem.UserMessage(
                            id = "hist_usr_${ev.eventId}_${items.size}",
                            text = ev.text.ifBlank { if (ev.hasImages) imageAttachedLabel else "" },
                            clientMsgId = ev.clientMsgId,
                            isPending = false,
                            hasImages = ev.hasImages,
                        )
                    }
                    is WsEvent.ThoughtDelta -> {
                        items = applyCoalescedDeltas(items, ev.text, "")
                    }
                    is WsEvent.TextDelta -> {
                        items = applyCoalescedDeltas(items, "", ev.text)
                    }
                    is WsEvent.ToolCall -> {
                        items = finalizeStreamingItems(items)
                        val mut = items.toMutableList()
                        val idx = if (ev.callId.isNotBlank()) {
                            mut.indexOfLast { it is ChatItem.ToolCallItem && it.callId == ev.callId }
                        } else -1
                        val tc = ChatItem.ToolCallItem(
                            id = if (idx >= 0) mut[idx].id else "hist_tc_${ev.eventId}_${mut.size}",
                            callId = ev.callId,
                            name = ev.name,
                            argsPretty = ev.argsPretty,
                            status = ev.status,
                        )
                        if (idx >= 0) mut[idx] = tc else mut += tc
                        items = mut
                    }
                    is WsEvent.ErrorEvent -> {
                        items = finalizeStreamingItems(items) + ChatItem.SystemNotice(
                            id = "hist_err_${ev.eventId}_${items.size}",
                            text = ev.message,
                            isError = true,
                        )
                    }
                    else -> Unit
                }
            }
            return finalizeStreamingItems(items)
        }
    }
}
