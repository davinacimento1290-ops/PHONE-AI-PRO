package com.phoneaipro.agent

import com.phoneaipro.AgentAction
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentLoopCoreTest {
    private class FakePlanner(private val actions: MutableList<AgentAction?>) : AgentPlannerPort {
        val contexts = mutableListOf<String>()
        override suspend fun nextAction(
            goal: String,
            screenContext: String,
            completedSteps: List<String>,
            continuation: Boolean
        ): AgentAction? {
            contexts += screenContext
            return if (actions.isEmpty()) null else actions.removeAt(0)
        }
    }

    private class FakeScreens(private val observations: MutableList<AgentScreen>) : AgentScreenPort {
        override suspend fun readFreshScreen(): AgentScreen =
            if (observations.isEmpty()) AgentScreen(false, reason = "Sem tela") else observations.removeAt(0)
    }

    private class FakeExecutor(private val succeed: Boolean = true, private val message: String = "OK") : AgentExecutorPort {
        var calls = 0
        override suspend fun execute(action: AgentAction, stepNumber: Int, maxActions: Int): AgentActionResult {
            calls++
            return AgentActionResult(succeed, if (succeed) message else "ERRO")
        }
    }

    private class FakeApproval(private val decision: AgentApprovalDecision = AgentApprovalDecision.APPROVE) : AgentApprovalPort {
        var calls = 0
        override suspend fun approve(action: AgentAction, stepNumber: Int): AgentApprovalDecision {
            calls++
            return decision
        }
    }

    private class FakeStop(var stopped: Boolean = false) : AgentStopPort {
        override fun isStopRequested() = stopped
    }

    private class FakeSettler : AgentUiSettlerPort {
        var calls = 0
        override suspend fun awaitSettled() { calls++ }
    }

    private fun action(name: String = "go_back") =
        AgentAction(name, null, "Teste")

    @Test fun doesNotReportCompletedWhenPlannerReturnsNoActionInitially() = runBlocking {
        val executor = FakeExecutor()
        val loop = AgentLoopCore(
            FakePlanner(mutableListOf(null)), FakeScreens(mutableListOf(
                AgentScreen(true, "PHONE AI PRO • tela principal", "phone-ai-home"),
                AgentScreen(false, reason = "Sem tela")
            )),
            executor, FakeApproval(), FakeStop(), FakeSettler()
        )

        val result = loop.run(AgentRunRequest("Abra o Instagram e procure Neymar"))

        assertEquals(AgentRunStatus.BLOCKED, result.status)
        assertTrue(result.steps.isEmpty())
        assertEquals(0, executor.calls)
        assertEquals("Sem tela", result.message)
    }

    @Test fun retriesAnEmptyInitialPlanAfterRefreshingTheScreen() = runBlocking {
        val planner = FakePlanner(mutableListOf(null, action(), null))
        val screens = FakeScreens(mutableListOf(
            AgentScreen(true, "PHONE AI PRO • tela principal", "phone-ai-home"),
            AgentScreen(true, "Instagram • botão Pesquisar", "instagram-search"),
            AgentScreen(true, "Instagram • tela de pesquisa", "instagram-search-page")
        ))
        val executor = FakeExecutor()
        val loop = AgentLoopCore(planner, screens, executor, FakeApproval(), FakeStop(), FakeSettler())

        val result = loop.run(AgentRunRequest("Abra o Instagram e pesquise Robin Good"))

        assertEquals(AgentRunStatus.COMPLETED, result.status)
        assertEquals(1, executor.calls)
        assertEquals("PHONE AI PRO • tela principal", planner.contexts[0])
        assertEquals("Instagram • botão Pesquisar", planner.contexts[1])
    }

    @Test fun completesWhenPlannerReturnsNoMoreActions() = runBlocking {
        val planner = FakePlanner(mutableListOf(action(), null))
        val screens = FakeScreens(mutableListOf(
            AgentScreen(true, "Tela inicial", "screen-1"),
            AgentScreen(true, "Tela após voltar", "screen-2")
        ))
        val executor = FakeExecutor()
        val approvals = FakeApproval()
        val loop = AgentLoopCore(planner, screens, executor, approvals, FakeStop(), FakeSettler())

        val result = loop.run(AgentRunRequest("Voltar"))

        assertEquals(AgentRunStatus.COMPLETED, result.status)
        assertEquals(1, result.steps.size)
        assertEquals(1, approvals.calls)
        assertEquals(1, executor.calls)
        assertEquals("Tela inicial", planner.contexts.first())
        assertEquals("Tela após voltar", planner.contexts.last())
    }

    @Test fun asksForApprovalBeforeEveryStepInMultiStepTask() = runBlocking {
        val planner = FakePlanner(mutableListOf(action(), action(), null))
        val screens = FakeScreens(mutableListOf(
            AgentScreen(true, "Tela inicial", "screen-0"),
            AgentScreen(true, "Tela 1", "screen-1"),
            AgentScreen(true, "Tela 2", "screen-2")
        ))
        val approvals = FakeApproval()
        val loop = AgentLoopCore(planner, screens, FakeExecutor(), approvals, FakeStop(), FakeSettler())

        val result = loop.run(AgentRunRequest("Tarefa com duas etapas"))

        assertEquals(AgentRunStatus.COMPLETED, result.status)
        assertEquals(2, result.steps.size)
        assertEquals(2, approvals.calls)
    }

    @Test fun refusesToExecuteWithoutApproval() = runBlocking {
        val executor = FakeExecutor()
        val loop = AgentLoopCore(
            FakePlanner(mutableListOf(action())), FakeScreens(mutableListOf(
                AgentScreen(true, "Tela inicial", "screen-1")
            )),
            executor, FakeApproval(AgentApprovalDecision.STOP), FakeStop(), FakeSettler()
        )

        val result = loop.run(AgentRunRequest("Voltar"))

        assertEquals(AgentRunStatus.CANCELLED, result.status)
        assertEquals(0, executor.calls)
    }

    @Test fun replansWhenUserChoosesChangeStep() = runBlocking {
        val planner = FakePlanner(mutableListOf(action(), action(), null))
        val screens = FakeScreens(mutableListOf(
            AgentScreen(true, "Tela inicial", "screen-0"),
            AgentScreen(true, "Tela atual", "screen-1"),
            AgentScreen(true, "Tela seguinte", "screen-2")
        ))
        val approvals = object : AgentApprovalPort {
            var calls = 0
            override suspend fun approve(action: AgentAction, stepNumber: Int): AgentApprovalDecision {
                calls++
                return if (calls == 1) AgentApprovalDecision.REPLAN else AgentApprovalDecision.APPROVE
            }
        }
        val executor = FakeExecutor()
        val loop = AgentLoopCore(planner, screens, executor, approvals, FakeStop(), FakeSettler())

        val result = loop.run(AgentRunRequest("Tarefa com troca de etapa"))

        assertEquals(AgentRunStatus.COMPLETED, result.status)
        assertEquals(1, executor.calls)
        assertEquals(2, approvals.calls)
    }

    @Test fun stopsWhenExecutorFails() = runBlocking {
        val executor = FakeExecutor(false)
        val loop = AgentLoopCore(
            FakePlanner(mutableListOf(action(), null)), FakeScreens(mutableListOf(
                AgentScreen(true, "Tela inicial", "screen-1"),
                AgentScreen(true, "Tela após tentativa", "screen-2")
            )),
            executor, FakeApproval(), FakeStop(), FakeSettler()
        )

        val result = loop.run(AgentRunRequest("Voltar"))

        assertEquals(AgentRunStatus.FAILED, result.status)
        assertTrue(result.steps.isEmpty())
    }

    @Test fun allowsOpeningAnAppWhenInitialExternalScreenIsUnavailable() = runBlocking {
        val planner = FakePlanner(mutableListOf(
            AgentAction("open_app", "Instagram", "Abrir Instagram"),
            null
        ))
        val screens = FakeScreens(mutableListOf(
            AgentScreen(false, reason = "Não há uma tela de aplicativo externo verificável"),
            AgentScreen(true, "Instagram • tela inicial", "instagram-home")
        ))
        val executor = FakeExecutor()
        val loop = AgentLoopCore(planner, screens, executor, FakeApproval(), FakeStop(), FakeSettler())

        val result = loop.run(AgentRunRequest("Abra o Instagram"))

        assertEquals(AgentRunStatus.COMPLETED, result.status)
        assertEquals(1, executor.calls)
        assertEquals("", planner.contexts.first())
        assertEquals("Instagram • tela inicial", planner.contexts.last())
    }

    @Test fun doesNotAllowBlindTapWhenInitialExternalScreenIsUnavailable() = runBlocking {
        val planner = FakePlanner(mutableListOf(action("tap")))
        val screens = FakeScreens(mutableListOf(
            AgentScreen(false, reason = "Não há uma tela de aplicativo externo verificável")
        ))
        val executor = FakeExecutor()
        val loop = AgentLoopCore(planner, screens, executor, FakeApproval(), FakeStop(), FakeSettler())

        val result = loop.run(AgentRunRequest("Toque em qualquer botão"))

        assertEquals(AgentRunStatus.BLOCKED, result.status)
        assertEquals(0, executor.calls)
    }

    @Test fun blocksAnUnverifiedScreen() = runBlocking {
        val loop = AgentLoopCore(
            FakePlanner(mutableListOf(action(), action())),
            FakeScreens(mutableListOf(AgentScreen(false, reason = "Tela financeira"))),
            FakeExecutor(), FakeApproval(), FakeStop(), FakeSettler()
        )

        val result = loop.run(AgentRunRequest("Executar"))

        assertEquals(AgentRunStatus.BLOCKED, result.status)
        assertEquals("Tela financeira", result.message)
    }

    @Test fun enforcesTheFifteenActionCeiling() = runBlocking {
        val actions = MutableList(16) { action() as AgentAction? }
        val screens = MutableList(16) { index -> AgentScreen(true, "Tela", "screen-$index") }
        val loop = AgentLoopCore(
            FakePlanner(actions), FakeScreens(screens), FakeExecutor(),
            FakeApproval(), FakeStop(), FakeSettler()
        )

        val result = loop.run(AgentRunRequest("Tarefa longa", 15))

        assertEquals(AgentRunStatus.STEP_LIMIT_REACHED, result.status)
        assertEquals(15, result.steps.size)
    }

    @Test fun neverStoresTypedTextInCompletedStepJournal() = runBlocking {
        val planner = FakePlanner(mutableListOf(
            AgentAction("type_text", null, "Pesquisar", "Buscar", "texto particular"),
            null
        ))
        val loop = AgentLoopCore(
            planner, FakeScreens(mutableListOf(
                AgentScreen(true, "Campo de pesquisa", "search"),
                AgentScreen(true, "Resultados", "results")
            )),
            FakeExecutor(message = "Campo preenchido: texto particular"), FakeApproval(), FakeStop(), FakeSettler()
        )

        val result = loop.run(AgentRunRequest("Pesquisar"))

        assertEquals(AgentRunStatus.COMPLETED, result.status)
        assertFalse(result.steps.first().result.contains("texto particular"))
    }
}
