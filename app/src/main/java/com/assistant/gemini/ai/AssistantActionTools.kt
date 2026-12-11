package com.assistant.gemini.ai

import com.assistant.gemini.memory.MemoryCategory
import com.assistant.gemini.memory.MemoryRepository
import com.assistant.gemini.navigation.OsmAndController
import com.assistant.gemini.tasker.TaskerController
import com.assistant.gemini.telegram.TelegramRouter
import com.google.ai.edge.litertlm.Tool
import com.google.ai.edge.litertlm.ToolParam
import com.google.ai.edge.litertlm.ToolSet
import kotlinx.coroutines.runBlocking

/**
 * Native LiteRT-LM `@Tool` / `@ToolParam` functions exposed to Gemma 4 (`litertlm-android`)
 * for Telegram messaging, OsmAnd+ navigation, Tasker intents, and local memory persistence/lookup.
 */
class AssistantActionTools(
    private val telegramRouter: TelegramRouter,
    private val osmAndController: OsmAndController,
    private val taskerController: TaskerController,
    private val memoryRepository: MemoryRepository,
    private val defaultOsmAndProfile: () -> String
) : ToolSet {

    @Tool(description = "Send a message to a contact on Telegram")
    fun sendTelegramMessage(
        @ToolParam(description = "Contact name or username, e.g. Amanda or Mander") recipient: String,
        @ToolParam(description = "The exact message body to send") message: String
    ): String = runBlocking {
        val result = telegramRouter.sendMessage(recipient = recipient, message = message)
        result.message
    }

    @Tool(description = "Start turn-by-turn navigation in OsmAnd+ to a destination or coordinates")
    fun navigateOsmAnd(
        @ToolParam(description = "Destination address, trailhead name, or lat,lon") destination: String,
        @ToolParam(description = "Routing profile: motorcycle, car, bicycle, pedestrian, hiking, truck, or offroad") profile: String
    ): String {
        val effectiveProfile = profile.trim().ifBlank { defaultOsmAndProfile() }
        val result = osmAndController.navigateTo(destination = destination, profile = effectiveProfile)
        return result.message
    }

    @Tool(description = "Run a Tasker automation task by name with an optional first parameter")
    fun runTaskerTask(
        @ToolParam(description = "Exact name of the Tasker task to execute") taskName: String,
        @ToolParam(description = "Optional first parameter (%par1) or empty string") par1: String
    ): String {
        val result = taskerController.runTask(
            taskName = taskName,
            par1 = par1.takeIf { it.isNotBlank() }
        )
        return result.message
    }

    @Tool(description = "Save a permanent user preference, contact alias, routing preference, or app rule to local memory")
    fun saveUserPreference(
        @ToolParam(description = "Category: CONTACT_ALIAS, ROUTING_PREF, APP_RULE, or GENERAL_FACT") category: String,
        @ToolParam(description = "Concise permanent statement to remember") fact: String
    ): String = runBlocking {
        val saved = memoryRepository.upsertFact(
            category = MemoryCategory.normalize(category),
            factText = fact,
            sourceContext = "Gemma 4 native tool"
        )
        "Saved to local memory [${saved.category}]: ${saved.factText}"
    }

    @Tool(description = "Search previously saved user preferences, contact aliases, and rules in local memory")
    fun lookupUserMemory(
        @ToolParam(description = "Search keyword or empty string to list recent memories") query: String
    ): String = runBlocking {
        val matches = memoryRepository.searchFacts(query, limit = 10)
        if (matches.isEmpty()) {
            "No matching saved memories found."
        } else {
            matches.joinToString("\n") { "- [${it.category}] ${it.factText}" }
        }
    }
}
