package com.example.btproject2

import com.example.btproject2.models.Person
import com.example.btproject2.utils.ArchiveVaultMetrics
import org.junit.Assert.assertEquals
import org.junit.Test

class ArchiveVaultMetricsTest {

    @Test
    fun computeCompletenessPercent_emptyListReturnsZero() {
        assertEquals(0, ArchiveVaultMetrics.computeCompletenessPercent(emptyList()))
    }

    @Test
    fun computeCompletenessPercent_computesAverageAcrossDocumentedFields() {
        val fullPerson = Person(
            id = "p1",
            firstName = "Renzy",
            lastName = "Bugarin",
            gender = "Male",
            birthDate = "1998-05-10",
            birthPlace = "Manila",
            fatherId = "p0"
        )
        val minimalPerson = Person(
            id = "p2",
            firstName = "Juan",
            lastName = "Bugarin",
            gender = "Male"
        )
        // fullPerson = 100, minimalPerson = 40 -> average = 70
        assertEquals(70, ArchiveVaultMetrics.computeCompletenessPercent(listOf(fullPerson, minimalPerson)))
    }

    @Test
    fun extractPreviewInitials_ordersOldestAndLimitsToMaxCount() {
        val p1 = Person(id = "1", firstName = "Juan", lastName = "Bugarin", createdAt = 100L)
        val p2 = Person(id = "2", firstName = "Rosario", lastName = "Ramos", createdAt = 200L)
        val p3 = Person(id = "3", firstName = "Antonio", lastName = "Bugarin", createdAt = 300L)
        val p4 = Person(id = "4", firstName = "Renzy", lastName = "Bugarin", createdAt = 400L)

        val result = ArchiveVaultMetrics.extractPreviewInitials(listOf(p4, p2, p1, p3), maxCount = 3)
        assertEquals(listOf("JB", "RR", "AB"), result)
    }

    @Test
    fun formatLineageStreamSubtitle_usesHonestCountsWithoutDeltaPlus() {
        assertEquals(
            "Living Bloodline Stream · 200 Members · 49 Surnames",
            ArchiveVaultMetrics.formatLineageStreamSubtitle(200, 49)
        )
        assertEquals(
            "Living Bloodline Stream · 1 Member · 1 Surname",
            ArchiveVaultMetrics.formatLineageStreamSubtitle(1, 1)
        )
    }
}
