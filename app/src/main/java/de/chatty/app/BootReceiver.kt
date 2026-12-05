package de.chatty.app

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import de.chatty.app.ui.MainActivity

/**
 * Startet Chatty nach dem Einschalten des Tablets.
 * Ab Android 14 darf ein Mikrofon-Dienst nicht direkt beim Booten starten. Dann öffnet Chatty
 * sich selbst (wenn "Über anderen Apps einblenden" erlaubt ist) oder zeigt einen Hinweis.
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        Prefs.init(context)
        if (!Prefs.startOnBoot || !Prefs.serviceWanted) return
        if (Build.VERSION.SDK_INT < 34) {
            ChattyService.start(context)
            return
        }
        if (Settings.canDrawOverlays(context)) {
            try {
                context.startActivity(
                    Intent(context, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        .putExtra(MainActivity.EXTRA_FROM_BOOT, true)
                )
                return
            } catch (_: Exception) {
            }
        }
        postStartHint(context)
    }

    companion object {
        fun postStartHint(ctx: Context) {
            val pi = PendingIntent.getActivity(
                ctx, 5, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val n = Notification.Builder(ctx, ChattyApp.CH_ALERTS)
                .setSmallIcon(R.drawable.ic_stat_chatty)
                .setContentTitle("Chatty starten")
                .setContentText("Tippe hier, damit Chatty wieder zuhört.")
                .setContentIntent(pi)
                .setAutoCancel(true)
                .build()
            try {
                ctx.getSystemService(NotificationManager::class.java).notify(4, n)
            } catch (_: SecurityException) {
            }
        }
    }
}
