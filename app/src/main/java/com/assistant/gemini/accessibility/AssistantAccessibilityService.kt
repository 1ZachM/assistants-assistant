package com.assistant.gemini.accessibility

import android.accessibilityservice.AccessibilityService
import android.os.Bundle
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.assistant.gemini.data.AppPreferences
import com.assistant.gemini.trigger.HardwareTriggerDetector
import com.assistant.gemini.trigger.TriggerCoordinator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class ScreenNodeSummary(
    val text: String,
    val contentDescription: String,
    val className: String,
    val viewId: String,
    val isClickable: Boolean,
    val isEditable: Boolean
)

class AssistantAccessibilityService : AccessibilityService() {

    private lateinit var preferences: AppPreferences
    private val hardwareTriggerDetector = HardwareTriggerDetector()

    override fun onServiceConnected() {
        super.onServiceConnected()
        preferences = AppPreferences(applicationContext)
        _instance = this
        _isConnected.value = true
    }

    override fun onKeyEvent(event: KeyEvent?): Boolean {
        if (event == null) return super.onKeyEvent(null)
        val prefs = if (::preferences.isInitialized) preferences else AppPreferences(applicationContext)
        val triggerType = prefs.buttonTriggerType
        val triggered = hardwareTriggerDetector.onKeyEvent(
            triggerType = triggerType,
            keyCode = event.keyCode,
            action = event.action,
            repeatCount = event.repeatCount
        )
        if (triggered) {
            TriggerCoordinator.fireVoiceTrigger(
                context = applicationContext,
                preferences = prefs,
                source = "hardware_button:${triggerType.name}"
            )
            return true
        }
        return super.onKeyEvent(event)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString()
        if (!pkg.isNullOrBlank()) {
            _currentPackage.value = pkg
        }
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        super.onDestroy()
        hardwareTriggerDetector.reset()
        if (_instance === this) {
            _instance = null
        }
        _isConnected.value = false
    }

    fun getRootNodeSafe(): AccessibilityNodeInfo? = runCatching { rootInActiveWindow }.getOrNull()

    fun dumpScreenSummary(maxNodes: Int = 50): String {
        val root = getRootNodeSafe() ?: return "No active window available."
        val items = mutableListOf<ScreenNodeSummary>()
        collectNodes(root) { node ->
            if (items.size >= maxNodes) return@collectNodes
            val text = node.text?.toString()?.trim().orEmpty()
            val desc = node.contentDescription?.toString()?.trim().orEmpty()
            if (text.isNotEmpty() || desc.isNotEmpty() || node.isEditable) {
                items += ScreenNodeSummary(
                    text = text,
                    contentDescription = desc,
                    className = node.className?.toString()?.substringAfterLast('.') ?: "",
                    viewId = node.viewIdResourceName?.substringAfterLast('/') ?: "",
                    isClickable = node.isClickable,
                    isEditable = node.isEditable
                )
            }
        }
        if (items.isEmpty()) return "Screen has no readable text or interactive elements."
        return buildString {
            appendLine("Active package: ${_currentPackage.value.ifBlank { root.packageName?.toString().orEmpty() }}")
            items.forEachIndexed { idx, item ->
                val flags = buildList {
                    if (item.isClickable) add("clickable")
                    if (item.isEditable) add("editable")
                }.joinToString(",")
                val label = listOf(item.text, item.contentDescription)
                    .filter { it.isNotBlank() }
                    .distinct()
                    .joinToString(" | ")
                appendLine("[$idx] ${item.className} ($flags) \"$label\" id=${item.viewId}")
            }
        }
    }

    fun collectNodes(
        root: AccessibilityNodeInfo?,
        visitor: (AccessibilityNodeInfo) -> Unit
    ) {
        if (root == null) return
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            visitor(current)
            for (i in 0 until current.childCount) {
                current.getChild(i)?.let { queue.add(it) }
            }
        }
    }

    fun findFirstNode(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        val root = getRootNodeSafe() ?: return null
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            if (predicate(current)) return current
            for (i in 0 until current.childCount) {
                current.getChild(i)?.let { queue.add(it) }
            }
        }
        return null
    }

    fun findAllNodes(predicate: (AccessibilityNodeInfo) -> Boolean): List<AccessibilityNodeInfo> {
        val root = getRootNodeSafe() ?: return emptyList()
        val matches = mutableListOf<AccessibilityNodeInfo>()
        collectNodes(root) { node ->
            if (predicate(node)) matches += node
        }
        return matches
    }

    fun clickNodeOrClickableParent(node: AccessibilityNodeInfo): Boolean {
        var current: AccessibilityNodeInfo? = node
        var depth = 0
        while (current != null && depth < 6) {
            if (current.isClickable && current.isEnabled) {
                if (current.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    return true
                }
            }
            current = current.parent
            depth++
        }
        return node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    fun setText(node: AccessibilityNodeInfo, text: String): Boolean {
        node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        return node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    fun clickByText(query: String): Boolean {
        val needle = query.trim().lowercase()
        if (needle.isEmpty()) return false
        val target = findFirstNode { node ->
            val text = node.text?.toString()?.lowercase().orEmpty()
            val desc = node.contentDescription?.toString()?.lowercase().orEmpty()
            text == needle || desc == needle || text.contains(needle) || desc.contains(needle)
        } ?: return false
        return clickNodeOrClickableParent(target)
    }

    fun typeIntoField(targetHintOrLabel: String?, text: String): Boolean {
        val editable = if (!targetHintOrLabel.isNullOrBlank()) {
            val needle = targetHintOrLabel.trim().lowercase()
            findFirstNode { node ->
                if (!node.isEditable) return@findFirstNode false
                val hint = node.hintText?.toString()?.lowercase().orEmpty()
                val existing = node.text?.toString()?.lowercase().orEmpty()
                val desc = node.contentDescription?.toString()?.lowercase().orEmpty()
                hint.contains(needle) || existing.contains(needle) || desc.contains(needle)
            }
        } else null

        val target = editable ?: findFirstNode { it.isEditable && it.isFocused }
            ?: findFirstNode { it.isEditable }
            ?: return false

        return setText(target, text)
    }

    fun scrollScreen(forward: Boolean): Boolean {
        val scrollable = findFirstNode { it.isScrollable } ?: return false
        val action = if (forward) {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
        } else {
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        }
        return scrollable.performAction(action)
    }

    fun pressBack(): Boolean = performGlobalAction(GLOBAL_ACTION_BACK)
    fun pressHome(): Boolean = performGlobalAction(GLOBAL_ACTION_HOME)

    companion object {
        @Volatile
        private var _instance: AssistantAccessibilityService? = null

        val instance: AssistantAccessibilityService?
            get() = _instance

        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

        private val _currentPackage = MutableStateFlow("")
        val currentPackage: StateFlow<String> = _currentPackage.asStateFlow()
    }
}
