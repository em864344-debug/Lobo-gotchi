package com.droidhtml.lobogotchicuidaatulobocachorro

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat

/**
 * Entrega notificaciones locales sin conexión a Internet incluso con la app cerrada.
 */
class OfflineNotificationReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getIntExtra("id", 1001)
        val title = intent.getStringExtra("title") ?: "LoboGotchi — Cuida a tu Lobo"
        val body = intent.getStringExtra("body") ?: "Aviso offline"
        val vibrate = intent.getBooleanExtra("vibrate", true)
        showNow(context, id, title, body, vibrate)
    }

    companion object {
        fun showNow(context: Context, id: Int, title: String, body: String, vibrate: Boolean) {
            val openAppIntent = context.packageManager
                .getLaunchIntentForPackage(context.packageName)
                ?.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP) }

            val pi = openAppIntent?.let {
                PendingIntent.getActivity(
                    context,
                    id,
                    it,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            }

            val notification = NotificationCompat.Builder(context, "offline_reminders")
                .setSmallIcon(android.R.drawable.ic_popup_reminder)
                .setContentTitle(title)
                .setContentText(body)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(pi)
                .apply {
                    if (vibrate) setDefaults(NotificationCompat.DEFAULT_VIBRATE)
                }
                .build()

            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(id, notification)
        }

        fun schedule(
            context: Context,
            id: Int,
            title: String,
            body: String,
            triggerAtMillis: Long,
            exact: Boolean,
            vibrate: Boolean
        ) {
            val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val intent = Intent(context, OfflineNotificationReceiver::class.java).apply {
                putExtra("id", id)
                putExtra("title", title)
                putExtra("body", body)
                putExtra("vibrate", vibrate)
            }
            val pi = PendingIntent.getBroadcast(
                context,
                id,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            // Guarda el ID para poder cancelar alarmas desde window.AndroidBridge.cancelScheduledNotifications()
            val prefs = context.getSharedPreferences("offline_notif_prefs", Context.MODE_PRIVATE)
            val ids = prefs.getStringSet("scheduled_ids", emptySet())?.toMutableSet() ?: mutableSetOf()
            ids.add(id.toString())
            prefs.edit().putStringSet("scheduled_ids", ids).apply()

            if (exact && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()) {
                    am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi)
                    return
                }
            }
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi)
        }

        fun cancelAll(context: Context) {
            val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val prefs = context.getSharedPreferences("offline_notif_prefs", Context.MODE_PRIVATE)
            val ids = prefs.getStringSet("scheduled_ids", emptySet()) ?: emptySet()
            for (rawId in ids) {
                val id = rawId.toIntOrNull() ?: continue
                val pi = PendingIntent.getBroadcast(
                    context,
                    id,
                    Intent(context, OfflineNotificationReceiver::class.java),
                    PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
                )
                if (pi != null) {
                    am.cancel(pi)
                    pi.cancel()
                }
            }
            prefs.edit().remove("scheduled_ids").apply()
        }
    }
}
