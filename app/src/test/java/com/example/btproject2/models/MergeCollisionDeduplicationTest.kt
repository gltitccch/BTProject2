package com.example.btproject2.models

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MergeCollisionDeduplicationTest {

    @Test
    fun `deterministic doc id is identical when trees or people are swapped`() {
        val first = MergeCollisionRecord(
            sourceTree1Id = "tree_alpha",
            sourceTree2Id = "tree_beta",
            personAId = "p_agustine",
            personAName = "Agustine Emmanuel Reyes",
            personBId = "p_rizaldy",
            personBName = "Rizaldy Cortes",
            conflictType = "GENERATIONAL_PARADOX"
        )
        val swapped = MergeCollisionRecord(
            sourceTree1Id = "TREE_BETA",
            sourceTree2Id = "tree_alpha ",
            personAId = "p_rizaldy",
            personAName = "Rizaldy Cortes",
            personBId = "P_AGUSTINE",
            personBName = "Agustine Emmanuel Reyes",
            conflictType = "generational_paradox"
        )

        assertEquals(
            MergeCollisionRecord.buildConflictGroupKey(first),
            MergeCollisionRecord.buildConflictGroupKey(swapped)
        )
        assertEquals(
            MergeCollisionRecord.buildDeterministicDocId(first),
            MergeCollisionRecord.buildDeterministicDocId(swapped)
        )
        assertTrue(MergeCollisionRecord.buildDeterministicDocId(first).startsWith("col_"))
    }

    @Test
    fun `different conflicts produce distinct deterministic doc ids`() {
        val conflictA = MergeCollisionRecord(
            sourceTree1Id = "tree_1",
            sourceTree2Id = "tree_2",
            personAName = "Agustine Emmanuel Reyes",
            personBName = "Rizaldy Cortes",
            conflictType = "GENERATIONAL_PARADOX"
        )
        val conflictB = conflictA.copy(personAName = "Maria Clara Reyes")

        assertNotEquals(
            MergeCollisionRecord.buildDeterministicDocId(conflictA),
            MergeCollisionRecord.buildDeterministicDocId(conflictB)
        )
    }

    @Test
    fun `groupDuplicates collapses legacy duplicate escalations and sums occurrences`() {
        val older = MergeCollisionRecord(
            id = "doc_JLAC",
            sourceTree1Id = "tree_ojeda",
            sourceTree2Id = "tree_reyes",
            personAName = "Agustine Emmanuel Reyes",
            personBName = "Rizaldy Cortes",
            conflictType = "MERGE_BLOCKED",
            conflictSummary = "Birth year paradox",
            createdAt = 1000L,
            occurrenceCount = 1
        )
        val newer = older.copy(
            id = "doc_LLKA",
            createdAt = 5000L,
            occurrenceCount = 2
        )
        val distinct = MergeCollisionRecord(
            id = "doc_9999",
            sourceTree1Id = "tree_ojeda",
            sourceTree2Id = "tree_santos",
            personAName = "Juan Santos",
            personBName = "Pedro Santos",
            conflictType = "CYCLE_DETECTED",
            createdAt = 3000L,
            occurrenceCount = 1
        )

        val grouped = MergeCollisionRecord.groupDuplicates(listOf(older, distinct, newer))

        assertEquals(2, grouped.size)
        // Sorted descending by newest primary timestamp
        assertEquals("doc_LLKA", grouped[0].primary.id)
        assertEquals(3, grouped[0].totalOccurrences)
        assertEquals(setOf("doc_JLAC", "doc_LLKA"), grouped[0].allIds.toSet())

        assertEquals("doc_9999", grouped[1].primary.id)
        assertEquals(1, grouped[1].totalOccurrences)
        assertEquals(listOf("doc_9999"), grouped[1].allIds)
    }
}
