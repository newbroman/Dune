@file:OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)

package uk.newbroman.dune

import androidx.compose.foundation.layout.heightIn
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/**
 * Dune 2 is built from hubs. A hub is one area of life – messages, tasks, maps – with:
 *  - its own page (Dune's live view, plus the apps that do the job in full, handed off to),
 *  - optionally a one-line summary for the Home hub,
 *  - optionally results for the command bar and background for Dune AI.
 * You choose which hubs you have and their order (Settings › Hubs).
 */
interface Hub {
    val id: String
    val title: String
    /** One character for the hub bar. */
    val glyph: String
    /** The hub's page. [active] is true while it's on screen. */
    @Composable fun Page(vm: LauncherVM, active: Boolean, gestures: NestedScrollConnection)
    /** A short line for the Home hub, or null for none. */
    @Composable fun summary(vm: LauncherVM): String? = null
    /** Command bar matches: label and what tapping it does. */
    fun search(ctx: Context, vm: LauncherVM, q: String): List<Pair<String, () -> Unit>> = emptyList()
}

object Hubs {
    val ALL: List<Hub> = listOf(HomeHub, CommsHub, TasksHub, ClaudeHub, LearnHub, MusicHub, RecordHub, ConnectHub, HouseHub, ShopHub, NewboroughHub, PolskaHub, MapHub, WeatherHub, AppsHub, WidgetsHub, RozmowaHub)
    /** Hubs switched on by default; a new one in this list is added once, after an update. */
    private val DEFAULT_ON = listOf("home", "comms", "tasks", "claude", "learn", "music", "record", "connect", "house", "shop", "warren", "polska", "map", "weather")
    /** Hubs added after 2.1 (before this check existed), so phones updating from 2.0/2.1 are offered them. */
    private val NEW_IN_2_2 = listOf("record", "music", "connect", "claude", "learn")
    fun byId(id: String) = ALL.firstOrNull { it.id == id }
    /** The hubs switched on, in order, Home always first. */
    fun enabled(s: Store): List<Hub> {
        val left = leftOf(s)
        return (listOfNotNull(left, "home") + s.hubs.value.split(',').map { it.trim() }.filter { it.isNotEmpty() && it != "home" && it != left })
            .distinct().mapNotNull { byId(it) }
    }
    /** Once at start-up: switch on hubs added since this phone last looked (but never re-add one you switched off). */
    fun introduceNew(s: Store) {
        val known = s.hubsKnown.value.split(',').filter { it.isNotEmpty() }
        // House, Shop and Newborough were wrongly counted as "already offered" on new installs and never switched on
        // (2.41 fix): offer them once more.
        if (!s.hubsFix241.value) {
            s.hubsFix241.set(true)
            if (known.isNotEmpty()) {
                val cur = s.hubs.value.split(',').filter { it.isNotEmpty() }
                val add = listOf("house", "shop", "warren").filter { it !in cur }
                if (add.isNotEmpty()) s.hubs.set((cur + add).joinToString(","))
            }
        }
        // First run of a version with this check: everything except the hubs new since 2.1 counts as already offered.
        if (known.isEmpty()) s.hubsKnown.set(ALL.map { it.id }.filter { it !in NEW_IN_2_2 }.joinToString(","))
        else {
            val fresh = ALL.map { it.id }.filter { it !in known }
            if (fresh.isNotEmpty()) {
                val add = fresh.filter { it in DEFAULT_ON }
                if (add.isNotEmpty()) s.hubs.set((s.hubs.value.split(',').filter { it.isNotEmpty() } + add).joinToString(","))
                s.hubsKnown.set((known + fresh).joinToString(","))
            }
        }
    }
    /** The hub one swipe to the left of Home (Groups, as in Dune 1), or null for none. */
    fun leftOf(s: Store): String? = s.leftHub.value.takeIf { it.isNotEmpty() && it != "home" && byId(it) != null }
    fun homeIndex(s: Store) = if (leftOf(s) != null) 1 else 0
    fun setEnabled(s: Store, ids: List<String>) = s.hubs.set((listOf("home") + ids.filter { it != "home" }).distinct().joinToString(","))
}

// ---------------------------------------------------------------- the hub pager (Dune 2's home screen)

@Composable
fun HubScreen(vm: LauncherVM) {
    val ctx = LocalContext.current
    val s = vm.store
    val hubs = Hubs.enabled(s)
    val homeAt = Hubs.homeIndex(s)
    // The hubs go round in a circle: past the last one comes the first again (lots of laps either way).
    val n = hubs.size.coerceAtLeast(1)
    val laps = if (n > 1) 2000 else 1
    val base = (laps / 2) * n
    val pager = rememberPagerState(initialPage = base + homeAt) { n * laps }
    val real = pager.currentPage % n
    /** The page showing hub [i] that's nearest to where the pager is now. */
    fun nearest(i: Int): Int { val c = pager.currentPage - real + i; return listOf(c - n, c, c + n).filter { it in 0 until n * laps }.minBy { kotlin.math.abs(it - pager.currentPage) } }
    val scope = rememberCoroutineScope()
    val gestures = rememberOverscrollGestures(up = { vm.screen = Screen.DRAWER }, down = { Actions.expandNotifications(ctx) })

    if (s.useWallpaper.value) {
        // A light veil over the wallpaper so white text reads on any picture.
        Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color(0x73000000)))
    } else if (s.showSky.value) {
        val heading by rememberHeading(s.skyCompass.value && vm.screen == Screen.HOME && vm.currentHub == "home", vm.skyLat, vm.skyLon)
        SkyBackground(vm.skyLat, vm.skyLon, 0.9f, weather = if (s.skyWeather.value) vm.weather else null, heading = heading,
            animate = vm.screen == Screen.HOME && vm.currentHub == "home")
    }
    LaunchedEffect(vm.homeTick) { if (vm.screen == Screen.HOME && real != homeAt) pager.animateScrollToPage(nearest(homeAt)) }
    // Keep an eye on what's playing (for Home's Music line and the recently-played list).
    androidx.compose.runtime.DisposableEffect(Unit) {
        vm.media.onTrack = { t, a, p -> PlayHistory.add(ctx, Played(t, a, p, System.currentTimeMillis())) }
        vm.media.start()
        onDispose { vm.media.stop() }
    }
    // If the list of hubs changes (an update adds one, or Settings), stay on the hub you were looking at.
    LaunchedEffect(hubs.joinToString { it.id }) {
        val i = hubs.indexOfFirst { it.id == vm.currentHub }
        if (i >= 0 && i != real) pager.scrollToPage(base + i)
    }
    LaunchedEffect(pager.currentPage, hubs.size) { vm.currentHub = hubs.getOrNull(real)?.id ?: "home"; vm.homePage = if (real == homeAt) HOME_PAGE else -1 }
    LaunchedEffect(vm.jumpHub) {
        val id = vm.jumpHub ?: return@LaunchedEffect
        // Clearing the request restarts this effect, which would cancel a scroll still in progress
        // (it stopped one hub short). So the scroll runs in its own scope, outside this effect.
        vm.jumpHub = null
        hubs.indexOfFirst { it.id == id }.takeIf { it >= 0 }?.let { i -> scope.launch { pager.animateScrollToPage(nearest(i)) } }
            ?: ctx.toast("Add the ${Hubs.byId(id)?.title ?: id} hub in Settings › Hubs")
    }

    Column(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
        HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth(), beyondViewportPageCount = 1) { page ->
            hubs[page % n].Page(vm, active = pager.currentPage == page && vm.screen == Screen.HOME, gestures = gestures)
        }
        // The hub bar: one glyph per hub, tap to jump. It goes round like the hubs do, with the current hub in the middle.
        val bar = androidx.compose.foundation.lazy.rememberLazyListState(initialFirstVisibleItemIndex = (pager.currentPage - 2).coerceAtLeast(0))
        val density = androidx.compose.ui.platform.LocalDensity.current
        LaunchedEffect(pager.currentPage) {
            val half = bar.layoutInfo.viewportEndOffset / 2 - with(density) { 32.dp.roundToPx() }
            bar.animateScrollToItem(pager.currentPage, -half.coerceAtLeast(0))
        }
        androidx.compose.foundation.lazy.LazyRow(Modifier.fillMaxWidth().padding(vertical = 2.dp), state = bar,
            verticalAlignment = Alignment.CenterVertically) {
            items(n * laps) { k ->
                val i = k % n; val h = hubs.getOrNull(i) ?: return@items
                val on = real == i
                Column(Modifier.width(64.dp).combinedClickable { scope.launch { pager.animateScrollToPage(nearest(i)) } }.padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(h.glyph, color = if (on) Sand else Dim, fontSize = 18.sp)
                    Text(h.title.lowercase(), color = if (on) Sand else Faint, fontSize = 10.sp, maxLines = 1)
                }
            }
        }
        Row(Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("settings", color = Dim, fontSize = 14.sp, modifier = Modifier.combinedClickable { vm.screen = Screen.SETTINGS }.padding(vertical = 12.dp))
            Spacer(Modifier.weight(1f))
            Text("drive", color = Dim, fontSize = 14.sp, modifier = Modifier.combinedClickable { Drive.set(ctx, true); vm.screen = Screen.DRIVE }.padding(vertical = 12.dp))
            Spacer(Modifier.weight(1f))
            Text("open", color = Dim, fontSize = 14.sp, modifier = Modifier.combinedClickable { vm.screen = Screen.OPEN }.padding(vertical = 12.dp))
            Spacer(Modifier.weight(1f))
            Text("apps  ⌃", color = Fg, fontSize = 17.sp, modifier = Modifier.combinedClickable { vm.screen = Screen.DRAWER }.padding(12.dp))
        }
    }
}

/** A hub page with a title and a scrolling list, the usual shape. */
@Composable
fun HubPage(title: String, gestures: NestedScrollConnection, trailing: @Composable () -> Unit = {}, content: LazyListScope.() -> Unit) {
    LazyColumn(Modifier.fillMaxSize().nestedScroll(gestures).padding(horizontal = 24.dp)) {
        item {
            Row(Modifier.fillMaxWidth().padding(top = 28.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(title, color = Fg, fontSize = 30.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Light, modifier = Modifier.weight(1f))
                trailing()
            }
        }
        content()
        item { Spacer(Modifier.height(32.dp)) }
    }
}

// ---------------------------------------------------------------- hand-off to the apps that do the job in full

data class HubApp(val pkg: String, val label: String, val icon: ImageBitmap?)

/** Installed apps for a hub: known packages first, then any whose name contains one of [words]. */
/** Your own changes to a hub's apps list: "hub=pkg,pkg" per line, for added and for removed apps. */
object HubAppEdits {
    private fun read(s: String) = s.lines().mapNotNull { l -> l.split('=').takeIf { it.size == 2 }?.let { it[0] to it[1].split(',').filter { p -> p.isNotBlank() }.toSet() } }.toMap()
    private fun write(m: Map<String, Set<String>>) = m.filterValues { it.isNotEmpty() }.entries.joinToString("\n") { "${it.key}=" + it.value.joinToString(",") }
    fun added(s: Store, hub: String) = read(s.hubAppsAdded.value)[hub].orEmpty()
    fun removed(s: Store, hub: String) = read(s.hubAppsRemoved.value)[hub].orEmpty()
    fun add(s: Store, hub: String, pkg: String) {
        val a = read(s.hubAppsAdded.value); val r = read(s.hubAppsRemoved.value)
        s.hubAppsAdded.set(write(a + (hub to (a[hub].orEmpty() + pkg)))); s.hubAppsRemoved.set(write(r + (hub to (r[hub].orEmpty() - pkg))))
    }
    fun remove(s: Store, hub: String, pkg: String) {
        val a = read(s.hubAppsAdded.value); val r = read(s.hubAppsRemoved.value)
        s.hubAppsAdded.set(write(a + (hub to (a[hub].orEmpty() - pkg)))); s.hubAppsRemoved.set(write(r + (hub to (r[hub].orEmpty() + pkg))))
    }
}

fun hubApps(ctx: Context, vm: LauncherVM, packages: List<String>, words: List<String>, hub: String? = null, icons: Boolean = true): List<HubApp> {
    val pm = ctx.packageManager
    val installed = vm.apps.map { it.pkg }.toSet()
    val byName = vm.apps.filter { a -> val l = a.label.lowercase(); words.any { l.contains(it) } }.map { it.pkg }
    val added = hub?.let { HubAppEdits.added(vm.store, it) }.orEmpty().filter { it in installed }
    val removed = hub?.let { HubAppEdits.removed(vm.store, it) }.orEmpty()
    return (added + packages.filter { it in installed } + byName).distinct().filter { it !in removed }.map { p ->
        val icon = if (!icons) null else runCatching {
            val d = pm.getApplicationIcon(p)
            android.graphics.Bitmap.createBitmap(96, 96, android.graphics.Bitmap.Config.ARGB_8888).also { b ->
                val c = android.graphics.Canvas(b); d.setBounds(0, 0, 96, 96); d.draw(c)
            }.asImageBitmap()
        }.getOrNull()
        HubApp(p, vm.labelFor(p), icon)
    }
}

/** "↗ last app" plus "apps ▾" – the same hand-off row on every hub. */
@Composable
fun AppsRow(vm: LauncherVM, hub: String, packages: List<String>, words: List<String>, open: (HubApp) -> Unit = { launchPkg(vm, it.pkg) }) {
    val ctx = LocalContext.current
    val lastMap = vm.store.hubLastApp.value.lines().mapNotNull { l -> l.split('=').takeIf { it.size == 2 }?.let { it[0] to it[1] } }.toMap()
    val lastPkg = lastMap[hub]
    var list by remember { mutableStateOf<List<HubApp>?>(null) }
    var picking by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun rememberLast(p: String) = vm.store.hubLastApp.set((lastMap + (hub to p)).entries.joinToString("\n") { "${it.key}=${it.value}" })
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (lastPkg != null && vm.apps.any { it.pkg == lastPkg }) Chip("↗ " + vm.labelFor(lastPkg).take(14)) {
            open(HubApp(lastPkg, vm.labelFor(lastPkg), null))
        }
        Box {
            // icons are drawn off the main thread; the menu opens when they're ready
            val load = { scope.launch { list = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { hubApps(ctx, vm, packages, words, hub) } } }
            Chip("apps ▾") { load() }
            // at most ~60% of the screen tall (it scrolls inside), so it never runs under the phone's own buttons;
            // "+ add an app…" first, where a long list can't push it out of reach
            val maxH = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * 0.6f).dp
            DropdownMenu(list != null, onDismissRequest = { list = null }, modifier = Modifier.heightIn(max = maxH)) {
                DropdownMenuItem(text = { Text("+ add an app…", color = Sand) }, onClick = { list = null; picking = true })
                if (list?.isEmpty() == true) DropdownMenuItem(text = { Text("No apps here yet") }, onClick = { list = null })
                list?.forEach { a ->
                    DropdownMenuItem(text = { Text(a.label) },
                        leadingIcon = { a.icon?.let { Image(it, null, Modifier.size(28.dp)) } },
                        // ✕ takes the app off this hub's list (it stays installed)
                        // ☆ pins it to Home's favourites; ✕ takes the app off this hub's list (it stays installed)
                        trailingIcon = { Row(verticalAlignment = Alignment.CenterVertically) {
                            val entry = vm.apps.firstOrNull { it.pkg == a.pkg }
                            val fav = entry != null && entry.key in vm.store.favourites
                            if (entry != null) Text(if (fav) "★" else "☆", color = if (fav) Sand else Dim, fontSize = 16.sp, modifier = Modifier.combinedClickable {
                                vm.store.toggleFavourite(entry.key)
                                ctx.toast(if (fav) "Removed from favourites" else "Added to favourites")
                            }.padding(8.dp))
                            Text("✕", color = Dim, fontSize = 14.sp, modifier = Modifier.combinedClickable {
                                HubAppEdits.remove(vm.store, hub, a.pkg); if (lastPkg == a.pkg) vm.store.hubLastApp.set((lastMap - hub).entries.joinToString("\n") { "${it.key}=${it.value}" }); load()
                            }.padding(8.dp))
                        } },
                        onClick = { list = null; rememberLast(a.pkg); open(a) })
                }
            }
        }
    }
    if (picking) AppPicker(vm, exclude = remember(picking) { hubApps(ctx, vm, packages, words, hub, icons = false).map { it.pkg }.toSet() },
        onPick = { HubAppEdits.add(vm.store, hub, it) }, onDismiss = { picking = false })
}

/** Choose any installed app (to add to a hub's list). */
@Composable
fun AppPicker(vm: LauncherVM, exclude: Set<String>, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    var q by remember { mutableStateOf("") }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add an app") },
        text = {
            Column {
                androidx.compose.material3.OutlinedTextField(q, { q = it }, singleLine = true, label = { Text("Search") }, modifier = Modifier.fillMaxWidth())
                LazyColumn(Modifier.height(360.dp).padding(top = 8.dp)) {
                    val list = vm.apps.filter { it.pkg !in exclude && (q.isBlank() || it.label.contains(q.trim(), ignoreCase = true)) }.distinctBy { it.pkg }
                    items(list.size) { i ->
                        val a = list[i]
                        Row(Modifier.fillMaxWidth().combinedClickable { onPick(a.pkg); onDismiss() }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            AppIcon(vm, a, 28.dp); Spacer(Modifier.size(12.dp)); Text(a.label, fontSize = 16.sp)
                        }
                    }
                }
            }
        },
        confirmButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

fun launchPkg(vm: LauncherVM, pkg: String) {
    vm.apps.firstOrNull { it.pkg == pkg }?.let { vm.launch(it) }
}

// ---------------------------------------------------------------- Home hub

object HomeHub : Hub {
    override val id = "home"; override val title = "Home"; override val glyph = "◉"
    /** Bookmarks and home-screen links turn up in Dune's search. */
    override fun search(ctx: Context, vm: LauncherVM, q: String) = bookmarkSearch(ctx, vm, q)
    @Composable override fun Page(vm: LauncherVM, active: Boolean, gestures: NestedScrollConnection) {
        val ctx = LocalContext.current
        val s = vm.store
        val list = rememberLazyListState()
        LaunchedEffect(vm.homeTick) { list.scrollToItem(0) }
        val isDefault = remember(vm.resumeTick) { Actions.isDefaultHome(ctx) }
        LazyColumn(Modifier.fillMaxSize().nestedScroll(gestures).padding(horizontal = 24.dp), state = list) {
            if (!isDefault) item {
                Text("Make Dune your home app  →", color = Sand, fontSize = 15.sp,
                    modifier = Modifier.padding(top = 16.dp).combinedClickable { Actions.homeSettings(ctx) })
            }
            item { ClockBlock(vm); NextUpLine(vm) }
            if (s.showAssistant.value) item { AssistantBlock(vm) }
            // Below Ask Dune: headings that open when touched (which are open is remembered).
            // One line from each hub; tap a line to go there.
            item { Fold(vm, "hubs", "Hubs") {
                Column(Modifier.padding(top = 4.dp)) {
                    Hubs.enabled(s).filter { it.id != "home" }.forEach { h -> androidx.compose.runtime.key(h.id) {
                        // every hub has a line, even with nothing to report yet (then just its name)
                        val line = h.summary(vm) ?: h.title
                        Row(Modifier.fillMaxWidth().combinedClickable { vm.jumpHub = h.id }.padding(vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(h.glyph, color = Sand, fontSize = 16.sp, modifier = Modifier.padding(end = 12.dp))
                            Text(line, color = Fg, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    } }
                }
            } }
            if (s.showPhrase.value && vm.phrase != null) item { Fold(vm, "phrase", "Phrase of the day") { PhraseBlock(vm) } }
            if (s.showWeather.value) item { Fold(vm, "weather", "Weather", vm.weather?.let { "${it.temp}° ${it.summary}" }) { WeatherBlock(vm) } }
            if (s.showFavs.value) item { Fold(vm, "favs", "Favourites") { FavouritesBlock(vm) } }
            if (s.showBookmarks.value) item { Fold(vm, "bookmarks", "Bookmarks", bookmarksHint(vm)) { BookmarksBlock(vm) } }
            if (s.showWorkspaces.value && Workspaces.parse(s.workspaces.value).isNotEmpty()) item { Fold(vm, "workspaces", "Workspaces") { WorkspacesBlock(vm) } }
            if (s.showTermux.value) item { Fold(vm, "termux", "Termux") { TermuxBlock(vm) } }
            if (s.showL14.value) item { Fold(vm, "l14", "L14", s.l14Host.value.takeIf { it.isNotBlank() }?.let { l14Summary(vm.l14Online, vm.l14Status) }) { L14Block(vm) } }
            item { Spacer(Modifier.height(32.dp)) }
        }
    }
}

// ---------------------------------------------------------------- v1 pages, offered as hubs

object MapHub : Hub {
    override val id = "map"; override val title = "Map"; override val glyph = "⌖"
    @Composable override fun Page(vm: LauncherVM, active: Boolean, gestures: NestedScrollConnection) = MapPage(vm, active)
}

object WeatherHub : Hub {
    override val id = "weather"; override val title = "Weather"; override val glyph = "☁"
    @Composable override fun Page(vm: LauncherVM, active: Boolean, gestures: NestedScrollConnection) = ForecastPage(vm, active, gestures)
    @Composable override fun summary(vm: LauncherVM): String? = vm.weather?.let { w ->
        "${w.temp}° ${w.summary}" + (w.rainChance?.let { " · rain $it%" } ?: "") + " · wind ${w.wind} mph"
    }
}

object AppsHub : Hub {
    override val id = "apps"; override val title = "Groups"; override val glyph = "▦"
    @Composable override fun Page(vm: LauncherVM, active: Boolean, gestures: NestedScrollConnection) = SidePage("Groups", gestures) {
        item { GroupsBlock(vm, title = false) }
    }
}

object WidgetsHub : Hub {
    override val id = "widgets"; override val title = "Widgets"; override val glyph = "▤"
    @Composable override fun Page(vm: LauncherVM, active: Boolean, gestures: NestedScrollConnection) = SidePage("Widgets", gestures) {
        item { WidgetsBlock(vm) }
    }
}

object RozmowaHub : Hub {
    override val id = "rozmowa"; override val title = "Rozmowa"; override val glyph = "ł"
    @Composable override fun Page(vm: LauncherVM, active: Boolean, gestures: NestedScrollConnection) = RozmowaPage(vm)
}

// ---------------------------------------------------------------- Settings › Hubs

@Composable
fun HubSettings(vm: LauncherVM) {
    val s = vm.store
    val left = Hubs.leftOf(s)
    val on = Hubs.enabled(s).map { it.id }.filter { it != left }
    Box {
        var pick by remember { mutableStateOf(false) }
        LinkRow("Left of Home: " + (left?.let { Hubs.byId(it)?.title } ?: "nothing")) { pick = true }
        androidx.compose.material3.DropdownMenu(pick, onDismissRequest = { pick = false }) {
            (listOf<Hub?>(null) + Hubs.ALL.filter { it.id != "home" }).forEach { h ->
                androidx.compose.material3.DropdownMenuItem(text = { Text((if (h?.id == left) "● " else "    ") + (h?.title ?: "Nothing – Home is the first page")) },
                    onClick = { pick = false; s.leftHub.set(h?.id ?: "") })
            }
        }
    }
    Note("Swipe right from Home for that page (Groups, as in Dune 1). The rest follow Home in this order; swipe between hubs or tap the bar at the bottom.")
    // Enabled hubs in order, then the rest.
    (on.mapNotNull { Hubs.byId(it) } + Hubs.ALL.filter { it.id !in on && it.id != left }).forEach { h ->
        val enabled = h.id in on
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(h.glyph, color = if (enabled) Sand else Faint, fontSize = 18.sp, modifier = Modifier.padding(end = 12.dp))
            Text(h.title, color = if (enabled) Fg else Dim, fontSize = 17.sp, modifier = Modifier.weight(1f))
            if (enabled && h.id != "home") {
                val i = on.indexOf(h.id)
                if (i > 1) Text("↑", color = Dim, fontSize = 18.sp, modifier = Modifier.combinedClickable {
                    Hubs.setEnabled(s, on.toMutableList().also { java.util.Collections.swap(it, i, i - 1) })
                }.padding(horizontal = 10.dp, vertical = 6.dp))
                if (i < on.size - 1) Text("↓", color = Dim, fontSize = 18.sp, modifier = Modifier.combinedClickable {
                    Hubs.setEnabled(s, on.toMutableList().also { java.util.Collections.swap(it, i, i + 1) })
                }.padding(horizontal = 10.dp, vertical = 6.dp))
            }
            if (h.id != "home") Switch(checked = enabled, onCheckedChange = { want ->
                Hubs.setEnabled(s, if (want) on + h.id else on - h.id)
            })
        }
    }
}


/** Inside a folded section the blocks' own headings give way to the section heading (only their action stays). */
val LocalFolded = androidx.compose.runtime.compositionLocalOf { false }

/** A heading on Home that opens and closes its section when touched. */
@Composable
fun Fold(vm: LauncherVM, id: String, title: String, hint: String? = null, content: @Composable () -> Unit) {
    val prefs = LocalContext.current.getSharedPreferences("dune", 0)
    var open by remember { mutableStateOf(id in (prefs.getStringSet("homeOpen", null) ?: emptySet())) }
    Row(Modifier.fillMaxWidth().combinedClickable {
        open = !open
        val now = (prefs.getStringSet("homeOpen", null) ?: emptySet()).toMutableSet().apply { if (open) add(id) else remove(id) }
        prefs.edit().putStringSet("homeOpen", now).apply()
    }.padding(top = 16.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(if (open) "▾" else "▸", color = Sand, fontSize = 15.sp, modifier = Modifier.padding(end = 10.dp))
        Text(title, color = Fg, fontSize = 18.sp, modifier = Modifier.weight(1f))
        if (!open && hint != null) Text(hint, color = Dim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 8.dp).widthIn(max = 180.dp))
    }
    if (open) androidx.compose.runtime.CompositionLocalProvider(LocalFolded provides true) {
        Column(Modifier.padding(start = 25.dp, bottom = 4.dp)) { content() }
    }
}
