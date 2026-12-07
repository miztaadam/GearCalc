package com.example.dosagecalculator

import android.content.Context
import android.net.Uri
import androidx.annotation.StringRes
import androidx.datastore.preferences.core.stringPreferencesKey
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
    data class Failed(@StringRes val message: Int) : BackupRead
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
    if (text.length > MAX_BACKUP_CHARS) return BackupRead.Failed(R.string.backup_too_large)
    return try {
        val root = JSONObject(text)
        val format = root.optInt("format", -1)
        when {
            format < 1 -> BackupRead.Failed(R.string.backup_not_a_backup)
            format > BACKUP_FORMAT -> BackupRead.Failed(R.string.backup_newer_version)
            else -> {
                val data = root.getJSONObject("data")
                val values = allowedKeys.filter { data.has(it) }.associateWith { data.getString(it) }
                values.values.forEach(::requireJson)
                if (values.isEmpty()) {
                    BackupRead.Failed(R.string.backup_empty)
                } else {
                    val exportedAt = root.optLong("exportedAt", -1L).takeIf { it > 0L }
                    BackupRead.Valid(values, exportedAt)
                }
            }
        }
    } catch (_: JSONException) {
        BackupRead.Failed(R.string.backup_invalid)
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

/** Counts what a backup holds, for the restore confirmation. Read-only: nothing is written. */
fun summarizeBackup(values: Map<String, String>, exportedAtMillis: Long? = null): BackupSummary {
    val presets = countArray(values[StoreKeys.SAVED_CYCLES]) +
        countArray(values[StoreKeys.SAVED_BLENDS]) +
        countObjectKeys(values[StoreKeys.SAVED_PEPTIDES])
    return BackupSummary(
        exportedAtMillis = exportedAtMillis,
        presets = presets,
        logEntries = countArray(values[StoreKeys.LOG]),
        vials = countArray(values[StoreKeys.VIALS]),
        reminders = countArray(values[StoreKeys.REMINDERS])
    )
}

class BackupManager(
    private val store: AppStore,
    private val tracking: TrackingRepository,
    private val alarms: ReminderAlarms
) {
    fun currentValues(): Map<String, String> =
        StoreKeys.backupKeys.mapNotNull { key -> store.string(key)?.let { key to it } }.toMap()

    suspend fun exportTo(context: Context, uri: Uri): Boolean {
        // Every edit is already in memory, so the backup sees it whether or not it's on disk yet.
        val json = buildBackup(currentValues(), System.currentTimeMillis())
        return withContext(Dispatchers.IO) {
            runCatching {
                checkNotNull(context.contentResolver.openOutputStream(uri, "wt")).use {
                    it.write(json.toByteArray())
                }
            }.isSuccess
        }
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
        text?.let { readBackup(it, StoreKeys.restorableKeys.toSet()) }
            ?: BackupRead.Failed(R.string.backup_cannot_open)
    }

    /**
     * Replaces all saved data with [values] in one edit, upgrades anything from an older backup,
     * and brings the reminder alarms in line. Returns false if writing to disk failed.
     */
    suspend fun replaceAll(values: Map<String, String>): Boolean {
        tracking.reminders().items.forEach { alarms.cancel(it.id) }
        store.edit { prefs ->
            StoreKeys.restorableKeys.forEach { key ->
                val prefKey = stringPreferencesKey(key)
                val value = values[key]
                if (value == null) prefs.remove(prefKey) else prefs[prefKey] = value
            }
        }
        Migrations.run(store)
        tracking.reminders().items.forEach(alarms::schedule)
        return runCatching { store.flush() }.isSuccess
    }
}
