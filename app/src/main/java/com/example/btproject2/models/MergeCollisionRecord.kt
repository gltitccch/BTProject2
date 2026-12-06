package com.example.btproject2.models

import com.google.firebase.firestore.IgnoreExtraProperties
import java.security.MessageDigest

/**
 * MergeCollisionRecord — Represents a deadlocked branch merge conflict that was blocked
 * by the validation engine and escalated to the Admin Ops Desk.
 */
@IgnoreExtraProperties
data class MergeCollisionRecord(
    val id: String = "",
    val sourceTree1Id: String = "",
    val sourceTree1Name: String = "",
    val sourceTree2Id: String = "",
    val sourceTree2Name: String = "",
    val personAId: String = "",
    val personAName: String = "",
    val personBId: String = "",
    val personBName: String = "",
    val conflictType: String = "MERGE_BLOCKED",
    val conflictSummary: String = "",
    val conflictDetails: String = "",
    val suggestedResolution: String = "",
    val escalatedBy: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val status: String = STATUS_OPEN,
    val resolvedAt: Long = 0L,
    val resolvedBy: String = "",
    val occurrenceCount: Int = 1
) {
    data class GroupedDocket(
        val primary: MergeCollisionRecord,
        val allIds: List<String>,
        val totalOccurrences: Int
    )

    companion object {
        const val STATUS_OPEN = "OPEN"
        const val STATUS_RESOLVED = "RESOLVED"

        /**
         * Builds an order-independent fingerprint for a merge conflict so repeated
         * retries of the same blocked merge collapse into one escalation record.
         */
        fun buildConflictGroupKey(record: MergeCollisionRecord): String {
            val trees = listOf(
                record.sourceTree1Id.ifBlank { record.sourceTree1Name },
                record.sourceTree2Id.ifBlank { record.sourceTree2Name }
            ).map { it.trim().lowercase() }.sorted()

            val people = listOf(
                record.personAId.ifBlank { record.personAName },
                record.personBId.ifBlank { record.personBName }
            ).map { it.trim().lowercase() }.sorted()

            val typeKey = record.conflictType.trim().lowercase().ifBlank { "merge_blocked" }
            val fallbackSummary = if (people.all { it.isBlank() }) {
                record.conflictSummary.trim().lowercase()
            } else {
                ""
            }
            return listOf(trees.joinToString("::"), people.joinToString("::"), typeKey, fallbackSummary)
                .joinToString("|")
        }

        /**
         * Deterministic Firestore document ID for a unique conflict pair.
         */
        fun buildDeterministicDocId(record: MergeCollisionRecord): String {
            val key = buildConflictGroupKey(record)
            val digest = MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8))
            val hex = digest.joinToString("") { "%02x".format(it) }
            return "col_${hex.take(20)}"
        }

        /**
         * Collapses existing duplicate escalation documents in Firestore into a single
         * grouped docket carrying all matching document IDs and total repeat count.
         */
        fun groupDuplicates(records: List<MergeCollisionRecord>): List<GroupedDocket> {
            if (records.isEmpty()) return emptyList()
            return records
                .groupBy { buildConflictGroupKey(it) }
                .values
                .mapNotNull { group ->
                    val primary = group.maxByOrNull { it.createdAt } ?: return@mapNotNull null
                    val ids = group.map { it.id }.filter { it.isNotBlank() }.distinct()
                    val total = group.sumOf { it.occurrenceCount.coerceAtLeast(1) }
                    GroupedDocket(primary = primary, allIds = ids, totalOccurrences = total)
                }
                .sortedByDescending { it.primary.createdAt }
        }
    }
}
