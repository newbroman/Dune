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
import androidx.compose.foundation.layout.Box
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

    /** [text] with [link] added at the end, or null if that address is there already or isn't https. */
    fun add(text: String, link: AppLink): String? {
        if (!link.url.startsWith("https://", true)) return null
        if (parse(text).any { Bookmarks.norm(it.url) == Bookmarks.norm(link.url) }) return null
        val name = link.name.replace(Regex("[|\\s]+"), " ").trim()
        return (text.trimEnd() + "\n$name | ${link.url}").trim()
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
        val widgets = s.appWidgets.value.split(',').mapNotNull { e ->
            e.split(':').let { p -> p[0].toIntOrNull()?.let { it to (p.getOrNull(1)?.toIntOrNull() ?: 200) } }
        }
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
            widgets.forEach { (id, h) ->
                item(key = "w$id") {
                    val info = remember(id) { AppWidgetManager.getInstance(act).getAppWidgetInfo(id) }
                    if (info != null) Box(Modifier.padding(top = 8.dp)) { HostedWidget(act, id, info, h) }
                    else Note("This widget is no longer available – tap edit to remove it.")
                    if (editing) Row {
                        MapAction("taller") { act.editPageWidget(s.appWidgets, id, 40) }
                        MapAction("shorter") { act.editPageWidget(s.appWidgets, id, -40) }
                        MapAction("remove") { act.editPageWidget(s.appWidgets, id, null) }
                    }
                }
            }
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
            if (editing) item(key = "edit") {
                Column(Modifier.padding(top = 12.dp)) {
                    Note("One link per line:  Name | link. From the Claude app or a browser you can also use Share › Dune app projects.")
                    OutlinedTextField(s.appLinks.value, { s.appLinks.set(it) }, minLines = 4,
                        textStyle = TextStyle(fontSize = 13.sp), modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp))
                }
            }
            linkList("CLAUDE CHATS", links.filter { !it.isPage }, act)
            linkList("CLAUDE PAGES", links.filter { it.isPage }, act)
            if (links.isEmpty() && !editing) item(key = "none") {
                Column(Modifier.padding(top = 18.dp)) { Note("No Claude chats yet – tap edit to add them, or share one to “Dune app projects”.") }
            }
        }
    }

    private fun androidx.compose.foundation.lazy.LazyListScope.linkList(heading: String, links: List<AppLink>, ctx: Context) {
        if (links.isEmpty()) return
        item(key = heading) {
            Column {
                Text(heading, color = Dim, fontSize = 12.sp, letterSpacing = 2.sp, modifier = Modifier.padding(top = 18.dp, bottom = 4.dp))
                links.forEach { l ->
                    Text(l.name, color = Fg, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth().combinedClickable { open(ctx, l.url) }.padding(vertical = 10.dp))
                }
            }
        }
    }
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
