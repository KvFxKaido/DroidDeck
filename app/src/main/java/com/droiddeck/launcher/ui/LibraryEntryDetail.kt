package com.droiddeck.launcher.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.widthIn
import com.droiddeck.launcher.R
import com.droiddeck.launcher.frontend.LibraryArt
import com.droiddeck.launcher.stores.formatBytes

/** The page a Library tap opens for an emulator game, an Android app or a pinned game shortcut: Play, then its settings. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LibraryEntryDetail(
    e: LibraryEntry,
    engine: String?,
    lead: FocusRequester,
    backLabel: String,
    hidden: Boolean,
    onBack: () -> Unit,
    onPlay: () -> Unit,
    onEmulator: (() -> Unit)?,
    onPerformance: (() -> Unit)?,
    onArt: () -> Unit,
    onHide: () -> Unit,
    onOptions: (() -> Unit)?,
) {
    val ctx = LocalContext.current
    val narrow = LocalNarrowPane.current
    val inset = LocalDetailInset.current
    val wide = remember(e.key) { LibraryArt.art(ctx, e.key, tall = false) }
    val art: Any? = wide ?: e.rom?.art ?: e.deck?.art
    val ambient: Any? = art ?: e.app?.icon ?: e.pin?.icon
    val facts = remember(e.key) { entryFacts(e) }
    GameBackdrop(art, ambient, hueOf(e.title), fadeTop = inset.top < 8.dp) {
        Column(Modifier.fillMaxWidth().padding(horizontal = inset.horizontal).padding(top = inset.top)) {
            Rise(0) {
                Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.glass(CircleShape)) { BackLink(backLabel, compact = true, onClick = onBack) }
                    Spacer(Modifier.weight(1f))
                    CompositionLocalProvider(LocalPillButtons provides true) { FavoriteButton(e.favoriteKey) }
                }
            }
            Rise(1) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Spacer(Modifier.height(if (narrow) 8.dp else 20.dp))
                    Text(
                        e.title, fontSize = if (narrow) 30.sp else 40.sp, lineHeight = if (narrow) 34.sp else 45.sp, fontWeight = FontWeight.Black,
                        color = MaterialTheme.colorScheme.onBackground, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        style = TextStyle(shadow = Shadow(Color.Black.copy(alpha = 0.55f), blurRadius = 24f)),
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        SourceBadge(e.source)
                        val line = listOfNotNull(engine, *facts.toTypedArray()).joinToString("  ·  ")
                        if (line.isNotEmpty()) Text(
                            line, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    CompositionLocalProvider(LocalPillButtons provides true, LocalGradientOutline provides true) {
                        PrimaryButton(stringResource(R.string.stores_play), main = true, modifier = Modifier.focusRequester(lead), onClick = onPlay)
                    }
                    CompositionLocalProvider(LocalPillButtons provides true) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(top = 10.dp).glass(RoundedCornerShape(30.dp)).padding(6.dp).widthIn(max = 900.dp),
                        ) {
                            if (onEmulator != null) SecondaryButton(
                                engine?.let { stringResource(R.string.lab_detail_emulator_named, it) } ?: stringResource(R.string.lab_detail_emulator),
                                onClick = onEmulator,
                            )
                            if (onPerformance != null) SecondaryButton(stringResource(R.string.redmagic_perf_title), onClick = onPerformance)
                            SecondaryButton(stringResource(R.string.home_shelf_artwork), onClick = onArt)
                            SecondaryButton(stringResource(if (hidden) R.string.game_unhide else R.string.common_hide), onClick = onHide)
                            if (onOptions != null) SecondaryButton(stringResource(R.string.lab_detail_options), onClick = onOptions)
                        }
                    }
                }
            }
        }
    }
}

/** What the page says under the title: the system and file for a game, the app for an app or shortcut. */
private fun entryFacts(e: LibraryEntry): List<String> {
    e.rom?.let { r ->
        return listOfNotNull(r.system.name, r.file.name, r.file.length().takeIf { it > 0 }?.let(::formatBytes))
    }
    e.deck?.let { d ->
        return listOfNotNull(d.hostPath.name, d.hostPath.length().takeIf { it > 0 }?.let(::formatBytes))
    }
    e.pin?.let { return listOf(it.appLabel) }
    e.app?.let { return listOf(it.packageName) }
    return emptyList()
}
