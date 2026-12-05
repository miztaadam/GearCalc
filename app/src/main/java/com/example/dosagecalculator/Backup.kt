package com.example.dosagecalculator

import android.content.Context
import android.net.Uri
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

private const val BACKUP_FORMAT = 1
private const val MAX_BACKUP_CHARS = 5_000_000

data class BackupSummary(
    val exportedAtMillis: Long?,
    val presets: Int,
    val logEntries: Int,
    val vials: Int,
    val reminders: Int
)

sealed interface BackupRead {
    data class Valid(val values: Map<String, String>, val exportedAtMillis: Long? = null) : BackupRead
    data class Failed(val message: String) : BackupRead
}

fun buildBackup(values: Map<String, String>, exportedAtMillis: Long): String {
    val data = JSONObject()
    values.forEach { (key, value) -> data.put(key, value) }
    return JSONObject()
        .put("format", BACKUP_FORMAT)
        .put("exportedAt", exportedAtMillis)
        .put("data", data)
        .toString(2)
}

/** Only known keys holding well-formed JSON are accepted, so a stray file can't plant arbitrary settings. */
fun readBackup(text: String, allowedKeys: Set<String>): BackupRead {
    if (text.length > MAX_BACKUP_CHARS) return BackupRead.Failed("That file is too large to be a backup.")
    return try {
        val root = JSONObject(text)
        val format = root.optInt("format", -1)
        when {
            format < 1 -> BackupRead.Failed("That file isn't a Dosage Calculator backup.")
            format > BACKUP_FORMAT -> BackupRead.Failed("That backup came from a newer version of the app.")
            else -> {
                val data = root.getJSONObject("data")
                val values = allowedKeys.filter { data.has(it) }.associateWith { data.getString(it) }
                values.values.forEach(::requireJson)
                if (values.isEmpty()) {
                    BackupRead.Failed("That backup has nothing to restore.")
                } else {
                    val exportedAt = root.optLong("exportedAt", -1L).takeIf { it > 0L }
                    BackupRead.Valid(values, exportedAt)
                }
            }
        }
    } catch (_: JSONException) {
        BackupRead.Failed("That file isn't a valid backup.")
    }
}

private fun requireJson(value: String) {
    if (value.trimStart().startsWith("[")) JSONArray(value) else JSONObject(value)
}

private fun countArray(json: String?): Int {
    if (json.isNullOrBlank()) return 0
    return runCatching { JSONArray(json).length() }.getOrDefault(0)
}

private fun countObjectKeys(json: String?): Int {
    if (json.isNullOrBlank()) return 0
    return runCatching { JSONObject(json).length() }.getOrDefault(0)
}

fun summarizeBackup(values: Map<String, String>, exportedAtMillis: Long? = null): BackupSummary {
    val presets = countArray(values["saved_cycles_list"]) +
        countArray(values["saved_blend_presets_v2"]) +
        countObjectKeys(values["saved_peptide_presets"])
    return BackupSummary(
        exportedAtMillis = exportedAtMillis,
        presets = presets,
        logEntries = countArray(values[TrackingStore.KEY_LOG]),
        vials = countArray(values[TrackingStore.KEY_VIALS]),
        reminders = countArray(values[TrackingStore.KEY_REMINDERS])
    )
}

object BackupManager {
    fun currentValues(context: Context): Map<String, String> {
        val prefs = StorageHelper.prefs(context)
        return StorageHelper.backupKeys.mapNotNull { key ->
            prefs.getString(key, null)?.let { key to it }
        }.toMap()
    }

    suspend fun exportTo(context: Context, uri: Uri): Boolean = withContext(Dispatchers.IO) {
        val json = buildBackup(currentValues(context), System.currentTimeMillis())
        runCatching {
            checkNotNull(context.contentResolver.openOutputStream(uri, "wt")).use {
                it.write(json.toByteArray())
            }
        }.isSuccess
    }

    suspend fun readFrom(context: Context, uri: Uri): BackupRead = withContext(Dispatchers.IO) {
        val text = runCatching {
            checkNotNull(context.contentResolver.openInputStream(uri)).use { stream ->
                stream.reader().use { reader ->
                    val contents = StringBuilder()
                    val chunk = CharArray(8192)
                    while (contents.length <= MAX_BACKUP_CHARS) {
                        val count = reader.read(chunk)
                        if (count < 0) break
                        contents.append(chunk, 0, count)
                    }
                    contents.toString()
                }
            }
        }.getOrNull()
        if (text == null) {
            BackupRead.Failed("Couldn't open that file.")
        } else {
            readBackup(text, StorageHelper.backupKeys.toSet())
        }
    }

    /** Replaces all saved data with [values] and brings the reminder alarms in line with it. */
    fun replaceAll(context: Context, values: Map<String, String>) {
        TrackingStore.loadReminders(context).items.forEach {
            ReminderScheduler.cancel(context, it.id)
        }
        StorageHelper.prefs(context).edit(commit = true) {
            StorageHelper.backupKeys.forEach { key ->
                val value = values[key]
                if (value == null) remove(key) else putString(key, value)
            }
        }
        ReminderScheduler.rescheduleAll(context)
    }
}
