package uk.newbroman.dune

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.media.AudioAttributes
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.Locale

/** One shared text-to-speech engine. Speech ducks music rather than stopping it. */
object Speaker {
    private var tts: TextToSpeech? = null
    private var ready = false
    private var warnedPolish = false
    private val pending = ArrayList<Pair<String, Locale>>()
    /** True while Dune is reading something out (the Stop button shows). */
    var talking by mutableStateOf(false)
        private set

    fun speak(ctx: Context, text: String, locale: Locale = Locale.UK, flush: Boolean = true) {
        val app = ctx.applicationContext
        if (tts == null) {
            pending += text to locale
            tts = TextToSpeech(app) { status ->
                ready = status == TextToSpeech.SUCCESS
                if (!ready) {
                    tts?.shutdown(); tts = null; pending.clear()
                    app.toast("Text-to-speech isn't available")
                    return@TextToSpeech
                }
                applyChannel(app)
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(id: String?) { talking = true; duck(app, true) }
                    override fun onDone(id: String?) { if (tts?.isSpeaking != true) { talking = false; duck(app, false) } }
                    @Deprecated("old API") override fun onError(id: String?) { talking = false; duck(app, false) }
                    override fun onStop(id: String?, interrupted: Boolean) { talking = false; duck(app, false) }
                })
                val q = pending.toList(); pending.clear()
                q.forEachIndexed { i, (s, l) -> say(app, s, l, i == 0) }
            }
            return
        }
        if (!ready) { if (pending.size < 20) pending += text to locale; return }
        say(app, text, locale, flush)
    }

    private fun say(ctx: Context, text: String, locale: Locale, flush: Boolean) {
        val t = tts ?: return
        val r = t.setLanguage(locale)
        if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
            if (locale.language == "pl") {
                // Reading Polish with an English voice is worse than useless. With no Polish voice on the phone, an
                // online Polish voice says it instead (it used to go silent after one warning, 12 Dec 2026), and the
                // first time, the screen to install the phone's own Polish voice opens.
                if (!warnedPolish) {
                    warnedPolish = true
                    ctx.toast("No Polish voice on this phone – using an online one. To install it: Settings › Text-to-speech › Install voice data")
                    ctx.tryStart(Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
                online(ctx, text, "pl", flush)
                return
            }
            t.language = Locale.UK
        }
        // (queued behind an online Polish phrase still playing: said when it ends, not over it)
        if (!flush && player != null) { after += text to locale; return }
        if (flush) after.clear()
        t.speak(text, if (flush) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, "dune" + System.nanoTime())
    }

    fun stop() { tts?.stop(); pending.clear(); talking = false; player?.let { runCatching { it.stop(); it.release() } }; player = null }

    // ---- an online voice, for a language the phone has no voice for (Google Translate's speech, as its own site uses)

    private var player: android.media.MediaPlayer? = null
    private val queue = ArrayDeque<String>()
    private val after = ArrayList<Pair<String, Locale>>()

    /** Say [text] in [lang] with the online voice; [flush] drops anything still queued. Long text goes in pieces. */
    fun online(ctx: Context, text: String, lang: String, flush: Boolean = true) {
        val app = ctx.applicationContext
        val parts = pieces(text)
        if (flush) { queue.clear(); player?.let { runCatching { it.stop(); it.release() } }; player = null }
        parts.forEach { queue += "https://translate.google.com/translate_tts?ie=UTF-8&client=tw-ob&tl=$lang&q=" + Uri.encode(it) }
        if (player == null) next(app)
    }

    /** Pieces of at most ~180 characters, split at sentence or word ends (the service's limit is about 200). */
    fun pieces(text: String): List<String> {
        val out = ArrayList<String>(); var cur = StringBuilder()
        for (w in text.trim().split(Regex("(?<=[.!?,;:])\\s+|\\s+"))) {
            if (cur.length + w.length + 1 > 180 && cur.isNotEmpty()) { out += cur.toString(); cur = StringBuilder() }
            if (cur.isNotEmpty()) cur.append(' '); cur.append(w)
        }
        if (cur.isNotBlank()) out += cur.toString()
        return out
    }

    private fun next(app: Context) {
        val url = queue.removeFirstOrNull() ?: run {
            player = null; talking = false; duck(app, false)
            val q = after.toList(); after.clear(); q.forEach { (t, l) -> say(app, t, l, false) }
            return
        }
        val mp = android.media.MediaPlayer()
        player = mp
        runCatching {
            mp.setAudioAttributes(attrs(onMedia))
            mp.setDataSource(app, Uri.parse(url), mapOf("User-Agent" to "Mozilla/5.0 (Linux; Android) Dune"))
            mp.setOnPreparedListener { talking = true; duck(app, true); it.start() }
            mp.setOnCompletionListener { it.release(); if (player === it) next(app) }
            mp.setOnErrorListener { m, _, _ ->
                m.release(); if (player === m) { player = null; queue.clear(); talking = false; duck(app, false) }
                app.toast("Couldn't play the online Polish voice (no internet?) – install the phone's Polish voice to hear it offline")
                true
            }
            mp.prepareAsync()
        }.onFailure { mp.release(); player = null; app.toast("Couldn't play the online Polish voice") }
    }

    /**
     * Which volume Dune's voice follows. Media (the default) is the volume you turn up; the sat-nav
     * guidance channel has a separate volume of its own that some phones (the Doogee) keep very low.
     */
    private var onMedia = true
    private fun attrs(media: Boolean) = AudioAttributes.Builder()
        .setUsage(if (media) AudioAttributes.USAGE_MEDIA else AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()

    fun applyChannel(ctx: Context) {
        onMedia = ctx.getSharedPreferences("dune", Context.MODE_PRIVATE).getBoolean("speakOnMedia", true)
        tts?.setAudioAttributes(attrs(onMedia))
    }

    // On the media channel music no longer ducks by itself, so ask for it: duck while speaking, then give it back.
    private var focus: android.media.AudioFocusRequest? = null
    private fun duck(ctx: Context, on: Boolean) {
        if (!onMedia) return
        val am = ctx.getSystemService(android.media.AudioManager::class.java) ?: return
        if (on && focus == null) {
            focus = android.media.AudioFocusRequest.Builder(android.media.AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(attrs(true)).build().also { am.requestAudioFocus(it) }
        } else if (!on) focus?.let { am.abandonAudioFocusRequest(it); focus = null }
    }
}
