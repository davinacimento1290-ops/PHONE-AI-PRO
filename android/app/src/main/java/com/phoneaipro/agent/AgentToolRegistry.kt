package com.phoneaipro.agent

import com.phoneaipro.AgentAction

/** One executable family of PHONE AI PRO actions. Implementations must enforce local Android policy. */
interface AgentToolModule {
    val moduleId: String
    val actions: Set<String>
    suspend fun execute(action: AgentAction, stepNumber: Int, maxActions: Int): AgentActionResult
}

/**
 * Routes typed agent actions to exactly one module. Duplicate ownership is rejected at construction,
 * so a tool cannot silently shadow another tool.
 */
class AgentToolRegistry(modules: List<AgentToolModule>) : AgentExecutorPort {
    private val byAction: Map<String, AgentToolModule>

    init {
        require(modules.isNotEmpty()) { "O registry precisa de pelo menos um módulo." }
        require(modules.all { it.moduleId.isNotBlank() }) { "Todo módulo precisa de um identificador." }
        require(modules.map { it.moduleId }.distinct().size == modules.size) {
            "Há identificadores de módulo duplicados."
        }
        val routes = linkedMapOf<String, AgentToolModule>()
        modules.forEach { module ->
            require(module.actions.isNotEmpty()) { "O módulo ${module.moduleId} não declarou ações." }
            module.actions.forEach { action ->
                require(action.isNotBlank()) { "O módulo ${module.moduleId} declarou uma ação vazia." }
                require(routes.putIfAbsent(action, module) == null) {
                    "A ação '$action' foi registrada por mais de um módulo."
                }
            }
        }
        byAction = routes.toMap()
    }

    fun registeredActions(): Set<String> = byAction.keys

    override suspend fun execute(
        action: AgentAction,
        stepNumber: Int,
        maxActions: Int
    ): AgentActionResult {
        val module = byAction[action.action]
            ?: return AgentActionResult(false, "Ação sem módulo executor: ${action.action}.")
        return module.execute(action, stepNumber, maxActions)
    }
}
