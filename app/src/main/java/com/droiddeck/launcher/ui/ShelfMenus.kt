package com.droiddeck.launcher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.droiddeck.launcher.R

internal val SHELF_SURFACE = Color(0xFF161616)

private val shelfColors = darkColorScheme(
    primary = SHELF_RING, onPrimary = Color.Black, secondary = Color.LightGray,
    background = Color.Black, onBackground = Color.White,
    surface = SHELF_SURFACE, surfaceTint = SHELF_SURFACE, surfaceContainerHigh = SHELF_SURFACE,
    onSurface = Color.White, surfaceVariant = Color(0xFF282828), onSurfaceVariant = Color.LightGray,
    outline = Color.Gray, outlineVariant = Color.DarkGray,
)

@Composable
internal fun ShelfTheme(content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalPalette provides Themes.byId(Themes.PAPER), LocalSolidPalette provides null, LocalFrost provides null,
    ) {
        MaterialTheme(colorScheme = shelfColors, content = content)
    }
}

internal class ShelfMenuRow(
    val label: String, val checked: Boolean? = null, val icon: ImageVector? = null, val onClick: () -> Unit,
)

@Composable
private fun Modifier.menuAction(onClick: () -> Unit, role: Role = Role.Button): Modifier {
    val input = LocalShelfInput.current
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(16.dp)
    return this.clip(shape)
        .shelfHighlight(focused, shape)
        .onFocusChanged {
            focused = it.isFocused
            if (focused) ShelfSounds.play(input?.focusArrived())
        }
        .controllerConfirm(onClick = onClick)
        .clickable(role = role, onClick = onClick)
}

@Composable
internal fun ShelfMenu(title: String, rows: List<ShelfMenuRow>, confirm: String? = null, start: Int = 0, onDismiss: () -> Unit) {
    val returnFocus = remember { FocusRequester() }
    var activated by remember { mutableStateOf(start) }
    val colors = MaterialTheme.colorScheme
    val input = LocalShelfInput.current
    fun back() {
        if (input != null) ShelfSounds.play(ShelfCue.BACK)
        onDismiss()
    }
    Dialog(onDismissRequest = ::back) {
        if (LocalWindowInfo.current.isWindowFocused) ShelfMenuFocus(returnFocus)
        Column(
            Modifier.trackShelfInput().width(360.dp).heightIn(max = 520.dp).clip(RoundedCornerShape(24.dp))
                .background(colors.surface).controllerBack(::back).padding(10.dp),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(start = 12.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    title, Modifier.weight(1f), fontSize = 19.sp, lineHeight = 23.sp, fontWeight = FontWeight.Bold,
                    color = colors.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                Row(
                    Modifier.then(if (rows.isEmpty()) Modifier.focusRequester(returnFocus) else Modifier)
                        .menuAction({ if (input?.showFocus == false) back() else onDismiss() }).heightIn(min = 44.dp).padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ShelfPrompts {
                        Box(Modifier.size(18.dp).border(1.dp, colors.onSurfaceVariant, CircleShape), contentAlignment = Alignment.Center) {
                            Text("B", fontSize = 11.sp, lineHeight = 12.sp, color = colors.onSurface)
                        }
                    }
                    Text(confirm ?: stringResource(R.string.common_cancel), fontSize = 14.sp, color = colors.onSurfaceVariant)
                }
            }
            Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp).height(1.dp).background(colors.onSurface.copy(alpha = 0.12f)))
            Column(
                Modifier.padding(top = 6.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                rows.forEachIndexed { i, row ->
                    val checked = row.checked
                    val activate = {
                        activated = i
                        row.onClick()
                    }
                    Row(
                        Modifier.fillMaxWidth().then(if (i == activated.coerceIn(rows.indices)) Modifier.focusRequester(returnFocus) else Modifier)
                            .then(if (checked == null) Modifier else Modifier.semantics { toggleableState = ToggleableState(checked) })
                            .menuAction(activate, if (checked == null) Role.Button else Role.Checkbox)
                            .heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        row.icon?.let { Icon(it, null, Modifier.size(22.dp), tint = colors.onSurfaceVariant) }
                        Text(
                            row.label, Modifier.weight(1f), fontSize = 17.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium,
                            color = colors.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                        if (checked != null) Icon(
                            if (checked) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked, null,
                            Modifier.size(22.dp), tint = if (checked) colors.primary else colors.onSurface.copy(alpha = 0.36f),
                        )
                    }
                }
            }
        }
    }
}
