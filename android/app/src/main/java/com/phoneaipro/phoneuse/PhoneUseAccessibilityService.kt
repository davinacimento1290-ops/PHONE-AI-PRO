package com.phoneaipro.phoneuse

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast
import com.phoneaipro.security.FinancialAppGuard
import java.util.ArrayDeque\nimport java.lang.ref.WeakReference

/**
 * Local, read-only safety monitor.
 * It never clicks, types, scrolls, captures screenshots or sends screen data.
 * No autonomous action runner is enabled in this version.
 */
class PhoneUseAccessibilityService : AccessibilityService() {\n    override fun onServiceConnected() {\n        super.onServiceConnected()\n        activeService = WeakReference(this)\n    }\n\n    override fun onDestroy() {\n        if (activeService?.get() === this) activeService = null\n        super.onDestroy()\n    }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Ignore focus/content chatter. A full scan is only useful after a window transition.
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
            // Fail closed internally. There is no action runner in this release to execute.
            resetAnnouncement(packageName)
            return
        }

        val visibleTexts = ArrayList<CharSequence?>()
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0
        var collectedLength = 0
        var scanTruncated = false

        try {
            while (queue.isNotEmpty() && visited < MAX_NODES && collectedLength < MAX_TEXT_LENGTH) {
                val node = queue.removeFirst()
                visited++
                try {
                    if (node.isVisibleToUser && !node.isPassword) {
                        node.text?.toString()?.let {
                            visibleTexts.add(it)
                            collectedLength += it.length
                        }
                        node.contentDescription?.toString()?.let {
                            visibleTexts.add(it)
                            collectedLength += it.length
                        }
                    }
                    for (index in 0 until node.childCount) {
                        node.getChild(index)?.let(queue::addLast)
                    }
                } finally {
                    node.recycle()
                }
            }
            scanTruncated = queue.isNotEmpty() || visited >= MAX_NODES || collectedLength >= MAX_TEXT_LENGTH
        } catch (_: Exception) {
            scanTruncated = true
        } finally {
            while (queue.isNotEmpty()) queue.removeFirst().recycle()
        }

        val complete = visited > 0 && !scanTruncated && collectedLength < MAX_TEXT_LENGTH
        val decision = FinancialAppGuard.inspect(packageName, visibleTexts, complete)
        if (decision.blocked) {
            announceOnce(packageName, decision.reason)
        } else {
            resetAnnouncement(packageName)
        }
    }

    override fun onInterrupt() = Unit

    private fun announceOnce(packageName: String, reason: String?) {
        val message = reason ?: "Tela não verificável. Recursos automatizados permanecem bloqueados."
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
    }
}
