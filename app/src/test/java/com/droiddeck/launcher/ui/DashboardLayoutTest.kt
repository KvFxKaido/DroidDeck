package com.droiddeck.launcher.ui

import com.droiddeck.launcher.HomeWidgets.BuiltIn
import com.droiddeck.launcher.HomeWidgets.Placed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DashboardLayoutTest {
    private val items = BuiltIn.entries.map { it.placed() } + Placed(10, 367, 284)

    private fun checkLayout(boxes: Map<Int, WidgetBox>, width: Int) {
        for ((id, box) in boxes) {
            assertTrue(box.x >= 0 && box.y >= 0 && box.right <= width)
            assertTrue(boxes.none { (key, other) -> key != id && box.overlaps(other) })
        }
    }

    @Test fun oldWidgetsStartInAvailableSpaceWithoutClipping() {
        val boxes = dashboardLayout(items, 976, 520)
        checkLayout(boxes, 976)
        assertEquals(items.size, boxes.size)
        assertTrue(boxes.values.all { it.bottom <= 520 })
    }

    @Test fun movingOntoAnotherWidgetKeepsTheDropAndResolvesTheCollision() {
        val original = dashboardLayout(items, 976, 520)
        val drop = original.getValue(10).copy(x = 17, y = 29)
        val moved = dashboardLayout(items, 976, 520, 10, drop)
        assertEquals(drop, moved[10])
        checkLayout(moved, 976)
        val saved = positionedWidgets(items, moved, 976, 520)
        assertEquals(moved, dashboardLayout(saved, 976, 520))
        assertEquals(items.map { it.id }, saved.map { it.id })
        checkLayout(dashboardLayout(saved, 320, 700), 320)
    }

    @Test fun compactScreenAllowsVerticalOverflowAndNeverLosesWidgets() {
        val boxes = dashboardLayout(items, 280, 300)
        checkLayout(boxes, 280)
        assertEquals(280, boxes.getValue(10).width)
        assertEquals(4, boxes.size)
        assertTrue(boxes.values.any { it.bottom > 300 })
    }

    @Test fun movingDownPastTheLastWidgetEntersTheDock() {
        val boxes = dashboardLayout(items, 976, 520)
        assertEquals(BuiltIn.DOWNLOADS.id, widgetNeighbor(boxes, BuiltIn.SOUNDTRACK.id, ShelfCommand.DOWN))
        assertEquals(null, widgetNeighbor(boxes, BuiltIn.DOWNLOADS.id, ShelfCommand.DOWN))
        assertEquals(BuiltIn.SOUNDTRACK.id, widgetNeighbor(boxes, BuiltIn.DOWNLOADS.id, ShelfCommand.UP))
        assertEquals(10, widgetNeighbor(boxes, BuiltIn.SOUNDTRACK.id, ShelfCommand.RIGHT))
        assertEquals(BuiltIn.SYSTEM.id, widgetNeighbor(boxes, 10, ShelfCommand.RIGHT))
    }

    @Test fun navigationUsesPositionsAfterADrag() {
        val boxes = mapOf(
            5 to WidgetBox(400, 100, 140, 90),
            3 to WidgetBox(185, 300, 140, 90),
            7 to WidgetBox(190, 100, 140, 90),
        )
        assertEquals(7, widgetNeighbor(boxes, 5, ShelfCommand.LEFT))
        assertEquals(3, widgetNeighbor(boxes, 7, ShelfCommand.DOWN))
        assertEquals(null, widgetNeighbor(boxes, 7, ShelfCommand.LEFT))
        assertEquals(null, widgetNeighbor(boxes, 42, ShelfCommand.RIGHT))
    }

    @Test fun movingClampsToEveryEdge() {
        val box = WidgetBox(0, 0, 300, 120)
        assertEquals(box, box.copy(x = -70, y = -20).within(500, 200))
        assertEquals(box.copy(x = 200, y = 80), box.copy(x = 390, y = 160).within(500, 200))
    }
}
