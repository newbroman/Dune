package uk.newbroman.dune

import android.content.Intent
import android.os.SystemClock
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import kotlinx.coroutines.delay

/**
 * Keeps one web app's page (Rozmowa, Tongues, the well logger) for the life of the activity, and replaces
 * it when it's no good. Android draws web pages in a helper process; it can fail to start it (seen on the
 * Blackview while the phone was still booting) or end it to save memory, and the page is then blank for ever.
 * A new page loses nothing saved: progress and readings are in web storage, not in the page.
 */
class WebSlot(private val act: MainActivity, private val home: String, val name: String) {
    var web: SpeechWebView? = null; private set
    /** The page isn't running, and one replacement hasn't helped: [DuneWeb] says so and offers a retry. */
    var stuck by mutableStateOf(false); private set
    /** Goes up each time the page is replaced. */
    var gen by mutableIntStateOf(0); private set
    private var lastAuto = 0L

    fun get(): SpeechWebView = web ?: SpeechWebView(act, home, ::ended).also { web = it }

    fun replace() { close(); stuck = false; gen++ }
    fun close() { web?.destroy(); web = null }
    /** The page answered after all. */
    fun running() { stuck = false }

    /** No answer from the page: replace it once by itself, then leave it to Martin. */
    fun silent() {
        val now = SystemClock.elapsedRealtime()
        if (WebWatch.mayReplace(now, lastAuto)) { lastAuto = now; replace() } else stuck = true
    }

    /** Android ended the page's process: that page can't be used again. */
    private fun ended(which: SpeechWebView) { if (which === web) { close(); silent() } }
}

object WebWatch {
    /** Seconds on screen without an answer before a page counts as not started. */
    const val WAIT_S = 15
    private const val AGAIN_MS = 10 * 60_000L
    /** Replace a page unasked at most once in ten minutes, so a page that keeps failing can't loop. */
    fun mayReplace(now: Long, last: Long) = last == 0L || now - last >= AGAIN_MS
}

/**
 * Shows a [WebSlot]'s page. The one page moves between a hub and full screen, and the hub stays composed
 * underneath, so whichever is [active] takes it (it used to stay with the closed full screen: a blank hub).
 */
@Composable
fun DuneWeb(slot: WebSlot, active: Boolean, modifier: Modifier = Modifier) {
    val act = LocalContext.current as MainActivity
    val frame = remember { FrameLayout(act) }
    Box(modifier) {
        AndroidView(factory = { frame }, modifier = Modifier.fillMaxSize())
        LaunchedEffect(active, slot.gen) {
            if (!active) { slot.web?.hidden(frame); return@LaunchedEffect }
            if (slot.stuck && slot.web == null) return@LaunchedEffect
            val w = slot.get()
            var waited = 0
            while (slot.web === w) {
                if (w.view.parent !== frame) frame.addView(w.detached())
                w.shown(frame)
                if (act.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                    if (w.answered) slot.running()
                    else {
                        if (waited % 5 == 0) w.ping()
                        if (++waited == WebWatch.WAIT_S) slot.silent()
                    }
                }
                delay(1000)
            }
        }
        DisposableEffect(slot) { onDispose { slot.web?.hidden(frame) } }
        if (slot.stuck) Column(Modifier.align(Alignment.Center).background(Bg).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("${slot.name} didn't start", color = Fg, fontSize = 16.sp)
            Text("Android hasn't started the part that shows web pages. Nothing saved is lost.", color = Dim, fontSize = 13.sp, modifier = Modifier.padding(vertical = 6.dp))
            Row { MapAction("try again") { slot.replace() }; MapAction("restart Dune") { act.restartDune() } }
        }
    }
}

/** Ends Dune's process and opens it afresh: the last resort when Android won't start its web pages. */
fun MainActivity.restartDune() {
    startActivity(Intent.makeRestartActivityTask(componentName))
    Runtime.getRuntime().exit(0)
}
