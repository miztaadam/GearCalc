package com.example.dosagecalculator

import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

// The app's one formatting rule:
//
//  • Numbers always use a "." decimal point, whatever the device language, because they're doses
//    and syringe readings that must read the same everywhere. Number input accepts "," or "."
//    (see parsePositive). The number formatters live with the dose maths in DoseCalculator.kt
//    (trimNumber, formatUnits, formatVolume, formatDoseAmount) plus formatFixed below.
//  • Dates, times and weekday names follow the device language, through the helpers below.
//
// Nothing else should call String.format or DateFormat directly for text shown to the user.

/** A number with exactly [decimals] places and a "." decimal point. */
fun formatFixed(value: Double, decimals: Int): String = String.format(Locale.US, "%.${decimals}f", value)

fun formatDate(millis: Long): String = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(millis))

fun formatTime(millis: Long): String = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(millis))

/** A time of day chosen in a picker, in the device's 12- or 24-hour style. */
fun formatClock(hour: Int, minute: Int): String =
    formatTime(Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, hour)
        set(Calendar.MINUTE, minute)
    }.timeInMillis)

/** "Mon", in the device language. */
fun formatShortWeekday(millis: Long): String = SimpleDateFormat("EEE", Locale.getDefault()).format(Date(millis))

/** "Monday 4 November", in the device language, for screen readers. */
fun formatSpokenDay(millis: Long): String =
    SimpleDateFormat("EEEE d MMMM", Locale.getDefault()).format(Date(millis))

fun formatDayOfMonth(millis: Long): String =
    Calendar.getInstance().apply { timeInMillis = millis }.get(Calendar.DAY_OF_MONTH).toString()
