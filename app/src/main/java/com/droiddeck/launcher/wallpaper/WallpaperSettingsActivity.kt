package com.droiddeck.launcher.wallpaper

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Slider
import androidx.compose.material3.TextButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.droiddeck.launcher.R
import com.droiddeck.launcher.core.AppUiPrefs
import com.droiddeck.launcher.ui.DroidDeckTheme
import kotlin.math.roundToInt

class WallpaperSettingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            DroidDeckTheme(appScale = AppUiPrefs.scale(this)) {
                val ink = MaterialTheme.colorScheme.onBackground
                var fps by remember { mutableIntStateOf(WallPrefs.fps(this)) }
                var speed by remember { mutableFloatStateOf(WallPrefs.speed(this)) }
                var style by remember { mutableStateOf(WallPrefs.style(this)) }
                var palette by remember { mutableIntStateOf(WallPrefs.palette(this)) }
                var native by remember { mutableStateOf(WallPrefs.native(this)) }
                val drift = style == WallPrefs.STYLE_DRIFT
                Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Bottom) {
                Column(
                    Modifier.background(MaterialTheme.colorScheme.background.copy(alpha = 0.88f), RoundedCornerShape(20.dp))
                        .verticalScroll(rememberScrollState()).padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Text(getString(R.string.steam_wall_label), style = MaterialTheme.typography.titleLarge, color = ink)
                    if (WallPrefs.driftSupported) {
                        Text(getString(R.string.wall_settings_style), style = MaterialTheme.typography.titleMedium, color = ink)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(WallPrefs.STYLE_COVERS to R.string.wall_settings_covers, WallPrefs.STYLE_DRIFT to R.string.wall_settings_drift).forEach { (choice, label) ->
                                FilterChip(
                                    selected = style == choice,
                                    onClick = { style = choice; WallPrefs.setStyle(this@WallpaperSettingsActivity, choice) },
                                    label = { Text(getString(label)) },
                                )
                            }
                        }
                    }
                    if (drift) {
                        Text(getString(R.string.wall_settings_colors), style = MaterialTheme.typography.titleMedium, color = ink)
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            DriftPainter.PALETTES.forEachIndexed { i, choice ->
                                FilterChip(
                                    selected = palette == i,
                                    onClick = { palette = i; WallPrefs.setPalette(this@WallpaperSettingsActivity, i) },
                                    label = { Text(choice.name) },
                                )
                            }
                        }
                        Text(getString(R.string.wall_settings_resolution), style = MaterialTheme.typography.titleMedium, color = ink)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(false to R.string.wall_settings_auto, true to R.string.wall_settings_native).forEach { (choice, label) ->
                                FilterChip(
                                    selected = native == choice,
                                    onClick = { native = choice; WallPrefs.setNative(this@WallpaperSettingsActivity, choice) },
                                    label = { Text(getString(label)) },
                                )
                            }
                        }
                    }
                    Text(getString(R.string.wall_settings_fps), style = MaterialTheme.typography.titleMedium, color = ink)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        WallPrefs.FPS_CHOICES.forEach { choice ->
                            FilterChip(
                                selected = fps == choice,
                                onClick = { fps = choice; WallPrefs.setFps(this@WallpaperSettingsActivity, choice) },
                                label = { Text(if (choice == WallPrefs.MATCH_SCREEN) getString(R.string.wall_settings_match) else "$choice") },
                            )
                        }
                    }
                    Text(getString(if (drift) R.string.wall_settings_motion else R.string.wall_settings_speed), style = MaterialTheme.typography.titleMedium, color = ink)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        WallPrefs.SPEED_CHOICES.forEach { choice ->
                            FilterChip(
                                selected = speed == choice,
                                onClick = { speed = choice; WallPrefs.setSpeed(this@WallpaperSettingsActivity, choice) },
                                label = { Text(if (choice == 1f) "1x" else "${choice.toString().removeSuffix(".0")}x") },
                            )
                        }
                    }
                    if (drift) SilkSliders(ink)
                }
                }
            }
        }
    }

    @Composable
    private fun SilkSliders(ink: androidx.compose.ui.graphics.Color) {
        var light by remember { mutableStateOf(true) }
        val values = remember { WallPrefs.SILK_SLIDERS.map { WallPrefs.silkValue(this, it) }.toMutableStateList() }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            listOf(true to R.string.wall_settings_light, false to R.string.wall_settings_motion_tab).forEach { (page, label) ->
                FilterChip(selected = light == page, onClick = { light = page }, label = { Text(getString(label)) })
            }
            TextButton(onClick = {
                WallPrefs.SILK_SLIDERS.forEachIndexed { i, slider ->
                    if (slider.light == light) {
                        values[i] = slider.default
                        WallPrefs.setSilkValue(this@WallpaperSettingsActivity, slider, slider.default)
                    }
                }
            }) { Text(getString(R.string.wall_settings_reset)) }
        }
        WallPrefs.SILK_SLIDERS.forEachIndexed { i, slider ->
            if (slider.light != light) return@forEachIndexed
            Column {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(getString(slider.label), style = MaterialTheme.typography.bodyMedium, color = ink)
                    Text("${values[i]}%", style = MaterialTheme.typography.bodyMedium, color = ink)
                }
                Slider(
                    value = values[i].toFloat(),
                    onValueChange = {
                        values[i] = it.roundToInt()
                        WallPrefs.setSilkValue(this@WallpaperSettingsActivity, slider, values[i])
                    },
                    valueRange = slider.range.first.toFloat()..slider.range.last.toFloat(),
                )
            }
        }
    }
}
