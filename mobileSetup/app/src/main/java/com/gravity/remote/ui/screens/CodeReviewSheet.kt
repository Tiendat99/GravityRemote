package com.gravity.remote.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gravity.remote.data.model.CodeReviewFindingDto
import com.gravity.remote.data.model.CodeReviewSnapshotDto
import com.gravity.remote.ui.components.GravityOutlinedButton
import com.gravity.remote.ui.components.GravityPrimaryButton
import com.gravity.remote.ui.theme.GravityTheme

object BranchSafetyGuard {
    fun evaluate(currentBranch: String?, reviewBranch: String?): String? {
        val cur = currentBranch?.trim().orEmpty()
        if (cur.equals("main", ignoreCase = true) || cur.equals("master", ignoreCase = true)) {
            return "Branch-Safety Guard: working directly on protected branch '$cur'."
        }
        val rev = reviewBranch?.trim().orEmpty()
        if (rev.isNotEmpty() && cur.isNotEmpty() && !rev.equals(cur, ignoreCase = true)) {
            return "Branch-Safety Guard: active branch '$cur' differs from reviewed branch '$rev'."
        }
        return null
    }
}

@Composable
fun FindingsBar(
    findings: List<CodeReviewFindingDto>,
    branchSafetyWarning: String?,
    onStartReview: () -> Unit,
    onOpenSheet: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = GravityTheme.colors
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(palette.panelElevated)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(Icons.Outlined.BugReport, contentDescription = null, tint = palette.accent, modifier = Modifier.size(16.dp))
                Text(
                    text = if (findings.isEmpty()) "AI Code Review · Ready"
                    else "Findings (${findings.count { !it.is_fixed }} open / ${findings.size})",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                GravityOutlinedButton(onClick = onStartReview) {
                    Text("Scan", maxLines = 1, softWrap = false)
                }
                if (findings.isNotEmpty()) {
                    GravityPrimaryButton(onClick = onOpenSheet) {
                        Text("Inspect", maxLines = 1, softWrap = false)
                    }
                }
            }
        }
        if (!branchSafetyWarning.isNullOrBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(palette.warn.copy(alpha = 0.14f))
                    .border(1.dp, palette.warn.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 8.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(Icons.Outlined.Shield, contentDescription = null, tint = palette.warn, modifier = Modifier.size(14.dp))
                Text(text = branchSafetyWarning, fontSize = 11.sp, color = palette.warn)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CodeReviewSheet(
    review: CodeReviewSnapshotDto?,
    currentBranch: String?,
    isVietnamese: Boolean,
    onApplyFix: (CodeReviewFindingDto) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = GravityTheme.colors
    var fixingIds by remember { mutableStateOf(setOf<String>()) }
    val branchWarning = BranchSafetyGuard.evaluate(currentBranch, review?.branch)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = palette.panelSurface,
        contentColor = palette.textPrimary,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .padding(bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = if (isVietnamese) "Duyệt mã nguồn AI (Code Review)" else "Guided AI Code Review",
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.textPrimary,
            )
            if (review != null && review.summary.isNotBlank()) {
                Text(text = review.summary, fontSize = 12.5.sp, color = palette.textSecondary)
            }
            if (!branchWarning.isNullOrBlank()) {
                Text(
                    text = branchWarning,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.warn,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(palette.warn.copy(alpha = 0.14f))
                        .padding(8.dp),
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val findings = review?.findings.orEmpty()
                if (findings.isEmpty()) {
                    Text(
                        text = if (isVietnamese) "Không phát hiện vấn đề nào." else "No findings reported.",
                        fontSize = 12.5.sp,
                        color = palette.textMuted,
                    )
                } else {
                    findings.forEach { finding ->
                        val isFixing = fixingIds.contains(finding.id)
                        val sevColor = when (finding.severity.lowercase()) {
                            "high", "critical" -> palette.danger
                            "medium" -> palette.warn
                            else -> palette.accent
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(palette.panelElevated)
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "${finding.severity.uppercase()} · ${finding.title}",
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = sevColor,
                                    modifier = Modifier.weight(1f),
                                )
                                GravityPrimaryButton(
                                    enabled = !finding.is_fixed && !isFixing,
                                    onClick = {
                                        fixingIds = fixingIds + finding.id
                                        onApplyFix(finding)
                                    },
                                ) {
                                    Icon(Icons.Outlined.Build, contentDescription = null, modifier = Modifier.size(14.dp))
                                    Spacer(modifier = Modifier.size(4.dp))
                                    Text(
                                        text = when {
                                            finding.is_fixed -> if (isVietnamese) "Đã sửa" else "Fixed"
                                            isFixing -> "Fixing…"
                                            else -> "Fix"
                                        },
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            }
                            if (finding.file.isNotBlank()) {
                                Text(
                                    text = "${finding.file}:${finding.line_start}-${finding.line_end}",
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = palette.accent,
                                )
                            }
                            if (finding.description.isNotBlank()) {
                                Text(text = finding.description, fontSize = 12.sp, color = palette.textPrimary)
                            }
                            if (finding.suggested_fix.isNotBlank()) {
                                Text(text = "Fix: ${finding.suggested_fix}", fontSize = 11.5.sp, color = palette.textSecondary)
                            }
                        }
                    }
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                GravityOutlinedButton(onClick = onDismiss) {
                    Text(if (isVietnamese) "Đóng" else "Close", maxLines = 1, softWrap = false)
                }
            }
        }
    }
}
