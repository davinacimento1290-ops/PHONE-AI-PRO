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
    private val shareScreenWithModel: () -> Boolean = { false },
    private val onVisualStatus: (String) -> Unit = {}
) : AgentPlannerPort {
    override suspend fun nextAction(
        goal: String,
        screenContext: String,
        completedSteps: List<String>,
        continuation: Boolean
    ): com.phoneaipro.AgentAction? {
        val visualEnabled = shareScreenWithModel()
        val image = if (visualEnabled && screenContext.isNotBlank()) {
            runCatching { PhoneUseAccessibilityService.captureSafeScreenshot() }.getOrNull()
        } else null
        onVisualStatus(
            when {
                !visualEnabled -> "Visão por imagem desativada; usando leitura de acessibilidade."
                screenContext.isBlank() -> "Identificação do aplicativo indisponível; captura visual não iniciada."
                image != null -> "Captura visual obtida; analisando a interface do aplicativo."
                else -> "O Android não disponibilizou a captura visual; nenhuma ação por imagem será planejada."
            }
        )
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
        var lastReason = "A tela externa não ficou pronta para leitura."
        repeat(SCREEN_READ_ATTEMPTS) { attempt ->
            val snapshot = PhoneUseAccessibilityService.readSafeScreen()
            if (!snapshot.allowed) {
                lastReason = snapshot.reason ?: lastReason
                val transitional = lastReason.contains("Não há uma tela de aplicativo externo verificável", ignoreCase = true) ||
                    lastReason.contains("janela do sistema", ignoreCase = true) ||
                    lastReason.contains("árvore de acessibilidade não pôde ser lida", ignoreCase = true) ||
                    lastReason.contains("não contém controles visíveis", ignoreCase = true) ||
                    lastReason.contains("ainda está carregando", ignoreCase = true) ||
                    lastReason.contains("não apresentou conteúdo verificável", ignoreCase = true) ||
                    lastReason.contains("não ficou pronta para leitura", ignoreCase = true)
                if (transitional && attempt < SCREEN_READ_ATTEMPTS - 1) {
                    delay(SCREEN_READ_INTERVAL_MS)
                    return@repeat
                }
                return AgentScreen(false, reason = lastReason)
            }

            if (snapshot.busy || snapshot.blank) {
                lastReason = "A tela do aplicativo ainda está carregando ou não disponibilizou elementos acessíveis."
                if (attempt < SCREEN_READ_ATTEMPTS - 1) {
                    delay(SCREEN_READ_INTERVAL_MS)
                    return@repeat
                }
                return AgentScreen(false, reason = lastReason)
            }

            val content = snapshot.content.take(MAX_CONTEXT_CHARS)
            if (content.isBlank()) {
                return AgentScreen(false, reason = "A tela externa não apresentou conteúdo verificável.")
            }
            return AgentScreen(
                allowed = true,
                content = content,
                fingerprint = sha256(content)
            )
        }
        return AgentScreen(false, reason = lastReason)
    }

    private fun sha256(value: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val MAX_CONTEXT_CHARS = 10000
        private const val SCREEN_READ_ATTEMPTS = 20
        private const val SCREEN_READ_INTERVAL_MS = 250L
    }
}

/** Approval is supplied by the UI; no action can run if the callback does not approve it. */
class UiAgentApprovalPort(
    private val requestApproval: suspend (com.phoneaipro.AgentAction, Int) -> AgentApprovalDecision
) : AgentApprovalPort {
    override suspend fun approve(action: com.phoneaipro.AgentAction, stepNumber: Int): AgentApprovalDecision =
        requestApproval(action, stepNumber)
}

class FloatingAssistantStopPort(context: Context) : AgentStopPort {
    private val appContext = context.applicationContext
    override fun isStopRequested(): Boolean =
        FloatingAssistantService.isStopRequested(appContext)
}

class AndroidAgentUiSettlerPort(
    private val context: Context,
    private val maxWaitMs: Long = MAX_WAIT_MS
) : AgentUiSettlerPort {
    init { require(maxWaitMs in 700L..5000L) }

    /** Wait for a complete non-loading screen and two matching accessibility-tree samples. */
    override suspend fun awaitSettled() {
        // User-configurable pause after each approved action (0–30 seconds).
        val waitSeconds = context.getSharedPreferences("phone_ai_pro_settings", Context.MODE_PRIVATE)
            .getInt("post_action_wait_seconds", DEFAULT_WAIT_SECONDS)
            .coerceIn(0, MAX_WAIT_SECONDS)
        if (waitSeconds > 0) delay(waitSeconds * 1000L)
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
        const val DEFAULT_WAIT_SECONDS = 3
        const val MAX_WAIT_SECONDS = 30
        const val MAX_WAIT_MS = 5000L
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
        requestApproval: suspend (com.phoneaipro.AgentAction, Int) -> AgentApprovalDecision,
        shareScreenWithModel: () -> Boolean = { false },
        onProgress: (String) -> Unit = {}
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
                shareScreenWithModel = shareScreenWithModel,
                onVisualStatus = onProgress
            ),
            screens = AccessibilityAgentScreenPort(),
            executor = AgentToolRegistry(modules),
            approvals = UiAgentApprovalPort(requestApproval),
            stop = FloatingAssistantStopPort(context),
            settler = AndroidAgentUiSettlerPort(context.applicationContext),
            onProgress = onProgress
        )
    }
}
