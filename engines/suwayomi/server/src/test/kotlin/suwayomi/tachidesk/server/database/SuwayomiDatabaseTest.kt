package suwayomi.tachidesk.server.database

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SuwayomiDatabaseTest {
    @Test
    fun `new and YomiNexus databases are left alone`() {
        assertFalse(SuwayomiDatabase.isOfficial(emptyList()))
        assertFalse(SuwayomiDatabase.isOfficial(listOf("MangaAcquisitionPolicy", "MangaAcquisitionPolicySyncYomi")))
    }

    @Test
    fun `official databases are recognized by their migration names`() {
        assertTrue(SuwayomiDatabase.isOfficial(listOf("FixSecondsFallbackUploadDate")))
        assertTrue(SuwayomiDatabase.isOfficial(listOf("FixSecondsFallbackUploadDate", "AddUsers", "AddChapterIndexes")))
    }

    @Test
    fun `an official database with unknown migrations is refused`() {
        assertThrows(IllegalStateException::class.java) {
            SuwayomiDatabase.isOfficial(listOf("FixSecondsFallbackUploadDate", "AddUsers", "SomethingNew"))
        }
    }
}
