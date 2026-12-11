package com.assistant.gemini.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.assistant.gemini.data.AppPreferences

/**
 * Scrollable vertical duration selector supporting Off, 5s..5m, and Continuous.
 * Replaces the cramped button row so extended windows (> 30s) are easy to scroll and select.
 */
@Composable
fun FollowUpTimingScrollSelector(
    selectedSec: Int,
    includeOffOption: Boolean,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val options = if (includeOffOption) {
        AppPreferences.CONVERSATION_TIMEOUT_PRESETS
    } else {
        AppPreferences.CONVERSATION_TIMEOUT_PRESETS.filter { it != 0 }
    }
    val listState = rememberLazyListState()

    LaunchedEffect(selectedSec) {
        val idx = options.indexOf(selectedSec)
        if (idx >= 0) {
            listState.animateScrollToItem((idx - 1).coerceAtLeast(0))
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxWidth()
                .height(168.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.background)
                .border(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant,
                    shape = RoundedCornerShape(12.dp)
                ),
            contentPadding = PaddingValues(vertical = 6.dp, horizontal = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            itemsIndexed(options, key = { _, sec -> sec }) { _, sec ->
                val isSelected = sec == selectedSec
                val label = AppPreferences.formatFollowUpTimeout(sec)
                val hint = when {
                    sec == 0 -> "Close mic immediately after reply"
                    sec == AppPreferences.CONVERSATION_TIMEOUT_CONTINUOUS -> "Stay listening until stopped (Higher battery)"
                    sec > 30 -> "Extended window · auto re-arms mic"
                    else -> "Quick conversational reply"
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(
                            if (isSelected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surface.copy(alpha = 0.5f)
                            }
                        )
                        .clickable { onSelect(sec) }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        }
                    )
                    Text(
                        text = hint,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
            }
        }

        if (selectedSec == AppPreferences.CONVERSATION_TIMEOUT_CONTINUOUS || selectedSec > 30) {
            Text(
                text = "Battery note: Follow-up windows longer than 30s silently re-arm Android's speech recognizer while waiting. Say \"thanks\" or \"that's all\" to end early.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.tertiary
            )
        }
    }
}

@Composable
fun FollowUpTimingDialog(
    currentEnabled: Boolean,
    currentSec: Int,
    onApply: (enabled: Boolean, timeoutSec: Int) -> Unit,
    onDismiss: () -> Unit
) {
    val effectiveSelected = if (!currentEnabled) 0 else currentSec
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Conversation Follow-Up Timing",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Scroll to pick how long the mic stays open after a reply (5s up to 5m or Continuous):",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FollowUpTimingScrollSelector(
                    selectedSec = effectiveSelected,
                    includeOffOption = true,
                    onSelect = { sec ->
                        if (sec == 0) {
                            onApply(false, 0)
                        } else {
                            onApply(true, sec)
                        }
                        onDismiss()
                    }
                )
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) {
                Text("Done")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
