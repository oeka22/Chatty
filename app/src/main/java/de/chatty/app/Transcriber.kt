package de.chatty.app

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.util.UUID

data class Transcript(val text: String, val lang: String?)

/** Spracherkennung über eine OpenAI-kompatible /audio/transcriptions-Schnittstelle (Whisper). */
object Transcriber {

    fun transcribe(p: ProviderProfile, model: String, pcm: ByteArray, sampleRate: Int, hint: String): Transcript {
        val wav = toWav(pcm, sampleRate)
        return try {
            send(p, model, wav, hint, "verbose_json")
        } catch (e: LlmException) {
            // Manche Modelle (z. B. gpt-4o-transcribe) kennen kein verbose_json
            if (e.code == 400) send(p, model, wav, hint, "json") else throw e
        }
    }

    private fun send(p: ProviderProfile, model: String, wav: ByteArray, hint: String, format: String): Transcript {
        val boundary = "----chatty" + UUID.randomUUID().toString().replace("-", "")
        val headers = mutableMapOf("Content-Type" to "multipart/form-data; boundary=$boundary")
        p.apiKey?.let { if (it.isNotBlank()) headers["Authorization"] = "Bearer $it" }
        val c = try {
            Http.open(p.baseUrl.trimEnd('/') + "/audio/transcriptions", "POST", headers, 60000)
        } catch (e: Exception) {
            throw LlmException(0, e.message ?: "Verbindung fehlgeschlagen")
        }
        try {
            c.doOutput = true
            DataOutputStream(c.outputStream).use { out ->
                fun field(name: String, value: String) {
                    out.writeBytes("--$boundary\r\n")
                    out.writeBytes("Content-Disposition: form-data; name=\"$name\"\r\n\r\n")
                    out.write(value.toByteArray(Charsets.UTF_8))
                    out.writeBytes("\r\n")
                }
                field("model", model)
                field("response_format", format)
                field("temperature", "0")
                if (hint.isNotBlank()) field("prompt", hint)
                out.writeBytes("--$boundary\r\n")
                out.writeBytes("Content-Disposition: form-data; name=\"file\"; filename=\"audio.wav\"\r\n")
                out.writeBytes("Content-Type: audio/wav\r\n\r\n")
                out.write(wav)
                out.writeBytes("\r\n--$boundary--\r\n")
            }
            val code = c.responseCode
            if (code >= 400) throw LlmException(code, Http.readError(c))
            val txt = c.inputStream.bufferedReader().use { it.readText() }
            val o = JSONObject(txt)
            val text = (Http.jsonStr(o, "text") ?: "").trim()
            val lang = Http.jsonStr(o, "language")?.let { normalizeLang(it) }
            return Transcript(filterHallucination(text), lang)
        } catch (e: LlmException) {
            throw e
        } catch (e: Exception) {
            throw LlmException(0, e.message ?: "Fehler")
        } finally {
            c.disconnect()
        }
    }

    /** Whisper liefert teils "german", teils "de". */
    fun normalizeLang(l: String): String {
        val s = l.lowercase().trim()
        return when (s) {
            "german", "deutsch" -> "de"
            "english" -> "en"
            "arabic" -> "ar"
            "turkish" -> "tr"
            "french" -> "fr"
            "spanish" -> "es"
            "italian" -> "it"
            "russian" -> "ru"
            "persian" -> "fa"
            "kurdish" -> "ku"
            "dutch" -> "nl"
            "polish" -> "pl"
            else -> if (s.length in 2..3) s else s.take(2)
        }
    }

    /** Bekannte "Halluzinationen" von Whisper bei Stille oder Rauschen herausfiltern. */
    private val hallucinations = listOf(
        "untertitel im auftrag des zdf", "untertitelung des zdf", "untertitel von stephanie geiges",
        "vielen dank fürs zuschauen", "danke fürs zuschauen", "thank you for watching", "thanks for watching",
        "please subscribe", "abonniert", "copyright", "www.", "amara.org", "altyazı", "izlediğiniz için teşekkürler",
        "ترجمة نانسي قنقر", "اشتركوا في القناة", "شكرا للمشاهدة",
    )

    fun filterHallucination(t: String): String {
        val l = t.lowercase()
        if (hallucinations.any { l.contains(it) } && t.length < 80) return ""
        val stripped = l.replace(Regex("[\\p{Punct}\\s]"), "")
        if (stripped.isEmpty()) return ""
        return t
    }

    fun toWav(pcm: ByteArray, sampleRate: Int): ByteArray {
        val out = ByteArrayOutputStream(pcm.size + 44)
        fun le32(v: Int) {
            out.write(v and 0xff); out.write(v shr 8 and 0xff); out.write(v shr 16 and 0xff); out.write(v shr 24 and 0xff)
        }
        fun le16(v: Int) {
            out.write(v and 0xff); out.write(v shr 8 and 0xff)
        }
        out.write("RIFF".toByteArray()); le32(36 + pcm.size)
        out.write("WAVE".toByteArray())
        out.write("fmt ".toByteArray()); le32(16); le16(1); le16(1)
        le32(sampleRate); le32(sampleRate * 2); le16(2); le16(16)
        out.write("data".toByteArray()); le32(pcm.size)
        out.write(pcm)
        return out.toByteArray()
    }
}
