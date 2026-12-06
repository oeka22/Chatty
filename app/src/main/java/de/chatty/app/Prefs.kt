package de.chatty.app

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray

/** Alle Einstellungen von Chatty an einer Stelle. */
object Prefs {
    private lateinit var sp: SharedPreferences

    fun init(ctx: Context) {
        sp = ctx.getSharedPreferences("chatty_settings", Context.MODE_PRIVATE)
    }

    private fun str(k: String, d: String) = sp.getString(k, d) ?: d
    private fun putStr(k: String, v: String) = sp.edit().putString(k, v).apply()
    private fun bool(k: String, d: Boolean) = sp.getBoolean(k, d)
    private fun putBool(k: String, v: Boolean) = sp.edit().putBoolean(k, v).apply()
    private fun int(k: String, d: Int) = sp.getInt(k, d)
    private fun putInt(k: String, v: Int) = sp.edit().putInt(k, v).apply()
    private fun float(k: String, d: Float) = sp.getFloat(k, d)
    private fun putFloat(k: String, v: Float) = sp.edit().putFloat(k, v).apply()

    // ---------- Persönlichkeit ----------
    var userName: String
        get() = str("userName", "")
        set(v) = putStr("userName", v.trim())

    var personality: String
        get() = str("personality", "Du bist herzlich, hilfsbereit, ehrlich und hast einen leichten, freundlichen Humor.")
        set(v) = putStr("personality", v)

    /** 0 = sehr kurz, 1 = normal, 2 = ausführlich */
    var answerLength: Int
        get() = int("answerLength", 1)
        set(v) = putInt("answerLength", v)

    /** Wohnort für Wetter und lokale Fragen. */
    var homeCity: String
        get() = str("homeCity", "")
        set(v) = putStr("homeCity", v.trim())

    /** Darf Chatty im Internet nachsehen (Wetter, Suche, Nachrichten)? */
    var webAccess: Boolean
        get() = bool("webAccess", true)
        set(v) = putBool("webAccess", v)

    /** KI soll schnell antworten (weniger "Nachdenken" bei Denk-Modellen). */
    var fastAnswers: Boolean
        get() = bool("fastAnswers", true)
        set(v) = putBool("fastAnswers", v)

    /** Zweite Prüfung des Aktivierungsworts gegen Fehlauslösungen (Fernseher, Gespräche). */
    var wakeVerify: Boolean
        get() = bool("wakeVerify", true)
        set(v) = putBool("wakeVerify", v)

    var historyLimit: Int
        get() = int("historyLimit", 20)
        set(v) = putInt("historyLimit", v.coerceIn(2, 100))

    // ---------- Aktivierung ----------
    /** Englische Wörter für die Offline-Erkennung. "chatty" klingt wie "Tschatti". */
    var wakeWords: List<String>
        get() = str("wakeWords", "chatty, hey chatty, hi chatty").split(",").map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        set(v) = putStr("wakeWords", v.joinToString(", "))

    /** 0 = hoch (reagiert schnell), 1 = mittel, 2 = niedrig (weniger Fehlauslösungen) */
    var wakeSensitivity: Int
        get() = int("wakeSensitivity", 1)
        set(v) = putInt("wakeSensitivity", v)

    var followUpSeconds: Int
        get() = int("followUpSeconds", 6)
        set(v) = putInt("followUpSeconds", v.coerceIn(0, 30))

    var endSilenceMs: Int
        get() = int("endSilenceMs", 1100)
        set(v) = putInt("endSilenceMs", v.coerceIn(500, 4000))

    var sounds: Boolean
        get() = bool("sounds", true)
        set(v) = putBool("sounds", v)

    var bargeIn: Boolean
        get() = bool("bargeIn", true)
        set(v) = putBool("bargeIn", v)

    var listeningEnabled: Boolean
        get() = bool("listeningEnabled", true)
        set(v) = putBool("listeningEnabled", v)

    // ---------- Spracherkennung ----------
    /** "whisper" (automatische Spracherkennung, Cloud) oder "android" (Google-Spracherkennung des Geräts) */
    var sttEngine: String
        get() = str("sttEngine", "whisper")
        set(v) = putStr("sttEngine", v)

    var sttProfileId: String
        get() = str("sttProfileId", "")
        set(v) = putStr("sttProfileId", v)

    var sttModel: String
        get() = str("sttModel", "") // leer = Standardmodell des Anbieters
        set(v) = putStr("sttModel", v.trim())

    var androidSttLang: String
        get() = str("androidSttLang", "de-DE")
        set(v) = putStr("androidSttLang", v)

    // ---------- Sprachausgabe ----------
    /** "android" (kostenlos, offline möglich) oder "cloud" (OpenAI-kompatibel /audio/speech) */
    var ttsEngine: String
        get() = str("ttsEngine", "android")
        set(v) = putStr("ttsEngine", v)

    var ttsRate: Float
        get() = float("ttsRate", 1.0f)
        set(v) = putFloat("ttsRate", v)

    var ttsPitch: Float
        get() = float("ttsPitch", 1.0f)
        set(v) = putFloat("ttsPitch", v)

    /** Gewählte Android-Stimme je Sprache (leer = automatisch die beste). */
    fun voiceFor(lang: String): String = str("voice_$lang", "")
    fun setVoiceFor(lang: String, name: String) = putStr("voice_$lang", name)

    var ttsCloudProfileId: String
        get() = str("ttsCloudProfileId", "")
        set(v) = putStr("ttsCloudProfileId", v)

    var ttsCloudModel: String
        get() = str("ttsCloudModel", "gpt-4o-mini-tts")
        set(v) = putStr("ttsCloudModel", v.trim())

    var ttsCloudVoice: String
        get() = str("ttsCloudVoice", "nova")
        set(v) = putStr("ttsCloudVoice", v.trim())

    // ---------- System ----------
    var startOnBoot: Boolean
        get() = bool("startOnBoot", true)
        set(v) = putBool("startOnBoot", v)

    var keepScreenOn: Boolean
        get() = bool("keepScreenOn", true)
        set(v) = putBool("keepScreenOn", v)

    var showClock: Boolean
        get() = bool("showClock", true)
        set(v) = putBool("showClock", v)

    var useWakeLock: Boolean
        get() = bool("useWakeLock", true)
        set(v) = putBool("useWakeLock", v)

    var serviceWanted: Boolean
        get() = bool("serviceWanted", true)
        set(v) = putBool("serviceWanted", v)

    // ---------- Schwebender Kreis über anderen Apps ----------
    /** Zeigt den animierten Kreis über der gerade geöffneten App, wenn Chatty gerufen wird. */
    var overlayEnabled: Boolean
        get() = bool("overlayEnabled", true)
        set(v) = putBool("overlayEnabled", v)

    /** Bildschirm einschalten, wenn Chatty gerufen wird. */
    var wakeScreen: Boolean
        get() = bool("wakeScreen", true)
        set(v) = putBool("wakeScreen", v)

    /**
     * Was nach einem Gespräch zu sehen ist:
     * "previous" = die zuvor geöffnete App, "dashboard" = Chatty-Startbildschirm, "app" = eine festgelegte App
     */
    var idleTarget: String
        get() = str("idleTarget", "previous")
        set(v) = putStr("idleTarget", v)

    var idleAppPackage: String
        get() = str("idleAppPackage", "")
        set(v) = putStr("idleAppPackage", v)

    var idleAppLabel: String
        get() = str("idleAppLabel", "")
        set(v) = putStr("idleAppLabel", v)

    var activeConversationId: String
        get() = str("activeConversationId", "")
        set(v) = putStr("activeConversationId", v)

    // ---------- KI-Anbieter (Reihenfolge = Priorität / Ausweichkette) ----------
    var providers: List<ProviderProfile>
        get() {
            val raw = sp.getString("providers", null) ?: return emptyList()
            return try {
                val arr = JSONArray(raw)
                (0 until arr.length()).map { ProviderProfile.fromJson(arr.getJSONObject(it)) }
            } catch (e: Exception) {
                emptyList()
            }
        }
        set(list) {
            val arr = JSONArray()
            list.forEach { arr.put(it.toJson()) }
            putStr("providers", arr.toString())
        }

    // ---------- Gedächtnis ----------
    var memories: List<String>
        get() {
            val raw = sp.getString("memories", null) ?: return emptyList()
            return try {
                val arr = JSONArray(raw)
                (0 until arr.length()).map { arr.getString(it) }
            } catch (e: Exception) {
                emptyList()
            }
        }
        set(list) {
            val arr = JSONArray()
            list.forEach { arr.put(it) }
            putStr("memories", arr.toString())
        }

    var timersJson: String
        get() = str("timers", "[]")
        set(v) = putStr("timers", v)
}
