package com.phoneaipro.agent

import com.phoneaipro.AgentAction

enum class AgentRunStatus {
    COMPLETED,
    CANCELLED,
    BLOCKED,
    FAILED,
    STEP_LIMIT_REACHED,
    LOOP_DETECTED
}

data class AgentScreen(
    val allowed: Boolean,
    val content: String = "",
    val fingerprint: String = "",
    val reason: String? = null,
    val busy: Boolean = false,
    val blank: Boolean = false
)

data class AgentActionResult(
    val succeeded: Boolean,
    val message: String,
    val terminal: Boolean = false
)

data class AgentStepRecord(
    val number: Int,
    val action: String,
    val reason: String,
    val result: String,
    val screenBefore: String?,
    val screenAfter: String?
)

data class AgentRunRequest(
    val goal: String,
    val maxActions: Int = DEFAULT_MAX_ACTIONS
) {
    companion object {
        const val DEFAULT_MAX_ACTIONS = 15
        const val ABSOLUTE_MAX_ACTIONS = 15
    }
}

data class AgentRunResult(
    val status: AgentRunStatus,
    val steps: List<AgentStepRecord>,
    val message: String
)

interface AgentPlannerPort {
    suspend fun nextAction(
        goal: String,
        screenContext: String,
        completedSteps: List<String>,
        continuation: Boolean
    ): AgentAction?
}

interface AgentScreenPort {
    /** Must return only a fresh, locally verified, privacy-filtered screen observation. */
    suspend fun readFreshScreen(): AgentScreen
}

interface AgentExecutorPort {
    suspend fun execute(action: AgentAction, stepNumber: Int, maxActions: Int): AgentActionResult
}

enum class AgentApprovalDecision { APPROVE, REPLAN, STOP }

interface AgentApprovalPort {
    /** User can approve this action, ask the planner to choose another step, or stop. */
    suspend fun approve(action: AgentAction, stepNumber: Int): AgentApprovalDecision
}

interface AgentStopPort {
    fun isStopRequested(): Boolean
}

interface AgentUiSettlerPort {
    /** Waits for the UI to settle before the next screen read. */
    suspend fun awaitSettled()
}

/**
 * Platform-independent orchestration. Android access, approvals, screen reading and persistence
 * are injected through ports so this core can be tested without a phone or OpenPhoneUse.
 */
class AgentLoopCore(
    private val planner: AgentPlannerPort,
    private val screens: AgentScreenPort,
    private val executor: AgentExecutorPort,
    private val approvals: AgentApprovalPort,
    private val stop: AgentStopPort,
    private val settler: AgentUiSettlerPort,
    private val maxRepeatedScreens: Int = 3,
    private val onProgress: (String) -> Unit = {}
) {
    init { require(maxRepeatedScreens in 2..10) { "maxRepeatedScreens deve estar entre 2 e 10." } }

    suspend fun run(request: AgentRunRequest): AgentRunResult {
        val goal = request.goal.trim()
        if (goal.isEmpty()) return result(AgentRunStatus.FAILED, emptyList(), "O objetivo está vazio.")
        if (request.maxActions !in 1..AgentRunRequest.ABSOLUTE_MAX_ACTIONS) {
            return result(
                AgentRunStatus.FAILED, emptyList(),
                "O limite de ações deve estar entre 1 e ${AgentRunRequest.ABSOLUTE_MAX_ACTIONS}."
            )
        }

        val records = mutableListOf<AgentStepRecord>()
        val completed = mutableListOf<String>()
        // Observe the current foreground app before planning. This lets the agent understand
        // PHONE AI PRO itself and propose an approved Home/Back action to leave it.
        reportProgress("Identificando o aplicativo e lendo a tela atual")
        var screen = try {
            screens.readFreshScreen()
        } catch (error: Exception) {
            return result(AgentRunStatus.FAILED, records,
                error.message ?: "Falha ao identificar o aplicativo em primeiro plano.")
        }
        val initialScreenUnavailable = !screen.allowed || screen.busy || screen.blank || screen.content.isBlank()
        val recoverableInitialScreenGap = initialScreenUnavailable &&
            isRecoverableInitialScreenGap(screen.reason)
        if (initialScreenUnavailable && !recoverableInitialScreenGap) {
            return result(AgentRunStatus.BLOCKED, records,
                screen.reason ?: "Não consegui identificar uma tela utilizável. Mantenha o aplicativo visível e a acessibilidade ativa.")
        }
        // A missing external-app snapshot at task start is not itself a safety violation.
        // Let the planner choose an app-launch action, but never allow blind taps/typing.
        var hasScreen = !initialScreenUnavailable
        var repeatedScreenCount = 0
        var previousFingerprint: String? = null
        var hadExecutionFailure = false
        var initialEmptyPlanRecoveryAttempted = false
        var planningAttempts = 0

        while (records.size < request.maxActions) {
            planningAttempts++
            if (planningAttempts > request.maxActions * 4) {
                return result(AgentRunStatus.STEP_LIMIT_REACHED, records,
                    "A IA tentou replanejar muitas vezes sem avançar. A execução foi pausada para evitar um loop.")
            }
            reportProgress("Planejando próxima etapa • etapa ${records.size + 1}")
            if (stop.isStopRequested()) {
                return result(AgentRunStatus.CANCELLED, records, "Tarefa interrompida pelo usuário.")
            }
            if (hasScreen && !screen.allowed) {
                return result(
                    AgentRunStatus.BLOCKED, records,
                    screen.reason ?: "A tela não pôde ser verificada com segurança."
                )
            }

            val action = try {
                planner.nextAction(
                    goal = goal,
                    screenContext = if (hasScreen) screen.content else "",
                    completedSteps = completed.toList(),
                    continuation = hasScreen
                )
            } catch (error: Exception) {
                return result(
                    AgentRunStatus.FAILED, records,
                    error.message ?: "O planejador falhou."
                )
            }
            if (action == null) {
                // A model can return an empty plan simply because its first call had no screen
                // observation. Refresh once and let it plan against the real foreground UI.
                if (records.isEmpty() && !initialEmptyPlanRecoveryAttempted) {
                    initialEmptyPlanRecoveryAttempted = true
                    reportProgress("Atualizando a leitura da tela para encontrar uma ação executável")
                    val refreshed = try {
                        screens.readFreshScreen()
                    } catch (error: Exception) {
                        return result(
                            AgentRunStatus.FAILED, records,
                            error.message ?: "Não foi possível atualizar a leitura da tela."
                        )
                    }
                    if (!refreshed.allowed || refreshed.busy || refreshed.blank || refreshed.content.isBlank()) {
                        return result(
                            AgentRunStatus.BLOCKED, records,
                            refreshed.reason ?: "Não consegui ler uma tela externa completa. Abra o aplicativo desejado e tente novamente."
                        )
                    }
                    screen = refreshed
                    hasScreen = true
                    continue
                }
                return if (records.isEmpty()) {
                    result(
                        AgentRunStatus.FAILED, emptyList(),
                        "A IA não encontrou uma ação segura nesta tela. Nenhuma tarefa foi executada. Confira se o aplicativo está aberto e se a acessibilidade está ativa."
                    )
                } else if (hadExecutionFailure) {
                    result(AgentRunStatus.FAILED, records,
                        "A última etapa falhou e a IA não encontrou uma alternativa verificável. A tarefa não foi concluída.")
                } else {
                    result(AgentRunStatus.COMPLETED, records, "A IA não encontrou outra etapa necessária após as ações executadas.")
                }
            }

            reportProgress("Plano: ${describeAction(action)}")
            val validationError = AgentActionPolicy.validate(action)
            if (validationError != null) {
                return result(AgentRunStatus.BLOCKED, records, validationError)
            }
            if (!hasScreen && action.action != "open_app") {
                return result(
                    AgentRunStatus.BLOCKED, records,
                    "Ainda não há uma tela verificada. Primeiro abra o aplicativo solicitado; depois o agente poderá analisar os controles."
                )
            }

            if (stop.isStopRequested()) {
                return result(AgentRunStatus.CANCELLED, records, "Tarefa interrompida pelo usuário.")
            }
            reportProgress("Aguardando sua autorização para a etapa ${records.size + 1}")
            val approval = try {
                approvals.approve(action, records.size + 1)
            } catch (error: Exception) {
                return result(
                    AgentRunStatus.FAILED, records,
                    error.message ?: "Não foi possível solicitar autorização da etapa."
                )
            }
            when (approval) {
                AgentApprovalDecision.STOP -> return result(AgentRunStatus.CANCELLED, records,
                    "Etapa recusada por você; nenhuma ação adicional foi executada.")
                AgentApprovalDecision.REPLAN -> {
                    completed += "O usuário pediu para trocar a etapa proposta. Não repita a ação recusada; escolha uma alternativa segura usando a mesma tela observada."
                    reportProgress("Você pediu para trocar a etapa. A IA está reavaliando a tela…")
                    continue
                }
                AgentApprovalDecision.APPROVE -> Unit
            }

            if (stop.isStopRequested()) {
                return result(AgentRunStatus.CANCELLED, records, "Tarefa interrompida pelo usuário.")
            }
            reportProgress("Executando: ${describeAction(action)}")
            val execution = try {
                executor.execute(action, records.size + 1, request.maxActions)
            } catch (error: Exception) {
                AgentActionResult(
                    succeeded = false,
                    message = error.message ?: "Falha inesperada ao executar a ação."
                )
            }
            val before = screen.fingerprint.takeIf { hasScreen && it.isNotBlank() }
            if (!execution.succeeded) {
                hadExecutionFailure = true
                // Never replay a failed physical action blindly: observe the device again and let
                // the planner decide from the new state.
                reportProgress("Aguardando o tempo configurado antes de conferir a tela")
                try {
                    settler.awaitSettled()
                } catch (error: Exception) {
                    return result(AgentRunStatus.FAILED, records,
                        error.message ?: "Falha ao aguardar a interface após uma ação recusada.")
                }
                reportProgress("Relendo a tela para conferir o que aconteceu")
                val recoveredScreen = try {
                    screens.readFreshScreen()
                } catch (error: Exception) {
                    return result(AgentRunStatus.FAILED, records,
                        error.message ?: "Não foi possível verificar a tela após a falha.")
                }
                if (!recoveredScreen.allowed || recoveredScreen.busy || recoveredScreen.blank) {
                    records += record(records.size + 1, action, safeResult(action, execution.message), before, null)
                    return result(AgentRunStatus.BLOCKED, records,
                        recoveredScreen.reason ?: "A tela após a falha continua carregando ou não contém conteúdo verificável.")
                }
                records += record(records.size + 1, action, safeResult(action, execution.message), before,
                    recoveredScreen.fingerprint.takeIf { it.isNotBlank() })
                completed += "A tentativa de ${action.action} não foi concluída; a tela foi relida antes de decidir o próximo passo."
                screen = recoveredScreen
                hasScreen = true
                continue
            }

            hadExecutionFailure = false
            if (execution.terminal) {
                records += record(records.size + 1, action, safeResult(action, execution.message), before, null)
                return result(AgentRunStatus.COMPLETED, records, safeResult(action, execution.message))
            }

            reportProgress("Verificando o resultado na tela…")
            reportProgress("Aguardando o tempo configurado antes de capturar e analisar a tela")
            try {
                settler.awaitSettled()
            } catch (error: Exception) {
                return result(
                    AgentRunStatus.FAILED, records,
                    error.message ?: "Falha aguardando a tela estabilizar."
                )
            }
            if (stop.isStopRequested()) {
                records += record(records.size + 1, action, safeResult(action, execution.message), before, null)
                return result(AgentRunStatus.CANCELLED, records, "Tarefa interrompida pelo usuário.")
            }

            reportProgress("Observando a tela atual")
            screen = try {
                screens.readFreshScreen()
            } catch (error: Exception) {
                return result(
                    AgentRunStatus.FAILED, records,
                    error.message ?: "Não foi possível reler a tela após a ação."
                )
            }
            if (!screen.allowed || screen.busy || screen.blank) {
                records += record(records.size + 1, action, safeResult(action, execution.message), before, null)
                return result(
                    AgentRunStatus.BLOCKED, records,
                    screen.reason ?: "A próxima tela continua carregando ou não contém conteúdo verificável."
                )
            }

            records += record(
                records.size + 1, action, safeResult(action, execution.message), before,
                screen.fingerprint.takeIf { it.isNotBlank() }
            )
            // Never store text entered into fields in the journal.
            completed += safeStepSummary(action, execution.message)
            hasScreen = true

            val fingerprint = screen.fingerprint
            if (fingerprint.isNotBlank() && fingerprint == previousFingerprint) {
                repeatedScreenCount++
            } else {
                repeatedScreenCount = 0
            }
            previousFingerprint = fingerprint.takeIf { it.isNotBlank() }
            if (repeatedScreenCount >= maxRepeatedScreens - 1) {
                return result(
                    AgentRunStatus.LOOP_DETECTED, records,
                    "A tela permaneceu igual após várias ações. A execução foi interrompida para evitar um loop."
                )
            }
        }

        return result(
            AgentRunStatus.STEP_LIMIT_REACHED, records,
            "A tarefa atingiu o limite de ${request.maxActions} ações."
        )
    }

    private fun isRecoverableInitialScreenGap(reason: String?): Boolean {
        val value = reason.orEmpty()
        // A missing/empty/loading observation at task start must not prevent the
        // planner from proposing the explicitly requested open_app action. This
        // exception is only for the initial observation: tap/type/gestures still
        // require a fresh verified screen, and FinancialAppGuard denials remain final.
        return value.contains("Não há uma tela de aplicativo externo verificável", ignoreCase = true) ||
            value.contains("janela do sistema", ignoreCase = true) ||
            value.contains("árvore de acessibilidade não pôde ser lida", ignoreCase = true) ||
            value.contains("não contém controles visíveis", ignoreCase = true) ||
            value.contains("não apresentou conteúdo verificável", ignoreCase = true) ||
            value.contains("ainda está carregando", ignoreCase = true) ||
            value.contains("tela externa não ficou pronta para leitura", ignoreCase = true)
    }

    private fun reportProgress(message: String) { runCatching { onProgress(message.take(180)) } }

    private fun describeAction(action: AgentAction): String = when (action.action) {
        "open_app" -> "Abrir ${action.appName.orEmpty()}"
        "tap" -> "Tocar em ${action.target ?: "controle visível identificado"}"
        "type_text" -> "Preencher campo de pesquisa ou endereço"
        "scroll" -> "Rolar ${action.direction.orEmpty()}"
        "go_back" -> "Voltar uma tela"
        "go_home" -> "Ir para a tela inicial"
        else -> action.reason.take(100)
    }

    private fun safeStepSummary(action: AgentAction, result: String): String {
        val target = action.target?.take(80)
        val label = when (action.action) {
            "type_text" -> "Preencheu um campo permitido" // Deliberately omit the entered value.
            "tap" -> "Tocou em ${target.orEmpty()}"
            "scroll" -> "Rolou ${action.direction.orEmpty()}"
            "open_app" -> "Abriu ${action.appName.orEmpty()}"
            "go_back" -> "Voltou uma tela"
            "go_home" -> "Foi para a tela inicial"
            else -> "Executou uma ação"
        }
        return "$label: ${safeResult(action, result).take(180)}"
    }

    private fun safeResult(action: AgentAction, result: String): String =
        if (action.action == "type_text") "Campo preenchido; conteúdo omitido." else result.take(300)

    private fun record(
        number: Int,
        action: AgentAction,
        result: String,
        before: String?,
        after: String?
    ) = AgentStepRecord(
        number = number,
        action = action.action,
        reason = action.reason.take(120),
        result = safeResult(action, result),
        screenBefore = before,
        screenAfter = after
    )

    private fun result(status: AgentRunStatus, records: List<AgentStepRecord>, message: String) =
        AgentRunResult(status, records.toList(), message)

}
