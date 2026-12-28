package com.droiddeck.launcher.playback

import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.SurfaceView
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import java.io.File
import kotlin.concurrent.thread

internal enum class WatchKey { TOGGLE, BACKWARD, FORWARD, PREVIOUS, NEXT, SUBTITLES, INFO, CLOSE, OTHER }

/** Null for the keys Android keeps, such as volume. */
internal fun watchKey(code: Int): WatchKey? = when (code) {
    KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER,
    KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> WatchKey.TOGGLE
    KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MEDIA_REWIND -> WatchKey.BACKWARD
    KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> WatchKey.FORWARD
    KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_PAGE_UP, KeyEvent.KEYCODE_MEDIA_PREVIOUS -> WatchKey.PREVIOUS
    KeyEvent.KEYCODE_BUTTON_R1, KeyEvent.KEYCODE_PAGE_DOWN, KeyEvent.KEYCODE_MEDIA_NEXT -> WatchKey.NEXT
    KeyEvent.KEYCODE_BUTTON_X, KeyEvent.KEYCODE_C, KeyEvent.KEYCODE_CAPTIONS -> WatchKey.SUBTITLES
    KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_BUTTON_Y -> WatchKey.INFO
    KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE -> WatchKey.CLOSE
    in KeyEvent.KEYCODE_BUTTON_A..KeyEvent.KEYCODE_BUTTON_SELECT, KeyEvent.KEYCODE_TAB -> WatchKey.OTHER
    else -> null
}

/** How far a held direction goes at each of its repeats, which Android sends about 20 times a second. */
internal fun watchStepMs(repeats: Int): Long = when {
    repeats % 4 != 0 -> 0L
    repeats < 40 -> 10_000L
    else -> 30_000L
}

/** The full-screen video player. It goes on playing while it is not [shown]. Main thread only. */
@OptIn(UnstableApi::class)
internal object WatchPlayer {
    var shown by mutableStateOf(false)
        private set
    var id by mutableStateOf<String?>(null)
        private set
    var playing by mutableStateOf(false)
        private set
    var buffering by mutableStateOf(false)
        private set
    var durationMs by mutableLongStateOf(0L)
        private set
    var aspect by mutableStateOf<Float?>(null)
        private set
    var cues by mutableStateOf(CueGroup.EMPTY_TIME_ZERO)
        private set
    var subtitle by mutableStateOf<String?>(null)
        private set
    var hasSubtitles by mutableStateOf(false)
        private set
    var hasPrevious by mutableStateOf(false)
        private set
    var hasNext by mutableStateOf(false)
        private set
    var next by mutableStateOf<File?>(null)
        private set
    /** How long until [next] plays, while it is offered over the credits. */
    var nextIn by mutableStateOf<Long?>(null)
        private set
    /** The sound's format, when the phone cannot play it. */
    var silent by mutableStateOf<String?>(null)
        private set
    var failed by mutableStateOf(false)
        private set
    /** Where the user is seeking to, before the player goes there. */
    var seekingTo by mutableStateOf<Long?>(null)
        private set
    /** Counts the presses, each of which brings the controls up again. */
    var presses by mutableIntStateOf(0)
        private set
    /** How many screens that can show the player exist. */
    var hosts = 0

    private var app: Context? = null
    private var controller: MediaController? = null
    private var future: ListenableFuture<MediaController>? = null
    private var view: SurfaceView? = null
    private var wanted: String? = null
    private var offer: WatchNextUp? = null
    private val handler = Handler(Looper.getMainLooper())

    private val commitSeek = Runnable {
        val target = seekingTo ?: return@Runnable
        controller?.seekTo(target)
        seekingTo = null
    }
    private val saveOften = object : Runnable {
        override fun run() {
            save()
            if (playing) handler.postDelayed(this, SAVE_MS)
        }
    }

    private val closeAtEnd = Runnable { if (controller?.playbackState == Player.STATE_ENDED) close() }

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = sync(player)

        override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
            val last = old.mediaItem?.mediaId ?: return
            if (last == new.mediaItem?.mediaId) return
            val length = durationMs
            save(last, if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION) length else old.positionMs, length)
        }

        override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
            failed = false
            nextIn = null
            if (item != null) controller?.takeIf { it.playbackState == Player.STATE_IDLE }?.let(::prepare)
        }

        override fun onTracksChanged(tracks: Tracks) = readTracks(tracks)
        override fun onCues(group: CueGroup) { cues = group }
        override fun onVideoSizeChanged(size: VideoSize) {
            if (size.width > 0 && size.height > 0) aspect = size.width * size.pixelWidthHeightRatio / size.height
        }
        override fun onPlayerError(error: PlaybackException) {
            android.util.Log.w(TAG, "cannot play $id", error)
            failed = true
        }
        override fun onPlaybackStateChanged(state: Int) {
            if (state == Player.STATE_ENDED) handler.post(closeAtEnd)
        }
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            handler.removeCallbacks(saveOften)
            if (isPlaying) handler.postDelayed(saveOften, SAVE_MS) else save()
        }
    }

    private val disconnect = object : MediaController.Listener {
        override fun onDisconnected(gone: MediaController) {
            if (controller === gone) drop()
        }
    }

    fun position(): Long = seekingTo ?: controller?.currentPosition ?: 0L

    /** Plays [file], then what follows it [among] the others, or in its folder. False when there is no screen for it. */
    fun open(context: Context, file: File, among: List<File>? = null): Boolean {
        if (hosts == 0) return false
        app = context.applicationContext
        SoundtrackController.pause(context)
        shown = true
        presses++
        if (id == file.path && controller != null && !failed) {
            controller?.play()
            return true
        }
        wanted = file.path
        failed = false
        thread(name = "watch-folder") {
            val files = among?.takeIf { file in it } ?: WatchFiles.beside(file)
            handler.post { if (wanted == file.path) connect { play(it, files, files.indexOf(file).coerceAtLeast(0)) } }
        }
        return true
    }

    fun show() {
        if (controller != null && id != null) shown = true
        presses++
    }

    /** Leaves the screen; what plays goes on. */
    fun hide() {
        finishSeek()
        nextIn = null
        shown = false
    }

    fun close() {
        finishSeek()
        save()
        shown = false
        wanted = null
        controller?.let {
            // The decoder must let go of the surface before the view takes it away, or it breaks for the next video.
            it.clearVideoSurface()
            it.pause()
            it.stop()
            it.clearMediaItems()
            it.release()
        }
        drop()
    }

    fun pause() {
        controller?.pause()
    }

    fun attach(surface: SurfaceView) {
        view = surface
        controller?.setVideoSurfaceView(surface)
    }

    fun detach(surface: SurfaceView) {
        controller?.clearVideoSurfaceView(surface)
        if (view === surface) view = null
    }

    fun touch() {
        presses++
    }

    fun toggle() {
        presses++
        val c = controller ?: return
        finishSeek()
        when {
            c.isPlaying -> c.pause()
            else -> {
                if (c.playbackState == Player.STATE_IDLE) {
                    failed = false
                    prepare(c)
                }
                c.play()
            }
        }
    }

    fun seekBy(ms: Long) = seekTo(position() + ms)

    fun seekTo(ms: Long) {
        presses++
        if (durationMs <= 0) return
        seekingTo = ms.coerceIn(0, (durationMs - 1_000).coerceAtLeast(0))
        handler.removeCallbacks(commitSeek)
        handler.postDelayed(commitSeek, SEEK_MS)
    }

    fun step(by: Int) {
        presses++
        val c = controller ?: return
        val target = c.currentMediaItemIndex + by
        if (target !in 0 until c.mediaItemCount) return
        handler.removeCallbacks(commitSeek)
        seekingTo = null
        c.seekTo(target, resume(c.getMediaItemAt(target).mediaId))
        c.play()
    }

    /** Called while the player is on screen and [path] is what it plays. */
    fun offerNext(path: String, creditsMs: Long) {
        val c = controller ?: return
        if (c.currentMediaItem?.mediaId != path || next == null || seekingTo != null) return
        val current = offer?.takeIf { it.path == path } ?: WatchNextUp(path, creditsMs, durationMs).also { offer = it }
        nextIn = current.left(c.currentPosition)
        if (nextIn == 0L) step(1)
    }

    fun watchCredits() {
        offer?.declined = true
        nextIn = null
        presses++
    }

    fun cycleSubtitles() {
        presses++
        val c = controller ?: return
        val names = texts(c.currentTracks).map { it.second }
        if (names.isEmpty()) return
        choose(names.getOrNull(names.indexOf(subtitle) + 1))
    }

    /** Takes the pad and keyboard while the player covers the page, whose own keys would act underneath. */
    fun handle(event: KeyEvent): Boolean {
        if (!shown) return false
        val key = watchKey(event.keyCode) ?: return false
        if (key == WatchKey.CLOSE) {
            if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) close()
            return true
        }
        if (event.action != KeyEvent.ACTION_DOWN) return true
        if (nextIn != null && event.repeatCount == 0) {
            if (event.keyCode in CONFIRM) {
                step(1)
                return true
            }
            if (key == WatchKey.INFO) {
                watchCredits()
                return true
            }
            if (key == WatchKey.SUBTITLES) {
                toggle()
                return true
            }
        }
        when (key) {
            WatchKey.BACKWARD -> seekBy(-watchStepMs(event.repeatCount))
            WatchKey.FORWARD -> seekBy(watchStepMs(event.repeatCount))
            else -> if (event.repeatCount == 0) when (key) {
                WatchKey.TOGGLE -> toggle()
                WatchKey.PREVIOUS -> step(-1)
                WatchKey.NEXT -> step(1)
                WatchKey.SUBTITLES -> cycleSubtitles()
                WatchKey.INFO -> touch()
                else -> Unit
            }
        }
        return true
    }

    private fun finishSeek() {
        if (seekingTo == null) return
        handler.removeCallbacks(commitSeek)
        commitSeek.run()
    }

    private fun play(c: MediaController, files: List<File>, index: Int) {
        val items = files.map { file ->
            val episode = WatchFiles.parse(file.name)
            MediaItem.Builder().setMediaId(file.path).setMediaMetadata(
                MediaMetadata.Builder().setTitle(episode.title.ifBlank { file.nameWithoutExtension }).setArtist(episode.show ?: file.parentFile?.name).build(),
            ).build()
        }
        c.setMediaItems(items, index, resume(files[index].path))
        prepare(c)
        c.play()
    }

    /** A failed video can leave the player without its surface, and setting the same view again does nothing. */
    private fun prepare(c: MediaController) {
        view?.let {
            c.clearVideoSurface()
            c.setVideoSurfaceView(it)
        }
        c.prepare()
    }

    private fun connect(block: (MediaController) -> Unit) {
        controller?.let { block(it); return }
        future?.let { MediaController.releaseFuture(it) }
        val context = app ?: return
        val built = MediaController.Builder(context, SessionToken(context, ComponentName(context, SoundtrackService::class.java)))
            .setListener(disconnect).setConnectionHints(Bundle().apply { putBoolean(WatchSession.HINT, true) }).buildAsync()
        future = built
        built.addListener({
            if (future !== built) return@addListener
            val ready = runCatching { built.get() }.onFailure { android.util.Log.w(TAG, "no player", it) }.getOrNull()
            if (ready == null) {
                future = null
                failed = true
                return@addListener
            }
            controller = ready
            ready.addListener(listener)
            view?.let(ready::setVideoSurfaceView)
            block(ready)
        }, ContextCompat.getMainExecutor(context))
    }

    private fun drop() {
        handler.removeCallbacks(saveOften)
        handler.removeCallbacks(commitSeek)
        controller = null
        future = null
        shown = false
        id = null
        playing = false
        buffering = false
        durationMs = 0L
        aspect = null
        cues = CueGroup.EMPTY_TIME_ZERO
        subtitle = null
        hasSubtitles = false
        hasPrevious = false
        hasNext = false
        next = null
        offer = null
        nextIn = null
        silent = null
        failed = false
        seekingTo = null
    }

    private fun sync(player: Player) {
        playing = player.isPlaying
        buffering = player.playbackState == Player.STATE_BUFFERING
        id = player.currentMediaItem?.mediaId
        durationMs = player.duration.takeIf { it > 0 } ?: 0L
        hasPrevious = player.currentMediaItemIndex > 0
        hasNext = player.currentMediaItemIndex < player.mediaItemCount - 1
        next = if (hasNext) File(player.getMediaItemAt(player.currentMediaItemIndex + 1).mediaId) else null
    }

    private fun resume(path: String): Long = app?.let { WatchProgress.of(it, path)?.resumeMs } ?: 0L

    private fun save() {
        val c = controller ?: return
        val ended = c.playbackState == Player.STATE_ENDED
        save(c.currentMediaItem?.mediaId ?: return, if (ended) durationMs else c.currentPosition, durationMs)
    }

    private fun save(path: String, positionMs: Long, lengthMs: Long) {
        app?.let { WatchProgress.save(it, path, offer?.takeIf { it.path == path }?.spot(positionMs) ?: positionMs, lengthMs) }
    }

    private fun prefs() = app?.getSharedPreferences("watch", Context.MODE_PRIVATE)

    private fun texts(tracks: Tracks): List<Pair<Tracks.Group, String>> {
        val groups = tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT && it.length > 0 && it.isTrackSupported(0) }
        val names = groups.map { group ->
            val format = group.getTrackFormat(0)
            val language = format.language?.let { java.util.Locale.forLanguageTag(it).displayLanguage }
            listOfNotNull(language, format.label?.takeIf { !it.equals(language, ignoreCase = true) }).joinToString(" ").ifBlank { "Subtitles" }
        }
        return groups.mapIndexed { i, group -> group to if (names.count { it == names[i] } > 1) "${names[i]} ${i + 1}" else names[i] }
    }

    private fun readTracks(tracks: Tracks) {
        if (tracks.isEmpty) return
        val sound = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
        silent = sound.firstOrNull()?.takeIf { sound.none { group -> group.isSupported } }?.getTrackFormat(0)?.sampleMimeType
        val texts = texts(tracks)
        hasSubtitles = texts.isNotEmpty()
        val chosen = prefs()?.getString(SUBTITLE, null)
        val match = texts.firstOrNull { it.second == chosen }
        subtitle = match?.second
        val c = controller ?: return
        val group = match?.first?.mediaTrackGroup
        val parameters = c.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_TEXT)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, group == null)
            .apply { if (group != null) setOverrideForType(TrackSelectionOverride(group, 0)) }.build()
        if (parameters != c.trackSelectionParameters) c.trackSelectionParameters = parameters
        if (group == null) cues = CueGroup.EMPTY_TIME_ZERO
    }

    private fun choose(name: String?) {
        prefs()?.edit()?.putString(SUBTITLE, name)?.apply()
        controller?.let { readTracks(it.currentTracks) }
    }

    private val CONFIRM = setOf(KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER)
    private const val TAG = "WatchPlayer"
    private const val SUBTITLE = "subtitle"
    private const val SAVE_MS = 5_000L
    private const val SEEK_MS = 350L
}
