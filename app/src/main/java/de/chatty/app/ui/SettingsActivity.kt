package de.chatty.app.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import de.chatty.app.ChattyApp
import de.chatty.app.ChattyService
import de.chatty.app.ConversationStore
import de.chatty.app.Http
import de.chatty.app.LlmClient
import de.chatty.app.LlmException
import de.chatty.app.Prefs
import de.chatty.app.Preset
import de.chatty.app.Presets
import de.chatty.app.ProviderProfile
import de.chatty.app.WakeModel
import java.util.Locale

class SettingsActivity : Activity() {

    companion object {
        const val EXTRA_ADD_PROVIDER = "add_provider"
    }

    private val main = Handler(Looper.getMainLooper())
    private lateinit var body: LinearLayout
    private val assistant get() = ChattyApp.assistant

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.decorView.setBackgroundColor(C.BG)
        build()
        if (intent.getBooleanExtra(EXTRA_ADD_PROVIDER, false)) main.post { showAddProvider() }
    }

    override fun onResume() {
        super.onResume()
        if (::body.isInitialized) build()
    }

    private fun build() {
        val scroll = ScrollView(this)
        val outer = vertical(this).apply { setPadding(dp(20), dp(16), dp(20), dp(40)) }
        val top = horizontal(this)
        top.addView(iconButton("←", "Zurück") { finish() }.apply {
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
        })
        top.addView(text("Einstellungen", 24f, C.TEXT, bold = true), lp(0, WRAP, 1f).margins(l = dp(12)))
        outer.addView(top, lp())
        body = vertical(this)
        // Auf Tablets nicht über die ganze Breite ziehen
        val maxW = dp(820)
        val wrap = LinearLayout(this).apply { gravity = Gravity.CENTER_HORIZONTAL }
        wrap.addView(body, LinearLayout.LayoutParams(if (resources.displayMetrics.widthPixels > maxW + dp(40)) maxW else MATCH, WRAP))
        outer.addView(wrap, lp())
        scroll.addView(outer)
        setContentView(scroll)

        sectionProviders()
        sectionStt()
        sectionTts()
        sectionWake()
        sectionDisplay()
        sectionPersonality()
        sectionMemory()
        sectionSystem()
        sectionData()
        sectionInfo()
    }

    // ------------------------------------------------------------------
    // Bausteine
    // ------------------------------------------------------------------

    private fun card(title: String, subtitle: String? = null): LinearLayout {
        val c = vertical(this).apply {
            background = rounded(C.SURFACE, dpf(18f))
            setPadding(dp(18), dp(16), dp(18), dp(16))
        }
        c.addView(text(title, 18f, C.TEXT, bold = true))
        if (subtitle != null) c.addView(text(subtitle, 13f, C.MUTED), lp().margins(t = dp(2)))
        body.addView(c, lp().margins(t = dp(16)))
        return c
    }

    private fun LinearLayout.label(t: String, desc: String? = null) {
        addView(text(t, 15f, C.TEXT), lp().margins(t = dp(14)))
        if (desc != null) addView(text(desc, 12f, C.MUTED), lp().margins(t = dp(2)))
    }

    @SuppressLint("UseSwitchCompatOrMaterialCode")
    private fun LinearLayout.switchRow(t: String, desc: String?, value: Boolean, onChange: (Boolean) -> Unit) {
        val row = horizontal(this@SettingsActivity)
        val texts = vertical(this@SettingsActivity)
        texts.addView(text(t, 15f, C.TEXT))
        if (desc != null) texts.addView(text(desc, 12f, C.MUTED))
        row.addView(texts, lp(0, WRAP, 1f))
        val sw = Switch(this@SettingsActivity).apply {
            isChecked = value
            setOnCheckedChangeListener { _, b -> onChange(b) }
        }
        row.addView(sw)
        addView(row, lp().margins(t = dp(14)))
    }

    private fun LinearLayout.editRow(t: String, desc: String?, value: String, hint: String, multiline: Boolean = false, onChange: (String) -> Unit): EditText {
        label(t, desc)
        val e = input(value, hint, multiline)
        e.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) = onChange(s?.toString() ?: "")
        })
        addView(e, lp().margins(t = dp(6)))
        return e
    }

    private fun LinearLayout.choiceRow(t: String, desc: String?, options: List<Pair<String, String>>, current: String, onSelect: (String) -> Unit) {
        label(t, desc)
        val sp = Spinner(this@SettingsActivity, Spinner.MODE_DROPDOWN)
        val adapter = object : ArrayAdapter<String>(this@SettingsActivity, android.R.layout.simple_spinner_item, options.map { it.second }) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
                (super.getView(position, convertView, parent) as TextView).apply { setTextColor(C.TEXT); textSize = 15f }
            override fun getDropDownView(position: Int, convertView: View?, parent: ViewGroup): View =
                (super.getDropDownView(position, convertView, parent) as TextView).apply {
                    setTextColor(C.TEXT); setBackgroundColor(C.SURFACE2); setPadding(dp(14), dp(12), dp(14), dp(12))
                }
        }
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        sp.adapter = adapter
        sp.background = rounded(C.SURFACE2, dpf(10f))
        sp.setPopupBackgroundDrawable(rounded(C.SURFACE2, dpf(10f)))
        val idx = options.indexOfFirst { it.first == current }.coerceAtLeast(0)
        sp.setSelection(idx, false)
        sp.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                onSelect(options[position].first)
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        addView(sp, lp().margins(t = dp(6)))
    }

    private fun LinearLayout.sliderRow(t: String, min: Float, max: Float, step: Float, value: Float, format: (Float) -> String, onChange: (Float) -> Unit) {
        val head = horizontal(this@SettingsActivity)
        head.addView(text(t, 15f, C.TEXT), lp(0, WRAP, 1f))
        val v = text(format(value), 15f, C.ACCENT)
        head.addView(v)
        addView(head, lp().margins(t = dp(14)))
        val steps = ((max - min) / step).toInt()
        val sb = SeekBar(this@SettingsActivity).apply {
            this.max = steps
            progress = ((value - min) / step).toInt().coerceIn(0, steps)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, p: Int, fromUser: Boolean) {
                    val f = min + p * step
                    v.text = format(f)
                    if (fromUser) onChange(f)
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }
        addView(sb, lp().margins(t = dp(4)))
    }

    private fun LinearLayout.buttons(vararg items: Pair<String, () -> Unit>) {
        val row = horizontal(this@SettingsActivity)
        row.gravity = Gravity.START
        items.forEach { (label, action) ->
            row.addView(button(label, C.SURFACE2) { action() }, lp(WRAP, WRAP).margins(r = dp(8)))
        }
        val hs = android.widget.HorizontalScrollView(this@SettingsActivity).apply {
            isHorizontalScrollBarEnabled = false
            addView(row)
        }
        addView(hs, lp().margins(t = dp(12)))
    }

    private fun dialog() = AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)

    // ------------------------------------------------------------------
    // KI-Anbieter
    // ------------------------------------------------------------------

    private fun sectionProviders() {
        val c = card(
            "KI-Anbieter",
            "Chatty fragt die Anbieter in dieser Reihenfolge. Ist einer nicht erreichbar oder sein Limit erreicht, springt automatisch der nächste ein."
        )
        val list = Prefs.providers
        if (list.isEmpty()) {
            c.addView(text("Noch kein Anbieter eingerichtet. Empfehlung für den Start: Google Gemini (kostenlos) plus Groq (kostenlos, auch für die Spracherkennung).", 14f, C.WARN), lp().margins(t = dp(12)))
        }
        list.forEachIndexed { i, p ->
            val item = vertical(this).apply {
                background = rounded(C.SURFACE2, dpf(14f))
                setPadding(dp(14), dp(12), dp(14), dp(12))
            }
            val head = horizontal(this)
            val preset = Presets.byKey(p.presetKey)
            val badge = when {
                !p.enabled -> "aus"
                p.needsKey && p.apiKey.isNullOrBlank() -> "Schlüssel fehlt"
                preset?.free == true -> "kostenlos"
                else -> "kostenpflichtig"
            }
            val badgeColor = when (badge) {
                "kostenlos" -> C.SUCCESS
                "Schlüssel fehlt" -> C.WARN
                "aus" -> C.MUTED
                else -> C.ACCENT
            }
            head.addView(text("${i + 1}. ${p.name}", 16f, C.TEXT, bold = true), lp(0, WRAP, 1f))
            head.addView(text(badge, 12f, badgeColor).apply {
                background = rounded(Color.argb(40, Color.red(badgeColor), Color.green(badgeColor), Color.blue(badgeColor)), dpf(8f))
                setPadding(dp(8), dp(3), dp(8), dp(3))
            })
            item.addView(head)
            item.addView(text(p.model.ifBlank { "kein Modell gewählt" }, 13f, C.MUTED), lp().margins(t = dp(2)))
            val row = horizontal(this)
            row.addView(iconButton("↑", "Nach oben", 38) { move(i, -1) }.apply { (layoutParams as LinearLayout.LayoutParams).marginStart = 0 })
            row.addView(iconButton("↓", "Nach unten", 38) { move(i, 1) })
            row.addView(View(this), lp(0, 1, 1f))
            row.addView(button(if (p.enabled) "Deaktivieren" else "Aktivieren", C.SURFACE) {
                val all = Prefs.providers.toMutableList()
                all[i] = all[i].copy(enabled = !all[i].enabled)
                Prefs.providers = all
                build()
            }, lp(WRAP, WRAP).margins(r = dp(8)))
            row.addView(button("Bearbeiten", C.PRIMARY) { showEditProvider(p, isNew = false) })
            item.addView(row, lp().margins(t = dp(8)))
            c.addView(item, lp().margins(t = dp(10)))
        }
        c.buttons("＋ Anbieter hinzufügen" to { showAddProvider() })
        c.addView(
            text(
                "Wichtig: Ein ChatGPT-Plus- oder Claude-Pro-Abo lässt sich technisch nicht in fremden Apps nutzen. " +
                    "Für ChatGPT und Claude braucht man einen API-Schlüssel (Abrechnung pro Nutzung). Gemini, Groq, Mistral, OpenRouter (:free) und Ollama sind kostenlos nutzbar.",
                12f, C.MUTED
            ), lp().margins(t = dp(10))
        )
    }

    private fun move(i: Int, d: Int) {
        val all = Prefs.providers.toMutableList()
        val j = i + d
        if (j < 0 || j >= all.size) return
        val tmp = all[i]; all[i] = all[j]; all[j] = tmp
        Prefs.providers = all
        build()
    }

    private fun showAddProvider() {
        val presets = Presets.all
        val labels = presets.map { "${it.name}  –  ${if (it.free) "kostenlos" else "kostenpflichtig"}" }.toTypedArray()
        dialog().setTitle("Anbieter wählen")
            .setItems(labels) { _, which -> showEditProvider(Presets.create(presets[which]), isNew = true) }
            .setNegativeButton("Abbrechen", null)
            .show()
    }

    private fun showEditProvider(p: ProviderProfile, isNew: Boolean) {
        val preset: Preset? = Presets.byKey(p.presetKey)
        val v = vertical(this).apply { setPadding(dp(20), dp(8), dp(20), dp(8)) }
        if (preset != null) v.addView(text(preset.note, 13f, C.MUTED), lp().margins(t = dp(4)))

        v.addView(text("Name", 13f, C.MUTED), lp().margins(t = dp(12)))
        val name = input(p.name, "Name")
        v.addView(name, lp())

        var type = p.type
        if (p.presetKey == "custom") {
            v.addView(text("Schnittstelle", 13f, C.MUTED), lp().margins(t = dp(12)))
            val typeRow = horizontal(this)
            val bOpen = button("OpenAI-kompatibel", if (type == "openai") C.PRIMARY else C.SURFACE2) {}
            val bAnt = button("Anthropic", if (type == "anthropic") C.PRIMARY else C.SURFACE2) {}
            bOpen.setOnClickListener { type = "openai"; bOpen.background = ripple(rounded(C.PRIMARY, dpf(12f))); bAnt.background = ripple(rounded(C.SURFACE2, dpf(12f))) }
            bAnt.setOnClickListener { type = "anthropic"; bAnt.background = ripple(rounded(C.PRIMARY, dpf(12f))); bOpen.background = ripple(rounded(C.SURFACE2, dpf(12f))) }
            typeRow.addView(bOpen, lp(WRAP, WRAP).margins(r = dp(8)))
            typeRow.addView(bAnt)
            v.addView(typeRow)
        }

        v.addView(text("Adresse (Base-URL)", 13f, C.MUTED), lp().margins(t = dp(12)))
        val url = input(p.baseUrl, "https://…")
        v.addView(url, lp())

        v.addView(text("API-Schlüssel", 13f, C.MUTED), lp().margins(t = dp(12)))
        val originalKey = p.apiKey
        val hasKey = !originalKey.isNullOrBlank()
        val key = input("", if (hasKey) "gespeichert – leer lassen zum Behalten" else if (preset?.needsKey == false) "nicht nötig" else "Schlüssel einfügen", password = true)
        v.addView(key, lp())
        if (preset?.keyUrl != null) {
            v.addView(button("Kostenlosen Schlüssel holen ↗", C.SURFACE2) {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(preset.keyUrl)))
            }, lp(WRAP, WRAP).margins(t = dp(6)))
        }

        v.addView(text("Modell", 13f, C.MUTED), lp().margins(t = dp(12)))
        val modelRow = horizontal(this)
        val model = input(p.model, "Modellname")
        modelRow.addView(model, lp(0, WRAP, 1f))
        v.addView(modelRow, lp())

        val result = text("", 13f, C.MUTED)

        fun current(): ProviderProfile = p.copy(
            name = name.text.toString().trim().ifBlank { p.name },
            type = type,
            baseUrl = url.text.toString().trim(),
            model = model.text.toString().trim(),
        )

        fun withTempKey(block: (ProviderProfile) -> Unit) {
            val cur = current()
            val k = key.text.toString().trim()
            if (k.isNotEmpty()) cur.setApiKey(k)
            block(cur)
        }

        val actions = horizontal(this)
        actions.addView(button("Modelle laden", C.SURFACE2) {
            result.setTextColor(C.MUTED); result.text = "Lade Modelle …"
            withTempKey { cur ->
                Thread {
                    try {
                        val models = LlmClient.listModels(cur)
                        main.post {
                            result.text = "${models.size} Modelle gefunden"
                            if (models.isNotEmpty()) {
                                dialog().setTitle("Modell wählen").setItems(models.toTypedArray()) { _, w -> model.setText(models[w]) }.show()
                            }
                        }
                    } catch (e: LlmException) {
                        main.post { result.setTextColor(C.DANGER); result.text = Http.friendlyError(e.code, e.message ?: "") }
                    } catch (e: Exception) {
                        main.post { result.setTextColor(C.DANGER); result.text = "Fehler: ${e.message}" }
                    }
                }.start()
            }
        }, lp(WRAP, WRAP).margins(r = dp(8)))
        actions.addView(button("Testen", C.SURFACE2) {
            result.setTextColor(C.MUTED); result.text = "Teste …"
            withTempKey { cur ->
                Thread {
                    try {
                        val r = LlmClient.test(cur)
                        main.post { result.setTextColor(C.SUCCESS); result.text = "Funktioniert: ${r.take(120)}" }
                    } catch (e: LlmException) {
                        main.post { result.setTextColor(C.DANGER); result.text = Http.friendlyError(e.code, e.message ?: "") }
                    }
                }.start()
            }
        })
        v.addView(actions, lp().margins(t = dp(10)))
        v.addView(result, lp().margins(t = dp(6)))

        val scroll = ScrollView(this).apply { addView(v) }
        val b = dialog().setTitle(if (isNew) "Neuer Anbieter: ${p.name}" else p.name)
            .setView(scroll)
            .setPositiveButton("Speichern") { _, _ ->
                val cur = current()
                val k = key.text.toString().trim()
                if (k.isNotEmpty()) cur.setApiKey(k)
                val all = Prefs.providers.toMutableList()
                val idx = all.indexOfFirst { it.id == cur.id }
                if (idx >= 0) all[idx] = cur else all.add(cur)
                Prefs.providers = all
                // Groq automatisch für die Spracherkennung verwenden
                if (Prefs.sttProfileId.isBlank() && Presets.byKey(cur.presetKey)?.whisperModel != null && !cur.apiKey.isNullOrBlank()) {
                    Prefs.sttProfileId = cur.id
                }
                build()
            }
            .setNegativeButton("Abbrechen") { _, _ ->
                p.setApiKey(if (isNew) null else originalKey)
            }
            .setOnCancelListener { p.setApiKey(if (isNew) null else originalKey) }
        if (!isNew) {
            b.setNeutralButton("Löschen") { _, _ ->
                Prefs.providers = Prefs.providers.filter { it.id != p.id }
                p.setApiKey(null)
                if (Prefs.sttProfileId == p.id) Prefs.sttProfileId = ""
                build()
            }
        }
        b.show()
    }

    // ------------------------------------------------------------------
    // Spracherkennung
    // ------------------------------------------------------------------

    private fun sectionStt() {
        val c = card("Spracherkennung", "Wie Chatty deine gesprochene Frage in Text umwandelt.")
        c.choiceRow(
            "Verfahren", null,
            listOf(
                "whisper" to "Whisper – erkennt jede Sprache automatisch (Groq kostenlos)",
                "android" to "Google-Spracherkennung des Tablets (kostenlos, feste Sprache)",
            ),
            Prefs.sttEngine
        ) { if (it != Prefs.sttEngine) { Prefs.sttEngine = it; build() } }

        if (Prefs.sttEngine == "whisper") {
            val profiles = Prefs.providers.filter { it.type == "openai" }
            val opts = listOf("" to "Automatisch (Groq oder OpenAI)") + profiles.map { it.id to it.name }
            c.choiceRow("Anbieter für Whisper", "Groq ist kostenlos. Auch OpenAI oder ein eigener Whisper-Server (z. B. Speaches) funktionieren.", opts, Prefs.sttProfileId) { Prefs.sttProfileId = it }
            c.editRow("Whisper-Modell", "Leer lassen für das Standardmodell des Anbieters (Groq: whisper-large-v3-turbo).", Prefs.sttModel, "Standard") { Prefs.sttModel = it }
        } else {
            val langs = listOf(
                "de-DE" to "Deutsch", "en-US" to "Englisch (USA)", "en-GB" to "Englisch (UK)",
                "ar-SA" to "Arabisch", "tr-TR" to "Türkisch", "fr-FR" to "Französisch", "es-ES" to "Spanisch",
            )
            c.choiceRow("Sprache", "Die Google-Spracherkennung versteht immer nur eine eingestellte Sprache.", langs, Prefs.androidSttLang) { Prefs.androidSttLang = it }
        }
        c.sliderRow("Pause bis Frage zu Ende ist", 0.5f, 3.0f, 0.1f, Prefs.endSilenceMs / 1000f, { String.format(Locale.GERMANY, "%.1f s", it) }) {
            Prefs.endSilenceMs = (it * 1000).toInt()
        }
    }

    // ------------------------------------------------------------------
    // Sprachausgabe
    // ------------------------------------------------------------------

    private fun sectionTts() {
        val c = card("Sprachausgabe", "Wie Chatty antwortet. Die Sprache wird automatisch an die Antwort angepasst.")
        c.choiceRow(
            "Stimme", null,
            listOf("android" to "Android-Stimme (kostenlos)", "cloud" to "Cloud-Stimme (OpenAI-kompatibel, meist kostenpflichtig)"),
            Prefs.ttsEngine
        ) { if (it != Prefs.ttsEngine) { Prefs.ttsEngine = it; build() } }
        if (Prefs.ttsEngine == "cloud") {
            val profiles = Prefs.providers.filter { it.type == "openai" }
            c.choiceRow("Anbieter", null, listOf("" to "– bitte wählen –") + profiles.map { it.id to it.name }, Prefs.ttsCloudProfileId) { Prefs.ttsCloudProfileId = it }
            c.editRow("Modell", null, Prefs.ttsCloudModel, "gpt-4o-mini-tts") { Prefs.ttsCloudModel = it }
            c.editRow("Stimme", "OpenAI z. B.: nova, alloy, shimmer, echo, onyx, coral", Prefs.ttsCloudVoice, "nova") { Prefs.ttsCloudVoice = it }
        }
        c.sliderRow("Sprechtempo", 0.5f, 2.0f, 0.05f, Prefs.ttsRate, { String.format(Locale.GERMANY, "%.2fx", it) }) {
            Prefs.ttsRate = it; assistant.speaker.applyVoiceSettings()
        }
        c.sliderRow("Tonhöhe", 0.5f, 2.0f, 0.05f, Prefs.ttsPitch, { String.format(Locale.GERMANY, "%.2f", it) }) {
            Prefs.ttsPitch = it; assistant.speaker.applyVoiceSettings()
        }
        if (Prefs.ttsEngine != "cloud") {
            c.label("Stimme je Sprache", "Antippen, Stimmen probehören und die schönste übernehmen. Weitere Stimmen (weiblich/männlich) gibt es über „Stimmen installieren“.")
            val names = listOf("de" to "Deutsch", "en" to "Englisch", "ar" to "Arabisch", "tr" to "Türkisch")
            names.forEach { (lang, label) ->
                val cur = Prefs.voiceFor(lang)
                val curLabel = if (cur.isBlank()) "automatisch" else assistant.speaker.voicesFor(lang).firstOrNull { it.name == cur }?.let { assistant.speaker.describe(it) } ?: "automatisch"
                c.buttons("$label: $curLabel" to { pickVoice(lang, label) })
            }
        }
        c.buttons(
            "▶ Deutsch" to { assistant.sayInfo("Hallo! So klinge ich auf Deutsch. Wie kann ich dir helfen?", "de", "Test") },
            "▶ English" to { assistant.sayInfo("Hi! This is how I sound in English. How can I help you?", "en", "Test") },
            "▶ العربية" to { assistant.sayInfo("مرحبا! هكذا يبدو صوتي باللغة العربية. كيف يمكنني مساعدتك؟", "ar", "Test") },
            "▶ Türkçe" to { assistant.sayInfo("Merhaba! Türkçe sesim böyle. Sana nasıl yardımcı olabilirim?", "tr", "Test") },
        )
        val missing = assistant.speaker.missingLanguages
        if (missing.isNotEmpty()) {
            c.addView(text("Fehlende Stimmen: ${missing.joinToString()}. Bitte in den Sprachausgabe-Einstellungen (Google-Sprachausgabe → Sprachdaten installieren) nachladen.", 13f, C.WARN), lp().margins(t = dp(10)))
        }
        c.buttons(
            "Stimmen installieren / wählen" to {
                try {
                    startActivity(Intent("com.android.settings.TTS_SETTINGS"))
                } catch (_: Exception) {
                    toast("Bitte in den Android-Einstellungen nach „Sprachausgabe“ suchen.")
                }
            },
            "Stimmen neu prüfen" to { assistant.speaker.initTts(); main.postDelayed({ build() }, 1500) },
        )
    }

    private val samples = mapOf(
        "de" to "Hallo! So klinge ich auf Deutsch. Wie kann ich dir helfen?",
        "en" to "Hi! This is how I sound in English. How can I help you?",
        "ar" to "مرحبا! هكذا يبدو صوتي باللغة العربية. كيف يمكنني مساعدتك؟",
        "tr" to "Merhaba! Türkçe sesim böyle. Sana nasıl yardımcı olabilirim?",
    )

    private fun pickVoice(lang: String, label: String) {
        val sp = assistant.speaker
        val voices = sp.voicesFor(lang)
        if (voices.isEmpty()) {
            toast("Für $label ist keine Stimme installiert. Bitte über „Stimmen installieren“ nachladen.")
            return
        }
        val items = listOf("Automatisch (beste Stimme)") + voices.mapIndexed { i, v -> "${i + 1}. ${sp.describe(v)}" }
        val current = Prefs.voiceFor(lang)
        var chosen = voices.indexOfFirst { it.name == current } + 1
        dialog().setTitle("Stimme für $label")
            .setSingleChoiceItems(items.toTypedArray(), chosen) { _, w ->
                chosen = w
                if (w > 0) sp.preview(voices[w - 1].name, lang, samples[lang] ?: "Hallo")
            }
            .setPositiveButton("Übernehmen") { _, _ ->
                Prefs.setVoiceFor(lang, if (chosen <= 0) "" else voices[chosen - 1].name)
                sp.resetVoice()
                build()
            }
            .setNeutralButton("Stimmen installieren") { _, _ ->
                try {
                    startActivity(Intent("com.android.settings.TTS_SETTINGS"))
                } catch (_: Exception) {
                }
            }
            .setNegativeButton("Abbrechen") { _, _ -> sp.resetVoice() }
            .show()
    }

    // ------------------------------------------------------------------
    // Aktivierung
    // ------------------------------------------------------------------

    private fun sectionWake() {
        val c = card("Aktivierung", "Das Aktivierungswort wird komplett offline auf dem Tablet erkannt. Erst danach wird etwas ins Internet geschickt.")
        val ready = WakeModel.isReady(this)
        c.addView(text(if (ready) "✓ Offline-Modell installiert" else "✗ Offline-Modell fehlt", 14f, if (ready) C.SUCCESS else C.WARN), lp().margins(t = dp(10)))
        c.switchRow("Auf „Chatty“ hören", "Ausschalten = nur noch per Antippen", Prefs.listeningEnabled) { assistant.setListening(it) }
        c.editRow(
            "Aktivierungswörter",
            "Kommagetrennt. Die Offline-Erkennung kennt englische Wörter: „chatty“ klingt wie „Tschatti“. Andere Ideen: computer, jarvis, buddy.",
            Prefs.wakeWords.joinToString(", "), "chatty, hey chatty"
        ) {
            val list = it.split(",").map { w -> w.trim().lowercase() }.filter { w -> w.isNotEmpty() }
            if (list.isNotEmpty()) {
                Prefs.wakeWords = list
                main.removeCallbacksAndMessages("wake")
                main.postAtTime({ assistant.reloadWakeWords() }, "wake", android.os.SystemClock.uptimeMillis() + 1200)
            }
        }
        c.choiceRow(
            "Empfindlichkeit", null,
            listOf("0" to "Hoch – reagiert sofort, ohne Prüfung", "1" to "Mittel – mit Fernseh-Schutz (empfohlen)", "2" to "Niedrig – mit Fernseh-Schutz, nur bei deutlicher Stimme"),
            Prefs.wakeSensitivity.toString()
        ) { Prefs.wakeSensitivity = it.toInt() }
        c.sliderRow("Nachfragen ohne Aktivierungswort", 0f, 20f, 1f, Prefs.followUpSeconds.toFloat(), { if (it < 1f) "aus" else "${it.toInt()} s" }) {
            Prefs.followUpSeconds = it.toInt()
        }
        c.switchRow("Fernseh-Schutz", "Prüft das Aktivierungswort ein zweites Mal mit vollem Wortschatz. Verhindert, dass Chatty bei Fernsehen oder Gesprächen anspringt (gilt bei Empfindlichkeit mittel und niedrig).", Prefs.wakeVerify) { Prefs.wakeVerify = it }
        c.switchRow("Unterbrechen", "Während Chatty spricht, „Chatty“ sagen, um sie zu unterbrechen", Prefs.bargeIn) { Prefs.bargeIn = it }
        c.switchRow("Signaltöne", "Kurzer Ton, wenn Chatty zuhört", Prefs.sounds) { Prefs.sounds = it }
        c.buttons("Offline-Modell neu laden" to {
            WakeModel.dir(this).deleteRecursively()
            assistant.downloadWakeModel()
            toast("Download gestartet")
        })
    }

    // ------------------------------------------------------------------
    // Anzeige: schwebender Kreis und Ruhe-App
    // ------------------------------------------------------------------

    private fun sectionDisplay() {
        val c = card("Anzeige", "Wenn du „Chatty“ rufst, erscheint ein animierter Kreis über der gerade geöffneten App – wie bei Siri.")
        val allowed = Settings.canDrawOverlays(this)
        c.addView(
            text(if (allowed) "✓ Darf über anderen Apps erscheinen" else "✗ Erlaubnis „Über anderen Apps einblenden“ fehlt", 14f, if (allowed) C.SUCCESS else C.WARN),
            lp().margins(t = dp(10))
        )
        if (!allowed) c.buttons("Erlaubnis erteilen" to {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        })
        c.switchRow("Schwebender Kreis", "Kreis und Antwort über anderen Apps einblenden", Prefs.overlayEnabled) { Prefs.overlayEnabled = it }
        c.switchRow("Bildschirm einschalten", "Schaltet den Bildschirm ein, wenn Chatty gerufen wird", Prefs.wakeScreen) { Prefs.wakeScreen = it }
        c.choiceRow(
            "Nach dem Gespräch anzeigen", null,
            listOf(
                "previous" to "Die zuvor geöffnete App",
                "app" to "Eine bestimmte App",
                "dashboard" to "Chatty-Startbildschirm mit Uhr",
            ),
            Prefs.idleTarget
        ) { if (it != Prefs.idleTarget) { Prefs.idleTarget = it; build() } }
        if (Prefs.idleTarget == "app") {
            c.label("Ruhe-App", "Diese App wird nach jedem Gespräch und nach einem Neustart angezeigt.")
            c.buttons((if (Prefs.idleAppLabel.isBlank()) "App auswählen …" else "${Prefs.idleAppLabel} – ändern") to { pickIdleApp() })
        }
    }

    private fun pickIdleApp() {
        val pm = packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(launcher, 0)
            .filter { it.activityInfo.packageName != packageName }
            .map { Pair(it.loadLabel(pm).toString(), it.activityInfo.packageName) }
            .distinctBy { it.second }
            .sortedBy { it.first.lowercase() }
        if (apps.isEmpty()) {
            toast("Keine Apps gefunden"); return
        }
        dialog().setTitle("Ruhe-App wählen")
            .setItems(apps.map { it.first }.toTypedArray()) { _, w ->
                Prefs.idleAppLabel = apps[w].first
                Prefs.idleAppPackage = apps[w].second
                build()
            }
            .setNegativeButton("Abbrechen", null)
            .show()
    }

    // ------------------------------------------------------------------
    // Persönlichkeit
    // ------------------------------------------------------------------

    private fun sectionPersonality() {
        val c = card("Persönlichkeit")
        c.editRow("Dein Name", "Damit Chatty dich ansprechen kann", Prefs.userName, "z. B. Özkan") { Prefs.userName = it }
        c.editRow("Wohnort", "Für Wetter und Fragen in der Nähe, z. B. „Köln“ oder „Izmir, Türkei“", Prefs.homeCity, "z. B. Köln") { Prefs.homeCity = it }
        c.switchRow("Schnelle Antworten", "Die KI denkt kürzer nach und antwortet dadurch deutlich schneller. Ausschalten nur für sehr knifflige Fragen.", Prefs.fastAnswers) { Prefs.fastAnswers = it }
        c.switchRow("Im Internet nachsehen", "Live-Wetter (Open-Meteo), Websuche und Nachrichten – kostenlos, ohne Schlüssel", Prefs.webAccess) { Prefs.webAccess = it }
        c.editRow("Charakter und Verhalten", "Freier Text, z. B. „Sprich mich mit Du an, sei witzig, antworte wie ein Freund.“", Prefs.personality, "", multiline = true) { Prefs.personality = it }
        c.choiceRow(
            "Antwortlänge", null,
            listOf("0" to "Sehr kurz", "1" to "Normal", "2" to "Ausführlich"),
            Prefs.answerLength.toString()
        ) { Prefs.answerLength = it.toInt() }
        c.sliderRow("Gesprächsgedächtnis (Nachrichten)", 2f, 60f, 2f, Prefs.historyLimit.toFloat(), { "${it.toInt()}" }) {
            Prefs.historyLimit = it.toInt()
        }
    }

    // ------------------------------------------------------------------
    // Langzeit-Gedächtnis
    // ------------------------------------------------------------------

    private fun sectionMemory() {
        val c = card("Gedächtnis", "Dinge, die Chatty sich dauerhaft merkt. Sag einfach „Chatty, merk dir …“.")
        val mem = Prefs.memories
        if (mem.isEmpty()) c.addView(text("Noch nichts gemerkt.", 14f, C.MUTED), lp().margins(t = dp(10)))
        mem.forEachIndexed { i, m ->
            val row = horizontal(this)
            row.addView(text("• $m", 14f, C.TEXT), lp(0, WRAP, 1f))
            row.addView(iconButton("✕", "Löschen", 34) {
                Prefs.memories = Prefs.memories.filterIndexed { j, _ -> j != i }
                build()
            })
            c.addView(row, lp().margins(t = dp(8)))
        }
        val add = input("", "Neuen Eintrag hinzufügen …")
        c.addView(add, lp().margins(t = dp(12)))
        c.buttons("Hinzufügen" to {
            val t = add.text.toString().trim()
            if (t.isNotEmpty()) {
                Prefs.memories = Prefs.memories + t
                build()
            }
        })
    }

    // ------------------------------------------------------------------
    // System
    // ------------------------------------------------------------------

    @SuppressLint("BatteryLife")
    private fun sectionSystem() {
        val c = card("Tablet und Hintergrundbetrieb")
        c.switchRow("Beim Einschalten starten", "Chatty startet nach einem Neustart automatisch", Prefs.startOnBoot) { Prefs.startOnBoot = it }
        c.switchRow("Bildschirm anlassen", "Solange Chatty geöffnet ist (ideal am Ladekabel)", Prefs.keepScreenOn) { Prefs.keepScreenOn = it }
        c.switchRow("Uhr anzeigen", null, Prefs.showClock) { Prefs.showClock = it }
        c.switchRow("Wach halten", "Verhindert, dass das Tablet Chatty im Ruhezustand einschläfert (empfohlen am Strom)", Prefs.useWakeLock) { Prefs.useWakeLock = it }
        c.buttons(
            "Akku-Optimierung aus" to {
                try {
                    startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
                } catch (_: Exception) {
                    startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                }
            },
            "Autostart / Überlagern erlauben" to {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            },
            "Als Standard-Assistent" to {
                try {
                    startActivity(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS))
                } catch (_: Exception) {
                    startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
                }
            },
        )
        c.addView(
            text(
                "Samsung, Xiaomi & Co. beenden Hintergrund-Apps teils trotzdem. Dann zusätzlich in den Akku-Einstellungen des Tablets Chatty als „Nicht einschränken“ bzw. „Autostart“ markieren." +
                    if (Build.VERSION.SDK_INT >= 34) " Ab Android 14 braucht der Autostart die Erlaubnis „Über anderen Apps einblenden“." else "",
                12f, C.MUTED
            ), lp().margins(t = dp(10))
        )
        c.buttons(
            (if (ChattyService.isRunning) "Chatty beenden" else "Chatty starten") to {
                if (ChattyService.isRunning) ChattyService.stop(this) else {
                    Prefs.serviceWanted = true; ChattyService.start(this)
                }
                main.postDelayed({ build() }, 500)
            },
        )
    }

    private fun sectionData() {
        val c = card("Daten")
        c.buttons(
            "Alle Gespräche löschen" to {
                dialog().setTitle("Alle Gespräche löschen?")
                    .setPositiveButton("Löschen") { _, _ ->
                        ConversationStore.deleteAll(this)
                        assistant.newConversation()
                        toast("Gelöscht")
                    }
                    .setNegativeButton("Abbrechen", null).show()
            },
            "Gedächtnis löschen" to {
                dialog().setTitle("Alles Gemerkte löschen?")
                    .setPositiveButton("Löschen") { _, _ -> Prefs.memories = emptyList(); build() }
                    .setNegativeButton("Abbrechen", null).show()
            },
        )
    }

    private fun sectionInfo() {
        val c = card("Über Chatty")
        val version = try {
            packageManager.getPackageInfo(packageName, 0).versionName
        } catch (_: Exception) {
            "?"
        }
        c.addView(
            text(
                "Version $version\n\n" +
                    "Datenschutz: Das Mikrofon wird nur auf dem Tablet ausgewertet, bis das Aktivierungswort fällt. " +
                    "Erst dann wird die Frage an die gewählten Dienste (Spracherkennung und KI) gesendet. " +
                    "Gespräche und Schlüssel bleiben auf dem Tablet, Schlüssel werden verschlüsselt gespeichert.\n\n" +
                    "Offline-Wake-Word: Vosk (Apache 2.0).",
                13f, C.MUTED
            ), lp().margins(t = dp(8))
        )
    }
}
