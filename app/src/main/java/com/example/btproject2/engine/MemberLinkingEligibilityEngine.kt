package com.example.btproject2.engine

import com.example.btproject2.engine.ChildLinkingEligibilityEngine.ChildLinkSelection
import com.example.btproject2.models.Person
import com.example.btproject2.utils.SpouseValidationMessageHelper
import java.util.Locale

/**
 * Unified, side-effect-free eligibility engine for Father, Mother, and Spouse selection.
 *
 * Mirrors [ChildLinkingEligibilityEngine] so every link picker across Add Member, Edit Member,
 * Member Detail, and Interactive Tree partitions candidates into [eligible] vs. [restricted]
 * with clear plain-English lock reasons BEFORE the user can pick an impossible relative.
 *
 * Injects the live form draft (including unsaved [selectedChildLinks], selected parents/spouse,
 * and edited dates) into a virtual snapshot of the family tree so circular loops (such as
 * selecting a linked child as Mother/Father) are blocked immediately on the spot.
 */
object MemberLinkingEligibilityEngine {

    enum class LinkRole {
        FATHER,
        MOTHER,
        ADOPTIVE_FATHER,
        ADOPTIVE_MOTHER,
        SPOUSE
    }

    data class EligibleLinkCandidate(
        val person: Person,
        val isCurrentlySelected: Boolean,
        val subtitle: String,
        val sortPriority: Int,
        val isLegallyUnacceptableReview: Boolean = false,
        val legalWarningBadge: String? = null,
        val adoptionBadgeLabel: String? = null,
        val jointSpouseBadgeLabel: String? = null,
        val requiredJointSpouse: Person? = null
    )

    data class RestrictedLinkCandidate(
        val person: Person,
        val reason: String
    )

    data class LinkEligibilityPartition(
        val role: LinkRole,
        val eligible: List<EligibleLinkCandidate>,
        val restricted: List<RestrictedLinkCandidate>
    )

    /**
     * Builds a virtual, side-effect-free tree snapshot containing [draftPerson] (assigned a stable
     * temporary ID if unsaved) plus every child in [selectedChildLinks] wired to [draftPerson].
     */
    fun buildVirtualTreeSnapshot(
        draftPerson: Person,
        allMembers: List<Person>,
        selectedChildLinks: List<ChildLinkSelection> = emptyList()
    ): Pair<Person, List<Person>> {
        val effectiveId = draftPerson.id.trim().ifBlank { "__draft_member__" }
        val effectiveDraft = if (draftPerson.id.isBlank()) draftPerson.copy(id = effectiveId) else draftPerson
        val isFemale = effectiveDraft.gender.equals("Female", ignoreCase = true)

        val map = linkedMapOf<String, Person>()
        for (m in allMembers) {
            val clean = m.id.trim()
            if (clean.isNotEmpty()) {
                map[clean.lowercase(Locale.ROOT)] = m
            }
        }
        map[effectiveId.lowercase(Locale.ROOT)] = effectiveDraft

        // Inject unsaved child selections into the virtual graph so cycle/age/spouse checks see them immediately
        for (sel in selectedChildLinks) {
            val cid = sel.child.id.trim()
            if (cid.isEmpty()) continue
            val key = cid.lowercase(Locale.ROOT)
            val baseChild = map[key] ?: sel.child
            val relType = sel.relationshipType.ifBlank { "Biological" }
            val wiredChild = if (isFemale) {
                baseChild.copy(motherId = effectiveId, motherRelationshipType = relType)
            } else {
                baseChild.copy(fatherId = effectiveId, fatherRelationshipType = relType)
            }
            map[key] = wiredChild
        }

        return effectiveDraft to map.values.toList()
    }

    /**
     * Evaluates every member in [allMembers] for [role] (Father, Mother, or Spouse) against the
     * live [draftPerson] and unsaved [selectedChildLinks].
     */
    fun evaluateCandidates(
        role: LinkRole,
        draftPerson: Person,
        allMembers: List<Person>,
        selectedChildLinks: List<ChildLinkSelection> = emptyList(),
        currentSelectedId: String? = null,
        otherParent: Person? = null,
        preferredOtherParentId: String? = null,
        allowConsanguineousCoParentsForReview: Boolean = false,
        relationshipType: String = "Biological"
    ): LinkEligibilityPartition {
        return when (role) {
            LinkRole.FATHER -> evaluateParentCandidates(
                isFatherRole = true,
                isAdoptiveSlot = false,
                relationshipType = relationshipType,
                draftPerson = draftPerson,
                allMembers = allMembers,
                selectedChildLinks = selectedChildLinks,
                currentSelectedId = currentSelectedId ?: draftPerson.fatherId,
                otherParent = otherParent,
                preferredOtherParentId = preferredOtherParentId,
                allowConsanguineousCoParentsForReview = allowConsanguineousCoParentsForReview
            )
            LinkRole.MOTHER -> evaluateParentCandidates(
                isFatherRole = false,
                isAdoptiveSlot = false,
                relationshipType = relationshipType,
                draftPerson = draftPerson,
                allMembers = allMembers,
                selectedChildLinks = selectedChildLinks,
                currentSelectedId = currentSelectedId ?: draftPerson.motherId,
                otherParent = otherParent,
                preferredOtherParentId = preferredOtherParentId,
                allowConsanguineousCoParentsForReview = allowConsanguineousCoParentsForReview
            )
            LinkRole.ADOPTIVE_FATHER -> evaluateParentCandidates(
                isFatherRole = true,
                isAdoptiveSlot = true,
                relationshipType = "Adoptive",
                draftPerson = draftPerson,
                allMembers = allMembers,
                selectedChildLinks = selectedChildLinks,
                currentSelectedId = currentSelectedId ?: draftPerson.adoptiveFatherId,
                otherParent = otherParent,
                preferredOtherParentId = preferredOtherParentId,
                allowConsanguineousCoParentsForReview = true
            )
            LinkRole.ADOPTIVE_MOTHER -> evaluateParentCandidates(
                isFatherRole = false,
                isAdoptiveSlot = true,
                relationshipType = "Adoptive",
                draftPerson = draftPerson,
                allMembers = allMembers,
                selectedChildLinks = selectedChildLinks,
                currentSelectedId = currentSelectedId ?: draftPerson.adoptiveMotherId,
                otherParent = otherParent,
                preferredOtherParentId = preferredOtherParentId,
                allowConsanguineousCoParentsForReview = true
            )
            LinkRole.SPOUSE -> evaluateSpouseCandidates(
                draftPerson = draftPerson,
                allMembers = allMembers,
                selectedChildLinks = selectedChildLinks,
                currentSelectedId = currentSelectedId ?: draftPerson.spouseId
            )
        }
    }

    private fun evaluateParentCandidates(
        isFatherRole: Boolean,
        isAdoptiveSlot: Boolean = false,
        relationshipType: String = "Biological",
        draftPerson: Person,
        allMembers: List<Person>,
        selectedChildLinks: List<ChildLinkSelection>,
        currentSelectedId: String?,
        otherParent: Person?,
        preferredOtherParentId: String?,
        allowConsanguineousCoParentsForReview: Boolean
    ): LinkEligibilityPartition {
        val role = when {
            isAdoptiveSlot && isFatherRole -> LinkRole.ADOPTIVE_FATHER
            isAdoptiveSlot && !isFatherRole -> LinkRole.ADOPTIVE_MOTHER
            isFatherRole -> LinkRole.FATHER
            else -> LinkRole.MOTHER
        }
        val roleWord = when {
            isAdoptiveSlot && isFatherRole -> "adoptive father"
            isAdoptiveSlot && !isFatherRole -> "adoptive mother"
            isFatherRole -> "father"
            else -> "mother"
        }
        val requiredGender = if (isFatherRole) "male" else "female"
        val isBioRel = !isAdoptiveSlot && (relationshipType.isBlank() || relationshipType.equals("Biological", ignoreCase = true))

        // Clear the slot currently being picked on the virtual child so we evaluate replacing it cleanly
        val slotClearedDraft = when {
            isAdoptiveSlot && isFatherRole -> draftPerson.copy(adoptiveFatherId = null)
            isAdoptiveSlot && !isFatherRole -> draftPerson.copy(adoptiveMotherId = null)
            isFatherRole -> draftPerson.copy(fatherId = null)
            else -> draftPerson.copy(motherId = null)
        }
        val (effectiveDraft, virtualList) = buildVirtualTreeSnapshot(
            draftPerson = slotClearedDraft,
            allMembers = allMembers,
            selectedChildLinks = selectedChildLinks
        )
        val normalizedMap = FamilyLinkValidator.normalizePersonMap(virtualList)
        val selectedChildIds = selectedChildLinks.map { it.child.id.trim().lowercase(Locale.ROOT) }.toSet()

        val resolvedOtherParent = otherParent ?: FamilyLinkValidator.findPersonInList(
            when {
                isAdoptiveSlot && isFatherRole -> effectiveDraft.adoptiveMotherId
                isAdoptiveSlot && !isFatherRole -> effectiveDraft.adoptiveFatherId
                isFatherRole -> effectiveDraft.motherId
                else -> effectiveDraft.fatherId
            },
            virtualList
        )
        val childForValidation = if (resolvedOtherParent != null && !isAdoptiveSlot) {
            if (isFatherRole) effectiveDraft.copy(motherId = resolvedOtherParent.id)
            else effectiveDraft.copy(fatherId = resolvedOtherParent.id)
        } else {
            effectiveDraft
        }

        val linkedPartners = FamilyLinkValidator.findLinkedSpouses(resolvedOtherParent, virtualList)
        val subjectLabel = effectiveDraft.firstName.trim().ifBlank { "this member" }
        val otherFirst = resolvedOtherParent?.firstName?.trim().orEmpty()

        val eligibleOut = mutableListOf<EligibleLinkCandidate>()
        val restrictedOut = mutableListOf<RestrictedLinkCandidate>()

        for (candidate in allMembers) {
            val cleanCandId = candidate.id.trim()
            if (cleanCandId.isEmpty()) continue
            val isCurrent = !currentSelectedId.isNullOrBlank() &&
                FamilyLinkValidator.isSameId(currentSelectedId, cleanCandId)

            // 1. Hide self completely
            if (draftPerson.id.isNotBlank() && FamilyLinkValidator.isSameId(cleanCandId, draftPerson.id)) {
                continue
            }

            // 2. Opposite-gender members don't belong in a Father/Mother picker
            if (!candidate.gender.trim().equals(requiredGender, ignoreCase = true)) {
                continue
            }

            // 3. Direct selected-child or existing-child loop check
            val candLower = cleanCandId.lowercase(Locale.ROOT)
            if (candLower in selectedChildIds || candidate.hasAnyParent(effectiveDraft.id)) {
                restrictedOut.add(
                    RestrictedLinkCandidate(
                        person = candidate,
                        reason = "Already linked as $subjectLabel's child — cannot also be their $roleWord (prevents circular loop)"
                    )
                )
                continue
            }

            // 4. Deeper descendant loop check (grandchild / great-grandchild)
            if (FamilyLinkValidator.isDescendantOf(cleanCandId, effectiveDraft.id, virtualList)) {
                restrictedOut.add(
                    RestrictedLinkCandidate(
                        person = candidate,
                        reason = "Already a descendant of $subjectLabel — linking as $roleWord creates a circular family loop"
                    )
                )
                continue
            }

            // 5. Spouse conflict
            if (effectiveDraft.hasSpouseId(cleanCandId) || candidate.hasSpouseId(effectiveDraft.id)) {
                restrictedOut.add(
                    RestrictedLinkCandidate(
                        person = candidate,
                        reason = "Linked as $subjectLabel's spouse — a spouse cannot also be their $roleWord"
                    )
                )
                continue
            }

            var isCloseFamilyReviewCandidate = false
            var closeFamilyBadge: String? = null
            var closeFamilyRelSummary = ""
            var adoptEvalResult: RelativeAdoptionRuleEngine.AdoptionEvaluationResult? = null
            if (isAdoptiveSlot) {
                val adoptEval = RelativeAdoptionRuleEngine.evaluateAdoption(
                    primaryAdopter = candidate,
                    child = effectiveDraft,
                    allPersons = virtualList,
                    expectedRole = roleWord,
                    enforceJointSpouse = true,
                    checkSlotOccupancy = false
                )
                if (!adoptEval.isAllowed) {
                    val firstErr = adoptEval.blockingIssues.first()
                    restrictedOut.add(
                        RestrictedLinkCandidate(
                            person = candidate,
                            reason = firstErr.message.ifBlank {
                                formatConciseParentReason(firstErr.title, firstErr.message, candidate, effectiveDraft, roleWord)
                            }
                        )
                    )
                    continue
                }
                adoptEvalResult = adoptEval
            } else {
                // 6. Co-parent compatibility check BEFORE sibling & parent-child overlap checks so
                // confirmed-for-review close-family co-parents (including Father + Daughter / Mother + Son
                // where the child shares a parentId with their own mother/father, plus Grandfather + Granddaughter
                // and Uncle + Niece) stay selectable with a Legally Unacceptable · Pedigree Collapse warning,
                // while chronological impossibilities & non-overrideable conflicts stay strictly Restricted.
                if (isBioRel && resolvedOtherParent != null && resolvedOtherParent.id.isNotBlank()) {
                    val f = if (isFatherRole) candidate else resolvedOtherParent
                    val m = if (isFatherRole) resolvedOtherParent else candidate
                    val coParentCheck = FamilyLinkValidator.validateCoParents(f, m, virtualList, skipDeepTraces = false)
                    val overrideAllowed = allowConsanguineousCoParentsForReview &&
                        FamilyLinkValidator.isConsanguineousCoParentOverrideEligible(coParentCheck)
                    if (!coParentCheck.isValid) {
                        if (overrideAllowed) {
                            isCloseFamilyReviewCandidate = true
                            val isBloodRel = FamilyLinkValidator.areCoParentsBloodRelated(f, m, virtualList)
                            closeFamilyBadge = if (isBloodRel) "PEDIGREE COLLAPSE" else "LEGALLY UNACCEPTABLE"
                            closeFamilyRelSummary = FamilyLinkValidator.resolveConsanguineousRelationshipSummary(
                                father = f,
                                mother = m,
                                allPersons = virtualList,
                                fallbackTitle = coParentCheck.errors.firstOrNull()?.title.orEmpty()
                            )
                        } else {
                            val firstErr = coParentCheck.errors.first()
                            restrictedOut.add(
                                RestrictedLinkCandidate(
                                    person = candidate,
                                    reason = "Cannot co-parent with ${resolvedOtherParent.firstName}: ${firstErr.title}"
                                )
                            )
                            continue
                        }
                    }
                }

                // 7. Sibling check (biological links only — when Policy 1 Pedigree Collapse review is enabled,
                // keep siblings selectable with a PEDIGREE COLLAPSE warning instead of hard-locking in Restricted)
                if (isBioRel && !isCloseFamilyReviewCandidate && FamilyLinkValidator.isSiblingOf(effectiveDraft, candidate, virtualList)) {
                    if (allowConsanguineousCoParentsForReview) {
                        isCloseFamilyReviewCandidate = true
                        closeFamilyBadge = "PEDIGREE COLLAPSE"
                        closeFamilyRelSummary = "Siblings"
                    } else {
                        restrictedOut.add(
                            RestrictedLinkCandidate(
                                person = candidate,
                                reason = "Registered as $subjectLabel's sibling — siblings cannot be parents of each other"
                            )
                        )
                        continue
                    }
                }

                // 8. Full parent-child validation (honors incoming relationshipType & Policy 1 review gate!)
                // When allowConsanguineousCoParentsForReview is active, NEVER lock real-world close biological
                // relatives (grandparent, uncle/aunt, 1st cousin, sibling) in Restricted — only physically or
                // logically impossible links (self, spouse, cycle, age < 12, post-mortem birth) stay Restricted.
                val strictParentCheck = FamilyLinkValidator.validateParentChild(
                    parent = candidate,
                    child = childForValidation,
                    role = roleWord,
                    allPersons = virtualList,
                    checkCoParents = false,
                    incomingRelationshipType = relationshipType,
                    allowConsanguineousParentageReview = isCloseFamilyReviewCandidate
                )
                val parentCheck = if (!strictParentCheck.isValid && allowConsanguineousCoParentsForReview && !isCloseFamilyReviewCandidate) {
                    val reviewedCheck = FamilyLinkValidator.validateParentChild(
                        parent = candidate,
                        child = childForValidation,
                        role = roleWord,
                        allPersons = virtualList,
                        checkCoParents = false,
                        incomingRelationshipType = relationshipType,
                        allowConsanguineousParentageReview = true
                    )
                    if (reviewedCheck.isValid) {
                        isCloseFamilyReviewCandidate = true
                        closeFamilyBadge = "PEDIGREE COLLAPSE"
                        closeFamilyRelSummary = strictParentCheck.errors.firstOrNull()?.title
                            ?.removePrefix("Prohibited Parent Link")
                            ?.trim(' ', '(', ')')
                            .orEmpty()
                            .ifBlank { "Close Family Relative" }
                    }
                    reviewedCheck
                } else {
                    strictParentCheck
                }
                if (!parentCheck.isValid) {
                    val firstErr = parentCheck.errors.first()
                    restrictedOut.add(
                        RestrictedLinkCandidate(
                            person = candidate,
                            reason = formatConciseParentReason(firstErr.title, firstErr.message, candidate, effectiveDraft, roleWord)
                        )
                    )
                    continue
                }

                // 9. Ancestor cycle sanity check
                if (FamilyLinkValidator.isAncestorInCombinedGraph(effectiveDraft.id, cleanCandId, normalizedMap)) {
                    restrictedOut.add(
                        RestrictedLinkCandidate(
                            person = candidate,
                            reason = "Would create a circular family loop with $subjectLabel"
                        )
                    )
                    continue
                }
            }

            val isPreferred = !preferredOtherParentId.isNullOrBlank() &&
                FamilyLinkValidator.isSameId(cleanCandId, preferredOtherParentId)
            val isActivePartner = resolvedOtherParent != null &&
                FamilyLinkValidator.isSameId(cleanCandId, resolvedOtherParent.spouseId)
            val isFormerPartner = resolvedOtherParent != null && !isActivePartner &&
                linkedPartners.any { FamilyLinkValidator.isSameId(cleanCandId, it.id) }

            val priority = when {
                isCurrent -> 0
                isPreferred -> 1
                isActivePartner -> 2
                isFormerPartner -> 3
                else -> 4
            }

            val subtitle = when {
                isAdoptiveSlot && adoptEvalResult != null -> {
                    val eval = adoptEvalResult
                    buildString {
                        when {
                            eval.isStepParentWaiver -> append("Step-Parent · 16-Yr Gap Waived")
                            eval.bioTie.isBloodRelated -> append("${eval.bioTie.adopterRoleLabel} · ${eval.bioTie.formattedBloodPct} Blood")
                            eval.bioTie.isAffinityRelative -> append("${eval.bioTie.adopterRoleLabel} · 0% Blood")
                            else -> append("Eligible ${if (isFatherRole) "Adoptive Father" else "Adoptive Mother"}")
                        }
                        if (eval.jointSpouseBadge != null) {
                            append(" · ${eval.jointSpouseBadge}")
                        }
                    }
                }
                isCloseFamilyReviewCandidate -> {
                    val relHint = if (closeFamilyRelSummary.isNotBlank()) " ($closeFamilyRelSummary)" else ""
                    val tagHint = closeFamilyBadge ?: "PEDIGREE COLLAPSE"
                    "⚠ Legally Unacceptable · $tagHint$relHint"
                }
                isActivePartner && otherFirst.isNotEmpty() ->
                    if (isFatherRole) "Husband of $otherFirst" else "Wife of $otherFirst"
                isFormerPartner && otherFirst.isNotEmpty() ->
                    "Prior union with $otherFirst"
                else -> {
                    val pYear = FamilyLinkValidator.extractYear(candidate.birthDate)
                    val cYear = FamilyLinkValidator.extractYear(effectiveDraft.birthDate)
                    val capRole = when {
                        isAdoptiveSlot && isFatherRole -> "Adoptive Father"
                        isAdoptiveSlot && !isFatherRole -> "Adoptive Mother"
                        isFatherRole -> "Father"
                        else -> "Mother"
                    }
                    if (pYear != null && cYear != null && cYear > pYear) {
                        "${cYear - pYear} yrs older · Eligible $capRole"
                    } else {
                        "Eligible $capRole"
                    }
                }
            }

            eligibleOut.add(
                EligibleLinkCandidate(
                    person = candidate,
                    isCurrentlySelected = isCurrent,
                    subtitle = subtitle,
                    sortPriority = priority,
                    isLegallyUnacceptableReview = isCloseFamilyReviewCandidate,
                    legalWarningBadge = closeFamilyBadge,
                    adoptionBadgeLabel = adoptEvalResult?.badgeLabel,
                    jointSpouseBadgeLabel = adoptEvalResult?.jointSpouseBadge,
                    requiredJointSpouse = adoptEvalResult?.requiredJointSpouse
                )
            )
        }

        val sortedEligible = eligibleOut.sortedWith(
            compareBy<EligibleLinkCandidate> { it.sortPriority }
                .thenBy { it.person.formalFullName.lowercase(Locale.ROOT) }
        )
        val sortedRestricted = restrictedOut.sortedBy { it.person.formalFullName.lowercase(Locale.ROOT) }

        return LinkEligibilityPartition(
            role = role,
            eligible = sortedEligible,
            restricted = sortedRestricted
        )
    }

    private fun evaluateSpouseCandidates(
        draftPerson: Person,
        allMembers: List<Person>,
        selectedChildLinks: List<ChildLinkSelection>,
        currentSelectedId: String?
    ): LinkEligibilityPartition {
        val clearedDraft = draftPerson.copy(spouseId = null)
        val (effectiveDraft, virtualList) = buildVirtualTreeSnapshot(
            draftPerson = clearedDraft,
            allMembers = allMembers,
            selectedChildLinks = selectedChildLinks
        )
        val baseMap = FamilyLinkValidator.normalizePersonMap(virtualList)
        val marriageEngine = FamilyLinkValidator.getMarriageValidationEngine()
        val aKey = effectiveDraft.id.trim().lowercase(Locale.ROOT)
        val pGender = effectiveDraft.gender.trim().lowercase(Locale.ROOT)
        val selectedChildIds = selectedChildLinks.map { it.child.id.trim().lowercase(Locale.ROOT) }.toSet()
        val subjectLabel = effectiveDraft.firstName.trim().ifBlank { "this member" }

        val eligibleOut = mutableListOf<EligibleLinkCandidate>()
        val restrictedOut = mutableListOf<RestrictedLinkCandidate>()

        for (candidate in allMembers) {
            val cleanCandId = candidate.id.trim()
            if (cleanCandId.isEmpty()) continue
            val isCurrent = !currentSelectedId.isNullOrBlank() &&
                FamilyLinkValidator.isSameId(currentSelectedId, cleanCandId)

            if (draftPerson.id.isNotBlank() && FamilyLinkValidator.isSameId(cleanCandId, draftPerson.id)) {
                continue
            }

            val candLower = cleanCandId.lowercase(Locale.ROOT)
            if (candLower in selectedChildIds || candidate.hasAnyParent(effectiveDraft.id)) {
                restrictedOut.add(
                    RestrictedLinkCandidate(
                        person = candidate,
                        reason = "Linked as $subjectLabel's child — a parent and child cannot be spouses"
                    )
                )
                continue
            }
            if (effectiveDraft.hasAnyParent(cleanCandId)) {
                restrictedOut.add(
                    RestrictedLinkCandidate(
                        person = candidate,
                        reason = "Linked as $subjectLabel's parent — a parent and child cannot be spouses"
                    )
                )
                continue
            }

            if (!marriageEngine.allowSameGenderSpouse && pGender.isNotEmpty()) {
                val cGender = candidate.gender.trim().lowercase(Locale.ROOT)
                if (cGender == pGender) {
                    restrictedOut.add(
                        RestrictedLinkCandidate(
                            person = candidate,
                            reason = "Same gender as $subjectLabel — not allowed under current marriage rules"
                        )
                    )
                    continue
                } else if (cGender.isEmpty()) {
                    restrictedOut.add(
                        RestrictedLinkCandidate(
                            person = candidate,
                            reason = "Gender not recorded yet — set Male or Female first"
                        )
                    )
                    continue
                }
            }

            val isAlreadyLinkedToCandidate = draftPerson.hasSpouseId(cleanCandId) || candidate.hasSpouseId(effectiveDraft.id)
            val effectiveMDate = FamilyLinkValidator.resolveEffectiveMarriageDateForSpouseProposal(
                subject = effectiveDraft.copy(
                    spouseId = draftPerson.spouseId,
                    formerSpouseIds = draftPerson.formerSpouseIds,
                    marriageRecords = draftPerson.marriageRecords
                ),
                candidate = candidate
            )

            val mChrono = FamilyLinkValidator.validateMarriageDeathChronology(effectiveDraft, candidate, effectiveMDate)
            if (!mChrono.isValid) {
                restrictedOut.add(
                    RestrictedLinkCandidate(
                        person = candidate,
                        reason = mChrono.errors.first().message
                    )
                )
                continue
            }

            val sKey = cleanCandId.lowercase(Locale.ROOT)
            val prevA = baseMap[aKey]
            val prevS = baseMap[sKey]
            val preserveSeparatedSpouseId = if (
                effectiveDraft.maritalStatus.equals("Separated", ignoreCase = true) &&
                (isCurrent || isAlreadyLinkedToCandidate)
            ) {
                draftPerson.spouseId ?: cleanCandId
            } else {
                effectiveDraft.spouseId
            }
            val cleanedDraftRecords = when {
                FamilyLinkValidator.isOrphanSinglePerson(draftPerson) -> emptyList()
                isAlreadyLinkedToCandidate -> effectiveDraft.marriageRecords
                else -> effectiveDraft.marriageRecords.filterNot { FamilyLinkValidator.isSameId(it.spouseId, cleanCandId) }
            }
            val cleanedCandRecords = when {
                FamilyLinkValidator.isOrphanSinglePerson(candidate) -> emptyList()
                isAlreadyLinkedToCandidate -> candidate.marriageRecords
                else -> candidate.marriageRecords.filterNot { FamilyLinkValidator.isSameId(it.spouseId, effectiveDraft.id) }
            }
            baseMap[aKey] = effectiveDraft.copy(
                id = effectiveDraft.id,
                spouseId = preserveSeparatedSpouseId,
                marriageDate = effectiveMDate,
                marriageRecords = cleanedDraftRecords
            )
            baseMap[sKey] = candidate.copy(
                id = candidate.id,
                marriageDate = effectiveMDate,
                marriageRecords = cleanedCandRecords
            )

            val result = runCatching {
                marriageEngine.validateSpouseConnection(aKey, sKey, baseMap)
            }.getOrNull()

            if (prevA != null) baseMap[aKey] = prevA else baseMap.remove(aKey)
            if (prevS != null) baseMap[sKey] = prevS else baseMap.remove(sKey)

            if (result != null && !result.isAllowed) {
                val concise = SpouseValidationMessageHelper.getPrimaryErrorMessage(effectiveDraft, candidate, result)
                restrictedOut.add(RestrictedLinkCandidate(candidate, concise))
                continue
            }

            val age = MarriageValidationEngine.calculateAge(candidate)
            val subtitle = buildList {
                if (age != null) add("Age $age")
                if (!candidate.isLiving) add("Late")
                add(if (isCurrent) "Currently linked spouse" else "Eligible Spouse")
            }.joinToString(" · ")

            eligibleOut.add(
                EligibleLinkCandidate(
                    person = candidate,
                    isCurrentlySelected = isCurrent,
                    subtitle = subtitle,
                    sortPriority = if (isCurrent) 0 else 1
                )
            )
        }

        return LinkEligibilityPartition(
            role = LinkRole.SPOUSE,
            eligible = eligibleOut.sortedWith(
                compareBy<EligibleLinkCandidate> { it.sortPriority }
                    .thenBy { it.person.formalFullName.lowercase(Locale.ROOT) }
            ),
            restricted = restrictedOut.sortedBy { it.person.formalFullName.lowercase(Locale.ROOT) }
        )
    }

    private fun formatConciseParentReason(
        title: String,
        message: String,
        candidate: Person,
        child: Person,
        roleWord: String
    ): String {
        val tLow = title.lowercase(Locale.ROOT)
        val mLow = message.lowercase(Locale.ROOT)
        val candYear = FamilyLinkValidator.extractYear(candidate.birthDate)
        val childYear = FamilyLinkValidator.extractYear(child.birthDate)
        return when {
            "cycle" in tLow || "circular" in mLow || "loop" in mLow ->
                "Would create a circular family loop"
            "younger" in mLow || (candYear != null && childYear != null && candYear >= childYear) ->
                "Born in ${candYear ?: "a later year"} — must be older than ${child.firstName.ifBlank { "this member" }}"
            "12" in mLow || "gap" in tLow || "gap" in mLow -> {
                if (candYear != null && childYear != null) {
                    "Only ${childYear - candYear} yrs older — biological $roleWord must be at least 12 yrs older"
                } else {
                    "Age gap is below the 12-year biological minimum"
                }
            }
            "death" in tLow || "passing" in mLow || "deceased" in mLow ->
                "Passed away before ${child.firstName.ifBlank { "this member" }} was born"
            else -> message.take(120)
        }
    }
}
