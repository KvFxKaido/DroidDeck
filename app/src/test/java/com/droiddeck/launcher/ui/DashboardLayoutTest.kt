package com.droiddeck.launcher.ui

import com.droiddeck.launcher.HomeWidgets.BuiltIn
import com.droiddeck.launcher.HomeWidgets.Placed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DashboardLayoutTest {
    private val items = BuiltIn.initial.map { it.placed() } + Placed(10, 367, 284)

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

    private val start = WidgetBox(120, 140, 240, 160)
    private val limits = WidgetLimits(100..320, 80..220)

    @Test fun everyEdgeAndCornerClampsWithoutMovingItsOpposite() {
        for (tool in limits.handles) {
            assertEquals(tool, limits.hit(start, tool.x(start), tool.y(start), true))
            for (step in listOf(-1000, -17, 0, 17, 1000)) {
                val b = adjustWidget(start, tool, limits, 800, 600, step, step).box
                assertEquals((240 + step * tool.horizontal).coerceIn(100, 320), b.width)
                assertEquals((160 + step * tool.vertical).coerceIn(80, 220), b.height)
                if (tool.horizontal <= 0) assertEquals(start.right, b.right)
                if (tool.horizontal >= 0) assertEquals(start.x, b.x)
                if (tool.vertical <= 0) assertEquals(start.bottom, b.bottom)
                if (tool.vertical >= 0) assertEquals(start.y, b.y)
            }
        }
    }

    @Test fun compactTouchTargetsLeaveAnInteriorAndRespectFixedAxes() {
        val compact = WidgetBox(0, 0, 96, 56)
        val horizontal = WidgetLimits(96..320, 56..56)
        assertEquals(Handle.MOVE, horizontal.hit(compact, 48f, 27f, false))
        assertEquals(Handle.LEFT, horizontal.hit(compact, 9f, 8f, false))
        assertEquals(Handle.RIGHT, horizontal.hit(compact, 93f, 28f, true))
        assertEquals(null, horizontal.hit(compact, 105f, 28f, true))
        assertEquals(listOf(Handle.RIGHT, Handle.LEFT), horizontal.anchors)
        assertEquals(listOf(Handle.BOTTOM, Handle.TOP), WidgetLimits(96..96, 56..222).anchors)
        assertEquals(compact, adjustWidget(compact, Handle.BOTTOM, horizontal, 400, 400, 0, 50).box)
        assertEquals(Handle.NW, limits.hit(compact, 8f, 6f, false))
        assertEquals(Handle.MOVE, limits.hit(compact, 48f, 28f, false))
    }

    @Test fun tallerFramesEnlargeFixedHeightContentWithoutStretchingIt() {
        val music = WidgetLimits(192..560, 56..480, fixedProviderHeight = 80)
        val portrait = WidgetBox(0, 260, 560, 199)
        val scale = music.contentScale(portrait)
        assertEquals(199f, scale * 80, 0.01f)
        assertEquals(560f, scale * music.providerWidth(portrait), 1.5f)
        val narrow = portrait.copy(width = 288, height = 360)
        assertEquals(1.5f, music.contentScale(narrow), 0.001f)
        assertEquals(192, music.providerWidth(narrow))
        assertEquals(1f, music.contentScale(portrait.copy(height = 56)), 0f)
        val flexible = music.copy(fixedProviderHeight = null)
        assertEquals(1f, flexible.contentScale(portrait), 0f)
        assertEquals(560, flexible.providerWidth(portrait))
    }

    @Test fun scalingLeavesSpaceForHostPaddingAndTheFullRowOfControls() {
        val music = WidgetLimits(192..560, 56..480, fixedProviderHeight = 80, preferredWidth = 364, verticalPadding = 16)
        val portrait = WidgetBox(0, 260, 560, 199)
        assertEquals(364, music.providerWidth(portrait))
        assertEquals(560f / 364, music.contentScale(portrait), 0.001f)
        val landscape = WidgetBox(0, 0, 555, 109)
        assertEquals(109f / 96, music.contentScale(landscape), 0.001f)
        assertEquals(1f, music.contentScale(portrait.copy(width = 300)), 0f)
    }

    @Test fun fractionalScaleAndScrolledCoordinatesUseAbsoluteTravelWithoutDrift() {
        val density = 2f * 1.25f
        val origin = start.bottom * density - 187f + 4f
        for (px in (0..100) + (100 downTo 0)) {
            val travel = dragDelta(origin, origin + px, density)
            val box = adjustWidget(start, Handle.SE, limits, 800, 600, travel, travel).box
            assertEquals(start.width + kotlin.math.round(px / 2.5f).toInt(), box.width)
            assertEquals(start.height + travel, box.height)
            assertEquals(start.x, box.x)
            assertEquals(start.y, box.y)
        }
    }

    @Test fun guidesCaptureAndReleaseIndependentlyWithoutBreakingBounds() {
        val first = adjustWidget(start, Handle.RIGHT, limits, 800, 600, 35, 0, emptyList())
        assertEquals(400, first.box.right)
        val held = adjustWidget(start, Handle.RIGHT, limits, 800, 600, 51, 0, emptyList(), first)
        assertEquals(400, held.box.right)
        val free = adjustWidget(start, Handle.RIGHT, limits, 800, 600, 53, 0, emptyList(), held)
        assertEquals(413, free.box.right)
        assertEquals(395, adjustWidget(start, Handle.RIGHT, limits, 800, 600, 35, 0).box.right)
        assertEquals(440, adjustWidget(start, Handle.RIGHT, limits, 888, 600, 84, 0, emptyList()).box.right)
        assertEquals(start, adjustWidget(start, Handle.RIGHT, limits, 800, 600, 0, 0, emptyList(), held).box)
    }

    @Test fun resizePreviewMatchesReloadAndNeverAccumulatesNeighborDisplacement() {
        val snapshot = DashboardSnapshot(items, 976, 520)
        val original = snapshot.boxes.getValue(10)
        val box = WidgetBox(0, 0, 488, 255)
        val preview = snapshot.preview(10, box)
        checkLayout(preview, 976)
        assertEquals(box, preview[10])
        assertEquals(preview, dashboardLayout(snapshot.result(10, box), 976, 520))
        assertEquals(items, snapshot.result(10, original))
        assertEquals(snapshot.boxes, snapshot.preview(10, original))
        assertEquals(preview, snapshot.preview(10, box))
        val narrow = DashboardSnapshot(items, 300, 680)
        assertEquals(367, narrow.result(10, narrow.boxes.getValue(10).copy(y = 50)).last().widthDp)
    }

    @Test fun staleScrollOffsetsReturnToTheViewportWithoutChangingSavedGeometry() {
        val widgets = listOf(Placed(1, 200, 70, 0.5f, 3.5f), Placed(2, 220, 100, 0f, 0f))
        val fit = fitDashboard(widgets, 420, 290)
        assertEquals(1f, fit.scale, 0f)
        assertEquals(WidgetBox(110, 220, 200, 70), fit.boxes[1])
        assertEquals(widgets, fit.result(1, fit.boxes.getValue(1)))
        assertEquals(290, fit.extent)
    }

    @Test fun orientationFitUsesOneScaleAndKeepsTheWholeBoardVisible() {
        val wide = listOf(
            Placed(1, 320, 80, 0.53f, 0.87f), Placed(2, 560, 360, 0.54f, 3.48f),
            Placed(3, 240, 240, 0f, 2.43f), Placed(4, 127, 86, 0f, 0f),
        )
        val tall = listOf(
            Placed(1, 320, 80, 0.5f, 0.87f), Placed(2, 560, 185, 0f, 0f),
            Placed(3, 240, 240, 0.54f, 1.01f), Placed(4, 240, 240, 0.54f, 1.4f),
        )
        for ((widgets, width, height) in listOf(Triple(wide, 795, 239), Triple(wide, 1043, 520), Triple(tall, 342, 646))) {
            val fit = fitDashboard(widgets, width, height)
            checkLayout(fit.boxes, fit.width)
            assertEquals(fit.height, fit.extent)
            assertEquals(width.toFloat(), fit.width * fit.scale, 1f)
            assertEquals(height.toFloat(), fit.height * fit.scale, 1f)
            for (w in widgets) {
                val b = fit.boxes.getValue(w.id)
                assertEquals(w.widthDp, b.width)
                assertEquals(w.heightDp, b.height)
                assertTrue(b.bottom <= fit.height)
            }
            assertEquals(fit.boxes, dashboardLayout(positionedWidgets(widgets, fit.boxes, fit.width, fit.height), fit.width, fit.height))
        }
    }

    @Test fun shrinkingAFullWidthWidgetKeepsThePreviewScaleAcrossEdits() {
        val fit = fitDashboard(listOf(Placed(1, 560, 185, 0f, 0f)), 342, 646)
        val smaller = WidgetBox(0, 0, 440, 140)
        val saved = fitDashboard(fit.result(1, smaller), 342, 646)
        assertEquals(fit.scale, saved.scale, 0.001f)
        assertEquals(smaller, saved.boxes[1])
        val again = fitDashboard(saved.result(1, smaller.copy(width = 400)), 342, 646)
        assertEquals(fit.scale, again.scale, 0.001f)
        assertEquals(1f, fitDashboard(again.items, 920, 520).scale, 0.001f)
    }

    @Test fun normalLayoutsStayInPlaceAndCrowdedLayoutsRemainReachable() {
        val placed = listOf(Placed(1, 270, 80, 0.5f, 0.7f), Placed(2, 160, 110, 0.1f, 0.1f))
        val fit = fitDashboard(placed, 450, 600)
        assertEquals(1f, fit.scale, 0f)
        assertEquals(WidgetBox(90, 420, 270, 80), fit.boxes[1])
        assertEquals(WidgetBox(29, 60, 160, 110), fit.boxes[2])
        val crowded = fitDashboard(List(7) { Placed(it, 280, 260) }, 300, 360)
        checkLayout(crowded.boxes, crowded.width)
        assertEquals(7, crowded.boxes.size)
        assertTrue(crowded.extent > crowded.height)
        assertEquals(crowded.boxes.values.maxOf { it.bottom }, crowded.extent)
    }
}
