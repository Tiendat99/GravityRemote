package com.gravity.remote.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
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
    val pcStates by coordinator.pcStates.collectAsState()
    val activeProjectId by coordinator.activeProjectId.collectAsState()
    val desktopProjectsMap by coordinator.desktopProjects.collectAsState()
    val scope = rememberCoroutineScope()

    var selectedPcId by remember(initialPcId, pcStates) {
        mutableStateOf(
            initialPcId?.takeIf { pcStates.containsKey(it) }
                ?: pcStates.keys.firstOrNull()
        )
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
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Quản lý Project Antigravity",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary,
                    )
                    Text(
                        text = "Thêm, sửa, ghim hoặc đồng bộ project từ Antigravity Desktop",
                        fontSize = 12.sp,
                        color = palette.textMuted,
                    )
                }
                if (pcState != null && pcState.isOnline && pcState.profile.hasValidToken) {
                    Button(
                        onClick = { showAddDialog = true },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.primaryButtonBg,
                            contentColor = palette.primaryButtonText,
                        ),
                    ) {
                        Icon(Icons.Outlined.Add, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Thêm", fontSize = 12.5.sp)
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
                    text = "Hãy chọn một Desktop đang Online và đã ghép đôi để quản lý Project.",
                    fontSize = 13.sp,
                    color = palette.onWarnContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.warnContainer)
                        .padding(12.dp),
                )
            } else {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Tìm project theo tên hoặc đường dẫn...", fontSize = 13.sp) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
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
                    text = "Project trên ${pcState.profile.displayName} (${filteredProjects.size})",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textSecondary,
                )

                if (filteredProjects.isEmpty()) {
                    Text(
                        text = "Chưa có project khớp tìm kiếm.",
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
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(if (isSelected) palette.accentSoft else palette.panelElevated)
                                    .border(
                                        1.dp,
                                        if (isSelected) palette.accent else palette.border,
                                        RoundedCornerShape(14.dp),
                                    )
                                    .clickable {
                                        onSelectProjectAndClose(pcState.profile.id, proj.id)
                                    }
                                    .padding(12.dp),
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
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Icon(
                                            Icons.Outlined.Folder,
                                            contentDescription = null,
                                            tint = if (isSelected) palette.accent else palette.textSecondary,
                                            modifier = Modifier.size(17.dp),
                                        )
                                        Text(
                                            text = proj.name,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = palette.textPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (proj.pinned) {
                                            SemanticBadge("Ghim", palette.onOkContainer, palette.okContainer)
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
                                                contentDescription = "Ghim project",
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
                                                contentDescription = "Sửa project",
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
                                                contentDescription = "Xóa project",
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
                                        SemanticBadge("Desktop", palette.onInfoContainer, palette.infoContainer)
                                    }
                                    if (proj.active_session_count > 0) {
                                        SemanticBadge(
                                            "${proj.active_session_count} phiên mở",
                                            palette.onOkContainer,
                                            palette.okContainer,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(color = palette.border)

                // Discovered Antigravity Desktop Workspaces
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
                            text = "Workspace từ Antigravity Desktop",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textPrimary,
                        )
                    }
                    IconButton(
                        onClick = { coordinator.refreshDesktopProjects(pcState.profile.id) },
                        modifier = Modifier.size(30.dp),
                    ) {
                        Icon(Icons.Outlined.Refresh, "Quét lại Desktop", tint = palette.accent, modifier = Modifier.size(17.dp))
                    }
                }

                val notYetManaged = desktopProjects.filter { !it.is_managed }
                if (notYetManaged.isEmpty()) {
                    Text(
                        text = if (desktopProjects.isEmpty()) {
                            "Không có thêm workspace nào chưa đồng bộ từ Antigravity Desktop."
                        } else {
                            "Tất cả ${desktopProjects.size} workspace của Antigravity Desktop đã được đồng bộ."
                        },
                        fontSize = 12.sp,
                        color = palette.textMuted,
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        notYetManaged.forEach { d ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(palette.panelElevated)
                                    .border(1.dp, palette.border, RoundedCornerShape(12.dp))
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                    Text(
                                        text = "${d.name} (${d.conversation_count} hội thoại)",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = palette.textPrimary,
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
                                OutlinedButton(
                                    onClick = {
                                        scope.launch {
                                            coordinator.addProject(
                                                pcId = pcState.profile.id,
                                                path = d.path,
                                                name = d.name,
                                                source = "desktop",
                                            ).onSuccess {
                                                coordinator.showToast("Đã nhập project ${it.name}")
                                            }.onFailure {
                                                coordinator.showToast(it.message ?: "Lỗi nhập project")
                                            }
                                        }
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                ) {
                                    Text("+ Nhập", fontSize = 12.sp, color = palette.accent)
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
                    coordinator.showToast("Đã thêm project ${res.getOrNull()?.name}")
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
                        coordinator.showToast("Đã cập nhật ${res.getOrNull()?.name}")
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
                title = { Text("Gỡ project '${proj.name}'?", color = palette.textPrimary, fontSize = 16.sp) },
                text = {
                    Text(
                        "Thao tác này chỉ gỡ project khỏi danh sách quản lý của Gravity Remote trên ${pcState.profile.displayName}, không xóa tệp trên ổ đĩa PC.",
                        fontSize = 13.sp,
                        color = palette.textSecondary,
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            val target = proj
                            deletingProject = null
                            scope.launch {
                                coordinator.deleteProject(pcState.profile.id, target.id)
                                    .onSuccess { coordinator.showToast("Đã gỡ ${target.name}") }
                                    .onFailure { coordinator.showToast(it.message ?: "Lỗi gỡ project") }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.danger,
                            contentColor = androidx.compose.ui.graphics.Color.White,
                        ),
                    ) {
                        Text("Gỡ")
                    }
                },
                dismissButton = {
                    OutlinedButton(onClick = { deletingProject = null }) {
                        Text("Hủy", color = palette.textPrimary)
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
        title = { Text("Thêm Project trên $pcName", fontSize = 16.sp, color = palette.textPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = path,
                    onValueChange = { path = it },
                    label = { Text("Đường dẫn thư mục trên PC") },
                    placeholder = { Text("E:\\Projects\\MyApp") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Tên hiển thị (tùy chọn)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Tạo thư mục nếu chưa có", fontSize = 13.sp, color = palette.textPrimary, modifier = Modifier.weight(1f))
                    GravitySwitch(checked = createDir, onCheckedChange = { createDir = it })
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Khởi tạo Git (git init)", fontSize = 13.sp, color = palette.textPrimary, modifier = Modifier.weight(1f))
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
            Button(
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
                colors = ButtonDefaults.buttonColors(
                    containerColor = palette.primaryButtonBg,
                    contentColor = palette.primaryButtonText,
                ),
            ) {
                Text(if (busy) "Đang lưu..." else "Thêm Project")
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
private fun EditProjectDialog(
    project: ProjectDto,
    models: List<Pair<String, String>>,
    onDismiss: () -> Unit,
    onSave: suspend (name: String, path: String, defaultModel: String, defaultMode: String) -> String?,
) {
    val palette = GravityTheme.colors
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
        title = { Text("Sửa Project", fontSize = 16.sp, color = palette.textPrimary) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Tên hiển thị") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = path,
                    onValueChange = { path = it },
                    label = { Text("Đường dẫn trên PC") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("Mode mặc định cho Project", fontSize = 12.sp, color = palette.textMuted)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val modes = listOf("" to "Theo chung") + AgentMode.entries.map { it.cliValue to it.shortLabel }
                    modes.forEach { (cliVal, label) ->
                        val sel = defaultMode == cliVal
                        Text(
                            text = label,
                            fontSize = 12.sp,
                            fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (sel) palette.onInfoContainer else palette.textPrimary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(99.dp))
                                .background(if (sel) palette.infoContainer else palette.panelElevated)
                                .border(1.dp, if (sel) palette.accent else palette.border, RoundedCornerShape(99.dp))
                                .clickable { defaultMode = cliVal }
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                }
                if (models.isNotEmpty()) {
                    Text("Model mặc định cho Project", fontSize = 12.sp, color = palette.textMuted)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        val list = listOf("" to "Theo chung") + models
                        list.forEach { (id, label) ->
                            val sel = defaultModel == id
                            Text(
                                text = label,
                                fontSize = 11.5.sp,
                                fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (sel) palette.onInfoContainer else palette.textPrimary,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(99.dp))
                                    .background(if (sel) palette.infoContainer else palette.panelElevated)
                                    .border(1.dp, if (sel) palette.accent else palette.border, RoundedCornerShape(99.dp))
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
            Button(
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
                colors = ButtonDefaults.buttonColors(
                    containerColor = palette.primaryButtonBg,
                    contentColor = palette.primaryButtonText,
                ),
            ) {
                Text(if (busy) "Đang lưu..." else "Lưu")
            }
        },
        dismissButton = {
            OutlinedButton(enabled = !busy, onClick = onDismiss) {
                Text("Hủy", color = palette.textPrimary)
            }
        },
    )
}
