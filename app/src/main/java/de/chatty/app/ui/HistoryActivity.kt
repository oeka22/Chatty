package de.chatty.app.ui

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.ScrollView
import de.chatty.app.ChattyApp
import de.chatty.app.Conversation
import de.chatty.app.ConversationStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Liste früherer Gespräche. */
class HistoryActivity : Activity() {

    private lateinit var list: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.decorView.setBackgroundColor(C.BG)
        val scroll = ScrollView(this)
        val outer = vertical(this).apply { setPadding(dp(20), dp(16), dp(20), dp(40)) }
        val top = horizontal(this)
        top.addView(iconButton("←", "Zurück") { finish() }.apply { layoutParams = LinearLayout.LayoutParams(dp(44), dp(44)) })
        top.addView(text("Verlauf", 24f, C.TEXT, bold = true), lp(0, WRAP, 1f).margins(l = dp(12)))
        outer.addView(top, lp())
        list = vertical(this)
        outer.addView(list, lp().margins(t = dp(12)))
        scroll.addView(outer)
        setContentView(scroll)
        load()
    }

    private fun load() {
        list.removeAllViews()
        val all = ConversationStore.list(this)
        if (all.isEmpty()) {
            list.addView(text("Noch keine Gespräche.", 15f, C.MUTED), lp().margins(t = dp(20)))
            return
        }
        val fmt = SimpleDateFormat("EEE, d. MMM yyyy, HH:mm", Locale.GERMANY)
        val activeId = ChattyApp.assistant.conversation.id
        all.forEach { c ->
            val item = vertical(this).apply {
                background = ripple(rounded(if (c.id == activeId) C.SURFACE2 else C.SURFACE, dpf(14f)))
                setPadding(dp(16), dp(12), dp(16), dp(12))
                isClickable = true
                setOnClickListener { show(c) }
            }
            item.addView(text(c.title, 16f, C.TEXT, bold = true).apply { maxLines = 2 })
            item.addView(
                text("${fmt.format(Date(c.updated))} · ${c.messages.count { it.role != "info" }} Nachrichten" + if (c.id == activeId) " · aktuell" else "", 12f, C.MUTED),
                lp().margins(t = dp(2))
            )
            list.addView(item, lp().margins(t = dp(10)))
        }
    }

    private fun show(c: Conversation) {
        val v = vertical(this).apply { setPadding(dp(20), dp(8), dp(20), dp(8)) }
        c.messages.forEach { m ->
            val who = when (m.role) {
                "user" -> "Du"
                "assistant" -> "Chatty" + (m.provider?.let { " ($it)" } ?: "")
                else -> "Hinweis"
            }
            v.addView(text(who, 12f, if (m.role == "user") C.ACCENT else C.MUTED, bold = true), lp().margins(t = dp(10)))
            v.addView(text(m.text, 15f, C.TEXT).apply { setTextIsSelectable(true) }, lp())
        }
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle(c.title)
            .setView(ScrollView(this).apply { addView(v) })
            .setPositiveButton("Fortsetzen") { _, _ ->
                ChattyApp.assistant.openConversation(c.id)
                finish()
            }
            .setNeutralButton("Löschen") { _, _ ->
                ConversationStore.delete(this, c.id)
                if (ChattyApp.assistant.conversation.id == c.id) ChattyApp.assistant.newConversation()
                load()
            }
            .setNegativeButton("Schließen", null)
            .show()
    }
}
