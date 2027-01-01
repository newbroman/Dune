@file:OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)

package uk.newbroman.dune

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.lifecycle.lifecycleScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.delay
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

val Bg = Color(0xFF000000)
val Fg = Color(0xFFECE8E1)
val Dim = Color(0xFF8C877F)
val Faint = Color(0xFF3A3733)
val Sand = Color(0xFFD9B26A)

@Composable
fun DuneApp(vm: LauncherVM) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Sand, onPrimary = Bg, background = Bg, surface = Color(0xFF141311),
            onSurface = Fg, onBackground = Fg, outline = Faint, surfaceVariant = Color(0xFF1C1A17),
        )
    ) {
        // On the home hubs your wallpaper shows through (if chosen); every other screen stays solid black.
        val seeThrough = vm.store.useWallpaper.value && vm.screen == Screen.HOME
        Surface(Modifier.fillMaxSize(), color = if (seeThrough) androidx.compose.ui.graphics.Color.Transparent else Bg) {
            // The hubs stay alive underneath every other screen, so opening the app list or Settings
            // doesn't rebuild them (and the map, music watcher and pages keep their state).
            val focus = androidx.compose.ui.platform.LocalFocusManager.current
            LaunchedEffect(vm.screen) { if (vm.screen != Screen.HOME) focus.clearFocus(force = true) }   // no typing into a hidden ask bar
            androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
            androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().then(
                if (vm.screen != Screen.HOME) Modifier.clearAndSetSemantics { } else Modifier)) { HubScreen(vm) }
            Crossfade(vm.screen, label = "screen") {
                if (it != Screen.HOME) androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().background(Bg)
                    .then(Modifier.pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } })) {
                when (it) {
                    Screen.HOME -> {}
                    Screen.DRAWER -> DrawerScreen(vm)
                    Screen.SETTINGS -> SettingsScreen(vm)
                    Screen.GROUP -> GroupScreen(vm)
                    Screen.DRIVE -> DriveScreen(vm)
                    Screen.WIDGET_PICK -> WidgetPickerScreen(vm)
                    Screen.ROZMOWA -> RozmowaFull()
                    Screen.CAMERA -> CameraScreen(vm)
                    Screen.CLOZE -> ClozeFull()
                    Screen.WELLS -> WellsFull(vm)
                    Screen.SHOP -> ShopScreen(vm)
                    Screen.OPEN -> OpenAppsScreen(vm)
                    Screen.ICONS -> IconsScreen(vm)
                }
                }
            }
            }
            vm.moving?.let { MoveDialog(vm, it) }
        }
    }
}

/** Turns leftover vertical drags into gestures: [up] past the end, [down] past the top. */
@Composable
internal fun rememberOverscrollGestures(up: () -> Unit, down: () -> Unit) = remember {
    object : NestedScrollConnection {
        var acc = 0f
        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            if (source == NestedScrollSource.UserInput) {
                if (available.y == 0f || (acc != 0f && Math.signum(available.y) != Math.signum(acc))) acc = 0f
                acc += available.y
                if (acc < -160f) { acc = 0f; up() } else if (acc > 160f) { acc = 0f; down() }
            }
            return Offset.Zero
        }
        override suspend fun onPreFling(available: Velocity): Velocity { acc = 0f; return Velocity.Zero }
    }
}

// ---------------------------------------------------------------- Home

@Composable
internal fun Header(text: String, trailing: String? = null, onTrailing: (() -> Unit)? = null) {
    if (LocalFolded.current) {
        // under a Home heading: just the action, if there is one
        if (trailing != null) Row(Modifier.fillMaxWidth()) {
            Spacer(Modifier.weight(1f))
            Text(trailing, color = Dim, fontSize = 12.sp, modifier = Modifier.combinedClickable { onTrailing?.invoke() }.padding(4.dp))
        }
        return
    }
    Row(Modifier.fillMaxWidth().padding(top = 28.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text.uppercase(), color = Dim, fontSize = 12.sp, letterSpacing = 2.sp)
        Spacer(Modifier.weight(1f))
        if (trailing != null) Text(
            trailing, color = Dim, fontSize = 12.sp,
            modifier = Modifier.combinedClickable { onTrailing?.invoke() }.padding(4.dp)
        )
    }
}

@Composable
internal fun Chip(label: String, onLong: (() -> Unit)? = null, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(18.dp), color = Color.Transparent, border = BorderStroke(1.dp, Faint),
        modifier = Modifier.padding(end = 8.dp, bottom = 8.dp)
    ) {
        Text(
            label, color = Fg, fontSize = 15.sp,
            modifier = Modifier.combinedClickable(onLongClick = onLong, onClick = onClick)
                .padding(horizontal = 14.dp, vertical = 8.dp)
        )
    }
}

@Composable
internal fun ClockBlock(vm: LauncherVM) {
    val ctx = LocalContext.current
    val now by produceState(LocalDateTime.now()) {
        while (true) { value = LocalDateTime.now(); delay(1000L - System.currentTimeMillis() % 1000) }
    }
    val pattern = if (vm.store.clock24.value) "HH:mm" else "h:mm"
    Row(Modifier.fillMaxWidth().padding(top = 36.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            now.format(DateTimeFormatter.ofPattern(pattern)), color = Fg, fontSize = 76.sp,
            fontWeight = FontWeight.Thin,
            modifier = Modifier.combinedClickable { Actions.openClock(ctx) }
        )
        Spacer(Modifier.weight(1f))
        // Claude, one tap from the clock
        vm.claudeApp?.let { c ->
            Box(Modifier.clip(CircleShape).combinedClickable { vm.launch(c) }.padding(10.dp)) { AppIcon(vm, c, 44.dp) }
        }
    }
    if (vm.store.polishClock.value) {
        Text(
            PolishTime.timeWords(now.hour, now.minute), color = Sand.copy(alpha = 0.9f), fontSize = 18.sp,
            modifier = Modifier.combinedClickable {
                Speaker.speak(ctx, PolishTime.spoken(LocalDateTime.now()), PolishTime.PL)
            }
        )
        Text(
            PolishTime.dateWords(now.toLocalDate()), color = Dim, fontSize = 17.sp,
            modifier = Modifier.padding(top = 2.dp).combinedClickable(onLongClick = { Actions.openCalendar(ctx) }) {
                Speaker.speak(ctx, PolishTime.spoken(LocalDateTime.now()), PolishTime.PL)
            }
        )
    } else Text(
        now.format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.UK)), color = Dim, fontSize = 18.sp,
        modifier = Modifier.combinedClickable { Actions.openCalendar(ctx) }
    )
}

@Composable
internal fun PhraseBlock(vm: LauncherVM) {
    val ctx = LocalContext.current
    val p = vm.phrase ?: return
    Header("Phrase of the day", "another") { vm.nextPhrase() }
    Column(
        Modifier.fillMaxWidth().combinedClickable(
            onLongClick = { ctx.tryStart(Intent(Intent.ACTION_VIEW, Uri.parse(Phrases.APP_URL))) },
            onClick = { Speaker.speak(ctx, p.pl, PolishTime.PL) },
        ).padding(vertical = 4.dp)
    ) {
        Text((if (p.emoji.isNotBlank()) p.emoji + "  " else "") + p.pl, color = Fg, fontSize = 22.sp, fontWeight = FontWeight.Light)
        Text(p.en, color = Dim, fontSize = 15.sp)
        if (p.note.isNotBlank()) Text(p.note, color = Dim.copy(alpha = 0.7f), fontSize = 13.sp,
            maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
    }
}

@Composable
internal fun AssistantBlock(vm: LauncherVM) {
    val act = LocalContext.current as MainActivity
    var q by rememberSaveable { mutableStateOf("") }
    val keyboard = LocalSoftwareKeyboardController.current
    val submit = { if (q.isNotBlank()) { act.handleAsk(q.trim()); q = ""; keyboard?.hide() } }
    Row(
        Modifier.fillMaxWidth().padding(top = 22.dp)
            .border(1.dp, Faint, RoundedCornerShape(26.dp)).padding(start = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicTextField(
            value = q, onValueChange = { q = it },
            textStyle = TextStyle(color = Fg, fontSize = 17.sp), cursorBrush = SolidColor(Sand), singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go, capitalization = KeyboardCapitalization.Sentences),
            keyboardActions = KeyboardActions(onGo = { submit() }),
            modifier = Modifier.weight(1f).padding(vertical = 14.dp),
            decorationBox = { inner -> Box { if (q.isEmpty()) Text("Ask Dune…", color = Faint, fontSize = 17.sp); inner() } },
        )
        Text(
            "🎤", fontSize = 22.sp,
            modifier = Modifier.combinedClickable(onLongClick = { act.tryStart(Intent(Intent.ACTION_VOICE_COMMAND)) }) {
                act.listen("Ask Dune") { it?.let { t -> act.handleAsk(t, voice = true) } }
            }.padding(horizontal = 16.dp, vertical = 10.dp)
        )
    }
    if (vm.aiBusy || Speaker.talking) Row(Modifier.padding(top = 6.dp)) {
        Chip("■ Stop") { vm.stopAnswer() }
    }
    vm.assistantReply?.let {
        Text(it, color = Dim, fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp, start = 4.dp)
            .combinedClickable(onLongClick = { copyAnswer(act, vm) }) { vm.assistantReply = null; vm.assistantFallback = null; vm.assistantSources = emptyList(); vm.pictures = null })
        // The web pages it used: tap to open. While Dune remembers the conversation, a follow-up can just
        // say "and tomorrow?" – "New conversation" makes it forget.
        val remembered = Brain.Chat.size
        // copy or share the answer (with the web pages it used); a long press on the answer copies it too
        if (!vm.aiBusy && !it.endsWith("…")) FlowRow(Modifier.padding(top = 4.dp)) {
            Chip("⧉ Copy") { copyAnswer(act, vm) }
            Chip("↗ Share") {
                act.tryStart(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, answerText(vm)), "Share Dune's answer"))
            }
        }
        if (vm.assistantSources.isNotEmpty() || (remembered > 0 && !vm.aiBusy)) FlowRow(Modifier.padding(top = 4.dp)) {
            vm.assistantSources.forEach { (title, url) ->
                Chip("↗ " + title.take(28).ifBlank { android.net.Uri.parse(url).host ?: "source" }) {
                    act.tryStart(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)))
                }
            }
            if (remembered > 0 && !vm.aiBusy) Chip("↺ New conversation") {
                Brain.Chat.clear(); vm.assistantReply = null; vm.assistantSources = emptyList()
                act.toast("Dune has forgotten the conversation")
            }
        }
    }
    // what Dune AI set up that waits for a tap: send, call, calendar, directions
    if (vm.aiPending.isNotEmpty()) FlowRow(Modifier.padding(top = 4.dp)) {
        vm.aiPending.forEach { p -> Chip(p.label) { AiActions.tap(act, vm, p) } }
        Chip("✕") { vm.aiPending = emptyList() }
    }
    Pictures.Panel(vm)
    Listen.PickPanel(vm)
    if (!Brain.ready(act)) vm.assistantFallback?.let { f ->
        FlowRow(Modifier.padding(top = 6.dp)) {
            Chip("✦ Set up AI") { vm.assistantFallback = null; vm.assistantReply = null; vm.screen = Screen.SETTINGS
                act.toast("Scroll down to “Dune AI” and paste your OpenRouter or OpenAI key") }
            Chip("Ask Claude") { Assistant.askClaude(act, f); vm.assistantFallback = null }
            Chip("Ask Gemini") { Assistant.askGemini(act, f); vm.assistantFallback = null }
            Chip("Google") { Assistant.askGoogle(act, f); vm.assistantFallback = null }
            Chip("Translate") { Actions.translate(act, f); vm.assistantFallback = null }
        }
    }
}

@Composable
internal fun WeatherBlock(vm: LauncherVM) {
    val act = LocalContext.current as Activity
    val w = vm.weather
    val tap: () -> Unit = {
        if (vm.store.weatherPlace.value.isBlank() && !Geo.hasPermission(act)) {
            (act as MainActivity).requestPerm(Manifest.permission.ACCESS_COARSE_LOCATION) { ok ->
                if (ok) vm.refreshWeather(true) else { act.toast("Allow Location in Permissions, or set a place in Dune settings"); Actions.appSettings(act) }
            }
        } else vm.refreshWeather(true)
    }
    val weawow = vm.weatherApp
    val open: () -> Unit = { if (weawow != null) vm.launch(weawow) else tap() }

    // A Weawow (or other) widget chosen for this spot replaces Dune's own weather.
    val placed = vm.store.weatherWidget.value.split(':')
    val wid = placed.getOrNull(0)?.toIntOrNull()
    val info = remember(wid) { wid?.let { android.appwidget.AppWidgetManager.getInstance(act).getAppWidgetInfo(it) } }
    if (wid != null && info != null) {
        Box(Modifier.padding(top = 16.dp)) {
            HostedWidget(act as MainActivity, wid, info, placed.getOrNull(1)?.toIntOrNull() ?: 140)
        }
        return
    }

    Column(Modifier.padding(top = 20.dp).combinedClickable(onLongClick = tap, onClick = open)) {
        if (w != null) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text("${w.temp}°", color = Sand, fontSize = 30.sp, fontWeight = FontWeight.Light)
                Text("  ${w.summary}", color = Fg, fontSize = 18.sp, modifier = Modifier.padding(bottom = 4.dp))
            }
            val bits = listOfNotNull(
                "H ${w.high}°  L ${w.low}°",
                w.rainChance?.let { "rain $it%" },
                "wind ${w.wind} mph",
                w.place.ifBlank { null },
            )
            Text(bits.joinToString("  ·  "), color = Dim, fontSize = 14.sp)
        }
        vm.weatherMsg?.let { Text(it, color = Dim, fontSize = 14.sp) }
    }
    if (weawow != null) Text(
        "use a Weawow widget here  →", color = Faint, fontSize = 13.sp,
        modifier = Modifier.combinedClickable { vm.chooseWeatherWidget() }.padding(vertical = 4.dp)
    )
}

@Composable
internal fun FavouritesBlock(vm: LauncherVM) {
    val s = vm.store
    // apps, web pages ("web:<url>") and home-screen links ("pin:<pkg>|<id>") side by side
    val favs: List<Any> = s.favourites.mapNotNull { k -> vm.appByKey(k) ?: vm.favWeb(k) ?: vm.favPinned(k) }
    var picking by remember { mutableStateOf(false) }
    if (picking) AppPicker(vm, exclude = remember(picking) { favs.filterIsInstance<AppEntry>().map { it.pkg }.toSet() },
        onPick = { pkg -> vm.apps.firstOrNull { it.pkg == pkg }?.let { if (it.key !in s.favourites) s.toggleFavourite(it.key) } },
        onDismiss = { picking = false })
    Header("Favourites", "+ add") { picking = true }
    if (favs.isEmpty()) {
        Text("Tap + add, or long-press an app in the app list, to pin it here", color = Faint, fontSize = 15.sp)
        return
    }
    // Icons only, five to a row
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        favs.chunked(5).forEach { row ->
            Row(Modifier.fillMaxWidth()) {
                row.forEach { f -> Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    when (f) { is AppEntry -> FavIcon(vm, f); is Pinned -> FavPinIcon(vm, f); else -> FavWebIcon(vm, f as WebApp) }
                } }
                repeat(5 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun FavIcon(vm: LauncherVM, a: AppEntry) {
    val s = vm.store
    var menu by remember { mutableStateOf(false) }
    Box {
        Box(
            Modifier.clip(RoundedCornerShape(14.dp))
                .combinedClickable(onLongClick = { menu = true }, onClick = { vm.launch(a) })
                .padding(8.dp)
        ) { AppIcon(vm, a, 50.dp) }
        DuneMenu(menu, onDismissRequest = { menu = false }) {
            Text(a.label, color = Dim, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
            DropdownMenuItem(text = { Text("Move left") }, onClick = { menu = false; s.moveFavourite(a.key, -1) })
            DropdownMenuItem(text = { Text("Move right") }, onClick = { menu = false; s.moveFavourite(a.key, 1) })
            DropdownMenuItem(text = { Text("Remove from favourites") }, onClick = { menu = false; s.toggleFavourite(a.key) })
            DropdownMenuItem(text = { Text("Move or copy to group…") }, onClick = { menu = false; vm.moving = a })
            DropdownMenuItem(text = { Text("App info") }, onClick = { menu = false; vm.appInfo(a) })
        }
    }
}

@Composable
private fun FavPinIcon(vm: LauncherVM, p: Pinned) {
    val s = vm.store
    val key = vm.pinKey(p)
    var menu by remember { mutableStateOf(false) }
    Box {
        Box(
            Modifier.clip(RoundedCornerShape(14.dp))
                .combinedClickable(onLongClick = { menu = true }, onClick = { vm.launchPinned(p) })
                .padding(8.dp)
        ) { LinkIcon(vm, p, 50.dp) }
        DuneMenu(menu, onDismissRequest = { menu = false }) {
            Text(p.label, color = Dim, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
            DropdownMenuItem(text = { Text("Move left") }, onClick = { menu = false; s.moveFavourite(key, -1) })
            DropdownMenuItem(text = { Text("Move right") }, onClick = { menu = false; s.moveFavourite(key, 1) })
            DropdownMenuItem(text = { Text("Remove from favourites") }, onClick = { menu = false; s.toggleFavourite(key) })
        }
    }
}

@Composable
private fun FavWebIcon(vm: LauncherVM, w: WebApp) {
    val s = vm.store
    val key = "web:" + w.url
    var menu by remember { mutableStateOf(false) }
    Box {
        Box(
            Modifier.clip(RoundedCornerShape(14.dp))
                .combinedClickable(onLongClick = { menu = true }, onClick = { vm.openWeb(w) })
                .padding(8.dp)
        ) { WebIcon(vm, w, 50.dp) }
        DuneMenu(menu, onDismissRequest = { menu = false }) {
            Text(w.label, color = Dim, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
            DropdownMenuItem(text = { Text("Move left") }, onClick = { menu = false; s.moveFavourite(key, -1) })
            DropdownMenuItem(text = { Text("Move right") }, onClick = { menu = false; s.moveFavourite(key, 1) })
            DropdownMenuItem(text = { Text("Remove from favourites") }, onClick = { menu = false; s.toggleFavourite(key) })
        }
    }
}

@Composable
internal fun TermuxBlock(vm: LauncherVM) {
    val act = LocalContext.current as Activity
    val shortcuts = parseShortcuts(vm.store.termuxLines.value)
    val pinned = vm.termuxPinned
    Header("Termux", "edit") { vm.screen = Screen.SETTINGS }
    FlowRow {
        pinned.forEach { p -> Chip("▸ " + p.label, onLong = { vm.store.removePinned(p) }) { vm.launchPinned(p) } }
        shortcuts.forEach { sc -> Chip(sc.label) { Actions.termux(act, sc.command) } }
        Chip("+") { (act as MainActivity).addShortcutFrom(TERMUX, "com.termux.widget") }
    }
}

@Composable
internal fun L14Block(vm: LauncherVM) {
    val act = LocalContext.current as Activity
    val s = vm.store
    val host = s.l14Host.value.trim()
    val status = if (host.isEmpty()) null else l14Summary(vm.l14Online, vm.l14Status)
    Header("L14", status) { vm.checkL14() }
    if (host.isEmpty()) {
        Text(
            "Set the L14's address in settings  →", color = Dim, fontSize = 15.sp,
            modifier = Modifier.combinedClickable { vm.screen = Screen.SETTINGS }.padding(vertical = 6.dp)
        )
        return
    }
    L14Warnings(vm)
    NrgTasks(vm)
    L14Steps(vm)
    // Day to day: Connect (Tailscale on, test the L14, open the session) and Disconnect (Tailscale off), then your own commands.
    // SSH, Termius, Wake, set up Termux and keep Termux alive are under the status line's details.
    val vpn = remember(vm.resumeTick, vm.vpnOn, vm.l14Online) { L14Connect.vpnOn(act) }
    FlowRow {
        Chip("Connect") { vm.connectL14(act as MainActivity) }
        if (vpn) Chip("Disconnect") {
            L14Connect.tailscaleOff(act)
            (act as MainActivity).lifecycleScope.launch { kotlinx.coroutines.delay(1500); vm.vpnOn = L14Connect.vpnOn(act); vm.checkL14() }
        }
        parseShortcuts(s.l14Lines.value).forEach { sc ->
            Chip(sc.label) { Actions.termux(act, Actions.sshCommand(s, sc.command)) }
        }
    }
}

/**
 * Why sessions die when Termux is in the background, and the switches that stop it: battery optimisation
 * (Dune can ask Android for Termux and Tailscale), Termux's own wake lock, and Android 12+'s phantom
 * process killer, which only adb can turn off.
 */
@Composable
internal fun KeepTermuxAliveDialog(vm: LauncherVM, onClose: () -> Unit) {
    val act = LocalContext.current as Activity
    val apps = listOf("Termux" to TERMUX, "Tailscale" to L14Connect.TAILSCALE_APP).filter { act.isInstalled(it.second) }
    val adb = L14Connect.adbLines.joinToString("\n")
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Keep Termux alive") },
        text = {
            Column(Modifier.scrollWithBar()) {
                Text("Android stops background apps to save power; a session or Tailscale in Termux then times out. " +
                    "Connect takes Termux's wake lock while it runs and uses keepalives, mosh and tmux, but these switches matter too:",
                    color = Dim, fontSize = 13.sp, modifier = Modifier.padding(bottom = 8.dp))
                apps.forEach { (name, pkg) ->
                    val off = remember(vm.resumeTick, pkg) { L14Connect.ignoringBattery(act, pkg) }
                    Text(
                        if (off) "✓  $name: not battery optimised" else "○  $name: battery optimised  →  allow in background",
                        color = if (off) Dim else Fg, fontSize = 16.sp,
                        modifier = Modifier.fillMaxWidth().combinedClickable { L14Connect.requestNoBatteryLimits(act, pkg) }.padding(vertical = 8.dp)
                    )
                }
                Text("Termux's notification: pull it down and tap “Acquire wakelock” to keep it awake between sessions.",
                    color = Dim, fontSize = 13.sp, modifier = Modifier.padding(vertical = 6.dp))
                Text("Android 12+ also kills “phantom” background processes (tailscaled, ssh). Only adb can turn that off – " +
                    "once, on the L14 with the phone plugged in by USB and USB debugging on:",
                    color = Dim, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp, bottom = 4.dp))
                L14Connect.adbLines.forEach { Text(it, color = Fg, fontSize = 12.sp, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, modifier = Modifier.padding(vertical = 2.dp)) }
                Text("On the L14, for mosh (a session that survives the phone sleeping) and tmux:",
                    color = Dim, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp, bottom = 4.dp))
                L14Connect.l14Lines.forEach { Text(it, color = Fg, fontSize = 12.sp, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, modifier = Modifier.padding(vertical = 2.dp)) }
            }
        },
        confirmButton = { TextButton(onClick = { L14Connect.copy(act, "adb", adb + "\n" + L14Connect.l14Lines.joinToString("\n")) }) { Text("Copy the commands") } },
        dismissButton = { TextButton(onClick = onClose) { Text("Close") } }
    )
}

private val L14Fail = Color(0xFFE0806A)

/** The L14's problems under its header; tap to show every check, tap again to hide them. */
@Composable
private fun L14Warnings(vm: LauncherVM) {
    val st = vm.l14Status
    vm.l14StatusErr?.let { Text(it, color = Dim, fontSize = 13.sp, modifier = Modifier.padding(bottom = 6.dp)) }
    if (st == null) return
    val stale = vm.l14Online != true
    val asOf = remember(st.receivedAt) {
        java.text.SimpleDateFormat("EEE HH:mm", Locale.UK).format(java.util.Date(st.receivedAt))
    }
    val shown = if (vm.l14ShowAll) st.items else st.problems
    Column(Modifier.combinedClickable { vm.l14ShowAll = !vm.l14ShowAll }.padding(bottom = 8.dp)) {
        if (stale) Text("Last report $asOf:", color = Dim, fontSize = 13.sp)
        if (shown.isEmpty()) {
            Text("All checks OK  ·  tap for details", color = Dim, fontSize = 13.sp)
        }
        var group = ""
        shown.forEach { i ->
            if (vm.l14ShowAll && i.group != group) {
                group = i.group
                Text(group, color = Dim, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
            }
            val (mark, colour) = when (i.level) {
                "fail" -> "✕" to L14Fail
                "warn" -> "!" to Sand
                "ok" -> "✓" to Dim
                else -> "·" to Dim
            }
            Text(
                "$mark  ${i.name}: ${i.detail}",
                color = if (stale && i.isProblem) colour.copy(alpha = 0.6f) else colour,
                fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(vertical = 1.dp)
            )
        }
    }
}

/** Open tasks from NRG's task register, as last checked on the L14. Tap the title line to fold. */
@Composable
private fun NrgTasks(vm: LauncherVM) {
    val t = vm.l14Status?.tasks ?: return
    val s = vm.store
    val at = t.checked.substringAfter('T', "").take(5)
    val head = "NRG tasks: ${t.open} open" + (if (t.broken > 0) ", ${t.broken} broken" else "") +
        (if (at.isNotEmpty()) "  ·  checked $at" else "") + if (s.l14TasksOpen.value) "  ▾" else "  ▸"
    Text(
        head, color = Dim, fontSize = 13.sp,
        modifier = Modifier.combinedClickable { s.l14TasksOpen.set(!s.l14TasksOpen.value) }.padding(vertical = 4.dp)
    )
    if (!s.l14TasksOpen.value) return
    Column(Modifier.padding(bottom = 8.dp)) {
        t.rows.forEach { r ->
            Text(
                "${r.id}  ${r.title}", color = Fg, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(vertical = 2.dp)
            )
        }
        if (t.rows.isEmpty()) Text("Nothing open", color = Dim, fontSize = 13.sp)
    }
}

// ---------------------------------------------------------------- App drawer

@Composable
fun DrawerScreen(vm: LauncherVM) {
    val ctx = LocalContext.current
    val s = vm.store
    var query by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) {
        if (s.autoKeyboard.value) { delay(150); runCatching { focus.requestFocus() }; keyboard?.show() }
    }
    val q = query.trim().lowercase()
    val visible = remember(vm.apps, s.hidden, q) {
        val base = vm.apps.filter { it.key !in s.hidden }
        if (q.isEmpty()) base else {
            fun initials(l: String) = l.split(' ', '-', '.').filter { it.isNotEmpty() }.joinToString("") { it.take(1) }.lowercase()
            base.filter { a -> a.label.lowercase().contains(q) || initials(a.label).startsWith(q) }
                .sortedBy { a -> if (a.label.lowercase().startsWith(q)) 0 else 1 }
        }
    }
    DisposableEffect(Unit) { onDispose { keyboard?.hide() } }
    val gestures = rememberOverscrollGestures(up = {}, down = { vm.goHome() })
    val found = rememberLookups(query)
    val aiReady = remember { Brain.ready(ctx) }

    Column(Modifier.fillMaxSize().systemBarsPadding().imePadding().padding(horizontal = 24.dp)) {
        BasicTextField(
            value = query, onValueChange = { query = it },
            textStyle = TextStyle(color = Fg, fontSize = 22.sp), cursorBrush = SolidColor(Sand), singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go, autoCorrectEnabled = false),
            keyboardActions = KeyboardActions(onGo = {
                if (q.isNotEmpty()) visible.firstOrNull()?.let { vm.launch(it); query = "" } ?: Actions.webSearch(ctx, query)
            }),
            modifier = Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 12.dp).focusRequester(focus),
            decorationBox = { inner ->
                Box { if (query.isEmpty()) Text("Search or ask…", color = Faint, fontSize = 22.sp); inner() }
            },
        )
        ScrollColumn(Modifier.weight(1f).fillMaxWidth().nestedScroll(gestures)) {
            items(visible, key = { it.key }) { a -> AppRow(vm, a) }
            commandResults(vm, ctx as MainActivity, query, found, aiReady) { query = "" }
            if (q.length >= 2) Hubs.enabled(s).flatMap { it.search(ctx, vm, query.trim()) }.forEachIndexed { i, (label, go) ->
                item(key = "hub$i") {
                    Text(label, color = Fg, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth().combinedClickable { go(); query = "" }.padding(vertical = 10.dp))
                }
            }
            // Settings that match, e.g. "wake" → "MAC address for Wake (L14)".
            if (q.length >= 3) {
                val words = query.trim().lowercase().split(Regex("\\s+"))
                SETTINGS_INDEX.filter { (label, sec) -> (label + " " + sec).lowercase().let { t -> words.all { it in t } } }.take(4).forEachIndexed { i, (label, sec) ->
                    item(key = "set$i") {
                        Text("⚙ $label  ·  ${sec.substringBefore(" (")}", color = Dim, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth().combinedClickable { vm.settingsJump = sec; vm.screen = Screen.SETTINGS; query = "" }.padding(vertical = 10.dp))
                    }
                }
            }
            if (q.isNotEmpty()) item {
                Text(
                    "Search the web for “${query.trim()}”", color = Dim, fontSize = 17.sp,
                    modifier = Modifier.fillMaxWidth().combinedClickable { Actions.webSearch(ctx, query.trim()) }
                        .padding(vertical = 12.dp)
                )
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun AppRow(vm: LauncherVM, a: AppEntry) {
    val ctx = LocalContext.current
    val s = vm.store
    var menu by remember { mutableStateOf(false) }
    val fav = a.key in s.favourites
    Box {
        Row(
            Modifier.fillMaxWidth()
                .combinedClickable(onLongClick = { menu = true }, onClick = { vm.launch(a) })
                .padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(a.label, color = Fg, fontSize = 20.sp)
            if (fav) Text("  •", color = Sand, fontSize = 20.sp)
        }
        AppMenu(vm, a, menu) { menu = false }
    }
}

/** An app's long-press menu: favourite, its shortcuts, group, hide, info, uninstall. */
@Composable
internal fun AppMenu(vm: LauncherVM, a: AppEntry, open: Boolean, close: () -> Unit) {
    val ctx = LocalContext.current
    val s = vm.store
    val fav = a.key in s.favourites
    fun dismiss() { close() }
    run {
        DuneMenu(open, onDismissRequest = { dismiss() }) {
            DropdownMenuItem(
                text = { Text(if (fav) "Remove from favourites" else "Add to favourites") },
                onClick = { dismiss(); s.toggleFavourite(a.key) })
            vm.appShortcuts(a).forEach { sc ->
                DropdownMenuItem(text = { Text("› " + (sc.shortLabel ?: "")) }, onClick = { dismiss(); vm.launchShortcutInfo(sc) })
            }
            DropdownMenuItem(text = { Text("Move or copy to group…  (${vm.groupOf(a)})") }, onClick = { dismiss(); vm.moving = a })
            DropdownMenuItem(text = { Text("Hide") }, onClick = { dismiss(); s.setHidden(a.key, true) })
            DropdownMenuItem(text = { Text("App info") }, onClick = { dismiss(); vm.appInfo(a) })
            DropdownMenuItem(text = { Text("Uninstall") }, onClick = {
                dismiss()
                ctx.tryStart(Intent(Intent.ACTION_DELETE, Uri.parse("package:${a.pkg}")))
            })
        }
    }
}

// ---------------------------------------------------------------- Settings

@Composable
fun SettingsScreen(vm: LauncherVM) {
    val act = LocalContext.current as Activity
    val s = vm.store
    val list = androidx.compose.foundation.lazy.rememberLazyListState()
    val scope = rememberCoroutineScope()
    val heads = remember { HashMap<String, Int>() }   // section → its row in the list (filled as the list is built)
    var query by rememberSaveable { mutableStateOf("") }
    fun jump(sec: String) {
        query = ""   // back to the full list, then scroll once it's laid out
        heads[sec]?.let { i -> scope.launch { kotlinx.coroutines.delay(80); list.scrollToItem(i) } }
    }
    // Opened from the app search on a setting: go straight to its section.
    LaunchedEffect(vm.settingsJump) {
        val sec = vm.settingsJump ?: return@LaunchedEffect
        scope.launch { kotlinx.coroutines.delay(150); jump(sec) }   // (clearing the request below restarts this effect)
        vm.settingsJump = null
    }

    Column(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
        Text("←  Settings", color = Fg, fontSize = 22.sp,
            modifier = Modifier.padding(horizontal = 24.dp).combinedClickable { vm.goHome() }.padding(top = 20.dp, bottom = 8.dp))
        // Search every setting by name.
        Row(Modifier.padding(horizontal = 24.dp).fillMaxWidth().border(1.dp, Faint, RoundedCornerShape(22.dp)).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically) {
            BasicTextField(query, { query = it }, singleLine = true, textStyle = TextStyle(color = Fg, fontSize = 16.sp), cursorBrush = SolidColor(Sand),
                modifier = Modifier.weight(1f).padding(vertical = 11.dp),
                decorationBox = { inner -> Box { if (query.isEmpty()) Text("Search settings…", color = Faint, fontSize = 16.sp); inner() } })
            if (query.isNotEmpty()) Text("✕", color = Dim, fontSize = 15.sp, modifier = Modifier.combinedClickable { query = "" }.padding(8.dp))
        }
        // Jump to a section.
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 6.dp)) {
            SETTINGS_INDEX.map { it.second }.distinct().forEach { sec ->
                Text(sec.substringBefore(" (").substringBefore(" –"), color = Dim, fontSize = 13.sp,
                    modifier = Modifier.combinedClickable { jump(sec) }.padding(horizontal = 8.dp, vertical = 6.dp))
            }
        }
        if (query.isNotBlank()) {
            val words = query.trim().lowercase().split(Regex("\\s+"))
            val hits = SETTINGS_INDEX.filter { (label, sec) -> val t = (label + " " + sec).lowercase(); words.all { it in t } }
            ScrollColumn(Modifier.fillMaxSize().padding(horizontal = 24.dp)) {
                if (hits.isEmpty()) item { Note("No setting matches “$query”") }
                items(hits) { (label, sec) ->
                    Column(Modifier.fillMaxWidth().combinedClickable { jump(sec) }.padding(vertical = 8.dp)) {
                        Text(label, color = Fg, fontSize = 16.sp)
                        Text(sec, color = Dim, fontSize = 12.sp)
                    }
                }
            }
            return@Column
        }
    ScrollColumn(Modifier.fillMaxSize().padding(horizontal = 24.dp), state = list) {
        val c = Counting(this, heads)
        with(c) {

        section("Hubs")
        item { HubSettings(vm) }

        section("Set up")
        item { LinkRow("Make Dune the home app") { Actions.homeSettings(act) } }
        item { LinkRow("Notification access") { Actions.notificationAccess(act) } }
        item {
            Note("If Dune is greyed out there: open App info below › ⋮ menu › Allow restricted settings.")
            LinkRow("App info (permissions, restricted settings)") { Actions.appSettings(act) }
        }
        item {
            LinkRow("Location for weather") {
                (act as MainActivity).requestPerm(Manifest.permission.ACCESS_COARSE_LOCATION) { ok ->
                    if (ok) vm.refreshWeather(true) else { act.toast("Allow Location in Permissions"); Actions.appSettings(act) }
                }
            }
        }
        item {
            LinkRow("Allow running Termux commands") {
                (act as MainActivity).requestPerm(TERMUX_PERMISSION) {
                    if (it) act.toast("Allowed. In Termux also set allow-external-apps = true in ~/.termux/termux.properties")
                    else { act.toast("Allow \"Run commands in Termux environment\" for Dune"); Actions.appSettings(act) }
                }
            }
        }

        section("Home screen")
        item { Toggle("24-hour clock", s.clock24) }
        item { Toggle("Date and time in Polish", s.polishClock) }
        item { Toggle("Ask bar (assistant)", s.showAssistant) }
        item { Toggle("Polish phrase of the day", s.showPhrase) }
        item { Toggle("Weather", s.showWeather) }
        item { Toggle("Sky background", s.showSky) }
        item {
            val tick = vm.resumeTick   // re-read the wallpaper state on returning from Android's screen
            val active = remember(tick) { SkyWallpaper.isActive(act) }
            val onLock = remember(tick) { SkyWallpaper.liveOnLock(act) }
            LinkRow(when { onLock -> "✓ Dune Sky is on the home and lock screen – change it"
                active -> "✓ Dune Sky is your wallpaper – change it"
                else -> "Use the sky as your wallpaper and lock screen" }) { SkyWallpaper.choose(act) }
            if (active && !onLock && !s.skyLock.value) LinkRow("The lock screen still has the old picture – put the sky there") {
                act.toast(if (SkyWallpaper.moveLiveToLock(act)) "Dune Sky is on the lock screen now" else "This phone's lock screen won't take it – turn on the sky picture below")
                vm.resumeTick++
            }
            Note("Sets “Dune Sky” – the same sky, planets and weather, moving – as Android's wallpaper, so it's there when you wake the phone.")
        }
        item {
            val scope = rememberCoroutineScope()
            Toggle("Sky picture on the lock screen", s.skyLock) { SkyWallpaper.setPicture(act, it, scope) }
            Note("For lock screens that won't show a moving wallpaper: a still picture of the sky, redrawn as the sky and weather change.")
        }
        item { Toggle("Show the phone's wallpaper behind Dune instead of drawing the sky", s.useWallpaper) }
        item { Toggle("Weather on the sky", s.skyWeather) }
        item { Toggle("Turn the sky with the compass", s.skyCompass) }
        item { Toggle("Favourites", s.showFavs) }
        item { Toggle("Bookmarks", s.showBookmarks) }
        item { Toggle("Termux shortcuts", s.showTermux) }
        item { Toggle("L14", s.showL14) }
        item { Toggle("Open keyboard with app list", s.autoKeyboard) }

        section("Dune AI")
        item { AiSettings(vm) }

        section("Workspaces (two apps side by side)")
        item {
            Note("One per line:  Name | first app | second app. Names can be the start of an app's name. " +
                "Tap a workspace on the home screen to open both in split screen.")
            Field("Workspaces", s.workspaces, multi = true)
        }
        item {
            val on = remember(vm.resumeTick) { SplitService.enabled() }
            LinkRow(if (on) "✓ Dune split screen is on" else "Turn on “Dune split screen” (needed on most phones)") { SplitService.settings(act) }
            Note("In Accessibility › Downloaded apps (or Installed services) › Dune split screen. While a workspace opens it taps through Recent apps for you. If it's greyed out, allow restricted settings for Dune first (app info › ⋮).")
            SplitService.log(act)?.let { lg -> LinkRow("Share the split-screen log") {
                act.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, lg), "Split-screen log")) } }
        }
        item { Toggle("Show workspaces on the home screen", s.showWorkspaces) }

        section("Backup")
        item { BackupSettings(act as MainActivity) }

        section("Phone care")
        item { PhoneCareSettings(vm, act as MainActivity) }

        section("Coinbase")
        item { CoinbaseSettings(vm) }
        // Holdings live here now, not on Home; fetched when you open this part of Settings.
        if (vm.coinbaseKey != null) item { LaunchedEffect(Unit) { vm.refreshCoinbase() }; CoinbaseBlock(vm) }

        section("Drive mode")
        item {
            Note("Drive mode opens when your phone connects to a car below, and closes when it disconnects. " +
                "It reads new messages aloud and lets you reply by voice.")
            Field("Home address (for “navigate home”)", s.homeAddress)
            Field("BBC Sounds favourite shows, one per line (“play Unclassified”, “my Sounds favourites”)", s.soundsFavourites, multi = true)
            Toggle("Dune's voice follows the media volume", s.speakOnMedia)
            Note("On: Dune speaks at your media volume, and music dips while it talks. Off: it speaks on the sat-nav channel, " +
                "whose volume is set separately (often only while a sat-nav is talking) – very quiet on some phones.")
            LaunchedEffect(s.speakOnMedia.value) { Speaker.applyChannel(act) }
            LinkRow("Test Dune's voice") { Speaker.speak(act, "This is Dune's voice at the current volume.") }
        }
        item { Toggle("Start automatically in the car", s.driveAuto) }
        item { Toggle("Read new messages aloud", s.driveReadAloud) }
        item { Toggle("Landscape Drive screen", s.driveLandscape) }
        item {
            Toggle("Turn the Wi-Fi hotspot on in Drive mode", s.driveHotspot)
            if (s.driveHotspot.value) Toggle("…and off again when Drive mode ends", s.driveHotspotOff)
            if (s.driveHotspot.value && !SplitService.enabled()) LinkRow("Turn on Dune's accessibility service (needed to flip the hotspot switch)") { SplitService.settings(act) }
            if (s.driveHotspot.value) Note("Android doesn't let apps switch the hotspot directly, so Dune opens the hotspot page, flips the switch and comes back.")
        }
        item { WakeWordSettings(vm) }
        item { CarPicker(vm) }
        item { LinkRow("Start Drive mode now") { Drive.set(act, true); vm.screen = Screen.DRIVE } }

        section("Voice commands check")
        item {
            Note("Whether each thing you might ask Dune has what it needs on this phone – permissions, special access, the apps it hands over to.")
            VoiceCheck.Panel(vm)
        }

        section("Learn")
        item {
            Toggle("Read a new card aloud when you open Learn", s.learnSpeakOnOpen)
            Note("Off: Tongues stays quiet until you tap it, and pauses (hands-free too) whenever you leave the Learn hub. " +
                "On: each time you open Learn it moves to the next card and says it.")
        }

        section("Camera")
        item {
            Toggle("Photo and Video open the phone's own camera", s.phoneCamera)
            Note("The phone's camera app has its own extras (night, pro, high-resolution…). Dune's camera keeps 360, panorama and time-lapse – " +
                "they have their own buttons in the Record hub. Long-press Photo or Video there to use Dune's camera instead.")
            var astro by remember { mutableStateOf<String?>(null) }
            LinkRow(if (astro == null) "Check the cameras for night-sky photos" else "Hide the night-sky check") {
                astro = if (astro == null) AstroCheck.report(act) else null
            }
            astro?.let { r ->
                Text(r, color = Fg, fontSize = 13.sp, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                    modifier = Modifier.padding(vertical = 6.dp))
                Chip("copy report") {
                    act.getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(android.content.ClipData.newPlainText("Camera check", r))
                    act.toast("Copied – paste it to Claude")
                }
            }
        }

        section("Weather")
        item {
            if (s.weatherWidget.value.isNotBlank()) {
                Note("The weather spot shows a widget.")
                LinkRow("Change the weather widget") { vm.chooseWeatherWidget() }
                LinkRow("Make it taller") { (act as MainActivity).resizeWeatherWidget(40) }
                LinkRow("Make it shorter") { (act as MainActivity).resizeWeatherWidget(-40) }
                LinkRow("Use Dune's own weather instead") { (act as MainActivity).clearWeatherWidget() }
            } else LinkRow("Use a Weawow widget for the weather") { vm.chooseWeatherWidget() }
        }
        item { Field("Place (blank = phone location)", s.weatherPlace) }

        section("Termux shortcuts")
        item {
            Note("One-tap: put a script in Termux's ~/.shortcuts, then tap “+” in the Termux row and pick it. " +
                "A shortcut named L14 (or ssh…) is used by the L14 SSH button. Long-press a ▸ chip to remove it.")
            Note("Fallback lines (copied for you to paste):  Label | command")
            Field("Shortcuts", s.termuxLines, multi = true)
        }

        section("L14")
        item { Field("Address (IP or hostname)", s.l14Host) }
        item { Field("User", s.l14User) }
        item { Field("SSH port", s.l14Port, number = true) }
        item { Field("MAC address for Wake (optional)", s.l14Mac) }
        item {
            Note("Warnings (backups, services, disk, NRG jobs) come from l14-status on the L14. " +
                "Get its token on the L14 with:  l14-status.py token   Remove the token to turn warnings off.")
            Field("Status port", s.l14StatusPort, number = true)
            run {
                var have by remember { mutableStateOf(vm.l14Token().isNotEmpty()) }
                if (have) LinkRow("✓ Status token saved (encrypted) – remove it") { Secure.put(act, "l14Token", null); have = false }
                else {
                    var t by remember { mutableStateOf("") }
                    androidx.compose.material3.OutlinedTextField(t, { t = it }, label = { Text("Status token") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    LinkRow("Save the token") { if (t.isNotBlank()) { Secure.put(act, "l14Token", t.trim()); t = ""; have = true; vm.checkL14() } }
                }
            }
        }
        item {
            Note("Commands run on the L14 over SSH, one per line:  Label | command")
            Field("L14 commands", s.l14Lines, multi = true)
        }
        item {
            Note("Connect (in the L14 section) opens Termux and runs ~/bin/l14: wake lock, Tailscale up – the login page opens " +
                "by itself if it must – then mosh or ssh into a tmux session on the L14. Set up once; it installs the packages, " +
                "the script, ssh keepalives and allow-external-apps.")
            LinkRow("Set up Termux for the L14") { L14Connect.setup(act, s) }
            var keep by remember { mutableStateOf(false) }
            LinkRow("Keep Termux alive") { keep = true }
            if (keep) KeepTermuxAliveDialog(vm) { keep = false }
        }

        section("Groups")
        item {
            Note("Apps are sorted automatically; long-press any app › Move or copy to group to change one. " +
                "Rules, one group per line:  Name | keywords. First match wins. Keywords match the start of a word in the app's name; " +
                "=name matches exactly; a.b.c is a package; @web:site matches installed web apps; @cat:game uses Android's category.")
            Field("Group rules", s.groupRules, multi = true)
            LinkRow("Restore the suggested rules") { s.groupRules.set(DEFAULT_GROUP_RULES) }
            LinkRow("Put every app back in its automatic group") { s.resetGroups(); act.toast("Groups reset") }
        }

        val hidden = vm.apps.filter { it.key in s.hidden }
        if (hidden.isNotEmpty()) {
            section("Hidden apps – tap to show")
            items(hidden, key = { "h" + it.key }) { a -> LinkRow(a.label) { s.setHidden(a.key, false) } }
        }
        item {
            val v = remember { runCatching { act.packageManager.getPackageInfo(act.packageName, 0).versionName }.getOrNull() ?: "" }
            Text("Dune $v", color = Faint, fontSize = 12.sp, modifier = Modifier.padding(vertical = 32.dp))
        }
        }
    }
    }
}

@Composable
internal fun LinkRow(label: String, onClick: () -> Unit) = Text(
    "$label  →", color = Fg, fontSize = 17.sp,
    modifier = Modifier.fillMaxWidth().combinedClickable(onClick = onClick).padding(vertical = 10.dp)
)

@Composable
internal fun Note(text: String) = Text(text, color = Dim, fontSize = 13.sp, modifier = Modifier.padding(bottom = 6.dp))

/** "OK Computer": setting up the offline wake word for Drive mode. */
@Composable
private fun WakeWordSettings(vm: LauncherVM) {
    val act = LocalContext.current as MainActivity
    val scope = rememberCoroutineScope()
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(vm.resumeTick) { tick++ }
    val p = act.getSharedPreferences("dune", 0)
    var on by remember { mutableStateOf(WakeWord.enabled(act)) }
    val model = remember(tick, WakeWord.status) { WakeWord.hasModel(act) }
    val mic = remember(tick) { WakeWord.hasMic(act) }
    val popUp = remember(tick) { WakeWord.canPopUp(act) }
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Row(Modifier.fillMaxWidth().combinedClickable {
            on = !on; p.edit().putBoolean("wakeWord", on).apply(); WakeWord.sync(act)
        }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Wake word “${WakeWord.PHRASE}” in Drive mode", color = Fg, fontSize = 17.sp, modifier = Modifier.weight(1f))
            Switch(checked = on, onCheckedChange = null)
        }
        if (on) {
            Note("Say “OK Computer”, then your command, as if you'd tapped Speak. It listens offline and only in Drive mode.")
            if (!model) LinkRow("1. Download the speech model (about 40 MB)") {
                scope.launch { WakeWord.download(act); tick++; WakeWord.sync(act) }
            } else Note("✓ Speech model ready")
            if (!mic) LinkRow("2. Allow the microphone") { act.requestPerm(android.Manifest.permission.RECORD_AUDIO) { tick++; WakeWord.sync(act) } }
            else Note("✓ Microphone allowed")
            if (!popUp) LinkRow("3. Allow “Display over other apps” (so it works over Maps)") {
                act.tryStart(Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + act.packageName)))
            } else Note("✓ Can open over other apps")
            if (WakeWord.status.isNotBlank() && WakeWord.status != "Ready") Note(WakeWord.status)
        }
    }
}

@Composable
internal fun Toggle(label: String, f: Store.Flag, onChange: (Boolean) -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().combinedClickable { f.set(!f.value); onChange(f.value) }.padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, color = Fg, fontSize = 17.sp)
        Switch(checked = f.value, onCheckedChange = { f.set(it); onChange(it) })
    }
}

@Composable
internal fun Field(label: String, v: Store.Str, multi: Boolean = false, number: Boolean = false) {
    OutlinedTextField(
        value = v.value, onValueChange = { v.set(it) },
        label = { Text(label) }, singleLine = !multi, minLines = if (multi) 3 else 1,
        textStyle = TextStyle(fontSize = 16.sp, color = Fg),
        keyboardOptions = KeyboardOptions(
            keyboardType = if (number) KeyboardType.Number else KeyboardType.Text, autoCorrectEnabled = false,
        ),
        modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
    )
}

// ---------------------------------------------------------------- Groups and icons

@Composable
fun AppIcon(vm: LauncherVM, a: AppEntry, size: Dp) {
    val bmp = vm.icon(a)
    if (bmp != null) Image(bmp, contentDescription = null, modifier = Modifier.size(size))
    else Box(Modifier.size(size).clip(CircleShape).background(Faint))
}

@Composable
internal fun GroupsBlock(vm: LauncherVM, title: Boolean = true) {
    val groups = vm.groupNames.map { it to vm.appsIn(it) }
        .filter { (n, l) -> l.isNotEmpty() || n.equals("Links", true) || vm.webLinksFor(n).isNotEmpty() }
    if (groups.isEmpty()) return
    if (title) Header("Groups")
    groups.forEach { (name, list) -> GroupRow(vm, name, list) }
}

/** One category on the groups page: just its name and how many things are in it. */
@Composable
private fun GroupRow(vm: LauncherVM, name: String, list: List<AppEntry>) {
    var menu by remember { mutableStateOf(false) }
    val count = list.size + vm.webLinksFor(name).size + (if (name.equals("Links", true)) vm.linkPinned.size else 0)
    Box {
        Row(
            Modifier.fillMaxWidth()
                .combinedClickable(onLongClick = { menu = true }, onClick = { vm.showGroup(name) })
                .padding(horizontal = 4.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(name, color = Fg, fontSize = 15.sp, fontWeight = FontWeight.Light, modifier = Modifier.weight(1f))
            if (count > 0) Text("$count", color = Dim, fontSize = 11.sp)
        }
        if (name in vm.store.customGroups) DuneMenu(menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(text = { Text("Delete group (apps go back to automatic)") },
                onClick = { menu = false; vm.store.removeGroup(name) })
        }
    }
}

@Composable
fun GroupScreen(vm: LauncherVM) {
    val name = vm.openGroup ?: return
    val list = vm.appsIn(name)
    val gestures = rememberOverscrollGestures(up = {}, down = { vm.goHome() })
    Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 16.dp)) {
        Text(
            "←  $name", color = Fg, fontSize = 22.sp,
            modifier = Modifier.combinedClickable { vm.goHome() }.padding(start = 8.dp, top = 20.dp, bottom = 16.dp)
        )
        if (name.equals("Web", true)) {
            val ctx = LocalContext.current
            var q by rememberSaveable { mutableStateOf("") }
            BasicTextField(
                value = q, onValueChange = { q = it },
                textStyle = TextStyle(color = Fg, fontSize = 20.sp), cursorBrush = SolidColor(Sand), singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { if (q.isNotBlank()) { Actions.webSearch(ctx, q.trim()); q = "" } }),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)
                    .border(1.dp, Faint, RoundedCornerShape(22.dp)).padding(horizontal = 18.dp, vertical = 12.dp),
                decorationBox = { inner -> Box { if (q.isEmpty()) Text("Search the web", color = Faint, fontSize = 20.sp); inner() } },
            )
            Spacer(Modifier.height(12.dp))
        }
        val web = vm.webLinksFor(name)
        if (list.isEmpty() && web.isEmpty()) Text("No apps here yet", color = Dim, modifier = Modifier.padding(8.dp))
        val isLinks = name.equals("Links", true)
        if (isLinks) Text(
            "To add a page: open it in Chrome › ⋮ › Add to home screen. Long-press a link to remove it.",
            color = Dim, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
        LazyVerticalGrid(GridCells.Fixed(5), Modifier.weight(1f).nestedScroll(gestures)) {
            if (isLinks) gridItems(vm.linkPinned, key = { "l" + it.pkg + it.id }) { p -> GridLink(vm, p) }
            gridItems(list, key = { it.key }) { a -> GridApp(vm, a) }
            gridItems(web, key = { "w" + it.url }) { w -> GridWeb(vm, w) }
        }
    }
}

@Composable
private fun GridApp(vm: LauncherVM, a: AppEntry) {
    val ctx = LocalContext.current
    val s = vm.store
    var menu by remember { mutableStateOf(false) }
    val fav = a.key in s.favourites
    Box {
        Column(
            Modifier.fillMaxWidth().combinedClickable(onLongClick = { menu = true }, onClick = { vm.launch(a) })
                .padding(vertical = 10.dp, horizontal = 2.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            AppIcon(vm, a, 40.dp)
            Text(
                a.label, color = Fg, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center, modifier = Modifier.padding(top = 5.dp)
            )
        }
        DuneMenu(menu, onDismissRequest = { menu = false }) {
            if (menu) vm.appShortcuts(a).forEach { sc ->
                DropdownMenuItem(text = { Text("› " + (sc.shortLabel ?: "")) }, onClick = { menu = false; vm.launchShortcutInfo(sc) })
            }
            DropdownMenuItem(text = { Text("Move or copy to group…") }, onClick = { menu = false; vm.moving = a })
            vm.openGroup?.let { g -> if (vm.isCopyIn(a, g)) DropdownMenuItem(text = { Text("Remove from this group") },
                onClick = { menu = false; vm.store.toggleCopy(a.key, g) }) }
            DropdownMenuItem(
                text = { Text(if (fav) "Remove from favourites" else "Add to favourites") },
                onClick = { menu = false; s.toggleFavourite(a.key) })
            DropdownMenuItem(text = { Text("Hide") }, onClick = { menu = false; s.setHidden(a.key, true) })
            DropdownMenuItem(text = { Text("App info") }, onClick = { menu = false; vm.appInfo(a) })
            DropdownMenuItem(text = { Text("Uninstall") }, onClick = {
                menu = false; ctx.tryStart(Intent(Intent.ACTION_DELETE, Uri.parse("package:${a.pkg}")))
            })
        }
    }
}

@Composable
private fun MoveDialog(vm: LauncherVM, a: AppEntry) {
    var newName by remember { mutableStateOf("") }
    val current = vm.groupOf(a)
    val done = { vm.moving = null }
    AlertDialog(
        onDismissRequest = done,
        title = { Text(a.label) },
        text = {
            Column(Modifier.scrollWithBar()) {
                Text("Tap a group to move it there; tap “copy” to show it in that group too.",
                    color = Dim, fontSize = 13.sp, modifier = Modifier.padding(bottom = 6.dp))
                val copies = vm.store.groupCopies[a.key].orEmpty()
                vm.groupNames.forEach { g ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (g == current) "●  $g" else "○  $g",
                            color = if (g == current) Sand else Fg, fontSize = 17.sp,
                            modifier = Modifier.weight(1f)
                                .combinedClickable { vm.store.setGroup(a.key, g); done() }
                                .padding(vertical = 9.dp)
                        )
                        if (g != current) {
                            val on = g in copies
                            Text(if (on) "✓ copy" else "+ copy", color = if (on) Sand else Dim, fontSize = 14.sp,
                                modifier = Modifier.combinedClickable { vm.store.toggleCopy(a.key, g) }.padding(9.dp))
                        }
                    }
                }
                OutlinedTextField(
                    value = newName, onValueChange = { newName = it }, singleLine = true,
                    label = { Text("or a new group") },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = {
                        if (newName.isNotBlank()) { vm.store.addGroup(newName); vm.store.setGroup(a.key, newName.trim()); done() }
                    }),
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (newName.isNotBlank()) { vm.store.addGroup(newName); vm.store.setGroup(a.key, newName.trim()) }
                done()
            }) { Text(if (newName.isNotBlank()) "Create" else "Done") }
        },
    )
}

@Composable
fun LinkIcon(vm: LauncherVM, p: Pinned, size: Dp) {
    val bmp = vm.shortcutIcon(p)
    if (bmp != null) Image(bmp, contentDescription = null, modifier = Modifier.size(size).clip(CircleShape))
    else Box(Modifier.size(size).clip(CircleShape).background(Faint), contentAlignment = Alignment.Center) {
        Text(p.label.take(1).uppercase(), color = Fg, fontSize = (size.value * 0.45f).sp)
    }
}

@Composable
private fun GridLink(vm: LauncherVM, p: Pinned) {
    var menu by remember { mutableStateOf(false) }
    Box {
        Column(
            Modifier.fillMaxWidth().combinedClickable(onLongClick = { menu = true }, onClick = { vm.launchPinned(p) })
                .padding(vertical = 10.dp, horizontal = 2.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            LinkIcon(vm, p, 40.dp)
            Text(
                p.label, color = Fg, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center, modifier = Modifier.padding(top = 5.dp)
            )
        }
        DuneMenu(menu, onDismissRequest = { menu = false }) {
            val key = vm.pinKey(p)
            DropdownMenuItem(text = { Text(if (key in vm.store.favourites) "Remove from favourites" else "Add to favourites") },
                onClick = { menu = false; vm.store.toggleFavourite(key) })
            DropdownMenuItem(text = { Text("Remove link") }, onClick = { menu = false; vm.store.removePinned(p) })
        }
    }
}

@Composable
private fun CarPicker(vm: LauncherVM) {
    val act = LocalContext.current as MainActivity
    val s = vm.store
    var tick by remember { mutableIntStateOf(0) }
    val devices = remember(tick) { Drive.pairedDevices(act) }
    if (!Drive.hasBtPermission(act) || devices.isEmpty()) {
        LinkRow("Let Dune see Bluetooth devices (for Drive mode)") {
            val after: () -> Unit = {
                tick++
                if (android.os.Build.VERSION.SDK_INT >= 33 &&
                    act.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
                    act.requestPerm(Manifest.permission.POST_NOTIFICATIONS) { }
            }
            if (android.os.Build.VERSION.SDK_INT >= 31) act.requestPerm(Manifest.permission.BLUETOOTH_CONNECT) { ok ->
                if (ok) after() else { act.toast("Allow Nearby devices so Dune can see your car"); Actions.appSettings(act) }
            } else after()
        }
        if (Drive.hasBtPermission(act) && devices.isEmpty()) Note("No paired Bluetooth devices – pair the car in Android settings first.")
        return
    }
    val cars = devices.filter { Drive.isCarName(it.first) }
    Note("Drive mode starts by itself only when a Bluetooth device with “car” in its name connects (e.g. “Car Audio”, “MyCar”). " +
        if (cars.isEmpty()) "None of your paired devices has “car” in its name – rename the head unit's Bluetooth name in its own settings, or start Drive mode by hand."
        else "Paired devices that count: " + cars.joinToString(", ") { it.first } + ".")
}

private fun money(v: Double) = "£" + String.format(java.util.Locale.UK, "%,.2f", v)
private fun amount(v: Double) = when {
    v >= 1000 -> String.format(java.util.Locale.UK, "%,.0f", v)
    v >= 1 -> String.format(java.util.Locale.UK, "%,.4f", v).trimEnd('0').trimEnd('.')
    else -> String.format(java.util.Locale.UK, "%.8f", v).trimEnd('0').trimEnd('.')
}

@Composable
internal fun CoinbaseBlock(vm: LauncherVM) {
    val ctx = LocalContext.current
    val s = vm.store
    val p = vm.portfolio
    val hidden = s.hideBalances.value
    Header("Coinbase", if (hidden) "show" else "hide") { s.hideBalances.set(!hidden) }
    Column(Modifier.fillMaxWidth().combinedClickable(
        onLongClick = { vm.refreshCoinbase(true) },
        onClick = { if (!ctx.launchPackage("com.coinbase.android")) ctx.tryStart(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.coinbase.com/home"))) },
    )) {
        if (p != null) {
            Text(if (hidden) "£ • • • • •" else money(p.totalGbp), color = Sand, fontSize = 30.sp, fontWeight = FontWeight.Light)
            if (!hidden) p.holdings.filter { (it.valueGbp ?: 0.0) >= 0.01 || it.valueGbp == null }.take(6).forEach { h ->
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                    Text(h.currency, color = Fg, fontSize = 16.sp, modifier = Modifier.width(64.dp))
                    Text(amount(h.amount), color = Dim, fontSize = 15.sp, modifier = Modifier.weight(1f))
                    Text(h.valueGbp?.let { money(it) } ?: "–", color = Fg, fontSize = 15.sp)
                }
            }
            val mins = ((System.currentTimeMillis() - p.at) / 60_000).toInt()
            Text(if (mins < 1) "updated just now · long-press to refresh" else "updated $mins min ago · long-press to refresh",
                color = Faint, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
        }
        vm.coinbaseMsg?.let { Text(it, color = Dim, fontSize = 14.sp) }
    }
}

@Composable
private fun CoinbaseSettings(vm: LauncherVM) {
    val act = LocalContext.current as MainActivity
    if (vm.coinbaseKey != null) {
        Note("Connected with key …" + vm.coinbaseKey!!.name.takeLast(8) + ". Balances refresh every 10 minutes.")
        LinkRow("Refresh now") { vm.refreshCoinbase(true) }
        LinkRow("Remove the Coinbase key") { vm.saveCoinbaseKey(null); act.toast("Coinbase key removed") }
        return
    }
    var name by rememberSaveable { mutableStateOf("") }
    var secret by rememberSaveable { mutableStateOf("") }
    Note("Create a key at portal.cdp.coinbase.com › API keys › Secret API keys: tick View only (no Trade, no Transfer), " +
        "choose ECDSA as the signature algorithm, then download the key file. Dune keeps it encrypted on this phone.")
    LinkRow("Load the downloaded key file") { act.pickCoinbaseKeyFile() }
    Note("…or paste the key name and private key:")
    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Key name (organizations/…/apiKeys/…)") },
        singleLine = true, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp))
    OutlinedTextField(value = secret, onValueChange = { secret = it }, label = { Text("Private key (-----BEGIN EC PRIVATE KEY-----…)") },
        minLines = 3, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp))
    LinkRow("Save and connect") {
        val k = Coinbase.parseKey(name, secret)
        if (k == null) act.toast("Paste both the key name and the private key")
        else { vm.saveCoinbaseKey(k); name = ""; secret = "" }
    }
}

/** A web app's own icon, or a sand-coloured initial while it loads / if it has none. */
@Composable
fun WebIcon(vm: LauncherVM, w: WebApp, size: Dp) {
    val bmp = vm.webIcon(w)
    if (bmp != null) Image(bmp, contentDescription = null, modifier = Modifier.size(size).clip(RoundedCornerShape(size * 0.22f)))
    else Box(Modifier.size(size).clip(RoundedCornerShape(size * 0.22f)).background(Color(0xFF2A2620)), contentAlignment = Alignment.Center) {
        Text(w.label.take(1).uppercase(), color = Sand, fontSize = (size.value * 0.45f).sp)
    }
}

@Composable
private fun GridWeb(vm: LauncherVM, w: WebApp) {
    val key = "web:" + w.url
    val fav = key in vm.store.favourites
    var menu by remember { mutableStateOf(false) }
    Box {
    DuneMenu(menu, onDismissRequest = { menu = false }) {
        DropdownMenuItem(text = { Text(if (fav) "Remove from favourites" else "Add to favourites") },
            onClick = { menu = false; vm.store.toggleFavourite(key) })
    }
    Column(
        Modifier.fillMaxWidth().combinedClickable(onLongClick = { menu = true }) { vm.openWeb(w) }.padding(vertical = 10.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        WebIcon(vm, w, 40.dp)
        Text(
            w.label, color = Fg, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center, lineHeight = 14.sp, modifier = Modifier.padding(top = 6.dp)
        )
    }
    }
}



/** A side page of the home screen: a heading and a scrolling list, over the sky. */
@Composable
internal fun SidePage(title: String, gestures: NestedScrollConnection, content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    ScrollColumn(Modifier.fillMaxSize().nestedScroll(gestures).padding(horizontal = 24.dp)) {
        item { Text(title, color = Fg, fontSize = 30.sp, fontWeight = FontWeight.Light, modifier = Modifier.padding(top = 36.dp, bottom = 12.dp)) }
        content()
        item { Spacer(Modifier.height(32.dp)) }
    }
}

const val HOME_PAGE = 2

/** Rozmowa on its own, filling the screen like an app: no browser bar, conversation kept. Back returns home. */
@Composable
private fun RozmowaFull() {
    val act = LocalContext.current as MainActivity
    DuneWeb(act.rozmowa, active = true, modifier = Modifier.fillMaxSize().background(Bg).systemBarsPadding().imePadding())
}

/** Rozmowa, Martin's Polish conversation app, running inside Dune with the mic and voice working. */
@Composable
internal fun RozmowaPage(vm: LauncherVM, active: Boolean) {
    val act = LocalContext.current as MainActivity
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp, top = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Rozmowa", color = Fg, fontSize = 22.sp, fontWeight = FontWeight.Light)
            Spacer(Modifier.weight(1f))
            Text("reload", color = Dim, fontSize = 13.sp,
                modifier = Modifier.combinedClickable { act.rozmowa.web?.view?.reload() }.padding(10.dp))
            Text("full screen", color = Dim, fontSize = 13.sp,
                modifier = Modifier.combinedClickable { vm.screen = Screen.ROZMOWA }.padding(10.dp))
        }
        DuneWeb(act.rozmowa, active, Modifier.fillMaxSize().padding(horizontal = 6.dp))
    }
}

/** Counts the rows a LazyColumn is given, so Settings can jump to a section by its row number. */
private class Counting(private val d: androidx.compose.foundation.lazy.LazyListScope, private val heads: MutableMap<String, Int>) :
    androidx.compose.foundation.lazy.LazyListScope by d {
    private var n = 0
    override fun item(key: Any?, contentType: Any?, content: @Composable androidx.compose.foundation.lazy.LazyItemScope.() -> Unit) { n++; d.item(key, contentType, content) }
    override fun items(count: Int, key: ((Int) -> Any)?, contentType: (Int) -> Any?, itemContent: @Composable androidx.compose.foundation.lazy.LazyItemScope.(Int) -> Unit) { n += count; d.items(count, key, contentType, itemContent) }
    /** A section heading that the jump row and search can scroll to. */
    fun section(title: String) { heads[title] = n; item(key = "sec:$title") { Header(title) } }
}

/** Back this phone up to Drive through the L14, set junk aside, and carry keys between phones – see [PhoneCare]. */
@Composable
private fun PhoneCareSettings(vm: LauncherVM, act: MainActivity) {
    val scope = rememberCoroutineScope()
    var msg by remember { mutableStateOf<String?>(null) }
    var pw by remember { mutableStateOf("") }
    val last = PhoneCare.lastBackup(vm.l14Status, android.os.Build.MODEL)
    Note("Backs this phone up to Google Drive (99 Backups/phones) through the L14: photos, videos, downloads, documents, recordings, " +
        "WhatsApp media, Termux's home, and a fresh Dune backup for tracks, map layers and settings. Then it moves old installers, duplicate " +
        "and stale downloads into the _to_delete folder on the phone. Nothing is deleted: look through that folder and delete it yourself. " +
        "Needs Tailscale on and Termux set up for the L14. The first backup is quicker by USB: on the L14, run phone-care.")
    PhoneCare.storageLine()?.let { Note("This phone: $it") }
    Note(when {
        last != null -> (if (last.isProblem) "⚠ " else "✓ ") + last.detail
        vm.l14Status != null -> "The L14 hasn't backed this phone up yet."
        else -> "Last backup: shown here once the L14's status arrives (Settings › L14 › status token)."
    })
    Note("Keys: each run also brings the newest password vault from Drive to Documents/Vault, and the newest saved-keys file another phone has sent " +
        "to Download/Dune. To send this phone's saved keys (AI, tado, TP-Link, Tuya, GitHub, L14, Coinbase), type your backup password before backing up; " +
        "they go as a file sealed with that password. The password is not kept.")
    androidx.compose.material3.OutlinedTextField(pw, { pw = it }, label = { Text("Backup password (only to send or take saved keys)") }, singleLine = true,
        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
    fun go(tidy: Boolean) {
        msg = "Saving Dune's own backup…"
        val password = pw
        scope.launch {
            val notes = ArrayList<String>()
            runCatching { Backup.export(act, null, auto = true) }
                .onSuccess { (_, s) -> notes += "Dune backup saved ($s)." }
                .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; notes += "Dune's own backup didn't save (${it.message})." }
            if (password.isNotBlank()) runCatching { Backup.exportKeys(act, password) }
                .onSuccess { (_, s) -> notes += "Saved keys sealed for the other phones ($s)." }
                .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; notes += "The saved keys weren't sent (${it.message})." }
            msg = notes.joinToString(" ") + " Termux is doing the rest – its last lines say how it went."
            PhoneCare.run(act, tidy)
        }
    }
    LinkRow("Back up and tidy this phone") { go(true) }
    LinkRow("Back up only (no tidy)") { go(false) }
    LinkRow("Take saved keys from a file…") {
        if (pw.isBlank()) { msg = "Type the backup password the keys were sealed with, then tap this again."; return@LinkRow }
        val password = pw
        act.pickFiles(multiple = false) { uris ->
            val u = uris.firstOrNull() ?: return@pickFiles
            msg = "Taking the keys…"
            scope.launch {
                runCatching { Backup.takeKeys(act, u, password) }
                    .onSuccess { s ->
                        act.toast("$s – restarting Dune")
                        kotlinx.coroutines.delay(1200)
                        act.startActivity(Intent.makeRestartActivityTask(android.content.ComponentName(act, MainActivity::class.java)))
                        Runtime.getRuntime().exit(0)
                    }
                    .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; msg = it.message }
            }
        }
    }
    msg?.let { Note(it) }
}

/** Save everything to a file in Downloads/Dune, or put it back from one (e.g. after a reinstall or a new phone). */
@Composable
private fun BackupSettings(act: MainActivity) {
    val scope = rememberCoroutineScope()
    var pw by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf<String?>(null) }
    var restoring by remember { mutableStateOf<android.net.Uri?>(null) }
    var needsPw by remember { mutableStateOf(false) }
    Note("A backup holds your settings, hubs, tasks, notes, groups, scenes, shops, map layers, survey and tracks. " +
        "With a password it also holds your saved keys (AI, tado, TP-Link, Tuya, GitHub, L14, Coinbase), encrypted with it. Keep the file somewhere safe, e.g. Google Drive.")
    if (restoring == null) {
        androidx.compose.material3.OutlinedTextField(pw, { pw = it }, label = { Text("Password for the saved keys (optional)") }, singleLine = true,
            visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
        LinkRow("Save a backup to Downloads/Dune") {
            msg = "Saving…"
            scope.launch {
                runCatching { Backup.export(act, pw.ifBlank { null }) }
                    .onSuccess { (u, s) -> msg = "Saved: $s"; Gis.share(act, u, "application/zip", "Keep the Dune backup") }
                    .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; msg = "Couldn't save: ${it.message}" }
            }
        }
        LinkRow("Restore from a backup…") {
            act.pickFiles(multiple = false) { uris ->
                val u = uris.firstOrNull() ?: return@pickFiles
                scope.launch { needsPw = runCatching { Backup.hasKeys(act, u) }.getOrDefault(false); restoring = u; msg = null }
            }
        }
    } else {
        Note("Restoring replaces Dune's current settings with the backup's, then Dune restarts." +
            if (needsPw) " This backup has saved keys – enter its password to restore them too (or leave it blank to skip them)." else "")
        if (needsPw) androidx.compose.material3.OutlinedTextField(pw, { pw = it }, label = { Text("Backup password") }, singleLine = true,
            visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
        Row {
            Chip("restore now") {
                val u = restoring ?: return@Chip
                msg = "Restoring…"
                scope.launch {
                    runCatching { Backup.restore(act, u, pw.ifBlank { null }) }
                        .onSuccess { s ->
                            act.toast(s + " – restarting Dune")
                            kotlinx.coroutines.delay(1200)
                            act.startActivity(Intent.makeRestartActivityTask(android.content.ComponentName(act, MainActivity::class.java)))
                            Runtime.getRuntime().exit(0)
                        }
                        .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; msg = it.message }
                }
            }
            Chip("cancel") { restoring = null; msg = null }
        }
    }
    msg?.let { Note(it) }
}

/** "Morning briefing ready" under the clock, from the time set in Settings until it's heard that day. Tap to hear it. */
@Composable
internal fun BriefingLine(vm: LauncherVM) {
    val act = LocalContext.current as MainActivity
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    val showing = vm.screen == Screen.HOME && vm.currentHub == "home"
    // Looked at each minute while Home is on screen, and again when an answer changes ("brief me" counts as heard).
    val ready by produceState(false, vm.resumeTick, showing, vm.assistantReply) {
        if (!showing) return@produceState
        lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
            while (true) {
                value = Briefing.waiting(act)
                delay(60_000 - System.currentTimeMillis() % 60_000)
            }
        }
    }
    if (ready) Text("Morning briefing ready  →", color = Sand, fontSize = 15.sp,
        modifier = Modifier.combinedClickable { vm.assistantReply = Briefing.run(act, vm, speak = true) }.padding(vertical = 8.dp))
}

/** "Next: Dentist · 14:30 · in 2 h" under the clock, from your calendar (once Dune may read it). */
@Composable
internal fun NextUpLine(vm: LauncherVM) {
    val ctx = LocalContext.current
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    val showing = vm.screen == Screen.HOME && vm.currentHub == "home"
    // (time checked, next event): refreshed each minute, only while Home is on screen and Dune is in front.
    val state by produceState<Pair<Long, Triple<Long, String, Boolean>?>>(0L to null, vm.resumeTick, showing) {
        if (!showing) return@produceState
        lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
            while (true) {
                value = System.currentTimeMillis() to kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Brain.nextEvent(ctx) }
                delay(60_000 - System.currentTimeMillis() % 60_000)
            }
        }
    }
    val now = state.first.takeIf { it > 0 } ?: return
    val n = state.second ?: return
    val zone = java.time.ZoneId.systemDefault()
    val today = java.time.LocalDate.now(zone)
    // All-day events are stored as midnight UTC.
    val date = java.time.Instant.ofEpochMilli(n.first).atZone(if (n.third) java.time.ZoneOffset.UTC else zone).toLocalDate()
    val dayWord = when (date) { today -> "today"; today.plusDays(1) -> "tomorrow"
        else -> date.format(java.time.format.DateTimeFormatter.ofPattern("EEE d MMM", java.util.Locale.UK)) }
    val mins = ((n.first - now) / 60_000).toInt()
    val time = java.text.SimpleDateFormat(if (vm.store.clock24.value) "HH:mm" else "h:mm a", java.util.Locale.UK).format(java.util.Date(n.first))
    val whenS = when {
        n.third -> dayWord
        mins <= 0 -> "on now"
        mins < 60 -> "$time · in $mins min"
        date == today -> "$time · in ${mins / 60} h" + (if (mins % 60 >= 15) " ${mins % 60} min" else "")
        else -> "$dayWord $time"
    }
    Text("Next: ${n.second} · $whenS", color = if (mins in 0..30 && !n.third) Sand else Dim, fontSize = 15.sp, maxLines = 1,
        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
        modifier = Modifier.fillMaxWidth().combinedClickable { Actions.openCalendar(ctx) }.padding(top = 4.dp, bottom = 2.dp))
}

/** Dune's answer as text to copy or share: the answer, then the web pages it used. */
fun answerText(vm: LauncherVM): String = (vm.assistantReply ?: "") +
    if (vm.assistantSources.isEmpty()) "" else "\n\nSources:\n" + vm.assistantSources.joinToString("\n") { (t, u) -> if (t.isBlank()) u else "$t – $u" }

fun copyAnswer(act: MainActivity, vm: LauncherVM) {
    val t = answerText(vm).ifBlank { return }
    act.getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(android.content.ClipData.newPlainText("Dune", t))
    if (android.os.Build.VERSION.SDK_INT < 33) act.toast("Copied")   // Android 13+ shows its own "copied" note
}

/**
 * The three things a connection to the L14 needs, each with its state and a button for it: Tailscale on, the L14 answering,
 * Termux able to take commands from Dune. Then what Connect is doing, and why a browser page might open.
 */
@Composable
internal fun L14Steps(vm: LauncherVM) {
    val act = LocalContext.current as MainActivity
    val s = vm.store
    val tick = vm.resumeTick
    val hasTs = remember(tick) { act.isInstalled(L14Connect.TAILSCALE_APP) }
    val vpn = remember(tick, vm.vpnOn, vm.l14Online) { L14Connect.vpnOn(act) }
    val tx = remember(tick) { L14Connect.termuxState(act) }
    LaunchedEffect(tick) { vm.checkL14(force = false) }
    val ok = Color(0xFF7FB77E); val bad = Color(0xFFE0806A)
    var open by remember { mutableStateOf(false) }
    val tsGood = hasTs && vpn
    val txGood = tx == "ready"
    // The L14 not answering while Tailscale is off is expected, not a second problem to show.
    val l14Bad = vm.l14Online == false && tsGood
    Row(Modifier.fillMaxWidth().combinedClickable { open = !open }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        @Composable fun dot(good: Boolean?, label: String) {
            Text(when (good) { true -> "●"; false -> "○"; null -> "·" }, color = when (good) { true -> ok; false -> bad; null -> Dim }, fontSize = 13.sp)
            Text(" $label    ", color = if (good == false) Fg else Dim, fontSize = 13.sp)
        }
        dot(tsGood, "Tailscale"); dot(if (tsGood) vm.l14Online else null, "L14"); dot(txGood, "Termux")
        Spacer(Modifier.weight(1f))
        Text(if (open) "hide" else "details", color = Dim, fontSize = 12.sp)
    }
    @Composable fun step(good: Boolean?, what: String, why: String, chips: @Composable () -> Unit) {
        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(when (good) { true -> "●"; false -> "○"; null -> "·" }, color = when (good) { true -> ok; false -> bad; null -> Dim }, fontSize = 15.sp, modifier = Modifier.width(22.dp))
            Column(Modifier.weight(1f)) { Text(what, color = Fg, fontSize = 15.sp); Text(why, color = Dim, fontSize = 12.sp) }
        }
        FlowRow(Modifier.padding(start = 22.dp)) { chips() }
    }
    if (open || !tsGood) step(if (hasTs) vpn else false, "Tailscale " + when { !hasTs -> "app not installed"; vpn -> "on"; else -> "off" },
        if (hasTs) "the private network between the phone and the L14" else "install it from Play Store and log in once") {
        if (!hasTs) Chip("Get Tailscale") { act.tryStart(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("market://details?id=" + L14Connect.TAILSCALE_APP))) }
        else {
            if (!vpn) Chip("Turn on") { L14Connect.tailscaleOn(act); act.lifecycleScope.launch { repeat(16) { kotlinx.coroutines.delay(500); if (L14Connect.vpnOn(act)) { vm.vpnOn = true; vm.checkL14(); return@launch } }; act.toast("Tailscale didn't come on – open it and switch it on") } }
            Chip("Open Tailscale") { act.launchPackage(L14Connect.TAILSCALE_APP) }
        }
    }
    val port = s.l14Port.value.trim().ifEmpty { "22" }
    if (open || l14Bad) step(vm.l14Online, "L14 " + when (vm.l14Online) { true -> "answering"; false -> "not answering"; null -> "not checked yet" },
        "${s.l14Host.value.trim()} port $port" + if (vm.l14Online == false && !vpn && hasTs) " – turn Tailscale on first" else "") {
        Chip("Check") { vm.checkL14() }
        if (s.l14Mac.value.isNotBlank()) Chip("Wake") { vm.wakeL14() }
    }
    if (open || !txGood) step(tx == "ready", "Termux " + when (tx) { "missing" -> "not installed"; "play" -> "(Google Play version)"; "ask" -> "needs Dune's permission"; else -> "ready" },
        when (tx) {
            "missing" -> "install it from F-Droid (the Play Store version can't take commands from Dune)"
            "play" -> "Dune copies each command for you to paste – the F-Droid version runs them itself"
            "ask" -> "allow “Run commands in Termux environment”, then tap set up Termux once"
            else -> "Connect opens a session that logs in with ssh (or mosh) into tmux on the L14"
        }) {
        when (tx) {
            "missing" -> Chip("Termux on F-Droid") { act.tryStart(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://f-droid.org/packages/com.termux/"))) }
            "ask" -> Chip("Allow") { act.requestPerm(TERMUX_PERMISSION) { } }
            else -> {}
        }
        if (tx != "missing") {
            Chip("set up Termux") { L14Connect.setup(act, s) }
            Chip("Copy ssh command") { L14Connect.copy(act, "ssh", Actions.sshCommand(s)) }
        }
    }
    vm.l14Step?.let { Text(it, color = Sand, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp, bottom = 2.dp)) }
    if (open) {
        // The rarely used ways in, and the help that mattered while setting up.
        var keep by remember { mutableStateOf(false) }
        val hasTermius = remember(tick) { act.isInstalled(TERMIUS) }
        FlowRow(Modifier.padding(start = 22.dp)) {
            val sc = vm.l14Shortcut
            Chip("SSH") { if (sc != null) vm.launchPinned(sc) else Actions.termux(act, Actions.sshCommand(s)) }
            if (hasTermius) Chip("Termius") { act.launchPackage(TERMIUS) }
            Chip("keep Termux alive") { keep = true }
        }
        if (keep) KeepTermuxAliveDialog(vm) { keep = false }
        Text("If a browser page opens while connecting, it's Tailscale asking you to approve the login (Tailscale SSH in “check” mode): approve it, then switch back to Termux.",
            color = Dim, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp, bottom = 6.dp))
    }
}
