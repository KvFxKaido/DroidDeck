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
                .apply {
                    val page = com.droiddeck.launcher.core.AppUiPrefs.homePage(this@HomeActivity)
                    if (page != com.droiddeck.launcher.core.AppUiPrefs.HOME_PAGE_STEAM) {
                        putExtra(com.droiddeck.launcher.stores.download.StoreDownloadService.EXTRA_NAV, page)
                    }
                }
        }
        val frontEnd = destination.component?.className == FrontEndActivity::class.java.name
        val tv = if (frontEnd) TvOutput.options(this) else null
        if (tv != null && runCatching {
                if (SessionState.pipActive) HomeApp.showFrontEnd(this, destination, tv) else startActivity(destination, tv)
            }.onFailure { android.util.Log.w("TvOutput", "could not start on the TV", it) }.isSuccess) {
            // Finishing would leave this display without its home, and Android would start this activity again.
            showOnTvNotice()
            return
        }
        if (SessionState.pipActive && frontEnd) HomeApp.showFrontEnd(this, destination)
        else startActivity(destination)
        finish()
    }

    private fun showOnTvNotice() {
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
                    val back = Intent(this@HomeActivity, FrontEndActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    startActivity(back, android.app.ActivityOptions.makeBasic().setLaunchDisplayId(android.view.Display.DEFAULT_DISPLAY).toBundle())
                    finish()
                }
            })
        })
    }
}
