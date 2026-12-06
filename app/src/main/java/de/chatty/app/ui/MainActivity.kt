package de.chatty.app.ui

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import de.chatty.app.Assistant
import de.chatty.app.ChattyApp
import de.chatty.app.ChattyService
import de.chatty.app.Message
import de.chatty.app.Prefs
import de.chatty.app.Presets
import de.chatty.app.State
import de.chatty.app.WakeModel

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity(), Assistant.Listener {

    companion object {
        const val EXTRA_FROM_BOOT = "from_boot"
        private const val REQ_PERMS = 10

        /** Ist das Chatty-Dashboard gerade sichtbar? Dann braucht es keinen schwebenden Kreis. */
        @Volatile var visible = false
            private set
    }

    private val assistant get() = ChattyApp.assistant
    private val main = Handler(Looper.getMainLooper())

    private lateinit var orb: OrbView
    private lateinit var status: TextView
    private lateinit var userLine: TextView
    private lateinit var clock: TextView
    private lateinit var dateView: TextView
    private lateinit var chatScroll: ScrollView
    private lateinit var chatList: LinearLayout
    private lateinit var liveBubble: TextView
    private lateinit var timersRow: LinearLayout
    private lateinit var timersScroll: HorizontalScrollView
    private lateinit var setupCard: LinearLayout
    private lateinit var pauseBtn: TextView
    private lateinit var providerChip: TextView
    private lateinit var input: EditText
    private var modelProgress: ProgressBar? = null
    private var modelProgressText: TextView? = null
    private var wakeDownloadPct = -2

    private val clockTick = object : Runnable {
        override fun run() {
            updateClock()
            main.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.decorView.setBackgroundColor(C.BG)
        buildUi()
        requestNeededPermissions()
        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(i: Intent?) {
        if (i?.getBooleanExtra(EXTRA_FROM_BOOT, false) == true) {
            i.removeExtra(EXTRA_FROM_BOOT)
            // Nach dem Neustart: Dienst starten, dann zur gewählten Ansicht wechseln
            main.postDelayed({
                when (Prefs.idleTarget) {
                    "app" -> if (!OverlayController.openIdleApp(this)) moveTaskToBack(true)
                    "previous" -> moveTaskToBack(true)
                }
            }, 2500)
            return
        }
        val a = i?.action
        if (a == Intent.ACTION_ASSIST || a == Intent.ACTION_VOICE_COMMAND) {
            main.postDelayed({ if (assistant.running) assistant.manualTrigger() }, 600)
        }
    }

    override fun onResume() {
        super.onResume()
        visible = true
        applyWindowFlags()
        assistant.addListener(this)
        ensureServiceRunning()
        refreshAll()
        main.post(clockTick)
        if (!WakeModel.isReady(this) && !WakeModel.downloading && hasMic()) {
            assistant.downloadWakeModel()
        }
    }

    override fun onPause() {
        super.onPause()
        visible = false
        assistant.removeListener(this)
        main.removeCallbacks(clockTick)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        buildUi()
        refreshAll()
    }

    private fun applyWindowFlags() {
        if (Prefs.keepScreenOn) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun hasMic() = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun ensureServiceRunning() {
        if (hasMic() && Prefs.serviceWanted && !ChattyService.isRunning) ChattyService.start(this)
    }

    private fun requestNeededPermissions() {
        val needed = mutableListOf<String>()
        if (!hasMic()) needed.add(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (needed.isNotEmpty()) requestPermissions(needed.toTypedArray(), REQ_PERMS)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (hasMic()) {
            Prefs.serviceWanted = true
            ensureServiceRunning()
            if (!WakeModel.isReady(this)) assistant.downloadWakeModel()
        }
        refreshSetup()
    }

    // ------------------------------------------------------------------
    // Aufbau der Oberfläche
    // ------------------------------------------------------------------

    @SuppressLint("ClickableViewAccessibility")
    private fun buildUi() {
        val landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val root = FrameLayout(this)
        root.background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(C.BG2, C.BG, Color.parseColor("#0A0B18")))

        val content = if (landscape) horizontal(this) else vertical(this)
        content.setPadding(dp(20), dp(16), dp(20), dp(16))
        if (landscape) content.gravity = Gravity.TOP

        // ---------- Linke Seite / oberer Teil ----------
        val left = vertical(this).apply { gravity = Gravity.CENTER_HORIZONTAL }

        val top = horizontal(this)
        val title = text("Chatty", 26f, C.TEXT, bold = true)
        providerChip = text("", 12f, C.MUTED).apply {
            background = rounded(C.SURFACE2, dpf(10f))
            setPadding(dp(10), dp(4), dp(10), dp(4))
        }
        top.addView(title)
        top.addView(View(this), lp(0, 1, 1f))
        top.addView(providerChip, lp(WRAP, WRAP).margins(r = dp(4)))
        if (!landscape) addActionButtons(top)
        left.addView(top, lp())

        setupCard = vertical(this).apply {
            background = rounded(C.SURFACE, dpf(16f), dp(1), Color.parseColor("#33FBBF24"))
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        left.addView(setupCard, lp().margins(t = dp(12)))

        clock = text("", if (landscape) 64f else 44f, C.TEXT).apply {
            gravity = Gravity.CENTER
            typeface = android.graphics.Typeface.create("sans-serif-light", android.graphics.Typeface.NORMAL)
        }
        dateView = text("", 15f, C.MUTED).apply { gravity = Gravity.CENTER }
        left.addView(clock, lp().margins(t = dp(if (landscape) 8 else 4)))
        left.addView(dateView, lp())

        orb = OrbView(this).apply {
            isClickable = true
            contentDescription = "Antippen zum Sprechen"
            setOnClickListener { assistant.manualTrigger() }
            setOnLongClickListener { assistant.stopAll(); true }
        }
        val orbSize = if (landscape) dp(300) else dp(230)
        left.addView(orb, lp(orbSize, orbSize).margins(t = dp(4)).apply { gravity = Gravity.CENTER_HORIZONTAL })

        status = text("", 18f, C.TEXT).apply { gravity = Gravity.CENTER }
        userLine = text("", 15f, C.ACCENT).apply {
            gravity = Gravity.CENTER
            maxLines = 3
        }
        left.addView(status, lp())
        left.addView(userLine, lp().margins(t = dp(4)))

        timersRow = horizontal(this)
        timersScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(timersRow)
        }
        left.addView(timersScroll, lp(WRAP, WRAP).margins(t = dp(10)).apply { gravity = Gravity.CENTER_HORIZONTAL })

        // ---------- Rechte Seite / unterer Teil: Gespräch ----------
        val right = vertical(this).apply {
            background = rounded(Color.argb(150, 26, 29, 58), dpf(20f))
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        if (landscape) {
            val rtop = horizontal(this)
            rtop.addView(text("Gespräch", 16f, C.MUTED, bold = true))
            rtop.addView(View(this), lp(0, 1, 1f))
            addActionButtons(rtop)
            right.addView(rtop, lp().margins(b = dp(8)))
        }

        chatList = vertical(this)
        liveBubble = bubble("", "assistant").apply { visibility = View.GONE }
        val chatContainer = vertical(this)
        chatContainer.addView(chatList, lp())
        chatContainer.addView(liveBubble, lp(WRAP, WRAP).margins(t = dp(6)))
        chatScroll = ScrollView(this).apply {
            isFillViewport = true
            addView(chatContainer)
        }
        right.addView(chatScroll, lp(MATCH, 0, 1f))

        val inputRow = horizontal(this)
        input = input("", "Frage eintippen …").apply {
            imeOptions = EditorInfo.IME_ACTION_SEND
            setOnEditorActionListener { _, actionId, ev ->
                if (actionId == EditorInfo.IME_ACTION_SEND || (ev != null && ev.keyCode == KeyEvent.KEYCODE_ENTER)) {
                    sendTyped(); true
                } else false
            }
        }
        inputRow.addView(input, lp(0, WRAP, 1f))
        inputRow.addView(iconButton("➤", "Senden") { sendTyped() })
        inputRow.addView(iconButton("🎤", "Sprechen") { assistant.manualTrigger() })
        right.addView(inputRow, lp().margins(t = dp(8)))

        if (landscape) {
            val leftScroll = ScrollView(this).apply {
                isFillViewport = true
                addView(left)
            }
            content.addView(leftScroll, lp(0, MATCH, 1f).margins(r = dp(16)))
            content.addView(right, lp(0, MATCH, 1.15f))
        } else {
            content.addView(left, lp())
            content.addView(right, lp(MATCH, 0, 1f).margins(t = dp(12)))
        }
        root.addView(content, FrameLayout.LayoutParams(MATCH, MATCH))
        setContentView(root)
    }

    private fun addActionButtons(row: LinearLayout) {
        pauseBtn = iconButton("⏸", "Zuhören pausieren") {
            assistant.setListening(!Prefs.listeningEnabled)
            updatePauseBtn()
        }
        row.addView(pauseBtn)
        row.addView(iconButton("＋", "Neues Gespräch") {
            assistant.newConversation()
            toast("Neues Gespräch begonnen")
        })
        if (Prefs.idleTarget == "app" && Prefs.idleAppPackage.isNotBlank()) {
            row.addView(iconButton("▣", "Zur Ruhe-App: ${Prefs.idleAppLabel}") {
                if (!OverlayController.openIdleApp(this)) toast("App nicht gefunden")
            })
        }
        row.addView(iconButton("☰", "Verlauf") { startActivity(Intent(this, HistoryActivity::class.java)) })
        row.addView(iconButton("⚙", "Einstellungen") { startActivity(Intent(this, SettingsActivity::class.java)) })
    }

    private fun updatePauseBtn() {
        if (!::pauseBtn.isInitialized) return
        pauseBtn.text = if (Prefs.listeningEnabled) "⏸" else "▶"
        pauseBtn.contentDescription = if (Prefs.listeningEnabled) "Zuhören pausieren" else "Zuhören fortsetzen"
    }

    private fun sendTyped() {
        val t = input.text.toString().trim()
        if (t.isEmpty()) return
        input.setText("")
        if (!assistant.running) ensureServiceRunning()
        assistant.sendText(t)
    }

    private fun bubble(textStr: String, role: String): TextView {
        val tv = text(textStr, 16f, C.TEXT)
        tv.setPadding(dp(14), dp(10), dp(14), dp(10))
        tv.setLineSpacing(0f, 1.15f)
        tv.setTextIsSelectable(false)
        when (role) {
            "user" -> tv.background = rounded(C.PRIMARY, dpf(18f))
            "assistant" -> tv.background = rounded(C.SURFACE2, dpf(18f))
            else -> {
                tv.background = rounded(Color.argb(60, 255, 92, 122), dpf(12f))
                tv.setTextColor(C.TEXT)
                tv.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 13f)
            }
        }
        return tv
    }

    private fun addMessageView(m: Message) {
        val tv = bubble(m.text, m.role)
        val params = lp(WRAP, WRAP).margins(t = dp(6))
        params.gravity = when (m.role) {
            "user" -> Gravity.END
            "assistant" -> Gravity.START
            else -> Gravity.CENTER_HORIZONTAL
        }
        if (m.role == "user") params.marginStart = dp(48) else params.marginEnd = dp(48)
        tv.setOnLongClickListener {
            val cm = getSystemService(ClipboardManager::class.java)
            cm.setPrimaryClip(ClipData.newPlainText("Chatty", m.text))
            toast("Text kopiert")
            true
        }
        if (m.role == "assistant" && !m.provider.isNullOrBlank()) {
            val box = vertical(this)
            box.addView(tv, lp(WRAP, WRAP))
            box.addView(text(m.provider ?: "", 11f, C.MUTED).apply { setPadding(dp(10), dp(2), 0, 0) }, lp(WRAP, WRAP))
            tv.setOnClickListener { assistant.sayInfo(de.chatty.app.SpeechText.clean(m.text), m.lang ?: "de", "Chatty spricht …") }
            chatList.addView(box, params)
            return
        }
        if (m.role == "assistant") {
            tv.setOnClickListener { assistant.sayInfo(de.chatty.app.SpeechText.clean(m.text), m.lang ?: "de", "Chatty spricht …") }
        }
        chatList.addView(tv, params)
    }

    // ------------------------------------------------------------------
    // Aktualisieren
    // ------------------------------------------------------------------

    private fun refreshAll() {
        onState(assistant.state, assistant.detail)
        onConversationChanged()
        onTimersChanged()
        refreshSetup()
        updatePauseBtn()
        updateClock()
    }

    private fun updateClock() {
        val show = Prefs.showClock
        clock.visibility = if (show) View.VISIBLE else View.GONE
        dateView.visibility = if (show) View.VISIBLE else View.GONE
        if (!show) return
        val now = Date()
        clock.text = SimpleDateFormat("HH:mm", Locale.GERMANY).format(now)
        dateView.text = SimpleDateFormat("EEEE, d. MMMM", Locale.GERMANY).format(now)
    }

    override fun onState(state: State, detail: String) {
        orb.state = state
        status.text = detail
        if (state == State.LISTENING || state == State.PAUSED) userLine.text = ""
        val p = Prefs.providers.firstOrNull { it.isUsable }
        providerChip.text = when {
            p == null -> "Keine KI eingerichtet"
            assistant.activeProviderName.isNotBlank() && Prefs.providers.any { it.name == assistant.activeProviderName && it.isUsable } -> assistant.activeProviderName
            else -> p.name
        }
        updatePauseBtn()
        if (state == State.NEED_MODEL || state == State.ERROR) refreshSetup()
    }

    override fun onLevel(level: Float) = orb.setLevel(level)

    override fun onUserText(text: String) {
        userLine.text = "„$text“"
    }

    override fun onPartialAnswer(text: String) {
        if (text.isBlank()) {
            liveBubble.visibility = View.GONE
        } else {
            liveBubble.text = text
            liveBubble.visibility = View.VISIBLE
            scrollChatToEnd()
        }
    }

    override fun onConversationChanged() {
        chatList.removeAllViews()
        val msgs = assistant.conversation.messages
        if (msgs.isEmpty()) {
            val hint = text(
                "Sag „Chatty“ und stelle deine Frage – auf Deutsch, Englisch, Arabisch oder Türkisch.\n\n" +
                    "Beispiele:\n„Chatty, wie wird das Wetter morgen?“\n„Chatty, was gibt es Neues?“\n„Chatty, stell einen Timer auf 10 Minuten.“\n„Chatty, merk dir, dass ich Kaffee ohne Zucker trinke.“\n„Chatty, Türkçe konuşabilir misin?“",
                15f, C.MUTED
            )
            hint.setPadding(dp(8), dp(8), dp(8), dp(8))
            chatList.addView(hint, lp())
        }
        msgs.takeLast(60).forEach { addMessageView(it) }
        liveBubble.visibility = View.GONE
        scrollChatToEnd()
    }

    private fun scrollChatToEnd() {
        chatScroll.post { chatScroll.fullScroll(View.FOCUS_DOWN) }
    }

    override fun onTimersChanged() {
        timersRow.removeAllViews()
        val now = System.currentTimeMillis()
        assistant.timers.forEach { t ->
            val left = ((t.endAt - now) / 1000).coerceAtLeast(0)
            val label = t.label.ifBlank { if (t.kind == "alarm") "Wecker" else "Timer" }
            val time = if (t.kind == "alarm") SimpleDateFormat("HH:mm", Locale.GERMANY).format(Date(t.endAt))
            else String.format(Locale.GERMANY, "%d:%02d", left / 60, left % 60).let { if (left >= 3600) String.format(Locale.GERMANY, "%d:%02d:%02d", left / 3600, (left % 3600) / 60, left % 60) else it }
            val chip = text("${if (t.kind == "alarm") "⏰" else "⏱"} $label  $time   ✕", 14f, C.TEXT).apply {
                background = ripple(rounded(C.SURFACE2, dpf(16f)))
                setPadding(dp(12), dp(6), dp(12), dp(6))
                setOnClickListener { assistant.cancelTimer(t.id) }
            }
            timersRow.addView(chip, lp(WRAP, WRAP).margins(r = dp(8)))
        }
        timersScroll.visibility = if (assistant.timers.isEmpty()) View.GONE else View.VISIBLE
    }

    override fun onWakeModelProgress(pct: Int) {
        wakeDownloadPct = pct
        if (pct == 100 || pct == -1) refreshSetup()
        else {
            modelProgress?.progress = pct
            modelProgressText?.text = "Lade Aktivierungswort-Modell … $pct %"
            if (modelProgress == null) refreshSetup()
        }
    }

    // ------------------------------------------------------------------
    // Einrichtungs-Hinweise
    // ------------------------------------------------------------------

    private fun setupRow(textStr: String, btn: String?, onClick: (() -> Unit)?) {
        val row = horizontal(this)
        row.addView(text(textStr, 14f, C.TEXT), lp(0, WRAP, 1f))
        if (btn != null && onClick != null) row.addView(button(btn, C.SURFACE2) { onClick() }, lp(WRAP, WRAP).margins(l = dp(8)))
        setupCard.addView(row, lp().margins(t = dp(6)))
    }

    private fun refreshSetup() {
        if (!::setupCard.isInitialized) return
        setupCard.removeAllViews()
        modelProgress = null
        modelProgressText = null
        var items = 0
        setupCard.addView(text("Einrichtung", 15f, C.WARN, bold = true))

        if (!hasMic()) {
            items++
            setupRow("Chatty braucht Zugriff auf das Mikrofon.", "Erlauben") { requestNeededPermissions() }
        }
        if (!WakeModel.isReady(this)) {
            items++
            if (WakeModel.downloading || wakeDownloadPct in 0..99) {
                modelProgressText = text("Lade Aktivierungswort-Modell … ${wakeDownloadPct.coerceAtLeast(0)} %", 14f, C.TEXT)
                setupCard.addView(modelProgressText, lp().margins(t = dp(6)))
                modelProgress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                    max = 100; progress = wakeDownloadPct.coerceAtLeast(0)
                }
                setupCard.addView(modelProgress, lp())
            } else {
                setupRow(
                    if (wakeDownloadPct == -1) "Download des Aktivierungswort-Modells fehlgeschlagen. Internet prüfen."
                    else "Für das Aktivierungswort „Chatty“ wird einmalig ein Offline-Modell geladen (ca. 40 MB).",
                    "Laden"
                ) { assistant.downloadWakeModel() }
            }
        }
        val providers = Prefs.providers
        if (providers.none { it.isUsable }) {
            items++
            setupRow("Noch keine KI eingerichtet. Kostenlos: Google Gemini oder Groq.", "Einrichten") {
                startActivity(Intent(this, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_ADD_PROVIDER, true))
            }
        }
        if (Prefs.sttEngine == "whisper" && providers.none { (Presets.byKey(it.presetKey)?.whisperModel != null && !it.apiKey.isNullOrBlank()) || it.id == Prefs.sttProfileId }) {
            items++
            setupRow("Für die automatische Spracherkennung (alle Sprachen) einen kostenlosen Groq-Schlüssel hinzufügen – oder Google-Spracherkennung wählen.", "Öffnen") {
                startActivity(Intent(this, SettingsActivity::class.java))
            }
        }
        val pm = getSystemService(PowerManager::class.java)
        if (!pm.isIgnoringBatteryOptimizations(packageName)) {
            items++
            setupRow("Empfohlen: Akku-Optimierung für Chatty abschalten, damit Android sie nicht beendet.", "Abschalten") {
                requestBatteryExemption()
            }
        }
        if (!Settings.canDrawOverlays(this) && (Prefs.overlayEnabled || (Build.VERSION.SDK_INT >= 34 && Prefs.startOnBoot))) {
            items++
            setupRow("„Über anderen Apps einblenden“ erlauben, damit der Chatty-Kreis über jeder App erscheint und Chatty nach einem Neustart von selbst startet.", "Erlauben") {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            }
        }
        val missing = assistant.speaker.missingLanguages
        if (missing.isNotEmpty()) {
            items++
            setupRow("Für diese Sprachen fehlt eine Stimme: ${missing.joinToString()}. In den Sprachausgabe-Einstellungen installieren.", "Öffnen") {
                openTtsSettings()
            }
        }
        if (assistant.lastError != null && (assistant.state == State.ERROR)) {
            items++
            setupCard.addView(text(assistant.lastError!!, 13f, C.DANGER), lp().margins(t = dp(6)))
        }
        setupCard.visibility = if (items == 0) View.GONE else View.VISIBLE
    }

    @SuppressLint("BatteryLife")
    private fun requestBatteryExemption() {
        try {
            startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
        } catch (_: Exception) {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }

    private fun openTtsSettings() {
        try {
            startActivity(Intent("com.android.settings.TTS_SETTINGS"))
        } catch (_: Exception) {
            startActivity(Intent(Settings.ACTION_SETTINGS))
        }
    }
}
