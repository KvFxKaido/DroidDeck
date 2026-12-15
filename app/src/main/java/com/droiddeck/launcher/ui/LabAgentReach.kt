package com.droiddeck.launcher.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.droiddeck.launcher.R
import com.droiddeck.launcher.agent.AgentHost

/**
 * Docked, the agent is reached from the phone, never the TV. The pet (DeeDee) does that when it floats: its windows
 * belong to the phone screen. When it cannot float, or hides itself while an agent page is on screen (the Agent tab on
 * the TV counts), the phone panel and the game companion show a button to the chat instead, and say when the pet lacks
 * the "display over other apps" permission. Notes: private briefs `agent-pet-docked.md`.
 */
internal object LabAgentReach {
    /** DeeDee is floating on the phone and showing. */
    val petOnPhone: Boolean
        get() = AgentPet.enabled && AgentPet.floating && AgentHost.installed && AgentPet.agentOnScreen == 0

    val petNeedsPermission: Boolean get() = AgentPet.enabled && !AgentPet.allowed

    fun openChat(context: Context) {
        val display = if (android.os.Build.VERSION.SDK_INT >= 30) (context as? android.app.Activity)?.display?.displayId else null
        com.droiddeck.launcher.agent.AgentChatActivity.openOn(context, display ?: android.view.Display.DEFAULT_DISPLAY)
    }
}

/** The game companion's header chips: the agent when the pet is not on the phone, and the permission hint. */
@Composable
internal fun LabAgentChips() {
    val context = LocalContext.current
    if (!com.droiddeck.launcher.TvOutput.docked(context)) return
    if (LabAgentReach.petNeedsPermission) CompanionChip(stringResource(R.string.lab_pet_float_short), "companion-pet-float") {
        AgentPet.requestFloating(context)
    }
    if (!LabAgentReach.petOnPhone) CompanionChip(stringResource(R.string.lab_agent_short), "companion-agent") {
        LabAgentReach.openChat(context)
    }
}
