package com.droiddeck.launcher.ui

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.util.Log
import com.droiddeck.launcher.runtime.LinuxRuntime
import java.io.File

internal enum class ShelfCue(val file: String) {
    LEFT("page_left.wav"), RIGHT("page_right.wav"), MOVE("select.wav"), CONFIRM("confirm.wav"), BACK("back.wav"),
}

internal class ShelfPageCues {
    private var previous: ShelfPage? = null

    fun turn(to: ShelfPage, fromWatch: Boolean = false): ShelfCue? {
        val from = if (fromWatch) ShelfPage.WATCH else previous
        previous = to
        // Watch silently resets to Games behind the external app.
        if (from == null || from == to || (from == ShelfPage.WATCH && !fromWatch)) return null
        return if (from.turn(1, ShelfPage.entries.size) == to) ShelfCue.RIGHT else ShelfCue.LEFT
    }
}

internal fun stepCue(action: ShelfCommand, changed: Boolean, swipe: Boolean = false): ShelfCue? = when {
    !changed || swipe -> null
    action == ShelfCommand.BACK -> ShelfCue.BACK
    action.isDirection -> ShelfCue.MOVE
    else -> null
}

internal object ShelfSounds {
    private class Bank(val pool: SoundPool, val samples: Map<ShelfCue, Int>)

    @Volatile private var bank: Bank? = null

    @Synchronized
    fun prepare(context: Context) {
        if (bank != null) return
        val folder = File(LinuxRuntime.rootDir(context), "root/.local/share/droiddeck/shelf-sounds")
        if (!folder.isDirectory) return
        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val pool = runCatching {
            SoundPool.Builder().setAudioAttributes(attributes).setMaxStreams(4).build()
        }.getOrElse {
            Log.w("ShelfSounds", "Audio unavailable", it)
            return
        }
        val samples = buildMap {
            for (cue in ShelfCue.entries) {
                val file = File(folder, cue.file)
                if (!file.isFile) continue
                val id = runCatching { pool.load(file.path, 1) }.getOrDefault(0)
                if (id != 0) put(cue, id)
            }
        }
        if (samples.isEmpty()) pool.release() else bank = Bank(pool, samples)
    }

    fun play(cue: ShelfCue?) {
        val audio = bank ?: return
        val id = audio.samples[cue ?: return] ?: return
        val stream = audio.pool.play(id, 1f, 1f, 1, 0, 1f)
        if (Log.isLoggable("ShelfSounds", Log.DEBUG)) Log.d("ShelfSounds", "$cue stream=$stream")
    }
}
