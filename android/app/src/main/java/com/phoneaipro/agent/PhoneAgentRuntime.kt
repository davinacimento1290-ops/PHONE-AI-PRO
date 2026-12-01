package com.phoneaipro.agent

import android.content.Context
import com.phoneaipro.AssistantRepository
import com.phoneaipro.phoneuse.FloatingAssistantService
import com.phoneaipro.phoneuse.PhoneUseAccessibilityService
import kotlinx.coroutines.delay
import java.security.MessageDigest

/** Bridges the existing API planner to the platform-independent agent loop. */
class RepositoryAgentPlannerPort(
    private val repository: AssistantRepository,
    private val provider: () -> String,
    private val apiBaseUrl: () -> String
) : AgentPlannerPort {
    override suspend fun nextAction(
        goal: String,
        screenContext: String,
        completedSteps: List<String>,
        continuation: Boolean
    ) = repository.planTask(
        message = goal,
        provider = provider(),
        apiBaseUrl = apiBaseUrl(),
        screenContext = screenContext,
        completedSteps = completedSteps,
        continuation = continuation
    ).singleOrNull()
}

/** Reads a new locally checked snapshot; no screenshot or editable-field value is persisted. */
class AccessibilityAgentScreenPort : AgentScreenPort {
    override suspend fun readFreshScreen(): AgentScreen {
        val snapshot = PhoneUseAccessibilityService.readSafeScreen()
        if (!snapshot.allowed) {
            return AgentScreen(
                allowed = false,
                reason = snapshot.reason ?: "A tela não pôde ser verificada com segurança."
            )
        }
        val content = snapshot.content.take(MAX_CONTEXT_CHARS)
        if (content.isBlank()) {
            return AgentScreen(false, reason = "A tela não contém contexto verificável.")
        }
        return AgentScreen(
            allowed = true,
            content = content,
            fingerprint = sha256(content)
        )
    }

    private fun sha256(value: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val MAX_CONTEXT_CHARS = 10000
    }
}

/** Approval is supplied by the UI; no action can run if the callback does not approve it. */
class UiAgentApprovalPort(
    private val requestApproval: suspend (com.phoneaipro.AgentAction, Int) -> Boolean
) : AgentApprovalPort {
    override suspend fun approve(action: com.phoneaipro.AgentAction, stepNumber: Int): Boolean =
        requestApproval(action, stepNumber)
}

class FloatingAssistantStopPort(context: Context) : AgentStopPort {
    private val appContext = context.applicationContext
    override fun isStopRequested(): Boolean =
        FloatingAssistantService.isStopRequested(appContext)
}

class AndroidAgentUiSettlerPort(
    private val quietWindowMs: Long = DEFAULT_QUIET_WINDOW_MS,
    private val maxWaitMs: Long = MAX_WAIT_MS
) : AgentUiSettlerPort {
    init {
        require(quietWindowMs in 150L..1500L)
        require(maxWaitMs in quietWindowMs..5000L)
    }

    override suspend fun awaitSettled() {
        var lastRevision = PhoneUseAccessibilityService.currentScreenRevision()
        var lastChangeAt = System.nanoTime() / 1_000_000L
        val deadline = lastChangeAt + maxWaitMs
        while (true) {
            delay(POLL_INTERVAL_MS)
            val now = System.nanoTime() / 1_000_000L
            val revision = PhoneUseAccessibilityService.currentScreenRevision()
            if (revision != lastRevision) {
                lastRevision = revision
                lastChangeAt = now
            }
            if (now - lastChangeAt >= quietWindowMs || now >= deadline) return
        }
    }

    companion object {
        const val DEFAULT_QUIET_WINDOW_MS = 350L
        const val MAX_WAIT_MS = 2800L
        const val POLL_INTERVAL_MS = 100L
    }
}

/** Creates the real Android runtime while keeping each dependency independently testable. */
object PhoneAgentRuntime {
    fun create(
        context: Context,
        repository: AssistantRepository,
        provider: () -> String,
        apiBaseUrl: () -> String,
        requestApproval: suspend (com.phoneaipro.AgentAction, Int) -> Boolean
    ): AgentLoopCore {
        val modules = listOf(
            AppLaunchAgentModule(context),
            NavigationAgentModule(context),
            TapAgentModule(context),
            SearchInputAgentModule(context),
            ScrollAgentModule(context),
            GestureAgentModule(context)
        )
        return AgentLoopCore(
            planner = RepositoryAgentPlannerPort(repository, provider, apiBaseUrl),
            screens = AccessibilityAgentScreenPort(),
            executor = AgentToolRegistry(modules),
            approvals = UiAgentApprovalPort(requestApproval),
            stop = FloatingAssistantStopPort(context),
            settler = AndroidAgentUiSettlerPort()
        )
    }
}
