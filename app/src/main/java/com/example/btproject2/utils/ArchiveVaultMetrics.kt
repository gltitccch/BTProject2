package com.example.btproject2.utils

import com.example.btproject2.models.Person
import kotlin.math.roundToInt

/**
 * Pure Kotlin read-only formatting and metrics helpers for the Five-Pillar Style C UI hubs.
 * Contains zero Firestore or Android View dependencies so behavior stays deterministic and unit-testable.
 */
object ArchiveVaultMetrics {

    /**
     * Computes an honest profile completeness percentage (0..100) across active tree members
     * based on documented birthDate, gender, birthPlace, family links, and portrait/bio metadata.
     */
    fun computeCompletenessPercent(persons: List<Person>): Int {
        if (persons.isEmpty()) return 0
        var totalScore = 0
        for (p in persons) {
            var memberScore = 0
            if (p.firstName.isNotBlank() && p.lastName.isNotBlank()) memberScore += 20
            if (p.gender.isNotBlank()) memberScore += 20
            if (p.birthDate.isNotBlank()) memberScore += 20
            if (!p.fatherId.isNullOrBlank() || !p.motherId.isNullOrBlank() || !p.spouseId.isNullOrBlank()) {
                memberScore += 20
            }
            if (p.birthPlace.isNotBlank() || p.photoBase64.isNotBlank() || p.photoUri.isNotBlank() || p.biography.isNotBlank()) {
                memberScore += 20
            }
            totalScore += memberScore
        }
        return (totalScore.toFloat() / persons.size).roundToInt().coerceIn(0, 100)
    }

    /**
     * Extracts up to [maxCount] real initials from active tree members for visual medallion previews.
     */
    fun extractPreviewInitials(persons: List<Person>, maxCount: Int = 5): List<String> {
        if (persons.isEmpty() || maxCount <= 0) return emptyList()
        val ordered = persons.sortedBy { it.createdAt }
        return ordered.take(maxCount).map { person ->
            val f = person.firstName.trim().firstOrNull()?.uppercaseChar()?.toString() ?: ""
            val l = person.lastName.trim().firstOrNull()?.uppercaseChar()?.toString() ?: ""
            (f + l).ifBlank { "KM" }
        }
    }

    /**
     * Returns whether each extracted preview slot corresponds to a female member (for subtle rose ring styling).
     */
    fun extractPreviewIsFemaleFlags(persons: List<Person>, maxCount: Int = 5): List<Boolean> {
        if (persons.isEmpty() || maxCount <= 0) return emptyList()
        return persons.sortedBy { it.createdAt }
            .take(maxCount)
            .map { it.gender.equals("Female", ignoreCase = true) }
    }

    /**
     * Formats the honest Home hero subtitle without misleading delta `+` symbols on surname counts.
     */
    fun formatLineageStreamSubtitle(memberCount: Int, surnameCount: Int): String {
        val mLabel = if (memberCount == 1) "Member" else "Members"
        val sLabel = if (surnameCount == 1) "Surname" else "Surnames"
        return "Living Bloodline Stream · $memberCount $mLabel · $surnameCount $sLabel"
    }
}
