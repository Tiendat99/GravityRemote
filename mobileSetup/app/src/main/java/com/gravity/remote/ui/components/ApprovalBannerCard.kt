package com.gravity.remote.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gravity.remote.data.model.ApprovalOption
import com.gravity.remote.data.model.WsEvent
import com.gravity.remote.security.BiometricLockHelper
import com.gravity.remote.security.StepUpDangerClassifier
import com.gravity.remote.security.StepUpReason
import com.gravity.remote.ui.i18n.GravityStrings
import com.gravity.remote.ui.theme.GravityTheme
import kotlinx.coroutines.delay

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ApprovalBannerCard(
    approval: WsEvent.ApprovalRequired,
    onDecision: (String) -> Unit,
    modifier: Modifier = Modifier,
    pcName: String? = null,
    projectName: String? = null,
    isSubmitting: Boolean = false,
) {
    val palette = GravityTheme.colors
    val strings = GravityStrings.current
    val context = LocalContext.current
    val isHighRisk = remember(approval.requestId, approval.isDangerous, approval.requiresStepUp, approval.detail) {
        StepUpDangerClassifier.requiresStepUpForApproval(approval)
    }
    var stepUpCancelledMsg by remember(approval.requestId) { mutableStateOf<String?>(null) }
    var showRaw by remember(approval.requestId) { mutableStateOf(false) }
    var chosenOptionId by remember(approval.requestId) { mutableStateOf<String?>(null) }
    var wasSubmitting by remember(approval.requestId) { mutableStateOf(false) }
    var submitFailed by remember(approval.requestId) { mutableStateOf(false) }
    var remainingSec by remember(approval.requestId, approval.receivedAtMs) {
        val elapsed = ((System.currentTimeMillis() - approval.receivedAtMs) / 1000L).coerceAtLeast(0L)
        mutableLongStateOf((approval.timeoutSeconds - elapsed).coerceAtLeast(0L))
    }

    // Unlock buttons for retry if submission finished while approval is still pending (BUG-14 / EC-37)
    LaunchedEffect(isSubmitting, approval.requestId) {
        if (isSubmitting) {
            wasSubmitting = true
            submitFailed = false
        } else if (wasSubmitting) {
            wasSubmitting = false
            chosenOptionId = null
            submitFailed = true
        }
    }

    LaunchedEffect(approval.requestId, approval.receivedAtMs) {
        while (remainingSec > 0L) {
            delay(1000L)
            val elapsed = ((System.currentTimeMillis() - approval.receivedAtMs) / 1000L).coerceAtLeast(0L)
            remainingSec = (approval.timeoutSeconds - elapsed).coerceAtLeast(0L)
        }
    }

    val progress = (remainingSec.toFloat() / approval.timeoutSeconds.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(palette.panelSurface)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f),
            ) {
                if (isHighRisk) {
                    SemanticBadge(
                        if (strings.isVietnamese) "RỦI RO CAO" else "HIGH RISK",
                        palette.onDangerContainer,
                        palette.dangerContainer,
                    )
                } else {
                    SemanticBadge(strings.approvalBadge, palette.onWarnContainer, palette.warnContainer)
                }
                if (!pcName.isNullOrBlank() || !projectName.isNullOrBlank()) {
                    Text(
                        text = listOfNotNull(pcName?.takeIf { it.isNotBlank() }, projectName?.takeIf { it.isNotBlank() }).joinToString(" · "),
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Text(
                text = "${remainingSec}s",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = FontFamily.Monospace,
                color = palette.warn,
            )
        }

        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(99.dp)),
            color = palette.warn,
            trackColor = palette.panelElevated,
        )

        Text(
            text = approval.title.ifBlank { strings.approvalDefaultTitle },
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = palette.textPrimary,
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(palette.codeBg)
                .padding(10.dp)
                .heightIn(max = 110.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            Text(
                text = if (showRaw) approval.detail.ifBlank { approval.readableSummary } else approval.readableSummary,
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                color = palette.textPrimary,
            )
        }

        if (approval.detail.isNotBlank() && approval.detail != approval.readableSummary) {
            Text(
                text = if (showRaw) strings.hideDetail else strings.showDetailJson,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium,
                color = palette.accent,
                modifier = Modifier.clickable { showRaw = !showRaw },
            )
        }

        if (isHighRisk && (approval.dangerKinds.isNotEmpty() || approval.dangerReason.isNotBlank())) {
            val detailBanner = approval.dangerReason.ifBlank {
                approval.dangerKinds.joinToString(", ")
            }
            Text(
                text = if (strings.isVietnamese) {
                    "⚠ $detailBanner · Bắt buộc xác thực sinh trắc học & chỉ cho phép 1 lần"
                } else {
                    "⚠ $detailBanner · Step-up biometric required & clamped to Allow once"
                },
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium,
                color = palette.danger,
            )
        }

        if (!stepUpCancelledMsg.isNullOrBlank()) {
            Text(
                text = stepUpCancelledMsg.orEmpty(),
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium,
                color = palette.warn,
            )
        }

        val resolvedOptions = remember(approval.requestId, approval.options, approval.clampToAllowOnce, isHighRisk, strings) {
            val base = if (approval.options.isNotEmpty()) {
                approval.options.map { opt ->
                    val label = when {
                        opt.name.isNotBlank() && !opt.name.equals(opt.optionId, ignoreCase = true) -> opt.name
                        opt.kind.equals("allow_once", true) || opt.optionId.equals("allow_once", true) -> strings.allowOnce
                        opt.kind.equals("allow_always", true) || opt.optionId.equals("allow_always", true) -> strings.allowAlways
                        opt.kind.contains("reject", true) || opt.optionId.equals("deny", true) -> strings.deny
                        else -> opt.name.ifBlank { opt.optionId }
                    }
                    opt.copy(name = label.trim())
                }
            } else {
                listOf(
                    ApprovalOption("allow_once", "allow_once", strings.allowOnce),
                    ApprovalOption("allow_always", "allow_always", strings.allowAlways),
                    ApprovalOption("deny", "reject_once", strings.deny),
                )
            }
            val filtered = if (approval.clampToAllowOnce || isHighRisk) {
                base.filterNot {
                    it.kind.contains("always", ignoreCase = true) ||
                        it.optionId.contains("always", ignoreCase = true)
                }
            } else {
                base
            }
            filtered
                .distinctBy { it.optionId.trim().lowercase().ifBlank { it.name.trim().lowercase() } }
                .distinctBy { it.name.trim().lowercase() }
        }

        fun submitDecisionGuarded(optionId: String, isReject: Boolean) {
            stepUpCancelledMsg = null
            if (isReject || !isHighRisk) {
                submitFailed = false
                chosenOptionId = optionId
                onDecision(optionId)
                return
            }
            BiometricLockHelper.authenticateStepUp(
                context = context,
                reason = StepUpReason.DANGEROUS_APPROVAL,
                isVietnamese = strings.isVietnamese,
                detailHint = approval.readableSummary.take(120),
                onApproved = {
                    submitFailed = false
                    chosenOptionId = optionId
                    onDecision(optionId)
                },
                onCancelled = {
                    chosenOptionId = null
                    stepUpCancelledMsg = if (strings.isVietnamese) {
                        "Đã hủy xác thực sinh trắc học — lệnh chưa được gửi."
                    } else {
                        "Biometric authentication cancelled — command was not approved."
                    }
                },
            )
        }

        if (submitFailed) {
            Text(
                text = if (strings.isVietnamese) "Gửi thất bại — chạm để thử lại" else "Failed to send — tap to retry",
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium,
                color = palette.danger,
            )
        }

        val busy = isSubmitting || chosenOptionId != null
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            resolvedOptions.forEach { opt ->
                val isReject = opt.kind.contains("reject", ignoreCase = true) ||
                    opt.optionId.equals("deny", ignoreCase = true)
                val isAlways = opt.kind.contains("always", ignoreCase = true)
                val isAllow = opt.kind.startsWith("allow", ignoreCase = true)
                val isThisLoading = busy && chosenOptionId == opt.optionId

                if (isReject) {
                    OutlinedButton(
                        onClick = { submitDecisionGuarded(opt.optionId, isReject = true) },
                        enabled = !busy,
                        contentPadding = PaddingValues(vertical = 10.dp, horizontal = 12.dp),
                        shape = RoundedCornerShape(99.dp),
                        border = BorderStroke(1.dp, palette.dangerBorder),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = palette.dangerContainer,
                            contentColor = palette.onDangerContainer,
                        ),
                    ) {
                        if (isThisLoading) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = palette.onDangerContainer)
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(opt.name, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = palette.onDangerContainer, maxLines = 1, softWrap = false)
                    }
                } else if (isAllow && !isAlways) {
                    OutlinedButton(
                        onClick = { submitDecisionGuarded(opt.optionId, isReject = false) },
                        enabled = !busy,
                        contentPadding = PaddingValues(vertical = 10.dp, horizontal = 12.dp),
                        shape = RoundedCornerShape(99.dp),
                        border = BorderStroke(1.dp, palette.okBorder),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = palette.okContainer,
                            contentColor = palette.onOkContainer,
                        ),
                    ) {
                        if (isThisLoading) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = palette.onOkContainer)
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(opt.name, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = palette.onOkContainer, maxLines = 1, softWrap = false)
                    }
                } else {
                    val container = if (isAlways) palette.primaryButtonBg else palette.panelElevated
                    val contentColor = if (isAlways) palette.primaryButtonText else palette.textPrimary
                    Button(
                        onClick = { submitDecisionGuarded(opt.optionId, isReject = false) },
                        enabled = !busy,
                        contentPadding = PaddingValues(vertical = 10.dp, horizontal = 12.dp),
                        shape = RoundedCornerShape(99.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = container,
                            contentColor = contentColor,
                        ),
                    ) {
                        if (isThisLoading) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = contentColor)
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(opt.name, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = contentColor, maxLines = 1, softWrap = false)
                    }
                }
            }
        }
    }
}
