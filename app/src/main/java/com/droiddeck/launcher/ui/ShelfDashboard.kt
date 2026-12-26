package com.droiddeck.launcher.ui

import android.app.ActivityManager
import android.text.format.Formatter
import android.view.KeyEvent
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.East
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.OpenWith
import androidx.compose.material.icons.outlined.RemoveCircleOutline
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.West
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import com.droiddeck.launcher.HomeApp
import com.droiddeck.launcher.HomeWidgets
import com.droiddeck.launcher.HomeWidgets.BuiltIn
import com.droiddeck.launcher.HomeWidgets.Placed
import com.droiddeck.launcher.R
import com.droiddeck.launcher.stores.StoresState
import kotlin.math.roundToInt

private val BuiltIn.label get() = when (this) {
    BuiltIn.SOUNDTRACK -> R.string.dashboard_music
    BuiltIn.DOWNLOADS -> R.string.stores_tab_downloads
    BuiltIn.SYSTEM -> R.string.dashboard_system
    BuiltIn.CLOCK -> R.string.dashboard_clock
    BuiltIn.LAST_PLAYED -> R.string.dashboard_last_played
    BuiltIn.SEARCH -> R.string.dashboard_search
}

private val BuiltIn.icon get() = when (this) {
    BuiltIn.SOUNDTRACK -> Icons.Outlined.MusicNote
    BuiltIn.DOWNLOADS -> Icons.Outlined.Download
    BuiltIn.SYSTEM -> Icons.Outlined.Speed
    BuiltIn.CLOCK -> Icons.Outlined.Schedule
    BuiltIn.LAST_PLAYED -> Icons.Outlined.History
    BuiltIn.SEARCH -> Icons.Outlined.Search
}

private fun BuiltIn.confirmLabel(played: Boolean, music: Music?, control: MusicControl?) = when (this) {
    BuiltIn.LAST_PLAYED -> if (played) R.string.shelf_launch else R.string.shelf_games
    BuiltIn.SOUNDTRACK -> when {
        music == null || control == null && music.opens -> R.string.shelf_open
        else -> music.label(control ?: MusicControl.TOGGLE)
    }
    BuiltIn.CLOCK -> R.string.shelf_games
    BuiltIn.DOWNLOADS, BuiltIn.SYSTEM, BuiltIn.SEARCH -> R.string.shelf_open
}

/** Cards of plain text and lines. Dimming the others marks the selected one, so they get no outline. */
private val floating = setOf(BuiltIn.CLOCK, BuiltIn.LAST_PLAYED, BuiltIn.SEARCH, BuiltIn.SOUNDTRACK)

internal class DashboardInput {
    var pageLocked by mutableStateOf(false)
    var marked by mutableStateOf(false)
    var handle: ((KeyEvent) -> Boolean)? = null
    var back: (() -> Unit)? = null
}

private enum class AddStep { CHOOSE, ANDROID }

private const val REST_MS = 6_000L

internal fun dashboardScale(widthDp: Float, heightDp: Float): Float =
    minOf(widthDp / 1040f, heightDp / 560f).coerceAtLeast(1f)

@Composable
internal fun ShelfDashboard(
    s: FrontEndState, a: FrontEndActions, modifier: Modifier, onTv: Boolean, landscape: Boolean,
    input: DashboardInput, active: Boolean, lastPlayed: LibraryEntry?, openGame: (LibraryEntry) -> Unit,
    dock: () -> Unit, close: () -> Unit,
) {
    BoxWithConstraints(modifier) {
        val base = LocalDensity.current
        val scale = if (onTv) dashboardScale(maxWidth.value, maxHeight.value) else 1f
        val density = remember(base, scale) { Density(base.density * scale, base.fontScale) }
        CompositionLocalProvider(LocalDensity provides density) {
            val layout = when {
                onTv -> HomeWidgets.Layout.TV
                landscape -> HomeWidgets.Layout.LANDSCAPE
                else -> HomeWidgets.Layout.PORTRAIT
            }
            key(layout) {
                DashboardContent(s, a, scale, layout, input, active, lastPlayed, openGame, dock, close)
            }
        }
    }
}

@Composable
private fun DashboardContent(
    s: FrontEndState, a: FrontEndActions, scale: Float, layout: HomeWidgets.Layout, input: DashboardInput,
    active: Boolean, lastPlayed: LibraryEntry?, openGame: (LibraryEntry) -> Unit, dock: () -> Unit, close: () -> Unit,
) {
    val ctx = LocalContext.current
    remember(ctx) { HomeWidgets.load(ctx) }
    val items = HomeWidgets.visible(layout)
    val available = BuiltIn.entries.filter { card -> items.none { it.id == card.id } }
    val music = rememberMusic(s.soundtracks, s.androidApps, active && items.any { it.id == BuiltIn.SOUNDTRACK.id })
    var adding by remember { mutableStateOf<AddStep?>(null) }
    var selected by remember { mutableStateOf(items.firstOrNull()?.id) }
    var previousSize by remember { mutableStateOf(items.size) }
    val current = if (items.size > previousSize) items.last() else items.firstOrNull { it.id == selected } ?: items.firstOrNull()
    val hasMusic = music != null
    var control by remember(current?.id, active, hasMusic) { mutableStateOf<MusicControl?>(null) }
    SideEffect {
        previousSize = items.size
        selected = current?.id
    }
    fun pick() {
        HomeWidgets.refreshProviders(ctx)
        adding = AddStep.ANDROID
    }
    fun add() {
        if (HomeWidgets.locked) return
        if (available.isEmpty()) pick() else adding = AddStep.CHOOSE
    }
    val scroll = rememberScrollState()
    BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = if (scale > 1f) 32.dp else 16.dp)) {
        val limit = maxWidth.value.toInt().coerceAtLeast(1)
        val hint = SHELF_HINT_HEIGHT
        val availableHeight = (maxHeight - hint).value.toInt().coerceAtLeast(1)
        val snapshot = remember(items, limit, availableHeight) { fitDashboard(items, limit, availableHeight) }
        val height = snapshot.height
        val base = LocalDensity.current
        val density = remember(base, snapshot.scale) { Density(base.density * snapshot.scale, base.fontScale) }
        val display = LocalView.current.display?.displayId
        val editor = remember(ctx, snapshot, density, display, active, HomeWidgets.locked) {
            DashboardEditor(ctx, snapshot, layout) { selected = it }
        }
        val blocked = adding != null || editor.blocked
        val shelfInput = LocalShelfInput.current
        val restless = !active || blocked || editor.editing || shelfInput?.showFocus != true
        LaunchedEffect(shelfInput, shelfInput?.presses, restless) {
            if (restless) return@LaunchedEffect
            kotlinx.coroutines.delay(REST_MS)
            shelfInput?.rest()
        }
        val draft = editor.draft
        val boxes = remember(snapshot, draft) {
            if (draft == null) snapshot.boxes else snapshot.preview(draft.id, draft.box)
        }
        val extent = maxOf(height, boxes.values.maxOfOrNull { it.bottom } ?: 0)
        val window = LocalWindowInfo.current
        LaunchedEffect(editor, window.isWindowFocused) {
            if (!window.isWindowFocused) editor.cancel()
        }
        fun back() {
            if (editor.editing) {
                ShelfSounds.play(ShelfCue.BACK)
                editor.cancel()
            } else close()
        }
        fun options() {
            if (selected == null || HomeWidgets.locked) editor.options = true else editor.menu = selected
        }
        fun appOf(id: Int): HomeApp.LaunchableApp? {
            val info = HomeWidgets.info(ctx, id) ?: return null
            return s.androidApps.find {
                it.packageName == info.provider.packageName && (it.user ?: android.os.Process.myUserHandle()) == info.profile
            }
        }
        fun open(id: Int) {
            when (id) {
                BuiltIn.SOUNDTRACK.id -> when {
                    music == null || music.own -> ShelfState.leave("soundtracks")
                    music.app != null -> a.onAndroidApp(music.app, null)
                    else -> music.toggle()
                }
                BuiltIn.DOWNLOADS.id -> ShelfState.leave("downloads")
                BuiltIn.SYSTEM.id -> ShelfState.leave("storage")
                BuiltIn.CLOCK.id -> close()
                BuiltIn.LAST_PLAYED.id -> lastPlayed?.let(openGame) ?: close()
                BuiltIn.SEARCH.id -> openSearch(ctx)
                else -> {
                    val app = appOf(id)
                    if (app != null) a.onAndroidApp(app, null) else options()
                }
            }
        }
        fun handle(k: KeyEvent): Boolean {
            val action = dashboardCommand(k.keyCode, editor.editing) ?: return editor.editing
            if (blocked || !action.runOn(k.action == KeyEvent.ACTION_DOWN, k.repeatCount)) return true
            if (action == ShelfCommand.BACK) {
                back()
            } else if (editor.editing) {
                editor.command(action, k.repeatCount)
            } else when (action) {
                ShelfCommand.SWITCH -> add()
                ShelfCommand.SETTINGS -> options()
                ShelfCommand.CONFIRM -> if (shelfInput?.woke != true) {
                    val button = control
                    if (button != null) music?.run(button) else selected?.let(::open) ?: add()
                }
                else -> {
                    if (music != null && selected == BuiltIn.SOUNDTRACK.id) {
                        val step = musicStep(control, action)
                        if (!step.leaves) {
                            control = step.control
                            ShelfSounds.play(ShelfCue.MOVE)
                            return true
                        }
                    }
                    val next = selected?.let { widgetNeighbor(boxes, it, action) }
                    if (next != null || action == ShelfCommand.DOWN) {
                        control = null
                        ShelfSounds.play(ShelfCue.MOVE)
                        if (next != null) selected = next else dock()
                    }
                }
            }
            return true
        }
        val marked = active && !editor.editing && shelfFocusVisible()
        SideEffect {
            input.pageLocked = blocked || editor.editing
            input.marked = marked && current != null
            input.handle = ::handle
            input.back = { if (!blocked) back() }
        }
        DisposableEffect(input) {
            onDispose {
                input.pageLocked = false
                input.marked = false
                input.handle = null
                input.back = null
            }
        }
        val reveal = draft?.box ?: current?.id?.let { boxes[it] }
        LaunchedEffect(active, reveal, height, density, editor.dragging) {
            if (!active || reveal == null || editor.dragging) return@LaunchedEffect
            val top = with(density) { reveal.y.dp.roundToPx() }
            val bottom = with(density) { (reveal.bottom - height).dp.roundToPx() }
            when {
                top < scroll.value || reveal.height >= height -> scroll.scrollTo(top)
                bottom > scroll.value -> scroll.scrollTo(bottom)
            }
        }
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().height(hint).horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.End,
            ) {
                if (active && editor.editing) {
                    val resizing = draft != null && draft.tool != Handle.MOVE
                    val title = when {
                        editor.choosing -> R.string.dashboard_select
                        resizing -> R.string.dashboard_resize
                        else -> R.string.apps_move
                    }
                    if (limit > 320 || !resizing) Text(stringResource(title), color = Color.White,
                        fontSize = 13.sp, maxLines = 1, modifier = Modifier.padding(end = 8.dp))
                    if (extent > height) Icon(Icons.Outlined.ArrowDownward, null, tint = Color.White, modifier = Modifier.size(16.dp))
                    if (resizing) ShelfPrompts { ShelfHint("X", R.string.dashboard_anchor, editor::cycle) }
                    ShelfHint("B", R.string.common_cancel, ::back, keepLabel = true)
                    if (!editor.choosing) ShelfHint("A", R.string.home_dock_done, editor::save, keepLabel = true)
                } else if (active) {
                    ShelfPrompts {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            ShelfHint("RB", R.string.shelf_games, close)
                            if (!HomeWidgets.locked) ShelfHint("X", R.string.apps_add_widget, ::add)
                            ShelfHint("Y", R.string.shelf_options, ::options)
                            ShelfHint("B", R.string.shelf_back, close)
                            current?.id?.let { id ->
                                val card = BuiltIn.entries.find { it.id == id }
                                val label = if (card != null) card.confirmLabel(lastPlayed != null, music, control)
                                    else if (remember(id, s.androidApps) { appOf(id) } != null) R.string.shelf_open else null
                                if (label != null) ShelfHint("A", label, { open(id) })
                            }
                        }
                    }
                }
            }
            DashboardSurface(density, scroll, extent > height && !editor.dragging) {
                Box(
                    Modifier.fillMaxWidth().height(extent.dp)
                        .dashboardGestures(editor, active, LocalHapticFeedback.current),
                ) {
                    items.forEach { w ->
                        key(w.id) {
                            val card = BuiltIn.entries.find { it.id == w.id }
                            val info = remember(w.id) { if (card == null) HomeWidgets.info(ctx, w.id) else null }
                            val label = if (card != null) stringResource(card.label) else remember(info) {
                                info?.loadLabel(ctx.packageManager)?.toString().orEmpty()
                            }
                            val bounds = boxes.getValue(w.id)
                            DashboardTile(
                                Modifier.offset(bounds.x.dp, bounds.y.dp).size(bounds.width.dp, bounds.height.dp),
                                active && current?.id == w.id, editor.editing, { selected = w.id; open(w.id) },
                                outlined = card !in floating, dimmed = marked && current?.id != w.id,
                            ) {
                                if (card == null) {
                                    val limits = editor.limits.getValue(w.id)
                                    val contentScale = scale * snapshot.scale * limits.contentScale(bounds)
                                    Box(Modifier.fillMaxSize().widgetScale(contentScale)) {
                                        val openWidget by rememberUpdatedState { selected = w.id; open(w.id) }
                                        val hold = remember(editor, w.id) {
                                            editor.hostedHold(w.id, density.density) { openWidget() }
                                        }
                                        val fixedHeight = limits.fixedProviderHeight
                                        HostedWidget(
                                            if (fixedHeight == null) w else w.copy(heightDp = fixedHeight),
                                            limits.providerWidth(snapshot.boxes.getValue(w.id)),
                                            hold.takeIf { active && !HomeWidgets.locked }, null,
                                        )
                                    }
                                } else when (card) {
                                    BuiltIn.CLOCK -> DashboardClock(items.none { it.id == BuiltIn.LAST_PLAYED.id })
                                    BuiltIn.LAST_PLAYED -> DashboardLastPlayed(lastPlayed, marked && current?.id == w.id)
                                    BuiltIn.SEARCH -> DashboardSearch()
                                    BuiltIn.SOUNDTRACK -> DashboardMusic(music, s, marked && current?.id == w.id, control.takeIf { marked && current?.id == w.id })
                                    else -> BuiltInContent(card, label, s)
                                }
                            }
                            if (editor.menu == w.id) CompositionLocalProvider(LocalDensity provides base) {
                                DashboardMenu(w, label, card, editor, music, ::add)
                            }
                        }
                    }
                    if (editor.editing) {
                        Box(Modifier.matchParentSize().zIndex(3f).dashboardCursor(editor).pointerInput(Unit) {}) {
                            if (draft != null) {
                                EditorOverlay(editor, draft, Modifier.fillMaxSize())
                                val radius = (24f / snapshot.scale).dp
                                for (handle in editor.limits.getValue(draft.id).handles) {
                                    if (handle.horizontal == 0) continue
                                    Box(
                                        Modifier.offset(handle.x(draft.box).dp - radius, handle.y(draft.box).dp - radius)
                                            .size(radius * 2).systemGestureExclusion(),
                                    )
                                }
                            }
                        }
                    }
                    if (items.isEmpty() && !HomeWidgets.locked) {
                        DashboardTile(Modifier.align(Alignment.Center).size(minOf(280, limit).dp, 144.dp), active, false, ::add) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Icon(Icons.Outlined.Add, null, tint = Color.White)
                                Text(stringResource(R.string.dashboard_empty), color = Color.White)
                            }
                        }
                    }
                }
            }
        }
        if (editor.options) DashboardMenu(null, stringResource(R.string.shelf_dashboard), null, editor, null, ::add)
        if (editor.resetting) {
            ShelfMenu(stringResource(layout.resetLabel), listOf(
                ShelfMenuRow(stringResource(R.string.common_cancel)) { editor.resetting = false },
                ShelfMenuRow(stringResource(R.string.dashboard_reset)) {
                    editor.resetting = false
                    HomeWidgets.commitDashboard(ctx, layout, items, items.map { it.copy(x = null, y = null) })
                },
            )) { editor.resetting = false }
        }
    }
    when (adding) {
        AddStep.CHOOSE -> ShelfMenu(
            stringResource(R.string.apps_add_widget),
            listOf(ShelfMenuRow(stringResource(R.string.dashboard_widgets), icon = Icons.Outlined.GridView, onClick = ::pick)) +
                available.map { card ->
                    ShelfMenuRow(stringResource(card.label), icon = card.icon) {
                        HomeWidgets.addBuiltIn(ctx, layout, card)
                        selected = card.id
                        adding = null
                    }
                },
        ) { adding = null }
        AddStep.ANDROID -> Dialog({ adding = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            WidgetPicker(22.dp, dashboard = true) { adding = null }
        }
        null -> Unit
    }
}

@Composable
private fun DashboardSurface(
    density: Density, scroll: ScrollState, scrollable: Boolean, content: @Composable BoxScope.() -> Unit,
) {
    CompositionLocalProvider(LocalDensity provides density) {
        Box(Modifier.fillMaxWidth().verticalScroll(scroll, enabled = scrollable), content = content)
    }
}

// Android RemoteViews use the display density even when Compose scales the TV layout.
private fun Modifier.widgetScale(scale: Float): Modifier = if (scale == 1f) this else layout { measurable, constraints ->
    val width = constraints.maxWidth
    val height = constraints.maxHeight
    val child = measurable.measure(Constraints.fixed((width / scale).roundToInt(), (height / scale).roundToInt()))
    layout(width, height) {
        child.placeWithLayer(0, 0) {
            transformOrigin = TransformOrigin(0f, 0f)
            scaleX = scale
            scaleY = scale
        }
    }
}

/** Darkens what is drawn and leaves the wallpaper around it alone; lower alpha would show the ribbon through covers. */
@Composable
internal fun Modifier.dimContent(dimmed: Boolean): Modifier {
    val shade by androidx.compose.animation.core.animateFloatAsState(
        if (dimmed) 0.55f else 0f, Motion.tw(200), label = "Shelf dim",
    )
    return drawWithContent {
        val light = 1f - shade
        if (light == 1f) return@drawWithContent drawContent()
        drawIntoCanvas { canvas ->
            val dim = Paint().apply { colorFilter = ColorFilter.colorMatrix(ColorMatrix().apply { setToScale(light, light, light, 1f) }) }
            canvas.saveLayer(size.toRect(), dim)
            drawContent()
            canvas.restore()
        }
    }
}

@Composable
private fun DashboardTile(
    modifier: Modifier, selected: Boolean, editing: Boolean, open: () -> Unit,
    outlined: Boolean = true, dimmed: Boolean = false, content: @Composable () -> Unit,
) {
    val shape = RoundedCornerShape(20.dp)
    val highlight = !editing && selected && shelfFocusVisible()
    val lift by androidx.compose.animation.core.animateFloatAsState(
        if (!highlight) 1f else if (outlined) 1.015f else 1.03f, Motion.tw(160), label = "Widget lift",
    )
    Box(
        modifier.zIndex(if (highlight) 1f else 0f)
            .graphicsLayer { scaleX = if (editing) 1f else lift; scaleY = scaleX }
            .shelfHighlight(outlined && !editing && selected, shape, fill = Color.White.copy(alpha = 0.06f))
            .clip(shape)
            .dimContent(dimmed)
            .focusProperties { canFocus = false }
            .clickable(onClick = open),
        contentAlignment = Alignment.Center,
    ) { content() }
}

@Composable
private fun BuiltInContent(card: BuiltIn, label: String, s: FrontEndState) {
    val ctx = LocalContext.current
    val text = TextStyle(shadow = Shadow(Color.Black, blurRadius = 10f))
    Row(Modifier.fillMaxSize().padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(card.icon, null, Modifier.size(20.dp), tint = Color.LightGray)
                Text(label, style = text, fontSize = 14.sp, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            val (title, subtitle) = when (card) {
                BuiltIn.DOWNLOADS -> {
                    val first = StoresState.downloads.firstOrNull { it.isActive }
                    (first?.name ?: stringResource(R.string.dashboard_idle)) to stringResource(R.string.dashboard_active, s.storeDownloadsActive)
                }
                else -> {
                    val memory = remember(ctx) {
                        ActivityManager.MemoryInfo().also { ctx.getSystemService(ActivityManager::class.java)?.getMemoryInfo(it) }
                    }
                    val storage = remember(ctx) { Formatter.formatShortFileSize(ctx, ctx.filesDir.usableSpace) }
                    val ram = Formatter.formatShortFileSize(ctx, memory.availMem)
                    stringResource(R.string.fm_free_space, storage) to stringResource(R.string.dashboard_ram, ram)
                }
            }
            Text(title, style = text, fontWeight = FontWeight.SemiBold, color = Color.White, fontSize = 21.sp, lineHeight = 24.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = text, fontSize = 14.sp, color = Color.LightGray, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

private val HomeWidgets.Layout.resetLabel: Int
    get() = when (this) {
        HomeWidgets.Layout.PORTRAIT -> R.string.dashboard_reset_portrait
        HomeWidgets.Layout.LANDSCAPE -> R.string.dashboard_reset_landscape
        HomeWidgets.Layout.TV -> R.string.dashboard_reset_tv
    }

@Composable
private fun DashboardMenu(w: Placed?, label: String, card: BuiltIn?, editor: DashboardEditor, music: Music?, addWidget: () -> Unit) {
    val ctx = editor.ctx
    val activity = ctx.findActivity()
    val layout = editor.layout
    fun close() {
        editor.menu = null
        editor.options = false
    }
    ShelfMenu(
        label,
        buildList {
            if (HomeWidgets.locked) {
                add(ShelfMenuRow(stringResource(R.string.dashboard_unlock)) { close(); HomeWidgets.lockLayout(ctx, false) })
                return@buildList
            }
            if (w != null) {
                add(ShelfMenuRow(stringResource(R.string.apps_move), icon = Icons.Outlined.OpenWith) { editor.begin(w.id) })
                if (editor.limits.getValue(w.id).anchors.isNotEmpty()) {
                    add(ShelfMenuRow(stringResource(R.string.dashboard_resize)) { editor.begin(w.id, resize = true) })
                }
            }
            if (editor.snapshot.items.isNotEmpty()) {
                add(ShelfMenuRow(stringResource(R.string.dashboard_edit)) { close(); editor.choosing = true })
            }
            if (HomeWidgets.canUndo(layout)) {
                add(ShelfMenuRow(stringResource(R.string.dashboard_undo)) { close(); HomeWidgets.undoDashboard(ctx, layout) })
            }
            if (w == null) add(ShelfMenuRow(stringResource(R.string.apps_add_widget)) { close(); addWidget() })
            add(ShelfMenuRow(stringResource(R.string.dashboard_guides), checked = HomeWidgets.guides) {
                HomeWidgets.showGuides(ctx, !HomeWidgets.guides)
            })
            add(ShelfMenuRow(stringResource(R.string.dashboard_lock)) { close(); HomeWidgets.lockLayout(ctx, true) })
            if (editor.snapshot.items.any { it.x != null }) {
                add(ShelfMenuRow(stringResource(layout.resetLabel), icon = Icons.Outlined.GridView) {
                    close()
                    editor.resetting = true
                })
            }
            if (w == null) return@buildList
            if (card == BuiltIn.SOUNDTRACK && music != null) {
                add(ShelfMenuRow(stringResource(R.string.rail_soundtracks), icon = card.icon) { close(); ShelfState.leave("soundtracks") })
                add(ShelfMenuRow(stringResource(R.string.soundtracks_previous)) { music.previous(); close() })
                add(ShelfMenuRow(stringResource(R.string.soundtracks_next)) { music.next(); close() })
            }
            val bounds = editor.limits.getValue(w.id)
            val box = editor.snapshot.boxes.getValue(w.id)
            if (box.width < bounds.width.last) add(ShelfMenuRow(stringResource(R.string.apps_widget_wider), icon = Icons.Outlined.East) {
                editor.setSize(w.id, box.width + 48, box.height)
            })
            if (box.width > bounds.width.first) add(ShelfMenuRow(stringResource(R.string.apps_widget_narrower), icon = Icons.Outlined.West) {
                editor.setSize(w.id, box.width - 48, box.height)
            })
            if (box.height < bounds.height.last) add(ShelfMenuRow(stringResource(R.string.apps_widget_taller), icon = Icons.Outlined.ArrowDownward) {
                editor.setSize(w.id, box.width, box.height + 40)
            })
            if (box.height > bounds.height.first) add(ShelfMenuRow(stringResource(R.string.apps_widget_shorter), icon = Icons.Outlined.ArrowUpward) {
                editor.setSize(w.id, box.width, box.height - 40)
            })
            if (bounds.anchors.isNotEmpty()) add(ShelfMenuRow(stringResource(R.string.dashboard_reset_size)) {
                editor.resetSize(w.id)
            })
            if (card == null && activity != null && HomeWidgets.canReconfigure(ctx, w.id)) {
                add(ShelfMenuRow(stringResource(R.string.apps_widget_configure), icon = Icons.Outlined.Tune) {
                    close()
                    HomeWidgets.reconfigure(activity, w.id)
                })
            }
            val only = HomeWidgets.onlyHere(layout, w.id)
            val place = if (layout == HomeWidgets.Layout.TV) R.string.dashboard_only_tv else R.string.dashboard_only_phone
            add(ShelfMenuRow(stringResource(place), checked = only) { HomeWidgets.showOnlyHere(ctx, layout, w.id, !only) })
            add(ShelfMenuRow(stringResource(R.string.apps_widget_remove), icon = Icons.Outlined.RemoveCircleOutline) {
                HomeWidgets.remove(ctx, w.id)
                close()
            })
        },
        onDismiss = ::close,
    )
}
