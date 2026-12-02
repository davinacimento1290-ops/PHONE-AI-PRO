package com.phoneaipro.phoneuse.engine

/**
 * Detects an in-progress app transition from visible accessibility nodes.
 * Indeterminate progress indicators and short loading labels count; determinate sliders do not.
 * Adapted from OpenPhoneUse ScreenBusy.kt (MIT); see third_party/openphoneuse/LICENSE.
 */
object ScreenBusy {
    private val loadingWords = listOf("carregando", "loading", "abrindo", "aguarde", "please wait", "buscando")
    private const val MAX_LABEL = 24

    fun isBusy(snapshot: ScreenSnapshot): Boolean {
        if (snapshot.packageName == null) return !snapshot.ownAppInFront
        return snapshot.appRoots.any { busy(it, snapshot.displayWidth, snapshot.displayHeight) }
    }

    fun isBlank(snapshot: ScreenSnapshot): Boolean =
        !snapshot.activeIsSystem &&
            snapshot.appRoots.none { hasContent(it, snapshot.displayWidth, snapshot.displayHeight) }

    private fun hasContent(node: UiNode, width: Int, height: Int): Boolean {
        if (node.covered || !node.visibleToUser) return false
        val onScreen = visible(node.bounds, width, height)
        val hasContent = onScreen && (
            node.isActionable || !node.text.isNullOrBlank() ||
                !node.contentDescription.isNullOrBlank()
            )
        return hasContent || node.children.any { hasContent(it, width, height) }
    }

    private fun busy(node: UiNode, width: Int, height: Int): Boolean {
        if (!node.visibleToUser || node.covered) return false
        if (visible(node.bounds, width, height) && looksLoading(node)) return true
        return node.children.any { busy(it, width, height) }
    }

    private fun looksLoading(node: UiNode): Boolean {
        val cls = node.className.orEmpty()
        if (cls.endsWith("ProgressBar") || cls.endsWith("ProgressIndicator")) return !node.hasRange
        return listOfNotNull(node.text, node.contentDescription).any { raw ->
            val value = raw.trim()
            value.length <= MAX_LABEL && loadingWords.any { value.contains(it, ignoreCase = true) }
        }
    }

    private fun visible(b: Bounds, width: Int, height: Int): Boolean =
        !b.isEmpty && b.right > 0 && b.bottom > 0 && b.left < width && b.top < height
}
