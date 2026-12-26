package com.droiddeck.launcher.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.droiddeck.launcher.R
import kotlin.math.abs
import kotlin.math.roundToInt

internal val SHELF_HINT_HEIGHT = 40.dp
internal val SHELF_RING = Color(0xFFF2F2F2)

/** Follows Android's animation scale and DroidDeck's own animation switch; at 0 the Shelf snaps. */
private fun <T> shelfTween(ms: Int) = tween<T>((ms * Motion.scale).roundToInt())
private val detailStyle = TextStyle(shadow = Shadow(Color.Black, blurRadius = 8f))

@Composable
internal fun ShelfScaled(scale: Float, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val base = LocalDensity.current
    val density = remember(base, scale) { Density(base.density * scale, base.fontScale) }
    Box(modifier) { CompositionLocalProvider(LocalDensity provides density, content = content) }
}

@OptIn(ExperimentalSharedTransitionApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun ShelfViews(
    entries: List<LibraryEntry>, position: ShelfPosition, engine: ShelfEngine?, axis: Dp, filter: String,
    onFilter: () -> Unit, onStep: (ShelfCommand) -> Unit, onTap: (LibraryEntry) -> Unit, onMenu: (LibraryEntry) -> Unit,
    textScale: Float, modifier: Modifier,
) {
    val selected = entries[position.index]
    val showFocus = shelfFocusVisible()
    SharedTransitionLayout(modifier) {
        AnimatedContent(
            targetState = position.grid, modifier = Modifier.fillMaxSize(),
            transitionSpec = { fadeIn(shelfTween(220)) togetherWith fadeOut(shelfTween(180)) }, label = "Shelf view",
        ) { grid ->
            val visibility = this
            val tile: @Composable (Int, Dp, Modifier) -> Unit = { i, size, placement ->
                val entry = entries[i]
                val active = i == position.index
                val shared = if (active) Modifier.sharedElement(
                    rememberSharedContentState(entry.key), visibility, boundsTransform = { _, _ -> shelfTween(220) },
                ) else Modifier
                ShelfTile(
                    entry, size, active && position.dock == null,
                    placement.then(shared).focusProperties { canFocus = false }
                        .combinedClickable(role = Role.Button, onClick = { onTap(entry) }, onLongClick = { onMenu(entry) }),
                )
            }
            val label = "$filter   ·   ${position.index + 1} / ${entries.size}  ▾"
            if (grid) ShelfGrid(entries, position.index, engine, label, onFilter, showFocus, textScale, tile)
            else ShelfStack(entries.size, position.index, selected.title, engine, axis, label, onFilter, onStep, textScale, tile)
        }
    }
}

@Composable
internal fun ShelfFilter(label: String, onFilter: () -> Unit, modifier: Modifier = Modifier) {
    Text(
        label.uppercase(), color = Color(0xFFE2E2E2), fontWeight = FontWeight.SemiBold, fontSize = 12.sp,
        letterSpacing = 1.sp, style = detailStyle, maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = modifier.focusProperties { canFocus = false }.clickable(onClick = onFilter).padding(vertical = 8.dp),
    )
}

@Composable
private fun ShelfStack(
    count: Int, index: Int, title: String, engine: ShelfEngine?, axis: Dp, filter: String, onFilter: () -> Unit,
    onStep: (ShelfCommand) -> Unit, textScale: Float, tile: @Composable (Int, Dp, Modifier) -> Unit,
) {
    val step by rememberUpdatedState(onStep)
    val at by rememberUpdatedState(index)
    BoxWithConstraints(
        Modifier.fillMaxSize().pointerInput(count) {
            var wheel = 0f
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent()
                    if (event.type != PointerEventType.Scroll) continue
                    event.changes.forEach { wheel += it.scrollDelta.y; it.consume() }
                    var i = at
                    while (wheel >= 1f) {
                        wheel -= 1f
                        if (i < count - 1) { i++; step(ShelfCommand.DOWN) }
                    }
                    while (wheel <= -1f) {
                        wheel += 1f
                        if (i > 0) { i--; step(ShelfCommand.UP) }
                    }
                }
            }
        }.pointerInput(Unit) {
            var drag = 0f
            detectVerticalDragGestures(
                onDragStart = { drag = 0f },
                onVerticalDrag = { change, delta ->
                    change.consume()
                    drag += delta
                    if (abs(drag) >= 24.dp.toPx()) {
                        step(if (drag < 0) ShelfCommand.DOWN else ShelfCommand.UP)
                        drag = 0f
                    }
                },
            )
        },
    ) {
        val side = min(maxHeight * 0.257f, maxWidth * 0.32f)
        val x = axis.coerceIn(side / 2 + 6.dp, maxWidth - side / 2 - 6.dp)
        val radius = if (maxHeight >= 210.dp) 2 else 1
        for (i in (index - radius).coerceAtLeast(0)..(index + radius).coerceAtMost(count - 1)) key(i) {
            val distance = i - index
            val outer = abs(distance) == 2
            val offset by animateDpAsState(
                side * (if (outer) 0.792f else 0.921f) * distance.toFloat(), shelfTween(200), label = "Cover position",
            )
            val size by animateDpAsState(
                side * when { outer -> 0.49f; distance == 0 -> 1f; else -> 0.565f }, shelfTween(200), label = "Cover size",
            )
            val opacity by animateFloatAsState(if (outer) 0.43f else if (distance == 0) 1f else 0.84f, shelfTween(200), label = "Cover fade")
            tile(i, size, Modifier.align(Alignment.CenterStart).offset(x - size / 2, offset)
                .zIndex(if (distance == 0) 1f else 0f).graphicsLayer { alpha = opacity })
        }
        val right = x <= maxWidth / 2
        val start = if (right) x + side * 0.73f else maxWidth * 0.045f
        val end = if (right) maxWidth * 0.955f else x - side * 0.73f
        val width = min(end - start, maxWidth * 0.48f).coerceAtLeast(1.dp)
        val font = min(min(maxWidth * 0.032f, maxHeight * 0.09f), width / 8).value.div(textScale).coerceIn(16f, 54f)
        ShelfScaled(
            textScale,
            Modifier.align(Alignment.CenterStart).offset(x = if (right) start else end - width).width(width),
        ) {
            Column {
                ShelfFilter(filter, onFilter)
                Text(
                    title, fontSize = font.sp, lineHeight = (font * 1.08f).sp, fontWeight = FontWeight.Medium,
                    letterSpacing = (-font * 0.035f).sp, color = Color.White, style = detailStyle,
                    maxLines = if (this@BoxWithConstraints.maxHeight < 200.dp) 2 else 3, overflow = TextOverflow.Ellipsis,
                )
                if (engine != null) Row(
                    Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(8.dp).background(engine.kind.colour(), CircleShape))
                    Text(engine.label(), color = Color(0xFFDDDDDD), style = detailStyle, fontSize = 15.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun ShelfGrid(
    entries: List<LibraryEntry>, index: Int, engine: ShelfEngine?, filter: String, onFilter: () -> Unit, showFocus: Boolean,
    textScale: Float, tile: @Composable (Int, Dp, Modifier) -> Unit,
) {
    val state = rememberLazyGridState(initialFirstVisibleItemIndex = (index / SHELF_ROWS - 4).coerceAtLeast(0) * SHELF_ROWS)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val edge = maxWidth * 0.0482f
        val header = (maxHeight * 0.12f).coerceAtLeast(32.dp)
        val footer = (maxHeight * 0.095f).coerceAtLeast(24.dp)
        val height = (maxHeight - header - footer).coerceAtLeast(1.dp)
        val side = min(height / 3.58f, maxWidth * 0.32f)
        val rowGap = side * 0.2f
        val columnGap = ((maxWidth - edge * 2 - side * 10) / 9).coerceIn(side * 0.248f, side * 0.35f)
        ShelfScaled(textScale, Modifier.padding(start = edge).height(header)) {
            ShelfFilter(filter, onFilter, Modifier.fillMaxHeight())
        }
        LazyHorizontalGrid(
            rows = GridCells.Fixed(SHELF_ROWS), state = state,
            modifier = Modifier.fillMaxWidth().padding(top = header).height(height),
            contentPadding = PaddingValues(horizontal = edge, vertical = (height - side * 3 - rowGap * 2) / 2),
            horizontalArrangement = Arrangement.spacedBy(columnGap), verticalArrangement = Arrangement.spacedBy(rowGap),
        ) {
            itemsIndexed(entries, key = { _, e -> e.key }) { i, _ ->
                val scale by animateFloatAsState(if (showFocus && i == index) 1.07f else 1f, shelfTween(200), label = "Grid selection")
                tile(i, side, Modifier.graphicsLayer { scaleX = scale; scaleY = scale })
            }
        }
        ShelfScaled(textScale, Modifier.align(Alignment.BottomStart).height(footer).padding(horizontal = edge)) {
            ShelfFocusLine(entries[index].title, engine, Modifier.fillMaxHeight())
        }
        LaunchedEffect(index, entries[index].key, maxWidth, height) {
            val layout = state.layoutInfo
            val item = layout.visibleItemsInfo.firstOrNull { it.index == index }
            if (item == null) {
                state.scrollToItem(index / SHELF_ROWS * SHELF_ROWS)
            } else {
                val overflow = item.offset.x + item.size.width - (layout.viewportEndOffset - layout.afterContentPadding)
                if (item.offset.x < 0) state.scrollBy(item.offset.x.toFloat())
                else if (overflow > 0) state.scrollBy(overflow.toFloat())
            }
        }
    }
}

@Composable
internal fun ShelfPageIndicator(pager: PagerState, modifier: Modifier) {
    Canvas(modifier) {
        val radius = CornerRadius(size.height / 2)
        val width = size.width / pager.pageCount
        val position = pager.currentPage + pager.currentPageOffsetFraction
        drawRoundRect(Color.White.copy(alpha = 0.24f), cornerRadius = radius)
        drawRoundRect(SHELF_RING, Offset(width * position, 0f), Size(width, size.height), radius)
    }
}

@Composable
internal fun ShelfPageButton(label: String, modifier: Modifier, onClick: () -> Unit) {
    Box(modifier.fillMaxHeight().focusProperties { canFocus = false }.clickable(onClickLabel = label, role = Role.Button, onClick = onClick))
}

/** Seen only while the page slides in: settling on it opens the app. */
@Composable
internal fun ShelfWatch(label: String, icon: android.graphics.Bitmap?) {
    Column(
        Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    ) {
        if (icon != null) androidx.compose.foundation.Image(icon.asImageBitmap(), contentDescription = null, modifier = Modifier.size(96.dp))
        Text(label, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Medium, style = detailStyle)
    }
}

@Composable
internal fun Modifier.shelfHighlight(
    selected: Boolean, shape: Shape, width: Dp = 2.dp, fill: Color = Color.White.copy(alpha = 0.08f),
    dragging: Boolean = false,
): Modifier {
    if (!selected && !dragging) return this
    val visible = dragging || shelfFocusVisible()
    val alpha by animateFloatAsState(
        if (visible) 1f else 0f, if (visible) snap() else Motion.tw(150), label = "Shelf focus",
    )
    if (alpha == 0f) return this
    return border(width, SHELF_RING.copy(alpha = alpha), shape)
        .background(fill.copy(alpha = fill.alpha * alpha), shape)
}

@Composable
internal fun ShelfPrompts(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    AnimatedVisibility(
        visible = shelfFocusVisible(), modifier = modifier,
        enter = EnterTransition.None, exit = fadeOut(Motion.tw(150)),
    ) { content() }
}

@Composable
internal fun ShelfHints(
    position: ShelfPosition, shortcuts: Boolean, onX: () -> Unit, onMenu: () -> Unit,
    onBack: () -> Unit, onConfirm: () -> Unit, onPage: () -> Unit, watch: String?, onWatch: () -> Unit, modifier: Modifier, dashboard: Boolean,
) {
    val dock = position.dock != null
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.End) {
        if (dashboard) ShelfHint("RB", R.string.shelf_games, onPage) else ShelfHint("LB", R.string.shelf_dashboard, onPage)
        if (watch != null) ShelfHint("RB", watch, onWatch)
        if (!dock || shortcuts) ShelfHint("X", when {
            dock -> R.string.shelf_shortcuts
            position.grid -> R.string.shelf_focus
            else -> R.string.shelf_grid
        }, onX)
        ShelfHint("Y", R.string.shelf_options, onMenu)
        ShelfHint("B", when {
            dashboard -> R.string.shelf_dashboard
            dock -> R.string.shelf_games
            position.grid -> R.string.shelf_back
            else -> R.string.shelf_dock
        }, onBack)
        ShelfHint("A", if (dock) R.string.shelf_open else R.string.shelf_launch, onConfirm)
    }
}

@Composable
internal fun ShelfHint(button: String, label: Int, action: () -> Unit, keepLabel: Boolean = false) =
    ShelfHint(button, stringResource(label), action, keepLabel)

@Composable
internal fun ShelfHint(button: String, label: String, action: () -> Unit, keepLabel: Boolean = false) {
    val touchButton = keepLabel && !shelfFocusVisible()
    Row(
        Modifier.padding(start = if (keepLabel) 4.dp else 0.dp).clip(CircleShape)
            .background(if (touchButton) Color.White.copy(alpha = 0.14f) else Color.Transparent)
            .focusProperties { canFocus = false }.clickable(role = Role.Button, onClick = action)
            .height(if (keepLabel) 34.dp else 28.dp).padding(horizontal = if (touchButton) 14.dp else 5.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (!touchButton) {
            Box(
                Modifier.size(if (button.length > 1) 28.dp else 18.dp, 18.dp)
                    .border(1.dp, Color.White.copy(alpha = 0.7f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(button, fontSize = 11.sp, lineHeight = 12.sp, color = Color.White, style = detailStyle)
            }
        }
        Text(label, color = Color(0xFFDDDDDD), style = detailStyle, fontSize = 12.sp, maxLines = 1)
    }
}
