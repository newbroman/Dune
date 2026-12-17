@file:OptIn(ExperimentalFoundationApi::class)

package uk.newbroman.dune

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The apps button: every app as an icon grid, A to Z with a letter over each run, and a box to narrow it down. */
@Composable
fun IconsScreen(vm: LauncherVM) {
    val gestures = rememberOverscrollGestures(up = {}, down = { vm.goHome() })
    androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.systemBarsPadding()) {
        IconsPage.Page(vm, gestures)
    }
}

object IconsPage {
    private const val COLS = 4

    @Composable fun Page(vm: LauncherVM, gestures: NestedScrollConnection) {
        var q by rememberSaveable { mutableStateOf("") }
        val s = vm.store
        // runs of apps by first letter (digits and symbols together under #), cut into rows of COLS
        val rows = remember(vm.apps, s.hidden, q) {
            val t = q.trim().lowercase()
            val list = vm.apps.filter { it.key !in s.hidden && (t.isEmpty() || it.label.lowercase().contains(t)) }
            list.groupBy { a -> a.label.trim().firstOrNull()?.uppercaseChar()?.takeIf { it.isLetter() }?.toString() ?: "#" }
                .toSortedMap(compareBy<String> { it == "#" }.thenBy { it })
                .flatMap { (letter, apps) -> listOf(letter to emptyList<AppEntry>()) + apps.chunked(COLS).map { "" to it } }
        }
        HubPage("Apps", gestures) {
            item {
                Row(Modifier.fillMaxWidth().padding(bottom = 6.dp).border(1.dp, Faint, RoundedCornerShape(22.dp)).padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    BasicTextField(q, { q = it }, singleLine = true, textStyle = TextStyle(color = Fg, fontSize = 16.sp), cursorBrush = SolidColor(Sand),
                        modifier = Modifier.weight(1f).padding(vertical = 11.dp),
                        decorationBox = { inner -> Box { if (q.isEmpty()) Text("Find an app…", color = Faint, fontSize = 16.sp); inner() } })
                    if (q.isNotEmpty()) Text("✕", color = Dim, fontSize = 16.sp, modifier = Modifier.combinedClickable { q = "" }.padding(8.dp))
                }
            }
            rows.forEachIndexed { i, (letter, apps) ->
                item(key = "r$i") {
                    if (letter.isNotEmpty()) Text(letter, color = Sand, fontSize = 13.sp, letterSpacing = 2.sp, modifier = Modifier.padding(top = 10.dp, bottom = 2.dp))
                    else Row(Modifier.fillMaxWidth()) {
                        apps.forEach { a -> Tile(vm, a, Modifier.weight(1f)) }
                        repeat(COLS - apps.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
            if (rows.isEmpty()) item { Text("No app called “${q.trim()}”.", color = Dim, fontSize = 15.sp, modifier = Modifier.padding(top = 12.dp)) }
        }
    }

    @Composable private fun Tile(vm: LauncherVM, a: AppEntry, mod: Modifier) {
        var menu by remember { mutableStateOf(false) }
        Box(mod) {
            Column(Modifier.fillMaxWidth().combinedClickable(onClick = { vm.launch(a) }, onLongClick = { menu = true }).padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                AppIcon(vm, a, 48.dp)
                Text(a.label, color = Fg, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 4.dp, start = 2.dp, end = 2.dp))
            }
            AppMenu(vm, a, menu) { menu = false }
        }
    }
}
