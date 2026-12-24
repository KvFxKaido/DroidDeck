package com.droiddeck.launcher.wallpaper

import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Build
import androidx.annotation.StringRes
import com.droiddeck.launcher.R

object WallPrefs {
    val FPS_CHOICES = listOf(15, 30, 60, 90, 120, 144, MATCH_SCREEN)
    val SPEED_CHOICES = listOf(0.5f, 1f, 2f)
    const val MATCH_SCREEN = 0
    const val STYLE_COVERS = "covers"
    const val STYLE_DRIFT = "drift"
    const val FILE = "wall_wallpaper"
    private const val KEY_FPS = "fps"
    private const val KEY_SPEED = "speed"
    private const val KEY_STYLE = "style"
    private const val KEY_PALETTE = "palette"
    private const val KEY_NATIVE = "native"

    class Slider(val key: String, @StringRes val label: Int, val range: IntRange, val default: Int, val light: Boolean)

    /** Drift's ranges and defaults for each Light & motion slider. */
    val SILK_SLIDERS = listOf(
        Slider("silk_sharpness", R.string.wall_silk_sharpness, 0..100, 78, light = true),
        Slider("silk_opacity", R.string.wall_silk_opacity, 0..100, 60, light = true),
        Slider("silk_glow", R.string.wall_silk_glow, 0..150, 58, light = true),
        Slider("silk_radius", R.string.wall_silk_radius, 0..100, 42, light = true),
        Slider("silk_width", R.string.wall_silk_width, 15..190, 100, light = false),
        Slider("silk_swell", R.string.wall_silk_swell, 0..170, 100, light = false),
        Slider("silk_folds", R.string.wall_silk_folds, 0..185, 100, light = false),
        Slider("silk_dust", R.string.wall_silk_dust, 0..180, 72, light = false),
    )

    fun silkValue(context: Context, slider: Slider): Int = prefs(context).getInt(slider.key, slider.default).coerceIn(slider.range)

    fun setSilkValue(context: Context, slider: Slider, value: Int) = prefs(context).edit().putInt(slider.key, value.coerceIn(slider.range)).apply()

    fun resetSilk(context: Context) = prefs(context).edit().apply { SILK_SLIDERS.forEach { remove(it.key) } }.apply()

    fun silk(context: Context): Silk {
        val v = SILK_SLIDERS.map { silkValue(context, it) }
        return Silk(sharpness = v[0], opacity = v[1], glow = v[2], radius = v[3], width = v[4], swell = v[5], folds = v[6], dust = v[7])
    }

    fun recolors(key: String?): Boolean = key == null || key == KEY_STYLE || key == KEY_PALETTE

    fun prefs(context: Context): SharedPreferences = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun fps(context: Context): Int = prefs(context).getInt(KEY_FPS, 30).let { if (it == MATCH_SCREEN) it else it.coerceIn(5, 144) }

    fun speed(context: Context): Float = prefs(context).getFloat(KEY_SPEED, 1f).coerceIn(0.1f, 4f)

    val driftSupported: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    fun style(context: Context): String =
        if (driftSupported && prefs(context).getString(KEY_STYLE, STYLE_COVERS) == STYLE_DRIFT) STYLE_DRIFT else STYLE_COVERS

    fun palette(context: Context): Int = prefs(context).getInt(KEY_PALETTE, 0)

    fun native(context: Context): Boolean = prefs(context).getBoolean(KEY_NATIVE, false)

    fun setFps(context: Context, value: Int) = prefs(context).edit().putInt(KEY_FPS, value).apply()

    fun setSpeed(context: Context, value: Float) = prefs(context).edit().putFloat(KEY_SPEED, value).apply()

    fun setStyle(context: Context, value: String) = prefs(context).edit().putString(KEY_STYLE, value).apply()

    fun setPalette(context: Context, value: Int) = prefs(context).edit().putInt(KEY_PALETTE, value).apply()

    fun setNative(context: Context, value: Boolean) = prefs(context).edit().putBoolean(KEY_NATIVE, value).apply()

    /** Android's own preview for DroidDeck Wall; some phones' wallpaper apps (REDMAGIC's) list no other apps' live wallpapers. */
    fun openPicker(context: Context) {
        val preview = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
            .putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, ComponentName(context, SteamWallService::class.java))
        val chooser = Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER)
        for (intent in listOf(preview, chooser)) {
            if (context !is android.app.Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (runCatching { context.startActivity(intent) }.isSuccess) return
        }
    }

    /** True when DroidDeck Wall in its Drift style is the phone's home wallpaper. */
    fun driftIsWallpaper(context: Context): Boolean {
        if (style(context) != STYLE_DRIFT) return false
        val info = runCatching { WallpaperManager.getInstance(context).wallpaperInfo }.getOrNull() ?: return false
        return info.packageName == context.packageName && info.serviceName == SteamWallService::class.java.name
    }
}
