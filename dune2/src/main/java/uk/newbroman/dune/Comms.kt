@file:OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)

package uk.newbroman.dune

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One person (or group chat) and what they've sent in the last week, across all apps. */
data class Convo(
    val who: String,
    val entries: List<InboxLog.Entry>,   // oldest first
    val live: List<NotifItem>,            // still in the notification shade: can be replied to
    val last: Long,
    val pkg: String,
    val kind: String,
    /** The email accounts these arrived at, where the mail app said. */
    val accounts: List<String> = emptyList(),
) {
    val replyable get() = live.firstOrNull { it.reply != null }
    val preview get() = live.firstOrNull()?.text ?: entries.lastOrNull()?.text.orEmpty()
}

object Convos {
    /** Group messages and emails by who sent them, newest conversation first. Pure, so it can be tested. */
    fun build(log: List<InboxLog.Entry>, live: List<NotifItem>): List<Convo> {
        fun key(s: String) = s.trim().lowercase()
        val people = (log.map { key(it.title) } + live.filter { it.kind != "other" }.map { key(it.title) }).filter { it.isNotEmpty() }.distinct()
        return people.map { k ->
            val e = log.filter { key(it.title) == k }.sortedBy { it.time }
            val l = live.filter { it.kind != "other" && key(it.title) == k }.sortedByDescending { it.time }
            val newest = maxOf(e.lastOrNull()?.time ?: 0L, l.firstOrNull()?.time ?: 0L)
            val pkg = l.firstOrNull()?.pkg ?: e.last().pkg
            val kind = l.firstOrNull()?.kind ?: e.last().kind
            Convo((l.firstOrNull()?.title ?: e.last().title).trim(), e, l, newest, pkg, kind,
                (l.map { it.account } + e.map { it.account }).filter { it.isNotEmpty() }.distinct())
        }.sortedByDescending { it.last }
    }

    /** [c] cut down to what arrived at [account]; null if nothing did. */
    fun only(c: Convo, account: String): Convo? {
        val e = c.entries.filter { it.account == account }
        val l = c.live.filter { it.account == account }
        if (e.isEmpty() && l.isEmpty()) return null
        return c.copy(entries = e, live = l, last = maxOf(e.lastOrNull()?.time ?: 0L, l.firstOrNull()?.time ?: 0L),
            pkg = l.firstOrNull()?.pkg ?: e.last().pkg, accounts = listOf(account))
    }
}

/** Which email account a message came to. Dune only knows what the mail app's notification says. */
object Accounts {
    private val ADDRESS = Regex("""[^\s@<>]+@[^\s@<>]+\.[^\s@<>]+""")

    /** The account from a notification's sub-text: Gmail puts the receiving address there when the phone has more than one account. */
    fun of(subText: String?): String = subText?.trim()?.lowercase()?.takeIf { ADDRESS.matches(it) }.orEmpty()

    /** A short name for the filter row and the tag: the part before the @, or the whole address if two accounts share it. */
    fun short(account: String, all: List<String>): String {
        val name = account.substringBefore('@')
        return if (all.count { it.substringBefore('@') == name } > 1) account else name
    }
}

object CommsHub : Hub {
    override val id = "comms"; override val title = "Comms"; override val glyph = "✉"
    private val APPS = listOf("com.whatsapp", "com.google.android.apps.messaging", "com.google.android.gm", "org.thoughtcrime.securesms",
        "org.telegram.messenger", "com.facebook.orca", "com.microsoft.office.outlook", "com.google.android.dialer", "com.samsung.android.messaging")
    private val WORDS = listOf("mail", "messag", "chat", "whatsapp", "signal", "telegram", "phone", "contacts")

    @Composable override fun summary(vm: LauncherVM): String {
        val items by NotifService.items.collectAsState()
        val people = items.filter { it.kind != "other" }
        if (people.isEmpty()) return "No new messages"
        val names = people.map { it.title.ifBlank { vm.labelFor(it.pkg) } }.distinct()
        return "${people.size} new · " + names.take(3).joinToString(", ") + if (names.size > 3) " +${names.size - 3}" else ""
    }

    @Composable override fun Page(vm: LauncherVM, active: Boolean, gestures: NestedScrollConnection) {
        val act = LocalContext.current as MainActivity
        val items by NotifService.items.collectAsState()
        // The week's log is read off the main thread, and again whenever new notifications arrive.
        val convos by produceState<List<Convo>?>(null, items) {
            value = withContext(Dispatchers.IO) { Convos.build(InboxLog.all(act), items) }
        }
        var filter by rememberSaveable { mutableStateOf("all") }
        var account by rememberSaveable { mutableStateOf("all") }
        var open by remember { mutableStateOf<String?>(null) }
        var showOther by remember { mutableStateOf(false) }
        val other = items.filter { it.kind == "other" }
        // Email accounts seen in the last week; the account row only appears once there are two.
        val accounts = convos.orEmpty().flatMap { it.accounts }.distinct().sorted()
        val picked = if (account in accounts && accounts.size > 1) account else "all"
        val shown = convos.orEmpty().filter { filter == "all" || it.kind == filter }
            .mapNotNull { if (picked == "all") it else Convos.only(it, picked) }

        HubPage("Comms", gestures) {
            item {
                AppsRow(vm, id, APPS, WORDS)
                FlowRow(Modifier.padding(top = 4.dp)) {
                    listOf("all" to "Everyone", "message" to "Messages", "email" to "Email").forEach { (k, l) ->
                        Text(l, color = if (filter == k) Sand else Dim, fontSize = 14.sp,
                            modifier = Modifier.combinedClickable { filter = k }.padding(end = 16.dp, bottom = 6.dp))
                    }
                }
                if (accounts.size > 1) FlowRow {
                    (listOf("all" to "All accounts") + accounts.map { it to Accounts.short(it, accounts) }).forEach { (k, l) ->
                        Text(l, color = if (picked == k) Sand else Dim, fontSize = 14.sp,
                            modifier = Modifier.combinedClickable { account = k }.padding(end = 16.dp, bottom = 6.dp))
                    }
                }
                if (Brain.ready(act)) Chip(if (vm.aiBusy) "…" else "✦ Catch me up") {
                    vm.askAi("Catch me up: summarise my messages and emails from the last day – who wants what, and anything I need to reply to or do. Group by person.",
                        onAnswer = { vm.inboxAnswer = it })
                }
                vm.inboxAnswer?.let {
                    Text(it, color = Fg, fontSize = 15.sp, modifier = Modifier.fillMaxWidth()
                        .combinedClickable { vm.inboxAnswer = null }.padding(vertical = 8.dp))
                }
                CallBlock(vm, convos.orEmpty().map { it.who })
                if (NotifService.instance == null) LinkRow("Allow notification access so messages appear here") { Actions.notificationAccess(act) }
                else if (convos != null && shown.isEmpty()) Note("No messages in the last week yet. They'll gather here as they arrive.")
            }
            shown.forEach { c ->
                item(key = "c:" + c.who.lowercase()) {
                    ConvoRow(vm, c, open == c.who, accounts) { open = if (open == c.who) null else c.who }
                }
            }
            if (other.isNotEmpty()) item {
                Text((if (showOther) "▾ " else "▸ ") + "Other notifications · ${other.size}", color = Dim, fontSize = 14.sp,
                    modifier = Modifier.fillMaxWidth().combinedClickable { showOther = !showOther }.padding(top = 18.dp, bottom = 6.dp))
            }
            if (showOther) other.forEach { n -> item(key = "o:" + n.key) { InboxRow(vm, n, false) {} } }
        }
    }
}

@Composable
private fun ConvoRow(vm: LauncherVM, c: Convo, open: Boolean, accounts: List<String>, toggle: () -> Unit) {
    val act = LocalContext.current as MainActivity
    val isNew = c.live.isNotEmpty()
    // which account an email came to, once the phone has more than one
    val tag = if (accounts.size > 1 && c.accounts.isNotEmpty()) " · " + c.accounts.joinToString("+") { Accounts.short(it, accounts) } else ""
    Column(Modifier.fillMaxWidth().padding(vertical = 7.dp)) {
        Row(Modifier.fillMaxWidth().combinedClickable(onClick = toggle), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(38.dp).background(if (isNew) Sand else Faint, CircleShape), contentAlignment = Alignment.Center) {
                Text(c.who.take(1).uppercase(), color = if (isNew) Bg else Fg, fontSize = 17.sp)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(c.who, color = Fg, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    Text("  ${vm.labelFor(c.pkg)}$tag · ${ago(c.last)}", color = if (isNew) Sand else Faint, fontSize = 12.sp, maxLines = 1)
                }
                Text(c.preview, color = Dim, fontSize = 14.sp, maxLines = if (open) 1 else 2, overflow = TextOverflow.Ellipsis)
            }
        }
        if (open) Column(Modifier.padding(start = 50.dp, top = 6.dp)) {
            val person by produceState<Person?>(null, c.who) { value = withContext(Dispatchers.IO) { Find.people(act, c.who, 1).firstOrNull() } }
            // Tapping a message (or "open") opens the conversation in its app
            val openIt = {
                c.live.firstOrNull()?.let { n -> Actions.openNotification(act, n) }
                    ?: run { if (!Actions.openChat(act, c.pkg, c.who)) launchPkg(vm, c.pkg) }
            }
            c.entries.takeLast(8).forEach { e ->
                Text(ago(e.time) + "  " + e.text, color = Fg, fontSize = 14.sp,
                    modifier = Modifier.fillMaxWidth().combinedClickable { openIt() }.padding(vertical = 3.dp))
            }
            if (c.entries.isEmpty()) c.live.firstOrNull()?.let { n ->
                Text(n.text, color = Fg, fontSize = 14.sp, modifier = Modifier.fillMaxWidth().combinedClickable { openIt() }.padding(vertical = 3.dp))
            }
            FlowRow(Modifier.padding(top = 6.dp)) {
                Chip("open in ${vm.labelFor(c.pkg)}") { openIt() }
                person?.let { p ->
                    Chip("call") { Find.call(act, p) }
                    Chip("text") { Find.text(act, p) }
                    Chip("WhatsApp") { Find.whatsapp(act, p) }
                }
                if (c.live.isNotEmpty()) Chip("✕ clear") { c.live.forEach { n -> NotifService.instance?.cancelNotification(n.key) } }
            }
            // Reply: through the notification while it's there; after that, as a new WhatsApp or text to them
            val via = when {
                c.pkg.startsWith("com.whatsapp") -> "whatsapp"
                c.kind == "message" && (c.pkg.contains("messaging") || c.pkg.contains("mms") || c.pkg.contains("sms")) -> "sms"
                else -> null
            }
            val n = c.replyable
            if (n != null || (person != null && via != null)) ReplyBox(c.who, n, person?.let { p -> via?.let { Outgoing(p, "", it) } })
        }
    }
}

@Composable
private fun ReplyBox(who: String, n: NotifItem?, fallback: Outgoing?) {
    val act = LocalContext.current as MainActivity
    var text by remember(who) { mutableStateOf("") }
    val send = {
        val t = text.trim()
        if (t.isNotBlank()) {
            if (n != null && NotifService.sendReply(act, n, t)) { act.toast("Sent"); text = "" }
            else if (fallback != null) {
                Messaging.send(act, fallback.copy(text = t), android.content.Intent(act, MainActivity::class.java)) { ok, say -> act.toast(say); if (ok) text = "" }
            } else act.toast("Couldn't send – open the app instead")
        }
    }
    Row(Modifier.fillMaxWidth().padding(top = 6.dp).border(1.dp, Faint, RoundedCornerShape(20.dp)).padding(start = 14.dp),
        verticalAlignment = Alignment.CenterVertically) {
        BasicTextField(text, { text = it }, textStyle = TextStyle(color = Fg, fontSize = 16.sp), cursorBrush = SolidColor(Sand),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { send() }),
            modifier = Modifier.weight(1f).padding(vertical = 10.dp),
            decorationBox = { inner -> Box { if (text.isEmpty()) Text("Reply to $who", color = Faint, fontSize = 16.sp); inner() } })
        Text("🎤", fontSize = 18.sp, modifier = Modifier.combinedClickable { act.listen("Reply to $who") { it?.let { t -> text = t } } }
            .padding(horizontal = 8.dp, vertical = 8.dp))
        Text("send", color = Sand, fontSize = 15.sp, modifier = Modifier.combinedClickable { send() }.padding(horizontal = 12.dp, vertical = 8.dp))
    }
}

/** Phone someone: by mobile, or a WhatsApp voice / video call. Type a name, or pick a starred contact. */
@Composable
private fun CallBlock(vm: LauncherVM, recent: List<String>) {
    val act = LocalContext.current as MainActivity
    var q by remember { mutableStateOf("") }
    var allowed by remember { mutableStateOf(Find.canReadContacts(act)) }
    var pick by remember { mutableStateOf<Person?>(null) }
    val found by produceState<List<Person>>(emptyList(), q, allowed) {
        value = withContext(Dispatchers.IO) { if (q.length >= 2) Find.people(act, q, 6) else emptyList() }
    }
    val starred by produceState<List<Person>>(emptyList(), allowed, vm.resumeTick) {
        value = withContext(Dispatchers.IO) {
            // starred contacts, then the people you've been messaging lately who are in your contacts
            val st = Find.starred(act, 10)
            val rec = recent.take(8).mapNotNull { n -> Find.people(act, n, 1).firstOrNull()?.takeIf { it.name.equals(n, true) } }
            (st + rec).distinctBy { it.name }.take(12)
        }
    }
    Text("CALL", color = Dim, fontSize = 12.sp, letterSpacing = 2.sp, modifier = Modifier.padding(top = 14.dp, bottom = 6.dp))
    if (!allowed) {
        LinkRow("Allow contacts so you can call people from here") {
            act.requestPerm(android.Manifest.permission.READ_CONTACTS) { allowed = it }
        }
        return
    }
    Row(Modifier.fillMaxWidth().border(1.dp, Faint, RoundedCornerShape(24.dp)).padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.foundation.text.BasicTextField(q, { q = it; pick = null }, singleLine = true,
            textStyle = androidx.compose.ui.text.TextStyle(color = Fg, fontSize = 17.sp), cursorBrush = androidx.compose.ui.graphics.SolidColor(Sand),
            modifier = Modifier.weight(1f).padding(vertical = 12.dp),
            decorationBox = { inner -> Box { if (q.isEmpty()) Text("Call someone…", color = Faint, fontSize = 17.sp); inner() } })
        Text("🎤", fontSize = 20.sp, modifier = Modifier.combinedClickable { act.listen("Who do you want to call?") { it?.let { t -> q = t } } }.padding(10.dp))
    }
    val list = if (q.length >= 2) found else starred
    if (q.length >= 2 && found.isEmpty()) Note("No contact called “$q”.")
    if (q.length < 2 && list.isEmpty()) Note("Star people in your Contacts app and they'll be here, ready to call.")
    if (q.length < 2 && list.isNotEmpty()) FlowRow(Modifier.padding(top = 6.dp)) {
        list.forEach { p -> Chip((if (pick == p) "▾ " else "") + p.name.substringBefore(' ').take(14)) { pick = if (pick == p) null else p } }
    }
    val show = if (q.length >= 2) found else listOfNotNull(pick)
    show.forEach { p ->
        Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
            Text(p.name + "   " + p.number, color = Fg, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            FlowRow {
                Chip("📞 call") { Find.callNow(act, p) }
                Chip("WhatsApp call") { Find.whatsappCall(act, p, video = false) }
                Chip("WhatsApp video") { Find.whatsappCall(act, p, video = true) }
                Chip("text") { Find.text(act, p) }
                Chip("chat") { Find.whatsapp(act, p) }
            }
        }
    }
}
