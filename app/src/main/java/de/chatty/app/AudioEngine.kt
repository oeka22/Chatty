package de.chatty.app

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.os.SystemClock
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.ByteArrayOutputStream
import kotlin.math.sqrt

/**
 * Liest dauerhaft das Mikrofon (16 kHz, mono) in einem eigenen Thread.
 *  - WAKE:    Offline-Erkennung des Aktivierungsworts (Vosk, nichts verlässt das Gerät)
 *  - CAPTURE: Nimmt die Frage auf und erkennt per Lautstärke, wann der Nutzer fertig ist
 *  - WATCH:   Während Chatty spricht: nur auf das Aktivierungswort achten (Unterbrechen)
 *  - IDLE:    Mikrofon läuft, Daten werden verworfen
 */
class AudioEngine(private val ctx: Context, private val cb: Callback) {

    interface Callback {
        fun onEngineReady(wakeAvailable: Boolean)
        fun onWake()
        fun onSpeechStart()
        fun onUtterance(pcm: ByteArray, speechMs: Int)
        fun onNoSpeech()
        fun onLevel(level: Float)
        fun onEngineError(msg: String)
    }

    enum class Mode { WAKE, CAPTURE, WATCH, IDLE }

    companion object {
        const val RATE = 16000
        private const val FRAME = 800 // 50 ms
        private const val FRAME_MS = 50
        private const val TAG = "ChattyAudio"
    }

    @Volatile var mode = Mode.IDLE
        private set
    @Volatile private var running = false
    @Volatile private var micReleased = false
    @Volatile private var reloadWake = false
    /** Unterdrückt das Unterbrechen, solange Chatty selbst ihren Namen ausspricht. */
    @Volatile var watchSuppressed = false

    private var thread: Thread? = null

    // Aufnahme-Zustand
    @Volatile private var captureTimeoutMs = 7000
    private val captureBuf = ByteArrayOutputStream()
    private var captureElapsed = 0
    private var speechMs = 0
    private var silenceMs = 0
    private var speechRun = 0
    private var started = false
    private var noiseFloor = 150.0
    private var lastTrigger = 0L
    private var modeSince = 0L

    // Die letzten 2 Sekunden Audio für die zweite Prüfung des Aktivierungsworts
    private val ring = ShortArray(RATE * 2)
    private var ringPos = 0
    private var ringFilled = false
    // Lautstärke der letzten Sekunde (je 50 ms)
    private val recentRms = DoubleArray(20)
    private var rmsPos = 0
    /** Strengere Spracherkennung (für Nachfragen, wenn z. B. der Fernseher läuft). */
    @Volatile private var strictCapture = false

    fun start() {
        if (running) return
        running = true
        thread = Thread({ loop() }, "chatty-audio").apply {
            priority = Thread.MAX_PRIORITY
            start()
        }
    }

    fun stop() {
        running = false
        thread?.join(1500)
        thread = null
    }

    val isRunning get() = running

    fun listenForWake() = setMode(Mode.WAKE)
    fun watch() = setMode(Mode.WATCH)
    fun idle() = setMode(Mode.IDLE)

    /** Startet die Aufnahme einer Frage. timeoutMs = wie lange auf den Sprechbeginn gewartet wird. */
    fun startCapture(timeoutMs: Int, strict: Boolean = false) {
        strictCapture = strict
        synchronized(captureBuf) {
            captureBuf.reset()
            captureElapsed = 0; speechMs = 0; silenceMs = 0; speechRun = 0; started = false
            captureTimeoutMs = timeoutMs
        }
        setMode(Mode.CAPTURE)
    }

    private fun setMode(m: Mode) {
        mode = m
        modeSince = SystemClock.elapsedRealtime()
    }

    /** Gibt das Mikrofon kurz frei (z. B. für die Google-Spracherkennung). */
    fun releaseMic(release: Boolean) {
        micReleased = release
        if (release) setMode(Mode.IDLE)
    }

    fun reloadWakeWords() {
        reloadWake = true
    }

    private fun grammar(): String {
        val arr = JSONArray()
        val words = Prefs.wakeWords
        words.forEach { arr.put(it) }
        words.flatMap { it.split(" ") }.distinct().forEach { arr.put(it) }
        arr.put("[unk]")
        return arr.toString()
    }

    private fun containsWake(text: String): Boolean {
        if (text.isBlank()) return false
        val t = " " + text.lowercase() + " "
        return Prefs.wakeWords.any { w ->
            val last = w.split(" ").last()
            t.contains(" $w ") || t.contains(" $last ")
        }
    }

    /**
     * Prüft die letzten 1,6 Sekunden noch einmal mit freier Erkennung (ganzer Wortschatz).
     * Nur wenn dort ebenfalls etwas wie "chatty" erkannt wird, gilt das Aktivierungswort.
     */
    private fun verify(v: Recognizer): Boolean {
        val len = (RATE * 1.6).toInt()
        val avail = if (ringFilled) ring.size else ringPos
        val take = minOf(len, avail)
        if (take < RATE / 2) return true
        val arr = ShortArray(take)
        var src = ringPos - take
        if (src < 0) src += ring.size
        for (i in 0 until take) {
            arr[i] = ring[src]
            src++
            if (src >= ring.size) src = 0
        }
        return try {
            v.reset()
            v.acceptWaveForm(arr, take)
            val text = JSONObject(v.finalResult).optString("text").lowercase()
            v.reset()
            Log.d(TAG, "Prüfung: '$text'")
            val words = text.split(" ")
            Prefs.wakeWords.any { w ->
                val last = w.split(" ").last()
                val stem = last.take(4)
                words.any { it == last || (stem.length >= 4 && it.startsWith(stem)) } ||
                    (last == "chatty" && words.any { it.startsWith("chat") || it.startsWith("shat") || it == "chatting" || it == "chatter" })
            }
        } catch (_: Exception) {
            true
        }
    }

    @SuppressLint("MissingPermission")
    private fun createRecord(): AudioRecord? {
        val min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (min <= 0) return null
        return try {
            val r = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min * 4, RATE * 2 * 3)
            )
            if (r.state != AudioRecord.STATE_INITIALIZED) {
                r.release(); null
            } else {
                if (AcousticEchoCanceler.isAvailable()) {
                    try {
                        AcousticEchoCanceler.create(r.audioSessionId)?.enabled = true
                    } catch (_: Exception) {
                    }
                }
                r
            }
        } catch (e: Exception) {
            Log.w(TAG, "AudioRecord", e)
            null
        }
    }

    private fun loop() {
        var model: Model? = null
        var rec: Recognizer? = null
        var verifier: Recognizer? = null
        if (WakeModel.isReady(ctx)) {
            try {
                model = Model(WakeModel.dir(ctx).absolutePath)
                rec = Recognizer(model, RATE.toFloat(), grammar())
            } catch (e: Exception) {
                Log.e(TAG, "Vosk", e)
                cb.onEngineError("Aktivierungswort-Modell konnte nicht geladen werden")
            }
        }
        cb.onEngineReady(rec != null)

        var record: AudioRecord? = null
        val buf = ShortArray(FRAME)
        val bytes = ByteArray(FRAME * 2)
        var stable = 0
        var lastLevelAt = 0L
        var failCount = 0

        while (running) {
            if (reloadWake) {
                reloadWake = false
                try {
                    rec?.close()
                    if (model == null && WakeModel.isReady(ctx)) model = Model(WakeModel.dir(ctx).absolutePath)
                    rec = model?.let { Recognizer(it, RATE.toFloat(), grammar()) }
                    try { verifier?.close() } catch (_: Exception) {}
                    verifier = null
                    cb.onEngineReady(rec != null)
                } catch (e: Exception) {
                    Log.e(TAG, "reload", e)
                }
            }
            if (micReleased) {
                if (record != null) {
                    try { record.stop() } catch (_: Exception) {}
                    record.release()
                    record = null
                }
                SystemClock.sleep(50)
                continue
            }
            if (record == null) {
                record = createRecord()
                if (record == null) {
                    failCount++
                    if (failCount == 3) cb.onEngineError("Mikrofon ist nicht verfügbar (wird es von einer anderen App benutzt?)")
                    SystemClock.sleep(1500)
                    continue
                }
                try {
                    record.startRecording()
                } catch (e: Exception) {
                    record.release(); record = null
                    SystemClock.sleep(1500)
                    continue
                }
                failCount = 0
            }

            val n = record.read(buf, 0, FRAME)
            if (n <= 0) {
                if (n < 0) {
                    try { record.stop() } catch (_: Exception) {}
                    record.release(); record = null
                }
                SystemClock.sleep(20)
                continue
            }

            var sum = 0.0
            for (i in 0 until n) {
                val s = buf[i].toInt()
                sum += (s * s).toDouble()
                bytes[i * 2] = (s and 0xff).toByte()
                bytes[i * 2 + 1] = (s shr 8 and 0xff).toByte()
            }
            val rms = sqrt(sum / n)
            for (i in 0 until n) {
                ring[ringPos] = buf[i]
                ringPos++
                if (ringPos >= ring.size) { ringPos = 0; ringFilled = true }
            }
            recentRms[rmsPos] = rms
            rmsPos = (rmsPos + 1) % recentRms.size

            val now = SystemClock.elapsedRealtime()
            if (now - lastLevelAt > 70) {
                lastLevelAt = now
                cb.onLevel((rms / 2500.0).coerceIn(0.0, 1.0).toFloat())
            }

            when (mode) {
                Mode.WAKE, Mode.WATCH -> {
                    if (mode == Mode.WAKE) {
                        noiseFloor = if (rms < noiseFloor * 2) noiseFloor * 0.97 + rms * 0.03 else noiseFloor * 0.999 + rms * 0.001
                        noiseFloor = noiseFloor.coerceIn(30.0, 4000.0)
                    }
                    val r = rec ?: continue
                    if (!Prefs.listeningEnabled) continue
                    val isFinal = r.acceptWaveForm(buf, n)
                    val text = try {
                        if (isFinal) JSONObject(r.result).optString("text") else JSONObject(r.partialResult).optString("partial")
                    } catch (_: Exception) {
                        ""
                    }
                    val hit = containsWake(text)
                    if (hit) stable++ else if (isFinal || text.isBlank()) stable = 0
                    var need = when (Prefs.wakeSensitivity) { 0 -> 1; 1 -> 2; else -> 4 }
                    if (mode == Mode.WATCH) need += 2
                    val cooldownOk = now - lastTrigger > 1500 && now - modeSince > 400
                    val suppressed = mode == Mode.WATCH && watchSuppressed
                    if (hit && (stable >= need || isFinal) && cooldownOk && !suppressed) {
                        stable = 0
                        r.reset()
                        val sens = Prefs.wakeSensitivity
                        // 1) Lautstärke: bei "niedrig" muss deutlich lauter als die Umgebung gesprochen werden
                        val peak = recentRms.max()
                        val loudOk = sens < 2 || peak > maxOf(noiseFloor * 3.5, 900.0)
                        // 2) Zweite Prüfung mit vollem Wortschatz: Fernseh-Gerede wird dabei nicht zu "chatty"
                        var verified = true
                        if (loudOk && Prefs.wakeVerify && sens >= 1 && model != null) {
                            if (verifier == null) verifier = try { Recognizer(model, RATE.toFloat()) } catch (_: Exception) { null }
                            verified = verifier?.let { verify(it) } ?: true
                        }
                        if (loudOk && verified) {
                            lastTrigger = now
                            startCapture(7000)
                            cb.onWake()
                        } else {
                            Log.d(TAG, "Aktivierung verworfen (laut=$loudOk, geprüft=$verified)")
                            lastTrigger = now - 1000 // kurze Sperre gegen Dauerprüfungen
                        }
                    } else if (isFinal) {
                        stable = 0
                    }
                }
                Mode.CAPTURE -> {
                    var finished = false
                    var hadSpeech = false
                    var notifyStart = false
                    var timedOut = false
                    synchronized(captureBuf) {
                        captureBuf.write(bytes, 0, n * 2)
                        captureElapsed += FRAME_MS
                        val threshold = if (strictCapture) maxOf(noiseFloor * 4.0, 900.0) else maxOf(noiseFloor * 2.8, 320.0)
                        // Die ersten 200 ms ignorieren (Signalton)
                        if (rms > threshold && captureElapsed > 200) {
                            speechRun++
                            if (speechRun >= 3 && !started) {
                                started = true; notifyStart = true
                            }
                            if (started) {
                                silenceMs = 0; speechMs += FRAME_MS
                            }
                        } else {
                            speechRun = 0
                            if (started) silenceMs += FRAME_MS
                        }
                        if (!started && captureElapsed >= captureTimeoutMs) {
                            finished = true; timedOut = true
                        } else if (started && silenceMs >= Prefs.endSilenceMs) {
                            finished = true; hadSpeech = true
                        } else if (captureElapsed >= 30000) {
                            finished = true; hadSpeech = started
                        }
                    }
                    if (notifyStart) cb.onSpeechStart()
                    if (finished) {
                        setMode(Mode.IDLE)
                        rec?.reset()
                        stable = 0
                        val pcm: ByteArray
                        val sm: Int
                        synchronized(captureBuf) {
                            pcm = captureBuf.toByteArray()
                            sm = speechMs
                            captureBuf.reset()
                        }
                        if (!timedOut && hadSpeech && sm >= 250) cb.onUtterance(pcm, sm) else cb.onNoSpeech()
                    }
                }
                Mode.IDLE -> {}
            }
        }

        try { record?.stop() } catch (_: Exception) {}
        record?.release()
        try { rec?.close() } catch (_: Exception) {}
        try { verifier?.close() } catch (_: Exception) {}
        try { model?.close() } catch (_: Exception) {}
    }
}
