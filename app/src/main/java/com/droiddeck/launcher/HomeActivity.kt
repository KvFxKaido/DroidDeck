package com.droiddeck.launcher

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import com.droiddeck.launcher.session.SessionService
import com.droiddeck.launcher.session.SessionState

class HomeActivity : Activity() {
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(newBase)
        com.droiddeck.launcher.core.AppLanguage.applyTo(this, newBase)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = com.droiddeck.launcher.core.AppUiPrefs.orientation(this)
        routeHome()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        routeHome()
    }

    private fun routeHome() {
        val destination = if (HomeApp.isActiveSteamSession() && !SessionState.pipActive) {
            Intent(this, SessionActivity::class.java)
                .setAction(SessionService.ACTION_HOME_GUIDE)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        } else {
            Intent(this, FrontEndActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(FrontEndActivity.EXTRA_HOME, true)
                .apply {
                    val page = com.droiddeck.launcher.core.AppUiPrefs.homePage(this@HomeActivity)
                    if (page != com.droiddeck.launcher.core.AppUiPrefs.HOME_PAGE_STEAM) {
                        putExtra(com.droiddeck.launcher.stores.download.StoreDownloadService.EXTRA_NAV, page)
                    }
                }
        }
        val frontEnd = destination.component?.className == FrontEndActivity::class.java.name
        val tv = if (frontEnd) TvOutput.options(this) else null
        // A desktop or program session keeps its picture over the front end on the TV; Home asks for the front end itself.
        if (tv != null && SessionState.running && !SessionState.pipActive) TvSession.homePressed()
        if (tv != null && com.droiddeck.launcher.ui.DualScreenPanel.shownOn == android.view.Display.DEFAULT_DISPLAY) {
            // The front end's panel already holds the phone's screen, so this display keeps an activity after finish().
            // It goes first: the TV launch has to come last to have input focus.
            com.droiddeck.launcher.ui.DualScreenPanel.toFront(this)
            runCatching { if (SessionState.pipActive) HomeApp.showFrontEnd(this, destination, tv) else startActivity(destination, tv) }
                .onSuccess { TvOutput.log(this, "Home: front end to the TV, panel already on the phone"); finish(); return }
                .onFailure { TvOutput.log(this, "could not start on the TV: $it") }
        } else if (tv != null) {
            // Finishing would leave this display without its home, and Android would start this activity again.
            // The notice stays until the front end's panel covers it; noHistory then removes it.
            showOnTvNotice()
            pendingTv = destination to tv
            return
        }
        if (SessionState.pipActive && frontEnd) HomeApp.showFrontEnd(this, destination)
        else startActivity(destination)
        finish()
    }

    private var pendingTv: Pair<Intent, Bundle>? = null

    // The display that resumed last takes input focus, so the TV launch has to come after this activity's own resume.
    override fun onPostResume() {
        super.onPostResume()
        val (destination, tv) = pendingTv ?: return
        pendingTv = null
        runCatching {
            if (SessionState.pipActive) HomeApp.showFrontEnd(this, destination, tv) else startActivity(destination, tv)
        }.onSuccess {
            TvOutput.log(this, "front end started on the TV after the phone notice resumed")
        }.onFailure {
            TvOutput.log(this, "could not start on the TV: $it")
            startActivity(destination)
            finish()
        }
    }

    private fun showOnTvNotice() {
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
        val pad = (24 * resources.displayMetrics.density).toInt()
        setContentView(android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            gravity = android.view.Gravity.CENTER
            setBackgroundColor(android.graphics.Color.BLACK)
            setPadding(pad, pad, pad, pad)
            addView(android.widget.TextView(this@HomeActivity).apply {
                text = "DroidDeck is on the TV"
                textSize = 22f
                setTextColor(android.graphics.Color.WHITE)
                gravity = android.view.Gravity.CENTER
            })
            addView(android.widget.Button(this@HomeActivity).apply {
                text = "Use the phone screen"
                setOnClickListener {
                    TvOutput.setEnabled(this@HomeActivity, false)
                    TvOutput.log(this@HomeActivity, "Use the phone screen pressed")
                    val back = Intent(this@HomeActivity, FrontEndActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    startActivity(back, android.app.ActivityOptions.makeBasic().setLaunchDisplayId(android.view.Display.DEFAULT_DISPLAY).toBundle())
                    finish()
                }
            })
        })
    }
}
