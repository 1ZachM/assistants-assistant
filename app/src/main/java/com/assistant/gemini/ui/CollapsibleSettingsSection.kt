package com.assistant.gemini.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * Stable identifiers for every collapsible, re-arrangeable section on the Settings screen.
 */
enum class SettingsSectionId(val defaultTitle: String) {
    CRASH_SOS("Crash & Violent-Shock SOS"),
    GESTURES_RIDING("Camera Gestures, Riding & Bubbles"),
    TRIGGERS_WAKE("Triggers, Wake Word & Digital Assistant"),
    AI_PROVIDER("AI Provider & Models"),
    VOICE_TTS("Voice, TTS & Conversation Timing"),
    BATTERY_GUARD("Low-Battery Auto-Shutoff"),
    MEMORY_DRIVE("AI Learning Memory & Drive Sync"),
    KNOWLEDGE_BASE("AI Capabilities & Knowledge Folder"),
    SETTINGS_BACKUP("Settings Backup & Multi-Device Restore"),
    PORTER("Porter / Shizuku Privileged Control"),
    TASKER("Tasker Automation"),
    TELEGRAM("Telegram Messaging & Accessibility"),
    OSMAND("OsmAnd+ Navigation & Favorites"),
    WEAR_COMPANION("Pixel Watch / Wear OS Bridge"),
    APPEARANCE("Appearance, Theme & Accent Color"),
    DIAGNOSTICS("Error Log & Bug Reports"),
    UPDATES("App Updates (GitHub)"),
    HELP_ABOUT("Setup Guide, Help & About");

    companion object {
        val DEFAULT_ORDER: List<SettingsSectionId> = entries.toList()
    }
}

/**
 * Pure, unit-testable ordering helpers for the re-arrangeable Settings page.
 */
object SettingsSectionOrderHelper {

    fun normalize(savedIds: List<String>): List<SettingsSectionId> {
        val byName = SettingsSectionId.entries.associateBy { it.name }
        val resolved = linkedSetOf<SettingsSectionId>()
        savedIds.forEach { raw ->
            byName[raw.trim()]?.let { resolved.add(it) }
        }
        // Always append any newly introduced sections in their default order
        SettingsSectionId.DEFAULT_ORDER.forEach { resolved.add(it) }
        return resolved.toList()
    }

    fun moveUp(order: List<SettingsSectionId>, target: SettingsSectionId): List<SettingsSectionId> {
        val idx = order.indexOf(target)
        if (idx <= 0) return order
        val mutable = order.toMutableList()
        val prev = mutable[idx - 1]
        mutable[idx - 1] = target
        mutable[idx] = prev
        return mutable
    }

    fun moveDown(order: List<SettingsSectionId>, target: SettingsSectionId): List<SettingsSectionId> {
        val idx = order.indexOf(target)
        if (idx < 0 || idx >= order.lastIndex) return order
        val mutable = order.toMutableList()
        val next = mutable[idx + 1]
        mutable[idx + 1] = target
        mutable[idx] = next
        return mutable
    }
}

/**
 * Rounded-edge dark gray header card for each Settings section with:
 * - Title & live summary on the left
 * - Optional quick On/Off [Switch] on the right for toggleable features
 * - Reorder Up/Down arrows when in Reorder Mode
 * - Expand / Collapse chevron arrow revealing the feature's full settings underneath
 */
@Composable
fun CollapsibleSettingsSection(
    title: String,
    subtitle: String = "",
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    modifier: Modifier = Modifier,
    toggleChecked: Boolean? = null,
    onToggleCheckedChange: ((Boolean) -> Unit)? = null,
    reorderMode: Boolean = false,
    canMoveUp: Boolean = false,
    canMoveDown: Boolean = false,
    onMoveUp: (() -> Unit)? = null,
    onMoveDown: (() -> Unit)? = null,
    content: @Composable () -> Unit
) {
    val headerBg = Color(0xFF262A33)
    val headerBorder = Color(0xFF3A404D)
    val headerText = Color(0xFFF3F4F6)
    val headerSubtext = Color(0xFF9CA3AF)

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .clickable(onClick = onToggleExpand),
            shape = RoundedCornerShape(14.dp),
            color = headerBg,
            border = BorderStroke(1.dp, headerBorder)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = headerText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (subtitle.isNotBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = headerSubtext,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (reorderMode) {
                    IconButton(
                        enabled = canMoveUp,
                        onClick = { onMoveUp?.invoke() }
                    ) {
                        Icon(
                            imageVector = Icons.Default.KeyboardArrowUp,
                            contentDescription = "Move section up",
                            tint = if (canMoveUp) Color(0xFF38BDF8) else headerSubtext.copy(alpha = 0.35f)
                        )
                    }
                    IconButton(
                        enabled = canMoveDown,
                        onClick = { onMoveDown?.invoke() }
                    ) {
                        Icon(
                            imageVector = Icons.Default.KeyboardArrowDown,
                            contentDescription = "Move section down",
                            tint = if (canMoveDown) Color(0xFF38BDF8) else headerSubtext.copy(alpha = 0.35f)
                        )
                    }
                } else {
                    if (toggleChecked != null && onToggleCheckedChange != null) {
                        Switch(
                            checked = toggleChecked,
                            onCheckedChange = onToggleCheckedChange
                        )
                    }
                    Icon(
                        imageVector = if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                        contentDescription = if (expanded) "Collapse section" else "Expand section",
                        tint = headerText
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = expanded && !reorderMode,
            enter = expandVertically(),
            exit = shrinkVertically()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp, bottom = 4.dp)
            ) {
                content()
            }
        }
    }
}
