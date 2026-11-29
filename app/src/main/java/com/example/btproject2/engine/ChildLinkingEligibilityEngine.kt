package com.example.btproject2.engine

import com.example.btproject2.models.Person
import com.example.btproject2.service.FamilyRelationshipService
import java.util.Locale

/**
 * Unified, side-effect-free child linking & middle-name eligibility engine.
 *
 * Used across Add Member, Edit Member, and Member Detail so every screen applies the
 * exact same genealogical, Philippine civil law, age-feasibility, and middle-name rules
 * without logging spurious validation notifications while users browse candidates.
 */
object ChildLinkingEligibilityEngine {

    data class ChildLinkSelection(
        val child: Person,
        val relationshipType: String = "Biological",
        val allowSpouseCoParent: Boolean = false,
        val optFillMiddleName: String? = null
    )

    data class EligibleChildCandidate(
        val person: Person,
        val isAlreadyLinked: Boolean,
        val currentRelationshipType: String,
        val canBeBiological: Boolean,
        val canBeAdoptive: Boolean = true,
        val biologicalBlockedNote: String?,
        val slotSummary: String,
        val isSpouseChild: Boolean,
        val isSpousePriorUnion: Boolean,
        val defaultRelationshipType: String,
        val middleNameMatchesMother: Boolean,
        val motherBirthSurname: String,
        val canOptInFillBlankMiddleName: Boolean,
        val middleNameMismatchHeadsUp: String?,
        val sortPriority: Int
    )

    data class LockedChildCandidate(
        val person: Person,
        val reason: String
    )

    data class EligibilityPartition(
        val eligible: List<EligibleChildCandidate>,
        val locked: List<LockedChildCandidate>
    )

    fun evaluateCandidates(
        parent: Person,
        allMembers: List<Person>,
        alreadyLinkedIds: Set<String> = emptySet(),
        familyService: FamilyRelationshipService = FamilyRelationshipService(),
        includeDualAdoptiveCandidates: Boolean = false
    ): EligibilityPartition {
        val isFather = !parent.gender.equals("Female", ignoreCase = true)
        val role = if (isFather) "father" else "mother"
        val effectiveParentId = parent.id.trim().ifBlank { "__draft_parent__" }
        val effectiveParent = if (parent.id.isBlank()) parent.copy(id = effectiveParentId) else parent

        // Build complete map injecting the latest draft parent state (preserving Father, Mother, Spouse, Dates)
        val treeMap = allMembers.associateBy { it.id.trim() }.toMutableMap()
        treeMap[effectiveParentId] = effectiveParent
        val effectiveList = treeMap.values.toList()
        val normalizedMap = FamilyLinkValidator.normalizePersonMap(effectiveList)

        val parentYear = FamilyLinkValidator.extractYear(effectiveParent.birthDate)
        val motherBirthSurname = if (!isFather) effectiveParent.effectiveBirthSurname.trim() else ""
        val motherLabel = effectiveParent.firstName.trim().ifBlank { "Mother" }
        val normalizedAlreadyIds = alreadyLinkedIds.map { it.trim().lowercase(Locale.ROOT) }.toSet()

        val eligibleOut = mutableListOf<EligibleChildCandidate>()
        val lockedOut = mutableListOf<LockedChildCandidate>()

        for (candidate in allMembers) {
            val cleanCandId = candidate.id.trim()
            if (cleanCandId.isEmpty()) continue
            val isAlreadyLinked = cleanCandId.lowercase(Locale.ROOT) in normalizedAlreadyIds ||
                (!parent.id.isBlank() && (
                    FamilyLinkValidator.isSameId(candidate.fatherId, parent.id) ||
                    FamilyLinkValidator.isSameId(candidate.motherId, parent.id) ||
                    FamilyLinkValidator.isSameId(candidate.adoptiveFatherId, parent.id) ||
                    FamilyLinkValidator.isSameId(candidate.adoptiveMotherId, parent.id)
                ))

            // Self check (never listed even as locked child)
            if (parent.id.isNotBlank() && FamilyLinkValidator.isSameId(cleanCandId, effectiveParentId)) {
                lockedOut.add(LockedChildCandidate(candidate, "Cannot link a person as their own child"))
                continue
            }

            // Different family tree
            if (effectiveParent.treeId.isNotBlank() && candidate.treeId.isNotBlank() &&
                !FamilyLinkValidator.isSameId(effectiveParent.treeId, candidate.treeId)
            ) {
                lockedOut.add(LockedChildCandidate(candidate, "Belongs to a different family tree"))
                continue
            }

            // Spouse check
            if (!isAlreadyLinked && (effectiveParent.hasSpouseId(cleanCandId) || candidate.hasSpouseId(effectiveParentId))) {
                lockedOut.add(LockedChildCandidate(candidate, "Linked as your spouse — spouses cannot be linked as children"))
                continue
            }

            // Existing parent slots & structural kin checks on candidate
            val existingParents = FamilyLinkValidator.getExistingParentsInfo(candidate, effectiveList)
            val existingAdoptiveSlotId = if (isFather) candidate.effectiveAdoptiveFatherId() else candidate.effectiveAdoptiveMotherId()
            val hasOpenAdoptiveSlot = existingAdoptiveSlotId.isNullOrBlank() ||
                FamilyLinkValidator.isSameId(existingAdoptiveSlotId, effectiveParentId)

            if (!isAlreadyLinked) {
                if (FamilyLinkValidator.isSameId(cleanCandId, effectiveParent.fatherId) ||
                    FamilyLinkValidator.isSameId(cleanCandId, effectiveParent.motherId) ||
                    FamilyLinkValidator.isSameId(cleanCandId, effectiveParent.adoptiveFatherId) ||
                    FamilyLinkValidator.isSameId(cleanCandId, effectiveParent.adoptiveMotherId) ||
                    FamilyLinkValidator.isAncestorInCombinedGraph(cleanCandId, effectiveParentId, normalizedMap)
                ) {
                    lockedOut.add(LockedChildCandidate(candidate, "Registered as your parent or ancestor — cannot invert generations"))
                    continue
                }

                if (!includeDualAdoptiveCandidates && FamilyLinkValidator.isSiblingOf(effectiveParent, candidate)) {
                    lockedOut.add(LockedChildCandidate(candidate, "Registered as your sibling — cannot link a sibling as your biological child"))
                    continue
                }

                val isChildInLaw = effectiveList.any { ch ->
                    ch.hasAnyParent(effectiveParentId) &&
                        (ch.hasSpouseId(cleanCandId) || candidate.hasSpouseId(ch.id))
                }
                if (isChildInLaw) {
                    lockedOut.add(LockedChildCandidate(candidate, "Married to your child (in-law) — connect as spouse of child instead"))
                    continue
                }

                val bioSlotFilledByOther = if (isFather) {
                    existingParents.father != null && !FamilyLinkValidator.isSameId(existingParents.father.id, effectiveParentId)
                } else {
                    existingParents.mother != null && !FamilyLinkValidator.isSameId(existingParents.mother.id, effectiveParentId)
                }
                if (!includeDualAdoptiveCandidates) {
                    if (existingParents.hasTwoParents) {
                        lockedOut.add(
                            LockedChildCandidate(
                                candidate,
                                "Already has 2 parents linked (${existingParents.father?.firstName ?: "Father"} & ${existingParents.mother?.firstName ?: "Mother"})"
                            )
                        )
                        continue
                    }
                    if (bioSlotFilledByOther) {
                        val slotLabel = if (isFather) "Father" else "Mother"
                        val owner = if (isFather) existingParents.father else existingParents.mother
                        lockedOut.add(
                            LockedChildCandidate(
                                candidate,
                                "$slotLabel slot is already linked to ${owner?.standardDisplayName ?: "existing parent"}"
                            )
                        )
                        continue
                    }
                    if (FamilyLinkValidator.isDescendantOf(candidate.id, effectiveParentId, effectiveList)) {
                        lockedOut.add(LockedChildCandidate(candidate, "Already your grandchild or descendant — cannot skip generations"))
                        continue
                    }
                } else if (bioSlotFilledByOther && !hasOpenAdoptiveSlot) {
                    val slotLabel = if (isFather) "adoptive father" else "adoptive mother"
                    val ownerName = FamilyLinkValidator.findPersonInList(existingAdoptiveSlotId, effectiveList)?.standardDisplayName ?: "existing parent"
                    lockedOut.add(LockedChildCandidate(candidate, "Already has both biological parents and an $slotLabel ($ownerName)"))
                    continue
                }
            }

            val childYear = FamilyLinkValidator.extractYear(candidate.birthDate)
            if (!isAlreadyLinked && parentYear != null && childYear != null) {
                if (childYear < parentYear) {
                    lockedOut.add(LockedChildCandidate(candidate, "Older than parent (b. $childYear)"))
                    continue
                }
                if (childYear == parentYear) {
                    lockedOut.add(LockedChildCandidate(candidate, "Born in the same year as parent ($childYear)"))
                    continue
                }
            }

            val otherParent = if (isFather) existingParents.mother else existingParents.father
            val isSpouseChild = otherParent != null &&
                !FamilyLinkValidator.isSameId(otherParent.id, effectiveParentId) &&
                (effectiveParent.hasSpouseId(otherParent.id) || otherParent.hasSpouseId(effectiveParentId))

            val isSpousePriorUnion = if (otherParent != null && isSpouseChild) {
                val activeWithOther = FamilyLinkValidator.isSameId(effectiveParent.spouseId, otherParent.id) ||
                    FamilyLinkValidator.isSameId(otherParent.spouseId, effectiveParentId)
                val marriageYear = FamilyLinkValidator.extractYear(
                    effectiveParent.marriageRecordFor(otherParent.id)?.startDate?.ifBlank { effectiveParent.marriageDate }
                        ?: effectiveParent.marriageDate
                )
                !activeWithOther || (marriageYear != null && childYear != null && childYear < marriageYear)
            } else {
                false
            }

            // Check Biological & Adoptive feasibility cleanly against validators & service
            val candidateAsBio = if (isFather) candidate.copy(fatherRelationshipType = "Biological")
            else candidate.copy(motherRelationshipType = "Biological")
            val candidateAsAdopt = if (isFather) candidate.copy(fatherRelationshipType = "Adoptive")
            else candidate.copy(motherRelationshipType = "Adoptive")

            val bioLinkRes = FamilyLinkValidator.validateParentChild(
                parent = effectiveParent,
                child = candidateAsBio,
                role = role,
                allPersons = effectiveList,
                checkCoParents = !candidate.isVerifiedConsanguineousBirth,
                incomingRelationshipType = "Biological"
            )
            val bioSvcRes = runCatching {
                familyService.checkProposedRelationship(
                    type = FamilyRelationshipService.ProposedRelationshipType.BIOLOGICAL_CHILD,
                    primaryPersonId = effectiveParentId,
                    secondaryPersonId = cleanCandId,
                    tree = treeMap,
                    allowSpouseCoParent = isSpouseChild
                )
            }.getOrNull()

            val bioSlotFilledByOtherForAdopt = if (isFather) {
                existingParents.father != null && !FamilyLinkValidator.isSameId(existingParents.father.id, effectiveParentId)
            } else {
                existingParents.mother != null && !FamilyLinkValidator.isSameId(existingParents.mother.id, effectiveParentId)
            }
            val adoptLinkRes = if (bioSlotFilledByOtherForAdopt) {
                FamilyLinkValidator.validateAdoptiveParentSlot(
                    adopter = effectiveParent,
                    child = candidate,
                    role = if (isFather) "adoptive father" else "adoptive mother",
                    allPersons = effectiveList
                )
            } else {
                FamilyLinkValidator.validateParentChild(
                    parent = effectiveParent,
                    child = candidateAsAdopt,
                    role = role,
                    allPersons = effectiveList,
                    checkCoParents = !candidate.isVerifiedConsanguineousBirth,
                    incomingRelationshipType = "Adoptive"
                )
            }
            val adoptSvcRes = runCatching {
                familyService.checkProposedRelationship(
                    type = FamilyRelationshipService.ProposedRelationshipType.ADOPTIVE_CHILD,
                    primaryPersonId = effectiveParentId,
                    secondaryPersonId = cleanCandId,
                    tree = treeMap,
                    allowSpouseCoParent = isSpouseChild
                )
            }.getOrNull()

            val isDefaultModeRestrictedRelative = !includeDualAdoptiveCandidates && bioLinkRes.errors.any { err ->
                val t = err.title.lowercase(Locale.ROOT)
                "nephew" in t || "niece" in t || "grandparent" in t || "generational leap" in t || "collateral" in t
            }

            // For already-linked children, treat existing stored relationship as valid unless blocked by cycle/impossible edit
            val bioAllowed = isAlreadyLinked || (bioLinkRes.isValid && (bioSvcRes?.isAllowed != false))
            val adoptAllowed = isAlreadyLinked || (!isDefaultModeRestrictedRelative && adoptLinkRes.isValid && (adoptSvcRes?.isAllowed != false))

            if (!bioAllowed && !adoptAllowed) {
                val rawTitle = bioLinkRes.errors.firstOrNull()?.title
                    ?: bioSvcRes?.relationshipType
                    ?: adoptLinkRes.errors.firstOrNull()?.title
                    ?: adoptSvcRes?.relationshipType
                    ?: ""
                val rawMsg = bioLinkRes.errors.firstOrNull()?.message
                    ?: bioSvcRes?.reason
                    ?: adoptLinkRes.errors.firstOrNull()?.message
                    ?: adoptSvcRes?.reason
                    ?: "Restricted by family relationship rules"
                lockedOut.add(
                    LockedChildCandidate(
                        candidate,
                        formatConciseLockReason(rawTitle, rawMsg, otherParent)
                    )
                )
                continue
            }

            // Stored relationship type if already linked
            val storedRelType = when {
                !isAlreadyLinked -> ""
                isFather && FamilyLinkValidator.isSameId(candidate.adoptiveFatherId, parent.id) -> "Adoptive"
                !isFather && FamilyLinkValidator.isSameId(candidate.adoptiveMotherId, parent.id) -> "Adoptive"
                isFather && FamilyLinkValidator.isSameId(candidate.fatherId, parent.id) ->
                    normalizeLinkType(candidate.fatherRelationshipType)
                !isFather && FamilyLinkValidator.isSameId(candidate.motherId, parent.id) ->
                    normalizeLinkType(candidate.motherRelationshipType)
                else -> normalizeLinkType(
                    candidate.fatherRelationshipType.ifBlank { candidate.motherRelationshipType }
                )
            }

            val biologicalBlockedNote = if (!bioAllowed && adoptAllowed) {
                val rawTitle = bioLinkRes.errors.firstOrNull()?.title ?: bioSvcRes?.relationshipType.orEmpty()
                val rawMsg = bioLinkRes.errors.firstOrNull()?.message ?: bioSvcRes?.reason.orEmpty()
                if (existingParents.hasTwoParents || (if (isFather) existingParents.father != null else existingParents.mother != null)) {
                    "Adoptive slot: Preserves existing birth parent(s)"
                } else {
                    "Adoptive only: ${formatConciseLockReason(rawTitle, rawMsg, otherParent)}"
                }
            } else {
                null
            }

            // Middle Name Intelligence
            val childMid = candidate.middleName.trim()
            val middleNameMatchesMother = !isFather &&
                motherBirthSurname.isNotBlank() &&
                childMid.equals(motherBirthSurname, ignoreCase = true)

            val canOptInFillBlankMiddleName = !isFather &&
                motherBirthSurname.isNotBlank() &&
                childMid.isBlank() &&
                existingParents.father != null

            val middleNameMismatchHeadsUp = if (!isFather &&
                motherBirthSurname.isNotBlank() &&
                childMid.isNotBlank() &&
                !middleNameMatchesMother
            ) {
                "Middle name is \"$childMid\", while $motherLabel's birth surname is \"$motherBirthSurname\". Confirm Biological parentage, or switch to Adoptive."
            } else {
                null
            }

            val defaultRelationshipType = when {
                storedRelType.isNotEmpty() -> storedRelType
                !bioAllowed -> "Adoptive"
                isSpousePriorUnion && !middleNameMatchesMother -> "Adoptive"
                else -> "Biological"
            }

            val slotLabel = if (isFather) "Father" else "Mother"
            val otherLabel = if (isFather) "Mother" else "Father"
            val slotSummary = when {
                isAlreadyLinked -> buildString {
                    append("Currently linked ($defaultRelationshipType)")
                    if (otherParent != null) append(" · $otherLabel: ${otherParent.standardDisplayName}")
                }
                otherParent != null -> buildString {
                    append("Open $slotLabel slot · $otherLabel: ${otherParent.standardDisplayName}")
                    if (isSpousePriorUnion) append(" (Prior union)")
                    else if (isSpouseChild) append(" (Your spouse)")
                }
                else -> "No Father or Mother recorded yet"
            }

            val surnameMatchesParent = effectiveParent.lastName.isNotBlank() &&
                candidate.lastName.trim().equals(effectiveParent.lastName.trim(), ignoreCase = true)
            val matchesParentHint = middleNameMatchesMother || (isFather && surnameMatchesParent)

            val sortPriority = when {
                isAlreadyLinked -> 0
                isSpouseChild && matchesParentHint -> 1
                isSpouseChild -> 2
                matchesParentHint -> 3
                else -> 4
            }

            eligibleOut.add(
                EligibleChildCandidate(
                    person = candidate,
                    isAlreadyLinked = isAlreadyLinked,
                    currentRelationshipType = defaultRelationshipType,
                    canBeBiological = bioAllowed,
                    canBeAdoptive = adoptAllowed,
                    biologicalBlockedNote = biologicalBlockedNote,
                    slotSummary = slotSummary,
                    isSpouseChild = isSpouseChild,
                    isSpousePriorUnion = isSpousePriorUnion,
                    defaultRelationshipType = defaultRelationshipType,
                    middleNameMatchesMother = middleNameMatchesMother,
                    motherBirthSurname = motherBirthSurname,
                    canOptInFillBlankMiddleName = canOptInFillBlankMiddleName,
                    middleNameMismatchHeadsUp = middleNameMismatchHeadsUp,
                    sortPriority = sortPriority
                )
            )
        }

        val sortedEligible = eligibleOut.sortedWith(
            compareBy<EligibleChildCandidate> { it.sortPriority }
                .thenByDescending { FamilyLinkValidator.extractYear(it.person.birthDate) ?: Int.MIN_VALUE }
                .thenBy { it.person.formalFullName.lowercase(Locale.ROOT) }
        )

        val sortedLocked = lockedOut.sortedBy { it.person.formalFullName.lowercase(Locale.ROOT) }

        return EligibilityPartition(eligible = sortedEligible, locked = sortedLocked)
    }

    fun matchesSearchQuery(person: Person, query: String): Boolean {
        val q = query.trim().lowercase(Locale.ROOT)
        if (q.isEmpty()) return true
        val formal = person.formalFullName.lowercase(Locale.ROOT)
        val standard = person.standardDisplayName.lowercase(Locale.ROOT)
        val reverse = "${person.lastName} ${person.firstName}".trim().lowercase(Locale.ROOT)
        val middle = person.middleName.trim().lowercase(Locale.ROOT)
        val maiden = person.maidenName.trim().lowercase(Locale.ROOT)
        val suffix = person.suffix.trim().lowercase(Locale.ROOT)
        val birth = person.birthDate.trim().lowercase(Locale.ROOT)
        val place = person.birthPlace.trim().lowercase(Locale.ROOT)

        return formal.contains(q) ||
            standard.contains(q) ||
            reverse.contains(q) ||
            middle.contains(q) ||
            maiden.contains(q) ||
            suffix.contains(q) ||
            birth.contains(q) ||
            place.contains(q)
    }

    private fun normalizeLinkType(raw: String): String {
        return if (raw.equals("Adoptive", ignoreCase = true) || raw.equals("Adopted", ignoreCase = true)) {
            "Adoptive"
        } else {
            "Biological"
        }
    }

    private fun formatConciseLockReason(rawTitle: String, rawMessage: String, otherParent: Person?): String {
        val t = rawTitle.lowercase(Locale.ROOT)
        val m = rawMessage.lowercase(Locale.ROOT)
        return when {
            "in-law" in t || "affinity" in t || "son-in-law" in m || "daughter-in-law" in m ->
                "Married to your child (in-law) — connect as spouse of child instead"
            "cycle" in t || "inverted" in t || "ancestor" in m ->
                "Registered as parent or ancestor — cannot invert generations"
            "grandparent" in t || "generational leap" in t ->
                "Already your grandchild or descendant — cannot skip generations"
            "nephew" in t || "niece" in t || "uncle" in t || "aunt" in t || "cousin" in t || "collateral" in t ->
                "Close blood relative (uncle, aunt, niece/nephew, or cousin) cannot be linked as a biological child"
            "co-parent" in t || "co-parents" in m ->
                "Incompatible with child's existing parent (${otherParent?.firstName?.ifBlank { "other parent" } ?: "record"})"
            "post-mortem" in t || "posthumous" in m || "passed away" in m ->
                "Birth year conflicts with parent's passing date"
            "reproduction" in t || "12 years" in m ->
                "Age gap is under 12 years for a biological parent"
            else -> {
                val lines = rawMessage.lineSequence().map { it.trim() }.filter { it.isNotBlank() }.toList()
                lines.firstOrNull {
                    !it.startsWith("It's not possible to add", ignoreCase = true) &&
                        !it.startsWith("It’s not possible to add", ignoreCase = true)
                } ?: lines.firstOrNull() ?: "Restricted by family tree rules"
            }
        }
    }
}
