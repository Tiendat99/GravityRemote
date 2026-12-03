package com.gravity.remote.ui.components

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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DesktopWindows
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gravity.remote.data.model.AgentMode
import com.gravity.remote.data.model.ProjectDto
import com.gravity.remote.data.remote.MultiPcCoordinator
import com.gravity.remote.ui.i18n.GravityStrings
import com.gravity.remote.ui.theme.GravityTheme
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProjectManagerSheet(
    coordinator: MultiPcCoordinator,
    initialPcId: String?,
    onDismiss: () -> Unit,
    onSelectProjectAndClose: (pcId: String, projectId: String) -> Unit,
) {
    val palette = GravityTheme.colors
    val strings = GravityStrings.current
    val pcStates by coordinator.pcStates.collectAsState()
    val activeProjectId by coordinator.activeProjectId.collectAsState()
    val desktopProjectsMap by coordinator.desktopProjects.collectAsState()
    val scope = rememberCoroutineScope()

    var selectedPcId by remember(initialPcId) {
        mutableStateOf(
            initialPcId?.takeIf { pcStates.containsKey(it) }
                ?: pcStates.keys.firstOrNull()
        )
    }
    LaunchedEffect(pcStates.keys.toList()) {
        if (selectedPcId == null || !pcStates.containsKey(selectedPcId)) {
            selectedPcId = initialPcId?.takeIf { pcStates.containsKey(it) }
                ?: pcStates.keys.firstOrNull()
        }
    }
    val pcState = selectedPcId?.let { pcStates[it] }
    val desktopProjects = selectedPcId?.let { desktopProjectsMap[it] }.orEmpty()

    var searchQuery by remember { mutableStateOf("") }
    var showAddDialog by remember { mutableStateOf(false) }
    var editingProject by remember { mutableStateOf<ProjectDto?>(null) }
    var deletingProject by remember { mutableStateOf<ProjectDto?>(null) }

    LaunchedEffect(selectedPcId) {
        selectedPcId?.let { pid ->
            coordinator.refreshProjects(pid)
            coordinator.refreshDesktopProjects(pid)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = palette.panelSurface,
        contentColor = palette.textPrimary,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                    Text(
                        text = strings.projectManagerTitle,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = strings.projectManagerSub,
                        fontSize = 12.sp,
                        color = palette.textMuted,
                    )
                }
                if (pcState != null && pcState.isOnline && pcState.profile.hasValidToken) {
                    GravityPrimaryButton(
                        onClick = { showAddDialog = true },
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    ) {
                        Icon(Icons.Outlined.Add, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(strings.addAction, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                    }
                }
            }

            if (pcStates.size > 1) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    pcStates.values.forEach { pc ->
                        val isSel = pc.profile.id == selectedPcId
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(99.dp))
                                .border(
                                    width = if (isSel) 1.5.dp else 1.dp,
                                    color = if (isSel) palette.accent else palette.border,
                                    shape = RoundedCornerShape(99.dp),
                                )
                                .clickable { selectedPcId = pc.profile.id }
                                .padding(2.dp),
                        ) {
                            DesktopIdentityBadge(
                                pcId = pc.profile.id,
                                pcName = pc.profile.displayName,
                                isOnline = pc.isOnline,
                            )
                        }
                    }
                }
            }

            if (pcState == null || !pcState.isOnline || !pcState.profile.hasValidToken) {
                Text(
                    text = strings.needOnlinePcForProjects,
                    fontSize = 13.sp,
                    color = palette.onWarnContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(palette.warnContainer)
                        .padding(12.dp),
                )
            } else {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text(strings.searchProjectPlaceholder, fontSize = 13.sp) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = GravityTheme.textFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )

                val filteredProjects = remember(pcState.projects, searchQuery) {
                    val q = searchQuery.trim().lowercase()
                    if (q.isEmpty()) pcState.projects
                    else pcState.projects.filter {
                        it.name.lowercase().contains(q) || it.path.lowercase().contains(q)
                    }
                }

                Text(
                    text = strings.projectsOnPc(pcState.profile.displayName, filteredProjects.size),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textSecondary,
                )

                if (filteredProjects.isEmpty()) {
                    Text(
                        text = strings.noMatchingProjects,
                        fontSize = 12.5.sp,
                        color = palette.textMuted,
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        filteredProjects.forEach { proj ->
                            val isSelected = proj.id == activeProjectId
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(if (isSelected) palette.accentContainer.copy(alpha = 0.45f) else palette.panelElevated)
                                    .let { m ->
                                        if (isSelected) m.border(1.dp, palette.accentBorder, RoundedCornerShape(16.dp))
                                        else m
                                    }
                                    .clickable {
                                        onSelectProjectAndClose(pcState.profile.id, proj.id)
                                    }
                                    .padding(13.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Row(
                                        modifier = Modifier.weight(1f),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                                    ) {
                                        Icon(
                                            Icons.Outlined.Folder,
                                            contentDescription = null,
                                            tint = if (isSelected) palette.accent else palette.textSecondary,
                                            modifier = Modifier.size(17.dp),
                                        )
                                        Text(
                                            text = proj.name,
                                            fontSize = 14.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = palette.textPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false),
                                        )
                                        if (proj.pinned) {
                                            SemanticBadge(strings.pinnedBadge, palette.onOkContainer, palette.okContainer)
                                        }
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        IconButton(
                                            onClick = {
                                                scope.launch {
                                                    coordinator.editProject(
                                                        pcState.profile.id,
                                                        proj.id,
                                                        pinned = !proj.pinned,
                                                    )
                                                }
                                            },
                                            modifier = Modifier.size(30.dp),
                                        ) {
                                            Icon(
                                                Icons.Outlined.PushPin,
                                                contentDescription = strings.pinProjectCd,
                                                tint = if (proj.pinned) palette.accent else palette.textMuted,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        }
                                        IconButton(
                                            onClick = { editingProject = proj },
                                            modifier = Modifier.size(30.dp),
                                        ) {
                                            Icon(
                                                Icons.Outlined.Edit,
                                                contentDescription = strings.editProjectCd,
                                                tint = palette.textSecondary,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        }
                                        IconButton(
                                            onClick = { deletingProject = proj },
                                            modifier = Modifier.size(30.dp),
                                        ) {
                                            Icon(
                                                Icons.Outlined.DeleteOutline,
                                                contentDescription = strings.removeProjectCd,
                                                tint = palette.danger,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        }
                                    }
                                }

                                Text(
                                    text = proj.path,
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = palette.textMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )

                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    if (!proj.git_branch.isNullOrBlank()) {
                                        SemanticBadge(
                                            text = proj.git_branch + if (proj.dirty) " *" else "",
                                            textColor = if (proj.dirty) palette.onWarnContainer else palette.textSecondary,
                                            containerColor = if (proj.dirty) palette.warnContainer else palette.panelSurface,
                                        )
                                    }
                                    if (proj.source == "desktop") {
                                        SemanticBadge(strings.originDesktop, palette.onInfoContainer, palette.infoContainer)
                                    }
                                    if (proj.active_session_count > 0) {
                                        SemanticBadge(
                                            strings.openSessionsCount(proj.active_session_count),
                                            palette.onOkContainer,
                                            palette.okContainer,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(color = palette.border.copy(alpha = 0.6f))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(Icons.Outlined.DesktopWindows, null, tint = palette.accent, modifier = Modifier.size(16.dp))
                        Text(
                            text = strings.desktopWorkspacesTitle,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textPrimary,
                        )
                    }
                    IconButton(
                        onClick = { coordinator.refreshDesktopProjects(pcState.profile.id) },
                        modifier = Modifier.size(30.dp),
                    ) {
                        Icon(Icons.Outlined.Refresh, strings.rescanDesktopCd, tint = palette.accent, modifier = Modifier.size(17.dp))
                    }
                }

                val notYetManaged = desktopProjects.filter { !it.is_managed }
                if (notYetManaged.isEmpty()) {
                    Text(
                        text = if (desktopProjects.isEmpty()) strings.noExtraDesktopWorkspaces
                        else strings.allDesktopWorkspacesSynced(desktopProjects.size),
                        fontSize = 12.sp,
                        color = palette.textMuted,
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        notYetManaged.forEach { d ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(palette.panelElevated)
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                    Text(
                                        text = "${d.name} (${strings.convCountSuffix(d.conversation_count)})",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = palette.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = d.path,
                                        fontSize = 11.sp,
                                        fontFamily = FontFamily.Monospace,
                                        color = palette.textMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                GravityTonalButton(
                                    onClick = {
                                        scope.launch {
                                            coordinator.addProject(
                                                pcId = pcState.profile.id,
                                                path = d.path,
                                                name = d.name,
                                                source = "desktop",
                                            ).onSuccess {
                                                coordinator.showToast(strings.importedProjectToast(it.name))
                                            }.onFailure {
                                                coordinator.showToast(it.message ?: strings.importProjectError)
                                            }
                                        }
                                    },
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                ) {
                                    Text("+ ${strings.importAction}", fontSize = 12.sp, color = palette.accent, maxLines = 1, softWrap = false)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog && pcState != null) {
        AddProjectDialog(
            pcName = pcState.profile.displayName,
            onDismiss = { showAddDialog = false },
            onAdd = { path, name, createDir, initGit ->
                val res = coordinator.addProject(
                    pcId = pcState.profile.id,
                    path = path,
                    name = name,
                    source = "custom",
                    createIfMissing = createDir,
                    initGit = initGit,
                )
                if (res.isSuccess) {
                    showAddDialog = false
                    coordinator.showToast(strings.addedProjectToast(res.getOrNull()?.name.orEmpty()))
                }
                res.exceptionOrNull()?.message
            },
        )
    }

    editingProject?.let { proj ->
        if (pcState != null) {
            EditProjectDialog(
                project = proj,
                models = pcState.models.map { it.id to it.name.ifBlank { it.id } },
                onDismiss = { editingProject = null },
                onSave = { name, path, model, mode ->
                    val res = coordinator.editProject(
                        pcId = pcState.profile.id,
                        projectId = proj.id,
                        name = name,
                        path = path,
                        defaultModel = model,
                        defaultMode = mode,
                    )
                    if (res.isSuccess) {
                        editingProject = null
                        coordinator.showToast(strings.updatedProjectToast(res.getOrNull()?.name.orEmpty()))
                    }
                    res.exceptionOrNull()?.message
                },
            )
        }
    }

    deletingProject?.let { proj ->
        if (pcState != null) {
            AlertDialog(
                onDismissRequest = { deletingProject = null },
                containerColor = palette.panelSurface,
                title = { Text(strings.removeProjectConfirmTitle(proj.name), color = palette.textPrimary, fontSize = 16.sp) },
                text = {
                    Text(
                        strings.removeProjectConfirmBody(pcState.profile.displayName),
                        fontSize = 13.sp,
                        color = palette.textSecondary,
                    )
                },
                confirmButton = {
                    GravityDangerButton(
                        onClick = {
                            val target = proj
                            deletingProject = null
                            scope.launch {
                                coordinator.deleteProject(pcState.profile.id, target.id)
                                    .onSuccess { coordinator.showToast(strings.removedProjectToast(target.name)) }
                                    .onFailure { coordinator.showToast(it.message ?: strings.removeProjectError) }
                            }
                        },
                    ) {
                        Text(strings.removeAction, maxLines = 1, softWrap = false)
                    }
                },
                dismissButton = {
                    GravityOutlinedButton(onClick = { deletingProject = null }) {
                        Text(strings.cancelAction, maxLines = 1, softWrap = false)
                    }
                },
            )
        }
    }
}

@Composable
private fun AddProjectDialog(
    pcName: String,
    onDismiss: () -> Unit,
    onAdd: suspend (path: String, name: String?, createDir: Boolean, initGit: Boolean) -> String?,
) {
    val palette = GravityTheme.colors
    val strings = GravityStrings.current
    var path by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var createDir by remember { mutableStateOf(false) }
    var initGit by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        containerColor = palette.panelSurface,
        title = { Text(strings.addProjectDialogTitle(pcName), fontSize = 16.sp, color = palette.textPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = path,
                    onValueChange = { path = it },
                    label = { Text(strings.folderPathLabel) },
                    placeholder = { Text("E:\\Projects\\MyApp") },
                    singleLine = true,
                    colors = GravityTheme.textFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(strings.aliasOptionalLabel) },
                    singleLine = true,
                    colors = GravityTheme.textFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(strings.createFolderIfMissing, fontSize = 13.sp, color = palette.textPrimary, modifier = Modifier.weight(1f))
                    GravitySwitch(checked = createDir, onCheckedChange = { createDir = it })
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(strings.initGitRepo, fontSize = 13.sp, color = palette.textPrimary, modifier = Modifier.weight(1f))
                    GravitySwitch(checked = initGit, onCheckedChange = { initGit = it })
                }
                err?.let {
                    Text(
                        text = it,
                        fontSize = 12.sp,
                        color = palette.onDangerContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(palette.dangerContainer)
                            .padding(8.dp),
                    )
                }
            }
        },
        confirmButton = {
            GravityPrimaryButton(
                enabled = !busy && path.isNotBlank(),
                onClick = {
                    busy = true
                    err = null
                    scope.launch {
                        val msg = onAdd(path, name.takeIf { it.isNotBlank() }, createDir, initGit)
                        busy = false
                        if (msg != null) err = msg
                    }
                },
            ) {
                Text(if (busy) strings.savingLabel else strings.addProjectAction, maxLines = 1, softWrap = false)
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
private fun EditProjectDialog(
    project: ProjectDto,
    models: List<Pair<String, String>>,
    onDismiss: () -> Unit,
    onSave: suspend (name: String, path: String, defaultModel: String, defaultMode: String) -> String?,
) {
    val palette = GravityTheme.colors
    val strings = GravityStrings.current
    var name by remember { mutableStateOf(project.name) }
    var path by remember { mutableStateOf(project.path) }
    var defaultModel by remember { mutableStateOf(project.default_model.orEmpty()) }
    var defaultMode by remember { mutableStateOf(project.default_mode.orEmpty()) }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        containerColor = palette.panelSurface,
        title = { Text(strings.editProjectDialogTitle, fontSize = 16.sp, color = palette.textPrimary) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(strings.displayNameLabel) },
                    singleLine = true,
                    colors = GravityTheme.textFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = path,
                    onValueChange = { path = it },
                    label = { Text(strings.pcPathLabel) },
                    singleLine = true,
                    colors = GravityTheme.textFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(strings.defaultModeForProject, fontSize = 12.sp, color = palette.textMuted)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val modes = listOf("" to strings.followGlobalDefault) + AgentMode.entries.map { it.cliValue to strings.modeShortLabel(it) }
                    modes.forEach { (cliVal, label) ->
                        val sel = defaultMode == cliVal
                        Text(
                            text = label,
                            fontSize = 12.sp,
                            fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (sel) palette.onAccentContainer else palette.textPrimary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(99.dp))
                                .background(if (sel) palette.accentContainer else palette.panelElevated)
                                .clickable { defaultMode = cliVal }
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                }
                if (models.isNotEmpty()) {
                    Text(strings.defaultModelForProject, fontSize = 12.sp, color = palette.textMuted)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        val list = listOf("" to strings.followGlobalDefault) + models
                        list.forEach { (id, label) ->
                            val sel = defaultModel == id
                            Text(
                                text = label,
                                fontSize = 11.5.sp,
                                fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (sel) palette.onAccentContainer else palette.textPrimary,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(99.dp))
                                    .background(if (sel) palette.accentContainer else palette.panelElevated)
                                    .clickable { defaultModel = id }
                                    .padding(horizontal = 10.dp, vertical = 5.dp),
                            )
                        }
                    }
                }
                err?.let {
                    Text(
                        text = it,
                        fontSize = 12.sp,
                        color = palette.onDangerContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(palette.dangerContainer)
                            .padding(8.dp),
                    )
                }
            }
        },
        confirmButton = {
            GravityPrimaryButton(
                enabled = !busy && name.isNotBlank() && path.isNotBlank(),
                onClick = {
                    busy = true
                    err = null
                    scope.launch {
                        val msg = onSave(name, path, defaultModel, defaultMode)
                        busy = false
                        if (msg != null) err = msg
                    }
                },
            ) {
                Text(if (busy) strings.savingLabel else strings.saveAction, maxLines = 1, softWrap = false)
            }
        },
        dismissButton = {
            GravityOutlinedButton(enabled = !busy, onClick = onDismiss) {
                Text(strings.cancelAction, maxLines = 1, softWrap = false)
            }
        },
    )
}
