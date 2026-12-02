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
    private val restrictedAppPattern = Regex(
        "(?i)\\b(casino|betting|gambling|poker|slots|sportsbook|apostas?|cassino|vape|nicotine|porn|adult|xxx|firearm|weapon|gun|knife|sword|arma|pistola|rifle|fuzil|municao|munição)\\b"
    )
    @Suppress("DEPRECATION")
    fun listSafeApps(): List<LaunchableApp> {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return appContext.packageManager.queryIntentActivities(intent, PackageManager.MATCH_ALL)
            .mapNotNull { info ->
                val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
                if (pkg == appContext.packageName || FinancialAppGuard.inspectPackage(pkg).blocked ||
                    restrictedAppPattern.containsMatchIn(pkg)
                ) return@mapNotNull null
                val label = info.loadLabel(appContext.packageManager)?.toString()?.trim().orEmpty()
                if (label.isBlank() || restrictedAppPattern.containsMatchIn(label)) null
                else LaunchableApp(label, pkg)
            }.distinctBy { it.packageName }.sortedBy { it.label.lowercase(Locale.ROOT) }
    }
    fun findSafeApp(name: String): LaunchableApp? {
        val query = normalize(name)
        if (query.isBlank()) return null
        val apps = listSafeApps()
        apps.firstOrNull { normalize(it.label) == query }?.let { return it }
        val partialMatches = apps.filter { normalize(it.label).contains(query) }
        return partialMatches.singleOrNull()
    }

    /** Resolve an omitted model app_name only when one installed launcher label is explicit in the user's request. */
    fun findSafeAppMentionedIn(request: String): LaunchableApp? {
        val query = normalize(request)
        if (query.isBlank()) return null
        val paddedQuery = " $query "
        val matches = listSafeApps().filter { app ->
            val label = normalize(app.label)
            label.length >= 3 && paddedQuery.contains(" $label ")
        }
        val longest = matches.maxOfOrNull { normalize(it.label).length } ?: return null
        return matches.filter { normalize(it.label).length == longest }.singleOrNull()
    }
    private fun normalize(value: String): String =
        Normalizer.normalize(value.lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "").replace(Regex("[^a-z0-9 ]"), " ")
            .replace(Regex("\\s+"), " ").trim()
}
