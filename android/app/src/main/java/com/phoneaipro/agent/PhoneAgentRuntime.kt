package com.phoneaipro.agent

import android.content.Context
import com.phoneaipro.AssistantRepository
import com.phoneaipro.phoneuse.FloatingAssistantService
import com.phoneaipro.phoneuse.AppCatalog
import com.phoneaipro.phoneuse.PhoneUseAccessibilityService
import kotlinx.coroutines.delay
import java.security.MessageDigest

/** Bridges the existing API planner to the platform-independent agent loop. */
class RepositoryAgentPlannerPort(
    private val repository: AssistantRepository,
    private val provider: () -> String,
    private val apiBaseUrl: () -> String,
    private val resolveAppName: (String?, String) -> String?,
    private val shareScreenWithModel: () -> Boolean = { false }
) : AgentPlannerPort {
    override suspend fun nextAction(
        goal: String,
        screenContext: String,
        completedSteps: List<String>,
        continuation: Boolean
    ): com.phoneaipro.AgentAction? {
        val image = if (shareScreenWithModel() && screenContext.isNotBlank()) {
            PhoneUseAccessibilityService.captureSafeScreenshot()
        } else null
        val planned = repository.planTask(
            message = goal,
            provider = provider(),
            apiBaseUrl = apiBaseUrl(),
            screenContext = screenContext,
            completedSteps = completedSteps,
            continuation = continuation,
            screenImage = image
        ).singleOrNull() ?: return null
        if (planned.action != "open_app") return planned
        return planned.copy(appName = resolveAppName(planned.appName, goal))
    }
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
        if (snapshot.busy || snapshot.blank) {
            return AgentScreen(
                allowed = true,
                content = snapshot.content.take(MAX_CONTEXT_CHARS),
                fingerprint = sha256(snapshot.content),
                busy = snapshot.busy,
                blank = snapshot.blank,
                reason = "A interface ainda está carregando."
            )
        }
        val content = snapshot.content.take(MAX_CONTEXT_CHARS)
        if (content.isBlank()) {
            return AgentScreen(false, reason = "A tela não contém contexto verificável.")
        }
        return AgentScreen(
            allowed = true,
            content = content,
            fingerprint = sha256(content),
            busy = snapshot.busy,
            blank = snapshot.blank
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
    private val maxWaitMs: Long = MAX_WAIT_MS
) : AgentUiSettlerPort {
    init { require(maxWaitMs in 700L..5000L) }

    /** Wait for a complete non-loading screen and two matching accessibility-tree samples. */
    override suspend fun awaitSettled() {
        val startedAt = System.nanoTime() / 1_000_000L
        val deadline = startedAt + maxWaitMs
        var lastRevision = PhoneUseAccessibilityService.currentScreenRevision()
        var lastEventAt = startedAt
        var lastFingerprint: String? = null
        var stableSamples = 0
        var samples = 0

        while (true) {
            delay(POLL_INTERVAL_MS)
            val now = System.nanoTime() / 1_000_000L
            val revision = PhoneUseAccessibilityService.currentScreenRevision()
            if (revision != lastRevision) {
                lastRevision = revision
                lastEventAt = now
            }

            val observed = PhoneUseAccessibilityService.readSafeScreen()
            samples++
            if (observed.allowed && !observed.busy && !observed.blank && observed.content.isNotBlank()) {
                val fingerprint = sha256(observed.content)
                if (fingerprint == lastFingerprint) stableSamples++ else {
                    lastFingerprint = fingerprint
                    stableSamples = 1
                }
                val quiet = now - lastEventAt >= QUIET_WINDOW_MS
                val animationCapReached = now - startedAt >= ANIMATED_CAP_MS
                if (stableSamples >= 2 && (quiet || animationCapReached)) return
            } else {
                lastFingerprint = null
                stableSamples = 0
            }

            if (samples >= 2 && now - startedAt >= FIRST_EVENT_WAIT_MS && stableSamples >= 2) return
            if (now >= deadline) return
        }
    }

    private fun sha256(value: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    companion object {
        const val MAX_WAIT_MS = 1800L
        const val POLL_INTERVAL_MS = 150L
        const val QUIET_WINDOW_MS = 150L
        const val FIRST_EVENT_WAIT_MS = 600L
        const val ANIMATED_CAP_MS = 700L
    }
}

/** Creates the real Android runtime while keeping each dependency independently testable. */
object PhoneAgentRuntime {
    fun create(
        context: Context,
        repository: AssistantRepository,
        provider: () -> String,
        apiBaseUrl: () -> String,
        requestApproval: suspend (com.phoneaipro.AgentAction, Int) -> Boolean,
        shareScreenWithModel: () -> Boolean = { false }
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
            planner = RepositoryAgentPlannerPort(
                repository, provider, apiBaseUrl,
                resolveAppName = { modelName, goal ->
                    val catalog = AppCatalog(context)
                    catalog.findSafeApp(modelName.orEmpty())?.label
                        ?: catalog.findSafeAppMentionedIn(goal)?.label
                },
                shareScreenWithModel = shareScreenWithModel
            ),
            screens = AccessibilityAgentScreenPort(),
            executor = AgentToolRegistry(modules),
            approvals = UiAgentApprovalPort(requestApproval),
            stop = FloatingAssistantStopPort(context),
            settler = AndroidAgentUiSettlerPort()
        )
    }
}
