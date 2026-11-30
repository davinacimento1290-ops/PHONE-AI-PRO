package com.phoneaipro.phoneuse

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast
import com.phoneaipro.security.FinancialAppGuard
import java.util.ArrayDeque

/**
 * Local safety monitor. It does not click, type, scroll, capture screenshots,
 * or transmit screen content. It classifies and announces financial or ambiguous screens.
 * The autonomous action runner is intentionally not enabled in this component.
 */
class PhoneUseAccessibilityService : AccessibilityService() {
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val packageName = event?.packageName?.toString()
        val packageDecision = FinancialAppGuard.inspectPackage(packageName)
        if (packageDecision.blocked) {
            announceBlock(packageDecision.reason)
            return
        }

        val root = rootInActiveWindow
        if (root == null) {
            announceBlock("Não foi possível verificar a tela atual. A automação foi bloqueada.")
            return
        }

        val rootPackage = root.packageName?.toString()
        if (rootPackage != packageName) {
            root.recycle()
            announceBlock("A tela mudou durante a verificação. A automação foi bloqueada.")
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
                        val child = node.getChild(index) ?: continue
                        queue.add(child)
                    }
                } finally {
                    node.recycle()
                }
            }
            scanTruncated = queue.isNotEmpty() || visited >= MAX_NODES || collectedLength >= MAX_TEXT_LENGTH
        } catch (_: Exception) {
            scanTruncated = true
        } finally {
            while (queue.isNotEmpty()) {
                queue.removeFirst().recycle()
            }
        }

        val complete = visited > 0 && !scanTruncated && collectedLength < MAX_TEXT_LENGTH
        val decision = FinancialAppGuard.inspect(packageName, visibleTexts, complete)
        if (decision.blocked) {
            announceBlock(decision.reason)
        } else {
            lastAnnouncement = null
        }
    }

    override fun onInterrupt() = Unit

    private fun announceBlock(reason: String?) {
        val message = reason ?: "Tela não verificada. PHONE AI PRO bloqueado por segurança."
        if (message == lastAnnouncement) return
        lastAnnouncement = message
        Toast.makeText(applicationContext, message, Toast.LENGTH_LONG).show()
    }

    companion object {
        private const val MAX_NODES = 250
        private const val MAX_TEXT_LENGTH = 16000
        @Volatile private var lastAnnouncement: String? = null
    }
}
