package com.droiddeck.launcher.ui

import android.graphics.Typeface
import android.text.Spanned
import android.text.style.StyleSpan
import android.view.SurfaceView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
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
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.droiddeck.launcher.R
import com.droiddeck.launcher.files.clock
import com.droiddeck.launcher.playback.WatchFiles
import com.droiddeck.launcher.playback.WatchPlayer
import java.io.File
import kotlinx.coroutines.delay

private const val CONTROLS_MS = 3_500L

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
            detectTapGestures { if (controls && WatchPlayer.playing) controls = false else WatchPlayer.touch() }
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
        val screen = maxWidth / maxHeight
        val shape = WatchPlayer.aspect ?: (16f / 9f)
        AndroidView(
            { SurfaceView(it).also(WatchPlayer::attach) },
            Modifier.aspectRatio(shape, matchHeightConstraintsFirst = shape < screen).testTag("watch-video"),
            onRelease = WatchPlayer::detach,
        ) { it.keepScreenOn = playing }
        val problem = when {
            WatchPlayer.failed -> stringResource(R.string.watch_failed)
            else -> WatchPlayer.silent?.let { stringResource(R.string.watch_no_sound, it.substringAfter('/').uppercase()) }
        }
        if (problem != null) Text(
            problem, Modifier.align(Alignment.TopCenter).padding(top = unit * 80f), color = Color.White, fontSize = sized(unit * 34f), style = cueStyle,
        )
        if (WatchPlayer.buffering) CircularProgressIndicator(color = Color.White.copy(alpha = 0.8f), strokeWidth = 2.dp)
        AnimatedVisibility(controls, Modifier.align(Alignment.BottomCenter), enter = fadeIn(Motion.tw(120)), exit = fadeOut(Motion.tw(300))) {
            WatchControls(unit)
        }
        WatchCues(unit, Modifier.align(Alignment.BottomCenter).padding(bottom = unit * if (controls) 360f else 70f))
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
    val strong = strongStyle(font)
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
            text.uppercase(), style = if (size < SMALL_LINE) strong else thin, color = Color.White.copy(alpha = alpha), fontSize = sized(unit * size), lineHeight = sized(unit * size * THIN_LINE),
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
