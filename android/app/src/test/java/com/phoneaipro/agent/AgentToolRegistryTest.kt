package com.phoneaipro.agent

import com.phoneaipro.AgentAction
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentToolRegistryTest {
    private class FakeModule(
        override val moduleId: String,
        override val actions: Set<String>,
        private val response: String
    ) : AgentToolModule {
        var calls = 0
        override suspend fun execute(
            action: AgentAction,
            stepNumber: Int,
            maxActions: Int
        ): AgentActionResult {
            calls++
            return AgentActionResult(true, response)
        }
    }

    @Test fun routesActionToItsOnlyOwningModule() = runBlocking {
        val navigation = FakeModule("navigation", setOf("go_back", "go_home"), "navigation")
        val screen = FakeModule("screen", setOf("tap", "scroll"), "screen")
        val registry = AgentToolRegistry(listOf(navigation, screen))

        val result = registry.execute(AgentAction("tap", null, "Toque"), 1, 15)

        assertTrue(result.succeeded)
        assertEquals("screen", result.message)
        assertEquals(0, navigation.calls)
        assertEquals(1, screen.calls)
    }

    @Test fun rejectsDuplicateActionOwnership() {
        val first = FakeModule("first", setOf("tap"), "one")
        val second = FakeModule("second", setOf("tap"), "two")

        val error = runCatching { AgentToolRegistry(listOf(first, second)) }.exceptionOrNull()

        assertTrue(error is IllegalArgumentException)
    }

    @Test fun rejectsDuplicateModuleIds() {
        val first = FakeModule("same", setOf("tap"), "one")
        val second = FakeModule("same", setOf("scroll"), "two")

        val error = runCatching { AgentToolRegistry(listOf(first, second)) }.exceptionOrNull()

        assertTrue(error is IllegalArgumentException)
    }

    @Test fun unknownActionFailsClosedWithoutCallingAModule() = runBlocking {
        val module = FakeModule("navigation", setOf("go_back"), "navigation")
        val registry = AgentToolRegistry(listOf(module))

        val result = registry.execute(AgentAction("unknown", null, "Não permitido"), 1, 15)

        assertFalse(result.succeeded)
        assertEquals(0, module.calls)
    }
}
