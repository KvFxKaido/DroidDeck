package com.droiddeck.launcher.wallpaper

import android.app.WallpaperManager
import android.content.Context
import android.content.SharedPreferences
import android.os.Build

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

    /** True when DroidDeck Wall in its Drift style is the phone's home wallpaper. */
    fun driftIsWallpaper(context: Context): Boolean {
        if (style(context) != STYLE_DRIFT) return false
        val info = runCatching { WallpaperManager.getInstance(context).wallpaperInfo }.getOrNull() ?: return false
        return info.packageName == context.packageName && info.serviceName == SteamWallService::class.java.name
    }
}
