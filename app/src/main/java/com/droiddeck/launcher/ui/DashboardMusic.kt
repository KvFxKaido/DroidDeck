package com.droiddeck.launcher.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import com.droiddeck.launcher.HomeApp
import com.droiddeck.launcher.R
import com.droiddeck.launcher.core.NowPlaying
import com.droiddeck.launcher.frontend.Library
import com.droiddeck.launcher.playback.SoundtrackController
import kotlinx.coroutines.delay

private val GUESTS = Regex("\\s*[(\\[]\\s*(?:feat\\.?|ft\\.?|featuring)\\s[^)\\]]*[)\\]]|\\s+(?:feat\\.|ft\\.|featuring\\s).*$", RegexOption.IGNORE_CASE)

/** "Worth Something (feat. Someone)" without the guests, which the card has no room for. */
internal fun songTitle(title: String): String = title.replace(GUESTS, "").trim().ifEmpty { title.trim() }

private const val WIDE = 16f / 9f

/** Album art is square. A video's picture is shown 16:9, which also cuts the black bars off YouTube's 4:3 ones. */
internal fun coverAspect(width: Float, height: Float): Float = if (width > height * 1.2f) WIDE else 1f

internal enum class MusicSource { SOUNDTRACK, APP }

/** What plays wins, DroidDeck's own player first. Between two paused ones the last that played stays. */
internal fun musicSource(own: Boolean?, app: Boolean?, last: MusicSource?): MusicSource? = when {
    own == true -> MusicSource.SOUNDTRACK
    app == true -> MusicSource.APP
    own != null && app != null -> last ?: MusicSource.SOUNDTRACK
    own != null -> MusicSource.SOUNDTRACK
    app != null -> MusicSource.APP
    else -> null
}

internal class Music(
    val title: String, val artist: String?, val playing: Boolean, val durationMs: Long, val app: HomeApp.LaunchableApp?, val cover: Any?,
    val position: () -> Long, val toggle: () -> Unit, val previous: () -> Unit, val next: () -> Unit,
    /** DroidDeck's own player, whose page is Soundtracks. */
    val own: Boolean = false,
) {
    val opens get() = own || app != null

    fun run(control: MusicControl) = when (control) {
        MusicControl.PREVIOUS -> previous()
        MusicControl.TOGGLE -> toggle()
        MusicControl.NEXT -> next()
    }

    fun label(control: MusicControl) = when (control) {
        MusicControl.PREVIOUS -> R.string.soundtracks_previous
        MusicControl.TOGGLE -> if (playing) R.string.soundtracks_pause else R.string.soundtracks_play
        MusicControl.NEXT -> R.string.soundtracks_next
    }
}

internal enum class MusicControl { PREVIOUS, TOGGLE, NEXT }

/** Where a direction leads inside the Music card, from its title (null) to its buttons. [leaves] means out of the card. */
internal class MusicStep(val control: MusicControl?, val leaves: Boolean = false)

internal fun musicStep(at: MusicControl?, direction: ShelfCommand): MusicStep = when {
    at == null -> if (direction == ShelfCommand.DOWN) MusicStep(MusicControl.TOGGLE) else MusicStep(null, leaves = true)
    direction == ShelfCommand.UP -> MusicStep(null)
    direction == ShelfCommand.LEFT && at != MusicControl.PREVIOUS -> MusicStep(MusicControl.entries[at.ordinal - 1])
    direction == ShelfCommand.RIGHT && at != MusicControl.NEXT -> MusicStep(MusicControl.entries[at.ordinal + 1])
    else -> MusicStep(null, leaves = true)
}

@Composable
internal fun rememberMusic(soundtracks: List<Library.SteamGame>, apps: List<HomeApp.LaunchableApp>, watching: Boolean): Music? {
    if (watching) WatchNowPlaying()
    val own = if (SoundtrackController.currentId != null) SoundtrackController.playing else null
    val track = NowPlaying.track
    var last by remember { mutableStateOf<MusicSource?>(null) }
    val source = musicSource(own, track?.playing, last)
    LaunchedEffect(source, own, track?.playing) {
        if (own == true || track?.playing == true) last = source
    }
    return when (source) {
        MusicSource.SOUNDTRACK -> soundtrackMusic(soundtracks)
        MusicSource.APP -> appMusic(apps)
        null -> null
    }
}

/** Follows what other apps play while the screen is up. */
@Composable
internal fun WatchNowPlaying() {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) {
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) { NowPlaying.watch(context) }
    }
}

/** What DroidDeck's own music player has loaded. */
@Composable
internal fun soundtrackMusic(soundtracks: List<Library.SteamGame>): Music? {
    if (SoundtrackController.currentId == null) return null
    val context = LocalContext.current
    val album = soundtracks.firstOrNull { SoundtrackController.belongs(it.gameFiles) }
    return Music(
        SoundtrackController.title.ifBlank { album?.name ?: stringResource(R.string.rail_soundtracks) },
        SoundtrackController.artist.ifBlank { album?.name.orEmpty() }.ifBlank { null },
        SoundtrackController.playing, SoundtrackController.durationMs, null, album?.art,
        SoundtrackController::position, SoundtrackController::toggleCurrent,
        { SoundtrackController.previous(context) }, { SoundtrackController.next(context) }, own = true,
    )
}

/** What another app has loaded. */
internal fun appMusic(apps: List<HomeApp.LaunchableApp>): Music? = NowPlaying.track?.let { t ->
    Music(
        t.title, t.artist.ifBlank { null }, t.playing, t.durationMs, apps.find { it.packageName == t.app }, NowPlaying.cover,
        { t.position(NowPlaying.now()) }, NowPlaying::toggle, NowPlaying::previous, NowPlaying::next,
    )
}

/** The song that plays, in the clock's lettering; without one, the way into Soundtracks. */
@Composable
internal fun DashboardMusic(music: Music?, s: FrontEndState, selected: Boolean, control: MusicControl? = null) {
    if (music == null) {
        val album = s.soundtracks.singleOrNull()
        val name = album?.name ?: stringResource(R.string.dashboard_albums, s.soundtracks.size)
        ThinCard(stringResource(R.string.rail_soundtracks), name, null, selected, cover = album?.art?.let { { size -> MusicCover(it, size) } })
        return
    }
    val aspect = rememberCoverAspect(music.cover)
    val state = stringResource(if (music.playing) R.string.dashboard_now_playing else R.string.dashboard_paused)
    ThinCard(
        if (selected && music.app != null) "$state \u00B7 ${music.app.label}" else state, songTitle(music.title), music.artist, selected,
        cover = music.cover?.let { { width -> MusicCover(it, width, aspect) } },
        footer = { MusicControls(music, control) }, coverAspect = aspect,
    )
}

/** Loads a picture that is only an address before the card is selected, so its shape is known when it slides in. */
@Composable
internal fun rememberCoverAspect(cover: Any?): Float {
    val context = LocalContext.current
    var aspect by remember(cover) { mutableStateOf((cover as? Bitmap)?.let { coverAspect(it.width.toFloat(), it.height.toFloat()) } ?: 1f) }
    LaunchedEffect(cover) {
        if (cover !is String) return@LaunchedEffect
        val picture = context.imageLoader.execute(ImageRequest.Builder(context).data(cover).build()).drawable ?: return@LaunchedEffect
        aspect = coverAspect(picture.intrinsicWidth.toFloat(), picture.intrinsicHeight.toFloat())
    }
    return aspect
}

@Composable
private fun MusicCover(model: Any, width: Dp, aspect: Float = 1f, edge: Boolean = true) {
    val height = width / aspect
    val shape = RoundedCornerShape(height * 0.12f)
    AsyncImage(model, null, Modifier.size(width, height).clip(shape).then(if (edge) Modifier.border(1.dp, COVER_EDGE, shape) else Modifier), contentScale = ContentScale.Crop)
}

private val PHONE_BAR = 56.dp

/** How much of the song has played, from 0 to 1. */
@Composable
internal fun rememberProgress(music: Music): Float {
    var at by remember { mutableLongStateOf(music.position()) }
    LaunchedEffect(music.title, music.playing, music.durationMs, music.position) {
        at = music.position()
        while (music.playing) {
            delay(1_000)
            at = music.position()
        }
    }
    return if (music.durationMs > 0) (at.toFloat() / music.durationMs).coerceIn(0f, 1f) else 0f
}

/** The song on the phone while the TV shows something else. Its buttons leave what is on the TV alone. */
@Composable
internal fun PhoneMusicBar(music: Music, modifier: Modifier = Modifier, open: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val signal = LocalPalette.current.signal
    val progress = rememberProgress(music)
    Box(modifier.height(PHONE_BAR).clip(RoundedCornerShape(16.dp)).background(colors.surface).testTag("phone-music")) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).height(PHONE_BAR).clickable(enabled = music.opens, onClickLabel = stringResource(R.string.shelf_open), onClick = open)
                    .testTag("phone-music-open"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                music.cover?.let { MusicCover(it, PHONE_BAR, edge = false) }
                Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                    Text(songTitle(music.title), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = colors.onBackground,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    music.artist?.let {
                        Text(it, fontSize = 13.sp, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            MusicButtons(music, PHONE_BAR, 20.dp, 1.8.dp)
        }
        Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(progress).height(2.dp).background(signal))
    }
}

@Composable
internal fun MusicButtons(music: Music, size: Dp, icon: Dp, line: Dp, selected: MusicControl? = null) {
    for (control in MusicControl.entries) {
        ControlButton(control, music.playing, stringResource(music.label(control)), size, icon, line, control == selected) { music.run(control) }
    }
}

@Composable
private fun MusicControls(music: Music, selected: MusicControl?) {
    val progress = rememberProgress(music)
    Row(Modifier.fillMaxWidth().height(FOOTER), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        Canvas(Modifier.weight(1f).height(8.dp)) {
            val y = size.height / 2
            drawLine(Color.White.copy(alpha = 0.3f), Offset(0f, y), Offset(size.width, y), 1.2.dp.toPx(), StrokeCap.Round)
            if (music.durationMs > 0) {
                val x = size.width * progress
                drawLine(Color.White, Offset(0f, y), Offset(x, y), 1.4.dp.toPx(), StrokeCap.Round)
                drawCircle(Color.White, 2.2.dp.toPx(), Offset(x, y))
            }
        }
        MusicButtons(music, FOOTER, 15.dp, 1.2.dp, selected)
    }
}

@Composable
internal fun ControlButton(
    control: MusicControl, playing: Boolean, label: String, size: Dp, icon: Dp, line: Dp, selected: Boolean, action: () -> Unit,
) {
    Box(
        Modifier.size(size).shelfHighlight(selected, CircleShape, width = 1.5.dp, fill = Color.White.copy(alpha = 0.12f)).clip(CircleShape).focusProperties { canFocus = false }.clickable(onClick = action)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(icon)) {
            val w = this.size.width
            val stroke = Stroke(line.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            fun line(x: Float) = drawLine(Color.White, Offset(x * w, 0.18f * w), Offset(x * w, 0.82f * w), stroke.width, StrokeCap.Round)
            fun arrow(from: Float, to: Float) = drawPath(
                Path().apply {
                    moveTo(from * w, 0.18f * w)
                    lineTo(to * w, 0.5f * w)
                    lineTo(from * w, 0.82f * w)
                    close()
                },
                Color.White, style = stroke,
            )
            when (control) {
                MusicControl.PREVIOUS -> { line(0.12f); arrow(0.85f, 0.32f) }
                MusicControl.NEXT -> { arrow(0.15f, 0.68f); line(0.88f) }
                MusicControl.TOGGLE -> if (playing) { line(0.34f); line(0.66f) } else arrow(0.24f, 0.84f)
            }
        }
    }
}
