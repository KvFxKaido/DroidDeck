package com.droiddeck.launcher.ui

import android.graphics.Typeface
import android.text.Spanned
import android.text.style.StyleSpan
import android.view.SurfaceView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import com.droiddeck.launcher.R
import com.droiddeck.launcher.files.clock
import com.droiddeck.launcher.playback.WatchChapters
import com.droiddeck.launcher.playback.WatchFiles
import com.droiddeck.launcher.playback.WatchFrame
import com.droiddeck.launcher.playback.WatchFrames
import com.droiddeck.launcher.playback.WatchNextUp
import com.droiddeck.launcher.playback.WatchPlayer
import com.droiddeck.launcher.playback.WatchProgress
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private const val CONTROLS_MS = 3_500L
private const val NEAR_MS = 40_000L

/** Shows the video player over everything else in the launcher while it is open. */
@Composable
internal fun WatchHost(onShown: (Boolean) -> Unit) {
    val changed by rememberUpdatedState(onShown)
    DisposableEffect(Unit) {
        WatchPlayer.hosts++
        onDispose { WatchPlayer.hosts-- }
    }
    if (!WatchPlayer.shown) return
    DisposableEffect(Unit) {
        changed(true)
        onDispose { changed(false) }
    }
    VeilRing()
    BackHandler { WatchPlayer.close() }
    WatchScreen()
}

@Composable
private fun WatchScreen() {
    var controls by remember { mutableStateOf(true) }
    val playing = WatchPlayer.playing
    val presses = WatchPlayer.presses
    LaunchedEffect(presses, playing) {
        controls = true
        if (!playing) return@LaunchedEffect
        delay(CONTROLS_MS)
        controls = false
    }
    BoxWithConstraints(
        Modifier.fillMaxSize().background(Color.Black).testTag("watch").pointerInput(Unit) {
            detectTapGestures { if (WatchPlayer.nextIn == null) if (controls && WatchPlayer.playing) controls = false else WatchPlayer.touch() }
        }.pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent()
                    if (event.type == PointerEventType.Move && event.changes.any { it.type == PointerType.Mouse }) WatchPlayer.touch()
                }
            }
        },
        contentAlignment = Alignment.Center,
    ) {
        val unit = minOf(maxHeight / 1080f, maxWidth / 1000f)
        val shape = WatchPlayer.aspect ?: (16f / 9f)
        val offered = WatchPlayer.nextIn != null
        val away by animateFloatAsState(if (offered) 1f else 0f, Motion.tw(420), label = "Watch credits")
        val side = unit * 80f + WindowInsets.displayCutout.asPaddingValues().calculateStartPadding(LocalLayoutDirection.current)
        val wide = minOf(maxWidth, maxHeight * shape)
        val small = minOf(unit * 300f * shape, unit * 460f)
        val width = lerp(wide, small, away)
        val place = Modifier.align(Alignment.TopStart)
            .offset(lerp((maxWidth - wide) / 2, side, away), lerp((maxHeight - wide / shape) / 2, unit * 66f, away)).size(width, width / shape)
        val picture = nextPicture()
        AnimatedVisibility(offered, enter = fadeIn(Motion.tw(420)), exit = ExitTransition.None) {
            WatchNextPicture(picture, this@BoxWithConstraints.maxWidth, this@BoxWithConstraints.maxHeight, side + small)
        }
        AndroidView({ SurfaceView(it).also(WatchPlayer::attach) }, place.testTag("watch-video"), onRelease = WatchPlayer::detach) { it.keepScreenOn = playing }
        if (away > 0f) Canvas(place) {
            // The video's own surface cannot be clipped, so its corners are painted over.
            val round = CornerRadius(20f * unit.toPx() * away)
            drawPath(Path().apply {
                fillType = PathFillType.EvenOdd
                addRect(size.toRect())
                addRoundRect(RoundRect(size.toRect(), round))
            }, Color.Black)
        }
        AnimatedVisibility(offered, Modifier.fillMaxSize(), enter = fadeIn(Motion.tw(420)), exit = ExitTransition.None) {
            WatchNextCard(unit, side, tall = this@BoxWithConstraints.maxHeight > this@BoxWithConstraints.maxWidth)
        }
        if (offered) Box(place.focusProperties { canFocus = false }.clickable(interactionSource = null, indication = null, onClick = WatchPlayer::watchCredits))
        val problem = when {
            WatchPlayer.failed -> stringResource(R.string.watch_failed)
            else -> WatchPlayer.silent?.let { stringResource(R.string.watch_no_sound, it.substringAfter('/').uppercase()) }
        }
        if (problem != null) Text(
            problem, Modifier.align(Alignment.TopCenter).padding(top = unit * 80f), color = Color.White, fontSize = sized(unit * 34f), style = cueStyle,
        )
        if (WatchPlayer.buffering) CircularProgressIndicator(color = Color.White.copy(alpha = 0.8f), strokeWidth = 2.dp)
        AnimatedVisibility(controls && !offered, Modifier.align(Alignment.BottomCenter), enter = fadeIn(Motion.tw(120)), exit = fadeOut(Motion.tw(300))) {
            WatchControls(unit)
        }
        if (!offered) WatchCues(unit, Modifier.align(Alignment.BottomCenter).padding(bottom = unit * if (controls) 360f else 70f))
    }
}

/** Offers the next episode once the credits start, and has its picture ready by then. */
@Composable
private fun nextPicture(): WatchFrame? {
    val context = LocalContext.current
    val path = WatchPlayer.id
    val next = WatchPlayer.next
    val length = WatchPlayer.durationMs
    var near by remember(path) { mutableStateOf(false) }
    LaunchedEffect(path, next, length) {
        if (path == null || next == null || length <= 0) return@LaunchedEffect
        val credits = withContext(Dispatchers.IO) { WatchChapters.credits(File(path), length) } ?: return@LaunchedEffect
        while (true) {
            near = WatchPlayer.position() > credits - NEAR_MS
            WatchPlayer.offerNext(path, credits)
            delay(200)
        }
    }
    var picture by remember(next) { mutableStateOf<WatchFrame?>(null) }
    LaunchedEffect(next, near) {
        if (near && next != null && picture == null) picture = WatchFrames.of(context, next, WatchProgress.of(context, next.path)?.resumeMs?.takeIf { it > 0L })
    }
    return picture
}

@Composable
private fun WatchNextPicture(picture: WatchFrame?, width: Dp, height: Dp, clear: Dp) = Box(Modifier.size(width, height)) {
    if (picture == null) return@Box
    if (height > width) {
        val down = width / picture.aspect
        AsyncImage(picture.file, null, Modifier.align(Alignment.BottomCenter).size(width, down), contentScale = ContentScale.Crop)
        Box(Modifier.align(Alignment.BottomCenter).size(width, down + 1.dp).background(Brush.verticalGradient(0f to Color.Black, 0.5f to Color.Transparent, 0.75f to Color.Transparent, 1f to Color.Black)))
    } else {
        val across = minOf(width, height * picture.aspect)
        val dark = ((clear - (width - across)) / across).coerceIn(0f, 0.5f)
        AsyncImage(picture.file, null, Modifier.align(Alignment.TopEnd).size(across, height), contentScale = ContentScale.Crop)
        Box(Modifier.align(Alignment.TopEnd).size(across + 1.dp, height).background(Brush.horizontalGradient(dark to Color.Black, dark + 0.45f to Color.Transparent)))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.65f), 0.22f to Color.Transparent, 0.7f to Color.Transparent, 1f to Color.Black)))
    }
}

@Composable
private fun WatchNextCard(unit: Dp, side: Dp, tall: Boolean) = Box(Modifier.fillMaxSize().testTag("watch-next")) {
    val file = WatchPlayer.next ?: return@Box
    val left = WatchPlayer.nextIn ?: return@Box
    val context = LocalContext.current
    val font = remember { ClockFont.get(context) }
    val thin = thinStyle(font)
    val episode = remember(file) { WatchFiles.parse(file.name) }
    val name = episodeName(episode)
    Column(Modifier.padding(start = side, top = unit * 440f).width(unit * 640f)) {
        val label = sized(unit * 30f)
        val soon = if (WatchPlayer.playing || WatchPlayer.buffering) stringResource(R.string.watch_next_in, spelled(((left + 999) / 1_000).toInt().coerceAtLeast(1))) else stringResource(R.string.watch_paused)
        Text(soon.uppercase(), style = smallStyle(font, label), color = Color.White.copy(alpha = 0.9f), fontSize = label, maxLines = 1)
        val big = sized(unit * if (name == null) 72f else 104f)
        Text((name ?: episode.title).uppercase(), Modifier.padding(top = unit * 14f, bottom = unit * 8f), style = thin, fontSize = big, lineHeight = big, maxLines = 3, overflow = TextOverflow.Ellipsis)
        val sub = sized(unit * 46f)
        if (name != null && episode.title.isNotBlank()) Text(episode.title.uppercase(), style = thin, fontSize = sub, lineHeight = sub * 1.25f, maxLines = 2, overflow = TextOverflow.Ellipsis)
        WatchLine(1f - left.toFloat() / WatchNextUp.COUNT_MS, unit, Modifier.padding(top = unit * 24f).width(unit * 400f))
    }
    val touch = !shelfFocusVisible()
    Row(
        Modifier.align(if (tall) Alignment.BottomEnd else Alignment.TopEnd).windowInsetsPadding(WindowInsets.displayCutout).padding(horizontal = unit * 60f, vertical = unit * 40f),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ShelfHint("X", if (WatchPlayer.playing) R.string.soundtracks_pause else R.string.soundtracks_play, WatchPlayer::toggle, keepLabel = touch)
        ShelfHint("Y", R.string.watch_credits, WatchPlayer::watchCredits, keepLabel = touch)
        ShelfHint("B", R.string.watch_back, WatchPlayer::close, keepLabel = touch)
        ShelfHint("A", R.string.watch_play_now, { WatchPlayer.step(1) }, keepLabel = touch)
    }
}

@Composable
internal fun sized(size: Dp) = with(LocalDensity.current) { size.toSp() }

private val cueStyle = TextStyle(shadow = Shadow(Color.Black, Offset(0f, 2f), blurRadius = 10f), fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)

@Composable
private fun WatchCues(unit: Dp, modifier: Modifier) {
    val cues = WatchPlayer.cues.cues
    if (cues.isEmpty()) return
    Column(modifier.widthIn(max = unit * 1400f), horizontalAlignment = Alignment.CenterHorizontally) {
        cues.forEach { cue ->
            cue.text?.let { Text(cueText(it), color = Color.White, fontSize = sized(unit * 52f), lineHeight = sized(unit * 64f), style = cueStyle) }
        }
    }
}

private fun cueText(text: CharSequence): AnnotatedString {
    val slanted = (text as? Spanned)?.let { spanned ->
        spanned.getSpans(0, spanned.length, StyleSpan::class.java).filter { it.style and Typeface.ITALIC != 0 }.map {
            AnnotatedString.Range(SpanStyle(fontStyle = FontStyle.Italic), spanned.getSpanStart(it), spanned.getSpanEnd(it))
        }
    }.orEmpty()
    return AnnotatedString(text.toString(), slanted)
}

@Composable
private fun WatchControls(unit: Dp) {
    val context = LocalContext.current
    val font = remember { ClockFont.get(context) }
    val thin = thinStyle(font)
    val path = WatchPlayer.id
    val file = path?.let(::File)
    val episode = remember(path) { file?.let { WatchFiles.parse(it.name) } }
    val number = episode?.first?.let { first -> if (episode.last != null && episode.last > first) "$first\u2013${episode.last}" else "$first" }
    var at by remember { mutableLongStateOf(WatchPlayer.position()) }
    LaunchedEffect(path, WatchPlayer.playing, WatchPlayer.seekingTo) {
        while (true) {
            at = WatchPlayer.position()
            delay(500)
        }
    }
    val length = WatchPlayer.durationMs
    Column(
        Modifier.fillMaxWidth()
            .background(Brush.verticalGradient(0f to Color.Transparent, 0.45f to Color.Black.copy(alpha = 0.6f), 1f to Color.Black.copy(alpha = 0.9f)))
            .windowInsetsPadding(WindowInsets.displayCutout)
            .padding(start = unit * 80f, end = unit * 80f, top = unit * 140f, bottom = unit * 40f),
    ) {
        @Composable
        fun line(text: String, size: Float, alpha: Float) = Text(
            text.uppercase(), style = if (size < SMALL_LINE) smallStyle(font, sized(unit * size)) else thin, color = Color.White.copy(alpha = alpha), fontSize = sized(unit * size), lineHeight = sized(unit * size * THIN_LINE),
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        episode?.show?.let { line(it, 28f, 0.85f) }
        line(episode?.title.orEmpty(), 68f, 1f)
        if (number != null) line(listOfNotNull(file?.parentFile?.name, stringResource(R.string.watch_episode, number)).joinToString("  \u00B7  "), 32f, 0.85f)
        WatchBar(at, length, Modifier.fillMaxWidth().padding(top = unit * 10f).height(maxOf(unit * 44f, 28.dp)))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(unit * 12f)) {
            val size = maxOf(unit * 76f, 40.dp)
            val icon = size * 0.42f
            if (WatchPlayer.hasPrevious) ControlButton(MusicControl.PREVIOUS, false, stringResource(R.string.soundtracks_previous), size, icon, 1.4.dp, false) { WatchPlayer.step(-1) }
            ControlButton(
                MusicControl.TOGGLE, WatchPlayer.playing, stringResource(if (WatchPlayer.playing) R.string.soundtracks_pause else R.string.soundtracks_play),
                size, icon, 1.4.dp, false, WatchPlayer::toggle,
            )
            if (WatchPlayer.hasNext) ControlButton(MusicControl.NEXT, false, stringResource(R.string.soundtracks_next), size, icon, 1.4.dp, false) { WatchPlayer.step(1) }
            Text("${clock(at)} / ${clock(length)}", color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp, maxLines = 1)
            Spacer(Modifier.weight(1f))
            if (WatchPlayer.hasSubtitles) ShelfHint("X", WatchPlayer.subtitle ?: stringResource(R.string.watch_subtitles_off), WatchPlayer::cycleSubtitles)
            ShelfHint("B", R.string.watch_back, WatchPlayer::close)
        }
    }
}

@Composable
private fun WatchBar(at: Long, length: Long, modifier: Modifier) {
    val duration by rememberUpdatedState(length)
    Canvas(
        modifier.testTag("watch-bar").pointerInput(Unit) {
            detectTapGestures { WatchPlayer.seekTo((it.x / size.width * duration).toLong()) }
        }.pointerInput(Unit) {
            detectHorizontalDragGestures { change, _ ->
                change.consume()
                WatchPlayer.seekTo((change.position.x / size.width * duration).toLong())
            }
        },
    ) {
        val y = size.height / 2
        drawLine(Color.White.copy(alpha = 0.3f), Offset(0f, y), Offset(size.width, y), 2.dp.toPx(), StrokeCap.Round)
        if (length > 0) {
            val x = size.width * (at.toFloat() / length).coerceIn(0f, 1f)
            drawLine(Color.White, Offset(0f, y), Offset(x, y), 2.dp.toPx(), StrokeCap.Round)
            drawCircle(Color.White, 4.dp.toPx(), Offset(x, y))
        }
    }
}
