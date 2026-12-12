package com.assistant.gemini.tasker

import org.junit.Assert.assertEquals
import org.junit.Test

class TaskerIntentBuilderTest {

    @Test
    fun buildsTaskSpecWithPar1Par2AndCustomVariables() {
        val spec = TaskerIntentBuilder.buildTaskSpec(
            taskName = "  Bedtime Routine ",
            par1 = "dim",
            par2 = "10",
            extraVariables = mapOf("room" to "bedroom", "%silent" to "true")
        )

        assertEquals("Bedtime Routine", spec.taskName)
        assertEquals(listOf("%par1", "%par2", "%room", "%silent"), spec.varNames)
        assertEquals(listOf("dim", "10", "bedroom", "true"), spec.varValues)
    }

    @Test
    fun normalizesVariableNamesSafely() {
        assertEquals("%my_var1", TaskerIntentBuilder.normalizeVariableName("my_var1"))
        assertEquals("%my_var1", TaskerIntentBuilder.normalizeVariableName("%my_var1"))
        assertEquals("", TaskerIntentBuilder.normalizeVariableName("%%%"))
    }

    @Test
    fun usesOfficialTaskerRunTasksPermissionNameWithoutTrailingM() {
        assertEquals(
            "net.dinglisch.android.tasker.PERMISSION_RUN_TASKS",
            TaskerIntentBuilder.PERMISSION_RUN_TASKS
        )
    }
}
