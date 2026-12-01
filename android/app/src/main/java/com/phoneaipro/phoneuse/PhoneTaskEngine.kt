package com.phoneaipro.phoneuse

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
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

/** Safe first slice: explicit app-launch and Home commands only. */
class PhoneTaskEngine(private val context: Context) {
    private val catalog = AppCatalog(context)
    fun parse(text: String): TaskParseResult {
        val command = text.trim()
        if (command.matches(Regex("(?i)^(ir para )?(tela inicial|início|inicio|home)$")))
            return TaskParseResult.Ready(PhoneTask.OpenHome, "Ir para a tela inicial do Android?")
        val match = Regex("(?i)^(?:por favor[, ]*)?(?:abra|abrir|abre|inicie|iniciar|execute|executar)\\s+(?:o app |o aplicativo |a aplicação |app |aplicativo )?(.+?)\\s*[.!?]*$")
            .matchEntire(command) ?: return TaskParseResult.NotACommand
        val requested = match.groupValues[1].trim()
        val app = catalog.findSafeApp(requested)
            ?: return TaskParseResult.Rejected("Não encontrei um aplicativo compatível ou ele está bloqueado pela proteção financeira.")
        if (FinancialAppGuard.inspectPackage(app.packageName).blocked)
            return TaskParseResult.Rejected("Esse aplicativo está protegido e não pode ser controlado.")
        return TaskParseResult.Ready(PhoneTask.OpenApp(app), "Abrir ${app.label}?")
    }
    fun execute(task: PhoneTask): String {
        if (!Settings.canDrawOverlays(context)) {
            context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return "Autorize 'Exibir sobre outros apps' e envie o comando novamente."
        }
        return when (task) {
            is PhoneTask.OpenApp -> {
                if (FinancialAppGuard.inspectPackage(task.app.packageName).blocked) return "Ação bloqueada pela proteção financeira."
                val launch = context.packageManager.getLaunchIntentForPackage(task.app.packageName)
                    ?: return "Não foi possível abrir esse aplicativo."
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                FloatingAssistantService.start(context, "Abrindo ${task.app.label}")
                context.startActivity(launch)
                "Solicitação enviada: ${task.app.label}."
            }
            PhoneTask.OpenHome -> {
                FloatingAssistantService.start(context, "Indo para a tela inicial")
                context.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                "Voltando para a tela inicial."
            }
        }
    }
}
