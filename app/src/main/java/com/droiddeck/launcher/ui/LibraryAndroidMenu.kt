package com.droiddeck.launcher.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.droiddeck.launcher.R

/** The menu of an Android app, a game from DroidDeck's own emulators or a pinned shortcut. Only an app can be removed: the others are found automatically. */
@Composable
internal fun LibraryEntryDialog(
    title: String, favorite: Boolean, onFavorite: () -> Unit, onArt: () -> Unit, onPerformance: (() -> Unit)?,
    hidden: Boolean, onHide: () -> Unit, onRemove: (() -> Unit)?, inGameSpace: Boolean? = null, onGameSpace: () -> Unit = {}, onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                TextButton(onClick = onFavorite, modifier = Modifier.focusGlide(CircleShape)) {
                    Text(stringResource(if (favorite) R.string.fm_favorite_remove else R.string.fm_favorite_add))
                }
                TextButton(onClick = onArt, modifier = Modifier.focusGlide(CircleShape)) { Text(stringResource(R.string.library_art_change)) }
                if (onPerformance != null) TextButton(onClick = onPerformance, modifier = Modifier.focusGlide(CircleShape)) { Text(stringResource(R.string.redmagic_perf_title)) }
                if (inGameSpace != null) TextButton(onClick = onGameSpace, modifier = Modifier.focusGlide(CircleShape)) {
                    Text(stringResource(if (inGameSpace) R.string.game_space_remove else R.string.game_space_add))
                }
                TextButton(onClick = onHide, modifier = Modifier.focusGlide(CircleShape)) { Text(stringResource(if (hidden) R.string.game_unhide else R.string.common_hide)) }
                if (onRemove != null) TextButton(onClick = onRemove, modifier = Modifier.focusGlide(CircleShape)) { Text(stringResource(R.string.library_remove)) }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss, modifier = Modifier.focusGlide(CircleShape)) { Text(stringResource(R.string.common_cancel)) } },
    )
}
