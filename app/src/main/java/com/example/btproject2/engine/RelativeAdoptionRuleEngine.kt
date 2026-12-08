package com.example.btproject2.engine

import com.example.btproject2.models.Person
import java.util.Locale
import kotlin.math.abs

/**
 * Single source of truth for Legal & Relative Adoption rules under Philippine Law:
 * - Republic Act No. 11642 (Domestic Administrative Adoption and Alternative Child Care Act, 2022)
 *   - Sec. 4 & Sec. 22(h): Relative adoption within 4th civil degree + extended 5th+ degree adoption
 *   - Sec. 21(a): Minimum adopter age 25 years AND minimum 16-year age gap (waived ONLY for
 *     step-parent adoption — spouse of adoptee's biological parent — or biological parent)
 *   - Sec. 21: Mandatory joint adoption by actively married spouses (except step-parent adoption
 *     or legally separated spouses)
 *   - Sec. 41–42 & Family Code Arts. 37–38: Biological bloodline & marriage prohibitions remain permanent
 *
 * Shared by InteractiveTreeActivity node '+' buttons, AddMemberActivity, EditMemberActivity,
 * MemberDetailActivity, ChildLinkingEligibilityEngine, MemberLinkingEligibilityEngine,
 * FamilyLinkValidator, FamilyRelationshipService, MemberFormLiveValidator, MergeBridgeValidator,
 * ConflictScanner, and KinshipTitleHelper.
 */
object RelativeAdoptionRuleEngine {

    const val MIN_ADOPTER_AGE_YEARS = 25
    const val MIN_ADOPTER_AGE_GAP_YEARS = 16

    enum class AdoptionClassification {
        RELATIVE_4TH_DEGREE,
        EXTENDED_RELATIVE_5TH_PLUS,
        STEP_PARENT,
        GENERAL_NON_RELATIVE
    }

    data class BiologicalTieSummary(
        val isBloodRelated: Boolean,
        val adopterRoleLabel: String,
        val childRoleLabel: String,
        val civilDegree: Int,
        val sharedBloodPct: Double,
        val isAffinityRelative: Boolean = false
    ) {
        val isWithinFourthDegree: Boolean get() = civilDegree in 2..4
        val formattedBloodPct: String
            get() = when {
                sharedBloodPct <= 0.0 -> "0%"
                abs(sharedBloodPct - sharedBloodPct.toInt()) < 0.01 -> "${sharedBloodPct.toInt()}%"
                abs(sharedBloodPct * 10 - (sharedBloodPct * 10).toInt()) < 0.05 ->
                    String.format(Locale.US, "%.1f%%", sharedBloodPct)
                else -> String.format(Locale.US, "%.2f%%", sharedBloodPct)
            }

        val degreeOrdinal: String
            get() = formatOrdinal(civilDegree)
    }

    data class AdoptionEvaluationResult(
        val isAllowed: Boolean,
        val classification: AdoptionClassification,
        val primaryAdopter: Person,
        val requiredJointSpouse: Person?,
        val effectiveAdopters: List<Person>,
        val isStepParentWaiver: Boolean,
        val bioTie: BiologicalTieSummary,
        val blockingIssues: List<FamilyLinkValidator.LinkIssue>,
        val shortReason: String,
        val badgeLabel: String,
        val jointSpouseBadge: String?,
        val arcPillLabel: String,
        val nodeCardBadge: String
    )

    fun formatOrdinal(n: Int): String = when {
        n <= 0 -> ""
        n % 100 in 11..13 -> "${n}th"
        n % 10 == 1 -> "${n}st"
        n % 10 == 2 -> "${n}nd"
        n % 10 == 3 -> "${n}rd"
        else -> "${n}th"
    }

    /**
     * Returns true when [adopter] is the active (non-annulled, non-divorced, non-separated)
     * married spouse of one of [child]'s biological parents — qualifying for the RA 11642 Sec. 21(a)
     * 16-year age gap waiver AND single-adoption exception.
     */
    fun isStepParentOf(
        adopter: Person,
        child: Person,
        allPersons: List<Person>
    ): Boolean {
        if (adopter.id.isBlank()) return false
        val bioFatherId = child.effectiveBiologicalFatherId()
        val bioMotherId = child.effectiveBiologicalMotherId()
        if (FamilyLinkValidator.isSameId(adopter.id, bioFatherId) ||
            FamilyLinkValidator.isSameId(adopter.id, bioMotherId)
        ) {
            return false
        }
        val bioParentIds = listOfNotNull(bioFatherId, bioMotherId)
        if (bioParentIds.isEmpty()) return false

        for (bpId in bioParentIds) {
            val bioParent = FamilyLinkValidator.findPersonInList(bpId, allPersons)
            val linkedById = FamilyLinkValidator.isSameId(adopter.spouseId, bpId) ||
                (bioParent != null && FamilyLinkValidator.isSameId(bioParent.spouseId, adopter.id))
            if (!linkedById) continue

            val rec = adopter.marriageRecordFor(bpId) ?: bioParent?.marriageRecordFor(adopter.id)
            val recStatus = rec?.status?.trim().orEmpty()
            val ended = recStatus.equals("Annulled", ignoreCase = true) ||
                recStatus.equals("Divorced", ignoreCase = true) ||
                recStatus.equals("Separated", ignoreCase = true) ||
                adopter.maritalStatus.equals("Annulled", ignoreCase = true) ||
                adopter.maritalStatus.equals("Divorced", ignoreCase = true) ||
                adopter.maritalStatus.equals("Separated", ignoreCase = true) ||
                bioParent?.maritalStatus.equals("Annulled", ignoreCase = true) == true ||
                bioParent?.maritalStatus.equals("Divorced", ignoreCase = true) == true ||
                bioParent?.maritalStatus.equals("Separated", ignoreCase = true) == true
            if (!ended) return true
        }
        return false
    }

    /**
     * Under RA 11642 Sec. 21, actively married spouses must adopt jointly unless:
     * 1. Step-parent adoption (adopting spouse's own biological child),
     * 2. Spouses are legally separated (or Single / Widowed / Annulled / Divorced), or
     * 3. Spouse is deceased or not recorded in the tree.
     */
    fun findMandatoryJointSpouse(
        adopter: Person,
        child: Person?,
        allPersons: List<Person>
    ): Person? {
        if (child != null && isStepParentOf(adopter, child, allPersons)) {
            return null
        }
        val status = adopter.maritalStatus.trim()
        if (status.equals("Separated", ignoreCase = true) ||
            status.equals("Annulled", ignoreCase = true) ||
            status.equals("Divorced", ignoreCase = true) ||
            status.equals("Widowed", ignoreCase = true) ||
            status.equals("Single", ignoreCase = true)
        ) {
            return null
        }

        val currentSpouse = adopter.spouseId?.let { sid ->
            FamilyLinkValidator.findPersonInList(sid, allPersons)
        } ?: FamilyLinkValidator.findLinkedSpouse(adopter, allPersons) ?: return null

        if (!currentSpouse.isLiving || currentSpouse.deathDate.isNotBlank()) return null
        if (child != null && FamilyLinkValidator.isSameId(currentSpouse.id, child.id)) return null
        if (child != null && child.hasBiologicalParent(currentSpouse.id)) return null

        val rec = adopter.marriageRecordFor(currentSpouse.id) ?: currentSpouse.marriageRecordFor(adopter.id)
        val recStatus = rec?.status?.trim().orEmpty()
        val spouseStatus = currentSpouse.maritalStatus.trim()
        if (recStatus.equals("Annulled", ignoreCase = true) ||
            recStatus.equals("Divorced", ignoreCase = true) ||
            recStatus.equals("Separated", ignoreCase = true) ||
            recStatus.equals("Widowed", ignoreCase = true) ||
            spouseStatus.equals("Separated", ignoreCase = true) ||
            spouseStatus.equals("Annulled", ignoreCase = true) ||
            spouseStatus.equals("Divorced", ignoreCase = true)
        ) {
            return null
        }

        // Joint adoption fills Adoptive Father (Male) + Adoptive Mother (Female)
        if (adopter.gender.isNotBlank() &&
            currentSpouse.gender.isNotBlank() &&
            adopter.gender.equals(currentSpouse.gender, ignoreCase = true)
        ) {
            return null
        }

        return currentSpouse
    }

    /**
     * Classifies the pure biological kinship tie between [adopter] and [child] without spouse recursion loops.
     */
    fun classifyBiologicalTie(
        adopter: Person,
        child: Person,
        allPersons: List<Person>,
        checkSpouseAffinity: Boolean = true
    ): BiologicalTieSummary {
        val aId = adopter.id.trim().ifBlank { "__draft_adopter__" }
        val cId = child.id.trim().ifBlank { "__draft_child__" }
        if (aId.equals(cId, ignoreCase = true)) {
            return BiologicalTieSummary(false, "Self", "Self", 0, 0.0)
        }

        val map = linkedMapOf<String, Person>()
        for (p in allPersons) {
            val pid = p.id.trim()
            if (pid.isNotEmpty()) map[pid] = p
        }
        val effAdopter = if (adopter.id.isBlank()) adopter.copy(id = aId) else adopter
        val effChild = if (child.id.isBlank()) child.copy(id = cId) else child
        map[effAdopter.id.trim()] = effAdopter
        map[effChild.id.trim()] = effChild

        val snapshot = BloodlineStateEngine.BloodlineGraphSnapshot.fromPersonMap(map)
        val state = BloodlineStateEngine.tracePair(
            personAId = effAdopter.id.trim(),
            personBId = effChild.id.trim(),
            snapshot = snapshot
        )

        if (state.isBiologicalBloodRelated && (state.minimalDistanceA > 0 || state.minimalDistanceB > 0)) {
            val dA = state.minimalDistanceA
            val dB = state.minimalDistanceB
            val deg = (dA + dB).coerceAtLeast(1)
            val pct = state.sharedBloodPercentage
            val aMale = effAdopter.gender.equals("Male", ignoreCase = true)
            val aFemale = effAdopter.gender.equals("Female", ignoreCase = true)
            val cMale = effChild.gender.equals("Male", ignoreCase = true)
            val cFemale = effChild.gender.equals("Female", ignoreCase = true)

            val rolePair: Pair<String, String> = when {
                dA == 0 && dB == 1 -> (if (aFemale) "Biological Mother" else if (aMale) "Biological Father" else "Biological Parent") to
                    (if (cFemale) "Biological Daughter" else if (cMale) "Biological Son" else "Biological Child")
                dA == 0 && dB == 2 -> (if (aFemale) "Biological Grandmother" else if (aMale) "Biological Grandfather" else "Biological Grandparent") to
                    (if (cFemale) "Biological Granddaughter" else if (cMale) "Biological Grandson" else "Biological Grandchild")
                dA == 0 && dB == 3 -> (if (aFemale) "Biological Great-Grandmother" else if (aMale) "Biological Great-Grandfather" else "Biological Great-Grandparent") to
                    (if (cFemale) "Biological Great-Granddaughter" else if (cMale) "Biological Great-Grandson" else "Biological Great-Grandchild")
                dA == 1 && dB == 1 -> {
                    val sibPrefix = if (pct > 0.0 && pct < 37.5) "Biological Half-" else "Biological "
                    (if (aFemale) "${sibPrefix}Sister" else if (aMale) "${sibPrefix}Brother" else "${sibPrefix}Sibling") to
                        (if (cFemale) "${sibPrefix}Sister" else if (cMale) "${sibPrefix}Brother" else "${sibPrefix}Sibling")
                }
                dA == 1 && dB == 2 -> (if (aFemale) "Biological Aunt" else if (aMale) "Biological Uncle" else "Biological Aunt/Uncle") to
                    (if (cFemale) "Biological Niece" else if (cMale) "Biological Nephew" else "Biological Niece/Nephew")
                dA == 1 && dB == 3 -> (if (aFemale) "Biological Great-Aunt" else if (aMale) "Biological Great-Uncle" else "Biological Great-Aunt/Uncle") to
                    (if (cFemale) "Biological Grand-Niece" else if (cMale) "Biological Grand-Nephew" else "Biological Grand-Niece/Nephew")
                dA == 2 && dB == 2 -> "Biological 1st Cousin" to "Biological 1st Cousin"
                dA == 2 && dB == 3 -> "1st Cousin of Birth Parent (1st Cousin Once Removed)" to "1st Cousin Once Removed"
                dA == 3 && dB == 2 -> "1st Cousin Once Removed" to "1st Cousin Once Removed"
                else -> {
                    val base = "Biological Relative (${formatOrdinal(deg)} Degree)"
                    base to base
                }
            }
            val (adopterRole, childRole) = rolePair
            return BiologicalTieSummary(
                isBloodRelated = true,
                adopterRoleLabel = adopterRole,
                childRoleLabel = childRole,
                civilDegree = deg,
                sharedBloodPct = pct
            )
        }

        // Non-recursive spouse affinity check (e.g. Tita Clara married to Tito Marco -> Aunt by Marriage, 3rd Degree)
        if (checkSpouseAffinity && !effAdopter.spouseId.isNullOrBlank()) {
            val sp = FamilyLinkValidator.findPersonInList(effAdopter.spouseId, allPersons)
            if (sp != null && !FamilyLinkValidator.isSameId(sp.id, effChild.id)) {
                val spTie = classifyBiologicalTie(sp, effChild, allPersons, checkSpouseAffinity = false)
                if (spTie.isBloodRelated && spTie.civilDegree in 2..4) {
                    val aMale = effAdopter.gender.equals("Male", ignoreCase = true)
                    val aFemale = effAdopter.gender.equals("Female", ignoreCase = true)
                    val affRole = when {
                        spTie.civilDegree == 3 -> if (aFemale) "Aunt by Marriage (Affinity)" else if (aMale) "Uncle by Marriage (Affinity)" else "Aunt/Uncle by Marriage"
                        else -> "${spTie.adopterRoleLabel.removePrefix("Biological ").trim()} by Marriage"
                    }
                    val childAff = when {
                        spTie.civilDegree == 3 -> if (effChild.gender.equals("Female", ignoreCase = true)) "Niece by Affinity" else if (effChild.gender.equals("Male", ignoreCase = true)) "Nephew by Affinity" else "Relative by Affinity"
                        else -> "Relative by Affinity"
                    }
                    return BiologicalTieSummary(
                        isBloodRelated = false,
                        adopterRoleLabel = affRole,
                        childRoleLabel = childAff,
                        civilDegree = spTie.civilDegree,
                        sharedBloodPct = 0.0,
                        isAffinityRelative = true
                    )
                }
            }
        }

        return BiologicalTieSummary(
            isBloodRelated = false,
            adopterRoleLabel = "Legal Adoptive Parent",
            childRoleLabel = "Adopted Child",
            civilDegree = 0,
            sharedBloodPct = 0.0
        )
    }

    /**
     * Full RA 11642 evaluation for [primaryAdopter] legally adopting [child].
     *
     * @param expectedRole Optional explicit slot ("adoptive father" / "adoptive mother"). If null, inferred from gender.
     * @param enforceJointSpouse When true (default), automatically discovers and validates an active married spouse
     *        under RA 11642 Sec. 21 so married couples cannot bypass joint-adoption eligibility.
     * @param checkSlotOccupancy When true (default), blocks if the target adoptive slot is already held by another person.
     */
    fun evaluateAdoption(
        primaryAdopter: Person,
        child: Person,
        allPersons: List<Person>,
        expectedRole: String? = null,
        enforceJointSpouse: Boolean = true,
        checkSlotOccupancy: Boolean = true
    ): AdoptionEvaluationResult {
        val bioTie = classifyBiologicalTie(primaryAdopter, child, allPersons)
        val isStep = isStepParentOf(primaryAdopter, child, allPersons)
        val jointSpouse = if (enforceJointSpouse) {
            findMandatoryJointSpouse(primaryAdopter, child, allPersons)
        } else {
            null
        }
        val effectiveAdopters = if (jointSpouse != null) listOf(primaryAdopter, jointSpouse) else listOf(primaryAdopter)

        val classification = when {
            isStep -> AdoptionClassification.STEP_PARENT
            bioTie.isBloodRelated && bioTie.isWithinFourthDegree -> AdoptionClassification.RELATIVE_4TH_DEGREE
            bioTie.isAffinityRelative && bioTie.isWithinFourthDegree -> AdoptionClassification.RELATIVE_4TH_DEGREE
            bioTie.isBloodRelated && bioTie.civilDegree >= 5 -> AdoptionClassification.EXTENDED_RELATIVE_5TH_PLUS
            else -> AdoptionClassification.GENERAL_NON_RELATIVE
        }

        val issues = mutableListOf<FamilyLinkValidator.LinkIssue>()

        val primaryRole = expectedRole?.takeIf { it.isNotBlank() }
            ?: if (primaryAdopter.gender.equals("Female", ignoreCase = true)) "adoptive mother" else "adoptive father"

        issues.addAll(
            evaluateSingleAdopterSlot(
                adopter = primaryAdopter,
                child = child,
                role = primaryRole,
                allPersons = allPersons,
                isStepParent = isStep,
                checkSlotOccupancy = checkSlotOccupancy,
                prefix = ""
            )
        )

        if (jointSpouse != null) {
            val spouseRole = if (jointSpouse.gender.equals("Female", ignoreCase = true)) "adoptive mother" else "adoptive father"
            val spouseStep = isStepParentOf(jointSpouse, child, allPersons)
            issues.addAll(
                evaluateSingleAdopterSlot(
                    adopter = jointSpouse,
                    child = child,
                    role = spouseRole,
                    allPersons = allPersons,
                    isStepParent = spouseStep,
                    checkSlotOccupancy = checkSlotOccupancy,
                    prefix = "Joint spouse ${jointSpouse.firstName} (required by RA 11642 Sec. 21): "
                )
            )
        }

        val badgeLabel = when (classification) {
            AdoptionClassification.STEP_PARENT -> "Step-Parent · 16-Yr Gap Waived"
            AdoptionClassification.RELATIVE_4TH_DEGREE -> if (bioTie.isBloodRelated) {
                "Relative · ${bioTie.degreeOrdinal} Deg · ${bioTie.formattedBloodPct} Blood"
            } else {
                "Relative (Affinity · ${bioTie.degreeOrdinal} Deg) · 0% Blood"
            }
            AdoptionClassification.EXTENDED_RELATIVE_5TH_PLUS ->
                "Extended Relative · ${bioTie.degreeOrdinal} Deg · ${bioTie.formattedBloodPct} Blood"
            AdoptionClassification.GENERAL_NON_RELATIVE -> "Legal Adoption · 0% Blood"
        }

        val jointBadge = jointSpouse?.let { sp ->
            val spLabel = sp.firstName.ifBlank { sp.standardDisplayName }
            "Joint w/ $spLabel (Sec. 21)"
        }

        val arcPillLabel = when (classification) {
            AdoptionClassification.STEP_PARENT -> "Step-Parent · 16-Yr Waived"
            AdoptionClassification.RELATIVE_4TH_DEGREE -> if (bioTie.isBloodRelated) {
                "Relative Adoption · ${bioTie.formattedBloodPct} Bio"
            } else {
                "Relative Adoption · RA 11642"
            }
            AdoptionClassification.EXTENDED_RELATIVE_5TH_PLUS ->
                "Extended Relative · ${bioTie.degreeOrdinal} Deg"
            AdoptionClassification.GENERAL_NON_RELATIVE -> "Legal Adoptive · RA 11642"
        }

        val nodeCardBadge = when (classification) {
            AdoptionClassification.STEP_PARENT -> "STEP-ADOPTED"
            AdoptionClassification.RELATIVE_4TH_DEGREE,
            AdoptionClassification.EXTENDED_RELATIVE_5TH_PLUS -> "RELATIVE ADOPT"
            AdoptionClassification.GENERAL_NON_RELATIVE -> "ADOPTIVE"
        }

        val shortReason = issues.firstOrNull()?.message.orEmpty()

        return AdoptionEvaluationResult(
            isAllowed = issues.isEmpty(),
            classification = classification,
            primaryAdopter = primaryAdopter,
            requiredJointSpouse = jointSpouse,
            effectiveAdopters = effectiveAdopters,
            isStepParentWaiver = isStep,
            bioTie = bioTie,
            blockingIssues = issues,
            shortReason = shortReason,
            badgeLabel = badgeLabel,
            jointSpouseBadge = jointBadge,
            arcPillLabel = arcPillLabel,
            nodeCardBadge = nodeCardBadge
        )
    }

    /**
     * Evaluates a single adopter slot without automatically recursing into a spouse check.
     */
    fun evaluateSingleAdopterSlot(
        adopter: Person,
        child: Person,
        role: String,
        allPersons: List<Person>,
        isStepParent: Boolean = isStepParentOf(adopter, child, allPersons),
        checkSlotOccupancy: Boolean = false,
        prefix: String = ""
    ): List<FamilyLinkValidator.LinkIssue> {
        val issues = mutableListOf<FamilyLinkValidator.LinkIssue>()
        val isFatherRole = role.contains("father", ignoreCase = true)
        val fieldKey = if (isFatherRole) "adoptiveFatherId" else "adoptiveMotherId"
        val slotTitle = if (isFatherRole) "Adoptive Father" else "Adoptive Mother"
        val label = "${adopter.firstName} ${adopter.lastName}".trim().ifEmpty { "Selected parent" }
        val childLabel = "${child.firstName} ${child.lastName}".trim().ifEmpty { "this member" }

        // 1. Self check
        if (adopter.id.isNotBlank() && FamilyLinkValidator.isSameId(adopter.id, child.id)) {
            issues.add(
                FamilyLinkValidator.LinkIssue(
                    type = FamilyLinkValidator.IssueType.FATAL_ERROR,
                    title = "Self-Relationship Error",
                    message = "${prefix}A person ($label) cannot be their own $role.",
                    field = fieldKey
                )
            )
            return issues
        }

        // 2. Gender-to-slot check
        val genderNorm = adopter.gender.trim().lowercase(Locale.ROOT)
        if (isFatherRole && genderNorm == "female") {
            issues.add(
                FamilyLinkValidator.LinkIssue(
                    type = FamilyLinkValidator.IssueType.FATAL_ERROR,
                    title = "Wrong Adoptive Slot for Gender",
                    message = "${prefix}$label is Female and cannot be linked in the Adoptive Father slot. Choose Adoptive Mother instead.",
                    field = fieldKey
                )
            )
            return issues
        }
        if (!isFatherRole && genderNorm == "male") {
            issues.add(
                FamilyLinkValidator.LinkIssue(
                    type = FamilyLinkValidator.IssueType.FATAL_ERROR,
                    title = "Wrong Adoptive Slot for Gender",
                    message = "${prefix}$label is Male and cannot be linked in the Adoptive Mother slot. Choose Adoptive Father instead.",
                    field = fieldKey
                )
            )
            return issues
        }

        // 3. Cross-slot duplicates (cannot already be biological parent or opposite adoptive parent)
        if (FamilyLinkValidator.isSameId(adopter.id, child.effectiveBiologicalFatherId()) ||
            FamilyLinkValidator.isSameId(adopter.id, child.effectiveBiologicalMotherId())
        ) {
            issues.add(
                FamilyLinkValidator.LinkIssue(
                    type = FamilyLinkValidator.IssueType.FATAL_ERROR,
                    title = "Already Linked as Birth Parent",
                    message = "${prefix}$label is already recorded as ${child.firstName}'s birth parent and cannot also fill an adoptive slot.",
                    field = fieldKey
                )
            )
            return issues
        }

        val oppositeAdoptiveId = if (isFatherRole) child.adoptiveMotherId else child.adoptiveFatherId
        if (!oppositeAdoptiveId.isNullOrBlank() && FamilyLinkValidator.isSameId(adopter.id, oppositeAdoptiveId)) {
            issues.add(
                FamilyLinkValidator.LinkIssue(
                    type = FamilyLinkValidator.IssueType.FATAL_ERROR,
                    title = "Duplicate Adoptive Parent",
                    message = "${prefix}$label cannot be assigned as both Adoptive Father and Adoptive Mother.",
                    field = fieldKey
                )
            )
            return issues
        }

        // 4. Existing adoptive slot occupancy (4-parent cap: max 1 Adoptive Father + max 1 Adoptive Mother)
        if (checkSlotOccupancy) {
            val existingSameSlotId = if (isFatherRole) child.effectiveAdoptiveFatherId() else child.effectiveAdoptiveMotherId()
            if (!existingSameSlotId.isNullOrBlank() && !FamilyLinkValidator.isSameId(existingSameSlotId, adopter.id)) {
                val holder = FamilyLinkValidator.findPersonInList(existingSameSlotId, allPersons)
                val holderName = holder?.standardDisplayName?.ifBlank { "${holder.firstName} ${holder.lastName}".trim() }
                    ?: "an existing $slotTitle"
                issues.add(
                    FamilyLinkValidator.LinkIssue(
                        type = FamilyLinkValidator.IssueType.FATAL_ERROR,
                        title = "Adoptive Slot Already Occupied",
                        message = "${prefix}$childLabel already has an active $slotTitle ($holderName). Clear or replace them first.",
                        legalArticle = "RA 11642 (Maximum 2 Legal Adoptive Parents)",
                        field = fieldKey
                    )
                )
                return issues
            }
        }

        // 5. Spouse check (Art. 38(4) Family Code)
        if (adopter.id.isNotBlank() && child.id.isNotBlank() &&
            (adopter.hasSpouseId(child.id) || child.hasSpouseId(adopter.id))
        ) {
            issues.add(
                FamilyLinkValidator.LinkIssue(
                    type = FamilyLinkValidator.IssueType.FATAL_ERROR,
                    title = "Prohibited Adoptive Link (Spouse)",
                    message = "${prefix}$label and ${child.firstName} are spouses and cannot be linked as adopter and adopted child.",
                    legalArticle = "Article 38 (4), Family Code of the Philippines",
                    field = fieldKey
                )
            )
            return issues
        }

        // 6. Combined graph cycle check (child cannot already be an ancestor of adopter)
        val personMap = FamilyLinkValidator.normalizePersonMap(allPersons)
        if (adopter.id.isNotBlank()) personMap[adopter.id.trim().lowercase(Locale.ROOT)] = adopter
        if (child.id.isNotBlank()) personMap[child.id.trim().lowercase(Locale.ROOT)] = child
        val isInverted = (child.id.isNotBlank() && (
            FamilyLinkValidator.isSameId(child.id, adopter.fatherId) ||
                FamilyLinkValidator.isSameId(child.id, adopter.motherId) ||
                FamilyLinkValidator.isSameId(child.id, adopter.adoptiveFatherId) ||
                FamilyLinkValidator.isSameId(child.id, adopter.adoptiveMotherId) ||
                (adopter.id.isNotBlank() && FamilyLinkValidator.isAncestorInCombinedGraph(child.id, adopter.id, personMap))
            ))
        if (isInverted) {
            issues.add(
                FamilyLinkValidator.LinkIssue(
                    type = FamilyLinkValidator.IssueType.FATAL_ERROR,
                    title = "Circular Ancestry Loop",
                    message = "${prefix}Cannot link $label as $role of ${child.firstName}: ${child.firstName} is already an ancestor/parent of $label.",
                    field = fieldKey
                )
            )
            return issues
        }

        // 7. RA 11642 Sec. 21(a): Minimum adopter age 25 years (applies to living adopters & deceased adopters with deathDate)
        if (adopter.birthDate.isNotBlank()) {
            val adopterAge = when {
                adopter.isLiving -> FamilyLinkValidator.calculateAgeYears(adopter.birthDate)
                adopter.deathDate.isNotBlank() -> FamilyLinkValidator.calculateAgeYears(adopter.birthDate, adopter.deathDate)
                else -> null
            }
            if (adopterAge != null && adopterAge < MIN_ADOPTER_AGE_YEARS) {
                val tense = if (adopter.isLiving) "is $adopterAge years old" else "passed away at age $adopterAge"
                issues.add(
                    FamilyLinkValidator.LinkIssue(
                        type = FamilyLinkValidator.IssueType.FATAL_ERROR,
                        title = "Under Minimum Adoptive Age (RA 11642)",
                        message = "${prefix}$label $tense. Under Section 21(a) of Republic Act No. 11642, every adopter (including biological relatives) must be at least $MIN_ADOPTER_AGE_YEARS years old.",
                        legalArticle = "Section 21(a), Republic Act No. 11642",
                        field = fieldKey
                    )
                )
            }
        }

        // 8. RA 11642 Sec. 21(a): Adopter must be at least 16 years older than adoptee (waived ONLY for step-parent adoption)
        val adopterYear = FamilyLinkValidator.extractYear(adopter.birthDate)
        val childYear = FamilyLinkValidator.extractYear(child.birthDate)
        if (adopterYear != null && childYear != null) {
            val gap = childYear - adopterYear
            if (gap <= 0) {
                issues.add(
                    FamilyLinkValidator.LinkIssue(
                        type = FamilyLinkValidator.IssueType.FATAL_ERROR,
                        title = "Impossible Age Gap",
                        message = "${prefix}$label (born $adopterYear) must be born earlier than ${child.firstName} (born $childYear) to be their adoptive parent.",
                        field = fieldKey
                    )
                )
            } else if (gap < MIN_ADOPTER_AGE_GAP_YEARS && !isStepParent) {
                issues.add(
                    FamilyLinkValidator.LinkIssue(
                        type = FamilyLinkValidator.IssueType.FATAL_ERROR,
                        title = "RA 11642 Age Gap Requirement (16 Years)",
                        message = "${prefix}$label (born $adopterYear) is only $gap year(s) older than ${child.firstName} (born $childYear). Under Section 21(a) of Republic Act No. 11642, an adopter must be at least $MIN_ADOPTER_AGE_GAP_YEARS years older than the adoptee (waived only for step-parent adoption, not for relatives).",
                        legalArticle = "Section 21(a), Republic Act No. 11642",
                        field = fieldKey
                    )
                )
            }
        }

        // 9. Zero-day death chronology check (cannot adopt child born after passing)
        val adoptDeath = FamilyLinkValidator.validateAdoptiveParentDeathChronology(adopter, child, role)
        if (!adoptDeath.isAllowed) {
            issues.add(
                FamilyLinkValidator.LinkIssue(
                    type = FamilyLinkValidator.IssueType.FATAL_ERROR,
                    title = "Deceased Adoptive Parent Conflict",
                    message = "${prefix}${adoptDeath.message}",
                    legalArticle = "RA 11642 & Chronological Feasibility",
                    field = fieldKey
                )
            )
        }

        return issues
    }

    /**
     * Convenience helper for UI components to inspect an existing child's adoptive link classification
     * (e.g., for tree canvas arc pill & node badge rendering).
     */
    fun describeExistingAdoptiveLink(
        adopter: Person,
        child: Person,
        allPersons: List<Person>
    ): AdoptionEvaluationResult = evaluateAdoption(
        primaryAdopter = adopter,
        child = child,
        allPersons = allPersons,
        enforceJointSpouse = false,
        checkSlotOccupancy = false
    )
}
