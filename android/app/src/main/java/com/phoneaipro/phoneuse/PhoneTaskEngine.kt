package com.phoneaipro.phoneuse

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import com.phoneaipro.AgentAction
import com.phoneaipro.security.FinancialAppGuard

sealed class PhoneTask {
    data class OpenApp(val app: LaunchableApp) : PhoneTask()
    data object OpenHome : PhoneTask()
}

sealed class TaskParseResult {
    data class Ready(val task: PhoneTask, val confirmation: String) : TaskParseResult()
    data object NotACommand : TaskParseResult()
    data class Rejected(val reason: String) : TaskParseResult()
}

/** Local command parser plus executor for the server's strictly allow-listed agent plan. */
class PhoneTaskEngine(private val context: Context) {
    private val catalog = AppCatalog(context)

    fun parse(text: String): TaskParseResult {
        val command = text.trim()
        if (command.matches(Regex("(?i)^(ir para )?(tela inicial|início|inicio|home)$"))) {
            return TaskParseResult.Ready(PhoneTask.OpenHome, "Ir para a tela inicial do Android?")
        }
        val match = Regex("(?i)^(?:por favor[, ]*)?(?:abra|abrir|abre|inicie|iniciar|execute|executar)\\s+(?:o app |o aplicativo |a aplicação |app |aplicativo )?(.+?)\\s*[.!?]*$")
            .matchEntire(command) ?: return TaskParseResult.NotACommand
        val requested = match.groupValues[1].trim()
        val app = catalog.findSafeApp(requested)
            ?: return TaskParseResult.Rejected("Não encontrei um aplicativo compatível ou ele está bloqueado pela proteção financeira.")
        if (FinancialAppGuard.inspectPackage(app.packageName).blocked) {
            return TaskParseResult.Rejected("Esse aplicativo está protegido e não pode ser controlado.")
        }
        return TaskParseResult.Ready(PhoneTask.OpenApp(app), "Abrir ${app.label}?")
    }

    suspend fun executeAgentAction(action: AgentAction, stepNumber: Int, totalSteps: Int): String {
        if (FloatingAssistantService.isStopRequested(context)) return "ERRO: Tarefa cancelada."
        if (!Settings.canDrawOverlays(context)) {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            return "ERRO: Permita Exibir sobre outros apps e tente novamente."
        }
        FloatingAssistantService.start(context, "Etapa $stepNumber/$totalSteps: ${action.reason}".take(120))
        return when (action.action) {
            "open_app" -> {
                val requested = action.appName ?: return "ERRO: Nome do aplicativo ausente."
                val app = catalog.findSafeApp(requested)
                    ?: return "ERRO: Aplicativo '$requested' não encontrado ou bloqueado pela proteção financeira."
                if (FinancialAppGuard.inspectPackage(app.packageName).blocked) {
                    return "ERRO: Ação bloqueada pela proteção financeira."
                }
                val launch = context.packageManager.getLaunchIntentForPackage(app.packageName)
                    ?: return "ERRO: Não foi possível abrir ${app.label}."
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(launch)
                "OK: Aberto: ${app.label}."
            }
            "go_back", "go_home" -> {
                val success = PhoneUseAccessibilityService.performGuardedNavigation(action.action)
                if (success) {
                    if (action.action == "go_back") "OK: Voltou uma tela." else "OK: Foi para a tela inicial."
                } else {
                    "ERRO: Navegação bloqueada. Ative a acessibilidade e confirme que a tela pode ser verificada."
                }
            }
            "tap" -> {
                val index = action.elementIndex
                if (index != null) PhoneUseAccessibilityService.performSafeTapByIndex(index)
                else {
                    val target = action.target ?: return "ERRO: O plano não informou qual controle tocar."
                    PhoneUseAccessibilityService.performSafeTap(target)
                }
            }
            "type_text" -> {
                val target = action.target ?: return "ERRO: O plano não informou o campo de busca."
                val value = action.text ?: return "ERRO: O plano não informou o texto de busca."
                PhoneUseAccessibilityService.performSafeText(target, value)
            }
            "submit_search" -> PhoneUseAccessibilityService.performSafeSearchSubmit()
            "scroll" -> {
                val direction = action.direction ?: return "ERRO: Direção de rolagem ausente."
                PhoneUseAccessibilityService.performSafeScroll(direction, action.target)
            }
            "swipe" -> PhoneUseAccessibilityService.performSafeSwipe(
                action.x1 ?: return "ERRO: Coordenada inicial ausente.",
                action.y1 ?: return "ERRO: Coordenada inicial ausente.",
                action.x2 ?: return "ERRO: Coordenada final ausente.",
                action.y2 ?: return "ERRO: Coordenada final ausente.",
                action.durationMs
            )
            "pinch" -> PhoneUseAccessibilityService.performSafePinch(
                action.centerX ?: return "ERRO: Centro do zoom ausente.",
                action.centerY ?: return "ERRO: Centro do zoom ausente.",
                action.zoomIn ?: return "ERRO: Direção do zoom ausente.",
                action.durationMs
            )
            "rotate" -> PhoneUseAccessibilityService.performSafeRotate(
                action.centerX ?: return "ERRO: Centro da rotação ausente.",
                action.centerY ?: return "ERRO: Centro da rotação ausente.",
                action.degrees ?: return "ERRO: Ângulo ausente.",
                action.durationMs
            )
            "two_finger_swipe" -> PhoneUseAccessibilityService.performSafeTwoFingerSwipe(
                action.x1 ?: return "ERRO: Coordenada inicial ausente.",
                action.y1 ?: return "ERRO: Coordenada inicial ausente.",
                action.x2 ?: return "ERRO: Coordenada final ausente.",
                action.y2 ?: return "ERRO: Coordenada final ausente.",
                action.durationMs
            )
            else -> "ERRO: Ação não permitida pelo PHONE AI PRO."
        }
    }

    fun execute(task: PhoneTask): String {
        if (!Settings.canDrawOverlays(context)) {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            return "Autorize 'Exibir sobre outros apps' e envie o comando novamente."
        }
        return when (task) {
            is PhoneTask.OpenApp -> {
                if (FinancialAppGuard.inspectPackage(task.app.packageName).blocked) {
                    return "Ação bloqueada pela proteção financeira."
                }
                val launch = context.packageManager.getLaunchIntentForPackage(task.app.packageName)
                    ?: return "Não foi possível abrir esse aplicativo."
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                FloatingAssistantService.beginTask(context, "Abrindo ${task.app.label}")
                context.startActivity(launch)
                "Solicitação enviada: ${task.app.label}."
            }
            PhoneTask.OpenHome -> {
                FloatingAssistantService.beginTask(context, "Indo para a tela inicial")
                context.startActivity(
                    Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
                "Voltando para a tela inicial."
            }
        }
    }
}
