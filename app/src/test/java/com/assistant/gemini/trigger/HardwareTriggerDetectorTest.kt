package com.assistant.gemini.trigger

import android.view.KeyEvent
import com.assistant.gemini.data.ButtonTriggerType
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HardwareTriggerDetectorTest {

    @Test
    fun doubleTapVolumeUpFiresWithinWindowAndIgnoresSingleTap() {
        var now = 1000L
        val detector = HardwareTriggerDetector(clock = { now })

        // First tap does not trigger
        assertFalse(
            detector.onKeyEvent(
                ButtonTriggerType.DOUBLE_TAP_VOLUME_UP,
                KeyEvent.KEYCODE_VOLUME_UP,
                KeyEvent.ACTION_DOWN
            )
        )
        now += 200L
        // Second tap within 420ms fires
        assertTrue(
            detector.onKeyEvent(
                ButtonTriggerType.DOUBLE_TAP_VOLUME_UP,
                KeyEvent.KEYCODE_VOLUME_UP,
                KeyEvent.ACTION_DOWN
            )
        )

        // Tap right after trigger is ignored during cooldown
        now += 150L
        assertFalse(
            detector.onKeyEvent(
                ButtonTriggerType.DOUBLE_TAP_VOLUME_UP,
                KeyEvent.KEYCODE_VOLUME_UP,
                KeyEvent.ACTION_DOWN
            )
        )
    }

    @Test
    fun doubleTapTooSlowDoesNotTrigger() {
        var now = 1000L
        val detector = HardwareTriggerDetector(clock = { now })

        assertFalse(
            detector.onKeyEvent(
                ButtonTriggerType.DOUBLE_TAP_VOLUME_DOWN,
                KeyEvent.KEYCODE_VOLUME_DOWN,
                KeyEvent.ACTION_DOWN
            )
        )
        now += 700L
        assertFalse(
            detector.onKeyEvent(
                ButtonTriggerType.DOUBLE_TAP_VOLUME_DOWN,
                KeyEvent.KEYCODE_VOLUME_DOWN,
                KeyEvent.ACTION_DOWN
            )
        )
    }

    @Test
    fun longPressVolumeUpFiresAfterThreshold() {
        var now = 2000L
        val detector = HardwareTriggerDetector(clock = { now })

        assertFalse(
            detector.onKeyEvent(
                ButtonTriggerType.LONG_PRESS_VOLUME_UP,
                KeyEvent.KEYCODE_VOLUME_UP,
                KeyEvent.ACTION_DOWN,
                repeatCount = 0
            )
        )
        now += 300L
        assertFalse(
            detector.onKeyEvent(
                ButtonTriggerType.LONG_PRESS_VOLUME_UP,
                KeyEvent.KEYCODE_VOLUME_UP,
                KeyEvent.ACTION_DOWN,
                repeatCount = 1
            )
        )
        now += 350L // 650ms total
        assertTrue(
            detector.onKeyEvent(
                ButtonTriggerType.LONG_PRESS_VOLUME_UP,
                KeyEvent.KEYCODE_VOLUME_UP,
                KeyEvent.ACTION_DOWN,
                repeatCount = 2
            )
        )
    }

    @Test
    fun volumeChordFiresWhenPressedTogether() {
        var now = 3000L
        val detector = HardwareTriggerDetector(clock = { now })

        assertFalse(
            detector.onKeyEvent(
                ButtonTriggerType.VOLUME_UP_AND_DOWN,
                KeyEvent.KEYCODE_VOLUME_UP,
                KeyEvent.ACTION_DOWN
            )
        )
        now += 80L
        assertTrue(
            detector.onKeyEvent(
                ButtonTriggerType.VOLUME_UP_AND_DOWN,
                KeyEvent.KEYCODE_VOLUME_DOWN,
                KeyEvent.ACTION_DOWN
            )
        )
    }

    @Test
    fun disabledTriggerNeverFires() {
        var now = 1000L
        val detector = HardwareTriggerDetector(clock = { now })
        assertFalse(detector.onKeyEvent(ButtonTriggerType.NONE, KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.ACTION_DOWN))
        now += 150L
        assertFalse(detector.onKeyEvent(ButtonTriggerType.NONE, KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.ACTION_DOWN))
    }
}
