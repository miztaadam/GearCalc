package com.example.dosagecalculator

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Calendar
import java.util.TimeZone

class StorageAndTrackingTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun preset(name: String, marker: Int) = JSONObject().put("name", name).put("marker", marker)

    // Preset names

    @Test
    fun savingSameNameReplacesInsteadOfDuplicating() {
        val first = upsertByName(null, "name", preset("Bulk", 1))
        val second = upsertByName(first, "name", preset("bulk", 2))
        val array = JSONArray(second)
        assertEquals(1, array.length())
        assertEquals(2, array.getJSONObject(0).getInt("marker"))
    }

    @Test
    fun savingOverLegacyDuplicatesLeavesOneEntry() {
        val legacy = JSONArray().put(preset("Bulk", 1)).put(preset("Cut", 2)).put(preset("Bulk", 3))
        val array = JSONArray(upsertByName(legacy.toString(), "name", preset("Bulk", 4)))
        assertEquals(2, array.length())
        assertEquals(4, array.getJSONObject(0).getInt("marker"))
        assertEquals("Cut", array.getJSONObject(1).getString("name"))
    }

    @Test
    fun deletingRemovesOnlyOneLegacyDuplicate() {
        val legacy = JSONArray().put(preset("Bulk", 1)).put(preset("Bulk", 2))
        val (updated, removed) = removeFirstByName(legacy.toString(), "name", "Bulk")
        assertEquals(1, JSONArray(updated).length())
        assertEquals(1, JSONObject(removed!!).getInt("marker"))
    }

    @Test
    fun deletingMissingNameReturnsNothing() {
        val (_, removed) = removeFirstByName("[]", "name", "Nope")
        assertNull(removed)
    }

    // Reading saved data

    @Test
    fun oneCorruptEntryDoesNotLoseTheOthers() {
        val good = """{"cycleName":"A","compounds":[]}"""
        val bad = """{"compounds":[]}"""
        val loaded = parseJsonList("[$good,$bad,$good]", ::cycleFromJson)
        assertEquals(2, loaded.items.size)
        assertEquals(1, loaded.skipped)
    }

    @Test
    fun corruptListIsCountedRatherThanReadAsEmpty() {
        assertEquals(1, parseJsonList("not json", ::cycleFromJson).skipped)
        assertEquals(0, parseJsonList(null, ::cycleFromJson).skipped)
    }

    @Test
    fun blendPresetSavedBeforeThisVersionStillLoads() {
        val legacy = JSONObject(
            """{"presetName":"Old","bacWater":"3","vialVol":"3","targetDose":"500",
               "peptides":[{"name":"BPC-157","mg":"5"}]}"""
        )
        val blend = blendFromJson(legacy)
        assertEquals("Old", blend.presetName)
        assertEquals("3", blend.bacWater)
        assertEquals(0, blend.primaryIndex)
        assertEquals("", blend.frequencyLabel)
    }

    @Test
    fun peptidePresetSavedBeforeThisVersionStillLoads() {
        val json = """{"Mine":{"name":"BPC-157","vial":"5","bac":"2","dose":"250"}}"""
        val preset = parsePeptides(json).items.single()
        assertEquals("Mine", preset.presetName)
        assertEquals("", preset.syringeLabel)
    }

    // Tracking records

    @Test
    fun injectionEntrySurvivesJson() {
        val entry = InjectionEntry("1", 1000L, "BPC-157", "250", "mcg", "Left delt", "v1", 0.1)
        assertEquals(entry, injectionFromJson(JSONObject(entry.toJson().toString())))
    }

    @Test
    fun injectionEntryWithoutVialSurvivesJson() {
        val entry = InjectionEntry("1", 1000L, "BPC-157", "250", "mcg", "Left delt")
        val restored = injectionFromJson(JSONObject(entry.toJson().toString()))
        assertNull(restored.vialId)
        assertNull(restored.volumeMl)
    }

    @Test
    fun kitLinkAndKitsSurviveJson() {
        val entry = InjectionEntry("1", 1000L, HGH_COMPOUND, "2", "IU", "", kitId = "k")
        assertEquals(entry, injectionFromJson(JSONObject(entry.toJson().toString())))
        val kit = HghKit("k", "Kit", 5, 36.0, 3.0, HghCadence.FIVE_TWO, 5L, finishedAtMillis = 9L)
        assertEquals(kit, kitFromJson(JSONObject(kit.toJson().toString())))
        assertNull(kitFromJson(JSONObject(kit.copy(finishedAtMillis = null).toJson().toString())).finishedAtMillis)
    }

    @Test
    fun vialAndReminderSurviveJson() {
        val vial = VialRecord("v", "Test", 10.0, 7.5, 5L, 9L)
        assertEquals(vial, vialFromJson(JSONObject(vial.toJson().toString())))
        val reminder = ReminderRecord("r", "Pin", "Daily (ED)", 5L, false)
        assertEquals(reminder, reminderFromJson(JSONObject(reminder.toJson().toString())))
    }

    @Test
    fun vialVolumeStaysWithinBounds() {
        val vial = VialRecord("v", "Test", 10.0, 1.0, 0L)
        assertEquals(0.0, vial.afterDraw(2.0).remainingMl, 0.0)
        assertEquals(10.0, vial.afterRestore(50.0).remainingMl, 0.0)
    }

    @Test
    fun discardDateIsChecked() {
        val vial = VialRecord("v", "Test", 10.0, 1.0, 0L, discardAtMillis = 100L)
        assertFalse(vial.isPastDiscard(99L))
        assertTrue(vial.isPastDiscard(100L))
        assertFalse(vial.copy(discardAtMillis = null).isPastDiscard(Long.MAX_VALUE))
    }

    @Test
    fun datePickerDayIsPreservedAcrossTimeZones() {
        val tokyo = TimeZone.getTimeZone("Asia/Tokyo")
        val utcDay = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            clear()
            set(2026, Calendar.JUNE, 15)
        }.timeInMillis
        val local = Calendar.getInstance(tokyo).apply {
            timeInMillis = utcDayToLocalMillis(utcDay, tokyo)
        }
        assertEquals(15, local.get(Calendar.DAY_OF_MONTH))
        assertEquals(utcDay, localDayToUtcMillis(utcDayToLocalMillis(utcDay, tokyo), tokyo))
    }

    // Backup

    private val keys = setOf("log", "vials")

    @Test
    fun backupRoundTrips() {
        val values = mapOf("log" to """[{"id":"1"}]""", "vials" to "[]")
        val read = readBackup(buildBackup(values, 123L), keys)
        assertEquals(values, (read as BackupRead.Valid).values)
    }

    @Test
    fun backupIgnoresUnknownKeys() {
        val text = buildBackup(mapOf("log" to "[]", "planted" to "[]"), 1L)
        assertEquals(setOf("log"), (readBackup(text, keys) as BackupRead.Valid).values.keys)
    }

    @Test
    fun malformedBackupsAreRejected() {
        assertTrue(readBackup("not json", keys) is BackupRead.Failed)
        assertTrue(readBackup("{}", keys) is BackupRead.Failed)
        assertTrue(readBackup("""{"format":0,"data":{"log":"[]"}}""", keys) is BackupRead.Failed)
        assertTrue(readBackup("""{"format":-2,"data":{"log":"[]"}}""", keys) is BackupRead.Failed)
        assertTrue(readBackup("""{"format":99,"data":{}}""", keys) is BackupRead.Failed)
        assertTrue(readBackup("""{"format":1,"data":{"other":"[]"}}""", keys) is BackupRead.Failed)
        assertTrue(readBackup("""{"format":1,"data":{"log":"not json"}}""", keys) is BackupRead.Failed)
    }

    @Test
    fun settingsRepositorySavesAndReadsValues() {
        val testStore = TestStore(folder.root)
        try {
            val settings = SettingsRepository(testStore.store)
            assertTrue(settings.darkMode)
            assertFalse(settings.appLock)
            assertFalse(settings.onboardingDone)

            settings.darkMode = false
            settings.appLock = true
            settings.onboardingDone = true
            settings.lastDestination = "CALCULATOR"

            assertFalse(settings.darkMode)
            assertTrue(settings.appLock)
            assertTrue(settings.onboardingDone)
            assertEquals("CALCULATOR", settings.lastDestination)
        } finally {
            testStore.close()
        }
    }

    @Test
    fun formatFixedEnforcesDotDecimal() {
        assertEquals("0.13", formatFixed(0.125, 2))
        assertEquals("2.50", formatFixed(2.5, 2))
    }

    @Test
    fun explicitJsonNullsOnOptionalFieldsDoNotDropRecords() {
        val entry = injectionFromJson(
            JSONObject("""{"id":"1","takenAt":1000,"compound":"Test","doseAmount":"100","doseUnit":"mg","site":"","vialId":null,"volumeMl":null,"reminderId":null}""")
        )
        assertNull(entry.vialId)
        assertNull(entry.volumeMl)
        assertNull(entry.reminderId)

        val vial = vialFromJson(
            JSONObject("""{"id":"v1","name":"Test","totalMl":10,"remainingMl":9,"mixedAt":1000,"discardAt":null,"plannedDrawMl":null,"plannedFrequencyLabel":null}""")
        )
        assertNull(vial.discardAtMillis)
        assertNull(vial.plannedDrawMl)
        assertNull(vial.plannedFrequencyLabel)

        val reminder = reminderFromJson(
            JSONObject("""{"id":"r1","label":"Test","frequencyLabel":"Daily (ED)","startMillis":1000,"enabled":true,"cycleWeeks":null,"presetName":null}""")
        )
        assertNull(reminder.cycleWeeks)
        assertNull(reminder.presetName)
    }

    @Test
    fun sharedCrossPlatformBackupFixtureParsesCleanly() {
        val fixture = File("../fixtures/backup-v1.json").takeIf { it.exists() }
            ?: File("fixtures/backup-v1.json")
        val read = readBackup(fixture.readText(), StoreKeys.backupKeys.toSet())
        assertTrue(read is BackupRead.Valid)
        val values = (read as BackupRead.Valid).values

        val cycles = parseJsonList(values[StoreKeys.SAVED_CYCLES], ::cycleFromJson)
        assertEquals(0, cycles.skipped)
        assertEquals("Winter Bulk", cycles.items.single().cycleName)

        val blends = parseJsonList(values[StoreKeys.SAVED_BLENDS], ::blendFromJson)
        assertEquals(0, blends.skipped)
        assertEquals("Wolverine", blends.items.single().presetName)

        val peptides = parsePeptides(values[StoreKeys.SAVED_PEPTIDES])
        assertEquals(0, peptides.skipped)
        assertEquals("Recovery", peptides.items.single().presetName)

        val log = parseJsonList(values[StoreKeys.LOG], ::injectionFromJson)
        assertEquals(0, log.skipped)
        assertNull(log.items.single().vialId)
        assertEquals("r1", log.items.single().reminderId)

        val vials = parseJsonList(values[StoreKeys.VIALS], ::vialFromJson)
        assertEquals(0, vials.skipped)
        assertNull(vials.items.single().discardAtMillis)

        val reminders = parseJsonList(values[StoreKeys.REMINDERS], ::reminderFromJson)
        assertEquals(0, reminders.skipped)
        assertEquals(listOf(0, 3), reminders.items.single().weekOffsets)

        val summary = summarizeBackup(values, read.exportedAtMillis)
        assertEquals(3, summary.presets)
        assertEquals(1, summary.logEntries)
        assertEquals(1, summary.vials)
        assertEquals(1, summary.reminders)
    }
}
