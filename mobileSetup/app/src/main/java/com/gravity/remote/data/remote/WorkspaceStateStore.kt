package com.gravity.remote.data.remote

import com.gravity.remote.data.local.AppPreferencesRepository
import com.gravity.remote.data.model.AgentMode
import com.gravity.remote.data.model.AppSettings
import com.gravity.remote.data.model.DrawerViewMode
import com.gravity.remote.data.model.WorkspaceSessionState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Modular domain store for workspace persistence, composer drafts, drawer collapse state,
 * and scope-based Model/Mode preference resolution (extracted from MultiPcCoordinator in Sprint 12).
 */
class WorkspaceStateStore(
    private val prefs: AppPreferencesRepository,
    private val scope: CoroutineScope,
    private val workspaceStateFlow: MutableStateFlow<WorkspaceSessionState>,
) {
    fun persistScope(
        pcId: String?,
        projectId: String?,
        conversationId: String?,
        model: String? = null,
        mode: String? = null,
    ) {
        scope.launch {
            prefs.updateWorkspaceState { cur ->
                val nextProjects = cur.lastProjectByPc.toMutableMap()
                if (!pcId.isNullOrBlank() && !projectId.isNullOrBlank()) {
                    nextProjects[pcId] = projectId
                }
                val nextConvs = cur.lastConversationByScope.toMutableMap()
                if (!pcId.isNullOrBlank() && !projectId.isNullOrBlank()) {
                    val scopeKey = "$pcId:$projectId"
                    if (!conversationId.isNullOrBlank()) nextConvs[scopeKey] = conversationId
                    else nextConvs.remove(scopeKey)
                }
                val nextModels = cur.lastModelByScope.toMutableMap()
                val nextModes = cur.lastModeByScope.toMutableMap()
                if (!pcId.isNullOrBlank() && !projectId.isNullOrBlank()) {
                    val scopeKey = "$pcId:$projectId"
                    if (!model.isNullOrBlank()) nextModels[scopeKey] = model
                    if (!mode.isNullOrBlank()) nextModes[scopeKey] = mode
                }
                cur.copy(
                    lastActivePcId = pcId ?: cur.lastActivePcId,
                    lastProjectByPc = nextProjects,
                    lastConversationByScope = nextConvs,
                    lastActiveConversationId = conversationId,
                    lastModelByScope = nextModels,
                    lastModeByScope = nextModes,
                )
            }
        }
    }

    fun setDrawerViewMode(mode: DrawerViewMode) {
        workspaceStateFlow.update { it.copy(drawerViewMode = mode) }
        scope.launch { prefs.updateWorkspaceState { it.copy(drawerViewMode = mode) } }
    }

    fun toggleProjectCollapsed(pcId: String, projectId: String) {
        val transform: (WorkspaceSessionState) -> WorkspaceSessionState = { cur ->
            val set = cur.collapsedProjectIdsByPc[pcId].orEmpty().toMutableSet()
            if (!set.add(projectId)) set.remove(projectId)
            cur.copy(collapsedProjectIdsByPc = cur.collapsedProjectIdsByPc + (pcId to set))
        }
        workspaceStateFlow.update(transform)
        scope.launch { prefs.updateWorkspaceState(transform) }
    }

    fun setAllProjectsCollapsed(pcId: String, projectIds: Set<String>, collapse: Boolean) {
        val nextSet = if (collapse) projectIds else emptySet()
        workspaceStateFlow.update { cur ->
            cur.copy(collapsedProjectIdsByPc = cur.collapsedProjectIdsByPc + (pcId to nextSet))
        }
        scope.launch {
            prefs.updateWorkspaceState { cur ->
                cur.copy(collapsedProjectIdsByPc = cur.collapsedProjectIdsByPc + (pcId to nextSet))
            }
        }
    }

    fun saveComposerDraft(scopeKey: String, draft: String) {
        if (scopeKey.isBlank()) return
        val transform: (WorkspaceSessionState) -> WorkspaceSessionState = { cur ->
            val map = cur.composerDraftByScope.toMutableMap()
            if (draft.isEmpty()) map.remove(scopeKey) else map[scopeKey] = draft
            cur.copy(composerDraftByScope = map)
        }
        workspaceStateFlow.update(transform)
        scope.launch { prefs.updateWorkspaceState(transform) }
    }

    fun getComposerDraft(scopeKey: String): String =
        workspaceStateFlow.value.composerDraftByScope[scopeKey].orEmpty()

    fun resolvePreferredModel(
        pcId: String,
        projectId: String?,
        activeSession: SessionLiveState?,
        pcState: PcRuntimeState?,
        settings: AppSettings,
    ): String {
        val activeModel = activeSession?.takeIf { it.key.pcId == pcId }?.model?.takeIf { it.isNotBlank() }
        if (activeModel != null) return activeModel
        if (!projectId.isNullOrBlank()) {
            val scopeModel = workspaceStateFlow.value.lastModelByScope["$pcId:$projectId"]?.takeIf { it.isNotBlank() }
            if (scopeModel != null) return scopeModel
            val projDefault = pcState?.projects?.firstOrNull { it.id == projectId }?.default_model?.takeIf { it.isNotBlank() }
            if (projDefault != null) return projDefault
        }
        return pcState?.profile?.preferredModelId?.takeIf { it.isNotBlank() }
            ?: pcState?.defaultModel?.takeIf { it.isNotBlank() }
            ?: settings.preferredModelId
    }

    fun resolvePreferredMode(
        pcId: String,
        projectId: String?,
        activeSession: SessionLiveState?,
        pcState: PcRuntimeState?,
        settings: AppSettings,
    ): AgentMode {
        val activeMode = activeSession?.takeIf { it.key.pcId == pcId }?.mode?.takeIf { it.isNotBlank() }
        if (activeMode != null) return AgentMode.fromCli(activeMode)
        if (!projectId.isNullOrBlank()) {
            val scopeMode = workspaceStateFlow.value.lastModeByScope["$pcId:$projectId"]?.takeIf { it.isNotBlank() }
            if (scopeMode != null) return AgentMode.fromCli(scopeMode)
            val projDefault = pcState?.projects?.firstOrNull { it.id == projectId }?.default_mode?.takeIf { it.isNotBlank() }
            if (projDefault != null) return AgentMode.fromCli(projDefault)
        }
        val pcMode = pcState?.profile?.preferredMode?.takeIf { it.isNotBlank() }
        return AgentMode.fromCli(pcMode ?: settings.defaultMode)
    }
}
