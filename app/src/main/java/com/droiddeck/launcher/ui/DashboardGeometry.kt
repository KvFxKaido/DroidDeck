package com.droiddeck.launcher.ui

import com.droiddeck.launcher.HomeWidgets.Placed
import kotlin.math.abs
import kotlin.math.roundToInt

internal enum class Handle(val horizontal: Int, val vertical: Int) {
    MOVE(0, 0), RIGHT(1, 0), LEFT(-1, 0), TOP(0, -1), BOTTOM(0, 1),
    SE(1, 1), SW(-1, 1), NW(-1, -1), NE(1, -1);

    fun x(box: WidgetBox) = box.x + (horizontal + 1) * box.width / 2f
    fun y(box: WidgetBox) = box.y + (vertical + 1) * box.height / 2f
}

internal data class WidgetLimits(
    val width: IntRange, val height: IntRange, val fixedProviderHeight: Int? = null,
    val preferredWidth: Int = 0, val verticalPadding: Int = 0,
) {
    private val horizontal = width.first < width.last
    private val vertical = height.first < height.last
    val anchors = when {
        horizontal && vertical -> listOf(Handle.SE, Handle.SW, Handle.NW, Handle.NE)
        horizontal -> listOf(Handle.RIGHT, Handle.LEFT)
        vertical -> listOf(Handle.BOTTOM, Handle.TOP)
        else -> emptyList()
    }
    val handles = Handle.entries.filter {
        it != Handle.MOVE && (horizontal || it.horizontal == 0) && (vertical || it.vertical == 0)
    }

    fun contentScale(box: WidgetBox): Float {
        val nativeHeight = fixedProviderHeight ?: return 1f
        val byHeight = box.height.toFloat() / (nativeHeight + verticalPadding)
        val byWidth = box.width.toFloat() / maxOf(width.first, preferredWidth)
        return minOf(byHeight, byWidth).coerceAtLeast(1f)
    }

    fun providerWidth(box: WidgetBox) = (box.width / contentScale(box)).roundToInt()

    fun hit(box: WidgetBox, x: Float, y: Float, mouse: Boolean, scale: Float = 1f): Handle? {
        val radius = (if (mouse) 8f else 24f) / scale
        val dx = abs(x - box.x).coerceAtMost(abs(x - box.right))
        val dy = abs(y - box.y).coerceAtMost(abs(y - box.bottom))
        val inside = box.contains(x, y)
        if (inside && dx > minOf(radius, box.width / 4f) && dy > minOf(radius, box.height / 4f)) return Handle.MOVE
        if (x < box.x - radius || x > box.right + radius || y < box.y - radius || y > box.bottom + radius) return null
        return handles.filter {
            (it.horizontal == 0 || abs(x - it.x(box)) <= radius) &&
                (it.vertical == 0 || abs(y - it.y(box)) <= radius)
        }.minByOrNull {
            val a = x - it.x(box)
            val b = y - it.y(box)
            a * a + b * b
        } ?: Handle.MOVE.takeIf { inside }
    }
}

internal fun WidgetBox.contains(x: Float, y: Float) = x >= this.x && y >= this.y && x <= right && y <= bottom

internal data class Guide(val line: Int, val offset: Int)
internal data class Adjustment(val box: WidgetBox, val x: Guide? = null, val y: Guide? = null)

private class Axis(
    val start: Int, val size: Int, val edge: Int, val bounds: Int, val sizes: IntRange, val move: Boolean,
) {
    val end = start + size
    fun clamp(delta: Int): Int {
        if (delta == 0) return 0
        if (move) return delta.coerceIn(-start, (bounds - end).coerceAtLeast(0))
        if (edge == 0 || sizes.first == sizes.last) return 0
        val max = minOf(sizes.last, if (edge < 0) end else bounds - start)
        if (max < sizes.first) return 0
        return ((size + edge * delta).coerceIn(sizes.first, max) - size) * edge
    }

    fun guide(delta: Int, previous: Guide?, lines: List<Int>): Guide? {
        if (!move && edge == 0 || delta == 0) return null
        val offsets = when {
            move -> listOf(start, start + size / 2, end)
            edge < 0 -> listOf(start)
            else -> listOf(end)
        }
        fun valid(g: Guide, distance: Int) =
            abs(g.line - g.offset - delta) <= distance && clamp(g.line - g.offset) == g.line - g.offset
        if (previous != null && valid(previous, 12)) return previous
        return offsets.flatMap { offset -> lines.map { Guide(it, offset) } }
            .filter { valid(it, 6) }.minByOrNull { abs(it.line - it.offset - delta) }
    }

    fun position(delta: Int) = if (move || edge < 0) start + delta else start
    fun length(delta: Int) = if (move) size else size + edge * delta
}

internal fun adjustWidget(
    box: WidgetBox, tool: Handle, limits: WidgetLimits, width: Int, height: Int,
    dx: Int, dy: Int, guides: Collection<WidgetBox>? = null, last: Adjustment? = null,
): Adjustment {
    val move = tool == Handle.MOVE
    val x = Axis(box.x, box.width, tool.horizontal, width, limits.width, move)
    val y = Axis(box.y, box.height, tool.vertical, height, limits.height, move)
    val gx = guides?.let {
        x.guide(dx, last?.x, listOf(0, width / 2, width) + it.flatMap { b ->
            listOf(b.x, b.right, b.x + b.width / 2, b.x - GAP, b.right + GAP)
        })
    }
    val gy = guides?.let {
        y.guide(dy, last?.y, listOf(0, height / 2, height) + it.flatMap { b ->
            listOf(b.y, b.bottom, b.y + b.height / 2, b.y - GAP, b.bottom + GAP)
        })
    }
    val a = gx?.let { it.line - it.offset } ?: x.clamp(dx)
    val b = gy?.let { it.line - it.offset } ?: y.clamp(dy)
    return Adjustment(WidgetBox(x.position(a), y.position(b), x.length(a), y.length(b)), gx, gy)
}

internal fun dragDelta(startPx: Float, currentPx: Float, density: Float) =
    ((currentPx - startPx) / density).roundToInt()

internal class DashboardSnapshot(val items: List<Placed>, val width: Int, val height: Int, val scale: Float = 1f) {
    val boxes = dashboardLayout(items, width, height)
    val extent = maxOf(height, boxes.values.maxOfOrNull { it.bottom } ?: 0)

    private val visible = positionedWidgets(items, boxes, width, height)

    fun preview(id: Int, box: WidgetBox) =
        if (boxes[id] == box) boxes else dashboardLayout(visible, width, height, id, box)

    fun result(id: Int, box: WidgetBox): List<Placed> {
        val original = boxes.getValue(id)
        if (original == box) return items
        val placed = preview(id, box)
        return positionedWidgets(items, placed, width, height).map { item ->
            if (item.id != id) item else item.copy(
                widthDp = if (box.width == original.width) item.widthDp else box.width,
                heightDp = box.height,
                minCanvasWidth = if (scale < 1f && original.width == width && box.width < width) width else item.minCanvasWidth,
                minCanvasHeight = if (scale < 1f && original.height == height && box.height < height) height else item.minCanvasHeight,
                x = if (item.widthDp > width && original.width == box.width) items.first { it.id == id }.x ?: item.x else item.x,
            )
        }
    }
}

private const val MIN_BOARD_SCALE = 0.6f

internal fun fitDashboard(items: List<Placed>, width: Int, height: Int): DashboardSnapshot {
    // Shrinking a full-span widget must not zoom the board back in on save.
    val widest = items.maxOfOrNull { maxOf(it.widthDp, it.minCanvasWidth) } ?: width
    val tallest = items.maxOfOrNull { maxOf(it.heightDp, it.minCanvasHeight) } ?: height
    var scale = minOf(1f, width.toFloat() / widest, height.toFloat() / tallest).coerceAtLeast(MIN_BOARD_SCALE)
    while (true) {
        val logicalWidth = (width / scale + 0.0001f).toInt()
        val logicalHeight = (height / scale + 0.0001f).toInt()
        val snapshot = DashboardSnapshot(items, logicalWidth, logicalHeight, scale)
        if (snapshot.extent == snapshot.height || scale == MIN_BOARD_SCALE) return snapshot
        scale = (scale - 0.05f).coerceAtLeast(MIN_BOARD_SCALE)
    }
}
