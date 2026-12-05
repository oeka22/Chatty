package de.chatty.app

/** Hilfen, um gestreamten KI-Text in vorlesbare Sätze zu zerlegen. */
object SpeechText {

    /** Entfernt Markdown, Links und Emojis, damit die Sprachausgabe nichts Seltsames vorliest. */
    fun clean(s: String): String {
        var t = s
        t = t.replace(Regex("\\[([^\\]]+)]\\((?:[^)]+)\\)"), "$1")
        t = t.replace(Regex("https?://\\S+"), "")
        t = t.replace(Regex("(?m)^\\s*[-*•]\\s+"), "")
        t = t.replace(Regex("(?m)^\\s*#{1,6}\\s*"), "")
        t = t.replace("**", "").replace("__", "").replace("`", "").replace("*", "")
        t = t.replace(Regex("[\\x{1F000}-\\x{1FAFF}\\x{2600}-\\x{27BF}\\x{FE0F}\\x{200D}]"), "")
        t = t.replace(Regex("[ \\t]+"), " ")
        return t.trim()
    }

    /** Einfache Spracherkennung als Rückfall, falls die KI kein Sprachkennzeichen liefert. */
    fun guessLang(s: String, fallback: String): String {
        if (s.isBlank()) return fallback
        var arabic = 0
        var letters = 0
        for (ch in s) {
            if (ch.isLetter()) {
                letters++
                if (ch in '؀'..'ۿ' || ch in 'ݐ'..'ݿ' || ch in 'ﭐ'..'﷿' || ch in 'ﹰ'..'﻿') arabic++
            }
        }
        if (letters > 0 && arabic * 2 > letters) return "ar"
        val l = " " + s.lowercase().replace(Regex("[^\\p{L} ]"), " ") + " "
        if (Regex("[ğışİ]").containsMatchIn(s) || listOf(" bir ", " ve ", " bu ", " için ", " ne ", " değil ", " evet ", " merhaba ", " nasıl ", " çok ").count { l.contains(it) } >= 2) return "tr"
        val de = listOf(" der ", " die ", " das ", " und ", " ist ", " nicht ", " ich ", " du ", " ein ", " eine ", " es ", " mit ", " auf ", " für ").count { l.contains(it) }
        val en = listOf(" the ", " and ", " is ", " you ", " not ", " are ", " with ", " for ", " this ", " that ", " it ", " of ").count { l.contains(it) }
        if (Regex("[äöüß]").containsMatchIn(s.lowercase()) && de >= en) return "de"
        if (de > en) return "de"
        if (en > de) return "en"
        return fallback
    }

    /**
     * Sammelt Text-Häppchen und gibt fertige Sätze heraus.
     * Erkennt dabei Steuerbefehle der Form [[...]] und entfernt sie aus dem gesprochenen Text.
     */
    class Chunker(
        private val onSentence: (String) -> Unit,
        private val onDirective: (String) -> Unit,
    ) {
        private val pending = StringBuilder()
        private val visible = StringBuilder()
        private var firstSentence = true

        /** Der für den Bildschirm bereinigte Gesamttext (ohne Steuerbefehle). */
        val displayText: String get() = visible.toString().trim()

        fun add(delta: String) {
            pending.append(delta)
            drain(false)
        }

        fun finish() = drain(true)

        private fun drain(final: Boolean) {
            while (true) {
                val s = pending.toString()
                val open = s.indexOf("[[")
                if (open < 0) {
                    val safeEnd = if (!final && s.endsWith("[")) s.length - 1 else s.length
                    val consumed = emitComplete(s.substring(0, safeEnd), final)
                    pending.delete(0, consumed)
                    return
                }
                if (open > 0) {
                    emitComplete(s.substring(0, open), true)
                    pending.delete(0, open)
                    continue
                }
                val close = s.indexOf("]]")
                if (close < 0) {
                    if (final) pending.setLength(0)
                    return
                }
                val directive = s.substring(2, close).trim()
                pending.delete(0, close + 2)
                if (directive.isNotEmpty()) onDirective(directive)
            }
        }

        /** Gibt vollständige Sätze aus und liefert die Anzahl verbrauchter Zeichen. */
        private fun emitComplete(text: String, flush: Boolean): Int {
            var start = 0
            for (i in text.indices) {
                val c = text[i]
                val isEnd = c == '.' || c == '!' || c == '?' || c == '؟' || c == '\n' || c == '。' || c == ';' || c == ':'
                if (!isEnd) continue
                val next = if (i + 1 < text.length) text[i + 1] else continue
                if (!next.isWhitespace()) continue
                val minLen = if (firstSentence) 12 else 30
                if (i + 1 - start >= minLen || c == '\n') {
                    emit(text.substring(start, i + 1))
                    start = i + 1
                }
            }
            if (flush) {
                emit(text.substring(start))
                return text.length
            }
            return start
        }

        private fun emit(raw: String) {
            if (raw.isEmpty()) return
            visible.append(raw)
            val c = clean(raw)
            if (c.isNotBlank() && c.any { it.isLetterOrDigit() }) {
                firstSentence = false
                onSentence(c)
            }
        }
    }
}
