package com.droiddeck.launcher.ui

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.droiddeck.launcher.R

/** The Shelf tile in focus on the top screen, as the phone-side companion shows it. */
internal class CompanionTile(
    val title: String,
    val engine: ShelfEngine?,
    val art: Any?,
    /** Seconds since the epoch, 0 for never; null where the source does not say. */
    val lastPlayed: Long?,
    val onPlay: () -> Unit,
    val onOptions: () -> Unit,
)

/** Spike: while the Shelf is on screen, the dual-screen panel follows its focused tile instead of showing the tab grid. */
internal object ShelfCompanion {
    var shown by mutableStateOf(false)
    var focused by mutableStateOf<CompanionTile?>(null)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ShelfCompanionPanel(model: DualPanelModel, tile: CompanionTile?, dim: PhoneDim?, music: Music? = null) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val pal = LocalPalette.current
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.app_name), fontSize = 15.sp, fontWeight = FontWeight.Bold, color = pal.signal)
            FlowRow(
                Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CompanionPerfChip(model)
                CompanionQuitChip(model)
                if (dim != null) CompanionDimChip(dim)
                LabAgentChips()
            }
            PanelClock()
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val wide = maxWidth > maxHeight * 1.3f
            if (tile == null) {
                Text(
                    stringResource(R.string.companion_pick), fontSize = 18.sp, color = colors.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.Center),
                )
            } else if (wide) {
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    CompanionArt(tile, Modifier.fillMaxHeight().aspectRatio(1f))
                    CompanionInfo(tile, Modifier.weight(1f).fillMaxHeight(), if (music == null) 2 else 1)
                }
            } else {
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    CompanionArt(tile, Modifier.fillMaxWidth().weight(1f))
                    CompanionInfo(tile, Modifier.fillMaxWidth())
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            for (key in model.keys) {
                val (label, icon) = railLabelIcon(key)
                Row(
                    Modifier.clip(RoundedCornerShape(14.dp)).background(colors.surface)
                        .clickable(role = Role.Tab) {
                            model.onSelect(key)
                            DualScreenPanel.bringOwnerToFront(context)
                        }.testTag("companion-tab-$key")
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(icon, contentDescription = null, tint = colors.onSurfaceVariant, modifier = Modifier.size(20.dp))
                    Text(stringResource(label), fontSize = 14.sp, color = colors.onBackground, maxLines = 1)
                    if (key in model.badges) Box(Modifier.size(8.dp).clip(CircleShape).background(AttentionAmber))
                }
            }
        }
        val resume: @Composable (Modifier) -> Unit = { modifier ->
            Row(
                modifier.height(52.dp).clip(RoundedCornerShape(16.dp)).background(pal.good.copy(alpha = 0.18f))
                    .clickable(role = Role.Button, onClick = model.onResume).testTag("companion-resume").padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(pal.good))
                Spacer(Modifier.size(12.dp))
                Text(stringResource(R.string.rail_resume_named, model.running.orEmpty()), fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                    color = colors.onBackground, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        val openPlayer = { if (music != null) DualScreenPanel.openPlayer(context, model, music) }
        if (model.running != null && music != null && LocalConfiguration.current.screenWidthDp >= 600) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                resume(Modifier.weight(1f))
                PhoneMusicBar(music, Modifier.weight(1.4f), openPlayer)
            }
        } else {
            if (model.running != null) resume(Modifier.fillMaxWidth())
            if (music != null) PhoneMusicBar(music, Modifier.fillMaxWidth(), openPlayer)
        }
    }
}

@Composable
private fun CompanionArt(tile: CompanionTile, modifier: Modifier) {
    val shape = RoundedCornerShape(20.dp)
    Box(modifier.clip(shape).background(Color(0xFF161616)), contentAlignment = Alignment.Center) {
        when (val art = tile.art) {
            null -> Text(tile.title, color = Color.White.copy(alpha = 0.85f), fontWeight = FontWeight.Bold, fontSize = 22.sp, modifier = Modifier.padding(16.dp))
            is android.graphics.Bitmap -> AsyncImage(model = art, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize(0.6f))
            else -> AsyncImage(model = art, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
    }
}

@Composable
private fun CompanionInfo(tile: CompanionTile, modifier: Modifier, titleLines: Int = 2) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val pal = LocalPalette.current
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(tile.title, fontSize = 24.sp, fontWeight = FontWeight.Bold, color = colors.onBackground, maxLines = titleLines, overflow = TextOverflow.Ellipsis)
        tile.engine?.let { ShelfEngineChip(it, 260.dp) }
        tile.lastPlayed?.let { played ->
            Text(
                playedSpan(played)?.let { stringResource(R.string.companion_last_played, it) } ?: stringResource(R.string.games_never_played),
                fontSize = 15.sp, color = colors.onSurfaceVariant,
            )
        }
        Spacer(Modifier.weight(1f))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                Modifier.weight(1f).height(56.dp).clip(RoundedCornerShape(16.dp)).background(pal.signal)
                    .clickable(role = Role.Button, onClick = tile.onPlay).testTag("companion-play"),
                contentAlignment = Alignment.Center,
            ) { Text(stringResource(R.string.companion_play), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = pal.onSignal) }
            Box(
                Modifier.height(56.dp).clip(RoundedCornerShape(16.dp)).background(colors.surface)
                    .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(16.dp))
                    .clickable(role = Role.Button) {
                        tile.onOptions()
                        DualScreenPanel.bringOwnerToFront(context)
                    }.testTag("companion-options").padding(horizontal = 20.dp),
                contentAlignment = Alignment.Center,
            ) { Text(stringResource(R.string.companion_options), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = colors.onBackground) }
        }
    }
}

@Composable
internal fun CompanionDimChip(dim: PhoneDim) {
    val delay = if (dim.seconds <= 0) stringResource(R.string.companion_dim_off) else PhoneDim.label(dim.seconds)
    CompanionChip(stringResource(R.string.companion_dim, delay), "companion-dim") { dim.cycle() }
}

@Composable
internal fun CompanionQuitChip(model: DualPanelModel) {
    val context = LocalContext.current
    val inFront = CompanionQuit.app
    val game = inFront == null && model.running != null && com.droiddeck.launcher.HomeApp.isActiveSteamSession()
    val app = inFront ?: CompanionQuit.behind.takeIf { !game }
    if (app == null && !game) return
    var asking by remember { mutableStateOf(false) }
    val busy = CompanionQuit.busy
    Text(
        if (app != null && inFront == null) stringResource(R.string.companion_quit_named, app.label) else stringResource(R.string.companion_quit),
        fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1,
        modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(Color(0xFFB3261E).copy(alpha = if (busy) 0.5f else 1f))
            .clickable(enabled = !busy, role = Role.Button) { asking = true }
            .testTag("companion-quit").padding(horizontal = 12.dp, vertical = 5.dp),
    )
    if (!asking) return
    KeepPhoneLit()
    val name = app?.label ?: stringResource(R.string.companion_quit_game_name)
    val body = when {
        app == null -> stringResource(R.string.companion_quit_game_body)
        CompanionQuit.canStopFully(context) -> stringResource(R.string.companion_quit_body, app.label)
        else -> stringResource(R.string.companion_quit_body_background, app.label)
    }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = { asking = false },
        title = { Text(stringResource(R.string.companion_quit_title, name)) },
        text = { Text(body) },
        confirmButton = {
            androidx.compose.material3.TextButton(onClick = {
                asking = false
                if (app != null) CompanionQuit.quitApp(context, app) else CompanionQuit.quitGame(context)
            }, modifier = Modifier.testTag("companion-quit-confirm")) { Text(stringResource(R.string.companion_quit_confirm)) }
        },
        dismissButton = {
            androidx.compose.material3.TextButton(onClick = { asking = false }) { Text(stringResource(android.R.string.cancel)) }
        },
    )
}

@Composable
internal fun CompanionChip(label: String, tag: String, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Text(
        label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = colors.onSurfaceVariant, maxLines = 1,
        modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(colors.surface).clickable(role = Role.Button, onClick = onClick)
            .testTag(tag).padding(horizontal = 10.dp, vertical = 5.dp),
    )
}

/**
 * Spike: the phone-side screen goes black at the lowest backlight after [seconds] without a touch, while docked to a TV.
 * The touch that wakes it is swallowed so it cannot press whatever sits under the finger.
 */
internal class PhoneDim(private val activity: Activity) {
    var dimmed by mutableStateOf(false)
        private set
    var seconds by mutableIntStateOf(seconds(activity))
        private set
    private var active = false
    private var swallowing = false
    private val handler = Handler(Looper.getMainLooper())
    private var swallowedKey = KeyEvent.KEYCODE_UNKNOWN
    private val dimNow = Runnable { if (active) { if (keptLit > 0) schedule() else apply(true) } }

    fun start() {
        // Another screen's chip may have changed it since.
        seconds = seconds(activity)
        active = true
        running += this
        schedule()
    }

    fun stop() {
        active = false
        running -= this
        handler.removeCallbacks(dimNow)
        if (dimmed) apply(false)
    }

    /** Call first in dispatchTouchEvent; true means the event is consumed. */
    fun onTouch(event: MotionEvent): Boolean {
        if (!active || !event.isFromSource(android.view.InputDevice.SOURCE_TOUCHSCREEN)) return false
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            swallowing = dimmed
            if (dimmed) apply(false)
        }
        schedule()
        val consumed = swallowing
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) swallowing = false
        return consumed
    }

    /** Something opened on this screen, or is being used on it, without a touch. True when the screen was dark. */
    fun wake(): Boolean {
        if (!active) return false
        val dark = dimmed
        if (dark) apply(false)
        schedule()
        return dark
    }

    /** A key driving a menu on this screen; true means the event is consumed, as the press that wakes the screen is. */
    fun onMenuKey(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && wake()) swallowedKey = event.keyCode
        val consumed = swallowedKey != KeyEvent.KEYCODE_UNKNOWN && event.keyCode == swallowedKey
        if (consumed && event.action == KeyEvent.ACTION_UP) swallowedKey = KeyEvent.KEYCODE_UNKNOWN
        return consumed
    }

    fun cycle() {
        val next = STEPS[(STEPS.indexOf(seconds) + 1).mod(STEPS.size)]
        seconds = next
        activity.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE).edit().putInt(KEY, next).apply()
        schedule()
    }

    private fun schedule() {
        handler.removeCallbacks(dimNow)
        if (active && seconds > 0) handler.postDelayed(dimNow, seconds * 1000L)
    }

    private fun apply(on: Boolean) {
        dimmed = on
        val w = activity.window ?: return
        w.attributes = w.attributes.apply {
            screenBrightness = if (on) WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_OFF else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        }
    }

    companion object {
        private const val PREFS = "app-ui"
        private const val KEY = "phone-dim-seconds"
        private val STEPS = listOf(0, 15, 30, 60, 120)

        private val running = mutableSetOf<PhoneDim>()
        private var keptLit = 0

        /** For dialogs and floating windows, which take the touches this class would see. */
        fun keepLit() {
            keptLit++
            running.forEach { it.wake() }
        }

        /** The full delay runs again from here. */
        fun letDim() {
            keptLit--
            running.forEach { it.schedule() }
        }

        fun seconds(context: android.content.Context): Int =
            context.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE).getInt(KEY, 30).takeIf { it in STEPS } ?: 30

        fun label(seconds: Int): String = when {
            seconds <= 0 -> ""
            seconds < 60 -> "${seconds}s"
            else -> "${seconds / 60}m"
        }
    }
}

/** The phone lights up and does not dim while this is composed. */
@Composable
internal fun KeepPhoneLit() {
    DisposableEffect(Unit) {
        PhoneDim.keepLit()
        onDispose { PhoneDim.letDim() }
    }
}

@Composable
internal fun PhoneDimCover(dim: PhoneDim?) {
    if (dim?.dimmed == true) Box(Modifier.fillMaxSize().background(Color.Black).testTag("phone-dim"))
}
