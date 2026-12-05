package de.chatty.app.ui

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import de.chatty.app.Assistant
import de.chatty.app.ChattyApp
import de.chatty.app.Prefs
import de.chatty.app.State

/**
 * Der schwebende, animierte Kreis über anderen Apps (wie bei Siri oder ChatGPT).
 * Erscheint, sobald Chatty gerufen wird, und verschwindet im Ruhezustand wieder,
 * sodass die zuvor geöffnete App zu sehen ist. Optional wird danach eine festgelegte App geöffnet.
 */
class OverlayController(private val ctx: Context) : Assistant.Listener {

    private val wm = ctx.getSystemService(WindowManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val assistant get() = ChattyApp.assistant

    private var root: FrameLayout? = null
    private var orb: OrbView? = null
    private var status: TextView? = null
    private var userText: TextView? = null
    private var answer: TextView? = null
    private var showing = false
    private var usedThisRound = false
    private var screenLock: PowerManager.WakeLock? = null

    private val hideRunnable = Runnable { hide() }

    private fun canOverlay() = Settings.canDrawOverlays(ctx)

    private fun shouldShow() = Prefs.overlayEnabled && canOverlay() && !MainActivity.visible

    override fun onState(state: State, detail: String) {
        when (state) {
            State.HEARING, State.TRANSCRIBING, State.THINKING, State.SPEAKING -> {
                if (state == State.HEARING) wakeScreenIfNeeded()
                main.removeCallbacks(hideRunnable)
                if (shouldShow()) {
                    show()
                    usedThisRound = true
                }
                if (state == State.HEARING && detail.startsWith("Ich höre zu")) {
                    userText?.text = ""
                    answer?.text = ""
                    answer?.visibility = View.GONE
                }
                orb?.state = state
                status?.text = detail
            }
            State.ERROR -> {
                orb?.state = state
                status?.text = detail
                if (showing) {
                    main.removeCallbacks(hideRunnable)
                    main.postDelayed(hideRunnable, 3500)
                }
            }
            else -> {
                orb?.state = state
                if (showing) {
                    main.removeCallbacks(hideRunnable)
                    main.postDelayed(hideRunnable, 400)
                }
                if (usedThisRound) {
                    usedThisRound = false
                    main.postDelayed({ goToIdleScreen() }, 700)
                }
                releaseScreen()
            }
        }
    }

    override fun onLevel(level: Float) {
        orb?.setLevel(level)
    }

    override fun onUserText(text: String) {
        userText?.text = "„$text“"
    }

    override fun onPartialAnswer(text: String) {
        val a = answer ?: return
        if (text.isBlank()) return
        a.visibility = View.VISIBLE
        a.text = tail(text)
    }

    override fun onConversationChanged() {
        val last = assistant.conversation.messages.lastOrNull() ?: return
        if (last.role == "assistant" || last.role == "info") {
            answer?.visibility = View.VISIBLE
            answer?.text = tail(last.text)
        }
    }

    private fun tail(t: String): String = if (t.length > 420) "… " + t.takeLast(420) else t

    // ------------------------------------------------------------------

    private fun build(): FrameLayout {
        val c = ctx
        val frame = FrameLayout(c)
        val panel = vertical(c).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            background = rounded(Color.argb(238, 14, 16, 32), c.dpf(28f), c.dp(1), Color.argb(70, 124, 92, 255))
            setPadding(c.dp(20), c.dp(14), c.dp(20), c.dp(10))
            elevation = c.dpf(12f)
        }

        val top = horizontal(c)
        val st = c.text("", 15f, C.MUTED)
        top.addView(st, lp(0, WRAP, 1f))
        top.addView(c.text("✕", 18f, C.MUTED).apply {
            gravity = Gravity.CENTER
            contentDescription = "Schließen"
            setPadding(c.dp(12), c.dp(4), c.dp(4), c.dp(4))
            setOnClickListener { assistant.stopAll(); hide() }
        })
        panel.addView(top, lp())

        val ut = c.text("", 15f, C.ACCENT).apply {
            gravity = Gravity.CENTER
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        panel.addView(ut, lp().margins(t = c.dp(4)))

        val an = c.text("", 17f, C.TEXT).apply {
            gravity = Gravity.CENTER
            maxLines = 7
            ellipsize = TextUtils.TruncateAt.START
            setLineSpacing(0f, 1.15f)
            visibility = View.GONE
        }
        panel.addView(an, lp().margins(t = c.dp(8)))

        val o = OrbView(c).apply {
            isClickable = true
            contentDescription = "Antippen zum Sprechen oder Stoppen"
            setOnClickListener { assistant.manualTrigger() }
            setOnLongClickListener { assistant.stopAll(); true }
        }
        panel.addView(o, LinearLayout.LayoutParams(c.dp(130), c.dp(130)).apply { gravity = Gravity.CENTER_HORIZONTAL })

        // Tippen auf den Text öffnet das Chatty-Dashboard
        an.setOnClickListener { openDashboard() }

        frame.addView(panel, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        frame.setPadding(c.dp(12), 0, c.dp(12), c.dp(20))

        orb = o; status = st; userText = ut; answer = an
        return frame
    }

    private fun show() {
        if (showing) return
        if (!canOverlay()) return
        val r = build()
        val screenW = ctx.resources.displayMetrics.widthPixels
        val params = WindowManager.LayoutParams(
            minOf(screenW, ctx.dp(640)),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        }
        try {
            wm.addView(r, params)
            root = r
            showing = true
            orb?.state = assistant.state
            status?.text = assistant.detail
            r.translationY = ctx.dpf(260f)
            r.alpha = 0f
            r.animate().translationY(0f).alpha(1f).setDuration(260).setInterpolator(DecelerateInterpolator()).start()
        } catch (_: Exception) {
            root = null
            showing = false
        }
    }

    fun hide() {
        main.removeCallbacks(hideRunnable)
        val r = root ?: return
        showing = false
        root = null
        r.animate().translationY(ctx.dpf(260f)).alpha(0f).setDuration(220).withEndAction {
            try {
                wm.removeView(r)
            } catch (_: Exception) {
            }
        }.start()
        orb = null; status = null; userText = null; answer = null
    }

    fun destroy() {
        hide()
        releaseScreen()
    }

    // ------------------------------------------------------------------

    /** Nach dem Gespräch: zuvor geöffnete App bleibt sichtbar oder eine festgelegte App wird geöffnet. */
    private fun goToIdleScreen() {
        if (assistant.state == State.HEARING || assistant.state == State.THINKING || assistant.state == State.SPEAKING) return
        when (Prefs.idleTarget) {
            "app" -> openIdleApp(ctx)
            "dashboard" -> openDashboard()
            else -> {}
        }
    }

    private fun openDashboard() {
        try {
            ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
        }
    }

    @Suppress("DEPRECATION")
    private fun wakeScreenIfNeeded() {
        if (!Prefs.wakeScreen) return
        val pm = ctx.getSystemService(PowerManager::class.java)
        if (pm.isInteractive) return
        try {
            releaseScreen()
            screenLock = pm.newWakeLock(
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP or PowerManager.ON_AFTER_RELEASE,
                "Chatty::Screen"
            ).apply { acquire(60_000) }
        } catch (_: Exception) {
        }
    }

    private fun releaseScreen() {
        try {
            if (screenLock?.isHeld == true) screenLock?.release()
        } catch (_: Exception) {
        }
        screenLock = null
    }

    companion object {
        /** Öffnet die in den Einstellungen gewählte Ruhe-App. */
        fun openIdleApp(ctx: Context): Boolean {
            val pkg = Prefs.idleAppPackage
            if (pkg.isBlank()) return false
            val i = ctx.packageManager.getLaunchIntentForPackage(pkg) ?: return false
            return try {
                ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED))
                true
            } catch (_: Exception) {
                false
            }
        }
    }
}
