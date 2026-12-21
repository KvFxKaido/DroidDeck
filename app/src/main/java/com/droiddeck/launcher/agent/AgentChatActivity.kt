package com.droiddeck.launcher.agent

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.captionBar
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.droiddeck.launcher.R
import com.droiddeck.launcher.core.AppUiPrefs
import com.droiddeck.launcher.ui.AgentPage
import com.droiddeck.launcher.ui.DroidDeckTheme
import com.droiddeck.launcher.ui.HeaderAction

/**
 * The agent's chat in a window of its own, for Quest's flat mode: opened in its own task, it is a
 * separate Horizon panel the user can move, resize and close like any other.
 */
class AgentChatActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        com.droiddeck.launcher.core.AppLanguage.applyTo(this, newBase)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Quest frames this window with its own close button; on the docked phone nothing does, and the back gesture is
        // unreliable there, so the window carries one.
        val closable = intent.getBooleanExtra(EXTRA_CLOSABLE, false)
        setContent {
            DroidDeckTheme(appScale = AppUiPrefs.scale(this)) {
                // The window draws under its caption and the status bar; without this padding they cover the close button.
                val bars = WindowInsets.systemBars.union(WindowInsets.captionBar).union(WindowInsets.displayCutout)
                Column(
                    Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
                        .then(if (closable) Modifier.windowInsetsPadding(bars) else Modifier)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    if (closable) Row(Modifier.fillMaxWidth()) {
                        Spacer(Modifier.weight(1f))
                        HeaderAction(Icons.Outlined.Close, stringResource(R.string.agent_close), size = 36.dp, tag = "agent-chat-close") { finish() }
                    }
                    AgentPage(Modifier.weight(1f).fillMaxWidth(), visible = true, startTyping = AgentHost.entries.isEmpty())
                }
            }
        }
    }

    companion object {
        private const val EXTRA_CLOSABLE = "closable"

        /** On [displayId] (the docked phone while the TV shows something else), in its own task like [open]. */
        fun openOn(context: Context, displayId: Int) {
            context.startActivity(
                // A helper window with its own close button: no entry of its own in recents.
                Intent(context, AgentChatActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
                    .putExtra(EXTRA_CLOSABLE, true),
                android.app.ActivityOptions.makeBasic().setLaunchDisplayId(displayId).toBundle(),
            )
        }

        fun open(context: Context) {
            context.startActivity(
                Intent(context, AgentChatActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT),
            )
        }
    }
}
