package com.droiddeck.launcher.ui

import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.graphics.Rect
import android.os.Build
import android.view.KeyEvent
import android.view.PointerIcon as Cursor
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import com.droiddeck.launcher.HomeWidgets
import com.droiddeck.launcher.HomeWidgets.BuiltIn
import kotlin.math.roundToInt

internal fun widgetLimits(ctx: Context, id: Int, box: WidgetBox, width: Int): WidgetLimits {
    if (id == BuiltIn.SEARCH.id) return WidgetLimits(minOf(width, 180)..width, 64..120)
    if (id < 0) return WidgetLimits(minOf(width, 180)..width, 120..480)
    return hostedWidgetLimits(ctx, HomeWidgets.info(ctx, id), box, width)
}

internal fun hostedWidgetLimits(ctx: Context, info: AppWidgetProviderInfo?, box: WidgetBox, width: Int): WidgetLimits {
    val density = ctx.resources.displayMetrics.density
    val fixedProviderHeight = if (info != null && info.resizeMode == AppWidgetProviderInfo.RESIZE_HORIZONTAL) {
        HomeWidgets.defaultSize(ctx, info).second
    } else null
    val padding = info?.provider?.takeIf { fixedProviderHeight != null }?.let {
        AppWidgetHostView.getDefaultPaddingForWidget(ctx, it, null)
    } ?: Rect()
    fun range(axis: Int, current: Int, min: Int, small: Int, large: Int, floor: Int, ceiling: Int): IntRange {
        val resizeFrame = axis == AppWidgetProviderInfo.RESIZE_VERTICAL && fixedProviderHeight != null
        if (info == null || (!resizeFrame && info.resizeMode and axis == 0)) return current..current
        val smallest = if (small > 0 && (min <= 0 || small < min)) small else min
        val low = (smallest / density).roundToInt().coerceIn(minOf(floor, ceiling), ceiling)
        val high = if (large > 0 && large >= min) (large / density).roundToInt() else ceiling
        return low..high.coerceIn(low, ceiling)
    }
    val maxW = if (Build.VERSION.SDK_INT >= 31) info?.maxResizeWidth ?: 0 else 0
    val maxH = if (Build.VERSION.SDK_INT >= 31) info?.maxResizeHeight ?: 0 else 0
    return WidgetLimits(
        range(AppWidgetProviderInfo.RESIZE_HORIZONTAL, box.width, info?.minWidth ?: 0, info?.minResizeWidth ?: 0,
            maxW, HomeWidgets.MIN_WIDTH_DP, width),
        range(AppWidgetProviderInfo.RESIZE_VERTICAL, box.height, info?.minHeight ?: 0, info?.minResizeHeight ?: 0,
            maxH, HomeWidgets.MIN_HEIGHT_DP, 480),
        fixedProviderHeight = fixedProviderHeight,
        preferredWidth = (((info?.minWidth ?: 0) + padding.left + padding.right) / density).roundToInt(),
        verticalPadding = ((padding.top + padding.bottom) / density).roundToInt(),
    )
}

internal data class WidgetDraft(val id: Int, val change: Adjustment, val tool: Handle) {
    val box get() = change.box
}

internal class DashboardEditor(
    val ctx: Context, val snapshot: DashboardSnapshot, val layout: HomeWidgets.Layout, val select: (Int) -> Unit,
) {
    val limits = snapshot.boxes.mapValues { (id, box) -> widgetLimits(ctx, id, box, snapshot.width) }
    var draft by mutableStateOf<WidgetDraft?>(null)
    var choosing by mutableStateOf(false)
    var options by mutableStateOf(false)
    var menu by mutableStateOf<Int?>(null)
    var resetting by mutableStateOf(false)
    var dragging by mutableStateOf(false)
    var hover by mutableStateOf<Handle?>(null)
    val editing get() = draft != null || choosing
    val blocked get() = options || menu != null || resetting
    val cursor get() = if (dragging) draft?.tool else hover

    fun begin(id: Int, resize: Boolean = false) {
        if (HomeWidgets.locked) return
        menu = null
        choosing = false
        select(id)
        val tool = if (resize) limits.getValue(id).anchors.firstOrNull() else null
        draft = WidgetDraft(id, Adjustment(snapshot.boxes.getValue(id)), tool ?: Handle.MOVE)
    }

    fun cancel() {
        draft = null
        choosing = false
        dragging = false
        hover = null
    }

    fun save() {
        if (dragging) return
        val d = draft
        cancel()
        if (d != null) HomeWidgets.commitDashboard(ctx, layout, snapshot.items, snapshot.result(d.id, d.box))
    }

    fun setSize(id: Int, width: Int, height: Int) {
        val original = snapshot.boxes.getValue(id)
        val bounds = limits.getValue(id)
        val box = original.copy(width = width.coerceIn(bounds.width), height = height.coerceIn(bounds.height))
            .within(snapshot.width, maxOf(snapshot.extent, height))
        menu = null
        HomeWidgets.commitDashboard(ctx, layout, snapshot.items, snapshot.result(id, box))
    }

    fun resetSize(id: Int) {
        val card = BuiltIn.entries.find { it.id == id }
        if (card != null) setSize(id, card.width, card.placed().heightDp)
        else HomeWidgets.info(ctx, id)?.let {
            val size = HomeWidgets.defaultSize(ctx, it)
            setSize(id, size.first, size.second)
        }
    }

    fun cycle() {
        val d = draft ?: return
        val anchors = limits.getValue(d.id).anchors
        if (!dragging && anchors.isNotEmpty()) {
            draft = d.copy(tool = anchors[(anchors.indexOf(d.tool) + 1) % anchors.size])
            hover = null
        }
    }

    fun command(action: ShelfCommand, repeat: Int) {
        if (action == ShelfCommand.BACK) return cancel()
        if (dragging) return
        val d = draft ?: return
        if (action == ShelfCommand.CONFIRM) return save()
        if (action == ShelfCommand.SWITCH && d.tool != Handle.MOVE) return cycle()
        val step = if (repeat > 5) 20 else 6
        val dx = when (action) { ShelfCommand.LEFT -> -step; ShelfCommand.RIGHT -> step; else -> 0 }
        val dy = when (action) { ShelfCommand.UP -> -step; ShelfCommand.DOWN -> step; else -> 0 }
        hover = null
        draft = d.copy(change = adjustWidget(d.box, d.tool, limits.getValue(d.id), snapshot.width, snapshot.extent, dx, dy))
    }

    fun hostedHold(id: Int, density: Float, open: () -> Unit) = object : HomeWidgets.DashboardHold {
        override fun tap() = open()
        private val origin = WidgetDraft(id, Adjustment(snapshot.boxes.getValue(id)), Handle.MOVE)

        override fun start() {
            if (blocked || editing || HomeWidgets.locked) return
            begin(id)
            dragging = true
        }

        override fun move(dx: Float, dy: Float) {
            if (dragging && draft?.id == id) {
                drag(origin, dragDelta(0f, dx, density), dragDelta(0f, dy, density), HomeWidgets.guides)
            }
        }

        override fun release(moved: Boolean) {
            if (!dragging || draft?.id != id) return
            dragging = false
            if (moved) draft = draft?.let { it.copy(change = Adjustment(it.box)) }
            else {
                this@DashboardEditor.cancel()
                menu = id
            }
        }

        override fun cancel() {
            if (dragging && draft?.id == id) this@DashboardEditor.cancel()
        }
    }

    fun widget(x: Float, y: Float): Int? {
        val d = draft
        val boxes = if (d == null) snapshot.boxes else snapshot.preview(d.id, d.box)
        return boxes.entries.firstOrNull { it.value.contains(x, y) }?.key
    }

    fun hit(x: Float, y: Float, mouse: Boolean) = draft?.let { limits.getValue(it.id).hit(it.box, x, y, mouse, snapshot.scale) }

    fun drag(origin: WidgetDraft, dx: Int, dy: Int, snap: Boolean) {
        val neighbors = if (snap) snapshot.boxes.filterKeys { it != origin.id }.values else null
        draft = origin.copy(change = adjustWidget(
            origin.box, origin.tool, limits.getValue(origin.id), snapshot.width, snapshot.extent,
            dx, dy, neighbors, draft?.change,
        ))
    }
}

internal fun dashboardCommand(key: Int, editing: Boolean): ShelfCommand? = when (key) {
    KeyEvent.KEYCODE_BUTTON_A -> ShelfCommand.CONFIRM
    KeyEvent.KEYCODE_BUTTON_Y, KeyEvent.KEYCODE_MENU -> ShelfCommand.SETTINGS
    KeyEvent.KEYCODE_ESCAPE -> ShelfCommand.BACK.takeIf { editing }
    else -> shelfCommand(key, false)
}

@Composable
internal fun Modifier.dashboardCursor(editor: DashboardEditor): Modifier {
    if (!editor.editing) return this
    val type = when (editor.cursor) {
        Handle.LEFT, Handle.RIGHT -> Cursor.TYPE_HORIZONTAL_DOUBLE_ARROW
        Handle.TOP, Handle.BOTTOM -> Cursor.TYPE_VERTICAL_DOUBLE_ARROW
        Handle.NW, Handle.SE -> Cursor.TYPE_TOP_LEFT_DIAGONAL_DOUBLE_ARROW
        Handle.NE, Handle.SW -> Cursor.TYPE_TOP_RIGHT_DIAGONAL_DOUBLE_ARROW
        Handle.MOVE -> Cursor.TYPE_ALL_SCROLL
        null -> Cursor.TYPE_ARROW
    }
    val icon = remember(editor, type) { PointerIcon(Cursor.getSystemIcon(editor.ctx, type)) }
    return pointerHoverIcon(icon, overrideDescendants = true).pointerInput(editor) {
        while (true) {
            val event = awaitPointerEventScope { awaitPointerEvent(PointerEventPass.Initial) }
            val p = event.changes.firstOrNull() ?: continue
            if (p.type == PointerType.Mouse && !editor.dragging) {
                editor.hover = if (event.type == PointerEventType.Exit) null
                    else editor.hit(p.position.x / density, p.position.y / density, true)
            }
        }
    }
}

internal fun Modifier.dashboardGestures(editor: DashboardEditor, active: Boolean, haptics: HapticFeedback) =
    pointerInput(editor, active) {
        if (!active) return@pointerInput
        awaitEachGesture {
            val pass = PointerEventPass.Initial
            var event = awaitPointerEvent(pass)
            while (event.changes.none { it.pressed && !it.previousPressed }) event = awaitPointerEvent(pass)
            val down = event.changes.first { it.pressed }
            val start = down.position
            val mouse = down.type == PointerType.Mouse
            val x = start.x / density
            val y = start.y / density
            val id = editor.widget(x, y)
            if (editor.blocked) return@awaitEachGesture
            if (mouse && event.buttons.isSecondaryPressed) {
                down.consume()
                if (!editor.editing) {
                    if (id == null || HomeWidgets.locked) editor.options = true
                    else { editor.select(id); editor.menu = id }
                }
                return@awaitEachGesture
            }
            if (mouse && !event.buttons.isPrimaryPressed) return@awaitEachGesture
            if (!mouse) editor.hover = null
            val hold = !editor.editing
            if (hold) {
                if (mouse || id != null && (id >= 0 || HomeWidgets.locked)) return@awaitEachGesture
                val cancelled = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                    while (true) {
                        val p = awaitPointerEvent(pass).changes.singleOrNull()
                        if (p == null || p.id != down.id || !p.pressed || p.isConsumed ||
                            (p.position - start).getDistance() > viewConfiguration.touchSlop) break
                    }
                    true
                }
                if (cancelled == true) return@awaitEachGesture
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                if (id == null) {
                    editor.options = true
                    return@awaitEachGesture
                }
                editor.begin(id)
            } else down.consume()
            val tool = if (hold) Handle.MOVE else editor.hit(x, y, mouse)
            val original = editor.draft
            val origin = if (tool != null) original?.copy(tool = tool, change = Adjustment(original.box)) else null
            var moved = false
            var released = false
            editor.dragging = true
            if (origin != null) editor.draft = origin
            try {
                while (editor.dragging) {
                    val next = awaitPointerEvent(pass)
                    val p = next.changes.singleOrNull()
                    if (p != null && !p.pressed && p.isConsumed) break
                    next.changes.forEach { it.consume() }
                    if (p == null || p.id != down.id || next.buttons.isSecondaryPressed) break
                    if (next.type == PointerEventType.Scroll) continue
                    if (mouse && p.pressed && !next.buttons.isPrimaryPressed) break
                    val distance = (p.position - start).getDistance()
                    if (distance > (if (mouse) 0f else viewConfiguration.touchSlop)) moved = true
                    if (moved && origin != null) {
                        editor.drag(origin, dragDelta(start.x, p.position.x, density), dragDelta(start.y, p.position.y, density),
                            HomeWidgets.guides && !next.keyboardModifiers.isShiftPressed)
                    }
                    if (!p.pressed) {
                        released = true
                        editor.dragging = false
                        editor.draft = editor.draft?.let { it.copy(change = Adjustment(it.box)) }
                        when {
                            hold && !moved -> { editor.cancel(); editor.menu = id }
                            editor.choosing && !moved && id != null -> editor.begin(id)
                            origin == null && !moved && id == null -> editor.save()
                        }
                        break
                    }
                }
            } finally {
                if (!released) editor.cancel()
            }
        }
    }

@Composable
internal fun EditorOverlay(editor: DashboardEditor, draft: WidgetDraft, modifier: Modifier) {
    val handles = editor.limits.getValue(draft.id).handles
    val active = editor.cursor ?: draft.tool
    Canvas(modifier) {
        val box = draft.box
        val ink = Color.White
        val accent = Color(0xFF91E2FF)
        val start = Offset(box.x * density, box.y * density)
        val bounds = Size(box.width * density, box.height * density)
        draft.change.x?.let {
            val x = it.line * density
            drawLine(accent, Offset(x, 0f), Offset(x, size.height), density)
        }
        draft.change.y?.let {
            val y = it.line * density
            drawLine(accent, Offset(0f, y), Offset(size.width, y), density)
        }
        drawRect(Color.Black.copy(alpha = 0.55f), start, bounds, style = Stroke(3 * density))
        drawRect(ink, start, bounds, style = Stroke(1.5f * density))
        if (active.horizontal != 0) {
            val x = active.x(box) * density
            drawLine(accent, Offset(x, start.y), Offset(x, start.y + bounds.height), 3 * density)
        }
        if (active.vertical != 0) {
            val y = active.y(box) * density
            drawLine(accent, Offset(start.x, y), Offset(start.x + bounds.width, y), 3 * density)
        }
        for (handle in handles) {
            val center = Offset(handle.x(box) * density, handle.y(box) * density)
            drawCircle(Color.Black.copy(alpha = 0.65f), 6 * density, center)
            drawCircle(if (active == handle) accent else ink, 4.5f * density, center)
        }
    }
}
