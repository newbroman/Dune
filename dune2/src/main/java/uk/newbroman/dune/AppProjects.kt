@file:OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)

package uk.newbroman.dune

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** A Claude chat, project or page kept on the App projects hub. */
data class AppLink(val name: String, val url: String) {
    /** A page Claude made (an artifact), rather than a chat or project. */
    val isPage get() = url.contains("/artifact/") || url.contains("/artifacts/")
}

/** The hub's links live only in this phone's settings (the repo is public): "Name | https link" per line. */
object AppLinks {
    fun parse(text: String): List<AppLink> = text.lines().mapNotNull { l ->
        val t = l.trim()
        val i = t.lastIndexOf('|')
        if (t.isEmpty() || t.startsWith("#")) return@mapNotNull null
        val url = t.substring(i + 1).trim()
        if (!url.startsWith("https://", true)) return@mapNotNull null
        val name = if (i < 0) "" else t.substring(0, i).trim()
        AppLink(name.ifEmpty { Bookmarks.host(url) }, url)
    }

    fun format(links: List<AppLink>) = links.joinToString("\n") { "${clean(it.name)} | ${it.url}" }
    private fun clean(name: String) = name.replace(Regex("[|\\s]+"), " ").trim()

    /** [text] with [link] added at the end, or null if that address is there already or isn't https. */
    fun add(text: String, link: AppLink): String? {
        if (!link.url.startsWith("https://", true)) return null
        if (parse(text).any { Bookmarks.norm(it.url) == Bookmarks.norm(link.url) }) return null
        return (text.trimEnd() + "\n" + format(listOf(link))).trim()
    }
}

/** Looking after your published apps: Play Console, a Claude widget with the latest figures, and the Claude chats about them. */
object AppProjectsHub : Hub {
    override val id = "appprojects"; override val title = "App projects"; override val glyph = "▶"
    const val PLAY_CONSOLE = "com.google.android.apps.playconsole"
    private const val CONSOLE_WEB = "https://play.google.com/console"

    override fun search(ctx: Context, vm: LauncherVM, q: String): List<Pair<String, () -> Unit>> =
        AppLinks.parse(vm.store.appLinks.value).filter { Find.matches(it.name, q) }.take(4).map { l -> ("▶ " + l.name) to { open(ctx, l.url) } }

    /** The widgets you made with Claude, wide and large: the Claude app then asks which one to show. Empty if it doesn't offer them. */
    private fun madeWidgets(act: MainActivity) = AppWidgetManager.getInstance(act).installedProviders
        .filter { it.provider.packageName == CLAUDE }
        .mapNotNull { p -> when (p.provider.shortClassName.substringAfterLast('.')) { "WideMadeWidgetProvider" -> "wide" to p; "LargeMadeWidgetProvider" -> "large" to p; else -> null } }
        .sortedByDescending { it.first }

    // claude.ai links open in the Claude app when it's installed.
    private fun open(ctx: Context, url: String) { ctx.tryStart(Intent(Intent.ACTION_VIEW, Uri.parse(url)), "Couldn't open that link") }

    @Composable override fun Page(vm: LauncherVM, active: Boolean, gestures: NestedScrollConnection) {
        val act = LocalContext.current as MainActivity
        val s = vm.store
        val links = AppLinks.parse(s.appLinks.value)
        val widgets = placedWidgets(s.appWidgets)
        var dialog by remember { mutableStateOf<AppLink?>(null) }   // the link being added or changed
        fun save(l: List<AppLink>) = s.appLinks.set(AppLinks.format(l))
        var editing by rememberSaveable { mutableStateOf(false) }

        HubPage(title, gestures, trailing = {
            Text(if (editing) "done" else "edit", color = Dim, fontSize = 14.sp, modifier = Modifier.combinedClickable { editing = !editing }.padding(8.dp))
        }) {
            item(key = "console") {
                val app = vm.apps.firstOrNull { it.pkg == PLAY_CONSOLE }
                Row(Modifier.fillMaxWidth().combinedClickable { if (app != null) vm.launch(app) else open(act, CONSOLE_WEB) }.padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    if (app != null) { AppIcon(vm, app, 44.dp); Spacer(Modifier.width(14.dp)) }
                    Column(Modifier.weight(1f)) {
                        Text("Play Console", color = Fg, fontSize = 19.sp)
                        Text(if (app != null) "opens the app" else "opens in the browser", color = Dim, fontSize = 12.sp)
                    }
                }
                FlowRow(Modifier.padding(top = 4.dp)) {
                    if (app != null) Chip("website") { open(act, CONSOLE_WEB) }
                    else Chip("get the app") { open(act, "https://play.google.com/store/apps/details?id=$PLAY_CONSOLE") }
                }
            }
            pageWidgets(act, s.appWidgets, editing)
            if (widgets.isEmpty() || editing) item(key = "add") {
                Column(Modifier.padding(top = 8.dp)) {
                    if (widgets.isEmpty()) Note("Show a Claude widget here, such as your Play Store reviews: tap below, then choose it in the list Claude opens. Claude's own widgets need Android 12.")
                    val made = remember(vm.resumeTick) { madeWidgets(act) }
                    FlowRow {
                        made.forEach { (size, info) -> Chip("+ Claude widget, $size") { vm.widgetTarget = "appPage"; act.addWidget(info); vm.widgetTarget = null } }
                        Chip(if (made.isEmpty()) "+ add a widget" else "+ any other widget") { vm.addAppPageWidget() }
                    }
                }
            }
            linkList("CLAUDE CHATS", links.filter { !it.isPage }, act, editing, { dialog = it }) { save(links - it) }
            linkList("CLAUDE PAGES", links.filter { it.isPage }, act, editing, { dialog = it }) { save(links - it) }
            if (editing) item(key = "addlink") {
                Column(Modifier.padding(top = 12.dp)) {
                    FlowRow { Chip("+ add a chat or link") { dialog = AppLink("", "") } }
                    Note("Or use Share › Dune app projects in the Claude app or a browser.")
                }
            }
            if (links.isEmpty() && !editing) item(key = "none") {
                Column(Modifier.padding(top = 18.dp)) { Note("No Claude chats yet – tap edit to add them, or share one to “Dune app projects”.") }
            }
        }
        dialog?.let { old ->
            LinkDialog(old, onSave = { new ->
                if (old in links) save(links.map { if (it == old) new else it })
                else AppLinks.add(s.appLinks.value, new)?.let { s.appLinks.set(it) } ?: act.toast("That link is already here")
                dialog = null
            }, onDismiss = { dialog = null })
        }
    }

    private fun androidx.compose.foundation.lazy.LazyListScope.linkList(heading: String, links: List<AppLink>, ctx: Context, editing: Boolean,
                                                                                    change: (AppLink) -> Unit, remove: (AppLink) -> Unit) {
        if (links.isEmpty()) return
        item(key = heading) {
            Column {
                Text(heading, color = Dim, fontSize = 12.sp, letterSpacing = 2.sp, modifier = Modifier.padding(top = 18.dp, bottom = 4.dp))
                links.forEach { l ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(l.name, color = Fg, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).combinedClickable { open(ctx, l.url) }.padding(vertical = 10.dp))
                        if (editing) { MapAction("change") { change(l) }; MapAction("remove") { remove(l) } }
                    }
                }
            }
        }
    }
}

/** Name and address of a link on the App projects hub. */
@Composable
private fun LinkDialog(old: AppLink, onSave: (AppLink) -> Unit, onDismiss: () -> Unit) {
    var name by remember(old) { mutableStateOf(old.name) }
    var url by remember(old) { mutableStateOf(old.url) }
    val ok = url.trim().startsWith("https://", true) && url.trim().length > 10 && url.trim().none { it.isWhitespace() }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (old.url.isEmpty()) "Add a chat or link" else "Change this link") },
        text = {
            Column {
                OutlinedTextField(name, { name = it }, singleLine = true, label = { Text("Name") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(url, { url = it }, singleLine = true, label = { Text("Link (https://…)") }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
            }
        },
        confirmButton = { androidx.compose.material3.TextButton(enabled = ok, onClick = { onSave(AppLink(name.trim().ifEmpty { Bookmarks.host(url.trim()) }, url.trim())) }) { Text("Save") } },
        dismissButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Share › "Dune app projects" from the Claude app or a browser: adds the link to the App projects hub. */
class AppLinkShareActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val b = Bookmarks.fromShare(intent?.getStringExtra(Intent.EXTRA_TEXT), intent?.getStringExtra(Intent.EXTRA_SUBJECT))
        val s = Store.get(this)
        val new = b?.let { AppLinks.add(s.appLinks.value, AppLink(it.title, it.url)) }
        when {
            b == null -> toast("No web address in what was shared")
            !b.url.startsWith("https://", true) -> toast("Only https links can be added")
            new == null -> toast("Already in App projects")
            else -> { s.appLinks.set(new); toast("Added to App projects: ${b.title}") }
        }
        finish()
    }
}
