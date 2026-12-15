package com.droiddeck.launcher.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.stringResource
import com.droiddeck.launcher.R
import com.droiddeck.launcher.frontend.Library
import com.droiddeck.launcher.stores.Store

/**
 * The owner's colour for each Library source. Upstream's badge is a small coloured corner, and its colours put Steam,
 * Battle.net and Ubisoft (and Android and Xbox, EA and itch...) on near-identical hues; these spread the sources the
 * owner has over twelve swatches far enough apart to tell in that corner. A source can also go back to upstream's colour.
 */
internal object LabSourceColours {
    private const val PREFS = "app-ui"
    private const val PREFIX = "lab-source-colour:"
    private const val UPSTREAM = "upstream"

    class Swatch(val key: String, val name: String, val mark: String, val dot: Color)

    val swatches = listOf(
        Swatch("blue", "Blue", "🔵", Color(0xFF1A9FFF)),
        Swatch("sky", "Sky blue", "🌊", Color(0xFF8FD3FF)),
        Swatch("teal", "Teal", "🩵", Color(0xFF2EC4B6)),
        Swatch("green", "Green", "🟢", Color(0xFF43C443)),
        Swatch("lime", "Lime", "🍏", Color(0xFFB5E61D)),
        Swatch("yellow", "Yellow", "🟡", Color(0xFFFFD60A)),
        Swatch("orange", "Orange", "🟠", Color(0xFFFF8A1F)),
        Swatch("red", "Red", "🔴", Color(0xFFFF4747)),
        Swatch("pink", "Pink", "🩷", Color(0xFFFF5FB4)),
        Swatch("purple", "Purple", "🟣", Color(0xFFA25BFF)),
        Swatch("white", "White", "⚪", Color(0xFFF2F2F2)),
        Swatch("gray", "Gray", "🩶", Color(0xFF8A8F98)),
    )

    /** The sources the picker lists, in the owner's order of use. */
    val sources = listOf(
        Library.SOURCE_STEAM, Library.SOURCE_EMULATION, Library.SOURCE_ANDROID, Store.XBOX.id, Store.UBISOFT.id, Store.EA.id,
        Store.AMAZON.id, Store.ROCKSTAR.id, Store.GOG.id, Store.BATTLENET.id, Library.ADDED, Store.EPIC.id,
        Store.ITCH.id, Store.HUMBLE.id, Store.GAMEJOLT.id,
    )

    private val defaults = mapOf(
        Library.SOURCE_STEAM to "blue", Library.SOURCE_EMULATION to "purple", Library.SOURCE_ANDROID to "teal",
        Store.XBOX.id to "green", Store.UBISOFT.id to "pink", Store.EA.id to "red", Store.AMAZON.id to "orange",
        Store.ROCKSTAR.id to "yellow", Store.GOG.id to "lime", Store.BATTLENET.id to "sky", Library.ADDED to "white",
        Store.EPIC.id to "gray",
    )

    private val picked = mutableStateMapOf<String, String>()
    private var loaded = false
    var picking by mutableStateOf(false)

    fun load(context: Context) {
        if (loaded) return
        loaded = true
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.all.forEach { (k, v) -> if (k.startsWith(PREFIX) && v is String) picked[k.removePrefix(PREFIX)] = v }
    }

    private fun key(source: String) = if (source == Store.STEAM.id) Library.SOURCE_STEAM else source

    /** The swatch key in use for [source], or null when it shows upstream's colour. */
    fun choice(source: String): String? = (picked[key(source)] ?: defaults[key(source)])?.takeIf { it != UPSTREAM }

    fun set(context: Context, source: String, swatch: String?) {
        val value = swatch ?: UPSTREAM
        picked[key(source)] = value
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(PREFIX + key(source), value).apply()
    }

    fun override(source: String): SourceColours? {
        val dot = swatches.firstOrNull { it.key == choice(source) }?.dot ?: return null
        return SourceColours(lerp(dot, Color.Black, 0.78f), lerp(dot, Color.White, 0.55f), dot)
    }
}

/** Source list, then swatches for the chosen source; opened from the Library's Display menu. */
@Composable
internal fun LabSourceColourPicker(context: Context) {
    if (!LabSourceColours.picking) return
    var source by androidx.compose.runtime.remember { mutableStateOf<String?>(null) }
    val current = source
    if (current == null) {
        val rows = LabSourceColours.sources.map { s ->
            val swatch = LabSourceColours.swatches.firstOrNull { it.key == LabSourceColours.choice(s) }
            ShelfMenuRow("${swatch?.mark ?: "▫️"}  ${sourceLabel(s)}  ·  ${swatch?.name ?: stringResource(R.string.lab_source_colour_upstream)}") { source = s }
        }
        ShelfMenu(stringResource(R.string.lab_source_colours), rows, confirm = stringResource(R.string.home_dock_done)) {
            LabSourceColours.picking = false
        }
    } else {
        val choice = LabSourceColours.choice(current)
        val rows = LabSourceColours.swatches.map { w ->
            ShelfMenuRow("${w.mark}  ${w.name}", checked = choice == w.key) { LabSourceColours.set(context, current, w.key); source = null }
        } + ShelfMenuRow(stringResource(R.string.lab_source_colour_upstream), checked = choice == null) {
            LabSourceColours.set(context, current, null); source = null
        }
        ShelfMenu(sourceLabel(current), rows) { source = null }
    }
}
