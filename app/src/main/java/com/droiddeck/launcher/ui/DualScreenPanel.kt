package com.droiddeck.launcher.ui

import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.Icons
import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Display
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.droiddeck.launcher.HomeApp
import com.droiddeck.launcher.R
import com.droiddeck.launcher.frontend.Library

class DualPanelModel(
    val keys: List<String>,
    val selected: String,
    val badges: Set<String>,
    val storeDownloads: Int,
    val running: String?,
    val theme: String,
    val appScale: Int,
    val onSelect: (String) -> Unit,
    val onResume: () -> Unit,
    val title: String = selected,
    val moreDownloads: Int = 0,
    val soundtracks: List<Library.SteamGame> = emptyList(),
    val androidApps: List<HomeApp.LaunchableApp> = emptyList(),
)

object DualScreenPanel {
    var model by mutableStateOf<DualPanelModel?>(null)
    private var displayId = -1
    private var presentation: DualScreenPresentation? = null
        set(value) { field = value; available = value != null || activity != null || launching }
    private var activity: DualScreenActivity? = null
        set(value) { field = value; available = value != null || presentation != null || launching }
    private var launching = false
        set(value) { field = value; available = value || activity != null || presentation != null }
    private var ownerTask = -1
    private var ownerYielded = false
    private var ownerPaused = false

    var typing by mutableStateOf<TypingRequest?>(null)
        private set
    var typingShown by mutableStateOf(false)
        private set

    val shownOn: Int get() = if (presentation != null || activity != null || launching) displayId else -1
    val attached: Boolean get() = presentation != null || activity != null
    var available by mutableStateOf(false)
        private set

    fun startTyping(request: TypingRequest) {
        typing = request
        showTyping()
    }

    fun stopTyping() {
        typing = null
        typingShown = false
    }

    fun stopTyping(request: TypingRequest) {
        if (typing === request) stopTyping()
    }

    fun showTyping() {
        if (typing == null) return
        // Android can keep the system launcher as the IME target behind a Presentation.
        presentation?.let { replacePresentation(it.host, it) }
        typingShown = true
    }

    fun finishTyping() {
        val request = typing
        hideTyping()
        request?.close()
    }

    fun hideTyping() {
        typingShown = false
    }

    fun updateTyping(value: TextFieldValue) {
        val request = typing ?: return
        if (request.value != value) request.value = value
    }

    private var appContext: Context? = null

    /** Docked only: the panel's moves, for the handheld to read in files/tv-output.log. */
    private fun dockLog(what: String) {
        val context = appContext ?: return
        if (com.droiddeck.launcher.TvOutput.enabled(context)) com.droiddeck.launcher.TvOutput.log(context, "phone panel: $what")
    }

    fun show(context: Context, display: Int, task: Int) {
        appContext = context.applicationContext
        if (shownOn != display) dockLog("show on display $display for task $task")
        if (shownOn == display) { ownerTask = task; return }
        hide()
        displayId = display
        ownerTask = task
        ownerYielded = false
        ownerPaused = false
        launching = true
        val host = context as? ComponentActivity
        val target = host?.getSystemService(Context.DISPLAY_SERVICE)
            ?.let { (it as android.hardware.display.DisplayManager).getDisplay(display) }
        if (host != null && target != null) {
            val shown = runCatching { DualScreenPresentation(host, target).also { it.show() } }
            if (shown.isSuccess) {
                presentation = shown.getOrThrow()
                launching = false
                return
            }
            android.util.Log.w("DualScreenPanel", "bottom panel presentation failed; falling back to an activity", shown.exceptionOrNull())
        }
        val intent = Intent(context, DualScreenActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
        runCatching {
            context.startActivity(intent, ActivityOptions.makeBasic().setLaunchDisplayId(display).toBundle())
        }.onFailure { launching = false; displayId = -1 }
    }

    /**
     * The panel on a presentation window sits above every activity on its screen, so an app launched there stays hidden behind it.
     * Swapping the panel for a task of its own puts the app above it, and closing the app shows the panel again.
     * Launches requested while the swap is under way wait for it and run in the order they were asked for.
     */
    fun makeRoomForApp(context: Context, display: Int, launch: () -> Unit) {
        pendingLaunches?.let { it.add(launch); return }
        val shown = presentation
        if (shown == null || displayId != display) { launch(); return }
        replacePresentation(context, shown, launch)
    }

    private fun replacePresentation(
        context: Context,
        shown: DualScreenPresentation,
        launch: (() -> Unit)? = null,
    ) {
        pendingLaunches = listOfNotNull(launch).toMutableList()
        val generation = ++handoffGeneration
        handoffWaited = 0
        launching = true
        val intent = Intent(context, DualScreenActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            .putExtra(EXTRA_HANDOFF, generation)
        val started = runCatching {
            context.startActivity(intent, ActivityOptions.makeBasic().setLaunchDisplayId(displayId).toBundle())
        }.isSuccess
        if (started || launch != null) {
            presentation = null
            shown.dismiss()
        }
        if (started) {
            handoffPoll.run()
        } else {
            launching = false
            if (presentation == null) displayId = -1
            releaseLaunches()
        }
    }

    private var pendingLaunches: MutableList<() -> Unit>? = null
    private var handoffWaited = 0
    private var handoffGeneration = 0
    internal const val EXTRA_HANDOFF = "handoff"
    private val handoffHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val handoffPoll = object : Runnable {
        override fun run() {
            if (pendingLaunches == null) return
            if (activity != null || handoffWaited >= APP_WAIT_MS) releaseLaunches()
            else { handoffWaited += APP_POLL_MS; handoffHandler.postDelayed(this, APP_POLL_MS.toLong()) }
        }
    }

    private fun releaseLaunches() {
        val waiting = pendingLaunches ?: return
        pendingLaunches = null
        handoffHandler.removeCallbacks(handoffPoll)
        waiting.forEach { it() }
    }

    private fun dropLaunches() {
        pendingLaunches = null
        handoffHandler.removeCallbacks(handoffPoll)
    }

    private const val APP_POLL_MS = 100
    private const val APP_WAIT_MS = 2000

    fun hide() {
        if (presentation != null || activity != null || launching) dockLog("hide (display $displayId)")
        dropLaunches()
        stopTyping()
        launching = false
        displayId = -1
        presentation?.dismiss()
        presentation = null
        activity?.finishAndRemoveTask()
        activity = null
    }

    internal fun hidePhonePanel() {
        if (shownOn == Display.DEFAULT_DISPLAY) hide()
    }

    fun hide(task: Int) {
        if (ownerTask == task || ownerTask < 0) hide()
    }

    internal fun attach(host: DualScreenActivity): Boolean {
        if (!launching && activity == null) {
            dockLog("an unexpected panel activity closes itself (task ${host.taskId})")
            return false
        }
        dockLog("panel activity attached (task ${host.taskId})")
        presentation?.dismiss()
        presentation = null
        if (activity !== host) activity?.finishAndRemoveTask()
        activity = host
        launching = false
        val waiting = pendingLaunches
        val generation = host.intent?.getIntExtra(EXTRA_HANDOFF, -1) ?: -1
        handoffHandler.post { if (pendingLaunches === waiting && generation == handoffGeneration) releaseLaunches() }
        return true
    }

    fun yieldTo(task: Int, app: Boolean) {
        if (ownerTask != task) return
        ownerYielded = app
        if (app) openedAppAt = android.os.SystemClock.uptimeMillis()
    }

    private var openedAppAt = 0L

    /** Trampolines such as Gemini's hand the front end its focus back for a moment before their own screen covers it. */
    fun openedAppWithin(ms: Long, now: Long): Boolean = openedAppAt > 0 && now - openedAppAt < ms

    fun opensOutside(own: String, target: String?): Boolean = target != null && target != own

    fun outsideLaunchDisplay(own: Int): Int? = own.takeIf { shownOn >= 0 && shownOn != it }

    fun ownerPaused(task: Int, paused: Boolean) {
        if (ownerTask == task) ownerPaused = paused
    }

    internal fun focusTask(fromPanel: Boolean): Int? {
        if (ownerYielded || catchingPress || (ownerPaused && !fromPanel)) return null
        return ownerTask.takeIf { it >= 0 }
    }

    private const val PRESS_WAITS_MS = 6_000L
    private var pressDueAt = 0L

    /** The panel holds the focus for a moment to take a press Android still keeps for the phone. */
    internal var catchingPress = false

    /**
     * A controller tied to the phone was handed to the TV that just connected. Android gave the TV the focus first, so a
     * press made in between waits for a window here and would have the app reported as frozen; the panel takes it.
     */
    internal fun catchPress(now: Long = android.os.SystemClock.uptimeMillis()) {
        pressDueAt = now
        activity?.catchPress()
    }

    internal fun takePressDue(now: Long = android.os.SystemClock.uptimeMillis()): Boolean {
        val due = pressDueAt > 0 && now - pressDueAt < PRESS_WAITS_MS
        pressDueAt = 0L
        return due
    }

    internal fun returnFocus(context: Context, fromPanel: Boolean = false) {
        val task = focusTask(fromPanel) ?: return
        dockLog("moves task $task to the front (returnFocus)")
        runCatching { (context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager).moveTaskToFront(task, 0) }
    }

    /** Home on the phone: an app opened over the panel would otherwise be what the closing home activity uncovers. */
    fun toFront(context: Context) {
        val host = activity ?: return
        dockLog("moves its own task ${host.taskId} to the front (Home)")
        moveTaskToFront(context, host.taskId)
    }

    internal fun bringOwnerToFront(context: Context) {
        val task = ownerTask
        if (!ownerYielded || task < 0 || !com.droiddeck.launcher.TvOutput.docked(context)) return
        dockLog("moves task $task to the front (bringOwnerToFront)")
        moveTaskToFront(context, task)
    }

    /** Another app's player opens on this screen; the TV keeps what it shows. */
    internal fun openPlayer(context: Context, model: DualPanelModel, music: Music) {
        val app = music.app
        if (app == null) {
            model.onSelect("soundtracks")
            bringOwnerToFront(context)
            return
        }
        runCatching { HomeApp.launch(context, app, displayId.takeIf { it >= 0 }) }.onFailure {
            android.util.Log.w("DualScreenPanel", "${app.packageName} did not open", it)
            android.widget.Toast.makeText(context, context.getString(R.string.android_app_open_failed_primary, app.label), android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    internal fun reclaimFocus(context: Context) {
        val task = focusTask(true) ?: return
        dockLog("moves task $task to the front (reclaimFocus)")
        moveTaskToFront(context, task)
    }

    fun moveTaskToFront(context: Context, task: Int) {
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
        runCatching {
            manager.appTasks.firstOrNull {
                @Suppress("DEPRECATION")
                (if (android.os.Build.VERSION.SDK_INT >= 29) it.taskInfo.taskId else it.taskInfo.persistentId) == task
            }?.moveToFront() ?: manager.moveTaskToFront(task, 0)
        }
    }

    internal fun detach(host: DualScreenActivity) {
        if (activity === host) {
            activity = null
            displayId = -1
        }
    }

    internal fun detach(host: DualScreenPresentation) {
        if (presentation === host) {
            presentation = null
            displayId = -1
        }
    }
}

class DualScreenActivity : ComponentActivity() {
    private companion object {
        const val CATCH_MS = 300L
        const val CATCH_LIMIT_MS = 1_500L
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!DualScreenPanel.attach(this)) {
            finishAndRemoveTask()
            return
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        window.decorView.defaultFocusHighlightEnabled = false
        applyImmersiveMode()
        setContent {
            val model = DualScreenPanel.model
            val request = DualScreenPanel.typing
            val typingOn = request != null && DualScreenPanel.typingShown
            LaunchedEffect(typingOn) { acceptFocus(typingOn) }
            val music = if (dimming && model != null) rememberMusic(model.soundtracks, model.androidApps, true) else null
            DroidDeckTheme(model?.theme, appScale = model?.appScale ?: com.droiddeck.launcher.core.AppUiPrefs.DEFAULT_SCALE) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    if (request != null && typingOn) TypingPanel(request) { if (DualScreenPanel.typing === request) DualScreenPanel.finishTyping() }
                    // An app that is not a game (YouTube, a browser) on the TV gets the default panel, not the game companion.
                    else if (model != null && ShelfCompanion.shown && CompanionQuit.app?.game != false) ShelfCompanionPanel(model, ShelfCompanion.focused, dim.takeIf { dimming }, music)
                    else if (model != null) DualPanelContent(model, dim.takeIf { dimming }, music)
                    PhoneDimCover(dim)
                }
            }
        }
    }

    private fun acceptFocus(on: Boolean) {
        if (on) {
            unfocusPending = false
            window.clearFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
            runCatching { (getSystemService(ACTIVITY_SERVICE) as android.app.ActivityManager).moveTaskToFront(taskId, 0) }
        } else {
            unfocusPending = true
            DualScreenPanel.returnFocus(this, fromPanel = true)
            window.decorView.postDelayed({
                if (!unfocusPending || DualScreenPanel.typingShown) return@postDelayed
                if (window.decorView.hasWindowFocus()) DualScreenPanel.returnFocus(this, fromPanel = true) else dropFocus()
            }, 400)
        }
    }

    private var unfocusPending = false

    private var catching = false

    private val pressCaught = Runnable {
        catching = false
        DualScreenPanel.catchingPress = false
        if (!DualScreenPanel.typingShown) DualScreenPanel.returnFocus(this, fromPanel = true)
    }

    internal fun catchPress() {
        if (!lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) || DualScreenPanel.typingShown) return
        if (!DualScreenPanel.takePressDue() || DualScreenPanel.focusTask(true) == null) return
        catching = true
        DualScreenPanel.catchingPress = true
        com.droiddeck.launcher.TvOutput.log(this, "phone panel: takes the focus for a press made while the TV connected")
        DualScreenPanel.moveTaskToFront(this, taskId)
        window.decorView.removeCallbacks(pressCaught)
        window.decorView.postDelayed(pressCaught, if (window.decorView.hasWindowFocus()) CATCH_MS else CATCH_LIMIT_MS)
    }

    private fun dropFocus() {
        unfocusPending = false
    }

    private val dim by lazy { PhoneDim(this) }
    private var dimming by mutableStateOf(false)

    override fun onResume() {
        super.onResume()
        dimming = com.droiddeck.launcher.TvOutput.docked(this)
        if (dimming) dim.start() else dim.stop()
        if (!DualScreenPanel.typingShown) DualScreenPanel.returnFocus(this)
    }

    override fun onPostResume() {
        super.onPostResume()
        window.decorView.post { catchPress() }
    }

    override fun onStop() {
        dim.stop()
        super.onStop()
    }

    private var topResumed = false

    override fun onTopResumedActivityChanged(isTopResumedActivity: Boolean) {
        super.onTopResumedActivityChanged(isTopResumedActivity)
        topResumed = isTopResumedActivity
        if (isTopResumedActivity && !DualScreenPanel.typingShown) DualScreenPanel.returnFocus(this, fromPanel = true)
    }

    override fun dispatchTouchEvent(event: android.view.MotionEvent): Boolean {
        if (dim.onTouch(event)) return true
        if (event.actionMasked == android.view.MotionEvent.ACTION_DOWN && topResumed && !DualScreenPanel.typingShown) {
            DualScreenPanel.returnFocus(this, fromPanel = true)
        }
        return super.dispatchTouchEvent(event)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            if (DualScreenPanel.catchingPress) {
                window.decorView.removeCallbacks(pressCaught)
                window.decorView.postDelayed(pressCaught, CATCH_MS)
            }
            applyImmersiveMode()
            if (!DualScreenPanel.typingShown) DualScreenPanel.reclaimFocus(this)
        } else if (unfocusPending && !DualScreenPanel.typingShown) dropFocus()
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onBackPressed() {
        if (DualScreenPanel.typingShown) DualScreenPanel.finishTyping()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (DualScreenPanel.catchingPress) {
            if (event.action == KeyEvent.ACTION_DOWN) com.droiddeck.launcher.TvOutput.log(this, "phone panel: caught ${KeyEvent.keyCodeToString(event.keyCode)}")
            return true
        }
        if (DualScreenPanel.typingShown && event.keyCode == KeyEvent.KEYCODE_BUTTON_B) {
            if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) DualScreenPanel.finishTyping()
            return true
        }
        if (topResumed && !DualScreenPanel.typingShown && event.action == KeyEvent.ACTION_DOWN) DualScreenPanel.returnFocus(this, fromPanel = true)
        return super.dispatchKeyEvent(event)
    }

    override fun onDestroy() {
        if (com.droiddeck.launcher.TvOutput.enabled(this)) com.droiddeck.launcher.TvOutput.log(this, "phone panel: activity destroyed (task $taskId, finishing $isFinishing)")
        window.decorView.removeCallbacks(pressCaught)
        if (catching) DualScreenPanel.catchingPress = false
        DualScreenPanel.detach(this)
        super.onDestroy()
    }

    private fun applyImmersiveMode() {
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            or View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION)
    }
}

@Composable
internal fun DualPanelContent(model: DualPanelModel, dim: PhoneDim? = null, music: Music? = null) {
    val context = LocalContext.current
    var tiles by remember(model.title) { mutableStateOf(false) }
    if (model.title == "files" && !tiles && com.droiddeck.launcher.files.FilesPanel { tiles = true }) return
    val colors = MaterialTheme.colorScheme
    val pal = LocalPalette.current
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.app_name), fontSize = 15.sp, fontWeight = FontWeight.Bold, color = pal.signal)
            Spacer(Modifier.size(12.dp))
            val (label, _) = railLabelIcon(model.title)
            Text(stringResource(label), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = colors.onBackground,
                modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (dim != null) {
                CompanionQuitChip(model)
                Spacer(Modifier.size(10.dp))
                CompanionDimChip(dim)
                Spacer(Modifier.size(10.dp))
            }
            PanelClock()
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val columns = if (model.keys.size > 6) 4 else 3
            val rows = (model.keys.size + columns - 1) / columns
            val gap = 12.dp
            val tileHeight = ((maxHeight - gap * (rows - 1)) / rows).coerceAtLeast(64.dp)
            Column(verticalArrangement = Arrangement.spacedBy(gap)) {
                for (row in model.keys.chunked(columns)) {
                    Row(Modifier.fillMaxWidth().height(tileHeight), horizontalArrangement = Arrangement.spacedBy(gap)) {
                        for (key in row) PanelTile(key, key == model.selected, key in model.badges,
                            if (key == "stores") model.storeDownloads else if (key == NavTabs.MORE) model.moreDownloads else 0, Modifier.weight(1f)) {
                            if (key == "files") tiles = false
                            model.onSelect(key)
                            DualScreenPanel.bringOwnerToFront(context)
                        }
                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
        val docked = com.droiddeck.launcher.TvOutput.docked(context)
        if (docked && LabAgentReach.petNeedsPermission) Text(
            stringResource(R.string.lab_pet_float_hint), fontSize = 13.sp, color = colors.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                .clickable(role = Role.Button) { AgentPet.requestFloating(context) }
                .testTag("dual-pet-float").padding(horizontal = 18.dp, vertical = 8.dp),
        )
        val bars = mutableListOf<@Composable (Modifier) -> Unit>()
        if (model.running != null) bars += { modifier ->
            Row(
                modifier.height(56.dp).clip(RoundedCornerShape(16.dp)).background(pal.good.copy(alpha = 0.18f))
                    .clickable(role = Role.Button, onClick = model.onResume).testTag("dual-resume").padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(pal.good))
                Spacer(Modifier.size(12.dp))
                Text(stringResource(R.string.rail_resume_named, model.running), fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                    color = colors.onBackground, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (music != null) bars += { modifier -> PhoneMusicBar(music, modifier) { DualScreenPanel.openPlayer(context, model, music) } }
        if (docked && !LabAgentReach.petOnPhone) bars += { modifier ->
            Row(
                modifier.height(56.dp).clip(RoundedCornerShape(16.dp)).background(pal.signal.copy(alpha = 0.16f))
                    .clickable(role = Role.Button) { LabAgentReach.openChat(context) }
                    .testTag("dual-agent-chat").padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(pal.signal))
                Spacer(Modifier.size(12.dp))
                Text(stringResource(R.string.lab_agent_on_phone), fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                    color = colors.onBackground, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        for (row in bars.chunked(if (LocalConfiguration.current.screenWidthDp >= 600) 2 else 1)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for (bar in row) bar(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun PanelTile(key: String, current: Boolean, badge: Boolean, count: Int, modifier: Modifier, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val pal = LocalPalette.current
    val (label, base) = railLabelIcon(key)
    val icon = if (key == NavTabs.MORE && MoreTabs.inside) Icons.AutoMirrored.Outlined.ArrowBack else base
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier.fillMaxSize().clip(shape)
            .background(if (current) pal.signal.copy(alpha = 0.16f) else colors.surface)
            .border(if (current) 2.dp else 1.dp, if (current) pal.signal else Color.White.copy(alpha = 0.06f), shape)
            .clickable(role = Role.Tab, onClick = onClick).testTag("dual-rail-$key"),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            androidx.compose.animation.Crossfade(icon, animationSpec = Motion.tw(220), label = "panelIcon") { Icon(it, contentDescription = null, tint = if (current) pal.signal else colors.onSurfaceVariant, modifier = Modifier.size(34.dp)) }
            Text(stringResource(label), fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                color = if (current) pal.signal else colors.onBackground, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 6.dp))
        }
        if (badge) Box(Modifier.align(Alignment.TopEnd).padding(12.dp).size(10.dp).clip(CircleShape).background(AttentionAmber))
        if (count > 0) Text(
            if (count > 9) "9+" else count.toString(), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = pal.onSignal,
            modifier = Modifier.align(Alignment.TopEnd).padding(10.dp).clip(RoundedCornerShape(8.dp)).background(pal.signal)
                .padding(horizontal = 6.dp, vertical = 1.dp),
        )
    }
}

@Composable
internal fun PanelClock() {
    val context = LocalContext.current
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            kotlinx.coroutines.delay(60_000L - now % 60_000L)
        }
    }
    Text(android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date(now)), fontSize = 15.sp,
        fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun DualPanelPublisher(s: FrontEndState, selected: String, title: String, onSelect: (String) -> Unit, a: FrontEndActions) {
    val keys = navigationKeys(s)
    val badges = keys.filter { railBadge(s, it) }.toSet()
    val model = DualPanelModel(keys, selected, badges, s.storeDownloadsActive, s.running, s.theme, s.appScale, onSelect, a.onResume, title, railCount(s, NavTabs.MORE), s.soundtracks, s.androidApps)
    androidx.compose.runtime.SideEffect { DualScreenPanel.model = model }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { DualScreenPanel.model = null } }
}

internal fun dualPageStep(event: android.view.KeyEvent): Int? = when (event.keyCode) {
    android.view.KeyEvent.KEYCODE_BUTTON_L2 -> -1
    android.view.KeyEvent.KEYCODE_BUTTON_R2 -> 1
    else -> null
}
