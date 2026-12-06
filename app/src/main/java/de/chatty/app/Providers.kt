package de.chatty.app

import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/** Ein konfigurierter KI-Zugang. type = "openai" (alle OpenAI-kompatiblen Dienste) oder "anthropic". */
data class ProviderProfile(
    val id: String = UUID.randomUUID().toString(),
    var name: String,
    var type: String,
    var baseUrl: String,
    var model: String,
    var enabled: Boolean = true,
    var presetKey: String = "custom",
) {
    val apiKey: String? get() = SecureStore.get("key_$id")
    val needsKey: Boolean get() = Presets.byKey(presetKey)?.needsKey ?: !isLocal
    val isLocal: Boolean
        get() = baseUrl.contains("://192.168.") || baseUrl.contains("://10.") ||
            baseUrl.contains("://localhost") || baseUrl.contains("://127.0.0.1") || baseUrl.contains(".local")

    val isUsable: Boolean get() = enabled && model.isNotBlank() && baseUrl.isNotBlank() && (!needsKey || !apiKey.isNullOrBlank())

    fun setApiKey(key: String?) = SecureStore.put("key_$id", key)

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("name", name).put("type", type).put("baseUrl", baseUrl)
        .put("model", model).put("enabled", enabled).put("presetKey", presetKey)

    companion object {
        fun fromJson(o: JSONObject) = ProviderProfile(
            id = o.getString("id"),
            name = o.optString("name", "KI"),
            type = o.optString("type", "openai"),
            baseUrl = o.optString("baseUrl", ""),
            model = o.optString("model", ""),
            enabled = o.optBoolean("enabled", true),
            presetKey = o.optString("presetKey", "custom"),
        )
    }
}

data class Preset(
    val key: String,
    val name: String,
    val type: String,
    val baseUrl: String,
    val model: String,
    val free: Boolean,
    val keyUrl: String?,
    val note: String,
    val needsKey: Boolean = true,
    val whisperModel: String? = null,
    val ttsModel: String? = null,
)

object Presets {
    val all = listOf(
        Preset(
            "gemini", "Google Gemini", "openai",
            "https://generativelanguage.googleapis.com/v1beta/openai", "gemini-flash-latest",
            free = true, keyUrl = "https://aistudio.google.com/apikey",
            note = "Kostenloser Zugang mit Tageslimit, ohne Kreditkarte. Sehr gut in Deutsch, Arabisch und Türkisch.",
        ),
        Preset(
            "groq", "Groq", "openai",
            "https://api.groq.com/openai/v1", "openai/gpt-oss-120b",
            free = true, keyUrl = "https://console.groq.com/keys",
            note = "Kostenloser Zugang mit Limits, sehr schnell. Bietet auch kostenlose Whisper-Spracherkennung (alle Sprachen automatisch).",
            whisperModel = "whisper-large-v3-turbo",
        ),
        Preset(
            "mistral", "Mistral", "openai",
            "https://api.mistral.ai/v1", "mistral-small-latest",
            free = true, keyUrl = "https://console.mistral.ai/api-keys",
            note = "Kostenloser Experimentier-Tarif verfügbar (europäischer Anbieter).",
        ),
        Preset(
            "openrouter", "OpenRouter", "openai",
            "https://openrouter.ai/api/v1", "meta-llama/llama-3.3-70b-instruct:free",
            free = true, keyUrl = "https://openrouter.ai/keys",
            note = "Viele Modelle über einen Schlüssel. Modelle mit \":free\" sind kostenlos.",
        ),
        Preset(
            "ollama", "Ollama (eigener PC)", "openai",
            "http://192.168.178.20:11434/v1", "llama3.2",
            free = true, keyUrl = null, needsKey = false,
            note = "Komplett kostenlos und privat: KI läuft auf deinem eigenen PC im WLAN. IP-Adresse anpassen.",
        ),
        Preset(
            "openai", "OpenAI ChatGPT", "openai",
            "https://api.openai.com/v1", "gpt-5-mini",
            free = false, keyUrl = "https://platform.openai.com/api-keys",
            note = "Kostenpflichtig pro Nutzung. Ein ChatGPT-Plus-Abo funktioniert hier NICHT, nur ein API-Schlüssel.",
            whisperModel = "gpt-4o-mini-transcribe", ttsModel = "gpt-4o-mini-tts",
        ),
        Preset(
            "anthropic", "Anthropic Claude", "anthropic",
            "https://api.anthropic.com", "claude-haiku-5-5",
            free = false, keyUrl = "https://console.anthropic.com/settings/keys",
            note = "Kostenpflichtig pro Nutzung. Ein Claude-Pro-Abo funktioniert hier NICHT, nur ein API-Schlüssel.",
        ),
        Preset(
            "deepseek", "DeepSeek", "openai",
            "https://api.deepseek.com/v1", "deepseek-chat",
            free = false, keyUrl = "https://platform.deepseek.com/api_keys",
            note = "Sehr günstig, kostenpflichtig pro Nutzung.",
        ),
        Preset(
            "xai", "xAI Grok", "openai",
            "https://api.x.ai/v1", "grok-3-mini",
            free = false, keyUrl = "https://console.x.ai",
            note = "Kostenpflichtig pro Nutzung.",
        ),
        Preset(
            "custom", "Eigener Anbieter (OpenAI-kompatibel)", "openai",
            "https://", "",
            free = false, keyUrl = null,
            note = "Für jeden Dienst mit OpenAI-kompatibler Schnittstelle, z. B. LM Studio, LocalAI, Together, Fireworks.",
        ),
    )

    fun byKey(k: String) = all.firstOrNull { it.key == k }

    fun create(p: Preset) = ProviderProfile(
        name = p.name, type = p.type, baseUrl = p.baseUrl, model = p.model, presetKey = p.key,
    )
}

class LlmException(val code: Int, message: String) : Exception(message) {
    /** Sinnvoll, den nächsten Anbieter zu versuchen? */
    val retryable: Boolean get() = code == 0 || code == 408 || code == 429 || code >= 500 || code == 401 || code == 403 || code == 404 || code == 400
}

data class ChatTurn(val role: String, val text: String)

object Http {
    fun open(url: String, method: String, headers: Map<String, String>, timeoutMs: Int = 30000): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = method
        c.connectTimeout = 15000
        c.readTimeout = timeoutMs
        headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
        return c
    }

    fun readError(c: HttpURLConnection): String = try {
        val s = (c.errorStream ?: c.inputStream)?.bufferedReader()?.use { it.readText() } ?: ""
        try {
            val o = JSONObject(s)
            val e = o.opt("error")
            when (e) {
                is JSONObject -> e.optString("message", s)
                is String -> e
                else -> o.optString("message", s)
            }
        } catch (_: Exception) {
            s.take(300)
        }
    } catch (_: Exception) {
        ""
    }

    fun jsonStr(o: JSONObject?, key: String): String? {
        if (o == null || !o.has(key) || o.isNull(key)) return null
        return o.optString(key)
    }

    fun friendlyError(code: Int, msg: String): String = when (code) {
        0 -> "Keine Verbindung ($msg)"
        401, 403 -> "Schlüssel ungültig oder kein Zugriff"
        404 -> "Modell oder Adresse nicht gefunden"
        429 -> "Limit erreicht (zu viele Anfragen oder Kontingent aufgebraucht)"
        else -> "Fehler $code: ${msg.take(160)}"
    }
}

object LlmClient {

    private fun authHeaders(p: ProviderProfile): Map<String, String> {
        val h = mutableMapOf("Content-Type" to "application/json")
        val key = p.apiKey
        if (p.type == "anthropic") {
            if (!key.isNullOrBlank()) h["x-api-key"] = key
            h["anthropic-version"] = "2023-06-01"
        } else {
            if (!key.isNullOrBlank()) h["Authorization"] = "Bearer $key"
            if (p.baseUrl.contains("openrouter.ai")) {
                h["HTTP-Referer"] = "https://chatty.app"
                h["X-Title"] = "Chatty"
            }
        }
        return h
    }

    private fun base(p: ProviderProfile) = p.baseUrl.trimEnd('/')

    /**
     * Streamt eine Antwort. onDelta wird für jedes Textstück aufgerufen (Hintergrund-Thread).
     * Gibt den gesamten Text zurück. Wirft LlmException.
     */
    fun stream(
        p: ProviderProfile,
        system: String,
        turns: List<ChatTurn>,
        cancel: AtomicBoolean,
        onDelta: (String) -> Unit,
    ): String {
        return if (p.type == "anthropic") streamAnthropic(p, system, turns, cancel, onDelta)
        else streamOpenAi(p, system, turns, cancel, onDelta)
    }

    private fun streamOpenAi(
        p: ProviderProfile, system: String, turns: List<ChatTurn>,
        cancel: AtomicBoolean, onDelta: (String) -> Unit,
    ): String {
        val msgs = JSONArray()
        msgs.put(JSONObject().put("role", "system").put("content", system))
        turns.forEach { msgs.put(JSONObject().put("role", it.role).put("content", it.text)) }
        val body = JSONObject().put("model", p.model).put("messages", msgs).put("stream", true)
        // Schnellmodus: Denk-Modelle (Gemini, gpt-oss, GPT-5 …) weniger lange "nachdenken" lassen.
        // Kennt ein Modell den Parameter nicht, wird ohne ihn erneut gefragt und das gemerkt.
        val efforts: List<String?> = if (!Prefs.fastAnswers) listOf(null) else {
            val known = effortCache[p.id + p.model]
            when {
                known != null -> listOf(known.ifEmpty { null })
                p.baseUrl.contains("generativelanguage.googleapis.com") -> listOf("none", "low", null)
                p.baseUrl.contains("api.openai.com") -> listOf("minimal", "low", null)
                else -> listOf("low", null)
            }
        }
        var lastErr: LlmException? = null
        for (e in efforts) {
            body.put("stream", true)
            if (e != null) body.put("reasoning_effort", e) else body.remove("reasoning_effort")
            try {
                val r = sendOpenAi(p, body, cancel, onDelta)
                effortCache[p.id + p.model] = e ?: ""
                return r
            } catch (ex: LlmException) {
                lastErr = ex
                if (ex.code == 400 && e != null) continue
                throw ex
            }
        }
        throw lastErr ?: LlmException(0, "Fehler")
    }

    private val effortCache = java.util.concurrent.ConcurrentHashMap<String, String>()

    private fun sendOpenAi(p: ProviderProfile, body: JSONObject, cancel: AtomicBoolean, onDelta: (String) -> Unit): String {
        try {
            return streamOpenAiBody(p, body, cancel, onDelta)
        } catch (e: LlmException) {
            // Manche Modelle/Konten erlauben kein Streaming -> normale Anfrage
            if (e.code == 400 && (e.message ?: "").contains("stream", ignoreCase = true)) {
                body.put("stream", false)
                val c = Http.open(base(p) + "/chat/completions", "POST", authHeaders(p), 90000)
                try {
                    c.doOutput = true
                    c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                    if (c.responseCode >= 400) throw LlmException(c.responseCode, Http.readError(c))
                    val o = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
                    val text = Http.jsonStr(o.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message"), "content") ?: ""
                    if (text.isNotEmpty()) onDelta(text)
                    return text
                } catch (e2: LlmException) {
                    throw e2
                } catch (e2: Exception) {
                    throw LlmException(0, e2.message ?: "Fehler")
                } finally {
                    c.disconnect()
                }
            }
            throw e
        }
    }

    private fun streamOpenAiBody(p: ProviderProfile, body: JSONObject, cancel: AtomicBoolean, onDelta: (String) -> Unit): String {
        return runSse(base(p) + "/chat/completions", authHeaders(p), body, cancel) { json ->
            val choices = json.optJSONArray("choices")
            if (choices != null && choices.length() > 0) {
                val delta = choices.getJSONObject(0).optJSONObject("delta")
                val t = Http.jsonStr(delta, "content")
                if (!t.isNullOrEmpty()) onDelta(t)
                t
            } else {
                val err = json.optJSONObject("error")
                if (err != null) throw LlmException(500, err.optString("message"))
                null
            }
        }
    }

    private fun streamAnthropic(
        p: ProviderProfile, system: String, turns: List<ChatTurn>,
        cancel: AtomicBoolean, onDelta: (String) -> Unit,
    ): String {
        // Anthropic verlangt abwechselnde Rollen, beginnend mit "user"
        val merged = mutableListOf<ChatTurn>()
        for (t in turns) {
            val last = merged.lastOrNull()
            if (last != null && last.role == t.role) merged[merged.size - 1] = ChatTurn(t.role, last.text + "\n" + t.text)
            else merged.add(t)
        }
        while (merged.isNotEmpty() && merged.first().role != "user") merged.removeAt(0)
        val msgs = JSONArray()
        merged.forEach { msgs.put(JSONObject().put("role", it.role).put("content", it.text)) }
        val body = JSONObject().put("model", p.model).put("max_tokens", 1500)
            .put("system", system).put("messages", msgs).put("stream", true)
        return runSse(base(p) + "/v1/messages", authHeaders(p), body, cancel) { json ->
            when (json.optString("type")) {
                "content_block_delta" -> {
                    val d = json.optJSONObject("delta")
                    val t = Http.jsonStr(d, "text")
                    if (!t.isNullOrEmpty()) onDelta(t)
                    t
                }
                "error" -> throw LlmException(500, json.optJSONObject("error")?.optString("message") ?: "Fehler")
                else -> null
            }
        }
    }

    private fun runSse(
        url: String, headers: Map<String, String>, body: JSONObject,
        cancel: AtomicBoolean, handle: (JSONObject) -> String?,
    ): String {
        val c: HttpURLConnection
        try {
            c = Http.open(url, "POST", headers + ("Accept" to "text/event-stream"), timeoutMs = 60000)
            c.doOutput = true
            c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        } catch (e: Exception) {
            throw LlmException(0, e.message ?: e.javaClass.simpleName)
        }
        val sb = StringBuilder()
        try {
            val code = c.responseCode
            if (code >= 400) throw LlmException(code, Http.readError(c))
            BufferedReader(InputStreamReader(c.inputStream, Charsets.UTF_8)).use { r ->
                while (true) {
                    if (cancel.get()) break
                    val line = r.readLine() ?: break
                    if (!line.startsWith("data:")) continue
                    val payload = line.substring(5).trim()
                    if (payload == "[DONE]") break
                    if (payload.isEmpty()) continue
                    val json = try {
                        JSONObject(payload)
                    } catch (_: Exception) {
                        continue
                    }
                    handle(json)?.let { sb.append(it) }
                }
            }
        } catch (e: LlmException) {
            throw e
        } catch (e: Exception) {
            if (!cancel.get() && sb.isEmpty()) throw LlmException(0, e.message ?: e.javaClass.simpleName)
        } finally {
            try {
                c.disconnect()
            } catch (_: Exception) {
            }
        }
        return sb.toString()
    }

    /** Lädt die Liste verfügbarer Modelle eines Anbieters. */
    fun listModels(p: ProviderProfile): List<String> {
        val url = if (p.type == "anthropic") base(p) + "/v1/models?limit=100" else base(p) + "/models"
        val c = Http.open(url, "GET", authHeaders(p))
        try {
            val code = c.responseCode
            if (code >= 400) throw LlmException(code, Http.readError(c))
            val txt = c.inputStream.bufferedReader().use { it.readText() }
            val o = JSONObject(txt)
            val arr = o.optJSONArray("data") ?: o.optJSONArray("models") ?: JSONArray()
            val ids = mutableListOf<String>()
            for (i in 0 until arr.length()) {
                val m = arr.optJSONObject(i) ?: continue
                val id = Http.jsonStr(m, "id") ?: Http.jsonStr(m, "name") ?: continue
                ids.add(id.removePrefix("models/"))
            }
            return ids.sorted()
        } finally {
            c.disconnect()
        }
    }

    /** Kurzer Verbindungstest. Gibt die Antwort zurück oder wirft LlmException. */
    fun test(p: ProviderProfile): String {
        val cancel = AtomicBoolean(false)
        return stream(p, "Antworte mit genau einem kurzen Satz.", listOf(ChatTurn("user", "Sag Hallo auf Deutsch.")), cancel) {}
    }
}
