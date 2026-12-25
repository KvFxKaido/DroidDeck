package com.droiddeck.launcher.ui

import android.app.ActivityManager
import android.text.format.Formatter
import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.OpenWith
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.East
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.RemoveCircleOutline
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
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
import coil.compose.AsyncImage
import com.droiddeck.launcher.HomeWidgets
import com.droiddeck.launcher.HomeWidgets.BuiltIn
import com.droiddeck.launcher.HomeWidgets.Placed
import com.droiddeck.launcher.R
import com.droiddeck.launcher.playback.SoundtrackController
import com.droiddeck.launcher.stores.StoresState
import kotlin.math.roundToInt

private val BuiltIn.label get() = when (this) {
    BuiltIn.SOUNDTRACK -> R.string.rail_soundtracks
    BuiltIn.DOWNLOADS -> R.string.stores_tab_downloads
    BuiltIn.SYSTEM -> R.string.dashboard_system
}

private val BuiltIn.icon get() = when (this) {
    BuiltIn.SOUNDTRACK -> Icons.Outlined.MusicNote
    BuiltIn.DOWNLOADS -> Icons.Outlined.Download
    BuiltIn.SYSTEM -> Icons.Outlined.Speed
}

internal class DashboardInput {
    var pageLocked by mutableStateOf(false)
    var handle: ((KeyEvent) -> Boolean)? = null
    var back: (() -> Unit)? = null
}

private data class WidgetMove(val id: Int, val box: WidgetBox)

private enum class AddStep { CHOOSE, ANDROID }

internal fun dashboardScale(widthDp: Float, heightDp: Float): Float =
    minOf(widthDp / 1040f, heightDp / 560f).coerceAtLeast(1f)

@Composable
internal fun ShelfDashboard(
    s: FrontEndState, a: FrontEndActions, modifier: Modifier, onTv: Boolean, landscape: Boolean,
    input: DashboardInput, active: Boolean, dock: () -> Unit, close: () -> Unit,
) {
    BoxWithConstraints(modifier) {
        val base = LocalDensity.current
        val scale = if (onTv) dashboardScale(maxWidth.value, maxHeight.value) else 1f
        val density = remember(base, scale) { Density(base.density * scale, base.fontScale) }
        CompositionLocalProvider(LocalDensity provides density) {
            key(landscape) {
                DashboardContent(s, a, scale, landscape, input, active, dock, close)
            }
        }
    }
}

@Composable
private fun DashboardContent(
    s: FrontEndState, a: FrontEndActions, scale: Float, landscape: Boolean, input: DashboardInput,
    active: Boolean, dock: () -> Unit, close: () -> Unit,
) {
    val ctx = LocalContext.current
    remember(ctx) { HomeWidgets.load(ctx) }
    val items = HomeWidgets.dashboard(landscape)
    val available = BuiltIn.entries.filter { card -> items.none { it.id == card.id } }
    var adding by remember { mutableStateOf<AddStep?>(null) }
    var editing by remember { mutableStateOf<Int?>(null) }
    var selected by remember { mutableStateOf(items.firstOrNull()?.id) }
    val blocked = adding != null || editing != null
    var previousSize by remember { mutableStateOf(items.size) }
    val current = if (items.size > previousSize) items.last() else items.firstOrNull { it.id == selected } ?: items.firstOrNull()
    SideEffect {
        previousSize = items.size
        selected = current?.id
    }
    fun pick() {
        HomeWidgets.refreshProviders(ctx)
        adding = AddStep.ANDROID
    }
    fun add() {
        if (available.isEmpty()) pick() else adding = AddStep.CHOOSE
    }
    val scroll = rememberScrollState()
    BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = if (scale > 1f) 32.dp else 16.dp)) {
        val limit = maxWidth.value.toInt().coerceAtLeast(1)
        val hint = SHELF_HINT_HEIGHT
        val height = (maxHeight - hint).value.toInt().coerceAtLeast(1)
        val boxes = remember(items, limit, height) { dashboardLayout(items, limit, height) }
        val extent = maxOf(height, boxes.values.maxOfOrNull { it.bottom } ?: 0)
        var moving by remember(items, limit, height, active) { mutableStateOf<WidgetMove?>(null) }
        fun finish(move: WidgetMove) {
            val placed = dashboardLayout(items, limit, height, move.id, move.box)
            HomeWidgets.positionDashboard(ctx, positionedWidgets(items, placed, limit, height), landscape)
            moving = null
        }
        fun back() {
            if (moving != null) moving = null else close()
        }
        fun open(id: Int) {
            when (id) {
                BuiltIn.SOUNDTRACK.id -> if (SoundtrackController.currentId != null) SoundtrackController.toggleCurrent()
                    else ShelfState.leave("soundtracks")
                BuiltIn.DOWNLOADS.id -> ShelfState.leave("downloads")
                BuiltIn.SYSTEM.id -> ShelfState.leave("storage")
                else -> {
                    val info = HomeWidgets.info(ctx, id)
                    val app = s.androidApps.find {
                        it.packageName == info?.provider?.packageName && (it.user ?: android.os.Process.myUserHandle()) == info?.profile
                    }
                    if (app != null) a.onAndroidApp(app, null) else editing = id
                }
            }
        }
        fun handle(k: KeyEvent): Boolean {
            val action = when (k.keyCode) {
                KeyEvent.KEYCODE_BUTTON_A -> ShelfCommand.CONFIRM
                KeyEvent.KEYCODE_BUTTON_Y, KeyEvent.KEYCODE_MENU -> ShelfCommand.SETTINGS
                else -> shelfCommand(k.keyCode, false) ?: return false
            }
            if (adding != null || editing != null || !action.runOn(k.action == KeyEvent.ACTION_DOWN, k.repeatCount)) return true
            val move = moving
            if (action == ShelfCommand.BACK) back()
            else if (move != null) {
                val delta = if (k.repeatCount > 5) 20 else 6
                val b = move.box
                val next = when (action) {
                    ShelfCommand.UP -> b.copy(y = b.y - delta)
                    ShelfCommand.DOWN -> b.copy(y = b.y + delta)
                    ShelfCommand.LEFT -> b.copy(x = b.x - delta)
                    ShelfCommand.RIGHT -> b.copy(x = b.x + delta)
                    ShelfCommand.CONFIRM -> {
                        finish(move)
                        null
                    }
                    else -> null
                }
                if (next != null) moving = move.copy(box = next.within(limit, extent))
            } else when (action) {
                ShelfCommand.SWITCH -> add()
                ShelfCommand.SETTINGS -> editing = selected
                ShelfCommand.CONFIRM -> selected?.let(::open) ?: add()
                else -> {
                    val next = selected?.let { widgetNeighbor(boxes, it, action) }
                    if (next != null) selected = next else if (action == ShelfCommand.DOWN) dock()
                }
            }
            return true
        }
        SideEffect {
            input.pageLocked = blocked || moving != null
            input.handle = ::handle
            input.back = { if (!blocked) back() }
        }
        DisposableEffect(input) {
            onDispose {
                input.pageLocked = false
                input.handle = null
                input.back = null
            }
        }
        val revealDensity = LocalDensity.current
        val reveal = moving?.box ?: current?.id?.let { boxes[it] }
        LaunchedEffect(active, reveal, height, revealDensity) {
            if (!active || reveal == null) return@LaunchedEffect
            val top = with(revealDensity) { reveal.y.dp.roundToPx() }
            val bottom = with(revealDensity) { (reveal.bottom - height).dp.roundToPx() }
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
                val move = moving
                if (active && move != null) {
                    Text(stringResource(R.string.dashboard_move), color = Color.White, fontSize = 13.sp, modifier = Modifier.padding(end = 10.dp))
                    ShelfHint("B", R.string.common_cancel, ::back)
                    ShelfHint("A", R.string.home_dock_done) { finish(move) }
                } else if (active) {
                    ShelfHint("RB", R.string.shelf_games, close)
                    ShelfHint("X", R.string.apps_add_widget, ::add)
                    if (current != null) ShelfHint("Y", R.string.shelf_options) { editing = current.id }
                    ShelfHint("B", R.string.shelf_back, close)
                }
            }
            Box(Modifier.fillMaxWidth().verticalScroll(scroll)) {
                Box(
                    Modifier.fillMaxWidth().height(extent.dp)
                        .pointerInput(boxes, active) {
                            if (!active) return@pointerInput
                            awaitEachGesture {
                                val down = awaitFirstDown(false, PointerEventPass.Initial)
                                val start = down.position
                                val held = moving
                                val id = held?.id ?: boxes.entries.firstOrNull { (_, b) ->
                                    start.x / density in b.x.toFloat()..b.right.toFloat() &&
                                        start.y / density in b.y.toFloat()..b.bottom.toFloat()
                                }?.key ?: return@awaitEachGesture
                                if (held == null) {
                                    val cancelled = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                                        while (true) {
                                            val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id }
                                            if (change == null || !change.pressed || change.isConsumed ||
                                                (change.position - start).getDistance() > viewConfiguration.touchSlop) break
                                        }
                                        true
                                    }
                                    if (cancelled == true) return@awaitEachGesture
                                } else down.consume()
                                selected = id
                                val origin = held?.box ?: boxes.getValue(id)
                                moving = WidgetMove(id, origin)
                                var dragged = false
                                while (true) {
                                    val event = awaitPointerEvent(PointerEventPass.Initial)
                                    val change = event.changes.firstOrNull { it.id == down.id }
                                    if (change == null || event.changes.size != 1) {
                                        moving = null
                                        break
                                    }
                                    change.consume()
                                    val delta = change.position - start
                                    if (delta.getDistance() > viewConfiguration.touchSlop) dragged = true
                                    val next = origin.copy(
                                        x = origin.x + (delta.x / density).roundToInt(),
                                        y = origin.y + (delta.y / density).roundToInt(),
                                    ).within(limit, extent)
                                    moving = WidgetMove(id, next)
                                    if (!change.pressed) {
                                        if (dragged || held != null) finish(WidgetMove(id, next))
                                        else {
                                            moving = null
                                            editing = id
                                        }
                                        break
                                    }
                                }
                            }
                        },
                ) {
                    items.forEach { w ->
                        key(w.id) {
                            val card = BuiltIn.entries.find { it.id == w.id }
                            val info = remember(w.id) { if (card == null) HomeWidgets.info(ctx, w.id) else null }
                            val label = if (card != null) stringResource(card.label) else remember(info) {
                                info?.loadLabel(ctx.packageManager)?.toString().orEmpty()
                            }
                            val drag = moving?.takeIf { it.id == w.id }
                            val bounds = drag?.box ?: boxes.getValue(w.id)
                            val width = bounds.width
                            DashboardTile(
                                Modifier.offset(bounds.x.dp, bounds.y.dp).size(width.dp, w.heightDp.dp),
                                active && current?.id == w.id, drag != null, { selected = w.id; open(w.id) },
                            ) {
                                if (card == null) {
                                    Box(Modifier.fillMaxSize().widgetScale(scale)) { HostedWidget(w, width) {} }
                                } else BuiltInContent(card, label, s, width)
                            }
                            if (editing == w.id) DashboardMenu(w, label, limit, card, landscape, {
                                editing = null
                                moving = WidgetMove(w.id, bounds)
                            }) { editing = null }
                        }
                    }
                    if (items.isEmpty()) {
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
    }
    when (adding) {
        AddStep.CHOOSE -> ShelfMenu(
            stringResource(R.string.apps_add_widget),
            listOf(ShelfMenuRow(stringResource(R.string.dashboard_widgets), icon = Icons.Outlined.GridView, onClick = ::pick)) +
                available.map { card ->
                    ShelfMenuRow(stringResource(card.label), icon = card.icon) {
                        HomeWidgets.addBuiltIn(ctx, card)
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

@Composable
private fun DashboardTile(
    modifier: Modifier, selected: Boolean, moving: Boolean, open: () -> Unit,
    content: @Composable () -> Unit,
) {
    val shape = RoundedCornerShape(20.dp)
    val highlight = moving || (selected && shelfFocusVisible())
    val lift by androidx.compose.animation.core.animateFloatAsState(
        if (moving) 1.04f else if (highlight) 1.015f else 1f, Motion.tw(160), label = "Widget lift",
    )
    Box(
        modifier.zIndex(if (moving) 2f else if (highlight) 1f else 0f)
            .graphicsLayer { scaleX = lift; scaleY = lift }
            .then(if (highlight) Modifier.border(2.dp, SHELF_RING, shape).background(Color.White.copy(alpha = 0.06f), shape) else Modifier)
            .clip(shape)
            .focusProperties { canFocus = false }
            .clickable(onClick = open),
        contentAlignment = Alignment.Center,
    ) { content() }
}

@Composable
private fun BuiltInContent(card: BuiltIn, label: String, s: FrontEndState, width: Int) {
    val ctx = LocalContext.current
    val album = if (card == BuiltIn.SOUNDTRACK) {
        if (SoundtrackController.currentId == null) s.soundtracks.singleOrNull()
        else s.soundtracks.firstOrNull { SoundtrackController.belongs(it.gameFiles) }
    } else null
    val text = TextStyle(shadow = Shadow(Color.Black, blurRadius = 10f))
    Row(Modifier.fillMaxSize().padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        album?.art?.takeIf { width >= 260 }?.let {
            AsyncImage(it, null, Modifier.size(86.dp).clip(RoundedCornerShape(16.dp)), contentScale = ContentScale.Crop)
        }
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(card.icon, null, Modifier.size(20.dp), tint = Color.LightGray)
                Text(label, style = text, fontSize = 14.sp, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            val (title, subtitle) = when (card) {
                BuiltIn.SOUNDTRACK -> {
                    val active = SoundtrackController.currentId != null
                    val name = SoundtrackController.title.takeIf { active && it.isNotBlank() }
                        ?: album?.name ?: s.soundtracks.singleOrNull()?.name ?: stringResource(R.string.dashboard_albums, s.soundtracks.size)
                    name to stringResource(when {
                        !active -> R.string.shelf_open
                        SoundtrackController.playing -> R.string.soundtracks_pause
                        else -> R.string.soundtracks_play
                    })
                }
                BuiltIn.DOWNLOADS -> {
                    val first = StoresState.downloads.firstOrNull { it.isActive }
                    (first?.name ?: stringResource(R.string.dashboard_idle)) to stringResource(R.string.dashboard_active, s.storeDownloadsActive)
                }
                BuiltIn.SYSTEM -> {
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

@Composable
private fun DashboardMenu(w: Placed, label: String, limit: Int, card: BuiltIn?, landscape: Boolean, move: () -> Unit, close: () -> Unit) {
    val ctx = LocalContext.current
    val activity = ctx.findActivity()
    val (minW, minH) = remember(w.id) {
        if (card == null) HomeWidgets.minSize(ctx, w.id) else 180 to 120
    }
    val width = minOf(limit, w.widthDp)
    fun resize(x: Int, y: Int) {
        HomeWidgets.resize(ctx, w.id, x, y, landscape)
        close()
    }
    ShelfMenu(
        label,
        buildList {
            add(ShelfMenuRow(stringResource(R.string.apps_move), icon = Icons.Outlined.OpenWith, onClick = move))
            if (card == BuiltIn.SOUNDTRACK && SoundtrackController.currentId != null) {
                add(ShelfMenuRow(stringResource(R.string.rail_soundtracks), icon = card.icon) { close(); ShelfState.leave("soundtracks") })
                add(ShelfMenuRow(stringResource(R.string.soundtracks_previous)) { SoundtrackController.previous(ctx); close() })
                add(ShelfMenuRow(stringResource(R.string.soundtracks_next)) { SoundtrackController.next(ctx); close() })
            }
            if (width < limit) add(ShelfMenuRow(stringResource(R.string.apps_widget_wider), icon = Icons.Outlined.East) {
                resize(minOf(width + 48, limit), w.heightDp)
            })
            if (width > minW) add(ShelfMenuRow(stringResource(R.string.apps_widget_narrower), icon = Icons.Outlined.West) {
                resize(maxOf(width - 48, minW), w.heightDp)
            })
            if (w.heightDp < 480) add(ShelfMenuRow(stringResource(R.string.apps_widget_taller), icon = Icons.Outlined.ArrowDownward) {
                resize(w.widthDp, minOf(w.heightDp + 40, 480))
            })
            if (w.heightDp > minH) add(ShelfMenuRow(stringResource(R.string.apps_widget_shorter), icon = Icons.Outlined.ArrowUpward) {
                resize(w.widthDp, maxOf(w.heightDp - 40, minH))
            })
            val items = HomeWidgets.dashboard(landscape)
            if (items.any { it.x != null }) {
                val reset = if (landscape) R.string.dashboard_reset_landscape else R.string.dashboard_reset_portrait
                add(ShelfMenuRow(stringResource(reset), icon = Icons.Outlined.GridView) {
                    HomeWidgets.positionDashboard(ctx, items.map { it.copy(x = null, y = null) }, landscape)
                    close()
                })
            }
            if (card == null && activity != null && HomeWidgets.canReconfigure(ctx, w.id)) {
                add(ShelfMenuRow(stringResource(R.string.apps_widget_configure), icon = Icons.Outlined.Tune) {
                    close()
                    HomeWidgets.reconfigure(activity, w.id)
                })
            }
            add(ShelfMenuRow(stringResource(R.string.apps_widget_remove), icon = Icons.Outlined.RemoveCircleOutline) {
                HomeWidgets.remove(ctx, w.id)
                close()
            })
        },
        onDismiss = close,
    )
}
