package com.phoneaipro.agent

import com.phoneaipro.AgentAction

/**
 * Deterministic validation before user approval and before an Android module is invoked.
 * Android accessibility service and FinancialAppGuard remain the final enforcement layer.
 */
object AgentActionPolicy {
    private val allowedActions = setOf(
        "open_app", "go_home", "go_back", "tap", "type_text", "scroll"
    )

    private val sensitiveTarget = Regex(
        "(?i)\\b(send|enviar|share|compartilhar|submit|publicar|postar|pagar|pay|pix|comprar|buy|purchase|checkout|order|pedido|subscribe|assinar|finalizar|excluir|delete|apagar|remover|confirmar|confirm|aceitar|allow|permiss[aã]o|permission|senha|password|security|seguran[cç]a|privacy|privacidade|transferir|transfer[eê]ncia|login|logout)\\b"
    )

    fun validate(action: AgentAction): String? {
        if (action.action !in allowedActions) return "Ação não permitida: ${action.action}."
        if (action.reason.length > MAX_REASON_LENGTH) return "A justificativa da ação excedeu o limite."

        return when (action.action) {
            "open_app" -> when {
                action.appName.isNullOrBlank() -> "Nome de aplicativo ausente."
                action.appName.length > MAX_APP_NAME_LENGTH -> "Nome de aplicativo inválido."
                else -> null
            }
            "tap" -> when {
                action.target.isNullOrBlank() && action.elementIndex == null -> "Alvo de toque ausente."
                action.target != null && action.target.length > MAX_TARGET_LENGTH -> "Alvo de toque inválido."
                action.elementIndex != null && action.elementIndex !in 1..180 -> "Número de elemento inválido."
                action.target != null && sensitiveTarget.containsMatchIn(action.target) ->
                    "O alvo pode executar uma operação sensível; a ação foi bloqueada."
                else -> null
            }
            "type_text" -> when {
                action.target.isNullOrBlank() || action.target.length > MAX_TARGET_LENGTH ->
                    "Campo de texto inválido."
                action.text.isNullOrBlank() || action.text.length > MAX_TYPED_LENGTH ->
                    "Texto de entrada inválido."
                action.text.contains('\n') || action.text.contains('\r') ->
                    "Texto de entrada inválido."
                else -> null
            }
            "scroll" -> when {
                action.direction !in SCROLL_DIRECTIONS -> "Direção de rolagem inválida."
                action.target != null && action.target.length > MAX_TARGET_LENGTH ->
                    "Alvo de rolagem inválido."
                else -> null
            }
            "go_back", "go_home" -> null
            else -> "Ação não permitida."
        }
    }

    const val MAX_REASON_LENGTH = 120
    const val MAX_APP_NAME_LENGTH = 80
    const val MAX_TARGET_LENGTH = 120
    const val MAX_TYPED_LENGTH = 200
    private val SCROLL_DIRECTIONS = setOf("up", "down")
}
