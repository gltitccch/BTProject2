package com.example.btproject2.models

import com.google.firebase.firestore.Exclude
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.PropertyName

@IgnoreExtraProperties
data class MarriageRecord(
    val spouseId: String = "",
    val startDate: String = "",
    val endDate: String = "",
    val status: String = "Active" // "Active", "Widowed", "Annulled", "Divorced"
)

@IgnoreExtraProperties
data class Person(
    val id: String = "",
    val firstName: String = "",
    val middleName: String = "",
    val lastName: String = "",
    val maidenName: String = "",
    val suffix: String = "",
    val gender: String = "",
    val birthDate: String = "",
    val birthPlace: String = "",
    val motherId: String? = null,
    val fatherId: String? = null,
    val spouseId: String? = null,
    val formerSpouseIds: List<String> = emptyList(),
    val marriageRecords: List<MarriageRecord> = emptyList(),
    val treeId: String = "",
    val createdBy: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val maritalStatus: String = "Single",
    @get:PropertyName("isLiving") @set:PropertyName("isLiving") var isLiving: Boolean = true,
    val deathDate: String = "",
    val deathPlace: String = "",
    val biography: String = "",
    @get:PropertyName("isPrivate") @set:PropertyName("isPrivate") var isPrivate: Boolean = false,
    val marriageDate: String = "",
    val fatherRelationshipType: String = "Biological",
    val motherRelationshipType: String = "Biological",
    val photoUri: String = "",
    val photoBase64: String = "",
    val documents: List<AttachedDocument> = emptyList(),
    val voiceCapsules: List<VoiceCapsule> = emptyList(),
    val updatedAt: Long = 0L,
    val hasTimelineConflict: Boolean = false,
    val lineageRole: String = "",
    @get:PropertyName("isVerifiedConsanguineousBirth") @set:PropertyName("isVerifiedConsanguineousBirth")
    var isVerifiedConsanguineousBirth: Boolean = false,
    val consanguineousParentageNote: String = "",
    val adoptiveFatherId: String? = null,
    val adoptiveMotherId: String? = null,
    // PSA Municipal Form No. 102 (Items 5a, 5b, 5c) — Strictly Optional & Backward-Compatible
    val birthOrder: Int? = null,
    val birthType: String = "Single", // "Single", "Twin", "Triplet", "Multiple"
    val multipleBirthOrder: Int? = null, // 1 = 1st delivered, 2 = 2nd, 3 = 3rd
    val twinGroupId: String = "",
    @get:PropertyName("isIdenticalTwin") @set:PropertyName("isIdenticalTwin")
    var isIdenticalTwin: Boolean = false,
    // PSA Form 102 Offline Reference Validation (RA 10173 Privacy-First — Strictly Optional)
    val birthCertVerificationStatus: String = "NONE", // "NONE", "VERIFIED_EXACT", "VERIFIED_TYPO_KEPT", "VERIFIED_TYPO_ADOPTED"
    val birthCertRegistryNo: String = "",
    val birthCertSpellingNote: String = "",
    @get:PropertyName("birthCertPhotoStored") @set:PropertyName("birthCertPhotoStored")
    var birthCertPhotoStored: Boolean = false,
    val birthCertCheckedAt: Long = 0L,
    // Origin personal tree ID preserved on cloned Master Clan members for accurate Same-Relative bridge protection
    val mergedOriginTreeId: String = ""
) {
    @get:Exclude
    val middleInitial: String
        get() = middleName.trim().firstOrNull()?.uppercaseChar()?.let { "$it." } ?: ""

    @get:Exclude
    val effectiveBirthSurname: String
        get() = maidenName.trim().ifEmpty { lastName.trim() }

    @get:Exclude
    val formalFullName: String
        get() = listOf(firstName.trim(), middleName.trim(), lastName.trim(), suffix.trim())
            .filter { it.isNotEmpty() }
            .joinToString(" ")

    @get:Exclude
    val standardDisplayName: String
        get() = listOf(firstName.trim(), middleInitial, lastName.trim(), suffix.trim())
            .filter { it.isNotEmpty() }
            .joinToString(" ")

    @get:Exclude
    val avatarMonogram: String
        get() {
            val f = firstName.trim().firstOrNull()?.uppercaseChar()
            val m = middleName.trim().firstOrNull()?.uppercaseChar()
            val l = lastName.trim().firstOrNull()?.uppercaseChar()
            return when {
                f != null && m != null && l != null -> "$f$m$l"
                f != null && l != null -> "$f$l"
                f != null -> "$f"
                l != null -> "$l"
                else -> "?"
            }
        }

    /**
     * Returns all recorded spouse IDs (both the current/latest [spouseId] and any [formerSpouseIds]),
     * preserving order and removing blanks or duplicates.
     */
    @Exclude
    fun allSpouseIds(): List<String> {
        val result = mutableListOf<String>()
        if (!spouseId.isNullOrBlank()) {
            result.add(spouseId.trim())
        }
        for (fId in formerSpouseIds) {
            val trimmed = fId.trim()
            if (trimmed.isNotEmpty() && result.none { it.equals(trimmed, ignoreCase = true) }) {
                result.add(trimmed)
            }
        }
        return result
    }

    /**
     * Returns true if [targetId] matches either the current [spouseId] or any ID in [formerSpouseIds].
     */
    @Exclude
    fun hasSpouseId(targetId: String?): Boolean {
        if (targetId.isNullOrBlank()) return false
        val target = targetId.trim()
        return allSpouseIds().any { it.equals(target, ignoreCase = true) }
    }

    /**
     * Returns a new [Person] with [newSpouseId] set as the active [spouseId], while automatically
     * preserving any previous [spouseId] inside [formerSpouseIds] so remarriage never erases a 1st spouse.
     */
    @Exclude
    fun withLinkedSpouse(newSpouseId: String, newMaritalStatus: String = "Married"): Person {
        val cleanNew = newSpouseId.trim()
        val updatedFormer = formerSpouseIds
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.equals(cleanNew, ignoreCase = true) }
            .toMutableList()
        val prevSpouse = spouseId?.trim()
        if (!prevSpouse.isNullOrEmpty() &&
            !prevSpouse.equals(cleanNew, ignoreCase = true) &&
            updatedFormer.none { it.equals(prevSpouse, ignoreCase = true) }
        ) {
            updatedFormer.add(prevSpouse)
        }
        return copy(
            spouseId = cleanNew,
            formerSpouseIds = updatedFormer,
            maritalStatus = newMaritalStatus
        )
    }

    /**
     * Appends [formerId] into [formerSpouseIds] without overwriting an active [spouseId].
     * Used when a historical/deceased prior spouse is linked retroactively.
     */
    @Exclude
    fun withAddedFormerSpouse(formerId: String): Person {
        val cleanFormer = formerId.trim()
        if (cleanFormer.isEmpty() || spouseId?.trim()?.equals(cleanFormer, ignoreCase = true) == true) {
            return this
        }
        val updatedFormer = formerSpouseIds
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toMutableList()
        if (updatedFormer.none { it.equals(cleanFormer, ignoreCase = true) }) {
            updatedFormer.add(cleanFormer)
        }
        return copy(formerSpouseIds = updatedFormer)
    }

    /**
     * Finds the recorded [MarriageRecord] for [targetSpouseId], if present.
     */
    @Exclude
    fun marriageRecordFor(targetSpouseId: String?): MarriageRecord? {
        if (targetSpouseId.isNullOrBlank()) return null
        val target = targetSpouseId.trim()
        return marriageRecords.firstOrNull { it.spouseId.trim().equals(target, ignoreCase = true) }
    }

    /**
     * Upserts a [MarriageRecord] for a specific spouse while preserving existing records
     * for other spouses so per-marriage start/end dates and statuses never bleed across unions.
     */
    @Exclude
    fun withUpdatedMarriageRecord(record: MarriageRecord): Person {
        val cleanSpouse = record.spouseId.trim()
        if (cleanSpouse.isEmpty()) return this
        val cleanRecord = record.copy(
            spouseId = cleanSpouse,
            startDate = record.startDate.trim(),
            endDate = record.endDate.trim(),
            status = record.status.trim().ifEmpty { "Active" }
        )
        val filtered = marriageRecords.filterNot { it.spouseId.trim().equals(cleanSpouse, ignoreCase = true) }
        return copy(marriageRecords = filtered + cleanRecord)
    }

    /**
     * Returns the biological father ID only when [fatherRelationshipType] is biological (or blank).
     */
    @Exclude
    fun effectiveBiologicalFatherId(): String? {
        val raw = fatherId?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val type = fatherRelationshipType.trim()
        return if (type.isEmpty() || type.equals("Biological", ignoreCase = true)) raw else null
    }

    /**
     * Returns the biological mother ID only when [motherRelationshipType] is biological (or blank).
     */
    @Exclude
    fun effectiveBiologicalMotherId(): String? {
        val raw = motherId?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val type = motherRelationshipType.trim()
        return if (type.isEmpty() || type.equals("Biological", ignoreCase = true)) raw else null
    }

    /**
     * Returns the adoptive father ID across both dual-parentage (`adoptiveFatherId`) and legacy single-slot (`fatherRelationshipType == "Adoptive"/"Adopted"`) formats.
     */
    @Exclude
    fun effectiveAdoptiveFatherId(): String? {
        val dual = adoptiveFatherId?.trim()?.takeIf { it.isNotEmpty() }
        if (dual != null) return dual
        val legacy = fatherId?.trim()?.takeIf { it.isNotEmpty() }
        return if (legacy != null && isAdoptiveRelType(fatherRelationshipType)) legacy else null
    }

    /**
     * Returns the adoptive mother ID across both dual-parentage (`adoptiveMotherId`) and legacy single-slot (`motherRelationshipType == "Adoptive"/"Adopted"`) formats.
     */
    @Exclude
    fun effectiveAdoptiveMotherId(): String? {
        val dual = adoptiveMotherId?.trim()?.takeIf { it.isNotEmpty() }
        if (dual != null) return dual
        val legacy = motherId?.trim()?.takeIf { it.isNotEmpty() }
        return if (legacy != null && isAdoptiveRelType(motherRelationshipType)) legacy else null
    }

    private fun isAdoptiveRelType(raw: String): Boolean {
        val trimmed = raw.trim()
        return trimmed.equals("Adoptive", ignoreCase = true) || trimmed.equals("Adopted", ignoreCase = true)
    }

    /**
     * Returns deduplicated IDs of all biological parents (father and mother).
     */
    @Exclude
    fun allBiologicalParentIds(): List<String> = deduplicateIds(listOfNotNull(
        effectiveBiologicalFatherId(),
        effectiveBiologicalMotherId()
    ))

    /**
     * Returns deduplicated IDs of all adoptive parents across both dual and legacy slots.
     */
    @Exclude
    fun allAdoptiveParentIds(): List<String> = deduplicateIds(listOfNotNull(
        effectiveAdoptiveFatherId(),
        effectiveAdoptiveMotherId()
    ))

    /**
     * Returns deduplicated IDs of all assigned parents (biological, adoptive, and step).
     */
    @Exclude
    fun allParentIds(): List<String> = deduplicateIds(listOfNotNull(
        fatherId?.trim()?.takeIf { it.isNotEmpty() },
        motherId?.trim()?.takeIf { it.isNotEmpty() },
        adoptiveFatherId?.trim()?.takeIf { it.isNotEmpty() },
        adoptiveMotherId?.trim()?.takeIf { it.isNotEmpty() }
    ))

    @Exclude
    fun hasBiologicalParent(targetId: String?): Boolean {
        val target = targetId?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        return allBiologicalParentIds().any { it.equals(target, ignoreCase = true) }
    }

    @Exclude
    fun hasAdoptiveParent(targetId: String?): Boolean {
        val target = targetId?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        return allAdoptiveParentIds().any { it.equals(target, ignoreCase = true) }
    }

    @Exclude
    fun hasAnyParent(targetId: String?): Boolean {
        val target = targetId?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        return allParentIds().any { it.equals(target, ignoreCase = true) }
    }

    /**
     * Returns true when explicit dual adoptive parentage (`adoptiveFatherId` or `adoptiveMotherId`) is recorded.
     */
    @Exclude
    fun hasDualAdoptiveParentage(): Boolean {
        return !adoptiveFatherId.isNullOrBlank() || !adoptiveMotherId.isNullOrBlank()
    }

    /**
     * Returns true when this member is recorded as part of a multiple birth (Twin, Triplet, or Multiple).
     */
    @Exclude
    fun isMultipleBirth(): Boolean {
        val norm = birthType.trim()
        return norm.isNotEmpty() && !norm.equals("Single", ignoreCase = true)
    }

    /**
     * Returns true when this member's core identity was cross-checked offline against
     * a Philippine PSA Municipal Form No. 102 (Certificate of Live Birth).
     */
    @Exclude
    fun isBirthCertVerified(): Boolean {
        val norm = birthCertVerificationStatus.trim().uppercase()
        return norm == "VERIFIED_EXACT" || norm == "VERIFIED_TYPO_KEPT" || norm == "VERIFIED_TYPO_ADOPTED"
    }

    private fun deduplicateIds(ids: List<String>): List<String> {
        val result = mutableListOf<String>()
        for (raw in ids) {
            val clean = raw.trim()
            if (clean.isNotEmpty() && result.none { it.equals(clean, ignoreCase = true) }) {
                result.add(clean)
            }
        }
        return result
    }
}
