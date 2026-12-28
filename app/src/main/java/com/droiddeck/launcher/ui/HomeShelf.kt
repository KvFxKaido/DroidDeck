package com.droiddeck.launcher.ui

import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.drawable.ColorDrawable
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.CenterFocusStrong
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.East
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.RemoveCircleOutline
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Mouse
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.West
import androidx.compose.material.icons.outlined.Widgets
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.core.graphics.drawable.toBitmap
import coil.compose.AsyncImage
import com.droiddeck.launcher.HomeApp
import com.droiddeck.launcher.HomeIcons
import com.droiddeck.launcher.HomeLibrary
import com.droiddeck.launcher.R
import com.droiddeck.launcher.core.AppUiPrefs
import com.droiddeck.launcher.core.KustomFeed
import com.droiddeck.launcher.frontend.AndroidEmulators
import com.droiddeck.launcher.frontend.Library
import com.droiddeck.launcher.frontend.ShelfArt
import com.droiddeck.launcher.input.StickPointer
import com.droiddeck.launcher.stores.Store
import com.droiddeck.launcher.stores.StoresState
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

internal object ShelfState {
    var showing by mutableStateOf(false)
    var lastFocused: String? = null
    private var returnTo: String? = null
    private var leftAt = 0L

    fun leave(to: String?) {
        returnTo = to
        leftAt = System.nanoTime()
        showing = false
    }

    /** Components is a page of its own, not a section the front end can select. */
    fun openTab(key: String, openComponents: () -> Unit) {
        if (key != "components") return leave(key)
        leave(null)
        openComponents()
    }

    // Leaving the Shelf composes the front end twice in a row and throws the first away, so the target stays readable
    // for a moment instead of going to whichever composition reads it first.
    fun takeReturn(): String? = returnTo?.takeIf { System.nanoTime() - leftAt < RETURN_NS }

    // Android can end the process while a game runs; the shelf is kept in the activity's saved state
    // so coming back lands where a warm return would.
    fun save(out: android.os.Bundle) {
        out.putBoolean(KEY_SHOWING, showing)
        lastFocused?.let { out.putString(KEY_FOCUSED, it) }
    }

    fun restore(saved: android.os.Bundle?, homePage: String, navigating: Boolean) {
        val was = saved?.takeIf { it.containsKey(KEY_SHOWING) }?.getBoolean(KEY_SHOWING)
        showing = showingOnCreate(was, showing, homePage, navigating)
        saved?.getString(KEY_FOCUSED)?.let { lastFocused = it }
    }

    fun showingOnCreate(saved: Boolean?, current: Boolean, homePage: String, navigating: Boolean): Boolean = when {
        saved != null -> saved
        !navigating && homePage == AppUiPrefs.HOME_PAGE_SHELF -> true
        else -> current
    }

    private const val RETURN_NS = 1_000_000_000L
    private const val KEY_SHOWING = "home_shelf_showing"
    private const val KEY_FOCUSED = "home_shelf_focused"
}

internal fun shelfSortKey(title: String): String =
    title.lowercase().replace(Regex("[^a-z0-9 ]"), "").replace(Regex("\\s+"), " ").trim().removePrefix("the ")

internal object ShelfPrefs {
    private const val FILE = "home_shelf"
    private const val GRID = "grid"
    var grid by mutableStateOf(false)
        private set
    private const val INSTALLED = "installed_only"
    var installedOnly by mutableStateOf(false)
        private set
    private var loaded = false

    fun load(context: android.content.Context) {
        if (loaded) return
        loaded = true
        val prefs = context.getSharedPreferences(FILE, android.content.Context.MODE_PRIVATE)
        installedOnly = prefs.getBoolean(INSTALLED, false)
        grid = prefs.getBoolean(GRID, false)
    }

    fun setGrid(context: android.content.Context, value: Boolean) {
        grid = value
        context.getSharedPreferences(FILE, android.content.Context.MODE_PRIVATE).edit().putBoolean(GRID, value).apply()
    }

    fun setInstalledOnly(context: android.content.Context, value: Boolean) {
        installedOnly = value
        context.getSharedPreferences(FILE, android.content.Context.MODE_PRIVATE).edit().putBoolean(INSTALLED, value).apply()
    }
}

/** Names the launch that opening [e] asks for, or null when it cannot start a game. */
internal fun shelfLaunchKey(e: LibraryEntry, games: List<Library.SteamGame>): String? = when {
    e.app != null -> KustomFeed.appKey(e.app)
    e.deck != null -> deckRomKey(e.deck.emulatorId, e.deck)
    e.pin != null -> e.pin.key
    e.rom != null -> e.rom.key
    !e.installed -> null
    e.game != null -> e.game.launchKey
    else -> Store.byId(e.source)?.let { store ->
        e.storeKey?.substringAfter(':')?.let { id -> GameRef(null, store, id).game(games)?.launchKey ?: "${store.id}:$id" }
    }
}

/** Falls back to the title for a game played before launch keys were kept. */
internal fun lastPlayedEntry(last: KustomFeed.Last, entries: List<LibraryEntry>, games: List<Library.SteamGame>): LibraryEntry? =
    if (last.key != null) entries.firstOrNull { shelfLaunchKey(it, games) == last.key }
    else entries.firstOrNull { it.title == last.title }

// Hidden games (the Library's Hidden tab, including games hidden in Steam) stay off the shelf in both modes.
internal fun shelfEntries(
    all: List<LibraryEntry>, favorites: Set<String>, installedOnly: Boolean = false, hidden: (LibraryEntry) -> Boolean = { false },
): List<LibraryEntry> =
    all.filter { (if (installedOnly) it.installed else it.favoriteKey in favorites) && !hidden(it) }
        .distinctBy { it.favoriteKey }.sortedWith(compareBy({ shelfSortKey(it.title) }, { it.key }))

internal fun shelfDockStep(width: Dp, height: Dp, slots: Int): Dp {
    if (width >= height || slots <= 0) return 86.dp
    return ((width - 16.dp) / slots).coerceIn(54.dp, 86.dp)
}

internal val LocalShelfInput = staticCompositionLocalOf<ShelfInput?> { null }

@Composable
internal fun shelfFocusVisible() = LocalShelfInput.current?.showFocus ?: true

@Composable
internal fun Modifier.trackShelfInput(): Modifier {
    val input = LocalShelfInput.current ?: return this
    return pointerInput(input) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                event.changes.firstOrNull()?.let { input.pointer(event.type, it.type) }
            }
        }
    }.onPreviewKeyEvent { event ->
        val key = event.nativeKeyEvent
        ShelfSounds.play(input.key(key.keyCode, event.type == KeyEventType.KeyDown, key.repeatCount))
        false
    }
}

@Composable
internal fun HomeShelf(s: FrontEndState, a: FrontEndActions) {
    val mode = LocalInputModeManager.current
    val input = remember { ShelfInput(mode.inputMode == InputMode.Keyboard) }
    CompositionLocalProvider(LocalShelfInput provides input) {
        ShelfTheme { ShelfContent(s, a, input) }
    }
}

@Composable
private fun ShelfContent(s: FrontEndState, a: FrontEndActions, input: ShelfInput) {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { ShelfSounds.prepare(ctx) }
    }
    val onTv = rememberShelfOnTv()
    if (!onTv) ShelfWallpaper()
    val drift = if (onTv) com.droiddeck.launcher.wallpaper.rememberDriftBackdrop() else null
    LaunchedEffect(s.navigate) {
        when (s.navigate) {
            null -> Unit
            AppUiPrefs.HOME_PAGE_SHELF -> a.onNavigated()
            else -> ShelfState.leave(null)
        }
    }
    remember { LibraryFavorites.load(ctx) }
    remember { HomeLibrary.load(ctx) }
    remember { AndroidRoms.load(ctx) }
    remember { ShelfPrefs.load(ctx) }
    remember { EntryNames.load(ctx) }
    var renaming by remember { mutableStateOf<LibraryEntry?>(null) }
    var options by remember { mutableStateOf(false) }
    var itemMenu by remember { mutableStateOf<LibraryEntry?>(null) }
    var modeFor by remember { mutableStateOf<ModeTarget?>(null) }
    var artFor by remember { mutableStateOf<LibraryEntry?>(null) }
    remember { DockPrefs.load(ctx) }
    var dockMenu by remember { mutableStateOf<DockSlot?>(null) }
    var addingToDock by remember { mutableStateOf(false) }
    var iconFor by remember { mutableStateOf<HomeApp.LaunchableApp?>(null) }
    var popoutFor by remember { mutableStateOf<DockSlot?>(null) }
    var dockRenaming by remember { mutableStateOf<DockSlot?>(null) }
    var rowMenu by remember { mutableStateOf<Pair<DockSlot, DockSlot>?>(null) }
    LaunchedEffect(Unit) { StoresState.refresh(ctx) }
    LaunchedEffect(s.romsDir) { AndroidRoms.refresh(ctx, s.romsDir) }
    val signedIn = Store.entries.filter { StoresState.isSignedIn(it) }
    LaunchedEffect(signedIn) { signedIn.forEach { StoresState.loadLibrary(ctx, it) } }
    val owned = signedIn.associateWith { StoresState.library[it].orEmpty() }
    val installedStore = StoresState.installed.map { it.key }.toSet()
    val cloudRows = rememberXboxCloudRows(s)
    val favorites = LibraryFavorites.keys
    val installedOnly = ShelfPrefs.installedOnly
    val entryNames = EntryNames.names
    rememberHiddenSync()
    val hiddenKeys = LibraryHidden.keys
    val hiddenSteam = LibraryHidden.steam
    val androidReady = AndroidRoms.installed.filterValues { it.isNotEmpty() }.keys
    val entries = remember(s.steamGames, cloudRows, owned, installedStore, s.androidApps, HomeLibrary.added, HomeLibrary.removed, HomeLibrary.emulators, AndroidRoms.games, androidReady, s.emulators, favorites, installedOnly, entryNames, hiddenKeys, hiddenSteam, com.droiddeck.launcher.HomePins.pinned) {
        shelfEntries(
            renamedEntries(
                libraryEntries(s.steamGames + cloudRows, owned, installedStore) +
                    androidEntries(s.androidApps, HomeLibrary.added, HomeLibrary.removed, HomeLibrary.emulators) + emulationEntries(AndroidRoms.games, androidReady, s.emulators) +
                    pinEntries(com.droiddeck.launcher.HomePins.pinned, s.androidApps, HomeLibrary.emulators),
                entryNames,
            ),
            favorites, installedOnly, LibraryHidden::isHidden,
        )
    }
    LaunchedEffect(entries.map { it.key + "|" + it.title }) {
        ShelfArt.fetchAll(ctx, entries.map { e ->
            ShelfArt.Wanted(e.key, e.title, e.game?.takeIf { com.droiddeck.launcher.frontend.Library.fromSteamClient(it) }?.appId)
        })
    }
    val deckNames = remember(s.emulators) { s.emulators.associate { it.id to it.name } }
    val last = KustomFeed.last(ctx)
    val lastPlayed = remember(entries, s.steamGames, last) { last?.let { lastPlayedEntry(it, entries, s.steamGames) } }
    val open: (LibraryEntry) -> Unit = { e ->
        ShelfState.lastFocused = e.key
        KustomFeed.opening(
            shelfLaunchKey(e, s.steamGames)?.let { key ->
                val engine = shelfEngine(e, AndroidRoms.installed, AndroidRoms.gameChosen, AndroidRoms.chosen, deckNames)
                KustomFeed.Opening(key, e.title, engine?.label(ctx).orEmpty())
            },
        )
        val app = e.app
        val rom = e.rom
        val deck = e.deck
        val pin = e.pin
        val game = e.game
        val item = e.item
        when {
            app != null -> a.onAndroidApp(app, null)
            deck != null -> a.onRom(deck)
            pin != null -> openPin(ctx, pin)
            rom != null -> {
                val candidates = AndroidRoms.installed[rom.system.id].orEmpty()
                val target = AndroidEmulators.chooseFor(rom, AndroidRoms.installed, AndroidRoms.gameChosen, AndroidRoms.chosen)
                when {
                    candidates.isEmpty() -> android.widget.Toast.makeText(ctx, ctx.getString(R.string.library_rom_no_emulator, rom.system.name), android.widget.Toast.LENGTH_LONG).show()
                    target == null -> ShelfState.leave("games")
                    else -> a.onAndroidRom(rom, target)
                }
            }
            e.installed && game != null -> a.onSteamGame(game)
            e.installed && item != null -> {
                val store = Store.byId(e.source)
                val id = e.storeKey?.substringAfter(':')
                if (store != null && id != null) launchStoreGame(store, id, s, a) else ShelfState.leave(e.key)
            }
            else -> ShelfState.leave(e.key)
        }
    }
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val dockItems = DockPrefs.items(landscape)
    val slots = dockItems.mapNotNull { id -> key(id) { rememberDockSlot(id, s) } }
    val ids = slots.map { it.id }
    val keys = remember(entries) { entries.map { it.key } }
    var previous by remember { mutableStateOf(emptyList<String>()) }
    var selection by remember { mutableStateOf(ShelfSelection(null, ShelfState.lastFocused)) }
    val resolved = remember(keys, selection) { selection.resolve(previous, keys) }
    val watchApp = remember(s.androidApps) {
        val apps = s.androidApps.filter { !it.work }.associateBy { it.packageName }
        watchPackage(apps.keys)?.let(apps::get)
    }
    val shows = com.droiddeck.launcher.playback.WatchLibrary.shows
    val hasWatch = watchApp != null || shows.isNotEmpty() || com.droiddeck.launcher.playback.WatchLibrary.loose.isNotEmpty() ||
        com.droiddeck.launcher.playback.WatchFolders.chosen(ctx)
    val pager = rememberPagerState { if (hasWatch) ShelfPage.entries.size else ShelfPage.WATCH.ordinal }
    val scope = rememberCoroutineScope()
    val dashboard = pager.currentPage == ShelfPage.DASHBOARD.ordinal
    var dockId by remember(dashboard) { mutableStateOf<String?>(null) }
    val activeDock = dockId?.takeIf { it in ids } ?: DockPrefs.LIBRARY.takeIf { (!dashboard && entries.isEmpty()) || dockId != null }
    val position = ShelfPosition(keys.indexOf(resolved.key), ShelfPrefs.grid, activeDock)
    val companion = entries.getOrNull(position.index)
    SideEffect {
        previous = keys
        selection = resolved
        ShelfState.lastFocused = resolved.pending ?: resolved.key
        if (dockId != null && dockId !in ids) dockId = DockPrefs.LIBRARY
    }
    val companionArt = companion?.let { ShelfArt.square(ctx, it.key) }
    val companionEngine = companion?.let { shelfEngine(it, AndroidRoms.installed, AndroidRoms.gameChosen, AndroidRoms.chosen, deckNames) }
    val entriesNow by rememberUpdatedState(entries)
    val openNow by rememberUpdatedState(open)
    val modal = options || itemMenu != null || dockMenu != null || rowMenu != null || addingToDock ||
        renaming != null || dockRenaming != null || modeFor != null || artFor != null || iconFor != null || popoutFor != null
    var popup by remember { mutableStateOf<String?>(null) }
    val onWidgets = dashboard && activeDock == null
    val blocked by rememberUpdatedState(modal || popup != null)
    val widgetInput = remember { DashboardInput() }
    val watchInput = remember { WatchInput() }
    LaunchedEffect(companion, companionEngine?.kind, companionEngine?.name, companionArt, dashboard) {
        ShelfCompanion.focused = companion?.let { e ->
            val now = { entriesNow.firstOrNull { !blocked && !dashboard && it.key == e.key } }
            CompanionTile(
                e.title, companionEngine, companionArt ?: entryArt(ctx, e, tall = true), e.game?.lastPlayed,
                { now()?.let { openNow(it) } }, { now()?.let { itemMenu = it } },
            )
        }
    }
    DisposableEffect(Unit) {
        ShelfCompanion.shown = true
        onDispose { ShelfCompanion.shown = false; ShelfCompanion.focused = null }
    }
    if (s.dualScreen) DualPanelPublisher(s, "", AppUiPrefs.HOME_PAGE_SHELF, { key -> ShelfState.openTab(key) { a.onComponents(true) } }, a)

    val currentSlot = slots.firstOrNull { it.id == activeDock }
    fun visibleShortcuts(id: String) = DockPrefs.popouts[id].orEmpty().filter { dockResolvable(it, s.androidApps) }
    fun hasShortcuts(id: String) = DockPrefs.popouts[id].orEmpty().any { dockResolvable(it, s.androidApps) }
    LaunchedEffect(popup, ids, DockPrefs.popouts, s.androidApps) {
        popup?.let { if (it !in ids || !hasShortcuts(it)) popup = null }
    }
    fun activate(slot: DockSlot) {
        popup = null
        when {
            slot.app != null -> a.onAndroidApp(slot.app, null)
            slot.id == "page:steam" -> if (s.ready) a.onPlay() else ShelfState.leave("steam")
            slot.id == "page:${DockPrefs.DESKTOP}" -> a.onDesktop()
            else -> ShelfState.leave(dockPage(slot.id))
        }
    }
    // Two presses can land before the next frame: these read the state as it is now.
    fun dockNow(): String? = dockId?.takeIf { it in ids } ?: DockPrefs.LIBRARY.takeIf { (!dashboard && entries.isEmpty()) || dockId != null }
    fun slotNow(): DockSlot? = dockNow()?.let { id -> slots.firstOrNull { it.id == id } }
    fun gameNow(): LibraryEntry? = entries.getOrNull(keys.indexOf(selection.resolve(previous, keys).key))
    fun blockedNow(): Boolean = options || itemMenu != null || dockMenu != null || rowMenu != null || addingToDock ||
        renaming != null || dockRenaming != null || modeFor != null || artFor != null || iconFor != null ||
        popoutFor != null || popup != null
    fun select(entry: LibraryEntry) {
        selection = ShelfSelection(entry.key)
        dockId = null
    }
    fun watching() = pager.currentPage == ShelfPage.WATCH.ordinal
    fun confirm() {
        if (watching()) {
            watchInput.command?.invoke(ShelfCommand.CONFIRM)
            return
        }
        val slot = slotNow()
        if (slot != null) activate(slot) else gameNow()?.let { select(it); open(it) }
    }
    fun menu() {
        if (watching()) {
            watchInput.menu?.invoke()
            return
        }
        val slot = slotNow()
        if (slot != null) dockMenu = slot else itemMenu = gameNow()
    }
    fun filter() {
        selection = selection.resolve(previous, keys)
        dockId = null
        ShelfPrefs.setInstalledOnly(ctx, !installedOnly)
        options = false
        dockMenu = null
        popup = null
    }
    // [covers] is a swipe on the covers, which moves through the games even while a dock slot is selected.
    fun command(action: ShelfCommand, covers: Boolean = false) {
        // The covers' remembered swipe reference can outlive the composition that read the page.
        if (pager.currentPage == ShelfPage.DASHBOARD.ordinal && (action == ShelfCommand.BACK || action == ShelfCommand.UP)) {
            ShelfSounds.play(stepCue(action, dockId != null, covers))
            dockId = null
            return
        }
        when (action) {
            ShelfCommand.SETTINGS -> options = true
            ShelfCommand.SHORTCUTS -> slotNow()?.let { if (hasShortcuts(it.id)) popup = it.id }
            ShelfCommand.CONFIRM -> confirm()
            else -> {
                val cursor = ShelfPosition(keys.indexOf(selection.resolve(previous, keys).key), ShelfPrefs.grid, if (covers) null else dockNow())
                val next = cursor.move(action, entries.size, ids)
                ShelfSounds.play(stepCue(action, next != cursor, covers))
                // A restored game that has not loaded yet stays wanted unless the selection itself moved.
                if (next.index != cursor.index) selection = ShelfSelection(keys.getOrNull(next.index))
                dockId = next.dock
                if (next.grid != cursor.grid) ShelfPrefs.setGrid(ctx, next.grid)
            }
        }
    }
    val back = { command(ShelfCommand.BACK) }
    fun swipe(action: ShelfCommand) = command(action, covers = true)
    val canvas = Modifier.fillMaxSize().drawBehind {
        if (drift != null) drift.draw(this) else if (onTv) drawRect(Color.Black) else drawRect(Color.Transparent, blendMode = BlendMode.Clear)
    }.windowInsetsPadding(WindowInsets.safeDrawing)
    val pageCues = remember(pager) { ShelfPageCues() }
    fun turnTo(page: ShelfPage) {
        if (blockedNow() || widgetInput.pageLocked || watchInput.pageLocked) return
        ShelfSounds.play(pageCues.turn(page))
        scope.launch { pager.animateScrollToPage(page.ordinal, animationSpec = Motion.tw(240)) }
    }
    fun games() = turnTo(ShelfPage.GAMES)
    fun showDashboard() = turnTo(ShelfPage.DASHBOARD)
    fun showWatch() = turnTo(ShelfPage.WATCH)
    fun turn(by: Int) = turnTo(ShelfPage.entries[pager.currentPage].turn(by, pager.pageCount))
    BackHandler(!blocked) { if (onWidgets) widgetInput.back?.invoke() else if (watching()) { if (watchInput.back?.invoke() != true) games() } else back() }
    val focus = remember { FocusRequester() }
    var hasFocus by remember { mutableStateOf(false) }
    var resumes by remember { mutableStateOf(0) }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val watch = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) resumes++
        }
        lifecycle.addObserver(watch)
        onDispose { lifecycle.removeObserver(watch) }
    }
    LaunchedEffect(pager) {
        androidx.compose.runtime.snapshotFlow { pager.settledPage }.collect { index -> ShelfSounds.play(pageCues.turn(ShelfPage.entries[index])) }
    }
    var drives by remember { mutableStateOf(0) }
    DisposableEffect(ctx) {
        val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(context: android.content.Context, intent: android.content.Intent) {
                drives++
            }
        }
        val changes = android.content.IntentFilter().apply {
            addAction(android.content.Intent.ACTION_MEDIA_MOUNTED)
            addAction(android.content.Intent.ACTION_MEDIA_UNMOUNTED)
            addAction(android.content.Intent.ACTION_MEDIA_BAD_REMOVAL)
            addDataScheme("file")
        }
        androidx.core.content.ContextCompat.registerReceiver(ctx, receiver, changes, androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose { ctx.unregisterReceiver(receiver) }
    }
    LaunchedEffect(resumes, drives) { com.droiddeck.launcher.playback.WatchLibrary.refresh(ctx) }
    LaunchedEffect(blocked, resumes, entries.isEmpty()) {
        if (blocked) return@LaunchedEffect
        repeat(30) {
            androidx.compose.runtime.withFrameNanos { }
            if (hasFocus) return@LaunchedEffect
            runCatching { focus.requestFocus() }
        }
    }
    val controls = Modifier
        .trackShelfInput()
        .bumpers({
            input.navigate()
            turn(-1)
        }, {
            input.navigate()
            turn(1)
        })
        .onPreviewKeyEvent { event ->
            val k = event.nativeKeyEvent
            if (onWidgets) return@onPreviewKeyEvent widgetInput.handle?.invoke(k) ?: true
            val action = shelfCommand(k.keyCode, slotNow() != null)
            if (action != null && watching()) {
                if (action.runOn(event.type == KeyEventType.KeyDown, k.repeatCount)) watchInput.command?.invoke(action)
                return@onPreviewKeyEvent true
            }
            if (blockedNow()) true else if (action == null) false else {
                if (action.runOn(event.type == KeyEventType.KeyDown, k.repeatCount)) command(action)
                true
            }
        }
        .menuKey(::menu).controllerConfirm(onClick = ::confirm)
        .focusRequester(focus).onFocusChanged { hasFocus = it.hasFocus }.focusable()
    BoxWithConstraints(canvas.then(controls)) {
        val dockHeight = (maxHeight * 0.12f).coerceIn(56.dp, 94.dp)
        val bottomGap = (maxHeight * 0.018f).coerceAtMost(14.dp)
        val shelfHeight = (maxHeight - dockHeight - bottomGap).coerceAtLeast(1.dp)
        val hintScale = if (onTv) dashboardScale(maxWidth.value, shelfHeight.value) else 1f
        val hintHeight = SHELF_HINT_HEIGHT * hintScale
        val step = shelfDockStep(maxWidth, maxHeight, slots.size)
        val scroll = rememberScrollState()
        val density = androidx.compose.ui.platform.LocalDensity.current
        val hintTextScale = hintScale * density.fontScale
        val axis = maxWidth * 0.19f
        val separateHints = maxWidth < 660.dp * hintTextScale ||
            (!position.grid && axis + shelfHeight * 0.13f > maxWidth - (if (hasWatch) 538.dp else 438.dp) * hintTextScale)
        val filterName = stringResource(if (installedOnly) R.string.shelf_installed else R.string.shelf_favorites)
        val watchLabel = stringResource(R.string.watch_page)
        val hintInset = maxWidth * 0.035f
        HorizontalPager(
            state = pager, modifier = Modifier.fillMaxWidth().height(shelfHeight),
            userScrollEnabled = !blocked && !widgetInput.pageLocked && !watchInput.pageLocked,
        ) { page ->
            if (page == ShelfPage.WATCH.ordinal) {
                Spacer(Modifier.fillMaxSize())
                return@HorizontalPager
            }
            val widgets = page == ShelfPage.DASHBOARD.ordinal
            Box(Modifier.fillMaxSize()) {
                val top by animateDpAsState(
                    if (!widgets && separateHints && input.showFocus) hintHeight else 0.dp,
                    Motion.tw(150), label = "Shelf header",
                )
                val content = Modifier.fillMaxSize().padding(top = top)
                if (widgets) {
                    ShelfDashboard(
                        s, a, Modifier.fillMaxSize(), onTv, landscape, widgetInput,
                        onWidgets && !blockedNow(), lastPlayed, open, { dockId = DockPrefs.LIBRARY }, ::games,
                    )
                } else if (entries.isEmpty()) {
                    ShelfScaled(hintScale, content) {
                        Column(
                            Modifier.fillMaxSize().padding(horizontal = 24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                        ) {
                            ShelfFilter("$filterName  ▾", ::filter)
                            Text(
                                stringResource(if (installedOnly) R.string.home_shelf_empty_installed else R.string.home_shelf_empty),
                                color = Color.White, fontSize = 18.sp, textAlign = TextAlign.Center,
                            )
                        }
                    }
                } else ShelfViews(
                    entries, position, companionEngine, axis, filterName, ::filter, ::swipe,
                    onTap = { e -> select(e); open(e) },
                    onMenu = { e -> select(e); itemMenu = e },
                    textScale = hintScale, modifier = content,
                )
                if (!widgets || activeDock != null) ShelfPrompts(Modifier.align(Alignment.TopEnd).padding(end = hintInset)) {
                    ShelfScaled(hintScale) {
                        ShelfHints(
                            position, currentSlot?.let { hasShortcuts(it.id) } == true,
                            { command(if (currentSlot == null) ShelfCommand.SWITCH else ShelfCommand.SHORTCUTS) },
                            ::menu, back, ::confirm, if (widgets) ::games else ::showDashboard,
                            watchLabel.takeIf { hasWatch && !widgets && !separateHints }, ::showWatch,
                            Modifier.height(SHELF_HINT_HEIGHT).horizontalScroll(rememberScrollState()), widgets,
                        )
                    }
                }
            }
        }
        val watchShift = { (ShelfPage.WATCH.ordinal - pager.currentPage - pager.currentPageOffsetFraction).coerceIn(-1f, 1f) }
        val watchSeen by remember(pager) { androidx.compose.runtime.derivedStateOf { kotlin.math.abs(watchShift()) < 0.995f } }
        val watchOnly by remember(pager) { androidx.compose.runtime.derivedStateOf { kotlin.math.abs(watchShift()) < 0.005f } }
        if (watchSeen) WatchBlade(s, a, shows, watchApp, watchInput, onTv, hintScale, hintInset, watchShift, ::games)
        // The bar is thin and its hints are hidden from a mouse, so the click area reaches past both ends.
        val reach = 20.dp * hintScale
        val inset = minOf(reach, hintInset)
        Box(Modifier.align(Alignment.TopEnd).padding(end = hintInset + 5.dp * hintScale - inset)) {
            ShelfPageIndicator(
                pager, Modifier.padding(start = reach, end = inset)
                    .padding(top = hintHeight - 3.dp * hintScale, bottom = 1.dp * hintScale)
                    .size(36.dp * hintScale, 2.dp * hintScale),
            )
            if (!input.showFocus && !blocked && !widgetInput.pageLocked) Row(Modifier.matchParentSize()) {
                if (!dashboard) ShelfPageButton(stringResource(R.string.shelf_dashboard), Modifier.weight(1f), ::showDashboard)
                if (dashboard || watching()) ShelfPageButton(stringResource(R.string.shelf_games), Modifier.weight(1f), ::games)
                else if (hasWatch) ShelfPageButton(watchLabel, Modifier.weight(1f), ::showWatch)
            }
        }
        LaunchedEffect(activeDock, ids, step, maxWidth) {
            val center = with(density) { (step * (ids.indexOf(activeDock ?: DockPrefs.LIBRARY) + 0.5f) - maxWidth / 2).roundToPx() }
            scroll.scrollTo(center.coerceAtLeast(0))
        }
        // The Watch page has its own row where the dock is.
        if (!watchOnly) Row(
            Modifier.align(Alignment.BottomCenter).padding(bottom = bottomGap).height(dockHeight).graphicsLayer { alpha = kotlin.math.abs(watchShift()) }
                .dimContent(onWidgets && widgetInput.marked).horizontalScroll(scroll),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            slots.forEach { slot ->
                key(landscape, slot.id) {
                    val id = slot.id
                    val shortcuts = hasShortcuts(id)
                    Box(Modifier.width(step), contentAlignment = Alignment.Center) {
                        DockItem(
                            slot.glyph, slot.icon, slot.label, id == activeDock, minOf(step, dockHeight) * 0.89f,
                            step = with(density) { step.toPx() },
                            onMenu = { dockId = id; dockMenu = slot },
                            onPopout = if (!shortcuts) null else ({ dockId = id; popup = id }),
                            onDragStep = { delta -> DockPrefs.move(ctx, id, delta, landscape) { it in ids } },
                            anchored = {
                                if (popup == id && shortcuts) DockPopout(slot, visibleShortcuts(id), s,
                                    onHeader = { activate(slot) }, onRow = ::activate,
                                    onRowMenu = { row -> rowMenu = slot to row },
                                    onSettings = { options = true },
                                ) { popup = null }
                            },
                        ) { activate(slot) }
                    }
                }
            }
        }
        if (onWidgets && widgetInput.pageLocked) {
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(dockHeight + bottomGap).pointerInput(Unit) {
                awaitEachGesture { awaitFirstDown(false).consume() }
            })
        }
    }
    val pointerLabel = stringResource(R.string.lab_stick_pointer)
    fun pointerRow(app: HomeApp.LaunchableApp?): ShelfMenuRow? = app?.packageName?.takeIf { onTv && StickPointer.available(ctx) }?.let { pkg ->
        ShelfMenuRow(pointerLabel, checked = StickPointer.uses(ctx, pkg), icon = Icons.Outlined.Mouse) { StickPointer.toggle(ctx, pkg) }
    }
    dockMenu?.let { opened ->
        val slot = slots.firstOrNull { it.id == opened.id } ?: opened
        val shown: (String) -> Boolean = { dockResolvable(it, s.androidApps) }
        val visible = dockItems.filter(shown)
        val at = visible.indexOf(slot.id)
        ShelfMenu(
            slot.label,
            listOfNotNull(
                ShelfMenuRow(stringResource(R.string.home_dock_icon), icon = Icons.Outlined.Image) { dockMenu = null; popup = null; iconFor = slot.iconApp },
                ShelfMenuRow(stringResource(R.string.home_dock_icon_default), icon = Icons.Outlined.Restore) { HomeIcons.clear(ctx, slot.iconApp.key); dockMenu = null }
                    .takeIf { slot.iconApp.key in HomeIcons.overrides },
                ShelfMenuRow(stringResource(R.string.home_shelf_rename_item), icon = Icons.Outlined.Edit) { dockRenaming = slot },
                pointerRow(slot.app),
                ShelfMenuRow(stringResource(R.string.home_dock_popout), icon = Icons.Outlined.Layers) { popoutFor = slot },
                ShelfMenuRow(stringResource(R.string.home_dock_add), icon = Icons.Outlined.Add) { addingToDock = true },
                ShelfMenuRow(stringResource(R.string.shelf_settings), icon = Icons.Outlined.Tune) { options = true },
                ShelfMenuRow(stringResource(R.string.home_dock_move_left), icon = Icons.Outlined.West) { DockPrefs.move(ctx, slot.id, -1, landscape, shown); dockMenu = null }.takeIf { at > 0 },
                ShelfMenuRow(stringResource(R.string.home_dock_move_right), icon = Icons.Outlined.East) { DockPrefs.move(ctx, slot.id, 1, landscape, shown); dockMenu = null }.takeIf { at in 0 until visible.lastIndex },
                ShelfMenuRow(stringResource(R.string.home_dock_remove), icon = Icons.Outlined.RemoveCircleOutline) { DockPrefs.remove(ctx, slot.id); dockMenu = null }.takeIf { slot.id != DockPrefs.LIBRARY },
            ),
        ) { dockMenu = null }
    }
    var kustomFeed by remember { mutableStateOf(KustomFeed.enabled(ctx)) }
    val kustomInstalled = remember(options) { KustomFeed.installed(ctx) }
    if (options) ShelfMenu(
        stringResource(R.string.shelf_settings),
        listOfNotNull(
            ShelfMenuRow(stringResource(if (installedOnly) R.string.shelf_show_favorites else R.string.shelf_show_installed),
                icon = if (installedOnly) Icons.Outlined.StarBorder else Icons.Outlined.Download, onClick = ::filter),
            ShelfMenuRow(stringResource(if (position.grid) R.string.shelf_focus else R.string.shelf_grid),
                icon = if (position.grid) Icons.Outlined.CenterFocusStrong else Icons.Outlined.GridView) {
                options = false
                dockMenu = null
                popup = null
                command(ShelfCommand.SWITCH)
            },
            ShelfMenuRow(stringResource(R.string.shelf_kustom_feed), checked = kustomFeed, icon = Icons.Outlined.Widgets) {
                kustomFeed = !kustomFeed
                KustomFeed.setEnabled(ctx, kustomFeed)
            }.takeIf { kustomInstalled },
        ),
    ) { options = false }
    rowMenu?.let { (openedParent, openedRow) ->
        val parent = slots.firstOrNull { it.id == openedParent.id } ?: openedParent
        val row = key(openedRow.id) { rememberDockSlot(openedRow.id, s) } ?: openedRow
        val visible = visibleShortcuts(parent.id)
        val at = visible.indexOf(row.id)
        fun move(delta: Int) {
            DockPrefs.moveInPopout(ctx, parent.id, row.id, at + delta, visible)
            rowMenu = null
        }
        ShelfMenu(
            row.label,
            listOfNotNull(
                ShelfMenuRow(stringResource(R.string.home_dock_icon), icon = Icons.Outlined.Image) { rowMenu = null; popup = null; iconFor = row.iconApp },
                ShelfMenuRow(stringResource(R.string.home_dock_icon_default), icon = Icons.Outlined.Restore) { HomeIcons.clear(ctx, row.iconApp.key); rowMenu = null }
                    .takeIf { row.iconApp.key in HomeIcons.overrides },
                ShelfMenuRow(stringResource(R.string.home_shelf_rename_item), icon = Icons.Outlined.Edit) { dockRenaming = row },
                pointerRow(row.app),
                ShelfMenuRow(stringResource(R.string.home_dock_move_up), icon = Icons.Outlined.ArrowUpward) { move(-1) }.takeIf { at > 0 },
                ShelfMenuRow(stringResource(R.string.home_dock_move_down), icon = Icons.Outlined.ArrowDownward) { move(1) }.takeIf { at in 0 until visible.lastIndex },
                ShelfMenuRow(stringResource(R.string.home_dock_popout_remove, parent.label), icon = Icons.Outlined.RemoveCircleOutline) { DockPrefs.removeFromPopout(ctx, parent.id, row.id); rowMenu = null; popup = null },
            ),
        ) { rowMenu = null }
    }
    dockRenaming?.let { slot ->
        ShelfRenameDialog(slot.label, renamed = slot.id in DockPrefs.names, onSave = { name ->
            dockRenaming = null
            DockPrefs.setName(ctx, slot.id, name)
        }) { dockRenaming = null }
    }
    if (addingToDock) {
        val inDock = dockItems.toSet()
        val pages = DockPrefs.PAGES.filter { "page:$it" !in inDock && dockPageGlyph(it) != null }.map { page ->
            ShelfMenuRow(stringResource(dockPageLabel(page))) { DockPrefs.add(ctx, "page:$page"); addingToDock = false }
        }
        val apps = s.androidApps.filter { appDockId(it.packageName, it.className) !in inDock }.sortedBy { it.label.lowercase() }.map { app ->
            ShelfMenuRow(app.label) { DockPrefs.add(ctx, appDockId(app.packageName, app.className)); addingToDock = false }
        }
        ShelfMenu(stringResource(R.string.home_dock_add_title), pages + apps) { addingToDock = false }
    }
    iconFor?.let { app -> AppIconPicker(app, 24.dp) { iconFor = null } }
    popoutFor?.let { slot ->
        val chosen = DockPrefs.popouts[slot.id].orEmpty()
        val pages = DockPrefs.PAGES.filter { dockPageGlyph(it) != null }.map { "page:$it" }.filter { it != slot.id }.map { id ->
            ShelfMenuRow(stringResource(dockPageLabel(dockPage(id).orEmpty())), checked = id in chosen) { DockPrefs.togglePopout(ctx, slot.id, id) }
        }
        val apps = s.androidApps.filter { appDockId(it.packageName, it.className) != slot.id }.sortedBy { it.label.lowercase() }.map { app ->
            val id = appDockId(app.packageName, app.className)
            ShelfMenuRow(app.label, checked = id in chosen) { DockPrefs.togglePopout(ctx, slot.id, id) }
        }
        ShelfMenu(stringResource(R.string.home_dock_popout_title, slot.label), pages + apps, confirm = stringResource(R.string.home_dock_done)) { popoutFor = null }
    }
    val menuEntry = itemMenu?.let { target -> entries.firstOrNull { it.key == target.key } }
    LaunchedEffect(menuEntry, itemMenu) { if (menuEntry == null) itemMenu = null }
    menuEntry?.let { e ->
        val favorite = e.favoriteKey in LibraryFavorites.keys
        val mode = if (com.droiddeck.launcher.core.RedmagicPerformance.supported(ctx)) modeTarget(e, AndroidRoms.installed, AndroidRoms.gameChosen, AndroidRoms.chosen) else null
        ShelfMenu(
            e.title,
            listOfNotNull(
                ShelfMenuRow(stringResource(R.string.home_shelf_artwork), icon = Icons.Outlined.PhotoLibrary) { artFor = e },
                ShelfMenuRow(stringResource(R.string.home_shelf_rename_item), icon = Icons.Outlined.Edit) { renaming = e },
                ShelfMenuRow(stringResource(if (favorite) R.string.fm_favorite_remove else R.string.fm_favorite_add),
                    icon = if (favorite) Icons.Outlined.Star else Icons.Outlined.StarBorder) { itemMenu = null; LibraryFavorites.toggle(ctx, e.favoriteKey) },
                mode?.let { t -> ShelfMenuRow(stringResource(R.string.redmagic_perf_title), icon = Icons.Outlined.Speed) { modeFor = t } },
                pointerRow(e.app),
                ShelfMenuRow(stringResource(R.string.home_shelf_open_library), icon = Icons.AutoMirrored.Outlined.OpenInNew) { itemMenu = null; ShelfState.leave(e.detailKey) },
            ),
        ) { itemMenu = null }
    }
    modeFor?.let { t -> RedmagicModeDialog(t, s.adbPaired) { modeFor = null } }
    artFor?.let { e -> ShelfArtChooser(e) { artFor = null } }
    renaming?.let { e ->
        ShelfRenameDialog(e.title, renamed = e.key in entryNames, onSave = { name ->
            renaming = null
            EntryNames.set(ctx, e.key, name)
            ShelfArt.renamed(ctx, e.key)
            com.droiddeck.launcher.frontend.LibraryArt.renamed(ctx, e.key)
        }) { renaming = null }
    }
}

@Composable
private fun ShelfRenameDialog(current: String, renamed: Boolean, onSave: (String?) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(current) }
    val field = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { field.requestFocus() } }
    fun back() {
        ShelfSounds.play(ShelfCue.BACK)
        onDismiss()
    }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = ::back,
        modifier = Modifier.trackShelfInput().controllerBack(::back),
        title = { Text(stringResource(R.string.home_shelf_rename)) },
        text = {
            androidx.compose.foundation.layout.Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
            ) {
                androidx.compose.material3.OutlinedTextField(
                    text, { text = it }, singleLine = true,
                    modifier = Modifier.fillMaxWidth().focusRequester(field).focusGlide(),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { onSave(text) }),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Done),
                )
                if (renamed) androidx.compose.material3.TextButton(onClick = { onSave(null) }, modifier = Modifier.focusGlide(androidx.compose.foundation.shape.CircleShape)) {
                    Text(stringResource(R.string.home_shelf_rename_reset))
                }
            }
        },
        confirmButton = {
            androidx.compose.material3.TextButton(onClick = { onSave(text) }, enabled = text.isNotBlank(), modifier = Modifier.focusGlide(androidx.compose.foundation.shape.CircleShape)) {
                Text(stringResource(R.string.home_shelf_rename_save))
            }
        },
        dismissButton = {
            androidx.compose.material3.TextButton(onClick = onDismiss, modifier = Modifier.focusGlide(androidx.compose.foundation.shape.CircleShape)) {
                Text(stringResource(R.string.common_cancel))
            }
        },
    )
}

@Composable
private fun ShelfArtChooser(e: LibraryEntry, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val steamAppId = e.game?.takeIf { com.droiddeck.launcher.frontend.Library.fromSteamClient(it) }?.appId
    val target = remember(e.key) {
        ArtTarget(
            e.title,
            { c, _ -> ShelfArt.chosenRef(c, e.key) },
            { c, _ -> ShelfArt.choices(c, e.key, e.title, steamAppId) },
            { c, _, option -> ShelfArt.set(c, e.key, option) },
            { c, _ -> ShelfArt.reset(c, e.key) },
            { _ -> null },
            { _, _ -> false },
        )
    }
    val slot = com.droiddeck.launcher.frontend.AddedGameArt.Slot.ICON
    val file = remember(e.key, ShelfArt.version) { ShelfArt.chosen(ctx, e.key) }
    DisposableEffect(Unit) {
        ShelfArt.hold()
        onDispose { ShelfArt.release() }
    }
    ArtChooserDialog(
        target, slot, com.droiddeck.launcher.frontend.AddedGameArt.SlotState(slot, file, com.droiddeck.launcher.frontend.AddedGameArt.SGDB, file != null),
        onBack = onClose, onCloseAll = onClose,
    ) {}
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun ShelfMenuFocus(first: FocusRequester) {
    val input = LocalInputModeManager.current
    LaunchedEffect(first) {
        // Android keeps touch mode through gamepad button presses.
        input.requestInputMode(InputMode.Keyboard)
        focusSoon { first }
    }
}

@Composable
internal fun ShelfTile(e: LibraryEntry, size: Dp, focused: Boolean, modifier: Modifier) {
    val ctx = LocalContext.current
    val cover = remember(e.key, e.app, e.rom, e.deck, e.pin, e.game, e.item) { entryArt(ctx, e, tall = true) }
    val art = ShelfArt.square(ctx, e.key) ?: cover
    val shape = RoundedCornerShape(size * 0.12f)
    Box(
        modifier.size(size)
            .shelfHighlight(focused, shape, width = size * 0.022f, fill = Color.Transparent)
            .clip(shape).background(SHELF_SURFACE)
            .semantics { contentDescription = e.title },
    ) {
        when (art) {
            null -> Text(
                e.title, color = Color.White.copy(alpha = 0.85f), fontWeight = FontWeight.Bold, fontSize = (size.value * 0.1f).sp,
                textAlign = TextAlign.Center, lineHeight = (size.value * 0.12f).sp,
                modifier = Modifier.align(Alignment.Center).padding(size * 0.1f),
            )
            is Bitmap -> AsyncImage(model = art, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.align(Alignment.Center).size(size * 0.62f))
            else -> AsyncImage(
                model = art, contentDescription = null, contentScale = ContentScale.Crop,
                alignment = androidx.compose.ui.BiasAlignment(0f, -0.1f), modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

private enum class DockGlyph { LIBRARY, STORES, APPS, SETTINGS, STEAM, DESKTOP, TERMINAL }

// A page with no glyph is not shown or offered: Dev Harness follows its rail tab, so switching the tab off
// hides it from the dock and pop-outs without forgetting where it was.
private fun dockPageGlyph(page: String): DockGlyph? = when (page) {
    "games" -> DockGlyph.LIBRARY
    "stores" -> DockGlyph.STORES
    AppUiPrefs.HOME_PAGE_APPS -> DockGlyph.APPS
    "setup" -> DockGlyph.SETTINGS
    "steam" -> DockGlyph.STEAM
    DockPrefs.DESKTOP -> DockGlyph.DESKTOP
    DockPrefs.AGENT -> DockGlyph.TERMINAL.takeIf { com.droiddeck.launcher.agent.AgentTab.shown }
    else -> null
}

private fun dockPageLabel(page: String): Int = when (page) {
    "games" -> R.string.rail_games
    "stores" -> R.string.rail_stores
    AppUiPrefs.HOME_PAGE_APPS -> R.string.rail_apps
    "setup" -> R.string.rail_setup
    DockPrefs.AGENT -> R.string.rail_agent
    DockPrefs.DESKTOP -> R.string.rail_desktop
    else -> R.string.rail_steam
}

private class DockSlot(val id: String, val label: String, val glyph: DockGlyph?, val app: HomeApp.LaunchableApp?, val icon: Bitmap?, val iconApp: HomeApp.LaunchableApp)

private fun dockResolvable(id: String, apps: List<HomeApp.LaunchableApp>): Boolean {
    val component = dockApp(id)
    return dockPage(id)?.let { dockPageGlyph(it) != null } ?: (component != null && apps.any { it.packageName == component.first && it.className == component.second })
}

@Composable
private fun rememberDockSlot(id: String, s: FrontEndState): DockSlot? {
    val page = dockPage(id)
    val component = dockApp(id)
    val name = DockPrefs.names[id]
    if (page != null) {
        val glyph = dockPageGlyph(page) ?: return null
        val label = stringResource(dockPageLabel(page))
        val iconApp = remember(page, label) { pageIconApp(page, label) }
        return DockSlot(id, name ?: label, glyph, null, rememberPageIcon(iconApp.key), iconApp)
    }
    if (component == null) return null
    val app = s.androidApps.firstOrNull { it.packageName == component.first && it.className == component.second } ?: return null
    return DockSlot(id, name ?: app.label, null, app, app.icon, app)
}

@Composable
private fun rememberPageIcon(key: String): Bitmap? {
    val ctx = LocalContext.current
    val choice = HomeIcons.overrides[key]
    val px = with(androidx.compose.ui.platform.LocalDensity.current) { 48.dp.roundToPx() }
    val icon by androidx.compose.runtime.produceState<Bitmap?>(null, choice) {
        value = choice?.let { c ->
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { com.droiddeck.launcher.IconPack.drawable(ctx, c.pack, c.drawable, ctx.resources.displayMetrics.densityDpi)?.toBitmap(px, px) }.getOrNull()
            }
        }
    }
    return icon
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun DockItem(
    glyph: DockGlyph?, icon: Bitmap?, label: String, focused: Boolean, size: Dp, step: Float,
    onMenu: () -> Unit, onPopout: (() -> Unit)?, onDragStep: (Int) -> Unit,
    anchored: @Composable () -> Unit = {}, onClick: () -> Unit,
) {
    val density = androidx.compose.ui.platform.LocalDensity.current
    val swipe = with(density) { 40.dp.toPx() }
    val slop = with(density) { 12.dp.toPx() }
    var drag by remember { mutableStateOf(0f) }
    val scale by animateFloatAsState(
        if (focused && shelfFocusVisible() || drag != 0f) 1.1f else 1f,
        if (Motion.scale == 0f) androidx.compose.animation.core.snap<Float>() else androidx.compose.animation.core.spring<Float>(), label = "shelfDock",
    )
    val popout by androidx.compose.runtime.rememberUpdatedState(onPopout)
    val moved by androidx.compose.runtime.rememberUpdatedState(onDragStep)
    val shape = RoundedCornerShape(size * 0.26f)
    Box(
        Modifier.size(size).zIndex(if (drag != 0f) 2f else 0f).graphicsLayer { scaleX = scale; scaleY = scale; translationX = drag }
            .shelfHighlight(focused, shape, dragging = drag != 0f)
            .clip(shape)
            .semantics { contentDescription = label }
            .focusProperties { canFocus = false }
            .pointerInput(step) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var dx = 0f
                    var dy = 0f
                    var steps = 0
                    var mode = 0
                    while (true) {
                        val change = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                        val d = change.positionChange()
                        dx += d.x
                        dy += d.y
                        if (mode == 0 && (kotlin.math.abs(dx) > slop || kotlin.math.abs(dy) > slop)) {
                            mode = if (kotlin.math.abs(dx) > kotlin.math.abs(dy)) 1 else (if (popout != null) 2 else 3)
                        }
                        if (mode == 1) {
                            change.consume()
                            val rest = dx - steps * step
                            if (rest > step / 2) { steps++; moved.invoke(1) } else if (rest < -step / 2) { steps--; moved.invoke(-1) }
                            drag = dx - steps * step
                        } else if (mode != 0) change.consume()
                        if (!change.pressed) break
                    }
                    if (mode == 2 && dy < -swipe) popout?.invoke()
                    drag = 0f
                }
            }
            .combinedClickable(role = Role.Button, onClick = onClick, onLongClick = onMenu),
        contentAlignment = Alignment.Center,
    ) {
        DockIcon(icon, glyph, (size * 0.8f).coerceAtLeast(40.dp))
        if (onPopout != null) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 2.dp).size(size * 0.075f).background(Color(0xFFEDEDED), androidx.compose.foundation.shape.CircleShape))
        anchored()
    }
}

private class AboveAnchor(private val gap: Int, private val margin: Int) : androidx.compose.ui.window.PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: androidx.compose.ui.unit.IntRect, windowSize: androidx.compose.ui.unit.IntSize,
        layoutDirection: androidx.compose.ui.unit.LayoutDirection, popupContentSize: androidx.compose.ui.unit.IntSize,
    ): androidx.compose.ui.unit.IntOffset {
        val maxX = (windowSize.width - popupContentSize.width - margin).coerceAtLeast(margin)
        val x = (anchorBounds.center.x - popupContentSize.width / 2).coerceIn(margin, maxX)
        val y = (anchorBounds.top - popupContentSize.height - gap).coerceAtLeast(margin)
        return androidx.compose.ui.unit.IntOffset(x, y)
    }
}

// Niagara-style: a card above the dock item; its header opens the item itself.
@Composable
private fun DockPopout(
    slot: DockSlot, inside: List<String>, s: FrontEndState,
    onHeader: () -> Unit, onRow: (DockSlot) -> Unit, onRowMenu: (DockSlot) -> Unit, onSettings: () -> Unit, onDismiss: () -> Unit,
) {
    val density = androidx.compose.ui.platform.LocalDensity.current
    val provider = remember(density) { with(density) { AboveAnchor(12.dp.roundToPx(), 16.dp.roundToPx()) } }
    val first = remember { FocusRequester() }
    fun back() {
        ShelfSounds.play(ShelfCue.BACK)
        onDismiss()
    }
    androidx.compose.ui.window.Popup(
        popupPositionProvider = provider, onDismissRequest = ::back,
        properties = androidx.compose.ui.window.PopupProperties(focusable = true),
    ) {
        ShelfMenuFocus(first)
        androidx.compose.foundation.layout.Column(
            Modifier.trackShelfInput().width(340.dp).heightIn(max = 420.dp).clip(RoundedCornerShape(24.dp)).background(SHELF_SURFACE)
                .onPreviewKeyEvent { event ->
                    val code = event.nativeKeyEvent.keyCode
                    val action = shelfCommand(code, dock = true)
                    val handled = action == ShelfCommand.BACK || action == ShelfCommand.SHORTCUTS || action == ShelfCommand.SETTINGS
                    if (handled && event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) {
                        if (action == ShelfCommand.SETTINGS) onSettings() else back()
                    }
                    handled
                }
                .verticalScroll(rememberScrollState()).padding(top = 10.dp, bottom = 6.dp),
        ) {
            PopoutRow(slot.icon, slot.glyph, slot.label, header = true, focus = Modifier.focusRequester(first), onMenu = null, onClick = onHeader)
            val ctx = LocalContext.current
            inside.forEachIndexed { index, id ->
                key(id) {
                    val row = rememberDockSlot(id, s)
                    if (row != null) PopoutRow(
                        row.icon, row.glyph, row.label, header = false, focus = Modifier, onMenu = { onRowMenu(row) },
                        index = index, count = inside.size,
                        onMove = { target -> DockPrefs.moveInPopout(ctx, slot.id, id, target, inside) },
                    ) { onRow(row) }
                }
            }
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun PopoutRow(
    icon: Bitmap?, glyph: DockGlyph?, label: String, header: Boolean, focus: Modifier, onMenu: (() -> Unit)?,
    index: Int = 0, count: Int = 1, onMove: (Int) -> Unit = {}, onClick: () -> Unit,
) {
    val input = LocalShelfInput.current
    val bring = remember { BringIntoViewRequester() }
    var drag by remember { mutableStateOf<Float?>(null) }
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(16.dp)
    LaunchedEffect(index) { if (focused && drag == null) bring.bringIntoView() }
    Row(
        Modifier.fillMaxWidth().bringIntoViewRequester(bring)
            .zIndex(if (drag != null) 1f else 0f).graphicsLayer { translationY = drag ?: 0f }
            .padding(horizontal = 10.dp, vertical = 2.dp)
            .shelfHighlight(focused, shape, dragging = drag != null,
                fill = if (drag != null) Color(0xFF303030) else Color.White.copy(alpha = 0.08f))
            .clip(shape).then(focus)
            .onFocusChanged {
                focused = it.isFocused
                if (focused) ShelfSounds.play(input?.focusArrived())
            }
            .combinedClickable(role = Role.Button, onClick = onClick, onLongClick = onMenu)
            .then(if (onMenu != null) Modifier.menuKey(onMenu) else Modifier)
            .controllerConfirm(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = if (header) 8.dp else 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        val size = if (header) 28.dp else 40.dp
        DockIcon(icon, glyph, size)
        Text(label, modifier = Modifier.weight(1f, fill = !header), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            color = Color.White, fontSize = if (header) 17.sp else 18.sp, fontWeight = if (header) FontWeight.Bold else FontWeight.Medium)
        if (count > 1) PopoutHandle(index, count, onMove) { drag = it }
        if (header) Text("\u2197", color = Color.White.copy(alpha = 0.7f), fontSize = 16.sp)
    }
}

@Composable
private fun PopoutHandle(index: Int, count: Int, onMove: (Int) -> Unit, onDrag: (Float?) -> Unit) {
    val currentIndex by rememberUpdatedState(index)
    val move by rememberUpdatedState(onMove)
    Icon(
        Icons.Filled.DragHandle, null, tint = Color.White.copy(alpha = 0.6f),
        modifier = Modifier.size(40.dp).pointerInput(count) {
            val step = 64.dp.toPx()
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                val start = currentIndex
                var at = start
                var travel = 0f
                onDrag(0f)
                try {
                    while (true) {
                        val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                        val dy = change.positionChange().y
                        change.consume()
                        if (!change.pressed) break
                        travel = (travel + dy).coerceIn(-start * step, (count - 1 - start) * step)
                        val target = start + (travel / step).roundToInt()
                        if (target != at) move(target)
                        at = target
                        onDrag(travel - (at - start) * step)
                    }
                } finally {
                    onDrag(null)
                }
            }
        }.padding(8.dp),
    )
}

@Composable
private fun DockIcon(icon: Bitmap?, glyph: DockGlyph?, size: Dp) {
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        if (icon != null) {
            androidx.compose.foundation.Image(icon.asImageBitmap(), contentDescription = null, modifier = Modifier.fillMaxSize())
        } else if (glyph != null) {
            // Lines artwork occupies about 62% of its bitmap. Glyph widths use the 48-unit canvas.
            val width = when (glyph) {
                DockGlyph.APPS -> 43f
                DockGlyph.LIBRARY -> 40.5f
                DockGlyph.SETTINGS -> 39f
                DockGlyph.STORES -> 31f
                DockGlyph.STEAM -> 34f
                DockGlyph.DESKTOP, DockGlyph.TERMINAL -> 37.4f
            }
            Box(Modifier.size(size * (0.62f * 48f / width)).drawBehind { drawGlyph(glyph, Color.White) })
        }
    }
}

private fun DrawScope.drawGlyph(glyph: DockGlyph, color: Color) {
    val u = size.minDimension / 48f
    val stroke = Stroke(width = (if (glyph == DockGlyph.DESKTOP || glyph == DockGlyph.TERMINAL) 1.42f else 1.32f) * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
    fun p(x: Float, y: Float) = Offset(x * u, y * u)
    fun circle(x: Float, y: Float, r: Float) = drawCircle(color, r * u, p(x, y), style = stroke)
    fun line(x1: Float, y1: Float, x2: Float, y2: Float) = drawLine(color, p(x1, y1), p(x2, y2), stroke.width, StrokeCap.Round)
    when (glyph) {
        DockGlyph.LIBRARY -> {
            drawRect(color, p(5f, 6.6f), Size(8f * u, 34.8f * u), style = stroke)
            drawRect(color, p(18.2f, 6.6f), Size(7f * u, 34.8f * u), style = stroke)
            drawPath(Path().apply {
                moveTo(29.2f * u, 8f * u)
                lineTo(37f * u, 6.2f * u)
                lineTo(44.2f * u, 39.4f * u)
                lineTo(36.4f * u, 41.2f * u)
                close()
            }, color, style = stroke)
        }
        DockGlyph.STORES -> {
            drawPath(Path().apply { moveTo(9f * u, 14f * u); lineTo(39f * u, 14f * u); lineTo(36f * u, 40f * u); lineTo(12f * u, 40f * u); close() }, color, style = stroke)
            drawArc(color, 180f, 180f, false, p(17f, 7f), Size(14f * u, 14f * u), style = stroke)
            line(17f, 14f, 17f, 18f); line(31f, 14f, 31f, 18f)
        }
        DockGlyph.APPS -> { circle(12.5f, 12.5f, 9.3f); circle(35.5f, 12.5f, 9.3f); circle(12.5f, 35.5f, 9.3f); circle(35.5f, 35.5f, 9.3f) }
        DockGlyph.SETTINGS -> {
            circle(24f, 24f, 6f)
            line(24f, 5f, 24f, 11f); line(24f, 37f, 24f, 43f); line(5f, 24f, 11f, 24f); line(37f, 24f, 43f, 24f)
            line(10.6f, 10.6f, 14.8f, 14.8f); line(33.2f, 33.2f, 37.4f, 37.4f); line(10.6f, 37.4f, 14.8f, 33.2f); line(33.2f, 14.8f, 37.4f, 10.6f)
        }
        DockGlyph.TERMINAL -> {
            drawRoundRect(color, p(6f, 9f), Size(36f * u, 30f * u), CornerRadius(6f * u), style = stroke)
            line(13f, 18f, 19f, 24f); line(19f, 24f, 13f, 30f)
            line(23f, 31f, 33f, 31f)
        }
        DockGlyph.DESKTOP -> {
            drawRoundRect(color, p(6f, 8f), Size(36f * u, 24f * u), CornerRadius(4f * u), style = stroke)
            line(24f, 32f, 24f, 38f)
            line(16f, 40f, 32f, 40f)
        }
        DockGlyph.STEAM -> {
            line(10f, 34f, 22f, 26f)
            circle(31f, 20f, 9f)
            drawCircle(color, 3.5f * u, p(31f, 20f))
            circle(12f, 34f, 5f)
        }
    }
}

/** On a docked TV Android shows only a static image for the phone's live wallpaper, so the Shelf draws Drift itself or stays plain black. */
@Composable
private fun rememberShelfOnTv(): Boolean {
    val context = LocalContext.current
    val displayId = LocalView.current.display?.displayId ?: android.view.Display.DEFAULT_DISPLAY
    return remember(displayId, com.droiddeck.launcher.TvOutput.setting) { com.droiddeck.launcher.TvOutput.panelOnPhone(context, displayId) }
}

@Composable
private fun ShelfWallpaper() {
    val view = LocalView.current
    val activity = remember(view) { view.context.findActivity() }
    DisposableEffect(activity) {
        val window = activity?.window
        val background = window?.decorView?.background
        val format = window?.attributes?.format
        window?.setFormat(PixelFormat.TRANSLUCENT)
        window?.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER)
        window?.setBackgroundDrawable(ColorDrawable(android.graphics.Color.TRANSPARENT))
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER)
            window?.setBackgroundDrawable(background ?: ColorDrawable(android.graphics.Color.BLACK))
            if (format != null) window.setFormat(format)
        }
    }
}
