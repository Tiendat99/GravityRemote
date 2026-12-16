package com.gravity.remote.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gravity.remote.data.model.AsideEntryDto
import com.gravity.remote.ui.components.GravityOutlinedButton
import com.gravity.remote.ui.components.GravityPrimaryButton
import com.gravity.remote.ui.theme.GravityTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SideChatSheet(
    anchorSnippet: String?,
    asides: List<AsideEntryDto>,
    isVietnamese: Boolean,
    onAskAside: (question: String, simpleMode: Boolean, breakDown: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = GravityTheme.colors
    var simpleMode by remember { mutableStateOf(true) }
    var draftQuestion by remember { mutableStateOf("") }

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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(Icons.Outlined.Lock, contentDescription = null, tint = palette.accent, modifier = Modifier.size(16.dp))
                    Text(
                        text = if (isVietnamese) "Hội thoại phụ (Chỉ đọc)" else "Side Chat (Read-Only)",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary,
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = if (isVietnamese) "Đơn giản" else "Simple",
                        fontSize = 12.sp,
                        color = palette.textSecondary,
                    )
                    Switch(
                        checked = simpleMode,
                        onCheckedChange = { simpleMode = it },
                    )
                }
            }

            if (!anchorSnippet.isNullOrBlank()) {
                // MessageChip anchored to the selected turn snippet
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(palette.panelElevated)
                        .border(1.dp, palette.accent.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(Icons.Outlined.ChatBubbleOutline, contentDescription = null, tint = palette.accent, modifier = Modifier.size(14.dp))
                    Text(
                        text = anchorSnippet,
                        fontSize = 11.5.sp,
                        color = palette.textSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 280.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (asides.isEmpty()) {
                    Text(
                        text = if (isVietnamese) {
                            "Hỏi nhanh về lượt trả lời này mà không làm nhiễu lịch sử chính hoặc sửa tệp."
                        } else {
                            "Ask clarifying questions about this turn without touching main history or files."
                        },
                        fontSize = 12.5.sp,
                        color = palette.textMuted,
                    )
                } else {
                    asides.forEach { aside ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(palette.panelElevated)
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = aside.question,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.accent,
                            )
                            Text(
                                text = aside.answer,
                                fontSize = 12.5.sp,
                                lineHeight = 18.sp,
                                color = palette.textPrimary,
                            )
                            if (!aside.decision_needed.isNullOrBlank()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(palette.warn.copy(alpha = 0.14f))
                                        .border(1.dp, palette.warn.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                                        .padding(horizontal = 8.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = palette.warn, modifier = Modifier.size(15.dp))
                                    Text(
                                        text = aside.decision_needed,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = palette.warn,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            OutlinedTextField(
                value = draftQuestion,
                onValueChange = { draftQuestion = it },
                placeholder = {
                    Text(
                        text = if (isVietnamese) "Hỏi phụ (không sửa lịch sử chính)..." else "Ask aside (read-only)...",
                        fontSize = 13.sp,
                    )
                },
                minLines = 2,
                maxLines = 4,
                colors = GravityTheme.textFieldColors(),
                modifier = Modifier.fillMaxWidth(),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GravityOutlinedButton(
                    enabled = !anchorSnippet.isNullOrBlank() || draftQuestion.isNotBlank(),
                    onClick = {
                        val q = draftQuestion.trim().ifBlank {
                            if (isVietnamese) "Giải thích chi tiết từng bước" else "Break down step by step"
                        }
                        onAskAside(q, simpleMode, true)
                        draftQuestion = ""
                    },
                ) {
                    Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.size(4.dp))
                    Text("Break down", maxLines = 1, softWrap = false)
                }
                Spacer(modifier = Modifier.weight(1f))
                GravityPrimaryButton(
                    enabled = draftQuestion.isNotBlank(),
                    onClick = {
                        onAskAside(draftQuestion.trim(), simpleMode, false)
                        draftQuestion = ""
                    },
                ) {
                    Text(if (isVietnamese) "Hỏi phụ" else "Ask aside", maxLines = 1, softWrap = false)
                }
            }
        }
    }
}
