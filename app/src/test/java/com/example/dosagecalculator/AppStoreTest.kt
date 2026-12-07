package com.example.dosagecalculator

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The DataStore-backed store, migrations and backup restore, on real files. */
class AppStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun <T> withStore(block: (AppStore) -> T): T {
        val test = TestStore(folder.root)
        try {
            return block(test.store)
        } finally {
            test.close()
        }
    }

    @Test
    fun editsAreReadableAtOnceAndOnDiskAfterReopening() {
        withStore { store ->
            store.putString("a", "1")
            store.putBoolean("b", true)
            assertEquals("1", store.string("a"))
        }
        withStore { store ->
            assertEquals("1", store.string("a"))
            assertTrue(store.boolean("b", false))
        }
    }

    @Test
    fun aBurstOfEditsEndsOnTheLastValue() {
        // Like typing into a field: every keystroke is an edit, and only the last one matters.
        withStore { store -> (1..500).forEach { store.putString("dose", it.toString()) } }
        withStore { store -> assertEquals("500", store.string("dose")) }
    }

    @Test
    fun removingAKeyPersists() {
        withStore { it.putString("a", "1") }
        withStore { it.putString("a", null) }
        withStore { assertNull(it.string("a")) }
    }

    @Test
    fun migrationTurnsTheLegacyKitIntoKitsAndLogEntries() {
        withStore { store ->
            store.putString(StoreKeys.LEGACY_HGH_KIT, """{"id":"old","dailyDoseIu":2,"doseLog":{"2026-11-01":2,"2026-11-02":2}}""")
            Migrations.run(store)
            val tracking = TrackingRepository(store)
            assertNull(store.string(StoreKeys.LEGACY_HGH_KIT))
            assertEquals(Migrations.CURRENT_VERSION, store.int(StoreKeys.SCHEMA_VERSION))
            assertEquals("old", tracking.kits().items.single().id)
            assertEquals(2, tracking.log().items.count { it.kitId == "old" })

            Migrations.run(store)
            assertEquals("a second run changes nothing", 2, tracking.log().items.size)
        }
    }

    @Test
    fun restoringABackupReplacesEverythingAndReschedulesReminders() = runBlocking {
        val alarms = FakeAlarms()
        withStore { store ->
            val tracking = TrackingRepository(store)
            val backup = BackupManager(store, tracking, alarms)
            tracking.saveReminders(listOf(ReminderRecord("old", "Old", DEFAULT_FREQUENCY.label, 0L, true)))
            CalculatorRepository(store).saveActiveStack(DEFAULT_STACK)

            val incoming = mapOf(
                StoreKeys.REMINDERS to listToJson(listOf(ReminderRecord("new", "New", DEFAULT_FREQUENCY.label, 0L, true))) { it.toJson() },
                // An old backup still carries the single kit; it's upgraded on the way in.
                StoreKeys.LEGACY_HGH_KIT to """{"id":"old-kit","doseLog":{"2026-11-01":2}}"""
            )
            assertTrue(runBlocking { backup.replaceAll(incoming) })

            assertEquals(listOf("old"), alarms.cancelled)
            assertEquals(listOf("new"), alarms.scheduled)
            assertNull("keys missing from the backup are cleared", store.string(StoreKeys.ACTIVE_STACK))
            assertEquals("old-kit", tracking.kits().items.single().id)
            assertEquals(1, tracking.log().items.size)
            assertTrue(StoreKeys.HGH_KITS in backup.currentValues())
        }
        withStore { store -> assertEquals("new", TrackingRepository(store).reminders().items.single().id) }
    }

    @Test
    fun backupsOnlyAcceptKnownKeys() {
        val text = buildBackup(mapOf(StoreKeys.LOG to "[]", StoreKeys.APP_LOCK to "[]"), 1L)
        val read = readBackup(text, StoreKeys.restorableKeys.toSet()) as BackupRead.Valid
        assertEquals(setOf(StoreKeys.LOG), read.values.keys)
    }
}
