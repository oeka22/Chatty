package de.chatty.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager

class ChattyApp : Application() {

    override fun onCreate() {
        super.onCreate()
        instance = this
        createChannels()
        Prefs.init(this)
        SecureStore.init(this)
    }

    private fun createChannels() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CH_SERVICE, "Chatty hört zu", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Dauerhafte Anzeige, solange Chatty auf das Aktivierungswort wartet"
                setShowBadge(false)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_ALERTS, "Timer und Hinweise", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Abgelaufene Timer, Wecker und Starthinweise"
            }
        )
    }

    companion object {
        const val CH_SERVICE = "chatty_service"
        const val CH_ALERTS = "chatty_alerts"

        lateinit var instance: ChattyApp
            private set

        /** Zentrale Assistent-Instanz, wird vom Dienst gestartet und gestoppt. */
        val assistant: Assistant by lazy { Assistant(instance) }
    }
}
