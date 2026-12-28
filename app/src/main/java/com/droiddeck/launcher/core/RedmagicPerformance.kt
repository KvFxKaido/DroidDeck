package com.droiddeck.launcher.core

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import com.droiddeck.launcher.GameSpaceGames
import com.droiddeck.launcher.HomeApp
import com.droiddeck.launcher.session.SessionEvents
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

object RedmagicPerformance {
    private const val TAG = "RedmagicPerformance"
    const val LEAVE = 0
    const val ECO = 100
    const val BALANCE = 200
    const val RISE = 300
    val CHOICES = listOf(LEAVE, ECO, BALANCE, RISE)

    private const val MODES = "NubiaperformanceMode"
    private const val DIABLO = "db_game_chicken_value"
    private const val SPLIT = "---droiddeck---"
    private const val SETTINGS = "redmagic_performance"
    private const val STATE = "redmagic-performance-state"
    private const val APPLIED = "applied"
    private const val PREVIOUS = "previous"
    private val SAFE = Regex("[A-Za-z0-9_.+,-]+")
    private val VALUE = Regex("[0-9]{1,5}")

    private val worker = Executors.newSingleThreadScheduledExecutor { Thread(it, "redmagic-performance").apply { isDaemon = true } }
    @Volatile private var supported: Boolean? = null
    @Volatile private var wanted: Int? = null
    @Volatile private var inSession = false
    @Volatile private var retryAfter = 0L
    @Volatile private var failures = 0
    private val RETRY_MS = longArrayOf(3_000L, 10_000L, 30_000L, 60_000L)
    private const val TIMED_TRIES = 6
    /** The one retry that is waiting. Only the worker thread touches it. */
    private var pending: ScheduledFuture<*>? = null
    private val watchLock = Any()
    private var diabloWatch: ContentObserver? = null
    /**
     * Held while the session's game is taken in and the work for it is queued, so two callers cannot queue
     * their modes in the wrong order, and a retry cannot bring a session back that has just ended. Only
     * settings are read under it; the phone is asked on the worker.
     */
    private val gameLock = Any()
    /**
     * Counts the work queued for the phone. Work that a newer piece has overtaken is not started, and if it
     * was already running and fails, it leaves the retrying to the newer piece.
     */
    @Volatile private var ticket = 0
    /**
     * What REDMAGIC held when a mode was first tried and could not be set. The next try compares against it,
     * to tell a mode picked in the overlay in between from the one that was there all along.
     */
    @Volatile private var seen: String? = null
    /** A mode picked in DroidDeck's own menu is set whatever the overlay was changed to before it. */
    @Volatile private var insist = false

    /**
     * Goes up when what REDMAGIC holds may have changed (a mode was set or put back, or the Diablo list
     * changed), so a row that shows it reads it again.
     */
    var revision by mutableIntStateOf(0)
        private set

    private fun changed() {
        Handler(Looper.getMainLooper()).post { revision++ }
    }

    fun supported(context: Context): Boolean =
        supported ?: runCatching { HomeApp.hasGameSpace(context.applicationContext) }.getOrDefault(false).also { supported = it }

    private fun settings(context: Context) = context.applicationContext.getSharedPreferences(SETTINGS, Context.MODE_PRIVATE)
    private fun state(context: Context) = context.applicationContext.getSharedPreferences(STATE, Context.MODE_PRIVATE)

    fun default(context: Context): Int = settings(context).getInt("mode", LEAVE).takeIf { it in CHOICES } ?: LEAVE

    fun setDefault(context: Context, mode: Int) {
        require(mode in CHOICES)
        settings(context).edit().putInt("mode", mode).apply()
    }

    fun forGame(context: Context, game: String): Int? =
        settings(context).takeIf { it.contains("game.$game.mode") }?.getInt("game.$game.mode", LEAVE)?.takeIf { it in CHOICES }

    fun setForGame(context: Context, game: String, mode: Int?) {
        require(mode == null || mode in CHOICES)
        settings(context).edit().apply { if (mode == null) remove("game.$game.mode") else putInt("game.$game.mode", mode) }.apply()
    }

    /**
     * "Reset all settings": the default goes back to leaving the mode to REDMAGIC, and with [games] every
     * game's own mode goes too. A mode still to be put back is kept, since that is owed to the phone.
     */
    fun reset(context: Context, games: Boolean) {
        val prefs = settings(context)
        prefs.edit().apply {
            remove("mode")
            remove(OWN)
            if (games) prefs.all.keys.filter { it.startsWith("game.") }.forEach { remove(it) }
        }.commit()
    }

    internal fun pick(forGame: Int?, default: Int): Int = forGame ?: default

    internal fun retryDelay(failures: Int): Long = RETRY_MS[(failures - 1).coerceIn(0, RETRY_MS.lastIndex)]

    internal fun readCommand() = "settings get global $MODES; echo $SPLIT; settings get global $DIABLO"

    internal fun writeCommand(list: String): String {
        require(SAFE.matches(list))
        return "settings put global $MODES '$list'"
    }

    internal class Read(val list: String, val diablo: String)

    internal fun parse(output: String): Read? {
        val parts = output.split(SPLIT)
        if (parts.size != 2) return null
        val list = parts[0].trim('\n', '\r').takeIf { it != "null" && SAFE.matches(it) } ?: return null
        return Read(list, parts[1].trim('\n', '\r').takeIf { it != "null" }.orEmpty())
    }

    internal fun entry(list: String, pkg: String): String? =
        list.split(',').firstOrNull { it.startsWith("$pkg+") }?.removePrefix("$pkg+")?.takeIf { VALUE.matches(it) }

    internal fun withEntry(list: String, pkg: String, value: String): String? {
        if (!VALUE.matches(value) || entry(list, pkg) == null) return null
        return list.split(',').joinToString(",") { if (it.startsWith("$pkg+")) "$pkg+$value" else it }
    }

    /** The list with [pkg] added, or null when it is already in it. */
    internal fun withNewEntry(list: String, pkg: String, mode: Int): String? {
        if (list.split(',').any { it.startsWith("$pkg+") }) return null
        val end = if (list.endsWith(",")) "," else ""
        return "${list.trimEnd(',')},$pkg+$mode$end"
    }

    internal fun inDiablo(diablo: String, pkg: String): Boolean = diablo.split(',').any { it == pkg }

    internal fun change(read: Read, pkg: String, value: String): String? {
        if (inDiablo(read.diablo, pkg) || entry(read.list, pkg) == value) return null
        return withEntry(read.list, pkg, value)
    }

    /**
     * Between a try that could not set the mode and the next one, the entry changed to a value this was not
     * going to write: it was picked in REDMAGIC's overlay. It is kept, like any overlay pick during a game.
     */
    internal fun pickedMeanwhile(first: String, current: String, mode: String): Boolean = current != first && current != mode

    internal sealed interface PutBack {
        data class Write(val list: String) : PutBack
        object Done : PutBack
        data class Wait(val why: String) : PutBack
    }

    /**
     * The earlier mode goes back whatever the entry holds now: a mode picked in REDMAGIC's own overlay
     * while a game runs lasts for that session, like the game's mode it replaced.
     */
    internal fun putBack(read: Read, pkg: String, previous: String): PutBack {
        val now = entry(read.list, pkg) ?: return PutBack.Wait("no entry for $pkg")
        if (now == previous) return PutBack.Done
        if (inDiablo(read.diablo, pkg)) return PutBack.Wait("Diablo is on")
        return withEntry(read.list, pkg, previous)?.let { PutBack.Write(it) } ?: PutBack.Done
    }

    /** A launch extra naming the game a DroidDeck session runs when it has no Steam app id, for its mode. */
    const val EXTRA_GAME = "com.droiddeck.launcher.redmagic.GAME"

    /** What REDMAGIC holds for an app, read back to show in the in-game menu. */
    sealed interface AppMode {
        data class Held(val value: String, val diablo: Boolean) : AppMode
        object NotListed : AppMode
        data class Failed(val why: String) : AppMode
    }

    internal fun appMode(read: Read, pkg: String): AppMode =
        entry(read.list, pkg)?.let { AppMode.Held(it, inDiablo(read.diablo, pkg)) } ?: AppMode.NotListed

    fun readAppMode(context: Context, pkg: String, done: (AppMode) -> Unit) {
        val app = context.applicationContext
        worker.execute {
            val held = readApp(app, pkg)
            done(if (held == AppMode.NotListed && GameSpaceGames.hasPackage(app, pkg) && addNow(app, pkg)) readApp(app, pkg) else held)
        }
    }

    /** REDMAGIC gives an app put in Game Space from outside no mode, and a mode can only be changed for an app that has one. */
    fun addApp(context: Context, pkg: String) {
        val app = context.applicationContext
        if (supported(app)) worker.execute { addNow(app, pkg) }
    }

    internal fun addNow(app: Context, pkg: String): Boolean = runCatching {
        val read = parse(phone(app, readCommand())) ?: error("the mode list could not be read")
        withNewEntry(read.list, pkg, BALANCE)?.let { phone(app, writeCommand(it)) }
        Log.i(TAG, "$pkg has a mode")
    }.onFailure { Log.w(TAG, "$pkg was not given a mode: ${it.message}") }.isSuccess

    fun writeAppMode(context: Context, pkg: String, mode: Int, done: (AppMode) -> Unit) {
        require(mode in CHOICES && mode != LEAVE)
        val app = context.applicationContext
        worker.execute {
            val now = runCatching {
                val read = parse(WirelessAdbFix.shell(app, readCommand())) ?: error("the mode list could not be read")
                change(read, pkg, mode.toString())?.let { WirelessAdbFix.shell(app, writeCommand(it)) }
            }.exceptionOrNull()
            done(now?.let { AppMode.Failed(it.message ?: it.javaClass.simpleName) } ?: readApp(app, pkg))
        }
    }

    private const val APP_STATE = "redmagic-app-modes"

    /**
     * A game an Android emulator opens, with a mode of its own: the emulator's entry takes that mode when the game starts
     * from DroidDeck, and the emulator's earlier mode is remembered until [restoreApps] puts it back.
     * Docked, the game is on the TV while DroidDeck's panel holds the phone's own screen, and REDMAGIC applies the mode
     * of the app on that screen, so DroidDeck's entry takes the game's mode too.
     */
    fun applyAppForGame(context: Context, pkg: String, game: String, title: String? = null) {
        val app = context.applicationContext
        if (!supported(app)) return
        appGame = AppGame(pkg, game, title)
        val mode = forGame(app, game)?.takeIf { it != LEAVE } ?: return
        val pkgs = if (com.droiddeck.launcher.TvOutput.docked(app) && pkg != app.packageName) listOf(pkg, app.packageName) else listOf(pkg)
        worker.execute { applyModes(app, pkgs, mode, "for $game") }
    }

    /** The Library game now running in an Android app, for the phone companion's mode chip. */
    class AppGame(val pkg: String, val game: String, val title: String?)

    @Volatile var appGame: AppGame? = null
        private set

    /**
     * A mode picked on the phone companion for the Library game on the TV: saved as that game's mode and set now, or,
     * for its app's own mode, the entries this changed go back to what they held.
     */
    fun chooseForAppGame(context: Context, mode: Int?) {
        val app = context.applicationContext
        val running = appGame ?: return
        setForGame(app, running.game, mode)
        if (mode != null && mode != LEAVE) {
            applyAppForGame(app, running.pkg, running.game, running.title)
            return
        }
        worker.execute {
            runCatching {
                val read = parse(WirelessAdbFix.shell(app, readCommand())) ?: error("the mode list could not be read")
                val saved = app.getSharedPreferences(APP_STATE, Context.MODE_PRIVATE)
                val earlier = saved.all.mapNotNull { (k, v) -> (v as? String)?.let { k to it } }.toMap()
                val (list, done) = putBackApps(read, earlier)
                if (list != null) WirelessAdbFix.shell(app, writeCommand(list))
                saved.edit().apply { done.forEach { remove(it) } }.commit()
                done.forEach { appWanted.remove(it) }
                changed()
                Log.i(TAG, "${running.game} back on its app's own mode: $done")
            }.onFailure { Log.w(TAG, "${running.game} not put back on its app's own mode: ${it.message}") }
        }
    }

    /**
     * Docked, REDMAGIC applies the mode of the app on the phone's own screen, which is DroidDeck's panel, so a mode
     * picked for the app on the TV is set on DroidDeck's entry too, and put back when the front end returns.
     */
    fun followOnPhone(context: Context, mode: Int) {
        val app = context.applicationContext
        if (!supported(app) || mode !in CHOICES || mode == LEAVE || !com.droiddeck.launcher.TvOutput.docked(app)) return
        worker.execute { applyModes(app, listOf(app.packageName), mode, "for the app on the TV") }
    }

    /**
     * Docked, a game on the TV would run in DroidDeck's mode, as [followOnPhone] says, so DroidDeck's entry takes the
     * game's. Only with a mode of DroidDeck's own to go back to, and not over a mode picked for the game in DroidDeck.
     */
    fun followGameOnTv(context: Context, pkg: String) {
        val app = context.applicationContext
        if (!supported(app) || own(app) == LEAVE) return
        worker.execute {
            if (appWanted.containsKey(app.packageName)) return@execute
            val mode = (readApp(app, pkg) as? AppMode.Held)?.value?.toIntOrNull()?.takeIf { it in CHOICES } ?: return@execute
            applyModes(app, listOf(app.packageName), mode, "for $pkg on the TV")
        }
    }

    /** On [worker]: each entry takes [mode], its earlier value kept for [restoreApps]; one in Diablo waits for it to go off. */
    private fun applyModes(app: Context, pkgs: List<String>, mode: Int, why: String) {
        runCatching {
            val read = parse(WirelessAdbFix.shell(app, readCommand())) ?: error("the mode list could not be read")
            val saved = app.getSharedPreferences(APP_STATE, Context.MODE_PRIVATE)
            var list = read.list
            val set = ArrayList<String>()
            for (target in pkgs) {
                val now = entry(list, target)
                if (now == null) { Log.w(TAG, "no entry for $target"); continue }
                if (!saved.contains(target)) check(saved.edit().putString(target, now).commit()) { "earlier mode not saved" }
                appWanted[target] = mode
                if (inDiablo(read.diablo, target)) { Log.i(TAG, "Diablo is on for $target: its mode waits for Diablo to go off"); continue }
                change(Read(list, read.diablo), target, mode.toString())?.let { list = it }
                set += target
            }
            if (appWanted.isNotEmpty()) watchAppDiablo(app)
            check(appWanted.isNotEmpty()) { "no entry could take the mode" }
            if (list != read.list) WirelessAdbFix.shell(app, writeCommand(list))
            changed()
            set
        }.onSuccess {
            Log.i(TAG, "${it.joinToString()} set to $mode $why")
        }.onFailure { Log.w(TAG, "${pkgs.joinToString()} not set $why: ${it.message}") }
    }

    /** The modes [applyAppForGame] set for the game now running, set again when Diablo goes off for their app. */
    private val appWanted = java.util.concurrent.ConcurrentHashMap<String, Int>()
    private var appDiabloWatch: ContentObserver? = null

    private fun watchAppDiablo(app: Context) {
        synchronized(watchLock) {
            if (appDiabloWatch != null) return
            val main = Handler(Looper.getMainLooper())
            val watch = object : ContentObserver(main) {
                override fun onChange(selfChange: Boolean) {
                    worker.execute { applyAppWanted(app) }
                    // REDMAGIC may write the app's own mode back just after the Diablo list changes.
                    main.postDelayed({ worker.execute { applyAppWanted(app) } }, 2_000L)
                }
            }
            runCatching { app.contentResolver.registerContentObserver(Settings.Global.getUriFor(DIABLO), false, watch) }
                .onSuccess { appDiabloWatch = watch }
                .onFailure { Log.w(TAG, "the Diablo list is not watched for app modes: ${it.message}") }
        }
    }

    private fun unwatchAppDiablo(app: Context) {
        synchronized(watchLock) {
            appDiabloWatch?.let { runCatching { app.contentResolver.unregisterContentObserver(it) } }
            appDiabloWatch = null
        }
    }

    private fun applyAppWanted(app: Context) {
        if (appWanted.isEmpty()) return
        runCatching {
            val read = parse(WirelessAdbFix.shell(app, readCommand())) ?: error("the mode list could not be read")
            var list = read.list
            val set = appWanted.filterKeys { !inDiablo(read.diablo, it) }
            for ((pkg, mode) in set) change(Read(list, read.diablo), pkg, mode.toString())?.let { list = it }
            if (list != read.list) {
                WirelessAdbFix.shell(app, writeCommand(list))
                Log.i(TAG, "set again after a Diablo change: ${set.keys.joinToString()}")
                changed()
            }
        }.onFailure { Log.w(TAG, "app modes not set after a Diablo change: ${it.message}") }
    }

    /** The emulators' earlier modes, put back once DroidDeck is in front again. One that cannot go back yet (Diablo) stays remembered. */
    fun restoreApps(context: Context) {
        val app = context.applicationContext
        appWanted.clear()
        appGame = null
        unwatchAppDiablo(app)
        val saved = app.getSharedPreferences(APP_STATE, Context.MODE_PRIVATE)
        if (saved.all.isEmpty()) return
        worker.execute {
            runCatching {
                val read = parse(WirelessAdbFix.shell(app, readCommand())) ?: error("the mode list could not be read")
                val earlier = saved.all.mapNotNull { (k, v) -> (v as? String)?.let { k to if (k == app.packageName) backTo(app, it) else it } }.toMap()
                val (list, done) = putBackApps(read, earlier)
                if (list != null) WirelessAdbFix.shell(app, writeCommand(list))
                saved.edit().apply { done.forEach { remove(it) } }.commit()
                Log.i(TAG, "earlier modes put back: $done")
            }.onFailure { Log.w(TAG, "earlier modes not put back yet: ${it.message}") }
        }
    }

    /** The list with each app's earlier mode back (null when nothing changes), and the apps that are done with. */
    internal fun putBackApps(read: Read, earlier: Map<String, String>): Pair<String?, List<String>> {
        var list = read.list
        val done = ArrayList<String>()
        for ((pkg, previous) in earlier) {
            when (val plan = putBack(Read(list, read.diablo), pkg, previous)) {
                is PutBack.Write -> { list = plan.list; done += pkg }
                PutBack.Done -> done += pkg
                is PutBack.Wait -> Unit
            }
        }
        return (list.takeIf { it != read.list }) to done
    }

    private fun readApp(app: Context, pkg: String): AppMode = runCatching {
        appMode(parse(WirelessAdbFix.shell(app, readCommand())) ?: error("the mode list could not be read"), pkg)
    }.getOrElse { AppMode.Failed(it.message ?: it.javaClass.simpleName) }

    /** The game the running session last named, so a mode picked in the in-game menu is saved for it. */
    @Volatile var activeGame: String? = null
        private set

    /**
     * [starts] is for the session's own start. A report from the session's screen passes false: it updates
     * a session that is open, and is dropped once the session has ended, however late it arrives.
     */
    fun onActiveGame(context: Context, game: String?, starts: Boolean = true) {
        val app = context.applicationContext
        synchronized(gameLock) {
            if (!starts && !inSession) return
            activeGame = game?.takeIf { it.isNotBlank() }
            if (!supported(app)) return
            inSession = true
            if (starts) {
                // A session that starts before the last one's put-back ran still holds that one's mode as wanted.
                wanted = null
                retryAfter = 0L
                failures = 0
            }
            watchDiablo(app)
            val want = pick(activeGame?.let { forGame(app, it) }, default(app))
            if (want == wanted || System.currentTimeMillis() < retryAfter) return
            wanted = want
            if (want == LEAVE) {
                // No mode is being tried any more, so what the last try saw says nothing about the next one.
                seen = null
                insist = false
            }
            val mine = ++ticket
            worker.execute { if (want == LEAVE) restore(app, mine) else apply(app, want, mine) }
        }
    }

    /**
     * A mode picked in the in-game menu. It is saved as the running game's own mode, or as the default when the
     * session names no game, so the in-game row and the launch setting are one setting. It applies straight away.
     * [mode] null means "use the default", which only a game has.
     */
    fun chooseNow(context: Context, mode: Int?, game: String? = activeGame) {
        require(mode == null || mode in CHOICES)
        val app = context.applicationContext
        synchronized(gameLock) {
            if (game != null) setForGame(app, game, mode) else setDefault(app, mode ?: LEAVE)
            wanted = null
            retryAfter = 0L
            failures = 0
            insist = inSession
            onActiveGame(app, activeGame, starts = false)
        }
    }

    fun recoverAsync(context: Context) {
        synchronized(gameLock) { if (!inSession) restoreAsync(context) }
    }

    fun restoreAsync(context: Context) {
        val app = context.applicationContext
        synchronized(gameLock) {
            inSession = false
            wanted = null
            retryAfter = 0L
            failures = 0
            activeGame = null
            seen = null
            insist = false
            val mine = ++ticket
            worker.execute { restore(app, mine) }
        }
    }

    private fun apply(app: Context, mode: Int, mine: Int) {
        if (mine != ticket) return
        runCatching {
            val read = parse(WirelessAdbFix.shell(app, readCommand())) ?: error("the mode list could not be read")
            val current = entry(read.list, app.packageName) ?: error("no entry for ${app.packageName}")
            // The value at the first of these tries, which is also the one to put back. Only the newest work keeps it.
            val first = synchronized(gameLock) {
                if (mine != ticket) return
                seen ?: current.also { seen = it }
            }
            check(!inDiablo(read.diablo, app.packageName)) { "Diablo is on" }
            val saved = state(app)
            if (!saved.getBoolean(APPLIED, false) &&
                !saved.edit().putBoolean(APPLIED, true).putString(PREVIOUS, first).commit()
            ) {
                // A failed save still sets the flag in memory. Taken back, so the next try saves before it writes.
                saved.edit().putBoolean(APPLIED, false).remove(PREVIOUS).apply()
                error("previous mode not saved")
            }
            if (mine != ticket) return
            val kept = current.takeIf { !insist && pickedMeanwhile(first, it, mode.toString()) }
            if (kept == null) change(read, app.packageName, mode.toString())?.let { WirelessAdbFix.shell(app, writeCommand(it)) }
            kept
        }.onSuccess { kept ->
            failures = 0
            synchronized(gameLock) {
                // Once this has set its own mode, what an earlier try saw is out of date for everyone: the worker
                // runs one piece at a time, so newer work has not looked yet and must not take this write for
                // an overlay pick. A newer pick's insist is only that pick's to drop.
                if (kept == null || mine == ticket) seen = null
                if (mine == ticket) insist = false
            }
            dropRetry()
            if (kept == null) {
                Log.i(TAG, "performance mode $mode while this game runs")
                SessionEvents.record("redmagic.mode_set", mapOf("mode" to mode, "game" to activeGame))
            } else {
                Log.i(TAG, "a mode picked in the overlay is kept ($kept), not $mode")
                SessionEvents.record("redmagic.mode_kept", mapOf("mode" to kept, "wanted" to mode, "game" to activeGame))
            }
        }.onFailure {
            Log.w(TAG, "mode not set: ${it.message}")
            if (failures == 0) SessionEvents.record("redmagic.mode_not_set", mapOf("mode" to mode, "why" to it.message))
            retryLater(app, mine)
        }
        changed()
    }

    private fun retryLater(app: Context, mine: Int) {
        val wait = synchronized(gameLock) {
            if (mine != ticket) return
            val wait = retryDelay(++failures)
            if (inSession) {
                wanted = null
                retryAfter = System.currentTimeMillis() + wait
            }
            // With Wireless debugging off each try scans for its port, so the timer gives up. The next focus change,
            // menu pick or Diablo change tries again.
            if (failures > TIMED_TRIES) return
            wait
        }
        pending?.cancel(false)
        pending = worker.schedule({ retryNow(app) }, wait, TimeUnit.MILLISECONDS)
    }

    /** Nothing is left to try again once a mode has been set or put back. */
    private fun dropRetry() {
        pending?.cancel(false)
        pending = null
    }

    private fun retryNow(app: Context) {
        val sessionOver = synchronized(gameLock) {
            if (inSession && wanted == null) {
                retryAfter = 0L
                onActiveGame(app, activeGame, starts = false)
            }
            !inSession
        }
        if (sessionOver) restore(app, ticket)
    }

    /**
     * REDMAGIC ignores an app's listed mode while the app is in Diablo. Watching the Diablo list lets a mode
     * that was waiting for Diablo be set, or put back, as soon as it is turned off, not at the next timed retry.
     * The watch is kept for as long as a session runs or a mode is still to be put back, which includes a mode
     * left behind by a session the app did not survive.
     */
    private fun watchDiablo(app: Context) {
        synchronized(watchLock) {
            if (diabloWatch != null) return
            val watch = object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) {
                    worker.execute {
                        Log.i(TAG, "the Diablo list changed")
                        changed()
                        retryNow(app)
                    }
                }
            }
            runCatching { app.contentResolver.registerContentObserver(Settings.Global.getUriFor(DIABLO), false, watch) }
                .onSuccess { diabloWatch = watch }
                .onFailure { Log.w(TAG, "the Diablo list is not watched: ${it.message}") }
        }
    }

    private fun unwatchDiablo(app: Context) {
        synchronized(watchLock) {
            if (inSession) return
            diabloWatch?.let { runCatching { app.contentResolver.unregisterContentObserver(it) } }
            diabloWatch = null
        }
    }

    private fun restore(app: Context, mine: Int) {
        if (!state(app).getBoolean(APPLIED, false)) {
            unwatchDiablo(app)
            holdNow(app)
            return
        }
        watchDiablo(app)
        val previous = state(app).getString(PREVIOUS, null)?.let { backTo(app, it) }
        runCatching {
            if (previous != null) {
                val read = parse(WirelessAdbFix.shell(app, readCommand())) ?: error("the mode list could not be read")
                when (val plan = putBack(read, app.packageName, previous)) {
                    is PutBack.Write -> WirelessAdbFix.shell(app, writeCommand(plan.list))
                    PutBack.Done -> Unit
                    is PutBack.Wait -> error(plan.why)
                }
            }
            if (!state(app).edit().putBoolean(APPLIED, false).remove(PREVIOUS).commit()) {
                // Still owed on disk, so it stays owed in memory and the next try clears it again. That try
                // finds the mode already back and writes nothing to the phone.
                state(app).edit().putBoolean(APPLIED, true).putString(PREVIOUS, previous).apply()
                error("the put-back was not recorded")
            }
        }.onSuccess {
            failures = 0
            dropRetry()
            unwatchDiablo(app)
            Log.i(TAG, "performance mode put back ($previous)")
            SessionEvents.record("redmagic.mode_put_back", mapOf("mode" to previous))
        }.onFailure {
            Log.w(TAG, "mode not put back yet: ${it.message}")
            if (failures == 0) SessionEvents.record("redmagic.mode_not_put_back", mapOf("why" to it.message))
            retryLater(app, mine)
        }
        changed()
    }

    private const val OWN = "own"
    private const val OWN_SETTLE_MS = 1_500L
    private const val OWN_WINDOW_MS = 60_000L
    private const val OWN_WRITES = 3
    internal var phone: (Context, String) -> String = WirelessAdbFix::shell
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private var ownWatch: ContentObserver? = null
    /** When [holdNow] last wrote, so it does not trade writes with something that keeps changing the mode. */
    internal val ownWrites = ArrayDeque<Long>()

    /** The mode DroidDeck itself runs in while no game does, whatever REDMAGIC's overlay is set to. */
    fun own(context: Context): Int = settings(context).getInt(OWN, LEAVE).takeIf { it in CHOICES } ?: LEAVE

    fun setOwn(context: Context, mode: Int) {
        require(mode in CHOICES)
        settings(context).edit().putInt(OWN, mode).commit()
        holdOwn(context)
    }

    /** What DroidDeck's entry goes back to after a game that found it at [before]. */
    internal fun backTo(context: Context, before: String): String = own(context).takeIf { it != LEAVE }?.toString() ?: before

    /** Sets [own] again if something else changed it, now and whenever REDMAGIC's list changes. */
    fun holdOwn(context: Context) {
        val app = context.applicationContext
        if (!supported(app)) return
        val held = own(app) != LEAVE
        synchronized(watchLock) {
            if (held && ownWatch == null) {
                val hold = Runnable { worker.execute { holdNow(app) } }
                val watch = object : ContentObserver(main) {
                    override fun onChange(selfChange: Boolean) {
                        main.removeCallbacks(hold)
                        main.postDelayed(hold, OWN_SETTLE_MS)
                    }
                }
                runCatching { app.contentResolver.registerContentObserver(Settings.Global.getUriFor(MODES), false, watch) }
                    .onSuccess { ownWatch = watch }
                    .onFailure { Log.w(TAG, "the mode list is not watched: ${it.message}") }
            } else if (!held) {
                ownWatch?.let { runCatching { app.contentResolver.unregisterContentObserver(it) } }
                ownWatch = null
            }
        }
        if (held) worker.execute { holdNow(app) }
    }

    /** A game, or a mode picked for the app on the TV, has DroidDeck's entry until it ends. */
    private fun entryInUse(app: Context): Boolean = inSession || appGame != null ||
        com.droiddeck.launcher.ui.CompanionQuit.app?.game == true ||
        state(app).getBoolean(APPLIED, false) ||
        app.getSharedPreferences(APP_STATE, Context.MODE_PRIVATE).contains(app.packageName)

    internal fun holdNow(app: Context) {
        val mode = own(app)
        if (mode == LEAVE || entryInUse(app)) return
        runCatching {
            val read = parse(phone(app, readCommand())) ?: error("the mode list could not be read")
            val list = change(read, app.packageName, mode.toString()) ?: return
            val now = android.os.SystemClock.elapsedRealtime()
            while (ownWrites.isNotEmpty() && now - ownWrites.first() >= OWN_WINDOW_MS) ownWrites.removeFirst()
            if (ownWrites.size >= OWN_WRITES) {
                worker.schedule({ holdNow(app) }, OWN_WINDOW_MS, TimeUnit.MILLISECONDS)
                return
            }
            if (entryInUse(app)) return
            phone(app, writeCommand(list))
            ownWrites.addLast(now)
            Log.i(TAG, "DroidDeck back on its own mode $mode")
            changed()
        }.onFailure { Log.w(TAG, "DroidDeck's own mode not set: ${it.message}") }
    }
}
