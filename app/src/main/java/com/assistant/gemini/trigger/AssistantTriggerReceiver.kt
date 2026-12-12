package com.assistant.gemini.trigger

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.assistant.gemini.data.AppPreferences

/**
 * Allows Tasker or other Android automation apps to trigger voice capture or send a direct text
 * command to Assistant's Assistant via broadcast Intent.
 *
 * Tasker "Send Intent" setup:
 * - Trigger voice mic: Action = com.assistant.gemini.ACTION_TRIGGER_VOICE
 * - Run direct command: Action = com.assistant.gemini.ACTION_RUN_COMMAND, Extra = command:<your text>
 */
class AssistantTriggerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val prefs = AppPreferences(context.applicationContext)
        when (action) {
            TriggerCoordinator.ACTION_TRIGGER_VOICE -> {
                TriggerCoordinator.fireVoiceTrigger(
                    context = context.applicationContext,
                    preferences = prefs,
                    source = "external_broadcast"
                )
            }

            TriggerCoordinator.ACTION_RUN_COMMAND -> {
                val cmd = intent.getStringExtra(TriggerCoordinator.EXTRA_COMMAND).orEmpty()
                TriggerCoordinator.fireDirectCommand(
                    context = context.applicationContext,
                    preferences = prefs,
                    command = cmd,
                    source = "external_broadcast"
                )
            }

            com.assistant.gemini.tasker.TaskerPluginConfigActivity.ACTION_FIRE_SETTING -> {
                val bundle = intent.getBundleExtra(
                    com.assistant.gemini.tasker.TaskerPluginConfigActivity.EXTRA_BUNDLE
                )
                val mode = bundle?.getString(
                    com.assistant.gemini.tasker.TaskerPluginConfigActivity.KEY_MODE
                ) ?: com.assistant.gemini.tasker.TaskerPluginConfigActivity.MODE_VOICE
                val cmd = bundle?.getString(
                    com.assistant.gemini.tasker.TaskerPluginConfigActivity.KEY_COMMAND
                ).orEmpty().trim()
                if (mode == com.assistant.gemini.tasker.TaskerPluginConfigActivity.MODE_COMMAND && cmd.isNotEmpty()) {
                    TriggerCoordinator.fireDirectCommand(
                        context = context.applicationContext,
                        preferences = prefs,
                        command = cmd,
                        source = "tasker_plugin"
                    )
                } else {
                    TriggerCoordinator.fireVoiceTrigger(
                        context = context.applicationContext,
                        preferences = prefs,
                        source = "tasker_plugin"
                    )
                }
            }
        }
    }
}
