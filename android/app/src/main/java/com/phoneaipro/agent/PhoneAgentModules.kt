package com.phoneaipro.agent

import android.content.Context
import com.phoneaipro.AgentAction
import com.phoneaipro.phoneuse.PhoneTaskEngine

/**
 * Concrete modules deliberately delegate to the existing PHONE AI PRO executor.
 * That executor performs the final app catalog, financial-screen and accessibility checks.
 */
abstract class PhoneTaskModule(
    context: Context,
    final override val moduleId: String,
    final override val actions: Set<String>
) : AgentToolModule {
    private val engine = PhoneTaskEngine(context.applicationContext)

    final override suspend fun execute(
        action: AgentAction,
        stepNumber: Int,
        maxActions: Int
    ): AgentActionResult {
        val policyError = AgentActionPolicy.validate(action)
        if (policyError != null) return AgentActionResult(false, policyError)

        if (action.action !in actions) {
            return AgentActionResult(false, "Ação não pertence ao módulo $moduleId.")
        }

        val message = runCatching {
            engine.executeAgentAction(action, stepNumber, maxActions)
        }.getOrElse {
            return AgentActionResult(false, it.message ?: "Falha inesperada no executor Android.")
        }

        return AgentActionResult(
            succeeded = message.startsWith("OK:"),
            message = message,
            terminal = action.action == "go_home" && message.startsWith("OK:")
        )
    }
}

class AppLaunchAgentModule(context: Context) : PhoneTaskModule(
    context,
    moduleId = "app-launch",
    actions = setOf("open_app")
)

class NavigationAgentModule(context: Context) : PhoneTaskModule(
    context,
    moduleId = "navigation",
    actions = setOf("go_back", "go_home")
)

class TapAgentModule(context: Context) : PhoneTaskModule(
    context,
    moduleId = "screen-tap",
    actions = setOf("tap")
)

class SearchInputAgentModule(context: Context) : PhoneTaskModule(
    context,
    moduleId = "search-input",
    actions = setOf("type_text", "submit_search")
)

class ScrollAgentModule(context: Context) : PhoneTaskModule(
    context,
    moduleId = "screen-scroll",
    actions = setOf("scroll")
)

class GestureAgentModule(context: Context) : PhoneTaskModule(
    context,
    moduleId = "screen-gestures",
    actions = setOf("swipe", "pinch", "rotate", "two_finger_swipe")
)
