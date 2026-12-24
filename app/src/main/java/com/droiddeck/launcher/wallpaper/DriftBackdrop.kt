package com.droiddeck.launcher.wallpaper

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext

/** Draws Drift in-app where Android shows a live wallpaper only as a still image, such as a docked TV. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
class DriftBackdrop(private val context: Context) {
    private val painter = DriftPainter()
    internal val time = mutableFloatStateOf(0f)

    fun draw(scope: DrawScope) {
        val t = time.floatValue
        scope.drawIntoCanvas {
            painter.draw(it.nativeCanvas, scope.size.width.toInt(), scope.size.height.toInt(), t, WallPrefs.palette(context), WallPrefs.native(context))
        }
    }
}

/** Null unless DroidDeck Wall in its Drift style is the phone's wallpaper. */
@Composable
fun rememberDriftBackdrop(): DriftBackdrop? {
    if (!WallPrefs.driftSupported) return null
    val context = LocalContext.current.applicationContext
    var active by remember { mutableStateOf(WallPrefs.driftIsWallpaper(context)) }
    DisposableEffect(context) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> active = WallPrefs.driftIsWallpaper(context) }
        val prefs = WallPrefs.prefs(context)
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    if (!active) return null
    val backdrop = remember { runCatching { DriftBackdrop(context) }.getOrNull() } ?: return null
    LaunchedEffect(backdrop) {
        var last = 0L
        var lastShown = 0L
        var t = 0.0
        while (true) {
            withFrameNanos { now ->
                if (last != 0L) {
                    val step = (now - last).coerceAtMost(MAX_STEP_NANOS) / 1e9
                    t = (t + step * DriftPainter.SPEED * WallPrefs.speed(context)) % WRAP_S
                }
                last = now
                val fps = WallPrefs.fps(context)
                val interval = if (fps == WallPrefs.MATCH_SCREEN) 0L else 1_000_000_000L / fps
                if (now - lastShown >= interval - SLACK_NANOS) {
                    lastShown = now
                    backdrop.time.floatValue = t.toFloat()
                }
            }
        }
    }
    return backdrop
}

private const val MAX_STEP_NANOS = 100_000_000L
private const val SLACK_NANOS = 2_000_000L
private const val WRAP_S = 20_000.0
