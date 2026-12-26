package com.droiddeck.launcher.ui

import android.view.KeyEvent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType

internal const val SHELF_ROWS = 3

internal enum class ShelfPage {
    DASHBOARD, GAMES, WATCH;

    /** All three pages go round; without the Watch page's app the other two stop at the ends. */
    fun turn(by: Int, count: Int): ShelfPage =
        entries[if (count == entries.size) (ordinal + by).mod(count) else (ordinal + by).coerceIn(0, count - 1)]
}

/** The first one installed is the Watch page. SmartTube, F-Droid's build, keeps playing in the background; YouTube's TV app cannot. */
private val WATCH_PACKAGES = listOf("app.smarttube.fdroid", "com.google.android.youtube.tv", "com.google.android.videos")

internal fun watchPackage(installed: Collection<String>): String? = WATCH_PACKAGES.firstOrNull { it in installed }

/** Turning to Watch opens its app. A page restored there does not, or DroidDeck would open the app by itself. */
internal fun opensWatch(previous: ShelfPage?, settled: ShelfPage): Boolean =
    previous != null && previous != ShelfPage.WATCH && settled == ShelfPage.WATCH

internal data class ShelfSelection(val key: String?, val pending: String? = null) {
    fun resolve(previous: List<String>, keys: List<String>): ShelfSelection {
        if (keys.isEmpty()) return ShelfSelection(null, pending ?: key)
        if (pending != null && pending in keys) return ShelfSelection(pending)
        if (key in keys) return this
        val old = previous.indexOf(key)
        if (old >= 0) {
            val remaining = keys.toHashSet()
            for (distance in 1..previous.size) {
                val after = previous.getOrNull(old + distance)
                if (after in remaining) return copy(key = after)
                val before = previous.getOrNull(old - distance)
                if (before in remaining) return copy(key = before)
            }
        }
        return copy(key = keys[old.coerceIn(keys.indices)])
    }
}

internal enum class ShelfCommand { UP, DOWN, LEFT, RIGHT, SWITCH, SHORTCUTS, SETTINGS, BACK, CONFIRM }

internal fun shelfCommand(code: Int, dock: Boolean): ShelfCommand? = when (code) {
    KeyEvent.KEYCODE_DPAD_UP -> ShelfCommand.UP
    KeyEvent.KEYCODE_DPAD_DOWN -> ShelfCommand.DOWN
    KeyEvent.KEYCODE_DPAD_LEFT -> ShelfCommand.LEFT
    KeyEvent.KEYCODE_DPAD_RIGHT -> ShelfCommand.RIGHT
    KeyEvent.KEYCODE_BUTTON_X -> if (dock) ShelfCommand.SHORTCUTS else ShelfCommand.SWITCH
    KeyEvent.KEYCODE_BUTTON_START -> ShelfCommand.SETTINGS
    KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK -> ShelfCommand.BACK
    KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> ShelfCommand.CONFIRM
    else -> null
}

internal val ShelfCommand.isDirection: Boolean
    get() = this == ShelfCommand.UP || this == ShelfCommand.DOWN || this == ShelfCommand.LEFT || this == ShelfCommand.RIGHT

internal fun ShelfCommand.runOn(down: Boolean, repeats: Int): Boolean =
    down && (repeats == 0 || isDirection)

internal class ShelfInput(showFocus: Boolean) {
    var showFocus by mutableStateOf(showFocus)
        private set
    var presses by mutableStateOf(0)
        private set
    private var resting = false

    /** Whether the key being handled found the Dashboard at rest, with nothing marked as selected. */
    var woke = false
        private set

    fun pointer(event: PointerEventType, type: PointerType) {
        if (event == PointerEventType.Press || type == PointerType.Mouse &&
            (event == PointerEventType.Move || event == PointerEventType.Scroll)
        ) {
            showFocus = false
            resting = false
        }
    }

    fun navigate() {
        showFocus = true
        resting = false
        presses++
    }

    fun rest() {
        if (!showFocus) return
        showFocus = false
        resting = true
    }

    private var movingFocus = false

    fun focusArrived(): ShelfCue? {
        if (!movingFocus || !showFocus) return null
        movingFocus = false
        return ShelfCue.MOVE
    }

    fun key(code: Int, down: Boolean = true, repeats: Int = 0): ShelfCue? {
        val action = shelfCommand(code, dock = false)
        movingFocus = down && action?.isDirection == true
        if (down) woke = resting
        if (!down || code == KeyEvent.KEYCODE_BACK) return null
        if (action != null || code == KeyEvent.KEYCODE_BUTTON_A ||
            code == KeyEvent.KEYCODE_BUTTON_Y || code == KeyEvent.KEYCODE_BUTTON_L1 ||
            code == KeyEvent.KEYCODE_BUTTON_R1 || code == KeyEvent.KEYCODE_MENU || code == KeyEvent.KEYCODE_TAB
        ) navigate()
        return ShelfCue.CONFIRM.takeIf { code == KeyEvent.KEYCODE_BUTTON_A && repeats == 0 && !woke }
    }
}

internal data class ShelfPosition(val index: Int, val grid: Boolean, val dock: String? = null) {
    fun move(command: ShelfCommand, count: Int, slots: List<String>): ShelfPosition {
        val library = DockPrefs.LIBRARY
        val focus = copy(grid = false, dock = null)
        if (command == ShelfCommand.BACK) return when {
            count == 0 -> copy(dock = library)
            dock != null || grid -> focus
            else -> copy(dock = library)
        }
        if (command == ShelfCommand.SWITCH) return copy(grid = !grid, dock = null)
        val dx = when (command) {
            ShelfCommand.LEFT -> -1
            ShelfCommand.RIGHT -> 1
            else -> 0
        }
        val dy = when (command) {
            ShelfCommand.UP -> -1
            ShelfCommand.DOWN -> 1
            else -> 0
        }
        if (dock != null) {
            if (dy < 0 && dock == library && count > 0) return focus
            return copy(dock = slots.getOrNull(slots.indexOf(dock) + dx) ?: dock)
        }
        if (grid) {
            val next = index + dx * SHELF_ROWS + dy
            return if (index % SHELF_ROWS + dy in 0 until SHELF_ROWS && next in 0 until count) copy(index = next) else this
        }
        if (dx != 0 || (dy > 0 && index == count - 1)) {
            return copy(dock = slots.getOrNull(slots.indexOf(library) + dx.coerceAtLeast(0)) ?: library)
        }
        return if (index + dy in 0 until count) copy(index = index + dy) else this
    }
}
