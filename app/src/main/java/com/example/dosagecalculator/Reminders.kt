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

const val ACTION_OPEN_LOG = "com.example.dosagecalculator.action.OPEN_LOG"
const val ACTION_LOG_DOSE = "com.example.dosagecalculator.action.LOG_DOSE"
const val EXTRA_REMINDER_ID = "reminder_id"

fun reminderNotificationId(reminderId: String): Int = reminderId.hashCode()

/** Alarm scheduling, behind an interface so ViewModel tests can record calls instead of using AlarmManager. */
interface ReminderAlarms {
    fun schedule(reminder: ReminderRecord)
    fun cancel(reminderId: String)
}

class AndroidReminderAlarms(private val context: Context) : ReminderAlarms {
    override fun schedule(reminder: ReminderRecord) = ReminderScheduler.schedule(context, reminder)
    override fun cancel(reminderId: String) = ReminderScheduler.cancel(context, reminderId)
}

object ReminderScheduler {
    /** Inexact on purpose: exact alarms need extra permissions, and a few minutes' slack is fine here. */
    fun schedule(context: Context, reminder: ReminderRecord) {
        val frequency = reminder.frequency()
        val nextAt = if (reminder.enabled && frequency != null) {
            nextOccurrence(
                reminder.startMillis,
                frequency.pinsPerWeek,
                System.currentTimeMillis(),
                maxOccurrences = reminder.totalDoses(),
                weekOffsets = reminder.weekOffsets
            )
        } else {
            null
        }
        if (nextAt == null) {
            cancel(context, reminder.id)
            return
        }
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
        context.appContainer.tracking.reminders().items.forEach { schedule(context, it) }
    }

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.reminder_channel_name),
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
                val reminder = context.appContainer.tracking.reminders().items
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
        val text = listOfNotNull(
            if (reminder.doseAmount.isBlank()) {
                reminder.label
            } else {
                "${reminder.label}: ${reminder.doseAmount} ${reminder.doseUnit}"
            },
            lowStockNote(context, reminder)
        ).joinToString("\n")
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle(context.getString(R.string.reminder_notification_title))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setContentIntent(openAppIntent(context, ACTION_OPEN_LOG, reminder.id, requestCode = 0))
            .addAction(
                0,
                context.getString(R.string.reminder_log_now),
                openAppIntent(context, ACTION_LOG_DOSE, reminder.id, requestCode = 1)
            )
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context)
            .notify(reminderNotificationId(reminder.id), notification)
    }

    private fun lowStockNote(context: Context, reminder: ReminderRecord): String? {
        val tracking = context.appContainer.tracking
        val reminders = tracking.reminders().items
        val entries = tracking.log().items
        val now = System.currentTimeMillis()
        val lowVial = tracking.vials().items.find { vial ->
            reminderForVial(vial, reminders, entries)?.id == reminder.id &&
                forecastVial(vial, reminders, entries, now)?.isLow == true
        } ?: return null
        return context.getString(R.string.vial_running_low, lowVial.name)
    }

    private fun openAppIntent(
        context: Context,
        action: String,
        reminderId: String,
        requestCode: Int
    ): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .setAction(action)
            .setData("dosage://open/$reminderId".toUri())
            .putExtra(EXTRA_REMINDER_ID, reminderId)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }
}
