@file:OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)

package uk.newbroman.dune

import android.Manifest
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// ---------------------------------------------------------------- Inbox

internal fun ago(t: Long): String {
    val m = (System.currentTimeMillis() - t) / 60_000
    return when { m < 1 -> "now"; m < 60 -> "${m}m"; m < 24 * 60 -> "${m / 60}h"; else -> "${m / 1440}d" }
}
@Composable
internal fun InboxRow(vm: LauncherVM, n: NotifItem, open: Boolean, toggleReply: () -> Unit) {
    val act = LocalContext.current as MainActivity
    var text by remember(n.key) { mutableStateOf("") }
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(vm.labelFor(n.pkg), color = if (n.kind == "other") Dim else Sand, fontSize = 12.sp)
            Text("  ·  " + ago(n.time), color = Faint, fontSize = 12.sp)
            Spacer(Modifier.weight(1f))
            if (n.reply != null) Text(if (open) "cancel" else "reply", color = Dim, fontSize = 13.sp,
                modifier = Modifier.combinedClickable(onClick = toggleReply).padding(horizontal = 8.dp, vertical = 2.dp))
            Text("✕", color = Dim, fontSize = 14.sp,
                modifier = Modifier.combinedClickable { NotifService.instance?.cancelNotification(n.key) }.padding(horizontal = 8.dp, vertical = 2.dp))
        }
        Column(Modifier.fillMaxWidth().combinedClickable { Actions.openNotification(act, n) }) {
            if (n.title.isNotBlank()) Text(n.title, color = Fg, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (n.text.isNotBlank()) Text(n.text, color = Dim, fontSize = 14.sp, maxLines = if (open) 8 else 3, overflow = TextOverflow.Ellipsis)
        }
        if (open) Row(Modifier.fillMaxWidth().padding(top = 6.dp).border(1.dp, Faint, RoundedCornerShape(20.dp))
            .padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            val send = {
                if (text.isNotBlank()) {
                    if (NotifService.sendReply(act, n, text.trim())) { act.toast("Sent"); text = ""; toggleReply() } else act.toast("Couldn't send – open the app instead")
                }
            }
            BasicTextField(text, { text = it }, textStyle = TextStyle(color = Fg, fontSize = 16.sp), cursorBrush = SolidColor(Sand),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { send() }),
                modifier = Modifier.weight(1f).padding(vertical = 10.dp),
                decorationBox = { inner -> Box { if (text.isEmpty()) Text("Reply to ${n.title}", color = Faint, fontSize = 16.sp); inner() } })
            Text("🎤", fontSize = 18.sp, modifier = Modifier.combinedClickable {
                act.listen("Reply to ${n.title}") { it?.let { t -> text = t } }
            }.padding(horizontal = 8.dp, vertical = 8.dp))
            Text("send", color = Sand, fontSize = 15.sp, modifier = Modifier.combinedClickable { send() }.padding(horizontal = 12.dp, vertical = 8.dp))
        }
    }
}

// ---------------------------------------------------------------- Command bar results

/** People and messages matching the query – looked up off the main thread (see [rememberLookups]). */
data class Lookups(val people: List<Person> = emptyList(), val messages: List<InboxLog.Entry> = emptyList())

@Composable
fun rememberLookups(query: String): Lookups {
    val ctx = LocalContext.current
    val q = query.trim()
    val r by androidx.compose.runtime.produceState(Lookups(), q) {
        if (q.length < 2) { value = Lookups(); return@produceState }
        kotlinx.coroutines.delay(180)   // wait for a pause in typing
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            Lookups(Find.people(ctx, q), InboxLog.all(ctx).asReversed().filter { Find.matches(it.title + " " + it.text, q) }.take(5))
        }
    }
    return r
}

/** Extra results under the app matches: a command to run, people, tasks, messages, web apps, the AI. */
fun LazyListScope.commandResults(vm: LauncherVM, act: MainActivity, query: String, found: Lookups, aiReady: Boolean, clear: () -> Unit) {
    val q = query.trim()
    if (q.length < 2) return
    val cmd = Assistant.interpret(q)
    Find.describe(cmd)?.let { d ->
        item(key = "cmd") { Result("▸ $d", Sand) { act.handleAsk(q); clear(); vm.goHome() } }
    }
    val people = found.people
    if (people.isNotEmpty()) {
        item(key = "ppl-h") { Section("People") }
        people.forEachIndexed { i, p ->
            item(key = "p$i") {
                Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                    Text(p.name, color = Fg, fontSize = 18.sp)
                    Row {
                        listOf<Pair<String, () -> Unit>>("call" to { Find.call(act, p) }, "text" to { Find.text(act, p) }, "WhatsApp" to { Find.whatsapp(act, p) })
                            .forEach { (l, f) -> Text(l, color = Dim, fontSize = 14.sp, modifier = Modifier.combinedClickable(onClick = f).padding(end = 20.dp, top = 4.dp, bottom = 4.dp)) }
                    }
                }
            }
        }
    }
    val tasks = vm.store.tasks.filter { Find.matches(it.text, q) }.take(4)
    if (tasks.isNotEmpty()) {
        item(key = "t-h") { Section("Tasks") }
        tasks.forEach { t -> item(key = "t${t.id}") { Result((if (t.done) "✓ " else "○ ") + t.text, Fg) { vm.store.toggleTask(t.id) } } }
    }
    val web = vm.webApps.filter { Find.matches(it.title, q) }.take(4)
    if (web.isNotEmpty()) {
        item(key = "w-h") { Section("Your web apps") }
        web.forEachIndexed { i, w -> item(key = "w$i") { Result(w.label, Fg) { vm.openWeb(w); clear() } } }
    }
    val msgs = found.messages
    if (msgs.isNotEmpty()) {
        item(key = "m-h") { Section("Messages") }
        msgs.forEachIndexed { i, m ->
            item(key = "m$i") {
                Column(Modifier.fillMaxWidth().combinedClickable { act.packageManager.getLaunchIntentForPackage(m.pkg)?.let { act.tryStart(it) } }.padding(vertical = 6.dp)) {
                    Text("${m.app} · ${m.title} · ${ago(m.time)}", color = Dim, fontSize = 12.sp)
                    Text(m.text, color = Fg, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
    if (aiReady) item(key = "ai") {
        Result("✦ Ask Dune AI: “$q”", Sand) { vm.askAi(q); clear(); vm.goHome() }
    }
}

@Composable private fun Section(t: String) = Text(t.uppercase(), color = Dim, fontSize = 11.sp, letterSpacing = 2.sp,
    modifier = Modifier.padding(top = 14.dp, bottom = 2.dp))

@Composable private fun Result(t: String, color: androidx.compose.ui.graphics.Color, onClick: () -> Unit) = Text(
    t, color = color, fontSize = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
    modifier = Modifier.fillMaxWidth().combinedClickable(onClick = onClick).padding(vertical = 10.dp))

// ---------------------------------------------------------------- Workspaces

@Composable
fun WorkspacesBlock(vm: LauncherVM) {
    val act = LocalContext.current as MainActivity
    val list = Workspaces.parse(vm.store.workspaces.value)
    if (list.isEmpty()) return
    Header("Workspaces", "edit") { vm.screen = Screen.SETTINGS }
    FlowRow { list.forEach { w -> Chip("⧉ " + w.name) { Workspaces.open(act, vm.apps, w) } } }
}

// ---------------------------------------------------------------- AI settings

@Composable
fun AiSettings(vm: LauncherVM) {
    val act = LocalContext.current as MainActivity
    var tick by remember { mutableIntStateOf(0) }
    val p = remember(tick) { Brain.provider(act) }
    var key by rememberSaveable { mutableStateOf("") }
    val hasKey = remember(tick) { Brain.readyFor(act, p.id) }
    var testing by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    // save, under whoever's key it actually is, then try it straight away
    fun saveAndTest(k: String) {
        val whose = Brain.providerForKey(k)
        if (whose != null && whose != p.id) {
            Brain.setProvider(act, whose)
            act.toast("That looks like your ${Brain.PROVIDERS.first { it.id == whose }.name} key – saved it there, not as the ${p.name} key")
        }
        Brain.setKey(act, k); key = ""; tick++
        val id = Brain.provider(act).id
        testing = "Trying the key…"
        scope.launch { testing = Brain.test(act, id)?.let { "✗ $it" } ?: "✓ The key works" }
    }
    var model by remember(tick) { mutableStateOf(Brain.model(act)) }
    Note("Ask Dune anything it can't do itself – “when is Tom coming?”, “what's on this week?”, “catch me up” – and an AI " +
        "answers using your messages, tasks and calendar. It uses your own key, stored encrypted on this phone. " +
        "Nothing is sent until you ask, and then only what's ticked below.")
    Row(verticalAlignment = Alignment.CenterVertically) {
        Brain.PROVIDERS.forEach { pr ->
            Text(pr.name, color = if (pr.id == p.id) Sand else Dim, fontSize = 16.sp,
                modifier = Modifier.combinedClickable { Brain.setProvider(act, pr.id); key = ""; testing = null; tick++ }.padding(end = 16.dp, top = 8.dp, bottom = 8.dp))
        }
    }
    if (hasKey) {
        Note("✓ ${p.name} key saved")
        LinkRow("Test the ${p.name} key") { testing = "Trying the key…"; scope.launch { testing = Brain.test(act, p.id)?.let { "✗ $it" } ?: "✓ The key works" } }
        LinkRow("Remove the ${p.name} key") { Brain.setKey(act, null); testing = null; tick++ }
    } else {
        OutlinedTextField(key, { key = it }, label = { Text("${p.name} key  (${p.keyHint})") }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp))
        Row {
            Text("Paste", color = Sand, fontSize = 16.sp, modifier = Modifier.combinedClickable {
                val clip = act.getSystemService(android.content.ClipboardManager::class.java)?.primaryClip
                val t = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(act)?.toString()?.trim()
                if (t.isNullOrBlank()) act.toast("Nothing copied yet – copy the key first") else key = t
            }.padding(end = 24.dp, top = 10.dp, bottom = 10.dp))
            Text("Save the key", color = if (key.isNotBlank()) Fg else Dim, fontSize = 16.sp, modifier = Modifier.combinedClickable {
                if (key.isNotBlank()) saveAndTest(key) else act.toast("Paste or type the key first")
            }.padding(vertical = 10.dp))
        }
        LinkRow("Get or copy a ${p.name} key (opens ${Brain.keyPage(p.id).substringAfter("//").substringBefore('/')})") {
            act.tryStart(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(Brain.keyPage(p.id))), "No browser to open it")
        }
        Note("Your Rozmowa / Polish app key works here too. A key is only shown in full once when it's made – if you can't copy it, make a new one on that page.")
    }
    testing?.let { Note(it) }
    val others = remember(tick) { Brain.PROVIDERS.filter { it.id != p.id && Brain.readyFor(act, it.id) }.map { it.name } }
    if (others.isNotEmpty()) Note("Also saved: ${others.joinToString()}. Dune asks ${p.name} first and, if that fails, the next one.")
    OutlinedTextField(model, { model = it; Brain.setModel(act, it) }, label = { Text("Model (blank = ${p.defaultModel})") },
        singleLine = true, modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp))
    if (p.id == "openrouter") Note("Free OpenRouter models (ending :free) may keep what you send. Use a paid model for your messages.")
    run {
        var web by remember { mutableStateOf(Brain.webOn(act)) }
        Row(Modifier.fillMaxWidth().combinedClickable { web = !web; Brain.setWeb(act, web) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Let it search the web", color = Fg, fontSize = 16.sp, modifier = Modifier.weight(1f))
            Switch(checked = web, onCheckedChange = null)
        }
        Note("Uses the AI service's own web search (OpenAI, OpenRouter, Claude, or Google Search for Gemini) when a question needs current facts – e.g. “when is high tide at Llanddwyn”. Each search costs a little extra on your AI account; answers show the pages used.")
    }
    ShareToggle("Let it read my messages and emails", "aiMessages", Brain.shareMessages(act))
    ShareToggle("Let it read my tasks", "aiTasks", Brain.shareTasks(act))
    ShareToggle("Let it read my calendar", "aiCalendar", Brain.shareCalendar(act))
    ShareToggle("Tell it where I am (GPS / network fix)", "aiLocation", Brain.shareLocation(act))
    val cal = remember(tick) { Brain.calendar(act) != null }
    if (!cal) LinkRow("Allow calendar access") { act.requestPerm(Manifest.permission.READ_CALENDAR) { tick++ } }
    val contacts = remember(tick) { Find.canReadContacts(act) }
    if (!contacts) LinkRow("Allow contacts (to find people from the app list)") { act.requestPerm(Manifest.permission.READ_CONTACTS) { tick++ } }
    LinkRow("Forget the saved message history (${InboxLog.all(act).size})") { InboxLog.clear(act); tick++ }

    // ---- what Dune has been asked to remember
    Text("What Dune remembers", color = Dim, fontSize = 13.sp, modifier = Modifier.padding(top = 14.dp, bottom = 2.dp))
    val facts = remember(tick) { Memory.load(act).asReversed() }
    if (facts.isEmpty()) Note("Nothing yet. Say “remember that my boiler is a Worcester Greenstar” and Dune AI will know it from then on.")
    else {
        Note("Given to Dune AI with every question. Tap ✕ to forget one.")
        facts.forEach { f ->
            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(f.text, color = Fg, fontSize = 15.sp, modifier = Modifier.weight(1f))
                Text("✕", color = Dim, fontSize = 16.sp, modifier = Modifier.combinedClickable { Memory.remove(act, f.id); tick++ }.padding(8.dp))
            }
        }
        LinkRow("Forget all ${facts.size}") { Memory.clear(act); tick++ }
    }

    // ---- the morning briefing
    Text("Morning briefing", color = Dim, fontSize = 13.sp, modifier = Modifier.padding(top = 14.dp, bottom = 2.dp))
    val bt = remember(tick) { Briefing.time(act) }
    Note("Weather, today's calendar, reminders, tasks and messages since last night. Say “good morning” or “brief me” any time" +
        if (bt == null) "; or have it ready each morning:" else "; ready each morning at $bt (a notification, and a line on Home until you've heard it – tap either).")
    FlowRow(Modifier.padding(bottom = 4.dp)) {
        listOf("06:30", "07:00", "07:30", "08:00", "08:30", "09:00").forEach { t -> Chip(if (t == bt) "✓ $t" else t) { Briefing.setTime(act, t); tick++ } }
        Chip(if (bt == null) "✓ Off" else "Off") { Briefing.setTime(act, null); tick++ }
    }

    // ---- leave-now warnings
    Text("Leave-now warnings", color = Dim, fontSize = 13.sp, modifier = Modifier.padding(top = 14.dp, bottom = 2.dp))
    val lon = remember(tick) { LeaveNow.on(act) }
    Row(Modifier.fillMaxWidth().combinedClickable { LeaveNow.setOn(act, !lon); tick++ }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Tell me when to set off", color = Fg, fontSize = 16.sp, modifier = Modifier.weight(1f))
        Switch(checked = lon, onCheckedChange = null)
    }
    Note("For calendar events with a place in them: Dune works out the journey from where you are and puts up a notification with Directions when it's time to go. Ask “when do I need to leave?” any time.")
    if (lon) {
        val spare = remember(tick) { LeaveNow.spare(act) }; val mode = remember(tick) { LeaveNow.mode(act) }
        FlowRow {
            listOf("car" to "Driving", "foot" to "Walking", "bike" to "Cycling").forEach { (m, l) -> Chip(if (m == mode) "✓ $l" else l) { LeaveNow.setMode(act, m); tick++ } }
        }
        FlowRow(Modifier.padding(bottom = 4.dp)) {
            listOf(5, 10, 15, 20, 30).forEach { m -> Chip(if (m == spare) "✓ $m min spare" else "$m min spare") { LeaveNow.setSpare(act, m); tick++ } }
        }
        if (!cal) LinkRow("Allow calendar access") { act.requestPerm(Manifest.permission.READ_CALENDAR) { tick++; LeaveNow.plan(act) } }
        val bg = remember(tick) { LeaveNow.backgroundAllowed(act) }
        if (!bg) {
            Note("Location is only allowed while Dune is open, so a check made in the background uses where Dune last saw you (up to 3 hours old).")
            LinkRow("Allow location all the time (Permissions › Location)") {
                act.tryStart(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:" + act.packageName)))
            }
        }
    }
}

@Composable
private fun ShareToggle(label: String, pref: String, initial: Boolean) {
    val ctx = LocalContext.current
    var on by remember { mutableStateOf(initial) }
    Row(Modifier.fillMaxWidth().combinedClickable { on = !on; Brain.setShare(ctx, pref, on) }.padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Fg, fontSize = 16.sp, modifier = Modifier.weight(1f))
        Switch(checked = on, onCheckedChange = null)
    }
}

