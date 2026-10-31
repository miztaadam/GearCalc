package com.example.dosagecalculator

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri

private const val ACTION_REMINDER = "com.example.dosagecalculator.action.INJECTION_REMINDER"
private const val CHANNEL_ID = "injection_reminders"

object ReminderScheduler {
    /** Inexact on purpose: exact alarms need extra permissions, and a few minutes' slack is fine here. */
    fun schedule(context: Context, reminder: ReminderRecord) {
        val frequency = FREQUENCY_OPTIONS.find { it.label == reminder.frequencyLabel }
        if (!reminder.enabled || frequency == null) {
            cancel(context, reminder.id)
            return
        }
        val nextAt = nextOccurrence(
            reminder.startMillis,
            frequency.pinsPerWeek,
            System.currentTimeMillis()
        )
        context.getSystemService(AlarmManager::class.java).setAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP,
            nextAt,
            alarmIntent(context, reminder.id)
        )
    }

    fun cancel(context: Context, reminderId: String) {
        context.getSystemService(AlarmManager::class.java).cancel(alarmIntent(context, reminderId))
    }

    fun rescheduleAll(context: Context) {
        TrackingStore.loadReminders(context).items.forEach { schedule(context, it) }
    }

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Injection reminders",
            NotificationManager.IMPORTANCE_DEFAULT
        )
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun alarmIntent(context: Context, reminderId: String): PendingIntent {
        val intent = Intent(context, ReminderReceiver::class.java)
            .setAction(ACTION_REMINDER)
            .setData("dosage://reminder/$reminderId".toUri())
        return PendingIntent.getBroadcast(
            context,
            0,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_REMINDER -> {
                val reminderId = intent.data?.lastPathSegment ?: return
                val reminder = TrackingStore.loadReminders(context).items
                    .find { it.id == reminderId } ?: return
                if (!reminder.enabled) return
                showNotification(context, reminder)
                ReminderScheduler.schedule(context, reminder)
            }
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED -> ReminderScheduler.rescheduleAll(context)
        }
    }

    @SuppressLint("MissingPermission") // Checked at the top of this function.
    private fun showNotification(context: Context, reminder: ReminderRecord) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        ReminderScheduler.ensureChannel(context)
        val openApp = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle("Injection reminder")
            .setContentText(reminder.label)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setContentIntent(openApp)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(reminder.id.hashCode(), notification)
    }
}
