package com.phoneaipro.phoneuse

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EdgeGuardTest {
    private val edges = EdgeGuard.Edges(
        width = 1080, height = 2400, side = 48, top = 48, bottom = 64
    )

    @Test fun rotationFitsInsideGestureSafeArea() {
        val plan = edges.rotate(540, 1200, 90)
        assertNotNull(plan)
        plan!!
        assertTrue(plan.starts.all { (x, y) -> x in 48..1031 && y in 48..2335 })
    }

    @Test fun twoFingerSwipeKeepsBothContactsOnScreen() {
        val plan = edges.twoFingerSwipe(300, 1200, 800, 1200)
        assertNotNull(plan)
        plan!!
        assertTrue(plan.starts.all { (x, y) -> x in 48..1031 && y in 48..2335 })
        assertTrue(plan.travelPx > 0)
    }

    @Test fun pinchKeepsThePairInsideDisplay() {
        val (first, second) = EdgeGuard.pinch(540, 1200, true, 1080, 2400, 48, 48, 64)
        for (stroke in listOf(first, second)) {
            assertTrue(stroke.x1 in 0 until 1080)
            assertTrue(stroke.x2 in 0 until 1080)
            assertTrue(stroke.y1 in 48..2335)
            assertTrue(stroke.y2 in 48..2335)
        }
    }

    @Test fun swipeStartIsMovedAwayFromSystemEdge() {
        val safe = EdgeGuard.keepOff(
            EdgeGuard.Stroke(2, 2, 500, 500), 1080, 2400, 48, 48, 64
        )
        assertTrue(safe.x1 >= 48)
        assertTrue(safe.y1 >= 48)
    }
}
