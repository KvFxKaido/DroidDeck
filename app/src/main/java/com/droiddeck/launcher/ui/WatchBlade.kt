package com.droiddeck.launcher.ui

import android.graphics.Bitmap
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.droiddeck.launcher.HomeApp
import com.droiddeck.launcher.R
import com.droiddeck.launcher.playback.WatchEpisode
import com.droiddeck.launcher.playback.WatchFiles
import com.droiddeck.launcher.playback.WatchFrame
import com.droiddeck.launcher.playback.WatchFrames
import com.droiddeck.launcher.playback.WatchNow
import com.droiddeck.launcher.playback.WatchPlayer
import com.droiddeck.launcher.playback.WatchProgress
import com.droiddeck.launcher.playback.WatchShow
import java.io.File
import kotlinx.coroutines.delay

/** What the page does with the keys the Shelf hands it. */
internal class WatchInput {
    var pageLocked by mutableStateOf(false)
    var command: ((ShelfCommand) -> Unit)? = null
    var menu: (() -> Unit)? = null
}

/** One word of the page's row: a show, an app, or DroidDeck's own music. */
internal class WatchEntry(
    val key: String, val label: String, val show: WatchShow? = null, val app: HomeApp.LaunchableApp? = null, val music: Music? = null,
)

private const val MUSIC_KEY = "music"
private val MUSIC_APPS = listOf("com.google.android.apps.youtube.music", "com.spotify.music")

/** Lines under this size, in the page's units, are drawn a step heavier. */
internal const val SMALL_LINE = 40f

internal fun showKey(show: WatchShow) = "show:${show.folder.path}"
internal fun appKey(packageName: String) = "app:$packageName"

/** "Avatar - The Last Airbender" is Avatar, unless another show would be too. */
internal fun showLabel(name: String, all: List<String>): String {
    val short = splitTitle(name).first
    return if (all.count { splitTitle(it).first.equals(short, ignoreCase = true) } > 1) name else short
}

/** F-Droid's build of SmartTube carries the store in its name. */
internal fun appWord(label: String) = label.removeSuffix(" F-Droid")

/** The page opens on what plays, or on the show last watched. */
internal fun watchLanding(playing: List<String>, recent: String?, keys: List<String>): String? =
    playing.firstOrNull { it in keys } ?: recent?.takeIf { it in keys } ?: keys.firstOrNull()

internal fun timeLeft(ms: Long): String {
    val minutes = ((ms + 30_000) / 60_000).toInt()
    fun count(number: Int, unit: String) = "${spelled(number)} $unit${if (number == 1) "" else "s"}"
    return when {
        minutes < 1 -> "Less than a minute left"
        minutes < 60 -> "${count(minutes, "minute")} left"
        minutes % 60 == 0 -> "${count(minutes / 60, "hour")} left"
        else -> "${count(minutes / 60, "hour")} ${count(minutes % 60, "minute")} left"
    }
}

@Composable
private fun episodeName(episode: WatchEpisode): String? {
    val first = episode.first ?: return null
    val last = episode.last ?: first
    return if (last > first) stringResource(R.string.watch_episodes_range, spelled(first), spelled(last)) else stringResource(R.string.watch_episode, spelled(first))
}

@Composable
private fun seasonName(show: WatchShow, file: File, episode: WatchEpisode): String? {
    val folder = file.parentFile
    return if (folder != null && folder != show.folder) splitTitle(folder.name).first
    else episode.season?.let { stringResource(R.string.watch_season, spelled(it)) }
}

/**
 * The Watch page: the shows on the phone and the apps that play, one word each, with the whole screen given to the selected one.
 * It lies over the pager's empty page and moves with it; [shift] is how far it is from being the page shown, from -1 to 1.
 */
@Composable
internal fun WatchBlade(
    s: FrontEndState, a: FrontEndActions, shows: List<WatchShow>, video: HomeApp.LaunchableApp?, input: WatchInput,
    onTv: Boolean, hintScale: Float, hintInset: Dp, shift: () -> Float, close: () -> Unit,
) {
    val context = LocalContext.current
    WatchNowPlaying()
    val track = appMusic(s.androidApps)
    val soundtrack = soundtrackMusic(s.soundtracks)
    val names = shows.map { it.name }
    val apps = remember(s.androidApps, video, track?.app) {
        val byPackage = s.androidApps.filter { !it.work }.associateBy { it.packageName }
        (listOfNotNull(video) + MUSIC_APPS.mapNotNull(byPackage::get) + listOfNotNull(track?.app)).distinctBy { it.packageName }
    }
    val entries = shows.map { WatchEntry(showKey(it), showLabel(it.name, names), show = it) } +
        apps.map { app -> WatchEntry(appKey(app.packageName), appWord(app.label), app = app, music = track?.takeIf { it.app?.packageName == app.packageName }) } +
        listOfNotNull(soundtrack?.let { WatchEntry(MUSIC_KEY, stringResource(R.string.rail_soundtracks), music = it) })
    val spots = WatchProgress.version
    val nows = remember(shows, spots) { shows.associate { show -> showKey(show) to show.now { WatchProgress.of(context, it.path) } } }
    val loaded = WatchPlayer.id?.let(::File)
    val playing = listOfNotNull(
        shows.firstOrNull { WatchPlayer.playing && loaded in it.episodes }?.let(::showKey),
        track?.takeIf { it.playing }?.app?.let { appKey(it.packageName) },
        MUSIC_KEY.takeIf { soundtrack?.playing == true },
    )
    var chosen by remember { mutableStateOf<String?>(null) }
    var control by remember { mutableStateOf<MusicControl?>(null) }
    var episodes by remember { mutableStateOf(false) }
    val recent = nows.filterValues { it.watchedAt > 0 }.maxByOrNull { it.value.watchedAt }?.key
    val current = entries.firstOrNull { it.key == chosen } ?: watchLanding(playing, recent, entries.map { it.key })?.let { key -> entries.first { it.key == key } }
    val now = current?.show?.let { show ->
        val kept = nows.getValue(showKey(show))
        loaded?.takeIf { it in show.episodes }?.let { WatchNow(it, WatchProgress.of(context, it.path), kept.watchedAt) } ?: kept
    }
    val inPlayer = now != null && now.file == loaded

    fun choose(entry: WatchEntry) {
        chosen = entry.key
        control = null
    }
    fun confirm() {
        val entry = current ?: return
        chosen = entry.key
        val button = control
        when {
            button != null && entry.music != null -> entry.music.run(button)
            entry.show != null && now != null -> WatchPlayer.open(context, now.file, entry.show.episodes)
            entry.music != null -> entry.music.toggle()
            entry.app != null -> a.onAndroidApp(entry.app, null)
        }
    }
    fun menu() {
        val entry = current ?: return
        chosen = entry.key
        when {
            entry.show != null -> episodes = true
            entry.app != null -> a.onAndroidApp(entry.app, null)
            else -> ShelfState.leave("soundtracks")
        }
    }
    fun command(action: ShelfCommand) {
        val entry = current ?: return
        val by = when (action) {
            ShelfCommand.LEFT -> -1
            ShelfCommand.RIGHT -> 1
            else -> 0
        }
        val at = control.takeIf { entry.music != null }
        when (action) {
            ShelfCommand.LEFT, ShelfCommand.RIGHT -> if (at != null) {
                MusicControl.entries.getOrNull(at.ordinal + by)?.let {
                    control = it
                    ShelfSounds.play(ShelfCue.MOVE)
                }
            } else entries.getOrNull(entries.indexOfFirst { it.key == entry.key } + by)?.let {
                choose(it)
                ShelfSounds.play(ShelfCue.MOVE)
            }
            ShelfCommand.UP -> if (entry.music != null && at == null) {
                control = MusicControl.TOGGLE
                ShelfSounds.play(ShelfCue.MOVE)
            }
            ShelfCommand.DOWN -> if (at != null) {
                control = null
                ShelfSounds.play(ShelfCue.MOVE)
            }
            ShelfCommand.SWITCH, ShelfCommand.SHORTCUTS -> if (inPlayer) WatchPlayer.toggle()
            ShelfCommand.CONFIRM -> confirm()
            ShelfCommand.BACK -> close()
            else -> Unit
        }
    }
    SideEffect {
        input.pageLocked = episodes
        input.command = ::command
        input.menu = ::menu
    }
    DisposableEffect(input) {
        onDispose {
            input.pageLocked = false
            input.command = null
            input.menu = null
        }
    }

    val insets = WindowInsets.safeDrawing.asPaddingValues()
    val direction = LocalLayoutDirection.current
    BoxWithConstraints(Modifier.fillMaxSize().testTag("watch-blade")) {
        val start = insets.calculateStartPadding(direction)
        val top = insets.calculateTopPadding()
        val fullWidth = maxWidth + start + insets.calculateEndPadding(direction)
        val fullHeight = maxHeight + top + insets.calculateBottomPadding()
        val tall = maxHeight > maxWidth
        val unit = when {
            onTv -> minOf(maxHeight / 1080f, maxWidth / 1920f)
            tall -> maxWidth / 720f
            else -> maxHeight / 760f
        }
        // Past the safe area on every side, whatever the cutout takes.
        Box(Modifier.wrapContentSize(Alignment.TopStart, unbounded = true).offset(-start, -top).size(fullWidth, fullHeight).graphicsLayer { alpha = 1f - kotlin.math.abs(shift()) }.background(Color.Black)) {
            WatchBackdrop(current, now, inPlayer && WatchPlayer.playing, fullWidth, fullHeight, tall, unit)
        }
        if (current == null) return@BoxWithConstraints
        val side = if (onTv) unit * 80f else maxOf(unit * 40f, 16.dp)
        val textWidth = if (tall) maxWidth - side * 2 else unit * if (onTv) 900f else 700f
        Column(
            Modifier.fillMaxSize().graphicsLayer { translationX = shift() * size.width }.padding(start = side, end = side, bottom = unit * if (onTv) 44f else 14f),
            verticalArrangement = Arrangement.Bottom,
        ) {
            WatchDetails(current, now, inPlayer, control, unit, textWidth)
            Spacer(Modifier.height(unit * if (onTv) 76f else 44f))
            WatchWords(entries, current, unit, Modifier.fillMaxWidth().height(maxOf(unit * 64f, 44.dp)), ::choose, ::confirm)
        }
        // Touch has no buttons to name, but still needs what they do.
        val touch = !shelfFocusVisible()
        ShelfScaled(hintScale, Modifier.align(Alignment.TopEnd).padding(end = hintInset).graphicsLayer { translationX = shift() * fullWidth.toPx() }) {
            Row(Modifier.height(SHELF_HINT_HEIGHT).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                if (!touch) ShelfHint("LB", R.string.shelf_games, close)
                if (inPlayer) ShelfHint("X", if (WatchPlayer.playing) R.string.soundtracks_pause else R.string.soundtracks_play, WatchPlayer::toggle, keepLabel = touch)
                if (current.show != null || current.music != null) ShelfHint(
                    "Y", when {
                        current.show != null -> R.string.watch_episodes
                        current.app != null -> R.string.watch_open_app
                        else -> R.string.rail_soundtracks
                    }, ::menu, keepLabel = touch,
                )
                if (!touch) ShelfHint("B", R.string.shelf_back, close)
                ShelfHint(
                    "A", when {
                        current.music != null -> if (current.music.playing) R.string.soundtracks_pause else R.string.soundtracks_play
                        current.app != null -> R.string.watch_open_app
                        inPlayer -> R.string.watch_show
                        (now?.resumeMs ?: 0L) > 0L -> R.string.watch_resume
                        else -> R.string.soundtracks_play
                    }, ::confirm, keepLabel = touch,
                )
            }
        }
    }
    val show = current?.show
    if (episodes && show != null && now != null) WatchEpisodes(show, now.file, { episodes = false }) { file ->
        episodes = false
        WatchPlayer.open(context, file, show.episodes)
    }
}

@Composable
private fun WatchEpisodes(show: WatchShow, at: File, dismiss: () -> Unit, open: (File) -> Unit) {
    val context = LocalContext.current
    val rows = remember(show, WatchProgress.version) {
        val parsed = show.episodes.map { WatchFiles.parse(it.name) }
        val seasons = parsed.mapNotNull { it.season }.distinct().size > 1
        show.episodes.mapIndexed { i, file ->
            val episode = parsed[i]
            val number = episode.first?.let { first ->
                val numbers = if (episode.last != null && episode.last > first) "$first\u2013${episode.last}" else "$first"
                if (seasons && episode.season != null) "${episode.season}\u00D7$numbers" else numbers
            }
            ShelfMenuRow(listOfNotNull(number, episode.title.ifBlank { null }).joinToString("  "), checked = WatchProgress.of(context, file.path)?.finished == true) { open(file) }
        }
    }
    ShelfMenu(show.name, rows, start = show.episodes.indexOf(at).coerceAtLeast(0), onDismiss = dismiss)
}

private sealed interface WatchArt {
    data class Frame(val frame: WatchFrame) : WatchArt
    data class Cover(val model: Any, val aspect: Float) : WatchArt
    data class Icon(val icon: Bitmap) : WatchArt
}

@Composable
private fun WatchBackdrop(current: WatchEntry?, now: WatchNow?, playing: Boolean, width: Dp, height: Dp, tall: Boolean, unit: Dp) {
    val context = LocalContext.current
    var frame by remember { mutableStateOf<Pair<String, WatchFrame>?>(null) }
    // Read once for each stop, so a video that plays on does not have its picture taken again and again.
    LaunchedEffect(now?.file, playing) {
        val file = now?.file ?: return@LaunchedEffect
        if (playing && frame?.first == file.path) return@LaunchedEffect
        WatchFrames.of(context, file, now.resumeMs.takeIf { it > 0L })?.let { frame = file.path to it }
    }
    val cover = current?.music?.cover
    val aspect = rememberCoverAspect(cover)
    val art = when {
        current == null -> null
        now != null -> frame?.takeIf { (path, _) -> path == now.file.path }?.let { WatchArt.Frame(it.second) }
        cover != null -> WatchArt.Cover(cover, aspect)
        else -> current.app?.icon?.let(WatchArt::Icon)
    }
    Crossfade(art, animationSpec = Motion.tw(260), label = "Watch art") { shown ->
        Box(Modifier.fillMaxSize()) {
            when (shown) {
                is WatchArt.Frame -> {
                    val across = if (tall) width else minOf(width, height * shown.frame.aspect)
                    val down = if (tall) width / shown.frame.aspect else height
                    AsyncImage(shown.frame.file, null, Modifier.align(Alignment.TopEnd).size(across, down), contentScale = ContentScale.Crop)
                    if (tall) Box(Modifier.align(Alignment.TopEnd).size(across, down + 1.dp).background(Brush.verticalGradient(0.45f to Color.Transparent, 1f to Color.Black)))
                    else Box(Modifier.align(Alignment.TopEnd).size(across + 1.dp, down).background(Brush.horizontalGradient(0f to Color.Black, 0.48f to Color.Transparent)))
                }
                is WatchArt.Cover -> {
                    AsyncImage(
                        shown.model, null, Modifier.fillMaxSize().blur(unit * 90f).graphicsLayer { alpha = 0.4f }, contentScale = ContentScale.Crop,
                    )
                    if (!tall) Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color.Black, 0.65f to Color.Transparent)))
                    val high = if (tall) minOf(width * 0.62f, height * 0.4f) / maxOf(1f, shown.aspect * 0.75f) else height * 0.52f / maxOf(1f, shown.aspect * 0.7f)
                    AsyncImage(
                        shown.model, null,
                        Modifier.align(if (tall) Alignment.TopCenter else Alignment.CenterEnd)
                            .padding(top = if (tall) height * 0.12f else 0.dp, end = if (tall) 0.dp else width * 0.08f)
                            .size(high * shown.aspect, high).clip(RoundedCornerShape(high * 0.06f)).border(1.dp, COVER_EDGE, RoundedCornerShape(high * 0.06f)),
                        contentScale = ContentScale.Crop,
                    )
                }
                is WatchArt.Icon -> Image(
                    shown.icon.asImageBitmap(), null,
                    Modifier.align(if (tall) Alignment.TopCenter else Alignment.CenterEnd)
                        .padding(top = if (tall) height * 0.18f else 0.dp, end = if (tall) 0.dp else width * 0.14f).size(minOf(width, height) * 0.3f),
                )
                null -> Unit
            }
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient((if (shown is WatchArt.Cover) 0.78f else 0.66f) to Color.Transparent, 0.89f to Color.Black.copy(alpha = 0.8f), 1f to Color.Black)))
            // The hints lie on the picture's brightest corner.
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.65f), 0.22f to Color.Transparent)))
        }
    }
}

@Composable
private fun WatchDetails(entry: WatchEntry, now: WatchNow?, inPlayer: Boolean, control: MusicControl?, unit: Dp, width: Dp) {
    val context = LocalContext.current
    val font = remember { ClockFont.get(context) }
    val thin = thinStyle(font)
    @Composable
    fun line(text: String, size: Float, alpha: Float = 1f) = Text(
        text.uppercase(), style = if (size < SMALL_LINE) smallStyle(font, sized(unit * size)) else thin, color = Color.White.copy(alpha = alpha), fontSize = sized(unit * size), lineHeight = sized(unit * size * 1.25f),
        maxLines = 1, overflow = TextOverflow.Ellipsis,
    )
    Column(Modifier.width(width)) {
        val music = entry.music
        when {
            entry.show != null && now != null -> {
                val episode = remember(now.file) { WatchFiles.parse(now.file.name) }
                val resume = now.resumeMs
                line(
                    stringResource(
                        when {
                            inPlayer -> if (WatchPlayer.playing) R.string.watch_playing else R.string.watch_paused
                            resume > 0L -> R.string.watch_last
                            now.watchedAt > 0L -> R.string.watch_next
                            else -> R.string.watch_first
                        },
                    ), 28f, 0.9f,
                )
                WatchTitle(entry.label, thin, unit * 150f, width)
                seasonName(entry.show, now.file, episode)?.let { line(it, 46f) }
                line(episodeName(episode) ?: episode.title, 46f)
                var at by remember(now.file, inPlayer) { mutableLongStateOf(if (inPlayer) WatchPlayer.position() else resume) }
                LaunchedEffect(now.file, inPlayer, WatchPlayer.playing, resume) {
                    at = if (inPlayer) WatchPlayer.position() else resume
                    while (inPlayer && WatchPlayer.playing) {
                        delay(1_000)
                        at = WatchPlayer.position()
                    }
                }
                val length = if (inPlayer && WatchPlayer.durationMs > 0) WatchPlayer.durationMs else now.spot?.durationMs ?: 0L
                if ((resume > 0L || inPlayer) && length > 0L) {
                    WatchLine(at.toFloat() / length, unit, Modifier.padding(top = unit * 26f).width(unit * 430f))
                    Spacer(Modifier.height(unit * 10f))
                    line(timeLeft(length - at), 30f, 0.85f)
                } else if (episode.first != null && episode.title.isNotBlank()) {
                    Spacer(Modifier.height(unit * 10f))
                    line(episode.title, 30f, 0.85f)
                }
            }
            music != null -> {
                line(stringResource(if (music.playing) R.string.watch_playing_in else R.string.watch_paused_in, entry.label), 28f, 0.9f)
                WatchTitle(songTitle(music.title), thin, unit * 104f, width)
                music.artist?.let { line(it, 46f, 0.8f) }
                if (music.durationMs > 0) WatchLine(rememberProgress(music), unit, Modifier.padding(top = unit * 26f).width(unit * 430f))
                Row(Modifier.padding(top = unit * 18f), horizontalArrangement = Arrangement.spacedBy(unit * 20f)) {
                    val size = maxOf(unit * 76f, 44.dp)
                    MusicButtons(music, size, size * 0.42f, 1.4.dp, control)
                }
            }
            else -> WatchTitle(entry.label, thin, unit * 130f, width)
        }
    }
}

@Composable
private fun WatchLine(progress: Float, unit: Dp, modifier: Modifier) {
    val at = progress.coerceIn(0f, 1f)
    Canvas(modifier.height(maxOf(unit * 12f, 6.dp))) {
        val y = size.height / 2
        val stroke = maxOf(unit * 3f, 1.4.dp).toPx()
        drawLine(Color.White.copy(alpha = 0.28f), Offset(0f, y), Offset(size.width, y), stroke, StrokeCap.Round)
        if (at > 0f) drawLine(Color.White, Offset(0f, y), Offset(size.width * at, y), stroke, StrokeCap.Round)
        drawCircle(Color.White, stroke * 1.9f, Offset(size.width * at, y))
    }
}

/** As big as [largest] on one line; a longer name takes two when that keeps it bigger. */
@Composable
private fun WatchTitle(name: String, style: TextStyle, largest: Dp, width: Dp) {
    val text = name.uppercase()
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val (size, lines) = remember(text, style, largest, width, density) {
        with(density) {
            val room = width.toPx()
            val most = largest.toSp().value
            fun fitting(part: String) = room / measurer.measure(part, style.copy(fontSize = 100.sp), softWrap = false, maxLines = 1).size.width.coerceAtLeast(1) * 97f
            val single = minOf(most, fitting(text))
            var double = minOf(most * 0.8f, text.split(' ').minOf(::fitting))
            while (double > single && measurer.measure(
                    text, style.copy(fontSize = double.sp, lineHeight = (double * THIN_LINE).sp), maxLines = 2, constraints = Constraints(maxWidth = room.toInt()),
                ).hasVisualOverflow
            ) double *= 0.94f
            if (single < most * 0.6f && double > single) double to 2 else single to 1
        }
    }
    Text(
        text, style = style, color = Color.White, fontSize = size.sp, lineHeight = (size * THIN_LINE).sp,
        maxLines = lines, softWrap = lines > 1, overflow = TextOverflow.Ellipsis,
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun WatchWords(entries: List<WatchEntry>, current: WatchEntry, unit: Dp, modifier: Modifier, choose: (WatchEntry) -> Unit, confirm: () -> Unit) {
    val context = LocalContext.current
    val style = smallStyle(remember { ClockFont.get(context) }, sized(unit * 34f))
    Row(modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
        entries.forEachIndexed { i, entry ->
            val selected = entry.key == current.key
            val bring = remember(entry.key) { BringIntoViewRequester() }
            LaunchedEffect(selected) { if (selected) bring.bringIntoView() }
            if (i > 0 && entry.show == null && entries[i - 1].show != null) {
                Box(Modifier.padding(end = unit * 58f).size(1.dp, unit * 34f).background(Color.White.copy(alpha = 0.33f)))
            }
            Box(
                Modifier.padding(end = unit * 58f).height(maxOf(unit * 64f, 44.dp)).bringIntoViewRequester(bring)
                    .focusProperties { canFocus = false }
                    .clickable(interactionSource = null, indication = null, role = Role.Tab) { if (selected) confirm() else choose(entry) }
                    .semantics { this.selected = selected }.testTag("watch-word:${entry.key}"),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    entry.label.uppercase(), style = style, fontSize = sized(unit * 34f), maxLines = 1, softWrap = false,
                    color = Color.White.copy(alpha = if (selected) 1f else 0.65f),
                    modifier = Modifier.drawBehind {
                        if (selected) drawLine(SHELF_RING, Offset(0f, size.height + 6.dp.toPx()), Offset(size.width, size.height + 6.dp.toPx()), 1.5.dp.toPx())
                    },
                )
            }
        }
    }
}
