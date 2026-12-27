package com.droiddeck.launcher

import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.lifecycle.Lifecycle
import com.droiddeck.launcher.core.WirelessAdbFix
import com.droiddeck.launcher.ui.DualScreenPanel
import java.util.concurrent.atomic.AtomicInteger

/**
 * An app's splash screen can start its main screen in a task of its own. If that task is already open on the phone,
 * Android brings it forward there, whatever display the launch named.
 */
internal object TvLanding {
    private const val CHECKS = 15
    private val PACKAGE = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+$")

    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val launches = AtomicInteger()

    /** Something else was opened since, so the last app stays where it is. */
    fun cancel() {
        launches.incrementAndGet()
    }

    /** [moved] runs on the main thread once the app is on the TV: a front end that was in front meanwhile took it for closed. */
    fun launched(activity: ComponentActivity, packageName: String, tv: Int, moved: () -> Unit) {
        val launch = launches.incrementAndGet()
        val app = activity.applicationContext
        val frontEnd = activity.taskId
        if (packageName == app.packageName || !PACKAGE.matches(packageName) || !WirelessAdbFix.hasSavedPairing(app)) return
        Thread({
            runCatching {
                val task = WirelessAdbFix.shell(app, findCommand(packageName)).trim().toIntOrNull() ?: return@runCatching
                if (launch != launches.get() || !TvOutput.panelOnPhone(app, tv)) return@runCatching
                // TvFrontEnd takes the TV back from anything the front end did not just open.
                main.post { DualScreenPanel.yieldTo(frontEnd, true) }
                try {
                    WirelessAdbFix.shell(app, "am display move-stack $task $tv")
                } catch (e: Exception) {
                    main.post {
                        val uncovered = activity.lifecycle.currentState == Lifecycle.State.RESUMED
                        if (launch == launches.get() && uncovered) DualScreenPanel.yieldTo(frontEnd, false)
                    }
                    throw e
                }
                TvOutput.log(app, "$packageName opened on the phone: moved task $task to TV $tv")
                main.post { if (launch == launches.get()) moved() }
            }.onFailure { TvOutput.log(app, "could not check that $packageName opened on TV $tv: $it") }
        }, "tv-landing").start()
    }

    /** Prints the id of the app's task once it is in front on the phone, or nothing. */
    internal fun findCommand(packageName: String, checks: Int = CHECKS): String =
        "i=0; while [ \$i -lt $checks ]; do i=\$((i+1)); " +
            "t=\$(dumpsys activity activities | awk -v p=' $packageName/' '" +
            "/^Display #/{phone=(\$2==\"#0\")} " +
            "/^  \\* Task\\{/{t=\"\"; if (phone && / visible=true / && / mode=fullscreen / && match(\$0, /#[0-9]+/)) t=substr(\$0, RSTART+1, RLENGTH-1)} " +
            "/^   +\\* Task\\{/{t=\"\"} " +
            "/^ +\\* Hist /{if (t!=\"\" && !found && index(\$0, p)) {found=1; print t}}'); " +
            "if [ -n \"\$t\" ]; then echo \$t; break; fi; sleep 0.3; done"
}
