package de.chatty.app

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.Ringtone
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.util.Log
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Sprachausgabe mit Warteschlange. Sätze werden vorgelesen, sobald sie von der KI ankommen.
 * Unterstützt die kostenlose Android-Sprachausgabe und optional eine Cloud-Stimme.
 */
class Speaker(private val ctx: Context) {

    private val main = Handler(Looper.getMainLooper())
    private val am = ctx.getSystemService(AudioManager::class.java)
    private var tts: TextToSpeech? = null
    @Volatile var ready = false
        private set

    /** Wird aufgerufen (Hauptthread), wenn alles gesprochen wurde. */
    var onIdle: (() -> Unit)? = null
    /** Wird aufgerufen (Hauptthread), wenn ein Satz zu sprechen beginnt. */
    var onSentenceStart: ((String) -> Unit)? = null

    private var session = 0
    private var counter = 0
    private var pending = 0
    private var streamOpen = false
    private val texts = java.util.concurrent.ConcurrentHashMap<String, String>()
    val missingLanguages = mutableSetOf<String>()

    private val cloudExec = Executors.newSingleThreadExecutor()
    private val playQueue = ArrayDeque<Pair<File?, Pair<String, String>>>()
    private var player: MediaPlayer? = null
    private var playing = false

    private val focusReq: AudioFocusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        .setAudioAttributes(attrs())
        .setOnAudioFocusChangeListener { }
        .build()

    private var tone: ToneGenerator? = try {
        ToneGenerator(AudioManager.STREAM_MUSIC, 70)
    } catch (_: Exception) {
        null
    }
    private var ringtone: Ringtone? = null

    init {
        initTts()
    }

    private fun attrs() = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANT)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    fun initTts() {
        tts?.shutdown()
        ready = false
        tts = TextToSpeech(ctx) { status ->
            ready = status == TextToSpeech.SUCCESS
            if (ready) {
                tts?.setAudioAttributes(attrs())
                applyVoiceSettings()
                checkLanguages()
            }
        }
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {
                val t = id?.let { texts[it] } ?: return
                main.post { onSentenceStart?.invoke(t) }
            }
            override fun onDone(id: String?) {
                main.post { utteranceFinished(id) }
            }
            @Deprecated("Deprecated in Java")
            override fun onError(id: String?) {
                main.post { utteranceFinished(id) }
            }
            override fun onError(id: String?, errorCode: Int) {
                main.post { utteranceFinished(id) }
            }
            override fun onStop(id: String?, interrupted: Boolean) {
                main.post { utteranceFinished(id) }
            }
        })
    }

    /** Prüft, ob Stimmen für die Hauptsprachen installiert sind. */
    fun checkLanguages() {
        val t = tts ?: return
        for (l in listOf("de", "en", "ar", "tr")) {
            val r = try { t.isLanguageAvailable(localeFor(l)) } catch (_: Exception) { TextToSpeech.LANG_NOT_SUPPORTED }
            if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) missingLanguages.add(l)
            else missingLanguages.remove(l)
        }
    }

    fun applyVoiceSettings() {
        tts?.setSpeechRate(Prefs.ttsRate)
        tts?.setPitch(Prefs.ttsPitch)
    }

    val isSpeaking: Boolean get() = pending > 0 || streamOpen

    // ------------------------------------------------------------------
    // Öffentliche Steuerung (nur im Hauptthread aufrufen)
    // ------------------------------------------------------------------

    fun begin() {
        stopInternal()
        session++
        streamOpen = true
        pending = 0
        am.requestAudioFocus(focusReq)
    }

    fun enqueue(text: String, lang: String) {
        if (text.isBlank()) return
        pending++
        if (Prefs.ttsEngine == "cloud" && cloudProfile() != null) enqueueCloud(text, lang)
        else speakAndroid(text, lang)
    }

    fun end() {
        streamOpen = false
        checkIdle()
    }

    fun say(text: String, lang: String) {
        begin()
        enqueue(text, lang)
        end()
    }

    fun stop() {
        stopInternal()
        session++
        pending = 0
        streamOpen = false
        am.abandonAudioFocusRequest(focusReq)
    }

    private fun stopInternal() {
        try {
            tts?.stop()
        } catch (_: Exception) {
        }
        playQueue.clear()
        try {
            player?.stop()
        } catch (_: Exception) {
        }
        player?.release()
        player = null
        playing = false
        texts.clear()
    }

    private fun utteranceFinished(id: String?) {
        if (id == null || !id.startsWith("s$session-")) return
        texts.remove(id)
        if (id.endsWith("-fb")) {
            // Rückfall-Satz aus der Cloud-Warteschlange
            playing = false
            pending--
            playNextCloud()
        } else {
            pending--
        }
        checkIdle()
    }

    private fun checkIdle() {
        if (!streamOpen && pending <= 0) {
            pending = 0
            am.abandonAudioFocusRequest(focusReq)
            onIdle?.invoke()
        }
    }

    // ------------------------------------------------------------------
    // Android-Sprachausgabe
    // ------------------------------------------------------------------

    fun localeFor(lang: String): Locale = when (lang) {
        "de" -> Locale.GERMANY
        "en" -> Locale.US
        "tr" -> Locale("tr", "TR")
        "ar" -> Locale("ar")
        "fr" -> Locale.FRANCE
        "es" -> Locale("es", "ES")
        "it" -> Locale.ITALY
        else -> Locale(lang)
    }

    private var currentLang = ""

    private fun selectLanguage(lang: String) {
        val t = tts ?: return
        if (lang == currentLang) return
        val loc = localeFor(lang)
        val r = t.setLanguage(loc)
        if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
            missingLanguages.add(lang)
            t.setLanguage(Locale.GERMANY)
        } else {
            missingLanguages.remove(lang)
            val wanted = Prefs.voiceFor(lang)
            val v = if (wanted.isNotBlank()) voicesFor(lang).firstOrNull { it.name == wanted } else null
            (v ?: bestVoice(loc))?.let { t.voice = it }
        }
        currentLang = lang
    }

    /** Alle Stimmen dieses Geräts für eine Sprache (installierte zuerst). */
    fun voicesFor(lang: String): List<Voice> = try {
        val loc = localeFor(lang)
        (tts?.voices ?: emptySet())
            .filter { it.locale.language == loc.language }
            .sortedWith(
                compareBy<Voice> { it.features.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) }
                    .thenBy { it.isNetworkConnectionRequired }
                    .thenBy { it.locale.toString() }
                    .thenBy { it.name }
            )
    } catch (_: Exception) {
        emptyList()
    }

    /** Lesbarer Name einer Stimme, z. B. „Deutsch (Deutschland) · Stimme deb · offline“. */
    fun describe(v: Voice): String {
        val region = v.locale.getDisplayCountry(Locale.GERMANY).ifBlank { v.locale.country }
        val code = v.name.substringAfter("-x-", v.name).substringBefore("-")
        val gender = when {
            v.name.contains("female", true) -> " · weiblich"
            v.name.contains("male", true) -> " · männlich"
            else -> ""
        }
        val mode = when {
            v.features.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) -> "nicht installiert"
            v.isNetworkConnectionRequired -> "online"
            else -> "offline"
        }
        return "$region · Stimme $code$gender · $mode"
    }

    /** Spielt eine Hörprobe mit einer bestimmten Stimme ab. */
    fun preview(voiceName: String, lang: String, text: String) {
        begin()
        val t = tts ?: return
        t.setLanguage(localeFor(lang))
        voicesFor(lang).firstOrNull { it.name == voiceName }?.let { t.voice = it }
        currentLang = "" // nächste Ausgabe setzt die gespeicherte Stimme wieder
        val id = "s$session-${counter++}"
        texts[id] = text
        pending++
        t.speak(text, TextToSpeech.QUEUE_ADD, null, id)
        end()
    }

    /** Nach Änderung der Stimmenauswahl aufrufen. */
    fun resetVoice() {
        currentLang = ""
    }

    private fun bestVoice(loc: Locale): Voice? = try {
        tts?.voices
            ?.filter { it.locale.language == loc.language && !it.features.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) }
            ?.sortedWith(
                compareByDescending<Voice> { it.locale.country == loc.country }
                    .thenByDescending { it.quality }
                    .thenBy { it.latency }
            )
            ?.firstOrNull()
    } catch (_: Exception) {
        null
    }

    private fun speakAndroid(text: String, lang: String, suffix: String = "") {
        val t = tts
        if (t == null || !ready) {
            // TTS noch nicht bereit: kurz warten
            val s = session
            main.postDelayed({ if (s == session) speakAndroid(text, lang, suffix) }, 300)
            return
        }
        selectLanguage(lang)
        val id = "s$session-${counter++}$suffix"
        texts[id] = text
        val res = t.speak(text, TextToSpeech.QUEUE_ADD, null, id)
        if (res != TextToSpeech.SUCCESS) main.post { utteranceFinished(id) }
    }

    /** Liste der Sprachen, die die Sprachausgabe dieses Geräts kann. */
    fun availableLanguages(): Set<String> = try {
        tts?.availableLanguages?.map { it.language }?.toSet() ?: emptySet()
    } catch (_: Exception) {
        emptySet()
    }

    // ------------------------------------------------------------------
    // Cloud-Sprachausgabe (OpenAI-kompatibel /audio/speech)
    // ------------------------------------------------------------------

    private fun cloudProfile(): ProviderProfile? =
        Prefs.providers.firstOrNull { it.id == Prefs.ttsCloudProfileId && it.type == "openai" }

    private fun enqueueCloud(text: String, lang: String) {
        val s = session
        val p = cloudProfile() ?: return speakAndroid(text, lang)
        cloudExec.execute {
            var file: File? = null
            try {
                val headers = mutableMapOf("Content-Type" to "application/json")
                p.apiKey?.let { headers["Authorization"] = "Bearer $it" }
                val c = Http.open(p.baseUrl.trimEnd('/') + "/audio/speech", "POST", headers, 30000)
                c.doOutput = true
                val body = JSONObject().put("model", Prefs.ttsCloudModel).put("voice", Prefs.ttsCloudVoice)
                    .put("input", text).put("response_format", "mp3")
                c.outputStream.use { it.write(body.toString().toByteArray()) }
                if (c.responseCode < 400) {
                    val f = File(ctx.cacheDir, "tts_${System.nanoTime()}.mp3")
                    c.inputStream.use { inp -> f.outputStream().use { inp.copyTo(it) } }
                    file = f
                } else {
                    Log.w("ChattyTTS", "Cloud-TTS ${c.responseCode}: ${Http.readError(c)}")
                }
                c.disconnect()
            } catch (e: Exception) {
                Log.w("ChattyTTS", "Cloud-TTS", e)
            }
            val f = file
            main.post {
                if (s != session) {
                    f?.delete(); return@post
                }
                playQueue.addLast(Pair(f, Pair(text, lang)))
                if (!playing) playNextCloud()
            }
        }
    }

    private fun playNextCloud() {
        if (playing) return
        val item = playQueue.removeFirstOrNull() ?: return
        playing = true
        val file = item.first
        val (text, lang) = item.second
        if (file == null) {
            // Rückfall auf Android-Stimme für diesen Satz
            speakAndroid(text, lang, "-fb")
            return
        }
        onSentenceStart?.invoke(text)
        try {
            val mp = MediaPlayer()
            player = mp
            mp.setAudioAttributes(attrs())
            mp.setDataSource(file.absolutePath)
            mp.setOnCompletionListener {
                it.release()
                if (player === it) player = null
                file.delete()
                playing = false
                pending--
                playNextCloud()
                checkIdle()
            }
            mp.setOnErrorListener { m, _, _ ->
                m.release()
                if (player === m) player = null
                file.delete()
                playing = false
                pending--
                playNextCloud()
                checkIdle()
                true
            }
            mp.prepare()
            mp.start()
        } catch (e: Exception) {
            file.delete()
            playing = false
            pending--
            playNextCloud()
            checkIdle()
        }
    }

    // ------------------------------------------------------------------
    // Signaltöne
    // ------------------------------------------------------------------

    fun beepWake() {
        if (Prefs.sounds) tone?.startTone(ToneGenerator.TONE_PROP_BEEP, 120)
    }

    fun beepDone() {
        if (Prefs.sounds) tone?.startTone(ToneGenerator.TONE_PROP_ACK, 90)
    }

    fun beepError() {
        if (Prefs.sounds) tone?.startTone(ToneGenerator.TONE_PROP_NACK, 200)
    }

    fun ring(durationMs: Long) {
        try {
            stopRing()
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            ringtone = RingtoneManager.getRingtone(ctx, uri)?.apply {
                audioAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build()
                play()
            }
            main.postDelayed({ stopRing() }, durationMs)
        } catch (_: Exception) {
        }
    }

    fun stopRing() {
        try {
            ringtone?.stop()
        } catch (_: Exception) {
        }
        ringtone = null
    }

    val isRinging: Boolean get() = ringtone?.isPlaying == true

    fun shutdown() {
        stop()
        stopRing()
        tts?.shutdown()
        tts = null
        tone?.release()
        tone = null
        cloudExec.shutdownNow()
    }
}
