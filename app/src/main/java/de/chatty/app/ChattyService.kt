package de.chatty.app

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import de.chatty.app.ui.MainActivity
import de.chatty.app.ui.OverlayController

/**
 * Vordergrund-Dienst: hält Chatty am Leben, auch wenn eine andere App im Vordergrund ist.
 * Android zeigt dabei immer eine Benachrichtigung und den Mikrofon-Punkt an.
 */
class ChattyService : Service(), Assistant.Listener {

    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private val assistant get() = ChattyApp.assistant
    private var overlay: OverlayController? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        isRunning = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                Prefs.serviceWanted = false
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_TRIGGER -> {
                assistant.manualTrigger()
                return START_STICKY
            }
            ACTION_TOGGLE_LISTEN -> {
                assistant.setListening(!Prefs.listeningEnabled)
                updateNotification()
                return START_STICKY
            }
        }

        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            stopSelf()
            return START_NOT_STICKY
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIF_ID, buildNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            } else {
                startForeground(NOTIF_ID, buildNotification())
            }
        } catch (e: Exception) {
            // Android 14+: Mikrofon-Dienst darf nicht aus dem Hintergrund starten
            BootReceiver.postStartHint(this)
            stopSelf()
            return START_NOT_STICKY
        }
        Prefs.serviceWanted = true
        acquireLocks()
        assistant.addListener(this)
        if (overlay == null) overlay = OverlayController(this).also { assistant.addListener(it) }
        assistant.start()
        return START_STICKY
    }

    override fun onDestroy() {
        assistant.removeListener(this)
        overlay?.let { assistant.removeListener(it); it.destroy() }
        overlay = null
        assistant.stop()
        releaseLocks()
        isRunning = false
        super.onDestroy()
    }

    private fun acquireLocks() {
        if (!Prefs.useWakeLock) return
        if (wakeLock == null) {
            val pm = getSystemService(PowerManager::class.java)
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Chatty::Listening").apply {
                setReferenceCounted(false)
                acquire()
            }
        }
        if (wifiLock == null) {
            try {
                val wm = applicationContext.getSystemService(WifiManager::class.java)
                @Suppress("DEPRECATION")
                wifiLock = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "Chatty::Wifi").apply {
                    setReferenceCounted(false)
                    acquire()
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun releaseLocks() {
        try { wakeLock?.release() } catch (_: Exception) {}
        try { wifiLock?.release() } catch (_: Exception) {}
        wakeLock = null
        wifiLock = null
    }

    override fun onState(state: State, detail: String) = updateNotification()

    private fun updateNotification() {
        try {
            getSystemService(NotificationManager::class.java).notify(NOTIF_ID, buildNotification())
        } catch (_: SecurityException) {
        }
    }

    private fun buildNotification(): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        fun action(a: String, req: Int) = PendingIntent.getService(
            this, req, Intent(this, ChattyService::class.java).setAction(a),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val st = assistant.state
        val text = when (st) {
            State.LISTENING -> "Wartet auf „Chatty“"
            State.PAUSED -> "Zuhören pausiert"
            else -> assistant.detail.ifBlank { "Bereit" }
        }
        return Notification.Builder(this, ChattyApp.CH_SERVICE)
            .setSmallIcon(R.drawable.ic_stat_chatty)
            .setContentTitle("Chatty")
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .setShowWhen(false)
            .setCategory(Notification.CATEGORY_SERVICE)
            .addAction(Notification.Action.Builder(null, "Sprechen", action(ACTION_TRIGGER, 1)).build())
            .addAction(
                Notification.Action.Builder(
                    null, if (Prefs.listeningEnabled) "Pause" else "Zuhören", action(ACTION_TOGGLE_LISTEN, 2)
                ).build()
            )
            .addAction(Notification.Action.Builder(null, "Beenden", action(ACTION_STOP, 3)).build())
            .build()
    }

    companion object {
        const val NOTIF_ID = 1
        const val ACTION_STOP = "de.chatty.app.STOP"
        const val ACTION_TRIGGER = "de.chatty.app.TRIGGER"
        const val ACTION_TOGGLE_LISTEN = "de.chatty.app.TOGGLE_LISTEN"

        @Volatile var isRunning = false
            private set

        /** Nur aufrufen, während die App sichtbar ist (Android 14+ Vorgabe). */
        fun start(ctx: Context) {
            val i = Intent(ctx, ChattyService::class.java)
            try {
                ctx.startForegroundService(i)
            } catch (_: Exception) {
            }
        }

        fun stop(ctx: Context) {
            Prefs.serviceWanted = false
            ctx.stopService(Intent(ctx, ChattyService::class.java))
        }
    }
}
