package com.droiddeck.launcher.core

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.accessibility.AccessibilityManager
import com.droiddeck.shortcuts.Relay
import java.util.concurrent.Executors

/**
 * When its process is killed, Android marks an accessibility service as crashed and does not bind it again until it is
 * switched off and on. On this phone the shortcuts companion dies whenever DroidDeck restarts, which leaves it enabled
 * but unbound, and Alt+Tab and Meta go back to Android. When it is still unbound a few seconds after DroidDeck comes to
 * the front, only its own entry is removed from the enabled list and put back, over the saved adb pairing.
 */
object LabShortcutsRevive {
    private const val TAG = "LabShortcutsRevive"
    private const val RECHECK_MS = 60_000L
    private const val SETTLE_MS = 5_000L
    private val component = ComponentName(Relay.PACKAGE, Relay.SERVICE)
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "shortcuts-revive") }
    private var lastCheck: Long? = null

    fun ensure(context: Context) {
        val app = context.applicationContext
        val now = SystemClock.elapsedRealtime()
        if (lastCheck?.let { now - it < RECHECK_MS } == true) return
        if (!stuck(app)) return
        lastCheck = now
        // A service that was just switched on is also unbound until the system reaches it.
        main.postDelayed({ if (stuck(app)) worker.execute { revive(app) } }, SETTLE_MS)
    }

    private fun stuck(app: Context): Boolean =
        SteamIntegration.shortcutsEnabled(app) && !bound(app) && WirelessAdbFix.hasSavedPairing(app)

    private fun bound(app: Context): Boolean =
        app.getSystemService(AccessibilityManager::class.java)
            ?.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK).orEmpty()
            .any { ComponentName(it.resolveInfo.serviceInfo.packageName, it.resolveInfo.serviceInfo.name) == component }

    private fun revive(app: Context) {
        val enabled = Settings.Secure.getString(app.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
        val others = enabled.split(':').filter { it.isNotBlank() && ComponentName.unflattenFromString(it.trim()) != component }
        val without = others.joinToString(":").ifEmpty { "null" }
        val with = (others + component.flattenToString()).joinToString(":")
        val key = Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        runCatching {
            // Android also switches accessibility off as a whole when no service is bound; without turning it back on
            // the re-added entry is not bound either.
            WirelessAdbFix.shell(
                app,
                "settings put secure $key '$without' && sleep 1 && settings put secure ${Settings.Secure.ACCESSIBILITY_ENABLED} 1 " +
                    "&& settings put secure $key '$with'",
            )
            Log.i(TAG, "re-enabled the shortcuts companion")
        }.onFailure { Log.w(TAG, "could not re-enable the shortcuts companion", it) }
    }
}
