package com.example.dosagecalculator

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RoomAndCsvTest {
    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var testStore: TestStore

    @Before
    fun setUp() {
        testStore = TestStore(folder.root)
    }

    @After
    fun tearDown() {
        testStore.close()
    }

    @Test
    fun csvExportFormatsEntriesCorrectly() {
        val repo = TrackingRepository(testStore.store)
        val entries = listOf(
            InjectionEntry("1", 1700000000000L, "HGH (Somatropin)", "2.0", "IU", "Abdomen", "kit-1"),
            InjectionEntry("2", 1700003600000L, "BPC-157", "250", "mcg", "Thigh", null)
        )
        val csv = repo.exportLogsToCsv(entries)
        assertTrue(csv.contains("Date,Time,Compound,Dose Amount,Unit,Site,Kit ID"))
        assertTrue(csv.contains("HGH (Somatropin)"))
        assertTrue(csv.contains("BPC-157"))
    }

    @Test
    fun dataStoreLogsMigrateToRoomAndPersist() {
        val repo = TrackingRepository(testStore.store)
        val entry = InjectionEntry("test-1", 1700000000000L, "Test Compound", "1.0", "mg", "Arm", null)
        repo.saveLog(listOf(entry))

        assertEquals(1, repo.log().items.size)
        assertEquals("Test Compound", repo.log().items.first().compound)
    }
}
