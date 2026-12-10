package com.assistant.gemini.trigger

import android.view.KeyEvent
import com.assistant.gemini.data.ButtonTriggerType

/**
 * Pure state machine that detects hardware key trigger gestures (double-tap, long-press, or
 * volume-up + volume-down chord) without blocking normal single volume presses.
 */
class HardwareTriggerDetector(
    private val doubleTapWindowMs: Long = 420L,
    private val longPressThresholdMs: Long = 600L,
    private val chordWindowMs: Long = 220L,
    private val cooldownMs: Long = 900L,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    private var lastTapKeyCode: Int = -1
    private var lastTapTimeMs: Long = 0L

    private var activeLongPressKeyCode: Int = -1
    private var activeLongPressDownMs: Long = 0L
    private var longPressFiredForCurrentHold: Boolean = false

    private var volUpDownMs: Long = 0L
    private var volDownDownMs: Long = 0L
    private var volUpHeld: Boolean = false
    private var volDownHeld: Boolean = false

    private var lastTriggerTimeMs: Long = 0L

    /**
     * Feeds a hardware key event into the detector.
     *
     * @return true if the configured trigger gesture fired (caller should consume the event and
     * launch assistant listening); false to let the OS handle the key normally.
     */
    fun onKeyEvent(
        triggerType: ButtonTriggerType,
        keyCode: Int,
        action: Int,
        repeatCount: Int = 0
    ): Boolean {
        if (triggerType == ButtonTriggerType.NONE) return false
        val now = clock()

        return when (triggerType) {
            ButtonTriggerType.DOUBLE_TAP_VOLUME_UP ->
                handleDoubleTap(KeyEvent.KEYCODE_VOLUME_UP, keyCode, action, repeatCount, now)

            ButtonTriggerType.DOUBLE_TAP_VOLUME_DOWN ->
                handleDoubleTap(KeyEvent.KEYCODE_VOLUME_DOWN, keyCode, action, repeatCount, now)

            ButtonTriggerType.LONG_PRESS_VOLUME_UP ->
                handleLongPress(KeyEvent.KEYCODE_VOLUME_UP, keyCode, action, repeatCount, now)

            ButtonTriggerType.LONG_PRESS_VOLUME_DOWN ->
                handleLongPress(KeyEvent.KEYCODE_VOLUME_DOWN, keyCode, action, repeatCount, now)

            ButtonTriggerType.VOLUME_UP_AND_DOWN ->
                handleChord(keyCode, action, repeatCount, now)

            ButtonTriggerType.NONE -> false
        }
    }

    fun reset() {
        lastTapKeyCode = -1
        lastTapTimeMs = 0L
        activeLongPressKeyCode = -1
        activeLongPressDownMs = 0L
        longPressFiredForCurrentHold = false
        volUpDownMs = 0L
        volDownDownMs = 0L
        volUpHeld = false
        volDownHeld = false
    }

    private fun handleDoubleTap(
        targetKey: Int,
        keyCode: Int,
        action: Int,
        repeatCount: Int,
        now: Long
    ): Boolean {
        if (keyCode != targetKey) return false
        if (action != KeyEvent.ACTION_DOWN || repeatCount > 0) return false

        if (now - lastTriggerTimeMs < cooldownMs) return false

        if (lastTapKeyCode == targetKey && (now - lastTapTimeMs) in 40L..doubleTapWindowMs) {
            lastTapKeyCode = -1
            lastTapTimeMs = 0L
            lastTriggerTimeMs = now
            return true
        }

        lastTapKeyCode = targetKey
        lastTapTimeMs = now
        return false
    }

    private fun handleLongPress(
        targetKey: Int,
        keyCode: Int,
        action: Int,
        repeatCount: Int,
        now: Long
    ): Boolean {
        if (keyCode != targetKey) return false

        return when (action) {
            KeyEvent.ACTION_DOWN -> {
                if (repeatCount == 0) {
                    activeLongPressKeyCode = targetKey
                    activeLongPressDownMs = now
                    longPressFiredForCurrentHold = false
                    false
                } else if (
                    activeLongPressKeyCode == targetKey &&
                    !longPressFiredForCurrentHold &&
                    now - activeLongPressDownMs >= longPressThresholdMs &&
                    now - lastTriggerTimeMs >= cooldownMs
                ) {
                    longPressFiredForCurrentHold = true
                    lastTriggerTimeMs = now
                    true
                } else {
                    longPressFiredForCurrentHold
                }
            }

            KeyEvent.ACTION_UP -> {
                val firedOnRelease = activeLongPressKeyCode == targetKey &&
                    !longPressFiredForCurrentHold &&
                    now - activeLongPressDownMs >= longPressThresholdMs &&
                    now - lastTriggerTimeMs >= cooldownMs
                if (firedOnRelease) {
                    lastTriggerTimeMs = now
                }
                activeLongPressKeyCode = -1
                activeLongPressDownMs = 0L
                longPressFiredForCurrentHold = false
                firedOnRelease
            }

            else -> false
        }
    }

    private fun handleChord(
        keyCode: Int,
        action: Int,
        repeatCount: Int,
        now: Long
    ): Boolean {
        if (keyCode != KeyEvent.KEYCODE_VOLUME_UP && keyCode != KeyEvent.KEYCODE_VOLUME_DOWN) {
            return false
        }

        when (action) {
            KeyEvent.ACTION_DOWN -> {
                if (repeatCount > 0) return false
                if (keyCode == KeyEvent.KEYCODE_VOLUME_UP) {
                    volUpHeld = true
                    volUpDownMs = now
                } else {
                    volDownHeld = true
                    volDownDownMs = now
                }
                if (
                    volUpHeld && volDownHeld &&
                    kotlin.math.abs(volUpDownMs - volDownDownMs) <= chordWindowMs &&
                    now - lastTriggerTimeMs >= cooldownMs
                ) {
                    lastTriggerTimeMs = now
                    volUpHeld = false
                    volDownHeld = false
                    return true
                }
            }

            KeyEvent.ACTION_UP -> {
                if (keyCode == KeyEvent.KEYCODE_VOLUME_UP) volUpHeld = false
                if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) volDownHeld = false
            }
        }
        return false
    }
}
