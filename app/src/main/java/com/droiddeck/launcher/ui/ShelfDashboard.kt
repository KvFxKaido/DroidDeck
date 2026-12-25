package com.droiddeck.launcher.ui

import android.app.ActivityManager
import android.text.format.Formatter
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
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
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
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

private enum class AddStep { CHOOSE, ANDROID }

internal fun dashboardScale(widthDp: Float, heightDp: Float): Float =
    minOf(widthDp / 928f, heightDp / 510f).coerceAtLeast(1f)

@Composable
internal fun ShelfDashboard(s: FrontEndState, a: FrontEndActions, modifier: Modifier, onTv: Boolean, close: () -> Unit) {
    BoxWithConstraints(modifier) {
        val base = LocalDensity.current
        val scale = if (onTv) dashboardScale(maxWidth.value, maxHeight.value) else 1f
        val density = remember(base, scale) { Density(base.density * scale, base.fontScale) }
        CompositionLocalProvider(LocalDensity provides density) {
            DashboardContent(s, a, scale, close)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DashboardContent(s: FrontEndState, a: FrontEndActions, scale: Float, close: () -> Unit) {
    val ctx = LocalContext.current
    remember(ctx) { HomeWidgets.load(ctx) }
    val items = HomeWidgets.dashboard
    val available = BuiltIn.entries.filter { card -> items.none { it.id == card.id } }
    var adding by remember { mutableStateOf<AddStep?>(null) }
    var editing by remember { mutableStateOf<Int?>(null) }
    var selected by remember { mutableStateOf(items.firstOrNull()?.id) }
    val target = remember { FocusRequester() }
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
    BackHandler(!blocked, close)
    if (!blocked && LocalWindowInfo.current.isWindowFocused) {
        key(items) { ShelfMenuFocus(target) }
    }
    BoxWithConstraints(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.36f))
            .bumpers({ if (!blocked) close() }, {})
            .controllerBack(close)
            .onPreviewKeyEvent { event ->
                val k = event.nativeKeyEvent
                if (k.keyCode != KeyEvent.KEYCODE_BUTTON_X) false else {
                    if (k.action == KeyEvent.ACTION_DOWN && k.repeatCount == 0 && !blocked) add()
                    true
                }
            }
            .padding(horizontal = if (scale > 1f) 40.dp else 22.dp, vertical = if (scale > 1f) 20.dp else 0.dp),
    ) {
        val limit = maxWidth.value.toInt().coerceAtLeast(1)
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().height(58.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                if (limit >= 490) {
                    Text(stringResource(R.string.shelf_dashboard), fontWeight = FontWeight.Bold, fontSize = 23.sp, color = Color.White)
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                    ShelfHint("B", R.string.home_shelf_options, close)
                    ShelfHint("X", R.string.apps_add_widget, ::add)
                    if (current != null) ShelfHint("Y", R.string.shelf_options) { editing = current.id }
                }
            }
            FlowRow(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                items.forEach { w ->
                    key(w.id) {
                        val card = BuiltIn.entries.find { it.id == w.id }
                        val info = remember(w.id) { if (card == null) HomeWidgets.info(ctx, w.id) else null }
                        val label = if (card != null) stringResource(card.label) else remember(info) {
                            info?.loadLabel(ctx.packageManager)?.toString().orEmpty()
                        }
                        val width = minOf(limit, w.widthDp)
                        fun menu() {
                            selected = w.id
                            editing = w.id
                        }
                        fun open() {
                            when (card) {
                                BuiltIn.SOUNDTRACK -> if (SoundtrackController.currentId != null) SoundtrackController.toggleCurrent()
                                    else ShelfState.leave("soundtracks")
                                BuiltIn.DOWNLOADS -> ShelfState.leave("downloads")
                                BuiltIn.SYSTEM -> ShelfState.leave("storage")
                                null -> {
                                    val app = s.androidApps.find {
                                        it.packageName == info?.provider?.packageName && (it.user ?: android.os.Process.myUserHandle()) == info?.profile
                                    }
                                    if (app != null) a.onAndroidApp(app, null) else menu()
                                }
                            }
                        }
                        DashboardTile(
                            width, w.heightDp, target.takeIf { current?.id == w.id },
                            { selected = w.id }, ::open, ::menu,
                        ) {
                            if (card == null) {
                                Box(Modifier.fillMaxSize().widgetScale(scale)) { HostedWidget(w, width, ::menu) }
                            } else BuiltInContent(card, label, s)
                        }
                        if (editing == w.id) DashboardMenu(w, label, limit, card) { editing = null }
                    }
                }
                if (items.isEmpty()) {
                    DashboardTile(minOf(280, limit), 144, target, {}, ::add, ::add) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(Icons.Outlined.Add, null, tint = Color.White)
                            Text(stringResource(R.string.dashboard_empty), color = Color.White)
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DashboardTile(
    width: Int, height: Int, target: FocusRequester?, select: () -> Unit, open: () -> Unit, menu: () -> Unit,
    content: @Composable () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(20.dp)
    Box(
        Modifier.size(width.dp, height.dp).clip(shape).background(SHELF_SURFACE.copy(alpha = 0.95f))
            .border(if (focused) 2.dp else 1.dp, if (focused) SHELF_RING else Color.White.copy(alpha = 0.14f), shape)
            .then(if (target != null) Modifier.focusRequester(target) else Modifier)
            .onFocusChanged {
                focused = it.hasFocus
                if (it.hasFocus) select()
            }
            .menuKey(menu).controllerConfirm(onClick = open)
            .combinedClickable(onLongClick = menu, onClick = open),
        contentAlignment = Alignment.Center,
    ) { content() }
}

@Composable
private fun BuiltInContent(card: BuiltIn, label: String, s: FrontEndState) {
    val ctx = LocalContext.current
    val album = if (card == BuiltIn.SOUNDTRACK) {
        if (SoundtrackController.currentId == null) s.soundtracks.singleOrNull()
        else s.soundtracks.firstOrNull { SoundtrackController.belongs(it.gameFiles) }
    } else null
    album?.art?.let {
        AsyncImage(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alpha = 0.25f)
    }
    Column(
        Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(card.icon, null, Modifier.size(20.dp), tint = Color.LightGray)
            Text(label, fontSize = 15.sp, color = Color.LightGray, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
        Text(title, fontWeight = FontWeight.SemiBold, color = Color.White, fontSize = 21.sp, lineHeight = 24.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(subtitle, fontSize = 14.sp, color = Color.LightGray, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun DashboardMenu(w: Placed, label: String, limit: Int, card: BuiltIn?, close: () -> Unit) {
    val ctx = LocalContext.current
    val activity = ctx.findActivity()
    val items = HomeWidgets.dashboard
    val index = items.indexOfFirst { it.id == w.id }
    val (minW, minH) = remember(w.id) {
        if (card == null) HomeWidgets.minSize(ctx, w.id) else 180 to 120
    }
    val width = minOf(limit, w.widthDp)
    fun resize(x: Int, y: Int) {
        HomeWidgets.resize(ctx, w.id, x, y)
        close()
    }
    ShelfMenu(
        label,
        buildList {
            if (card == BuiltIn.SOUNDTRACK && SoundtrackController.currentId != null) {
                add(ShelfMenuRow(stringResource(R.string.rail_soundtracks), icon = card.icon) { close(); ShelfState.leave("soundtracks") })
                add(ShelfMenuRow(stringResource(R.string.soundtracks_previous)) { SoundtrackController.previous(ctx); close() })
                add(ShelfMenuRow(stringResource(R.string.soundtracks_next)) { SoundtrackController.next(ctx); close() })
            }
            if (index > 0) add(ShelfMenuRow(stringResource(R.string.apps_widget_move_earlier), icon = Icons.Outlined.ArrowUpward) {
                HomeWidgets.move(ctx, w.id, -1)
                close()
            })
            if (index in 0 until items.lastIndex) add(ShelfMenuRow(stringResource(R.string.apps_widget_move_later), icon = Icons.Outlined.ArrowDownward) {
                HomeWidgets.move(ctx, w.id, 1)
                close()
            })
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
