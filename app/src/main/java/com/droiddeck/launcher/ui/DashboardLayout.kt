package com.droiddeck.launcher.ui

import com.droiddeck.launcher.HomeWidgets.BuiltIn
import com.droiddeck.launcher.HomeWidgets.Placed
import kotlin.math.roundToInt

internal data class WidgetBox(val x: Int, val y: Int, val width: Int, val height: Int) {
    val right get() = x + width
    val bottom get() = y + height

    fun overlaps(other: WidgetBox) =
        x < other.right + GAP && right + GAP > other.x && y < other.bottom + GAP && bottom + GAP > other.y

    fun within(widthDp: Int, heightDp: Int) = copy(
        x = x.coerceIn(0, (widthDp - width).coerceAtLeast(0)),
        y = y.coerceIn(0, (heightDp - height).coerceAtLeast(0)),
    )
}

internal const val GAP = 12

private fun WidgetBox.fit(taken: Collection<WidgetBox>, widthDp: Int, heightDp: Int): WidgetBox {
    if (taken.none { overlaps(it) }) return this
    val xs = sortedSetOf(x, 0, widthDp - width)
    val ys = sortedSetOf(y, 0, heightDp - height)
    for (other in taken) {
        xs.add(other.right + GAP)
        xs.add(other.x - width - GAP)
        ys.add(other.bottom + GAP)
        ys.add(other.y - height - GAP)
    }
    var best = copy(y = taken.maxOf { it.bottom } + GAP)
    var score = Long.MAX_VALUE
    for (top in ys) {
        if (top < 0) continue
        for (left in xs) {
            if (left < 0 || left + width > widthDp) continue
            val dx = (left - x).toLong()
            val dy = (top - y).toLong()
            val overflow = (top + height - maxOf(heightDp, bottom)).coerceAtLeast(0)
            val distance = dx * dx + dy * dy + overflow * 1_000_000L
            if (distance >= score) continue
            val candidate = copy(x = left, y = top)
            if (taken.none { candidate.overlaps(it) }) {
                score = distance
                best = candidate
            }
        }
    }
    return best
}

internal fun dashboardLayout(
    items: List<Placed>, width: Int, height: Int, moving: Int? = null, drop: WidgetBox? = null,
): Map<Int, WidgetBox> {
    val requested = mutableMapOf<Int, WidgetBox>()
    for (item in items.sortedBy { it.x == null }) {
        if (item.id == moving && drop != null) continue
        val w = minOf(item.widthDp, width)
        val h = item.heightDp
        val (left, top) = when (item.id) {
            BuiltIn.SOUNDTRACK.id -> 0f to 0.16f
            BuiltIn.DOWNLOADS.id -> 0.06f to 0.86f
            BuiltIn.SYSTEM.id -> 0.99f to 0.3f
            BuiltIn.CLOCK.id -> 0f to 0f
            BuiltIn.LAST_PLAYED.id -> 0f to 1f
            BuiltIn.SEARCH.id -> 0.5f to 1f
            else -> 0.54f to 0.55f
        }
        val x = ((width - w) * (item.x ?: left).coerceIn(0f, 1f)).roundToInt()
        val y = item.y?.let { (it * height).roundToInt().coerceAtLeast(0) }
            ?: ((height - h).coerceAtLeast(0) * top).roundToInt()
        requested[item.id] = WidgetBox(x, y, w, h).within(width, height)
    }

    fun place(order: List<Int>, compact: Boolean = false): Map<Int, WidgetBox> {
        val result = mutableMapOf<Int, WidgetBox>()
        if (moving != null && drop != null) result[moving] = drop
        for (id in order) {
            val box = requested.getValue(id)
            val target = if (compact) box.copy(x = 0, y = 0) else box
            result[id] = target.fit(result.values, width, height)
        }
        return result
    }

    val preferred = place(requested.keys.toList())
    if (preferred.values.all { it.bottom <= height }) return preferred
    val largestFirst = requested.entries.sortedByDescending { (_, box) -> box.width * box.height }.map { it.key }
    val reordered = place(largestFirst)
    if (reordered.values.all { it.bottom <= height }) return reordered
    return listOf(preferred, reordered, place(largestFirst, compact = true)).minBy { boxes ->
        boxes.values.maxOf { it.bottom }
    }
}

internal fun positionedWidgets(items: List<Placed>, boxes: Map<Int, WidgetBox>, width: Int, height: Int) =
    items.map { item ->
        val box = boxes.getValue(item.id)
        item.copy(x = box.x.toFloat() / (width - box.width).coerceAtLeast(1), y = box.y.toFloat() / height)
    }

internal fun widgetNeighbor(boxes: Map<Int, WidgetBox>, from: Int, direction: ShelfCommand): Int? {
    val source = boxes[from] ?: return null
    var nearest: Int? = null
    var best = Long.MAX_VALUE
    for ((id, box) in boxes) {
        val dx = (box.x + box.right - source.x - source.right).toLong()
        val dy = (box.y + box.bottom - source.y - source.bottom).toLong()
        val (forward, side) = when (direction) {
            ShelfCommand.RIGHT -> dx to dy
            ShelfCommand.LEFT -> -dx to dy
            ShelfCommand.UP -> -dy to dx
            ShelfCommand.DOWN -> dy to dx
            else -> return null
        }
        if (forward <= 0 || kotlin.math.abs(side) > forward * 2) continue
        val distance = forward * forward + 3 * side * side
        if (distance < best) {
            nearest = id
            best = distance
        }
    }
    return nearest
}
