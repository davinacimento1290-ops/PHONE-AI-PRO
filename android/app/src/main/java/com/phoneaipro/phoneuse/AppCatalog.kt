package com.phoneaipro.phoneuse
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import com.phoneaipro.security.FinancialAppGuard
import java.text.Normalizer
import java.util.Locale

data class LaunchableApp(val label: String, val packageName: String)

/** Lists launchable apps while excluding finance-related packages. */
class AppCatalog(context: Context) {
    private val appContext = context.applicationContext
    @Suppress("DEPRECATION")
    fun listSafeApps(): List<LaunchableApp> {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return appContext.packageManager.queryIntentActivities(intent, PackageManager.MATCH_ALL)
            .mapNotNull { info ->
                val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
                if (pkg == appContext.packageName || FinancialAppGuard.inspectPackage(pkg).blocked) return@mapNotNull null
                val label = info.loadLabel(appContext.packageManager)?.toString()?.trim().orEmpty()
                if (label.isBlank()) null else LaunchableApp(label, pkg)
            }.distinctBy { it.packageName }.sortedBy { it.label.lowercase(Locale.ROOT) }
    }
    fun findSafeApp(name: String): LaunchableApp? {
        val query = normalize(name)
        if (query.isBlank()) return null
        val apps = listSafeApps()
        return apps.firstOrNull { normalize(it.label) == query }
            ?: apps.firstOrNull { normalize(it.label).contains(query) }
    }
    private fun normalize(value: String): String =
        Normalizer.normalize(value.lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "").replace(Regex("[^a-z0-9 ]"), " ")
            .replace(Regex("\\s+"), " ").trim()
}
