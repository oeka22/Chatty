package de.chatty.app

import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Notification
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import de.chatty.app.ui.MainActivity
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

enum class State { OFF, LOADING, NEED_MODEL, LISTENING, HEARING, TRANSCRIBING, THINKING, SPEAKING, PAUSED, ERROR }

data class TimerItem(
    val id: String = UUID.randomUUID().toString(),
    val label: String,
    val endAt: Long,
    val lang: String,
    val kind: String, // "timer" | "alarm"
)

/**
 * Das Gehirn von Chatty: verbindet Mikrofon, Spracherkennung, KI und Sprachausgabe.
 * Alle öffentlichen Methoden im Hauptthread aufrufen.
 */
class Assistant(private val ctx: Context) : AudioEngine.Callback {

    interface Listener {
        fun onState(state: State, detail: String) {}
        fun onLevel(level: Float) {}
        fun onConversationChanged() {}
        fun onPartialAnswer(text: String) {}
        fun onUserText(text: String) {}
        fun onTimersChanged() {}
        fun onWakeModelProgress(pct: Int) {}
    }

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val listeners = mutableListOf<Listener>()

    val speaker: Speaker by lazy {
        Speaker(ctx).also {
            it.onIdle = { onSpeechIdle() }
            it.onSentenceStart = { if (tFirstAudio == 0L && tAsk > 0L) tFirstAudio = SystemClock.elapsedRealtime() }
        }
    }
    private var engine: AudioEngine? = null
    private var recognizer: SpeechRecognizer? = null

    var state = State.OFF
        private set
    var detail = ""
        private set
    var lastError: String? = null
        private set
    var wakeAvailable = false
        private set
    val running: Boolean get() = engine != null

    var conversation: Conversation = loadActive()
        private set

    val timers = mutableListOf<TimerItem>()
    var activeProviderName: String = ""
        private set

    private var requestId = 0
    private var cancelFlag = AtomicBoolean(false)
    private var onSpeechDone: (() -> Unit)? = null
    private var lastLang = "de"
    private var followUp = false

    // Zeitmessung (für die Anzeige unter der Antwort)
    private var tSpeechEnd = 0L
    private var tRecognized = 0L
    private var tAsk = 0L
    @Volatile private var tFirstToken = 0L
    private var tFirstAudio = 0L
    private var resumeListeningAt = 0L

    // ------------------------------------------------------------------
    // Lebenszyklus
    // ------------------------------------------------------------------

    fun start() {
        if (engine != null) return
        speaker.applyVoiceSettings()
        loadTimers()
        setState(State.LOADING, "Starte …")
        engine = AudioEngine(ctx, this).also { it.start() }
        main.post(ticker)
    }

    fun stop() {
        cancelCurrent()
        speaker.stop()
        destroyRecognizer()
        engine?.stop()
        engine = null
        main.removeCallbacks(ticker)
        setState(State.OFF, "Chatty ist aus")
    }

    fun addListener(l: Listener) {
        if (!listeners.contains(l)) listeners.add(l)
    }

    fun removeListener(l: Listener) {
        listeners.remove(l)
    }

    private fun setState(s: State, d: String) {
        state = s
        detail = d
        listeners.toList().forEach { it.onState(s, d) }
    }

    private fun notifyConversation() = listeners.toList().forEach { it.onConversationChanged() }
    private fun notifyTimers() = listeners.toList().forEach { it.onTimersChanged() }

    fun reloadWakeWords() = engine?.reloadWakeWords()

    fun downloadWakeModel() {
        if (WakeModel.downloading) return
        Thread {
            try {
                WakeModel.download(ctx) { pct -> main.post { listeners.toList().forEach { it.onWakeModelProgress(pct) } } }
                main.post {
                    engine?.reloadWakeWords()
                    listeners.toList().forEach { it.onWakeModelProgress(100) }
                }
            } catch (e: Exception) {
                main.post {
                    lastError = "Download fehlgeschlagen: ${e.message}"
                    listeners.toList().forEach { it.onWakeModelProgress(-1) }
                }
            }
        }.start()
    }

    // ------------------------------------------------------------------
    // Bedienung
    // ------------------------------------------------------------------

    /** Antippen des Kreises: zuhören, oder laufende Antwort stoppen. */
    fun manualTrigger() {
        if (engine == null) return
        when (state) {
            State.SPEAKING, State.THINKING, State.TRANSCRIBING -> stopAll()
            State.HEARING -> {
                // Nochmal tippen = abbrechen
                stopAll()
            }
            else -> beginListening(manual = true)
        }
    }

    /** Alles abbrechen und wieder auf das Aktivierungswort warten. */
    fun stopAll() {
        cancelCurrent()
        speaker.stop()
        speaker.stopRing()
        destroyRecognizer()
        engine?.releaseMic(false)
        goIdle()
    }

    fun setListening(enabled: Boolean) {
        Prefs.listeningEnabled = enabled
        resumeListeningAt = 0
        if (state == State.LISTENING || state == State.PAUSED || state == State.NEED_MODEL) goIdle()
    }

    fun sendText(text: String) {
        if (text.isBlank()) return
        cancelCurrent()
        speaker.stop()
        handleUserText(text.trim(), null)
    }

    fun newConversation() {
        ConversationStore.save(ctx, conversation)
        conversation = Conversation()
        Prefs.activeConversationId = conversation.id
        notifyConversation()
    }

    fun openConversation(id: String) {
        ConversationStore.save(ctx, conversation)
        val c = ConversationStore.load(ctx, id) ?: return
        conversation = c
        Prefs.activeConversationId = c.id
        notifyConversation()
    }

    private fun loadActive(): Conversation {
        val id = Prefs.activeConversationId
        val c = if (id.isNotEmpty()) ConversationStore.load(ctx, id) else null
        // Nach mehr als 6 Stunden Pause beginnt automatisch ein neues Gespräch
        if (c != null && System.currentTimeMillis() - c.updated < 6 * 3600_000L) return c
        return Conversation().also { Prefs.activeConversationId = it.id }
    }

    private fun cancelCurrent() {
        requestId++
        cancelFlag.set(true)
        onSpeechDone = null
        followUp = false
    }

    // ------------------------------------------------------------------
    // Zustände
    // ------------------------------------------------------------------

    private fun goIdle() {
        followUp = false
        engine?.watchSuppressed = false
        val e = engine
        when {
            e == null -> setState(State.OFF, "Chatty ist aus")
            !Prefs.listeningEnabled -> {
                e.idle()
                setState(State.PAUSED, "Zuhören pausiert – tippe zum Sprechen")
            }
            !wakeAvailable -> {
                e.idle()
                setState(State.NEED_MODEL, "Aktivierungswort nicht bereit – tippe zum Sprechen")
            }
            else -> {
                e.listenForWake()
                setState(State.LISTENING, "Sag „Chatty“ …")
            }
        }
    }

    private fun beginListening(manual: Boolean) {
        cancelCurrent()
        speaker.stop()
        speaker.stopRing()
        speaker.beepWake()
        if (Prefs.sttEngine == "android") {
            startAndroidStt(followUpMode = false)
        } else {
            if (manual) engine?.startCapture(7000)
            setState(State.HEARING, "Ich höre zu …")
        }
    }

    private fun startFollowUp() {
        val secs = Prefs.followUpSeconds
        if (secs <= 0 || engine == null) {
            goIdle(); return
        }
        followUp = true
        if (Prefs.sttEngine == "android") {
            startAndroidStt(followUpMode = true)
        } else {
            engine?.startCapture(secs * 1000, strict = true)
            setState(State.HEARING, "Noch etwas? Sprich einfach weiter …")
        }
    }

    // ------------------------------------------------------------------
    // Rückmeldungen der Audio-Engine (eigener Thread)
    // ------------------------------------------------------------------

    override fun onEngineReady(wakeAvailable: Boolean) {
        main.post {
            this.wakeAvailable = wakeAvailable
            if (state == State.LOADING || state == State.NEED_MODEL || state == State.LISTENING || state == State.ERROR) goIdle()
        }
    }

    override fun onWake() {
        main.post {
            // Engine nimmt bereits auf
            cancelCurrent()
            speaker.stop()
            speaker.stopRing()
            speaker.beepWake()
            if (Prefs.sttEngine == "android") {
                startAndroidStt(followUpMode = false)
            } else {
                setState(State.HEARING, "Ich höre zu …")
            }
        }
    }

    override fun onSpeechStart() {
        main.post { if (state == State.HEARING) setState(State.HEARING, "Ich höre …") }
    }

    override fun onUtterance(pcm: ByteArray, speechMs: Int) {
        val t = SystemClock.elapsedRealtime()
        main.post { tSpeechEnd = t; transcribe(pcm) }
    }

    override fun onNoSpeech() {
        main.post {
            if (state == State.HEARING) goIdle()
        }
    }

    override fun onLevel(level: Float) {
        main.post { listeners.toList().forEach { it.onLevel(level) } }
    }

    override fun onEngineError(msg: String) {
        main.post {
            lastError = msg
            setState(State.ERROR, msg)
            main.postDelayed({ if (state == State.ERROR) goIdle() }, 5000)
        }
    }

    // ------------------------------------------------------------------
    // Spracherkennung
    // ------------------------------------------------------------------

    private fun sttProfile(): ProviderProfile? {
        val all = Prefs.providers
        all.firstOrNull { it.id == Prefs.sttProfileId && it.type == "openai" && (!it.needsKey || !it.apiKey.isNullOrBlank()) }?.let { return it }
        return all.firstOrNull { Presets.byKey(it.presetKey)?.whisperModel != null && !it.apiKey.isNullOrBlank() }
    }

    private fun transcribe(pcm: ByteArray) {
        val p = sttProfile()
        if (p == null) {
            sayInfo("Für die Spracherkennung brauche ich einen kostenlosen Groq-Schlüssel. Oder stelle in den Einstellungen die Google-Spracherkennung ein.", "de")
            return
        }
        val model = Prefs.sttModel.ifBlank { Presets.byKey(p.presetKey)?.whisperModel ?: "whisper-1" }
        val id = ++requestId
        setState(State.TRANSCRIBING, "Verstehe …")
        engine?.idle()
        val hint = buildString {
            append("Chatty.")
            if (Prefs.userName.isNotBlank()) append(" ").append(Prefs.userName).append(".")
        }
        worker.execute {
            try {
                val t = Transcriber.transcribe(p, model, pcm, AudioEngine.RATE, hint)
                main.post {
                    if (id != requestId) return@post
                    onRecognized(t.text, t.lang)
                }
            } catch (e: LlmException) {
                main.post {
                    if (id != requestId) return@post
                    lastError = "Spracherkennung: " + Http.friendlyError(e.code, e.message ?: "")
                    speaker.beepError()
                    setState(State.ERROR, lastError!!)
                    main.postDelayed({ if (state == State.ERROR) goIdle() }, 3000)
                }
            }
        }
    }

    private fun onRecognized(raw: String, lang: String?) {
        tRecognized = SystemClock.elapsedRealtime()
        val text = stripWake(raw)
        if (text.isBlank()) {
            if (!followUp) speaker.beepError()
            goIdle()
            return
        }
        handleUserText(text, lang)
    }

    private fun stripWake(t: String): String {
        var s = t.trim()
        val names = (listOf("chatti", "chatty", "tschatti", "chati", "chätti", "shatty", "chetti", "çatı", "çati", "شاتي") +
            Prefs.wakeWords.map { it.split(" ").last() }).distinct().joinToString("|") { Regex.escape(it) }
        val re = Regex("^[\\s\\p{Punct}]*((hey|hi|hallo|hej|ok|okay|ey)[\\s,]+)?($names)[\\s\\p{Punct}]*", RegexOption.IGNORE_CASE)
        s = re.replace(s, "")
        return s.trim()
    }

    private fun startAndroidStt(followUpMode: Boolean) {
        if (!SpeechRecognizer.isRecognitionAvailable(ctx)) {
            sayInfo("Auf diesem Gerät ist keine Google-Spracherkennung verfügbar. Bitte wähle in den Einstellungen Whisper.", "de")
            return
        }
        engine?.releaseMic(true)
        destroyRecognizer()
        val id = requestId
        setState(State.HEARING, if (followUpMode) "Noch etwas? …" else "Ich höre zu …")
        main.postDelayed({
            if (id != requestId) return@postDelayed
            val r = SpeechRecognizer.createSpeechRecognizer(ctx)
            recognizer = r
            r.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {}
                override fun onBeginningOfSpeech() {
                    if (id == requestId) setState(State.HEARING, "Ich höre …")
                }
                override fun onRmsChanged(rmsdB: Float) {
                    val lvl = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                    listeners.toList().forEach { it.onLevel(lvl) }
                }
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onError(error: Int) {
                    destroyRecognizer()
                    engine?.releaseMic(false)
                    if (id != requestId) return
                    if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                        goIdle()
                    } else {
                        lastError = "Google-Spracherkennung Fehler $error"
                        setState(State.ERROR, lastError!!)
                        main.postDelayed({ if (state == State.ERROR) goIdle() }, 3000)
                    }
                }
                override fun onResults(results: Bundle?) {
                    destroyRecognizer()
                    engine?.releaseMic(false)
                    if (id != requestId) return
                    val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val text = list?.firstOrNull() ?: ""
                    val lang = Prefs.androidSttLang.substringBefore("-")
                    onRecognized(text, lang)
                }
                override fun onPartialResults(partialResults: Bundle?) {
                    val p = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                    if (!p.isNullOrBlank()) listeners.toList().forEach { it.onUserText(p) }
                }
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Prefs.androidSttLang)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, Prefs.endSilenceMs.toLong())
                putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, ctx.packageName)
            }
            try {
                r.startListening(intent)
            } catch (e: Exception) {
                destroyRecognizer()
                engine?.releaseMic(false)
                goIdle()
            }
        }, 180)
    }

    private fun destroyRecognizer() {
        try {
            recognizer?.cancel()
            recognizer?.destroy()
        } catch (_: Exception) {
        }
        recognizer = null
    }

    // ------------------------------------------------------------------
    // Frage an die KI
    // ------------------------------------------------------------------

    private val stopWords = setOf(
        "stopp", "stop", "halt", "ruhe", "sei still", "abbrechen", "vergiss es", "egal", "danke das wars", "das wars",
        "cancel", "never mind", "nevermind", "shut up", "be quiet",
        "dur", "sus", "yeter", "tamam yeter", "vazgeç",
        "توقف", "اسكت", "خلاص", "الغاء",
    )

    private fun handleUserText(text: String, detectedLang: String?) {
        lastLang = detectedLang?.takeIf { it.length in 2..3 } ?: SpeechText.guessLang(text, lastLang)
        listeners.toList().forEach { it.onUserText(text) }
        val norm = text.lowercase().replace(Regex("[\\p{Punct}؟،]"), "").trim()
        if (norm in stopWords) {
            speaker.beepDone()
            goIdle()
            return
        }
        conversation.messages.add(Message("user", text, lang = lastLang))
        if (conversation.title == "Neues Gespräch") conversation.title = text.take(60)
        notifyConversation()
        ask()
    }

    private fun ask() {
        val providers = Prefs.providers.filter { it.isUsable }
        if (providers.isEmpty()) {
            sayInfo("Bitte richte zuerst in den Einstellungen einen KI-Anbieter ein. Kostenlos geht das zum Beispiel mit Google Gemini oder Groq.", "de")
            return
        }
        val id = ++requestId
        val cancel = AtomicBoolean(false)
        cancelFlag = cancel
        setState(State.THINKING, "Denke nach …")
        if (wakeAvailable && Prefs.listeningEnabled) engine?.listenForWake() else engine?.idle()

        val system = buildSystemPrompt()
        val history = conversation.messages.filter { it.role == "user" || it.role == "assistant" }
            .takeLast(Prefs.historyLimit)
            .map { ChatTurn(it.role, it.text) }

        speaker.begin()
        tAsk = SystemClock.elapsedRealtime()
        tFirstToken = 0L
        tFirstAudio = 0L
        onSpeechDone = { if (id == requestId) afterAnswerSpoken() }
        var answerLang = lastLang
        var langTagSeen = false
        val actions = mutableListOf<JSONObject>()
        val lookups = mutableListOf<JSONObject>()
        val raw = StringBuilder()
        var lastPartialPost = 0L

        val chunker = SpeechText.Chunker(
            onSentence = { sentence ->
                if (!langTagSeen) {
                    answerLang = SpeechText.guessLang(sentence, lastLang); langTagSeen = true
                }
                val g = SpeechText.guessLang(sentence, answerLang)
                val lang = if (g == "ar" || answerLang == "ar") g else answerLang
                main.post {
                    if (id != requestId) return@post
                    if (state != State.SPEAKING) enterSpeaking()
                    engine?.watchSuppressed = sentence.contains("chatt", ignoreCase = true)
                    speaker.enqueue(sentence, lang)
                }
            },
            onDirective = { d ->
                if (d.startsWith("lang:", ignoreCase = true)) {
                    if (!langTagSeen) {
                        answerLang = d.substringAfter(":").trim().lowercase().take(3); langTagSeen = true
                    }
                } else if (d.startsWith("{")) {
                    try {
                        val o = JSONObject(d)
                        if (o.optString("type") in setOf("weather", "search", "news", "read_url")) lookups.add(o) else actions.add(o)
                    } catch (_: Exception) {
                    }
                }
            },
        )

        worker.execute {
            var success = false
            var usedProvider: ProviderProfile? = null
            val errors = mutableListOf<String>()
            var turns = history
            var order = providers
            var round = 0
            while (true) {
                lookups.clear()
                val roundStart = raw.length
                var ok = false
                for (p in order) {
                    if (cancel.get()) break
                    try {
                        main.post { if (id == requestId) activeProviderName = p.name }
                        LlmClient.stream(p, system, turns, cancel) { delta ->
                            if (tFirstToken == 0L) tFirstToken = SystemClock.elapsedRealtime()
                            raw.append(delta)
                            chunker.add(delta)
                            val now = SystemClock.elapsedRealtime()
                            if (now - lastPartialPost > 120) {
                                lastPartialPost = now
                                val shown = displayable(raw.toString())
                                main.post { if (id == requestId) listeners.toList().forEach { it.onPartialAnswer(shown) } }
                            }
                        }
                        if (raw.length > roundStart || cancel.get()) {
                            ok = true; usedProvider = p; break
                        } else {
                            errors.add("${p.name}: leere Antwort")
                        }
                    } catch (e: LlmException) {
                        errors.add("${p.name}: " + Http.friendlyError(e.code, e.message ?: ""))
                        if (raw.length > roundStart) {
                            ok = true; usedProvider = p; break
                        }
                    }
                }
                if (!ok) break
                success = true
                if (lookups.isEmpty() || round >= 2 || cancel.get() || !Prefs.webAccess) break

                // Live-Daten aus dem Internet holen und die KI damit erneut fragen
                round++
                main.post { if (id == requestId && state == State.THINKING) setState(State.THINKING, "Schaue im Internet nach …") }
                val roundText = displayable(raw.substring(roundStart))
                raw.append("\n")
                chunker.add("\n")
                val results = lookups.toList().joinToString("\n\n") { WebTools.run(it, answerLang) }
                val stamp = SimpleDateFormat("d.M.yyyy HH:mm", Locale.GERMANY).format(Date())
                turns = turns + ChatTurn("assistant", roundText.ifBlank { "(Ich rufe die aktuellen Daten ab.)" }) +
                    ChatTurn(
                        "user",
                        "[Ergebnis der Internet-Abfrage, Stand $stamp]\n$results\n\n" +
                            "[Beantworte damit jetzt meine letzte Frage in meiner Sprache, kurz und zum Vorlesen. " +
                            "Wiederhole nicht, was du schon gesagt hast. Nenne keine URLs." +
                            (if (round >= 2) " Keine weiteren Abfragen." else "") + "]"
                    )
                val up = usedProvider
                order = if (up != null) listOf(up) + providers.filter { it.id != up.id } else providers
            }
            chunker.finish()
            val finalText = displayable(raw.toString())
            main.post {
                if (id != requestId) return@post
                if (success && finalText.isNotBlank()) {
                    conversation.messages.add(Message("assistant", finalText, provider = timingInfo(usedProvider?.name), lang = answerLang))
                    ConversationStore.save(ctx, conversation)
                    lastLang = answerLang
                    listeners.toList().forEach { it.onPartialAnswer("") }
                    notifyConversation()
                    actions.forEach { runAction(it, answerLang) }
                    if (errors.isNotEmpty()) lastError = errors.joinToString("\n")
                    speaker.end()
                } else if (success) {
                    // Nur Aktionen, kein Text
                    actions.forEach { runAction(it, answerLang) }
                    speaker.end()
                } else {
                    speaker.stop()
                    lastError = errors.joinToString("\n")
                    val msg = "Entschuldigung, gerade ist keine KI erreichbar. " + (errors.firstOrNull()?.substringAfter(": ") ?: "")
                    conversation.messages.add(Message("info", msg + if (errors.size > 1) "\n" + errors.joinToString("\n") else ""))
                    notifyConversation()
                    sayInfo(msg, "de")
                }
            }
        }
    }

    /** z. B. "Gemini · Erkennung 0,8 s · KI 1,9 s · Sprechbeginn 2,4 s" */
    private fun timingInfo(provider: String?): String {
        fun s(ms: Long) = String.format(Locale.GERMANY, "%.1f s", ms / 1000.0)
        val parts = mutableListOf<String>()
        provider?.let { parts.add(it) }
        val voice = tSpeechEnd > 0 && tRecognized >= tSpeechEnd && tAsk - tRecognized < 2000
        if (voice) parts.add("Erkennung " + s(tRecognized - tSpeechEnd))
        if (tFirstToken > tAsk) parts.add("KI " + s(tFirstToken - tAsk))
        if (tFirstAudio > tAsk) parts.add("Sprechbeginn " + s(tFirstAudio - if (voice) tSpeechEnd else tAsk))
        tSpeechEnd = 0
        return parts.joinToString(" · ")
    }

    private fun displayable(raw: String): String {
        var s = raw.replace(Regex("\\[\\[.*?]]", RegexOption.DOT_MATCHES_ALL), "")
        val open = s.indexOf("[[")
        if (open >= 0) s = s.substring(0, open)
        return s.trim()
    }

    private fun enterSpeaking() {
        setState(State.SPEAKING, "Chatty spricht …")
        val e = engine ?: return
        if (Prefs.bargeIn && wakeAvailable && Prefs.listeningEnabled) e.watch() else e.idle()
    }

    private fun onSpeechIdle() {
        val f = onSpeechDone
        onSpeechDone = null
        f?.invoke()
    }

    private fun afterAnswerSpoken() {
        engine?.watchSuppressed = false
        if (pendingNewChat) {
            pendingNewChat = false
            newConversation()
        }
        if (Prefs.listeningEnabled) startFollowUp() else goIdle()
    }

    /** Kurze Ansage ohne KI (Fehler, Hinweise). */
    fun sayInfo(text: String, lang: String, status: String = text) {
        cancelCurrent()
        val id = requestId
        setState(State.SPEAKING, status)
        engine?.idle()
        onSpeechDone = { if (id == requestId) goIdle() }
        speaker.say(text, lang)
    }

    private fun buildSystemPrompt(): String {
        val now = Date()
        val tz = TimeZone.getDefault()
        val date = SimpleDateFormat("EEEE, d. MMMM yyyy, HH:mm 'Uhr'", Locale.GERMANY).format(now)
        val length = when (Prefs.answerLength) {
            0 -> "Antworte sehr kurz: höchstens ein bis zwei Sätze."
            2 -> "Antworte ausführlich, aber gut verständlich zum Zuhören."
            else -> "Antworte kurz und natürlich, meist zwei bis vier Sätze. Nur wenn der Nutzer ausdrücklich Details möchte, darfst du länger antworten."
        }
        val sb = StringBuilder()
        sb.appendLine("Du bist Chatty, ein persönlicher Sprachassistent auf einem Android-Tablet, ähnlich wie Siri, aber klüger und gesprächiger.")
        sb.appendLine(Prefs.personality)
        if (Prefs.userName.isNotBlank()) sb.appendLine("Der Nutzer heißt ${Prefs.userName}.")
        sb.appendLine("Jetzt ist $date (Zeitzone ${tz.id}).")
        sb.appendLine()
        sb.appendLine("SPRACHE: Antworte immer in der Sprache, in der der Nutzer seine letzte Nachricht formuliert hat (zum Beispiel Deutsch, Englisch, Arabisch oder Türkisch). Bei Arabisch antworte in gut verständlichem Hocharabisch. Beginne JEDE Antwort mit einem Sprachkennzeichen nach ISO 639-1 in doppelten eckigen Klammern, zum Beispiel [[lang:de]], [[lang:en]], [[lang:ar]] oder [[lang:tr]].")
        sb.appendLine("VORLESEN: Deine Antwort wird laut vorgelesen. Schreibe natürlichen Fließtext ohne Markdown, ohne Aufzählungszeichen, ohne Tabellen, ohne Emojis und ohne URLs. Schreibe Uhrzeiten, Zahlen und Einheiten so, wie man sie ausspricht.")
        sb.appendLine(length)
        sb.appendLine("Die Spracherkennung kann sich verhören. Wenn eine Frage keinen Sinn ergibt, rate die wahrscheinlichste Bedeutung oder frage kurz nach.")
        if (Prefs.homeCity.isNotBlank()) sb.appendLine("Der Nutzer wohnt in ${Prefs.homeCity}. Wenn er nach Wetter oder Orten fragt, ohne einen Ort zu nennen, ist dieser Ort gemeint.")
        if (Prefs.webAccess) {
            sb.appendLine()
            sb.appendLine("INTERNET: Du kannst aktuelle Informationen live abrufen. Nutze das immer für Wetter, Nachrichten, Sportergebnisse, Preise, Öffnungszeiten, aktuelle Ereignisse oder Personen in Ämtern und für alles, was sich seit deinem Wissensstand geändert haben könnte. Erfinde niemals aktuelle Daten.")
            sb.appendLine("Schreibe dafür einen kurzen Satz wie „Moment, ich schaue nach.“ in der Sprache des Nutzers und danach die Abfrage. Du bekommst die Ergebnisse dann und antwortest damit. Verfügbar:")
            sb.appendLine("[[{\"type\":\"weather\",\"place\":\"Berlin\"}]] aktuelles Wetter und 7-Tage-Vorhersage (place leer lassen = Wohnort des Nutzers).")
            sb.appendLine("[[{\"type\":\"search\",\"query\":\"…\"}]] Websuche (Suchbegriffe möglichst präzise, gern auf Englisch oder in der Landessprache).")
            sb.appendLine("[[{\"type\":\"news\",\"query\":\"…\"}]] aktuelle Nachrichten (query leer = Schlagzeilen).")
            sb.appendLine("[[{\"type\":\"read_url\",\"url\":\"https://…\"}]] eine Webseite aus den Suchergebnissen lesen, wenn die Ausschnitte nicht reichen.")
        } else {
            sb.appendLine("Du hast keinen Zugriff auf das Internet oder aktuelle Nachrichten. Sag ehrlich, wenn du etwas Aktuelles nicht wissen kannst.")
        }
        sb.appendLine()
        sb.appendLine("AKTIONEN: Du kannst auf dem Tablet Aktionen auslösen. Schreibe dafür am Ende deiner Antwort je Aktion einen Befehl im Format [[{json}]]. Verfügbar:")
        sb.appendLine("[[{\"type\":\"timer\",\"seconds\":300,\"label\":\"Pizza\"}]] stellt einen Timer.")
        sb.appendLine("[[{\"type\":\"alarm\",\"time\":\"07:30\",\"label\":\"Aufstehen\"}]] stellt einen Wecker oder eine Erinnerung zu einer Uhrzeit (24 Stunden).")
        sb.appendLine("[[{\"type\":\"cancel_timer\",\"label\":\"Pizza\"}]] löscht einen Timer, ohne label alle.")
        sb.appendLine("[[{\"type\":\"remember\",\"fact\":\"…\"}]] merkt sich dauerhaft etwas über den Nutzer, wenn er darum bittet oder es eindeutig wichtig ist (Name, Vorlieben, Familie).")
        sb.appendLine("[[{\"type\":\"forget\",\"fact\":\"…\"}]] löscht Gemerktes, \"fact\":\"all\" löscht alles.")
        sb.appendLine("[[{\"type\":\"volume\",\"level\":60}]] setzt die Lautstärke (0 bis 100) oder \"level\":\"up\" bzw. \"down\".")
        sb.appendLine("[[{\"type\":\"new_chat\"}]] beginnt ein neues Gespräch, wenn der Nutzer das möchte.")
        sb.appendLine("[[{\"type\":\"pause_listening\",\"minutes\":30}]] hört eine Weile nicht mehr auf das Aktivierungswort (minutes 0 = bis zum Antippen).")
        sb.appendLine("[[{\"type\":\"open_url\",\"url\":\"https://…\"}]] öffnet eine Webseite, nur wenn der Nutzer das ausdrücklich möchte.")
        sb.appendLine("Bestätige jede Aktion kurz in Worten.")
        if (timers.isNotEmpty()) {
            val f = SimpleDateFormat("HH:mm:ss", Locale.GERMANY)
            sb.appendLine()
            sb.appendLine("Aktive Timer und Wecker: " + timers.joinToString("; ") { "${it.label.ifBlank { it.kind }} bis ${f.format(Date(it.endAt))}" })
        }
        val mem = Prefs.memories
        if (mem.isNotEmpty()) {
            sb.appendLine()
            sb.appendLine("Das weißt du über den Nutzer (beziehe es natürlich ein, zähle es nicht auf):")
            mem.forEach { sb.appendLine("- $it") }
        }
        return sb.toString()
    }

    // ------------------------------------------------------------------
    // Aktionen
    // ------------------------------------------------------------------

    private var pendingNewChat = false

    private fun runAction(a: JSONObject, lang: String) {
        try {
            when (a.optString("type")) {
                "timer" -> {
                    val secs = a.optLong("seconds", 0)
                    if (secs > 0) addTimer(TimerItem(label = a.optString("label"), endAt = System.currentTimeMillis() + secs * 1000, lang = lang, kind = "timer"))
                }
                "alarm" -> {
                    val parts = a.optString("time").split(":")
                    val h = parts.getOrNull(0)?.trim()?.toIntOrNull()
                    val m = parts.getOrNull(1)?.trim()?.toIntOrNull() ?: 0
                    if (h != null) {
                        val cal = Calendar.getInstance()
                        cal.set(Calendar.HOUR_OF_DAY, h); cal.set(Calendar.MINUTE, m)
                        cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
                        if (cal.timeInMillis <= System.currentTimeMillis()) cal.add(Calendar.DAY_OF_YEAR, 1)
                        addTimer(TimerItem(label = a.optString("label"), endAt = cal.timeInMillis, lang = lang, kind = "alarm"))
                    }
                }
                "cancel_timer" -> {
                    val label = a.optString("label").trim()
                    if (label.isEmpty()) timers.clear()
                    else timers.removeAll { it.label.contains(label, true) || label.contains(it.label, true) }
                    saveTimers()
                }
                "remember" -> {
                    val fact = a.optString("fact").trim()
                    if (fact.isNotEmpty()) {
                        val list = Prefs.memories.toMutableList()
                        if (list.none { it.equals(fact, true) }) list.add(fact)
                        Prefs.memories = list.takeLast(100)
                    }
                }
                "forget" -> {
                    val fact = a.optString("fact").trim()
                    if (fact.equals("all", true)) Prefs.memories = emptyList()
                    else if (fact.isNotEmpty()) {
                        val words = fact.lowercase().split(" ").filter { it.length > 3 }
                        Prefs.memories = Prefs.memories.filterNot { m ->
                            m.contains(fact, true) || fact.contains(m, true) || words.count { m.lowercase().contains(it) } >= 2
                        }
                    }
                }
                "volume" -> {
                    val am = ctx.getSystemService(AudioManager::class.java)
                    val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                    when (val lv = a.opt("level")) {
                        "up" -> am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, 0)
                        "down" -> am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, 0)
                        is Number -> am.setStreamVolume(AudioManager.STREAM_MUSIC, (lv.toInt().coerceIn(0, 100) * max / 100), 0)
                        is String -> lv.toIntOrNull()?.let { am.setStreamVolume(AudioManager.STREAM_MUSIC, it.coerceIn(0, 100) * max / 100, 0) }
                    }
                }
                "new_chat" -> pendingNewChat = true
                "pause_listening" -> {
                    val mins = a.optInt("minutes", 0)
                    Prefs.listeningEnabled = false
                    resumeListeningAt = if (mins > 0) System.currentTimeMillis() + mins * 60_000L else 0
                }
                "open_url" -> {
                    val url = a.optString("url")
                    if (url.startsWith("http")) {
                        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                }
            }
        } catch (_: Exception) {
        }
    }

    // ------------------------------------------------------------------
    // Timer und Wecker
    // ------------------------------------------------------------------

    private fun addTimer(t: TimerItem) {
        timers.add(t)
        timers.sortBy { it.endAt }
        saveTimers()
    }

    fun cancelTimer(id: String) {
        timers.removeAll { it.id == id }
        saveTimers()
    }

    private fun saveTimers() {
        val arr = JSONArray()
        timers.forEach {
            arr.put(JSONObject().put("id", it.id).put("label", it.label).put("endAt", it.endAt).put("lang", it.lang).put("kind", it.kind))
        }
        Prefs.timersJson = arr.toString()
        notifyTimers()
    }

    private fun loadTimers() {
        timers.clear()
        try {
            val arr = JSONArray(Prefs.timersJson)
            val now = System.currentTimeMillis()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val t = TimerItem(o.getString("id"), o.optString("label"), o.getLong("endAt"), o.optString("lang", "de"), o.optString("kind", "timer"))
                if (t.endAt > now - 60_000) timers.add(t)
            }
        } catch (_: Exception) {
        }
        saveTimers()
    }

    private val ticker = object : Runnable {
        override fun run() {
            val now = System.currentTimeMillis()
            val due = timers.filter { it.endAt <= now }
            if (due.isNotEmpty()) {
                timers.removeAll(due)
                saveTimers()
                due.forEach { fire(it) }
            }
            if (resumeListeningAt in 1..now) {
                resumeListeningAt = 0
                setListening(true)
            }
            if (timers.isNotEmpty()) notifyTimers()
            main.postDelayed(this, 1000)
        }
    }

    private fun fire(t: TimerItem) {
        speaker.ring(7000)
        val label = t.label.trim()
        val msg = when (t.lang) {
            "en" -> if (t.kind == "alarm") "Reminder: ${label.ifEmpty { "it's time" }}." else "Your ${label.ifEmpty { "" }} timer is done.".replace("  ", " ")
            "tr" -> if (t.kind == "alarm") "Hatırlatma: ${label.ifEmpty { "zamanı geldi" }}." else "${label.ifEmpty { "Zamanlayıcı" }} süresi doldu."
            "ar" -> if (t.kind == "alarm") "تذكير: ${label.ifEmpty { "حان الوقت" }}." else "انتهى المؤقت ${label}."
            else -> if (t.kind == "alarm") "Erinnerung: ${label.ifEmpty { "Es ist so weit" }}." else "Dein Timer ${label} ist abgelaufen.".replace("  ", " ")
        }
        postAlertNotification(if (t.kind == "alarm") "Erinnerung" else "Timer abgelaufen", msg)
        if (state == State.LISTENING || state == State.PAUSED || state == State.NEED_MODEL || state == State.ERROR) {
            main.postDelayed({
                if (state == State.LISTENING || state == State.PAUSED || state == State.NEED_MODEL || state == State.ERROR) {
                    speaker.stopRing()
                    sayInfo(msg, t.lang)
                }
            }, 4000)
        }
    }

    private fun postAlertNotification(title: String, text: String) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        val pi = PendingIntent.getActivity(
            ctx, 2, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n = Notification.Builder(ctx, ChattyApp.CH_ALERTS)
            .setSmallIcon(R.drawable.ic_stat_chatty)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        try {
            nm.notify((System.currentTimeMillis() % 100000).toInt() + 100, n)
        } catch (_: SecurityException) {
        }
    }
}
