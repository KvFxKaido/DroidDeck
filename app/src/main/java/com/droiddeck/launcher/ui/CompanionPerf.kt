package com.droiddeck.launcher.ui

import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.droiddeck.launcher.HomeApp
import com.droiddeck.launcher.R
import com.droiddeck.launcher.core.RedmagicPerformance
import com.droiddeck.launcher.core.RedmagicPerformance.AppMode
import com.droiddeck.launcher.core.WirelessAdbFix

/**
 * Spike: REDMAGIC's performance mode for whatever runs on the TV, beside Quit on the phone companion.
 * An app shows and edits REDMAGIC's own mode for that app; a Steam session shows REDMAGIC's mode for DroidDeck
 * and picks through [RedmagicPerformance.chooseNow], as the in-game menu does.
 */
@Composable
internal fun CompanionPerfChip(model: DualPanelModel) {
    val ctx = LocalContext.current
    if (!RedmagicPerformance.supported(ctx)) return
    val app = CompanionQuit.app
    val session = app == null && model.running != null && HomeApp.isActiveSteamSession()
    if (app == null && !session) return
    // Docked, REDMAGIC runs the mode of the app on the phone's screen: DroidDeck's panel, whatever is on the TV.
    val pkg = if (app == null || com.droiddeck.launcher.TvOutput.docked(ctx)) ctx.packageName else app.packageName
    var paired by remember(pkg) { mutableStateOf(WirelessAdbFix.hasSavedPairing(ctx)) }
    var held by remember(pkg) { mutableStateOf<AppMode?>(null) }
    var reads by remember(pkg) { mutableIntStateOf(0) }
    var open by remember { mutableStateOf(false) }
    LaunchedEffect(pkg, paired, reads, RedmagicPerformance.revision) {
        held = null
        if (paired) RedmagicPerformance.readAppMode(ctx, pkg) { m -> perfMainThread.post { held = m } }
    }
    val value = when {
        !paired -> stringResource(R.string.companion_perf_unpaired)
        else -> when (val h = held) {
            null -> stringResource(R.string.companion_perf_reading)
            is AppMode.Held -> if (h.diablo) stringResource(R.string.companion_perf_diablo) else when (h.value.toIntOrNull()) {
                RedmagicPerformance.ECO, RedmagicPerformance.BALANCE, RedmagicPerformance.RISE -> redmagicModeLabel(h.value.toInt())
                else -> h.value
            }
            AppMode.NotListed -> stringResource(R.string.companion_perf_not_listed)
            is AppMode.Failed -> stringResource(R.string.companion_perf_failed)
        }
    }
    val unpairedHint = stringResource(R.string.redmagic_perf_unpaired)
    val colors = MaterialTheme.colorScheme
    Text(
        stringResource(R.string.companion_perf, value), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = colors.onSurfaceVariant, maxLines = 1,
        modifier = Modifier.alpha(if (paired) 1f else 0.5f).clip(RoundedCornerShape(12.dp)).background(colors.surface)
            .clickable(role = Role.Button) {
                // Paired since the chip was drawn: nothing announces that.
                if (!paired) paired = WirelessAdbFix.hasSavedPairing(ctx)
                if (paired) open = true else Toast.makeText(ctx, unpairedHint, Toast.LENGTH_LONG).show()
            }
            .testTag("companion-perf").padding(horizontal = 10.dp, vertical = 5.dp),
    )
    if (!open) return
    KeepPhoneLit()
    val closed: () -> Unit = { open = false; reads += 1 }
    val running = RedmagicPerformance.appGame?.takeIf { app != null && it.pkg == app.packageName }
    if (app != null) RedmagicModeDialog(
        ModeTarget.App(app.packageName, app.label, forRom = running?.title, game = running?.game, live = true), paired, closed,
    )
    else CompanionLiveModeDialog(closed)
}

/** The in-game menu's choices as a dialog: saved for the running game (or as the default) and applied now. */
@Composable
private fun CompanionLiveModeDialog(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val game = RedmagicPerformance.activeGame
    val default = RedmagicPerformance.default(ctx)
    val selected: Int? = if (game != null) RedmagicPerformance.forGame(ctx, game) else default
    val pick: (Int?) -> Unit = { mode ->
        RedmagicPerformance.chooseNow(ctx, mode)
        onDismiss()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.redmagic_perf_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                Text(
                    stringResource(if (game != null) R.string.redmagic_live_hint_game else R.string.redmagic_live_hint_default),
                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (game != null) {
                    val label = stringResource(R.string.redmagic_perf_default, redmagicModeLabel(default))
                    TextButton(onClick = { pick(null) }) { Text(if (selected == null) stringResource(R.string.redmagic_perf_selected, label) else label) }
                }
                for (mode in RedmagicPerformance.CHOICES) {
                    val label = redmagicModeLabel(mode)
                    TextButton(onClick = { pick(mode) }) { Text(if (selected == mode) stringResource(R.string.redmagic_perf_selected, label) else label) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    )
}

private val perfMainThread = Handler(Looper.getMainLooper())
