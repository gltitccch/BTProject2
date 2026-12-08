package com.example.btproject2.engine

import com.example.btproject2.models.Person
import kotlin.math.abs

/**
 * MergeBridgeValidator
 *
 * Dedicated domain validation engine and single source of truth for cross-tree clan synthesis.
 * Enforces legal, biological, adoptive, and genealogical integrity across all clan bridge types:
 * 1. Spousal Union (Marriage — strict 18+, unmarried, opposite-gender, no close-family exception)
 * 2. Parent-Child Link (Biological, Legal Adoptive under RA 11642, Unmarried Co-Parents, and Policy 1 Review)
 * 3. Shared Ancestor / Same Relative Deduplication (strict identity, name, vital status & lifespan checks)
 * 4. Sibling & Lineage Bridge
 *
 * Also exposes [partitionBridgeCandidates] to dynamically filter pickers into 3 tiers:
 * - [CandidateTier.ELIGIBLE]
 * - [CandidateTier.PEDIGREE_REVIEW] (requires explicit Policy 1 confirmation; no marriage link)
 * - [CandidateTier.EXCLUDED] (hidden behind "Why were X relatives hidden?" with exact 1-line reason)
 */
class MergeBridgeValidator(
    private val marriageEngine: MarriageValidationEngine = MarriageValidationEngine()
) {

    enum class BridgeMode {
        SPOUSAL_UNION,
        PARENT_CHILD,
        SHARED_ANCESTOR,
        SIBLING_LINEAGE
    }

    enum class CandidateTier {
        ELIGIBLE,
        PEDIGREE_REVIEW,
        EXCLUDED
    }

    data class BridgeCandidateEvaluation(
        val person: Person,
        val tier: CandidateTier,
        val badge: String,
        val reason: String,
        val reviewPrompt: String = ""
    )

    data class BridgeCandidatePartition(
        val eligible: List<BridgeCandidateEvaluation>,
        val review: List<BridgeCandidateEvaluation>,
        val excluded: List<BridgeCandidateEvaluation>
    ) {
        val selectableCount: Int get() = eligible.size + review.size
        val totalCount: Int get() = eligible.size + review.size + excluded.size
    }

    enum class SpouseMatchStatus {
        NO_RECORDED_SPOUSE,
        MATCHED_EXACT,
        MATCHED_WITH_MISMATCH,
        RECORDED_SPOUSE_NOT_IN_OTHER
    }

    data class ProfileFieldMismatch(
        val fieldLabel: String,
        val recordedValue: String,
        val oppositeValue: String
    )

    data class RecordedSpouseResolution(
        val anchorPerson: Person,
        val status: SpouseMatchStatus,
        val recordedSpouseInOwnTree: Person? = null,
        val matchedOppositePerson: Person? = null,
        val mismatches: List<ProfileFieldMismatch> = emptyList(),
        val summary: String = ""
    )

    data class ValidationResult(
        val isAllowed: Boolean,
        val reason: String,
        val details: List<String> = emptyList(),
        val isWarningOnly: Boolean = false,
        val requiresPedigreeCollapseConfirmation: Boolean = false,
        val shortReason: String = ""
    ) {
        companion object {
            fun allowed(msg: String = "Valid bridge connection"): ValidationResult =
                ValidationResult(isAllowed = true, reason = msg)

            fun prohibited(
                reason: String,
                details: List<String> = emptyList(),
                shortReason: String = ""
            ): ValidationResult =
                ValidationResult(
                    isAllowed = false,
                    reason = reason,
                    details = details,
                    shortReason = shortReason.ifBlank { reason }
                )

            fun warning(reason: String, details: List<String> = emptyList()): ValidationResult =
                ValidationResult(isAllowed = true, reason = reason, details = details, isWarningOnly = true)

            fun requiresPedigreeReview(
                reason: String,
                shortReason: String = "Close Relative (Policy 1 confirmation required)",
                details: List<String> = emptyList()
            ): ValidationResult =
                ValidationResult(
                    isAllowed = false,
                    reason = reason,
                    details = details,
                    requiresPedigreeCollapseConfirmation = true,
                    shortReason = shortReason
                )
        }
    }

    // =========================================================================
    // 1. SPOUSAL UNION VALIDATION (STRICT — ZERO PEDIGREE COLLAPSE EXCEPTION)
    // =========================================================================

    fun validateSpousalUnion(
        personA: Person,
        personB: Person,
        combinedMap: Map<String, Person>
    ): ValidationResult {
        if (FamilyLinkValidator.isSameId(personA.id, personB.id)) {
            return ValidationResult.prohibited(
                reason = "A person cannot marry themselves.",
                shortReason = "Same person"
            )
        }

        // Gender must be Male or Female (Family Code Arts. 1 & 2)
        val cleanGenderA = personA.gender.trim()
        val cleanGenderB = personB.gender.trim()
        val aValidGender = cleanGenderA.equals("Male", ignoreCase = true) || cleanGenderA.equals("Female", ignoreCase = true)
        val bValidGender = cleanGenderB.equals("Male", ignoreCase = true) || cleanGenderB.equals("Female", ignoreCase = true)
        if (!aValidGender || !bValidGender) {
            val missing = if (!aValidGender) personA else personB
            return ValidationResult.prohibited(
                reason = "Biological gender (Male or Female) must be recorded on ${missing.firstName} ${missing.lastName} before linking a marriage.",
                shortReason = "Missing biological gender"
            )
        }

        // Fast O(1) opposite-gender check before heavy RelationshipCalculator BFS (Family Code Arts. 1 & 2)
        if (cleanGenderA.equals(cleanGenderB, ignoreCase = true)) {
            return ValidationResult.prohibited(
                reason = "Under Articles 1 and 2 of the Family Code of the Philippines, marriage is a legal union between a man and a woman.",
                shortReason = "Same gender (${personA.gender})"
            )
        }

        // Active Prior Existing Marriage or Legal Separation (Arts. 35(4), 40, 63(1))
        val aHasSpouse = isCurrentlyMarried(personA, combinedMap)
        val bHasSpouse = isCurrentlyMarried(personB, combinedMap)

        val aSeparated = personA.maritalStatus.equals("Separated", ignoreCase = true)
        val bSeparated = personB.maritalStatus.equals("Separated", ignoreCase = true)

        // Allow cross-tree marriage reconciliation when a person already recorded their exact same spouse
        // as a copy inside their own tree (Marriage Union recorded-spouse matching — never permits bigamy).
        val sameTreeBothKnown = personA.treeId.isNotBlank() &&
            personB.treeId.isNotBlank() &&
            personA.treeId.equals(personB.treeId, ignoreCase = true) &&
            personA.mergedOriginTreeId.equals(personB.mergedOriginTreeId, ignoreCase = true)

        val aRecordedSpouse = if (aHasSpouse) resolveActiveSpouseFromMap(personA, combinedMap) else null
        val bRecordedSpouse = if (bHasSpouse) resolveActiveSpouseFromMap(personB, combinedMap) else null

        val aMatchedCrossTreeCopy = aHasSpouse &&
            !aSeparated &&
            !sameTreeBothKnown &&
            aRecordedSpouse != null &&
            isSameRecordedCrossTreeSpouseCopy(aRecordedSpouse, personB)

        val bMatchedCrossTreeCopy = bHasSpouse &&
            !bSeparated &&
            !sameTreeBothKnown &&
            bRecordedSpouse != null &&
            isSameRecordedCrossTreeSpouseCopy(bRecordedSpouse, personA)

        val aBlockedByMarriage = aHasSpouse && !aMatchedCrossTreeCopy
        val bBlockedByMarriage = bHasSpouse && !bMatchedCrossTreeCopy

        if (aBlockedByMarriage || bBlockedByMarriage) {
            val spouseAName = resolveSpouseName(personA, combinedMap)
            val spouseBName = resolveSpouseName(personB, combinedMap)

            val msg = when {
                aBlockedByMarriage && bBlockedByMarriage ->
                    "Both ${personA.firstName} ${personA.lastName} (${if (aSeparated) "legally separated from" else "married to"} $spouseAName) and ${personB.firstName} ${personB.lastName} (${if (bSeparated) "legally separated from" else "married to"} $spouseBName) still have active marriage bonds. Under Articles 35(4) and 63(1) of the Family Code of the Philippines, a new marriage cannot be contracted while an existing bond has not ended."
                aBlockedByMarriage && aSeparated ->
                    "${personA.firstName} ${personA.lastName} is legally separated ($spouseAName). Under Article 63(1) of the Family Code of the Philippines, Legal Separation separates spouses without ending the marriage bond, so neither spouse can marry someone else while the bond remains active."
                aBlockedByMarriage ->
                    "${personA.firstName} ${personA.lastName} is already married to $spouseAName. Under Article 35(4) of the Family Code of the Philippines, entering into a new marriage while a prior bond remains active is bigamous and void from the beginning."
                bSeparated ->
                    "${personB.firstName} ${personB.lastName} is legally separated ($spouseBName). Under Article 63(1) of the Family Code of the Philippines, Legal Separation separates spouses without ending the marriage bond, so neither spouse can marry someone else while the bond remains active."
                else ->
                    "${personB.firstName} ${personB.lastName} is already married to $spouseBName. Under Article 35(4) of the Family Code of the Philippines, entering into a new marriage while a prior bond remains active is bigamous and void from the beginning."
            }
            val short = when {
                aBlockedByMarriage && aSeparated -> "Legally separated ($spouseAName)"
                aBlockedByMarriage -> "Already married to $spouseAName"
                bSeparated -> "Legally separated ($spouseBName)"
                else -> "Already married to $spouseBName"
            }
            return ValidationResult.prohibited(reason = msg, shortReason = short)
        }

        // Age Verification (Minimum age 18 — Art. 5 & RA 11596)
        val ageA = FamilyLinkValidator.calculateAgeYears(personA.birthDate, personA.deathDate.takeIf { !personA.isLiving })
        val ageB = FamilyLinkValidator.calculateAgeYears(personB.birthDate, personB.deathDate.takeIf { !personB.isLiving })

        if (ageA != null && ageA < 18) {
            return ValidationResult.prohibited(
                reason = "${personA.firstName} ${personA.lastName} is $ageA years old. Under Article 5 of the Family Code and RA 11596, marriage of any person under the age of 18 is void from the beginning.",
                shortReason = "Under 18 (age $ageA)"
            )
        }
        if (ageB != null && ageB < 18) {
            return ValidationResult.prohibited(
                reason = "${personB.firstName} ${personB.lastName} is $ageB years old. Under Article 5 of the Family Code and RA 11596, marriage of any person under the age of 18 is void from the beginning.",
                shortReason = "Under 18 (age $ageB)"
            )
        }

        // Lifespan overlap check (one died before the other was born or > 80-year birth gap)
        val birthA = FamilyLinkValidator.extractYear(personA.birthDate)
        val birthB = FamilyLinkValidator.extractYear(personB.birthDate)
        val deathA = if (!personA.isLiving) FamilyLinkValidator.extractYear(personA.deathDate) else null
        val deathB = if (!personB.isLiving) FamilyLinkValidator.extractYear(personB.deathDate) else null

        if (deathA != null && birthB != null && birthB > deathA) {
            return ValidationResult.prohibited(
                reason = "${personA.firstName} passed away ($deathA) before ${personB.firstName} was born ($birthB).",
                shortReason = "Passed away ($deathA) before ${personB.firstName} was born"
            )
        }
        if (deathB != null && birthA != null && birthA > deathB) {
            return ValidationResult.prohibited(
                reason = "${personB.firstName} passed away ($deathB) before ${personA.firstName} was born ($birthA).",
                shortReason = "Born ($birthA) after ${personB.firstName} passed away ($deathB)"
            )
        }
        if (birthA != null && birthB != null && abs(birthA - birthB) > MarriageValidationEngine.MAX_SPOUSE_BIRTH_YEAR_GAP) {
            val gap = abs(birthA - birthB)
            return ValidationResult.prohibited(
                reason = "Birth years are $gap years apart (maximum plausible spouse gap is ${MarriageValidationEngine.MAX_SPOUSE_BIRTH_YEAR_GAP} years).",
                shortReason = "Birth gap $gap yrs (max ${MarriageValidationEngine.MAX_SPOUSE_BIRTH_YEAR_GAP})"
            )
        }

        // Consanguinity, Affinity & Family Code Prohibitions via MarriageValidationEngine
        val safeMap = ensureBothInMap(personA, personB, combinedMap)
        val mveMap = if (aMatchedCrossTreeCopy || bMatchedCrossTreeCopy) {
            val cleaned = LinkedHashMap(safeMap)
            if (aMatchedCrossTreeCopy) {
                val recA = aRecordedSpouse!!
                cleaned[personA.id.trim()] = personA.copy(
                    spouseId = null,
                    maritalStatus = "Single",
                    marriageRecords = personA.marriageRecords.filterNot {
                        FamilyLinkValidator.isSameId(it.spouseId, recA.id)
                    }
                )
                cleaned[recA.id.trim()] = recA.copy(
                    spouseId = null,
                    maritalStatus = "Single",
                    marriageRecords = recA.marriageRecords.filterNot {
                        FamilyLinkValidator.isSameId(it.spouseId, personA.id)
                    }
                )
            }
            if (bMatchedCrossTreeCopy) {
                val recB = bRecordedSpouse!!
                cleaned[personB.id.trim()] = personB.copy(
                    spouseId = null,
                    maritalStatus = "Single",
                    marriageRecords = personB.marriageRecords.filterNot {
                        FamilyLinkValidator.isSameId(it.spouseId, recB.id)
                    }
                )
                cleaned[recB.id.trim()] = recB.copy(
                    spouseId = null,
                    maritalStatus = "Single",
                    marriageRecords = recB.marriageRecords.filterNot {
                        FamilyLinkValidator.isSameId(it.spouseId, personB.id)
                    }
                )
            }
            cleaned
        } else {
            safeMap
        }
        val mveResult = marriageEngine.validateSpouseConnection(personA.id, personB.id, mveMap)
        if (!mveResult.isAllowed) {
            val short = when {
                mveResult.failedValidations.contains(MarriageValidationEngine.SpouseValidationFailureReason.GENDER_NOT_ALLOWED) ->
                    "Same gender (${personA.gender})"
                mveResult.failedValidations.contains(MarriageValidationEngine.SpouseValidationFailureReason.LINEAL_CONSANGUINITY) ||
                    mveResult.failedValidations.contains(MarriageValidationEngine.SpouseValidationFailureReason.SIBLING_CONSANGUINITY) ||
                    mveResult.failedValidations.contains(MarriageValidationEngine.SpouseValidationFailureReason.COLLATERAL_CONSANGUINITY_4TH_DEGREE) ->
                    "Close blood relative (${mveResult.relationshipType.ifBlank { "Prohibited" }})"
                mveResult.failedValidations.contains(MarriageValidationEngine.SpouseValidationFailureReason.AFFINITY_IN_LAW) ||
                    mveResult.failedValidations.contains(MarriageValidationEngine.SpouseValidationFailureReason.STEP_RELATIONSHIP) ||
                    mveResult.failedValidations.contains(MarriageValidationEngine.SpouseValidationFailureReason.ADOPTIVE_RELATIONSHIP) ->
                    "Prohibited family tie (${mveResult.relationshipType.ifBlank { "Art. 38" }})"
                else -> mveResult.reason.take(72)
            }
            return ValidationResult.prohibited(
                reason = mveResult.reason,
                details = mveResult.failureMessages,
                shortReason = short
            )
        }

        return ValidationResult.allowed("Lawful spousal union: Both members are free to marry and legally compliant.")
    }

    // =========================================================================
    // 2. PARENT-CHILD LINK VALIDATION (BIOLOGICAL, ADOPTIVE, UNMARRIED & POLICY 1)
    // =========================================================================

    /**
     * Validates linking [proposedParent] as the parent of [proposedChild].
     *
     * @param isAdoptiveParent When true, validates under RA 11642 adoptive rules and checks
     *        `adoptiveFatherId`/`adoptiveMotherId` slots while leaving biological parents untouched.
     * @param allowPedigreeCollapseConfirmed When true (after explicit Policy 1 user confirmation),
     *        allows recording a real biological child of closely related co-parents with NO marriage link.
     */
    fun validateParentChildLink(
        proposedParent: Person,
        proposedChild: Person,
        combinedMap: Map<String, Person>,
        isAdoptiveParent: Boolean = false,
        allowPedigreeCollapseConfirmed: Boolean = false
    ): ValidationResult {
        if (FamilyLinkValidator.isSameId(proposedParent.id, proposedChild.id)) {
            return ValidationResult.prohibited(
                reason = "A person cannot be their own parent.",
                shortReason = "Same person"
            )
        }

        val cleanGender = proposedParent.gender.trim()
        if (!cleanGender.equals("Male", ignoreCase = true) && !cleanGender.equals("Female", ignoreCase = true)) {
            val needLabel = if (isAdoptiveParent) "Adoptive Father/Mother" else "Father/Mother"
            return ValidationResult.prohibited(
                reason = "Parent gender required: ${proposedParent.firstName} ${proposedParent.lastName} does not have a biological gender recorded (Male or Female). Please update their profile first before linking them as a parent.",
                shortReason = "Missing gender (needed for $needLabel)"
            )
        }
        val isFemale = cleanGender.equals("Female", ignoreCase = true)
        val roleStr = if (isFemale) "mother" else "father"
        val roleCap = if (isFemale) "Mother" else "Father"

        // Existing Spousal Conflict: Parent cannot be married to their child (Art. 37(1) / Art. 38(5))
        val isSpouse = proposedParent.hasSpouseId(proposedChild.id) ||
            proposedChild.hasSpouseId(proposedParent.id)
        if (isSpouse) {
            return ValidationResult.prohibited(
                reason = "A person cannot be both a parent and a spouse of the same individual. Under the Family Code, parent-child marriages are void from the beginning.",
                shortReason = "Already linked as spouse"
            )
        }

        // Cycle Prevention: Proposed child cannot already be an ancestor of proposed parent
        if (FamilyLinkValidator.isAncestorOf(proposedChild.id, proposedParent.id, combinedMap)) {
            return ValidationResult.prohibited(
                reason = "Circular Family Loop: ${proposedChild.firstName} ${proposedChild.lastName} is already an ancestor of ${proposedParent.firstName} ${proposedParent.lastName}. Linking them this way would create an impossible family loop.",
                shortReason = "Already an ancestor (would create loop)"
            )
        }

        val parentBirthYear = FamilyLinkValidator.extractYear(proposedParent.birthDate)
        val childBirthYear = FamilyLinkValidator.extractYear(proposedChild.birthDate)
        val parentAge = FamilyLinkValidator.calculateAgeYears(
            proposedParent.birthDate,
            proposedParent.deathDate.takeIf { !proposedParent.isLiving }
        )

        // -----------------------------------------------------------------
        // 2A. LEGAL ADOPTIVE PARENT MODE (RA 11642 — Dual 4-Parent Support)
        // -----------------------------------------------------------------
        if (isAdoptiveParent) {
            // Must not already be the child's biological parent
            if (FamilyLinkValidator.isSameId(proposedChild.effectiveBiologicalFatherId(), proposedParent.id) ||
                FamilyLinkValidator.isSameId(proposedChild.effectiveBiologicalMotherId(), proposedParent.id)
            ) {
                return ValidationResult.prohibited(
                    reason = "${proposedParent.firstName} ${proposedParent.lastName} is already recorded as a biological parent of ${proposedChild.firstName}.",
                    shortReason = "Already recorded as biological parent"
                )
            }

            // Adoptive slot check (keeps biological slots 100% untouched)
            val existingAdoptiveId = if (isFemale) proposedChild.adoptiveMotherId else proposedChild.adoptiveFatherId
            if (!existingAdoptiveId.isNullOrBlank() && !FamilyLinkValidator.isSameId(existingAdoptiveId, proposedParent.id)) {
                val existingAdopter = resolveById(existingAdoptiveId, combinedMap)
                val existingName = existingAdopter?.let { "${it.firstName} ${it.lastName}".trim() } ?: "an existing adoptive $roleStr"
                return ValidationResult.prohibited(
                    reason = "${proposedChild.firstName} ${proposedChild.lastName} already has an adoptive $roleStr assigned ($existingName).",
                    shortReason = "Already has an adoptive $roleCap"
                )
            }

            // Legal capacity: RA 11642 Sec. 21(a) requires adopter to be at least 25 years old
            if (parentAge != null && parentAge < RelativeAdoptionRuleEngine.MIN_ADOPTER_AGE_YEARS) {
                return ValidationResult.prohibited(
                    reason = "${proposedParent.firstName} ${proposedParent.lastName} is $parentAge years old. Under Section 21(a) of Republic Act No. 11642, an adoptive parent (including biological relatives) must be at least ${RelativeAdoptionRuleEngine.MIN_ADOPTER_AGE_YEARS} years old.",
                    shortReason = "RA 11642 requires adopter 25+ (age $parentAge)"
                )
            }

            // RA 11642 Sec. 21(a): adopter must be at least 16 years older than adoptee (waived ONLY for step-parent adoption)
            if (parentBirthYear != null && childBirthYear != null) {
                val gap = childBirthYear - parentBirthYear
                if (gap <= 0) {
                    return ValidationResult.prohibited(
                        reason = "Birth Order Conflict: Adoptive parent ${proposedParent.firstName} (born $parentBirthYear) must be older than ${proposedChild.firstName} (born $childBirthYear).",
                        shortReason = "Not older than ${proposedChild.firstName}"
                    )
                }
                val isSpouseBiologicalChild = RelativeAdoptionRuleEngine.isStepParentOf(
                    adopter = proposedParent,
                    child = proposedChild,
                    allPersons = combinedMap.values.toList()
                )
                if (gap < RelativeAdoptionRuleEngine.MIN_ADOPTER_AGE_GAP_YEARS && !isSpouseBiologicalChild) {
                    return ValidationResult.prohibited(
                        reason = "RA 11642 Sec. 21(a) requires an adoptive parent to be at least 16 years older than the adoptee (${proposedParent.firstName} is $gap year(s) older than ${proposedChild.firstName}; waived only for step-parent adoption).",
                        shortReason = "RA 11642 requires adopter ≥ 16 yrs older (gap $gap yrs)"
                    )
                }
            }

            // Adopter deceased before adoptee's birth
            if (!proposedParent.isLiving && proposedParent.deathDate.isNotBlank() && proposedChild.birthDate.isNotBlank()) {
                val deathYear = FamilyLinkValidator.extractYear(proposedParent.deathDate)
                if (deathYear != null && childBirthYear != null && childBirthYear > deathYear) {
                    return ValidationResult.prohibited(
                        reason = "${proposedParent.firstName} passed away ($deathYear) before ${proposedChild.firstName} was born ($childBirthYear) and could not legally adopt them.",
                        shortReason = "Passed away ($deathYear) before birth"
                    )
                }
            }

            return ValidationResult.allowed(
                "Valid adoptive parent link: ${proposedParent.firstName} will connect as Adoptive $roleCap of ${proposedChild.firstName} (dashed line, keeping biological parents untouched)."
            )
        }

        // -----------------------------------------------------------------
        // 2B. BIOLOGICAL PARENT MODE (Supports Unmarried Co-Parents & Policy 1)
        // -----------------------------------------------------------------

        // Slot Availability Check: Prevent silent biological parent overwrite
        val existingParentId = if (isFemale) proposedChild.effectiveBiologicalMotherId() else proposedChild.effectiveBiologicalFatherId()
        if (!existingParentId.isNullOrBlank() && !FamilyLinkValidator.isSameId(existingParentId, proposedParent.id)) {
            val existingParent = resolveById(existingParentId, combinedMap)
            val existingName = existingParent?.let { "${it.firstName} ${it.lastName}".trim() } ?: "an existing $roleStr"
            return ValidationResult.prohibited(
                reason = "Child ${proposedChild.firstName} ${proposedChild.lastName} already has a biological $roleStr assigned ($existingName). A child cannot have multiple biological ${roleStr}s. Connecting ${proposedParent.firstName} would overwrite and detach their biological lineage.",
                shortReason = "${proposedChild.firstName} already has a biological $roleCap"
            )
        }

        // Minimum standalone age if child's birth year is unrecorded
        if (parentAge != null && childBirthYear == null && parentAge < 12) {
            return ValidationResult.prohibited(
                reason = "${proposedParent.firstName} is only $parentAge years old (minimum biological parent age is 12).",
                shortReason = "Under 12 (age $parentAge)"
            )
        }

        // Chronological Feasibility (Biological bounds: min 12 yrs, mother max 65, father max 95)
        if (parentBirthYear != null && childBirthYear != null) {
            if (parentBirthYear >= childBirthYear) {
                return ValidationResult.prohibited(
                    reason = "Birth Order Conflict: Proposed parent ${proposedParent.firstName} (born $parentBirthYear) cannot be born after or in the same year as child ${proposedChild.firstName} (born $childBirthYear).",
                    shortReason = "Not older than ${proposedChild.firstName}"
                )
            }
            val gap = childBirthYear - parentBirthYear
            if (gap < 12) {
                return ValidationResult.prohibited(
                    reason = "Biologically impossible parent-child age gap: ${proposedParent.firstName} (born $parentBirthYear) is only $gap year(s) older than ${proposedChild.firstName} (born $childBirthYear). Minimum biological gap is 12 years.",
                    shortReason = "Gap only $gap yrs (min 12)"
                )
            }
            val maxBioGap = if (isFemale) 65 else 95
            if (gap > maxBioGap) {
                return ValidationResult.prohibited(
                    reason = "Biological age limit exceeded: ${proposedParent.firstName} (born $parentBirthYear) would have been $gap years old when ${proposedChild.firstName} (born $childBirthYear) was born (maximum biological $roleStr age is $maxBioGap).",
                    shortReason = "Exceeds biological $roleStr age limit ($gap yrs)"
                )
            }
        }

        // Mortality & Conception Limit: Parent deceased before child's birth (300-day posthumous father grace)
        if (!proposedParent.isLiving && proposedParent.deathDate.isNotBlank() && proposedChild.birthDate.isNotBlank()) {
            val deathChrono = FamilyLinkValidator.validateParentDeathChronology(proposedParent, proposedChild, roleStr)
            if (!deathChrono.isAllowed) {
                val dYear = FamilyLinkValidator.extractYear(proposedParent.deathDate)
                return ValidationResult.prohibited(
                    reason = "Biological impossibility: ${deathChrono.message}",
                    shortReason = if (dYear != null) "Passed away ($dYear) before birth" else "Passed away before birth"
                )
            }
        }

        // Co-Parent Policy 1 Check: If child already has the OTHER biological parent, check Articles 37 & 38
        val otherParentId = if (isFemale) proposedChild.effectiveBiologicalFatherId() else proposedChild.effectiveBiologicalMotherId()
        val otherParent = otherParentId?.let { resolveById(it, combinedMap) }
        if (otherParent != null) {
            if (FamilyLinkValidator.isSameId(otherParent.id, proposedParent.id)) {
                return ValidationResult.prohibited(
                    reason = "The same individual cannot be both biological father and biological mother.",
                    shortReason = "Already recorded as the other parent"
                )
            }
            val father = if (isFemale) otherParent else proposedParent
            val mother = if (isFemale) proposedParent else otherParent
            val allPersons = combinedMap.values.toList()
            val coParentCheck = FamilyLinkValidator.validateCoParents(father, mother, allPersons)
            if (!coParentCheck.isValid) {
                if (FamilyLinkValidator.isConsanguineousCoParentOverrideEligible(coParentCheck)) {
                    val relSummary = FamilyLinkValidator.resolveConsanguineousRelationshipSummary(
                        father = father,
                        mother = mother,
                        allPersons = allPersons,
                        fallbackTitle = coParentCheck.errors.firstOrNull()?.title.orEmpty()
                    )
                    val isBloodRelated = FamilyLinkValidator.areCoParentsBloodRelated(father, mother, allPersons)
                    val prompt = FamilyLinkValidator.buildPlainEnglishConsanguineousParentagePrompt(
                        father = father,
                        mother = mother,
                        relationshipSummary = relSummary,
                        isBloodRelated = isBloodRelated
                    )
                    if (!allowPedigreeCollapseConfirmed) {
                        val shortBadge = if (isBloodRelated) {
                            "Close Relative ($relSummary · Pedigree Collapse)"
                        } else {
                            "Prohibited Co-Parents ($relSummary · Policy 1)"
                        }
                        return ValidationResult.requiresPedigreeReview(
                            reason = prompt,
                            shortReason = shortBadge
                        )
                    }
                    return ValidationResult.warning(
                        reason = "Policy 1 confirmed biological birth ($relSummary): ${proposedParent.firstName} and ${otherParent.firstName} will connect above ${proposedChild.firstName} with double solid red lines and no marriage link."
                    )
                }
                val errMsg = coParentCheck.errors.firstOrNull()?.message ?: "Biological co-parents conflict."
                return ValidationResult.prohibited(reason = errMsg, shortReason = errMsg.take(70))
            }
        }

        return ValidationResult.allowed("Valid parent-child link: ${proposedParent.firstName} is biologically and genealogically compatible as $roleStr of ${proposedChild.firstName}.")
    }

    // =========================================================================
    // 3. SHARED ANCESTOR / SAME RELATIVE DEDUPLICATION VALIDATION
    // =========================================================================

    /**
     * Validates deduplicating [personA] (from Tree 1) and [personB] (from Tree 2) into a single individual.
     */
    fun validateSharedAncestor(
        personA: Person,
        personB: Person,
        combinedMap: Map<String, Person>
    ): ValidationResult {
        if (FamilyLinkValidator.isSameId(personA.id, personB.id)) {
            return ValidationResult.prohibited(
                reason = "Cannot deduplicate a person with themselves.",
                shortReason = "Same record"
            )
        }

        // Gender Compatibility
        val genderA = personA.gender.trim().lowercase()
        val genderB = personB.gender.trim().lowercase()
        if (genderA.isNotBlank() && genderB.isNotBlank() && genderA != genderB) {
            return ValidationResult.prohibited(
                reason = "Gender Mismatch: Cannot merge ${personA.firstName} (${personA.gender}) and ${personB.firstName} (${personB.gender}) as the same person. Shared ancestors must share the same biological gender.",
                shortReason = "Gender mismatch (${personA.gender} vs ${personB.gender})"
            )
        }

        // Living vs Deceased consistency
        val aDeceased = !personA.isLiving || personA.deathDate.isNotBlank()
        val bDeceased = !personB.isLiving || personB.deathDate.isNotBlank()
        if (aDeceased != bDeceased) {
            return ValidationResult.prohibited(
                reason = "Vital Status Conflict: ${personA.firstName} is marked ${if (aDeceased) "Deceased" else "Living"}, while ${personB.firstName} is marked ${if (bDeceased) "Deceased" else "Living"}.",
                shortReason = "Living vs Deceased conflict"
            )
        }

        // Chronological Consistency (Birth Year tolerance <= 5 yrs)
        val birthYearA = FamilyLinkValidator.extractYear(personA.birthDate)
        val birthYearB = FamilyLinkValidator.extractYear(personB.birthDate)
        if (birthYearA != null && birthYearB != null) {
            val diff = abs(birthYearA - birthYearB)
            if (diff > 5) {
                return ValidationResult.prohibited(
                    reason = "Chronological Discrepancy: ${personA.firstName} was born in $birthYearA, while ${personB.firstName} was born in $birthYearB ($diff years difference). Individuals with divergent birth years cannot be merged as a shared ancestor.",
                    shortReason = "Birth year $diff yrs apart (max 5)"
                )
            }
        }

        // Name Compatibility Check (exact token, maiden/married surname match, nickname prefix, or close spelling)
        if (!areNamesCompatibleForSamePerson(personA, personB)) {
            return ValidationResult.prohibited(
                reason = "Different Name: ${personA.firstName} ${personA.lastName} and ${personB.firstName} ${personB.lastName} do not match as the same relative.",
                shortReason = "Different name (${personA.firstName} vs ${personB.firstName})"
            )
        }

        // Dual-Spouse Bigamy Trap Prevention (allows merging if one marriage dissolved/widowed into a remarriage)
        val aHasSpouse = isCurrentlyMarried(personA, combinedMap)
        val bHasSpouse = isCurrentlyMarried(personB, combinedMap)
        if (aHasSpouse && bHasSpouse) {
            val spouseA = resolveSpouse(personA, combinedMap)
            val spouseB = resolveSpouse(personB, combinedMap)

            val areSpousesSame = spouseA != null && spouseB != null && (
                FamilyLinkValidator.isSameId(spouseA.id, spouseB.id) ||
                    (spouseA.firstName.equals(spouseB.firstName, ignoreCase = true) &&
                        spouseA.lastName.equals(spouseB.lastName, ignoreCase = true))
                )

            val dissolved = setOf("widowed", "annulled", "divorced")
            val recA = spouseA?.let { personA.marriageRecordFor(it.id) ?: it.marriageRecordFor(personA.id) }
            val recB = spouseB?.let { personB.marriageRecordFor(it.id) ?: it.marriageRecordFor(personB.id) }
            val isOneSpouseDeceasedOrDissolved = (spouseA != null && (!spouseA.isLiving || spouseA.deathDate.isNotBlank() || spouseA.maritalStatus.trim().lowercase() in dissolved || recA?.status?.trim()?.lowercase() in dissolved)) ||
                (spouseB != null && (!spouseB.isLiving || spouseB.deathDate.isNotBlank() || spouseB.maritalStatus.trim().lowercase() in dissolved || recB?.status?.trim()?.lowercase() in dissolved)) ||
                personA.maritalStatus.trim().lowercase() in dissolved ||
                personB.maritalStatus.trim().lowercase() in dissolved

            if (!areSpousesSame && !isOneSpouseDeceasedOrDissolved) {
                val spouseAName = spouseA?.let { "${it.firstName} ${it.lastName}".trim() } ?: "an existing spouse"
                val spouseBName = spouseB?.let { "${it.firstName} ${it.lastName}".trim() } ?: "an existing spouse"
                return ValidationResult.prohibited(
                    reason = "Dual-Spouse Conflict (Bigamy Trap): ${personA.firstName} is married to $spouseAName in Tree 1, while ${personB.firstName} is married to $spouseBName in Tree 2. Merging them would create an illegal bigamous marriage with two conflicting living spouses under Article 35(4) of the Family Code.",
                    shortReason = "Conflicting active spouses ($spouseAName vs $spouseBName)"
                )
            }
        }

        // Conflicting Biological Parents Check
        val faId = personA.effectiveBiologicalFatherId()
        val fbId = personB.effectiveBiologicalFatherId()
        val maId = personA.effectiveBiologicalMotherId()
        val mbId = personB.effectiveBiologicalMotherId()

        if (!faId.isNullOrEmpty() && !fbId.isNullOrEmpty() && !FamilyLinkValidator.isSameId(faId, fbId)) {
            val fa = resolveById(faId, combinedMap)
            val fb = resolveById(fbId, combinedMap)
            if (fa != null && fb != null && !areFirstNamesCompatible(fa.firstName, fb.firstName)) {
                return ValidationResult.prohibited(
                    reason = "Conflicting Parental Lineage: ${personA.firstName} has father ${fa.firstName} ${fa.lastName}, but ${personB.firstName} has father ${fb.firstName} ${fb.lastName}. Deduplicating these records would corrupt ancestral lineage.",
                    shortReason = "Conflicting biological fathers"
                )
            }
        }

        if (!maId.isNullOrEmpty() && !mbId.isNullOrEmpty() && !FamilyLinkValidator.isSameId(maId, mbId)) {
            val ma = resolveById(maId, combinedMap)
            val mb = resolveById(mbId, combinedMap)
            if (ma != null && mb != null && !areFirstNamesCompatible(ma.firstName, mb.firstName)) {
                return ValidationResult.prohibited(
                    reason = "Conflicting Parental Lineage: ${personA.firstName} has mother ${ma.firstName} ${ma.lastName}, but ${personB.firstName} has mother ${mb.firstName} ${mb.lastName}. Deduplicating these records would corrupt ancestral lineage.",
                    shortReason = "Conflicting biological mothers"
                )
            }
        }

        // Post-merge chronological paradox check (children of one record cannot be older than the merged birth year)
        val mergedBirthYear = birthYearA ?: birthYearB
        if (mergedBirthYear != null) {
            val allChildren = combinedMap.values.filter {
                FamilyLinkValidator.isSameId(it.fatherId, personA.id) ||
                    FamilyLinkValidator.isSameId(it.motherId, personA.id) ||
                    FamilyLinkValidator.isSameId(it.fatherId, personB.id) ||
                    FamilyLinkValidator.isSameId(it.motherId, personB.id)
            }
            for (child in allChildren) {
                val cYear = FamilyLinkValidator.extractYear(child.birthDate) ?: continue
                if (cYear - mergedBirthYear < 12) {
                    return ValidationResult.prohibited(
                        reason = "Post-merge chronological paradox: Child ${child.firstName} (born $cYear) cannot be less than 12 years younger than merged parent (born $mergedBirthYear).",
                        shortReason = "Child ${child.firstName} ($cYear) conflicts with birth year $mergedBirthYear"
                    )
                }
            }
        }

        return ValidationResult.allowed("Valid shared ancestor: Both records represent the same individual and can be safely deduplicated.")
    }

    // =========================================================================
    // 4. SIBLING & IN-LAW LINEAGE BRIDGE VALIDATION
    // =========================================================================

    fun validateSiblingBridge(
        personA: Person,
        personB: Person,
        combinedMap: Map<String, Person>
    ): ValidationResult {
        if (FamilyLinkValidator.isSameId(personA.id, personB.id)) {
            return ValidationResult.prohibited("A person cannot be a sibling of themselves.", shortReason = "Same person")
        }

        val isSpouse = personA.hasSpouseId(personB.id) || personB.hasSpouseId(personA.id)
        if (isSpouse) {
            return ValidationResult.prohibited(
                "Under Article 37(2) of the Family Code of the Philippines, marriages between brothers and sisters (whether full or half blood) are void from the beginning. These individuals are currently recorded as spouses.",
                shortReason = "Already married to each other"
            )
        }

        if (FamilyLinkValidator.isAncestorOf(personA.id, personB.id, combinedMap)) {
            return ValidationResult.prohibited(
                "Generational Leap: ${personA.firstName} is already a lineal ancestor of ${personB.firstName}. They cannot be linked as siblings.",
                shortReason = "Already an ancestor"
            )
        }
        if (FamilyLinkValidator.isAncestorOf(personB.id, personA.id, combinedMap)) {
            return ValidationResult.prohibited(
                "Generational Leap: ${personB.firstName} is already a lineal ancestor of ${personA.firstName}. They cannot be linked as siblings.",
                shortReason = "Already a descendant"
            )
        }

        val birthA = FamilyLinkValidator.extractYear(personA.birthDate)
        val birthB = FamilyLinkValidator.extractYear(personB.birthDate)
        if (birthA != null && birthB != null) {
            val gap = abs(birthA - birthB)
            if (gap > 35) {
                val shareRecordedMother = !personA.motherId.isNullOrBlank() &&
                    !personB.motherId.isNullOrBlank() &&
                    FamilyLinkValidator.isSameId(personA.motherId, personB.motherId)
                return if (shareRecordedMother) {
                    ValidationResult.prohibited(
                        "Generational age gap: ${personA.firstName} (born $birthA) and ${personB.firstName} (born $birthB) share the same mother with a $gap-year age difference, exceeding biologically viable maternal sibling spans.",
                        shortReason = "Age gap $gap yrs exceeds maternal limit"
                    )
                } else {
                    ValidationResult.warning(
                        "Generational age gap ($gap years): ${personA.firstName} (born $birthA) and ${personB.firstName} (born $birthB) are more than 35 years apart. Confirm only if they are paternal half-siblings with different mothers."
                    )
                }
            }
        }

        return ValidationResult.allowed("Valid sibling bridge: Clean shared lineage link between ${personA.firstName} and ${personB.firstName}.")
    }

    // =========================================================================
    // 5. UNIFIED 3-TIER CANDIDATE PARTITIONING FOR SMART BRIDGE PICKERS
    // =========================================================================

    /**
     * Dynamically partitions [sideMembers] into 3 tiers ([CandidateTier.ELIGIBLE],
     * [CandidateTier.PEDIGREE_REVIEW], and [CandidateTier.EXCLUDED] with exact 1-line reasons)
     * based on [mode], parent/child direction ([parentIsTreeB]), adoptive switch ([isAdoptiveParent]),
     * and the currently chosen partner on the opposite tree ([otherSelected]).
     */
    fun partitionBridgeCandidates(
        sideMembers: List<Person>,
        oppositeMembers: List<Person>,
        isSideA: Boolean,
        mode: BridgeMode,
        parentIsTreeB: Boolean = false,
        isAdoptiveParent: Boolean = false,
        otherSelected: Person? = null
    ): BridgeCandidatePartition {
        val combinedMap = buildSafeCombinedMap(
            if (isSideA) sideMembers else oppositeMembers,
            if (isSideA) oppositeMembers else sideMembers
        )

        // MARRIAGE UNION ONLY: when one anchor is already chosen, lock the opposite picker strictly
        // to that person's recorded spouse so 0 other members are selectable (all placed in Restricted).
        if (mode == BridgeMode.SPOUSAL_UNION && otherSelected != null) {
            val resolution = resolveRecordedSpouseForMarriageUnion(
                anchor = otherSelected,
                ownTreeMembers = oppositeMembers,
                oppositeTreeMembers = sideMembers
            )
            return partitionLockedOppositeForRecordedSpouse(sideMembers, resolution)
        }

        // Pre-filter opposite members once when no partner is selected yet to keep partitioning O(N) fast
        val effectiveOpposite = if (otherSelected == null && oppositeMembers.isNotEmpty()) {
            when (mode) {
                BridgeMode.SPOUSAL_UNION -> oppositeMembers.filter { opp ->
                    val g = opp.gender.trim()
                    val gOk = g.equals("Male", ignoreCase = true) || g.equals("Female", ignoreCase = true)
                    val oppAge = FamilyLinkValidator.calculateAgeYears(opp.birthDate, opp.deathDate.takeIf { !opp.isLiving })
                    gOk && (oppAge == null || oppAge >= 18)
                }
                BridgeMode.PARENT_CHILD -> {
                    val isParentRole = (isSideA && !parentIsTreeB) || (!isSideA && parentIsTreeB)
                    if (isParentRole) {
                        // Opposite side is child
                        if (isAdoptiveParent) {
                            oppositeMembers.filter { it.adoptiveFatherId.isNullOrBlank() || it.adoptiveMotherId.isNullOrBlank() }
                        } else {
                            oppositeMembers.filter {
                                it.effectiveBiologicalFatherId().isNullOrBlank() || it.effectiveBiologicalMotherId().isNullOrBlank()
                            }
                        }
                    } else {
                        // Opposite side is parent
                        val minAge = if (isAdoptiveParent) RelativeAdoptionRuleEngine.MIN_ADOPTER_AGE_YEARS else 12
                        oppositeMembers.filter { opp ->
                            val g = opp.gender.trim()
                            val gOk = g.equals("Male", ignoreCase = true) || g.equals("Female", ignoreCase = true)
                            val oppAge = FamilyLinkValidator.calculateAgeYears(opp.birthDate, opp.deathDate.takeIf { !opp.isLiving })
                            gOk && (oppAge == null || oppAge >= minAge)
                        }
                    }
                }
                else -> oppositeMembers
            }
        } else {
            oppositeMembers
        }

        val eligible = mutableListOf<BridgeCandidateEvaluation>()
        val review = mutableListOf<BridgeCandidateEvaluation>()
        val excluded = mutableListOf<BridgeCandidateEvaluation>()

        for (candidate in sideMembers) {
            val eval = evaluateSingleCandidate(
                candidate = candidate,
                ownTreeMembers = sideMembers,
                oppositeMembers = effectiveOpposite,
                hadAnyOppositeMembers = oppositeMembers.isNotEmpty(),
                isSideA = isSideA,
                mode = mode,
                parentIsTreeB = parentIsTreeB,
                isAdoptiveParent = isAdoptiveParent,
                otherSelected = otherSelected,
                combinedMap = combinedMap
            )
            when (eval.tier) {
                CandidateTier.ELIGIBLE -> eligible.add(eval)
                CandidateTier.PEDIGREE_REVIEW -> review.add(eval)
                CandidateTier.EXCLUDED -> excluded.add(eval)
            }
        }

        return BridgeCandidatePartition(
            eligible = eligible,
            review = review,
            excluded = excluded
        )
    }

    private fun evaluateSingleCandidate(
        candidate: Person,
        ownTreeMembers: List<Person>,
        oppositeMembers: List<Person>,
        hadAnyOppositeMembers: Boolean,
        isSideA: Boolean,
        mode: BridgeMode,
        parentIsTreeB: Boolean,
        isAdoptiveParent: Boolean,
        otherSelected: Person?,
        combinedMap: Map<String, Person>
    ): BridgeCandidateEvaluation {
        val age = FamilyLinkValidator.calculateAgeYears(
            candidate.birthDate,
            candidate.deathDate.takeIf { !candidate.isLiving }
        )
        val birthYear = FamilyLinkValidator.extractYear(candidate.birthDate)
        val cleanGender = candidate.gender.trim()
        val hasValidGender = cleanGender.equals("Male", ignoreCase = true) || cleanGender.equals("Female", ignoreCase = true)

        when (mode) {
            BridgeMode.SPOUSAL_UNION -> {
                if (!hasValidGender) {
                    return BridgeCandidateEvaluation(candidate, CandidateTier.EXCLUDED, "", "Missing biological gender")
                }
                if (age != null && age < 18) {
                    return BridgeCandidateEvaluation(candidate, CandidateTier.EXCLUDED, "", "Under 18 (age $age)")
                }
                if (isCurrentlyMarried(candidate, combinedMap)) {
                    val isSep = candidate.maritalStatus.equals("Separated", ignoreCase = true)
                    if (!isSep && hadAnyOppositeMembers) {
                        val res = resolveRecordedSpouseForMarriageUnion(
                            anchor = candidate,
                            ownTreeMembers = ownTreeMembers,
                            oppositeTreeMembers = oppositeMembers
                        )
                        if (res.status == SpouseMatchStatus.MATCHED_EXACT || res.status == SpouseMatchStatus.MATCHED_WITH_MISMATCH) {
                            val matched = res.matchedOppositePerson!!
                            val badge = if (res.status == SpouseMatchStatus.MATCHED_EXACT) {
                                "Spouse Match · ${matched.firstName} ${matched.lastName}".trim()
                            } else {
                                "Spouse Match (Check Details)"
                            }
                            return BridgeCandidateEvaluation(candidate, CandidateTier.ELIGIBLE, badge, "")
                        }
                    }
                    val spName = resolveSpouseName(candidate, combinedMap)
                    val why = if (isSep) "Legally separated ($spName)" else "Already married to $spName"
                    return BridgeCandidateEvaluation(candidate, CandidateTier.EXCLUDED, "", why)
                }
                if (otherSelected != null) {
                    val res = validateSpousalUnion(candidate, otherSelected, combinedMap)
                    if (!res.isAllowed) {
                        return BridgeCandidateEvaluation(candidate, CandidateTier.EXCLUDED, "", res.shortReason.ifBlank { res.reason })
                    }
                } else if (hadAnyOppositeMembers) {
                    val anyValid = oppositeMembers.any { opp ->
                        !FamilyLinkValidator.isSameId(candidate.id, opp.id) &&
                            validateSpousalUnion(candidate, opp, combinedMap).isAllowed
                    }
                    if (!anyValid) {
                        return BridgeCandidateEvaluation(candidate, CandidateTier.EXCLUDED, "", "No eligible spouse match in other tree")
                    }
                }
                val statusLabel = candidate.maritalStatus.ifBlank { "Single" }
                val badge = if (age != null) "$statusLabel · Age $age" else statusLabel
                return BridgeCandidateEvaluation(candidate, CandidateTier.ELIGIBLE, badge, "")
            }

            BridgeMode.PARENT_CHILD -> {
                val isParentRole = (isSideA && !parentIsTreeB) || (!isSideA && parentIsTreeB)
                if (isAdoptiveParent) {
                    if (isParentRole) {
                        if (!hasValidGender) {
                            return BridgeCandidateEvaluation(candidate, CandidateTier.EXCLUDED, "", "Missing gender (needed for Adoptive Father/Mother)")
                        }
                        if (age != null && age < RelativeAdoptionRuleEngine.MIN_ADOPTER_AGE_YEARS) {
                            return BridgeCandidateEvaluation(candidate, CandidateTier.EXCLUDED, "", "RA 11642 requires adopter 25+ (age $age)")
                        }
                        if (otherSelected != null) {
                            val res = validateParentChildLink(candidate, otherSelected, combinedMap, isAdoptiveParent = true)
                            if (!res.isAllowed) {
                                return BridgeCandidateEvaluation(candidate, CandidateTier.EXCLUDED, "", res.shortReason.ifBlank { res.reason })
                            }
                        } else if (hadAnyOppositeMembers) {
                            val anyValid = oppositeMembers.any { opp ->
                                validateParentChildLink(candidate, opp, combinedMap, isAdoptiveParent = true).isAllowed
                            }
                            if (!anyValid) {
                                return BridgeCandidateEvaluation(candidate, CandidateTier.EXCLUDED, "", "No eligible adoptee in other tree")
                            }
                        }
                        val roleLabel = if (cleanGender.equals("Female", ignoreCase = true)) "Adoptive Mother" else "Adoptive Father"
                        val badge = if (birthYear != null) "$roleLabel · b. $birthYear" else roleLabel
                        return BridgeCandidateEvaluation(candidate, CandidateTier.ELIGIBLE, badge, "")
                    } else {
                        // Adoptee child side
                        val hasAdoptFather = !candidate.adoptiveFatherId.isNullOrBlank()
                        val hasAdoptMother = !candidate.adoptiveMotherId.isNullOrBlank()
                        if (hasAdoptFather && hasAdoptMother) {
                            return BridgeCandidateEvaluation(candidate, CandidateTier.EXCLUDED, "", "Both adoptive parent slots are filled")
                        }
                        if (otherSelected != null) {
                            val res = validateParentChildLink(otherSelected, candidate, combinedMap, isAdoptiveParent = true)
                            if (!res.isAllowed) {
                                return BridgeCandidateEvaluation(candidate, CandidateTier.EXCLUDED, "", res.shortReason.ifBlank { res.reason })
                            }
                        } else if (hadAnyOppositeMembers) {
                            val anyValid = oppositeMembers.any { opp ->
                                validateParentChildLink(opp, candidate, combinedMap, isAdoptiveParent = true).isAllowed
                            }
                            if (!anyValid) {
                                return BridgeCandidateEvaluation(candidate, CandidateTier.EXCLUDED, "", "No eligible adoptive parent in other tree")
                            }
                        }
                        val hasBothBio = !candidate.effectiveBiologicalFatherId().isNullOrBlank() &&
                            !candidate.effectiveBiologicalMotherId().isNullOrBlank()
                        val badge = if (hasBothBio) "Keeps birth parents + open adoptive slot" else "Open adoptive slot"
                        return BridgeCandidateEvaluation(candidate, CandidateTier.ELIGIBLE, badge, "")
                    }
                } else {
                    // BIOLOGICAL Parent & Child
                    if (isParentRole) {
                        if (!hasValidGender) {
                            return BridgeCandidateEvaluation(candidate, CandidateTier.EXCLUDED, "", "Missing gender (needed for Father/Mother)")
                        }
                        if (age != null && age < 12) {
                            return BridgeCandidateEvaluation(candidate, CandidateTier.EXCLUDED, "", "Under 12 (age $age)")
                        }
                        if (otherSelected != null) {
                            val res = validateParentChildLink(candidate, otherSelected, combinedMap, isAdoptiveParent = false, allowPedigreeCollapseConfirmed = false)
                            if (res.requiresPedigreeCollapseConfirmation) {
                                return BridgeCandidateEvaluation(
                                    person = candidate,
                                    tier = CandidateTier.PEDIGREE_REVIEW,
                                    badge = "⚠ Close Relative (Pedigree Collapse)",
                                    reason = res.shortReason,
                                    reviewPrompt = res.reason
                                )
                            }
                            if (!res.isAllowed) {
                                return BridgeCandidateEvaluation(candidate, CandidateTier.EXCLUDED, "", res.shortReason.ifBlank { res.reason })
                            }
                        } else if (hadAnyOppositeMembers) {
                            val results = oppositeMembers.map { opp ->
                                validateParentChildLink(candidate, opp, combinedMap, isAdoptiveParent = false, allowPedigreeCollapseConfirmed = false)
                            }
                            val hasOk = results.any { it.isAllowed }
                            val hasReview = results.any { it.requiresPedigreeCollapseConfirmation }
                            if (!hasOk && !hasReview) {
                                return BridgeCandidateEvaluation(candidate, CandidateTier.EXCLUDED, "", "No eligible biological child in other tree")
                            }
                        }
                        val roleLabel = if (cleanGender.equals("Female", ignoreCase = true)) "Bio Mother" else "Bio Father"
                        val badge = if (birthYear != null) "$roleLabel · b. $birthYear" else roleLabel
                        return BridgeCandidateEvaluation(candidate, CandidateTier.ELIGIBLE, badge, "")
                    } else {
                        // Biological child side
                        val hasBioFather = !candidate.effectiveBiologicalFatherId().isNullOrBlank()
                        val hasBioMother = !candidate.effectiveBiologicalMotherId().isNullOrBlank()
                        if (hasBioFather && hasBioMother) {
                            return BridgeCandidateEvaluation(
                                candidate,
                                CandidateTier.EXCLUDED,
                                "",
                                "Already has both bio parents (switch to Adoptive if adopted)"
                            )
                        }
                        if (otherSelected != null) {
                            val res = validateParentChildLink(otherSelected, candidate, combinedMap, isAdoptiveParent = false, allowPedigreeCollapseConfirmed = false)
                            if (res.requiresPedigreeCollapseConfirmation) {
                                return BridgeCandidateEvaluation(
                                    person = candidate,
                                    tier = CandidateTier.PEDIGREE_REVIEW,
                                    badge = "⚠ Close Relative (Pedigree Collapse)",
                                    reason = res.shortReason,
                                    reviewPrompt = res.reason
                                )
                            }
                            if (!res.isAllowed) {
                                return BridgeCandidateEvaluation(candidate, CandidateTier.EXCLUDED, "", res.shortReason.ifBlank { res.reason })
                            }
                        } else if (hadAnyOppositeMembers) {
                            val results = oppositeMembers.map { opp ->
                                validateParentChildLink(opp, candidate, combinedMap, isAdoptiveParent = false, allowPedigreeCollapseConfirmed = false)
                            }
                            val hasOk = results.any { it.isAllowed }
                            val hasReview = results.any { it.requiresPedigreeCollapseConfirmation }
                            if (!hasOk && !hasReview) {
                                return BridgeCandidateEvaluation(candidate, CandidateTier.EXCLUDED, "", "No eligible biological parent in other tree")
                            }
                        }
                        val slotBadge = when {
                            !hasBioFather && !hasBioMother -> "Both bio slots open"
                            !hasBioMother -> "Bio Mother open"
                            else -> "Bio Father open"
                        }
                        return BridgeCandidateEvaluation(candidate, CandidateTier.ELIGIBLE, slotBadge, "")
                    }
                }
            }

            BridgeMode.SHARED_ANCESTOR -> {
                if (otherSelected != null) {
                    val res = validateSharedAncestor(candidate, otherSelected, combinedMap)
                    if (!res.isAllowed) {
                        return BridgeCandidateEvaluation(candidate, CandidateTier.EXCLUDED, "", res.shortReason.ifBlank { res.reason })
                    }
                    return BridgeCandidateEvaluation(candidate, CandidateTier.ELIGIBLE, "Verified same person", "")
                } else {
                    val hasMatch = oppositeMembers.any { opp ->
                        !FamilyLinkValidator.isSameId(candidate.id, opp.id) &&
                            validateSharedAncestor(candidate, opp, combinedMap).isAllowed
                    }
                    if (!hasMatch) {
                        return BridgeCandidateEvaluation(candidate, CandidateTier.EXCLUDED, "", "No matching person in the other tree")
                    }
                    return BridgeCandidateEvaluation(candidate, CandidateTier.ELIGIBLE, "Match found in other tree", "")
                }
            }

            BridgeMode.SIBLING_LINEAGE -> {
                if (otherSelected != null) {
                    val res = validateSiblingBridge(candidate, otherSelected, combinedMap)
                    if (!res.isAllowed) {
                        return BridgeCandidateEvaluation(candidate, CandidateTier.EXCLUDED, "", res.shortReason.ifBlank { res.reason })
                    }
                }
                val badge = if (birthYear != null) "Sibling match · b. $birthYear" else "Eligible sibling"
                return BridgeCandidateEvaluation(candidate, CandidateTier.ELIGIBLE, badge, "")
            }
        }
    }

    // =========================================================================
    // 6. RECORDED-SPOUSE MATCHING, AUTO-LOCKING & PROFILE DIFF (MARRIAGE UNION ONLY)
    // =========================================================================

    fun resolveActiveSpouseFromMap(person: Person, personMap: Map<String, Person>): Person? {
        val dissolved = setOf("divorced", "annulled", "widowed")
        if (person.maritalStatus.equals("Single", ignoreCase = true) ||
            person.maritalStatus.trim().lowercase() in dissolved
        ) {
            return null
        }

        val sId = person.spouseId?.trim().orEmpty()
        if (sId.isNotEmpty()) {
            val pairRec = person.marriageRecordFor(sId)
            val pairDissolved = pairRec != null &&
                (pairRec.status.trim().lowercase() in dissolved || pairRec.endDate.isNotBlank())
            if (!pairDissolved) {
                val spouse = resolveById(sId, personMap)
                if (spouse != null &&
                    spouse.isLiving &&
                    spouse.deathDate.isBlank() &&
                    spouse.maritalStatus.trim().lowercase() !in dissolved
                ) {
                    return spouse
                }
            }
        }

        for (rec in person.marriageRecords) {
            val rStat = rec.status.trim().lowercase()
            if (rStat in dissolved || rec.endDate.isNotBlank()) continue
            if (rStat in setOf("active", "married", "separated") || rStat.isBlank()) {
                val spouse = resolveById(rec.spouseId, personMap)
                if (spouse != null &&
                    spouse.isLiving &&
                    spouse.deathDate.isBlank() &&
                    spouse.maritalStatus.trim().lowercase() !in dissolved
                ) {
                    return spouse
                }
            }
        }

        return personMap.values.firstOrNull { candidate ->
            !FamilyLinkValidator.isSameId(candidate.id, person.id) &&
                !candidate.spouseId.isNullOrBlank() &&
                FamilyLinkValidator.isSameId(candidate.spouseId, person.id) &&
                candidate.isLiving &&
                candidate.deathDate.isBlank() &&
                candidate.maritalStatus.trim().lowercase() !in dissolved &&
                candidate.marriageRecordFor(person.id)?.let { r ->
                    r.status.trim().lowercase() !in dissolved && r.endDate.isBlank()
                } != false
        }
    }

    fun findActiveRecordedSpouseInTree(person: Person, ownTreeMembers: List<Person>): Person? {
        val ownMap = ownTreeMembers.filter { it.id.isNotBlank() }.associateBy { it.id.trim() }
        return resolveActiveSpouseFromMap(person, ownMap)
    }

    fun isSameRecordedCrossTreeSpouseCopy(recordedCopy: Person, oppositePerson: Person): Boolean {
        if (FamilyLinkValidator.isSameId(recordedCopy.id, oppositePerson.id)) return false
        return scoreRecordedSpouseProfileMatch(recordedCopy, oppositePerson) >= 45
    }

    private fun scoreRecordedSpouseProfileMatch(recordedCopy: Person, oppositePerson: Person): Int {
        val gA = recordedCopy.gender.trim()
        val gB = oppositePerson.gender.trim()
        if (gA.isNotBlank() && gB.isNotBlank() && !gA.equals(gB, ignoreCase = true)) {
            return 0
        }

        // Prevent cross-generation false match (e.g. Juan Sr. 1960 vs Juan Jr. 1995)
        val birthA = FamilyLinkValidator.extractYear(recordedCopy.birthDate)
        val birthB = FamilyLinkValidator.extractYear(oppositePerson.birthDate)
        if (birthA != null && birthB != null && abs(birthA - birthB) > 12) {
            return 0
        }

        val firstA = normalizeName(recordedCopy.firstName)
        val firstB = normalizeName(oppositePerson.firstName)
        val lastA = normalizeName(recordedCopy.lastName)
        val lastB = normalizeName(oppositePerson.lastName)
        val maidenA = normalizeName(recordedCopy.maidenName)
        val maidenB = normalizeName(oppositePerson.maidenName)

        if (firstA.isBlank() || firstB.isBlank()) return 0

        val exactFirst = firstA == firstB
        val compatFirst = exactFirst || areFirstNamesCompatible(recordedCopy.firstName, oppositePerson.firstName)
        if (!compatFirst) return 0

        val exactSurname = lastA.isNotBlank() && lastB.isNotBlank() && (
            lastA == lastB ||
                (maidenA.isNotBlank() && (maidenA == lastB || maidenA == maidenB)) ||
                (maidenB.isNotBlank() && maidenB == lastA)
            )
        val closeSurname = exactSurname ||
            (lastA.isNotBlank() && lastB.isNotBlank() && levenshteinDistance(lastA, lastB) <= 2)

        var score = when {
            exactFirst && exactSurname -> 100
            compatFirst && exactSurname -> 85
            exactFirst && closeSurname -> 80
            compatFirst && closeSurname -> 70
            // Married woman recorded under husband's surname in one tree and maiden surname in her own tree
            (gA.equals("Female", ignoreCase = true) || gB.equals("Female", ignoreCase = true)) && exactFirst -> 65
            (gA.equals("Female", ignoreCase = true) || gB.equals("Female", ignoreCase = true)) && compatFirst -> 50
            // Exact first name + matching/close birth year when surname had a typo or was left blank
            exactFirst && (lastA.isBlank() || lastB.isBlank() || (birthA != null && birthB != null && abs(birthA - birthB) <= 3)) -> 55
            else -> 0
        }

        if (score > 0 && birthA != null && birthB != null) {
            if (birthA == birthB) score += 10
            else if (abs(birthA - birthB) <= 2) score += 4
        }
        return score
    }

    fun compareSpouseProfiles(recordedCopy: Person, oppositePerson: Person): List<ProfileFieldMismatch> {
        val diffs = mutableListOf<ProfileFieldMismatch>()

        val firstA = normalizeName(recordedCopy.firstName)
        val firstB = normalizeName(oppositePerson.firstName)
        if (firstA != firstB) {
            diffs.add(
                ProfileFieldMismatch(
                    fieldLabel = "First Name",
                    recordedValue = recordedCopy.firstName.trim().ifBlank { "Not set" },
                    oppositeValue = oppositePerson.firstName.trim().ifBlank { "Not set" }
                )
            )
        }

        val midA = normalizeName(recordedCopy.middleName)
        val midB = normalizeName(oppositePerson.middleName)
        val middleMatches = midA == midB ||
            (midA.length == 1 && midB.isNotEmpty() && midB.startsWith(midA)) ||
            (midB.length == 1 && midA.isNotEmpty() && midA.startsWith(midB))
        if (!middleMatches) {
            diffs.add(
                ProfileFieldMismatch(
                    fieldLabel = "Middle Name",
                    recordedValue = recordedCopy.middleName.trim().ifBlank { "Not set" },
                    oppositeValue = oppositePerson.middleName.trim().ifBlank { "Not set" }
                )
            )
        }

        val lastA = normalizeName(recordedCopy.lastName)
        val lastB = normalizeName(oppositePerson.lastName)
        val maidenA = normalizeName(recordedCopy.maidenName)
        val maidenB = normalizeName(oppositePerson.maidenName)
        val surnameMatches = lastA == lastB ||
            (maidenA.isNotBlank() && (maidenA == lastB || maidenA == maidenB)) ||
            (maidenB.isNotBlank() && maidenB == lastA)
        if (!surnameMatches) {
            diffs.add(
                ProfileFieldMismatch(
                    fieldLabel = "Last Name",
                    recordedValue = recordedCopy.lastName.trim().ifBlank { "Not set" },
                    oppositeValue = oppositePerson.lastName.trim().ifBlank { "Not set" }
                )
            )
        }

        val dobA = recordedCopy.birthDate.trim()
        val dobB = oppositePerson.birthDate.trim()
        if (!dobA.equals(dobB, ignoreCase = true)) {
            diffs.add(
                ProfileFieldMismatch(
                    fieldLabel = "Birth Date",
                    recordedValue = dobA.ifBlank { "Not set" },
                    oppositeValue = dobB.ifBlank { "Not set" }
                )
            )
        }

        val genA = recordedCopy.gender.trim()
        val genB = oppositePerson.gender.trim()
        if (genA.isNotBlank() && genB.isNotBlank() && !genA.equals(genB, ignoreCase = true)) {
            diffs.add(
                ProfileFieldMismatch(
                    fieldLabel = "Gender",
                    recordedValue = genA,
                    oppositeValue = genB
                )
            )
        }

        if (recordedCopy.isLiving != oppositePerson.isLiving) {
            diffs.add(
                ProfileFieldMismatch(
                    fieldLabel = "Status",
                    recordedValue = if (recordedCopy.isLiving) "Living" else "Deceased",
                    oppositeValue = if (oppositePerson.isLiving) "Living" else "Deceased"
                )
            )
        } else if (!recordedCopy.isLiving && !oppositePerson.isLiving) {
            val ddA = recordedCopy.deathDate.trim()
            val ddB = oppositePerson.deathDate.trim()
            if (!ddA.equals(ddB, ignoreCase = true)) {
                diffs.add(
                    ProfileFieldMismatch(
                        fieldLabel = "Death Date",
                        recordedValue = ddA.ifBlank { "Not set" },
                        oppositeValue = ddB.ifBlank { "Not set" }
                    )
                )
            }
        }

        return diffs
    }

    /**
     * Resolves [anchor]'s recorded spouse inside [ownTreeMembers] and locates their counterpart
     * inside [oppositeTreeMembers]. Used strictly for [BridgeMode.SPOUSAL_UNION].
     */
    fun resolveRecordedSpouseForMarriageUnion(
        anchor: Person,
        ownTreeMembers: List<Person>,
        oppositeTreeMembers: List<Person>
    ): RecordedSpouseResolution {
        val ownMap = ownTreeMembers.filter { it.id.isNotBlank() }.associateBy { it.id.trim() }
        val anchorName = "${anchor.firstName} ${anchor.lastName}".trim()

        if (anchor.maritalStatus.equals("Separated", ignoreCase = true)) {
            val sepSpouse = resolveActiveSpouseFromMap(anchor, ownMap)
            val spLabel = sepSpouse?.let { "${it.firstName} ${it.lastName}".trim() } ?: "their spouse"
            return RecordedSpouseResolution(
                anchorPerson = anchor,
                status = SpouseMatchStatus.RECORDED_SPOUSE_NOT_IN_OTHER,
                recordedSpouseInOwnTree = sepSpouse,
                summary = "$anchorName is legally separated from $spLabel and cannot enter a new marriage bridge."
            )
        }

        val recordedSpouse = findActiveRecordedSpouseInTree(anchor, ownTreeMembers)
        if (recordedSpouse == null) {
            return RecordedSpouseResolution(
                anchorPerson = anchor,
                status = SpouseMatchStatus.NO_RECORDED_SPOUSE,
                summary = "$anchorName does not have a recorded spouse in their family tree yet."
            )
        }

        val combinedMap = buildSafeCombinedMap(ownTreeMembers, oppositeTreeMembers)
        val anchorGender = anchor.gender.trim()
        val bestMatch = oppositeTreeMembers
            .asSequence()
            .filter { cand ->
                !FamilyLinkValidator.isSameId(cand.id, anchor.id) &&
                    cand.gender.trim().let { g ->
                        (g.equals("Male", ignoreCase = true) || g.equals("Female", ignoreCase = true)) &&
                            !g.equals(anchorGender, ignoreCase = true)
                    }
            }
            .map { cand -> cand to scoreRecordedSpouseProfileMatch(recordedSpouse, cand) }
            .filter { (_, score) -> score >= 45 }
            .sortedByDescending { (_, score) -> score }
            .map { (cand, _) -> cand }
            .firstOrNull { cand ->
                validateSpousalUnion(anchor, cand, combinedMap).isAllowed
            }

        val recName = "${recordedSpouse.firstName} ${recordedSpouse.lastName}".trim()
        if (bestMatch == null) {
            return RecordedSpouseResolution(
                anchorPerson = anchor,
                status = SpouseMatchStatus.RECORDED_SPOUSE_NOT_IN_OTHER,
                recordedSpouseInOwnTree = recordedSpouse,
                summary = "$anchorName has recorded spouse $recName, who does not match any eligible member in the connecting family tree."
            )
        }

        val mismatches = compareSpouseProfiles(recordedSpouse, bestMatch)
        val matchedName = "${bestMatch.firstName} ${bestMatch.lastName}".trim()
        return if (mismatches.isEmpty()) {
            RecordedSpouseResolution(
                anchorPerson = anchor,
                status = SpouseMatchStatus.MATCHED_EXACT,
                recordedSpouseInOwnTree = recordedSpouse,
                matchedOppositePerson = bestMatch,
                mismatches = emptyList(),
                summary = "Recorded spouse $recName matches $matchedName cleanly."
            )
        } else {
            RecordedSpouseResolution(
                anchorPerson = anchor,
                status = SpouseMatchStatus.MATCHED_WITH_MISMATCH,
                recordedSpouseInOwnTree = recordedSpouse,
                matchedOppositePerson = bestMatch,
                mismatches = mismatches,
                summary = "Recorded spouse $recName matched $matchedName with ${mismatches.size} profile difference(s)."
            )
        }
    }

    /**
     * Produces a strict 0-eligible / All-Restricted partition for the opposite picker in Marriage Union
     * whenever the anchor person's recorded spouse is auto-locked (or requires creating a spouse first).
     */
    fun partitionLockedOppositeForRecordedSpouse(
        oppositeMembers: List<Person>,
        resolution: RecordedSpouseResolution
    ): BridgeCandidatePartition {
        val anchorName = "${resolution.anchorPerson.firstName} ${resolution.anchorPerson.lastName}".trim()
        val lockedPartner = resolution.matchedOppositePerson
        val recordedSpouse = resolution.recordedSpouseInOwnTree

        val excluded = oppositeMembers.map { candidate ->
            val reason = when {
                lockedPartner != null && FamilyLinkValidator.isSameId(candidate.id, lockedPartner.id) ->
                    "Auto-selected & locked as $anchorName's recorded spouse"
                lockedPartner != null ->
                    "Locked: $anchorName is already married to ${lockedPartner.firstName} ${lockedPartner.lastName}".trim()
                recordedSpouse != null ->
                    "Locked: $anchorName is already married to ${recordedSpouse.firstName} ${recordedSpouse.lastName}".trim()
                else ->
                    "Create & link a spouse for $anchorName first"
            }
            BridgeCandidateEvaluation(
                person = candidate,
                tier = CandidateTier.EXCLUDED,
                badge = "",
                reason = reason
            )
        }
        return BridgeCandidatePartition(
            eligible = emptyList(),
            review = emptyList(),
            excluded = excluded
        )
    }

    // =========================================================================
    // HELPER UTILITIES
    // =========================================================================

    fun isCurrentlyMarried(person: Person, personMap: Map<String, Person>): Boolean {
        return companionIsCurrentlyMarried(person, personMap)
    }

    fun resolveSpouse(person: Person, personMap: Map<String, Person>): Person? {
        val sId = person.spouseId?.trim() ?: return null
        return resolveById(sId, personMap)
    }

    fun resolveSpouseName(person: Person, personMap: Map<String, Person>): String {
        val spouse = resolveSpouse(person, personMap)
        return spouse?.let { "${it.firstName} ${it.lastName}".trim() } ?: "an existing spouse"
    }

    private fun resolveById(rawId: String, personMap: Map<String, Person>): Person? {
        val trimmed = rawId.trim()
        if (trimmed.isEmpty()) return null
        return personMap[trimmed]
            ?: personMap[trimmed.lowercase()]
            ?: personMap.values.find { FamilyLinkValidator.isSameId(it.id, trimmed) }
    }

    private fun ensureBothInMap(a: Person, b: Person, map: Map<String, Person>): Map<String, Person> {
        val hasA = resolveById(a.id, map) != null
        val hasB = resolveById(b.id, map) != null
        if (hasA && hasB) return map
        val copy = LinkedHashMap(map)
        if (!hasA && a.id.isNotBlank()) copy[a.id.trim()] = a
        if (!hasB && b.id.isNotBlank()) copy[b.id.trim()] = b
        return copy
    }

    private fun buildSafeCombinedMap(treeA: List<Person>, treeB: List<Person>): Map<String, Person> {
        val map = LinkedHashMap<String, Person>()
        for (p in treeA) {
            if (p.id.isNotBlank()) map[p.id.trim()] = p
        }
        for (p in treeB) {
            if (p.id.isNotBlank()) map[p.id.trim()] = p
        }
        return map
    }

    private fun areNamesCompatibleForSamePerson(a: Person, b: Person): Boolean {
        val firstA = normalizeName(a.firstName)
        val firstB = normalizeName(b.firstName)
        if (firstA.isBlank() || firstB.isBlank()) return true

        if (!areFirstNamesCompatible(a.firstName, b.firstName)) return false

        val lastA = normalizeName(a.lastName)
        val lastB = normalizeName(b.lastName)
        val maidenA = normalizeName(a.maidenName)
        val maidenB = normalizeName(b.maidenName)
        if (lastA.isBlank() || lastB.isBlank()) return true

        // Allow married surname differences for females if maiden matches OR first names match clearly
        val surnamesMatch = lastA == lastB ||
            (maidenA.isNotBlank() && (maidenA == lastB || maidenA == maidenB)) ||
            (maidenB.isNotBlank() && maidenB == lastA) ||
            levenshteinDistance(lastA, lastB) <= 2
        if (surnamesMatch) return true

        // Married woman may have maiden name in Tree A and husband's surname in Tree B
        val isFemale = a.gender.equals("Female", ignoreCase = true) || b.gender.equals("Female", ignoreCase = true)
        return isFemale && areFirstNamesCompatible(a.firstName, b.firstName)
    }

    private fun areFirstNamesCompatible(rawA: String, rawB: String): Boolean {
        val a = normalizeName(rawA)
        val b = normalizeName(rawB)
        if (a.isBlank() || b.isBlank()) return true
        if (a == b) return true
        val tokA = a.split(" ").filter { it.isNotBlank() }
        val tokB = b.split(" ").filter { it.isNotBlank() }
        // Exact token overlap (e.g., "Maria Clara" vs "Maria" or "Juan Carlos" vs "Carlos")
        if (tokA.any { ta -> tokB.any { tb -> ta == tb && ta.length >= 2 } }) return true
        // Nickname prefix (e.g., "Joselito" vs "Jose", "Noele" vs "Noel")
        val primaryA = tokA.firstOrNull().orEmpty()
        val primaryB = tokB.firstOrNull().orEmpty()
        if (primaryA.length >= 3 && primaryB.length >= 3) {
            if (primaryA.startsWith(primaryB) || primaryB.startsWith(primaryA)) return true
            if (levenshteinDistance(primaryA, primaryB) <= 2) return true
        }
        return false
    }

    private fun normalizeName(value: String): String {
        return value.trim()
            .lowercase()
            .replace(Regex("[^a-z0-9 ]"), "")
            .replace(Regex("\\s+"), " ")
    }

    private fun levenshteinDistance(s1: String, s2: String): Int {
        if (s1 == s2) return 0
        if (s1.isEmpty()) return s2.length
        if (s2.isEmpty()) return s1.length
        val prev = IntArray(s2.length + 1) { it }
        val curr = IntArray(s2.length + 1)
        for (i in 1..s1.length) {
            curr[0] = i
            for (j in 1..s2.length) {
                val cost = if (s1[i - 1] == s2[j - 1]) 0 else 1
                curr[j] = minOf(curr[j - 1] + 1, prev[j] + 1, prev[j - 1] + cost)
            }
            System.arraycopy(curr, 0, prev, 0, prev.size)
        }
        return prev[s2.length]
    }

    companion object {
        fun isCurrentlyMarried(person: Person, personMap: Map<String, Person>): Boolean =
            companionIsCurrentlyMarried(person, personMap)

        private fun companionIsCurrentlyMarried(person: Person, personMap: Map<String, Person>): Boolean {
            val dissolved = setOf("divorced", "annulled", "widowed")
            if (person.maritalStatus.equals("Single", ignoreCase = true) ||
                person.maritalStatus.trim().lowercase() in dissolved
            ) {
                return false
            }

            // Respect per-union marriageRecords for active/separated unions
            for (rec in person.marriageRecords) {
                val rStat = rec.status.trim().lowercase()
                if (rStat in dissolved || rec.endDate.isNotBlank()) continue
                if (rStat in setOf("active", "married", "separated") || rStat.isBlank()) {
                    val recSpouse = personMap[rec.spouseId.trim()]
                        ?: personMap[rec.spouseId.trim().lowercase()]
                        ?: personMap.values.find { FamilyLinkValidator.isSameId(it.id, rec.spouseId) }
                    if (recSpouse == null || (recSpouse.isLiving && recSpouse.deathDate.isBlank() && recSpouse.maritalStatus.trim().lowercase() !in dissolved)) {
                        return true
                    }
                }
            }

            val sId = person.spouseId?.trim()
            // Legal Separation (Family Code Art. 63(1)) does NOT dissolve the marriage bond
            if (person.maritalStatus.equals("Separated", ignoreCase = true)) {
                if (!sId.isNullOrEmpty()) {
                    val pairRec = person.marriageRecordFor(sId)
                    if (pairRec != null && pairRec.status.trim().lowercase() in dissolved) return false
                    val sepSpouse = personMap[sId]
                        ?: personMap[sId.lowercase()]
                        ?: personMap.values.find { FamilyLinkValidator.isSameId(it.id, sId) }
                    if (sepSpouse == null || (sepSpouse.isLiving && sepSpouse.deathDate.isBlank())) return true
                } else {
                    return true
                }
            }

            if (!sId.isNullOrEmpty()) {
                val pairRec = person.marriageRecordFor(sId)
                if (pairRec != null && pairRec.status.trim().lowercase() in dissolved) return false
                val spouse = personMap[sId]
                    ?: personMap[sId.lowercase()]
                    ?: personMap.values.find { FamilyLinkValidator.isSameId(it.id, sId) }
                if (spouse != null) {
                    if (!spouse.isLiving || spouse.deathDate.isNotBlank()) return false
                    if (spouse.maritalStatus.trim().lowercase() in dissolved) return false
                    return true
                }
            }

            // Plug hole: maritalStatus == "Married" without a linked spouse profile yet still blocks new marriages
            if (person.maritalStatus.equals("Married", ignoreCase = true)) {
                val allRecordsDissolved = person.marriageRecords.isNotEmpty() &&
                    person.marriageRecords.all { it.status.trim().lowercase() in dissolved || it.endDate.isNotBlank() }
                if (!allRecordsDissolved) return true
            }

            return false
        }
    }
}
