package com.droiddeck.launcher.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Typeface
import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.droiddeck.launcher.R
import com.droiddeck.launcher.core.KustomFeed
import com.droiddeck.launcher.runtime.LinuxRuntime
import java.io.File
import java.time.LocalTime

private val ONES = listOf(
    "", "ONE", "TWO", "THREE", "FOUR", "FIVE", "SIX", "SEVEN", "EIGHT", "NINE", "TEN", "ELEVEN", "TWELVE", "THIRTEEN",
    "FOURTEEN", "FIFTEEN", "SIXTEEN", "SEVENTEEN", "EIGHTEEN", "NINETEEN",
)
private val TENS = listOf("", "", "TWENTY", "THIRTY", "FORTY", "FIFTY", "SIXTY", "SEVENTY", "EIGHTY", "NINETY")
private const val WIDEST_MINUTE = "TWENTY SEVEN"
internal const val THIN_LINE = 1.12f

internal data class ClockWords(val period: String, val hour: String, val minute: String)

internal fun clockWords(hour: Int, minute: Int) = ClockWords(
    if (hour < 12) "AM" else "PM",
    ONES[(hour + 11) % 12 + 1],
    when {
        minute == 0 -> "O\u2019CLOCK"
        minute < 10 -> "OH ${ONES[minute]}"
        minute < 20 -> ONES[minute]
        else -> "${TENS[minute / 10]} ${ONES[minute % 10]}".trim()
    },
)

/** A number in the clock's words, up to ninety-nine. */
internal fun spelled(number: Int): String = when {
    number !in 1..99 -> "$number"
    number < 20 -> ONES[number]
    else -> "${TENS[number / 10]} ${ONES[number % 10]}".trim()
}

internal object ClockFont {
    private var loaded = false
    private var family: FontFamily? = null

    fun get(context: Context): FontFamily? {
        if (!loaded) {
            loaded = true
            val file = File(LinuxRuntime.rootDir(context), "root/.local/share/droiddeck/shelf-fonts/clock.ttf")
            if (file.isFile) family = runCatching { FontFamily(Typeface.createFromFile(file)) }
                .onFailure { Log.w("DashboardClock", "Font not loaded", it) }.getOrNull()
        }
        return family
    }
}

internal fun thinStyle(font: FontFamily?) = TextStyle(
    color = Color.White, fontFamily = font, fontWeight = if (font == null) FontWeight.Thin else FontWeight.Normal,
    shadow = Shadow(Color.Black, blurRadius = 10f),
)

/** The lettering a step heavier, for titles. */
internal fun strongStyle(font: FontFamily?) = thinStyle(font).copy(fontWeight = if (font == null) FontWeight.Light else FontWeight.Bold)

/** Thicker letters need a little more room between them. */
internal val SMALL_SPACING = 0.04.em

/** For lines too small to hold up thin. The font has one weight, so an outline wider than its strokes thickens them. */
@Composable
internal fun smallStyle(font: FontFamily?, size: TextUnit): TextStyle {
    if (font == null) return thinStyle(null).copy(fontWeight = FontWeight.Normal)
    val outline = with(LocalDensity.current) { size.toPx() } * 0.045f
    return thinStyle(font).copy(letterSpacing = SMALL_SPACING, drawStyle = Stroke(outline, join = StrokeJoin.Round))
}

/** A game's title in the Dashboard cards' lettering, or in [plain] without the font. */
@Composable
internal fun ShelfTitle(title: String, size: Float, plain: TextStyle, modifier: Modifier = Modifier, lines: Int = 1) {
    val context = LocalContext.current
    val font = remember { ClockFont.get(context) }
    Text(
        if (font == null) title else title.uppercase(), modifier, color = Color.White, fontSize = size.sp,
        style = if (font == null) plain else plain.copy(
            fontFamily = font, fontWeight = FontWeight.Bold, letterSpacing = 0.sp, lineHeight = (size * THIN_LINE).sp,
        ),
        maxLines = lines, overflow = TextOverflow.Ellipsis,
    )
}

@Composable
internal fun rememberMinute(): LocalTime {
    val context = LocalContext.current
    var now by remember { mutableStateOf(LocalTime.now()) }
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                now = LocalTime.now()
            }
        }
        val filter = IntentFilter(Intent.ACTION_TIME_TICK).apply {
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        now = LocalTime.now()
        onDispose { context.unregisterReceiver(receiver) }
    }
    return now
}

@Composable
internal fun DashboardClock(showGame: Boolean) {
    val context = LocalContext.current
    val now = rememberMinute()
    val words = clockWords(now.hour, now.minute)
    val game = if (showGame) KustomFeed.last(context)?.title?.uppercase() else null
    val font = remember { ClockFont.get(context) }
    val thin = thinStyle(font)
    val strong = strongStyle(font)
    BoxWithConstraints(Modifier.fillMaxSize().padding(12.dp)) {
        val measurer = rememberTextMeasurer()
        val density = LocalDensity.current
        val width = with(density) { maxWidth.toPx() }
        fun widthAt100(text: String) = measurer.measure(text, thin.copy(fontSize = 100.sp), softWrap = false, maxLines = 1).size.width
        // Sized for the widest minute, so the clock keeps one size all hour.
        val widest = remember(density, font) { widthAt100(WIDEST_MINUTE) }.coerceAtLeast(1)
        val byHeight = with(density) { maxHeight.toSp().value } / (THIN_LINE * if (game == null) 2.2f else 2.86f)
        val hour = minOf(byHeight, width / widest * 100f / 0.6f)
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center) {
            ClockLine(words.period, thin, (hour * 0.6f).sp)
            ClockLine(words.hour, strong, hour.sp)
            ClockLine(words.minute, thin, (hour * 0.6f).sp)
            if (game != null) {
                val name = remember(density, font, game) { widthAt100(game) }.coerceAtLeast(1)
                ClockLine(stringResource(R.string.dashboard_last_played).uppercase(), smallStyle(font, (hour * 0.28f).sp), (hour * 0.28f).sp)
                ClockLine(game, strong, minOf(hour * 0.38f, width / name * 97f).coerceAtLeast(hour * 0.24f).sp)
            }
        }
    }
}

@Composable
private fun ClockLine(text: String, style: TextStyle, size: TextUnit) {
    Text(text, style = style, fontSize = size, lineHeight = size * THIN_LINE, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
}
