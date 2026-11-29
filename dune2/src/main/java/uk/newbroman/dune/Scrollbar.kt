package uk.newbroman.dune

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars

/*
 * Every list in Dune shows a thin scroll bar on its right edge while there is more than fits, and every pop-up menu
 * stays clear of the phone's own buttons (at most the screen less the status and navigation bars, less a margin),
 * scrolling inside itself. Lists use ScrollColumn in place of LazyColumn, scrolled columns scrollWithBar(), menus DuneMenu.
 */

private fun ContentDrawScope.thumb(fraction: Float, offset: Float) {
    if (fraction >= 0.999f || fraction <= 0f) return
    val w = 3.dp.toPx(); val inset = 2.dp.toPx()
    val h = (size.height * fraction).coerceAtLeast(24.dp.toPx()).coerceAtMost(size.height)
    val y = (size.height - h) * offset.coerceIn(0f, 1f)
    drawRoundRect(Dim.copy(alpha = 0.55f), Offset(size.width - w - inset, y), Size(w, h), CornerRadius(w / 2, w / 2))
}

/** A scroll bar for a lazy list: its share of the whole and where it is, estimated from the rows on screen. */
fun Modifier.scrollbar(state: LazyListState): Modifier = drawWithContent {
    drawContent()
    val info = state.layoutInfo
    val seen = info.visibleItemsInfo
    if (info.totalItemsCount == 0 || seen.isEmpty()) return@drawWithContent
    val viewport = (info.viewportEndOffset - info.viewportStartOffset).toFloat()
    val avg = seen.sumOf { it.size }.toFloat() / seen.size
    val whole = avg * info.totalItemsCount
    if (whole <= viewport + 1f) return@drawWithContent
    val done = state.firstVisibleItemIndex * avg + state.firstVisibleItemScrollOffset
    thumb(viewport / whole, done / (whole - viewport))
}

/** A scroll bar for a scrolled Column. */
fun Modifier.scrollbar(state: ScrollState): Modifier = drawWithContent {
    drawContent()
    if (state.maxValue <= 0 || state.maxValue == Int.MAX_VALUE) return@drawWithContent
    val viewport = size.height
    thumb(viewport / (viewport + state.maxValue), state.value.toFloat() / state.maxValue)
}

/** verticalScroll with its scroll bar. */
@Composable
fun Modifier.scrollWithBar(state: ScrollState = rememberScrollState()): Modifier = this.scrollbar(state).verticalScroll(state)

/** LazyColumn with its scroll bar. */
@Composable
fun ScrollColumn(modifier: Modifier = Modifier, state: LazyListState = rememberLazyListState(),
                 contentPadding: PaddingValues = PaddingValues(0.dp), content: LazyListScope.() -> Unit) =
    LazyColumn(modifier.scrollbar(state), state = state, contentPadding = contentPadding, content = content)

/** The tallest a pop-up may be: the screen less the status bar, the phone's buttons and a margin. */
@Composable
fun popupMaxHeight(): Dp {
    val d = LocalDensity.current
    val bars = with(d) { (WindowInsets.statusBars.getTop(this) + WindowInsets.navigationBars.getBottom(this)).toDp() }
    return (LocalConfiguration.current.screenHeightDp.dp - bars - 48.dp).coerceAtLeast(160.dp) * 0.85f
}

/** DropdownMenu that never runs under the phone's buttons, scrolls inside itself and shows its scroll bar. */
@Composable
fun DuneMenu(expanded: Boolean, onDismissRequest: () -> Unit, modifier: Modifier = Modifier,
             content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    val scroll = rememberScrollState()
    DropdownMenu(expanded, onDismissRequest, modifier.heightIn(max = popupMaxHeight()).scrollbar(scroll), scrollState = scroll, content = content)
}
