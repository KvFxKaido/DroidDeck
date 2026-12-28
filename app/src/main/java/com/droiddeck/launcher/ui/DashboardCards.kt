package com.droiddeck.launcher.ui

import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.speech.RecognizerIntent
import android.text.format.DateUtils
import android.util.Log
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.droiddeck.launcher.R
import com.droiddeck.launcher.core.KustomFeed

private val TITLE_BREAK = Regex("\\s+[-\u2013\u2014]\\s+|:\\s+")
private val MARKS = Regex("[\u2122\u00AE\u00A9]")
private const val LABEL = 0.24f
private const val SUBTITLE = 0.45f
private const val MAX_LINES = 3
private const val SMALLEST = 12f
internal val FOOTER = 32.dp

/** "BlazBlue - Calamity Trigger" becomes a name and a subtitle, broken at the first dash or colon. */
internal fun splitTitle(title: String): Pair<String, String?> {
    val clean = title.replace(MARKS, "").replace(Regex("\\s+"), " ").trim()
    val at = TITLE_BREAK.find(clean) ?: return clean to null
    val name = clean.substring(0, at.range.first).trim()
    val rest = clean.substring(at.range.last + 1).trim()
    return if (name.isEmpty() || rest.isEmpty()) clean to null else name to rest
}

/** The last game in the clock's lettering. Its cover slides in while the card is selected with a controller. */
@Composable
internal fun DashboardLastPlayed(entry: LibraryEntry?, selected: Boolean) {
    val context = LocalContext.current
    val last = KustomFeed.last(context)
    val minute = rememberMinute()
    val ago = remember(last, minute) {
        last?.playedAt?.let { it * 1000 }?.takeIf { System.currentTimeMillis() - it >= DateUtils.MINUTE_IN_MILLIS }
            ?.let { DateUtils.getRelativeTimeSpanString(it, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString() }
    }
    val (name, subtitle) = last?.let { splitTitle(entry?.title ?: it.title) } ?: (stringResource(R.string.dashboard_nothing_played) to null)
    val label = stringResource(R.string.dashboard_last_played)
    ThinCard(
        if (selected && ago != null) "$label \u00B7 $ago" else label, name, subtitle, selected,
        cover = entry?.let { { size -> ShelfTile(it, size, false, Modifier) } },
    )
}

/** Three lines of the clock's lettering, with a cover that slides in beside them while [selected]. [coverAspect] is its width over its height. */
@Composable
internal fun ThinCard(
    label: String, name: String, subtitle: String?, selected: Boolean,
    cover: (@Composable (Dp) -> Unit)?, footer: (@Composable () -> Unit)? = null, coverAspect: Float = 1f,
) {
    val context = LocalContext.current
    val font = remember { ClockFont.get(context) }
    val thin = thinStyle(font)
    val strong = strongStyle(font)
    val shift by animateFloatAsState(if (selected && cover != null) 1f else 0f, Motion.tw(220), label = "Card cover")
    BoxWithConstraints(Modifier.fillMaxSize().padding(12.dp), contentAlignment = Alignment.CenterStart) {
        val side = minOf(maxHeight * coverAspect, maxWidth * if (coverAspect > 1f) 0.44f else 0.36f)
        val gap = side / coverAspect * 0.16f
        // The text keeps the size that fits beside the cover, so selecting the card moves it without resizing it.
        val room = if (cover == null) maxWidth else maxWidth - side - gap
        val measurer = rememberTextMeasurer()
        val density = LocalDensity.current
        val width = with(density) { room.toPx() }
        fun fitting(text: String, style: TextStyle) =
            width / measurer.measure(text, style.copy(fontSize = 100.sp), softWrap = false, maxLines = 1).size.width.coerceAtLeast(1) * 97f
        val textHeight = if (footer == null) maxHeight else maxHeight - FOOTER
        val byHeight = with(density) { textHeight.toSp().value } / (THIN_LINE * (1f + LABEL + if (subtitle == null) 0f else SUBTITLE))
        val big = name.uppercase()
        val small = subtitle?.uppercase()
        val (bigSize, lines) = remember(big, width, byHeight, density, font) {
            val oneLine = minOf(byHeight, fitting(big, strong))
            // Text breaks inside a word that is wider than its line, so no word may be.
            val longestWord = big.split(' ').minOf { fitting(it, strong) }
            val wrapped = (2..MAX_LINES).map { lines ->
                // Four percent under its share of the height, so rounding never drops the last line.
                var size = minOf(byHeight * 0.96f / lines, longestWord)
                while (size > minOf(byHeight * LABEL, SMALLEST) && measurer.measure(
                        big, strong.copy(fontSize = size.sp, lineHeight = (size * THIN_LINE).sp), maxLines = lines,
                        constraints = Constraints(maxWidth = width.toInt()),
                    ).hasVisualOverflow
                ) size *= 0.94f
                size to lines
            }
            wrapped.maxBy { it.first }.takeIf { oneLine < byHeight * 0.4f && it.first > oneLine } ?: (oneLine to 1)
        }
        val heading = label.uppercase()
        val headingFit = remember(heading, width, density, font) { fitting(heading, thin.copy(letterSpacing = SMALL_SPACING)) }
        val smallFit = remember(small, width, density, font) { small?.let { fitting(it, thin.copy(letterSpacing = SMALL_SPACING)) } ?: 0f }
        if (cover != null && shift > 0f) Box(
            Modifier.graphicsLayer {
                alpha = shift
                translationX = (shift - 1f) * side.toPx() * 0.25f
            },
        ) { cover(side) }
        Column(
            Modifier.width(room).graphicsLayer { translationX = shift * (side + gap).toPx() },
            verticalArrangement = Arrangement.Center,
        ) {
            val headingSize = minOf(byHeight * LABEL, maxOf(bigSize * 0.45f, SMALLEST), headingFit)
            ThinLine(heading, smallStyle(font, headingSize.sp), headingSize, 0.9f)
            ThinLine(big, strong, bigSize, lines = lines)
            if (small != null) {
                val smallSize = minOf(byHeight * SUBTITLE, bigSize * 0.62f, smallFit).coerceAtLeast(SMALLEST)
                ThinLine(small, smallStyle(font, smallSize.sp), smallSize)
            }
            footer?.invoke()
        }
    }
}

@Composable
internal fun ThinLine(text: String, style: TextStyle, size: Float, alpha: Float = 1f, lines: Int = 1) {
    Text(
        text, style = style, color = Color.White.copy(alpha = alpha), fontSize = size.sp, lineHeight = (size * THIN_LINE).sp,
        maxLines = lines, softWrap = lines > 1, overflow = TextOverflow.Ellipsis,
    )
}

/** A black bar that opens the phone's search. */
@Composable
internal fun DashboardSearch() {
    val context = LocalContext.current
    val font = remember { ClockFont.get(context) }
    val voice = stringResource(R.string.dashboard_voice_search)
    BoxWithConstraints(Modifier.fillMaxSize().padding(8.dp), contentAlignment = Alignment.Center) {
        val wide = maxWidth >= 190.dp
        Row(
            Modifier.fillMaxWidth().height(minOf(maxHeight, 60.dp)).background(Color.Black, CircleShape).padding(start = 18.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Canvas(Modifier.size(22.dp)) {
                val u = size.width / 24f
                drawCircle(Color.White, 6.5f * u, Offset(10.5f * u, 10.5f * u), style = Stroke(1.2.dp.toPx()))
                drawLine(Color.White, Offset(15.3f * u, 15.3f * u), Offset(21f * u, 21f * u), 1.2.dp.toPx(), StrokeCap.Round)
            }
            Box(Modifier.weight(1f).padding(start = 11.dp)) {
                if (wide) ThinLine(stringResource(R.string.dashboard_search).uppercase(), smallStyle(font, 18.sp), 18f, 0.85f)
            }
            Box(
                Modifier.fillMaxHeight().aspectRatio(1f).clip(CircleShape).focusProperties { canFocus = false }
                    .clickable { openSearch(context, voice = true) }.semantics { contentDescription = voice },
                contentAlignment = Alignment.Center,
            ) {
                Canvas(Modifier.size(22.dp)) {
                    val u = size.width / 24f
                    val stroke = Stroke(1.2.dp.toPx(), cap = StrokeCap.Round)
                    drawRoundRect(Color.White, Offset(9f * u, 3f * u), Size(6f * u, 11f * u), CornerRadius(3f * u), stroke)
                    drawArc(Color.White, 0f, 180f, false, Offset(5.5f * u, 5f * u), Size(13f * u, 13f * u), style = stroke)
                    drawLine(Color.White, Offset(12f * u, 18f * u), Offset(12f * u, 21f * u), stroke.width, StrokeCap.Round)
                }
            }
        }
    }
}

private const val GOOGLE = "com.google.android.googlequicksearchbox"

internal fun searchIntents(voice: Boolean): List<Intent> = if (voice) listOf(
    Intent(RecognizerIntent.ACTION_WEB_SEARCH).setPackage(GOOGLE),
    Intent(RecognizerIntent.ACTION_WEB_SEARCH),
    Intent(Intent.ACTION_VOICE_COMMAND),
) else listOf(
    Intent(SearchManager.INTENT_ACTION_GLOBAL_SEARCH).setPackage(GOOGLE),
    Intent(SearchManager.INTENT_ACTION_GLOBAL_SEARCH),
    Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, ""),
    Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com")),
)

/** Opens the first of the phone's searches that starts, Google's own ahead of the others. */
internal fun openSearch(context: Context, voice: Boolean = false) {
    val opened = searchIntents(voice).any { intent ->
        runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
    }
    if (!opened) Log.w("DashboardSearch", "Nothing on this phone opens a ${if (voice) "voice " else ""}search")
}
