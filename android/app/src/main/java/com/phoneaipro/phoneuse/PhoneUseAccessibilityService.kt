package com.phoneaipro.phoneuse

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast
import com.phoneaipro.security.FinancialAppGuard
import java.lang.ref.WeakReference
import java.util.ArrayDeque

/**
 * Local accessibility monitor and restricted navigation bridge.
 * It never clicks UI nodes, types text, scrolls, captures screenshots or uploads screen data.
 */
class PhoneUseAccessibilityService : AccessibilityService() {
    override fun onServiceConnected() {
        super.onServiceConnected()
        activeService = WeakReference(this)
    }

    override fun onDestroy() {
        if (activeService?.get() === this) activeService = null
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            event.eventType != AccessibilityEvent.TYPE_WINDOWS_CHANGED
        ) return

        val packageName = event.packageName?.toString()?.takeIf { it.isNotBlank() } ?: return
        val packageDecision = FinancialAppGuard.inspectPackage(packageName)
        if (packageDecision.blocked) {
            announceOnce(packageName, packageDecision.reason)
            return
        }

        val root = rootInActiveWindow ?: run {
            announceOnce(packageName, "Tela não verificável. A navegação automatizada foi bloqueada.")
            return
        }
        val visibleTexts = ArrayList<CharSequence?>()
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0
        var collectedLength = 0
        var truncated = false
        try {
            while (queue.isNotEmpty() && visited < MAX_NODES && collectedLength < MAX_TEXT_LENGTH) {
                val node = queue.removeFirst()
                visited++
                try {
                    if (node.isVisibleToUser && !node.isPassword) {
                        node.text?.toString()?.let { visibleTexts.add(it); collectedLength += it.length }
                        node.contentDescription?.toString()?.let { visibleTexts.add(it); collectedLength += it.length }
                    }
                    for (index in 0 until node.childCount) node.getChild(index)?.let(queue::addLast)
                } finally {
                    node.recycle()
                }
            }
            truncated = queue.isNotEmpty() || visited >= MAX_NODES || collectedLength >= MAX_TEXT_LENGTH
        } catch (_: Exception) {
            truncated = true
        } finally {
            while (queue.isNotEmpty()) queue.removeFirst().recycle()
        }

        val complete = visited > 0 && !truncated && collectedLength < MAX_TEXT_LENGTH
        val decision = FinancialAppGuard.inspect(packageName, visibleTexts, complete)
        if (decision.blocked) announceOnce(packageName, decision.reason)
        else resetAnnouncement(packageName)
    }

    override fun onInterrupt() = Unit

    private fun announceOnce(packageName: String, reason: String?) {
        val message = reason ?: "Tela não verificável. A navegação foi bloqueada."
        val key = "$packageName|$message"
        if (key == lastAnnouncement) return
        lastAnnouncement = key
        Toast.makeText(applicationContext, message, Toast.LENGTH_LONG).show()
    }

    private fun resetAnnouncement(packageName: String) {
        if (lastAnnouncement?.startsWith("$packageName|") == true) lastAnnouncement = null
    }

    companion object {
        private const val MAX_NODES = 250
        private const val MAX_TEXT_LENGTH = 16000
        @Volatile private var lastAnnouncement: String? = null
        @Volatile private var activeService: WeakReference<PhoneUseAccessibilityService>? = null

        /** Back/Home are permitted only after a complete, local, fail-closed screen inspection. */
        fun performGuardedNavigation(action: String): Boolean {
            val service = activeService?.get() ?: return false
            if (action != "go_back" && action != "go_home") return false
            val root = service.rootInActiveWindow ?: return false
            val activePackage = root.packageName?.toString()
            val texts = ArrayList<CharSequence?>()
            val queue = ArrayDeque<AccessibilityNodeInfo>()
            queue.add(root)
            var visited = 0
            var chars = 0
            var complete = true
            try {
                while (queue.isNotEmpty() && visited < MAX_NODES && chars < MAX_TEXT_LENGTH) {
                    val node = queue.removeFirst()
                    visited++
                    try {
                        if (node.isVisibleToUser && !node.isPassword) {
                            node.text?.toString()?.let { texts.add(it); chars += it.length }
                            node.contentDescription?.toString()?.let { texts.add(it); chars += it.length }
                        }
                        for (index in 0 until node.childCount) node.getChild(index)?.let(queue::addLast)
                    } finally {
                        node.recycle()
                    }
                }
                complete = queue.isEmpty() && visited in 1 until MAX_NODES && chars < MAX_TEXT_LENGTH
            } catch (_: Exception) {
                complete = false
            } finally {
                while (queue.isNotEmpty()) queue.removeFirst().recycle()
            }
            if (FinancialAppGuard.inspect(activePackage, texts, complete).blocked) return false
            return when (action) {
                "go_back" -> service.performGlobalAction(GLOBAL_ACTION_BACK)
                "go_home" -> service.performGlobalAction(GLOBAL_ACTION_HOME)
                else -> false
            }
        }
    }
}
