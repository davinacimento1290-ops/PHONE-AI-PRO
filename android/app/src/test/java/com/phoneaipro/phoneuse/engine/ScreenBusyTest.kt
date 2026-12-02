package com.phoneaipro.phoneuse.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenBusyTest {
    private fun node(
        text: String? = null,
        className: String? = "android.view.View",
        hasRange: Boolean = false,
        visible: Boolean = true,
        covered: Boolean = false
    ) = UiNode(
        windowId = 1, path = emptyList(), className = className,
        text = text, contentDescription = null, hint = null, viewId = null,
        bounds = Bounds(10, 10, 300, 100),
        hasRange = hasRange, visibleToUser = visible, covered = covered
    )

    private fun screen(vararg nodes: UiNode) = ScreenSnapshot(
        packageName = "com.example.app",
        displayWidth = 1080, displayHeight = 2400,
        roots = listOf(UiNode(
            windowId = 1, path = emptyList(), className = "android.view.ViewGroup",
            text = null, contentDescription = null, hint = null, viewId = null,
            bounds = Bounds(0, 0, 1080, 2400), children = nodes.toList()
        ))
    )

    @Test fun detectsPortugueseAndEnglishLoadingLabels() {
        assertTrue(ScreenBusy.isBusy(screen(node(text = "Carregando..."))))
        assertTrue(ScreenBusy.isBusy(screen(node(text = "Loading"))))
    }

    @Test fun detectsIndeterminateProgressButNotDeterminateRange() {
        assertTrue(ScreenBusy.isBusy(screen(node(className = "android.widget.ProgressBar"))))
        assertFalse(ScreenBusy.isBusy(screen(node(className = "android.widget.ProgressBar", hasRange = true))))
    }

    @Test fun ignoresHiddenAndCoveredLoadingLabels() {
        assertFalse(ScreenBusy.isBusy(screen(node(text = "Carregando", visible = false))))
        assertFalse(ScreenBusy.isBusy(screen(node(text = "Loading", covered = true))))
    }

    @Test fun detectsBlankTransitionButNotOwnApp() {
        val blank = screen()
        assertTrue(ScreenBusy.isBlank(blank))
        val own = blank.copy(packageName = null, ownAppInFront = true)
        assertFalse(ScreenBusy.isBusy(own))
    }
}
