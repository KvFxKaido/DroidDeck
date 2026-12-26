package com.droiddeck.launcher.core

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.droiddeck.launcher.HomeApp

/** Sends the last game opened from the Shelf to KWGT, where a widget reads it with `$br(droiddeck, game)$`. */
internal object KustomFeed {
    const val PACKAGE = "org.kustom.widget"
    private const val ACTION = "org.kustom.action.SEND_VAR"
    private const val EXT_NAME = "org.kustom.action.EXT_NAME"
    private const val VAR_NAME = "org.kustom.action.VAR_NAME"
    private const val VAR_VALUE = "org.kustom.action.VAR_VALUE"
    private const val SOURCE = "droiddeck"
    private const val FILE = "kustom_feed"
    private const val ENABLED = "enabled"
    private val names = listOf("game", "engine", "played_at")

    private const val KEY = "key"

    data class Last(val key: String?, val title: String, val playedAt: Long?)

    class Opening(val key: String, val title: String, val engine: String)

    private var opening: Opening? = null
    private var last by mutableStateOf<Last?>(null)

    fun appKey(app: HomeApp.LaunchableApp) = "app:${app.packageName}/${app.className}"

    fun installed(context: Context): Boolean =
        runCatching { context.packageManager.getApplicationInfo(PACKAGE, 0).enabled }.getOrDefault(false)

    fun enabled(context: Context): Boolean = prefs(context).getBoolean(ENABLED, false)

    fun setEnabled(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(ENABLED, on).apply()
        if (on) resend(context)
    }

    /** The last game opened from the Shelf. Records from before the key was kept only have a title. */
    fun last(context: Context): Last? = last ?: prefs(context).let { saved ->
        val title = saved.getString("game", null)?.takeIf { it.isNotBlank() } ?: return null
        Last(saved.getString(KEY, null), title, saved.getString("played_at", null)?.toLongOrNull())
    }

    fun opening(next: Opening?) {
        opening = next
    }

    fun launched(context: Context, key: String, now: Long = System.currentTimeMillis()) {
        val values = values(opening, key, now) ?: return
        opening = null
        prefs(context).edit().apply {
            values.forEach { (name, value) -> putString(name, value) }
            putString(KEY, key)
        }.apply()
        last = Last(key, values.getValue("game"), now / 1000)
        if (enabled(context)) send(context, values)
    }

    /** KWGT only receives values while its process is alive. */
    fun resend(context: Context) {
        if (!enabled(context)) return
        val prefs = prefs(context)
        send(context, names.mapNotNull { name -> prefs.getString(name, null)?.let { name to it } }.toMap())
    }

    internal fun values(opening: Opening?, key: String, now: Long): Map<String, String>? =
        opening?.takeIf { it.key == key }
            ?.let { mapOf("game" to it.title, "engine" to it.engine, "played_at" to (now / 1000).toString()) }

    private fun send(context: Context, values: Map<String, String>) {
        if (values.isEmpty() || !installed(context)) return
        for ((name, value) in values) context.sendBroadcast(
            Intent(ACTION).setPackage(PACKAGE).putExtra(EXT_NAME, SOURCE).putExtra(VAR_NAME, name).putExtra(VAR_VALUE, value),
        )
    }

    private fun prefs(context: Context) = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
}
