package com.droiddeck.launcher.frontend

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

object LibraryArt {
    internal class Chosen(val version: Int, val cover: File?, val wide: File?) {
        fun of(tall: Boolean): File? = if (tall) cover ?: wide else wide ?: cover
    }

    var version by mutableIntStateOf(0)
        private set
    private val known = ConcurrentHashMap<String, Chosen>()

    internal fun folder(key: String): String =
        MessageDigest.getInstance("SHA-1").digest(key.toByteArray(Charsets.UTF_8)).take(10).joinToString("") { "%02x".format(it) }

    private fun dir(context: Context, key: String) = File(context.filesDir, "library-art/${folder(key)}")

    private fun sourceFile(context: Context, key: String, slot: AddedGameArt.Slot) = File(dir(context, key), "source-${slot.key}")

    fun art(context: Context, key: String, tall: Boolean): File? {
        val now = version
        val current = known[key]?.takeIf { it.version == now }
            ?: Chosen(now, chosen(context, key, AddedGameArt.Slot.COVER), chosen(context, key, AddedGameArt.Slot.WIDE)).also { known[key] = it }
        return current.of(tall)
    }

    fun chosen(context: Context, key: String, slot: AddedGameArt.Slot): File? = AddedGameArt.chosen(dir(context, key), slot)

    fun chosenRef(context: Context, key: String, slot: AddedGameArt.Slot): String =
        runCatching { sourceFile(context, key, slot).readText() }.getOrDefault("")

    fun choices(context: Context, key: String, title: String, slot: AddedGameArt.Slot): AddedGameArt.Choices {
        val (found, status) = AddedGameArt.sgdbChoices(context, File(dir(context, key), "sgdb-id"), null, title, slot)
        return AddedGameArt.Choices(found, status)
    }

    fun set(context: Context, key: String, slot: AddedGameArt.Slot, option: AddedGameArt.Option): Boolean {
        if (!AddedGameArt.store(dir(context, key), slot, option)) return false
        runCatching { sourceFile(context, key, slot).writeText(option.full) }
        changed()
        return true
    }

    /** Clears both images: with one left, the view being reset would fall back to it instead of the app icon. */
    fun reset(context: Context, key: String) {
        for (slot in listOf(AddedGameArt.Slot.COVER, AddedGameArt.Slot.WIDE)) {
            chosen(context, key, slot)?.delete()
            sourceFile(context, key, slot).delete()
        }
        changed()
    }

    @Synchronized
    private fun changed() {
        version++
    }
}
