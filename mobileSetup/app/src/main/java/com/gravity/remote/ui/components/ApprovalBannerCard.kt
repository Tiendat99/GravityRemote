package com.gravity.remote.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gravity.remote.data.model.WsEvent
import com.gravity.remote.ui.i18n.GravityStrings
import com.gravity.remote.ui.theme.GravityTheme
import kotlinx.coroutines.delay

@Composable
fun ApprovalBannerCard(
    approval: WsEvent.ApprovalRequired,
    onDecision: (String) -> Unit,
    modifier: Modifier = Modifier,
    pcName: String? = null,
    projectName: String? = null,
) {
    val palette = GravityTheme.colors
    val strings = GravityStrings.current
    var showRaw by remember(approval.requestId) { mutableStateOf(false) }
    var remainingSec by remember(approval.requestId, approval.receivedAtMs) {
        val elapsed = ((System.currentTimeMillis() - approval.receivedAtMs) / 1000L).coerceAtLeast(0L)
        mutableLongStateOf((approval.timeoutSeconds - elapsed).coerceAtLeast(0L))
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
                SemanticBadge(strings.approvalBadge, palette.onWarnContainer, palette.warnContainer)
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

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                onClick = { onDecision("allow_once") },
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(vertical = 10.dp, horizontal = 4.dp),
                shape = RoundedCornerShape(99.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF146C2E),
                    contentColor = Color.White,
                ),
            ) {
                Text(strings.allowOnce, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, softWrap = false)
            }
            Button(
                onClick = { onDecision("allow_always") },
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(vertical = 10.dp, horizontal = 4.dp),
                shape = RoundedCornerShape(99.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF0B57D0),
                    contentColor = Color.White,
                ),
            ) {
                Text(strings.allowAlways, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, softWrap = false)
            }
            OutlinedButton(
                onClick = { onDecision("deny") },
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(vertical = 10.dp, horizontal = 4.dp),
                shape = RoundedCornerShape(99.dp),
                border = BorderStroke(1.dp, palette.dangerBorder),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = palette.dangerContainer,
                    contentColor = palette.onDangerContainer,
                ),
            ) {
                Text(strings.deny, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = palette.onDangerContainer, maxLines = 1, softWrap = false)
            }
        }
    }
}
