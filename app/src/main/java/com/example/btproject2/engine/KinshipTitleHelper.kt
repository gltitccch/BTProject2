package com.example.btproject2.engine

import com.example.btproject2.models.Person

/**
 * Resolves genealogical kinship titles (e.g. FATHER, GRANDMOTHER, FULL BROTHER, HALF-SISTER, STEPBROTHER, PATRIARCH)
 * for any person in a family tree relative to an active focal person.
 *
 * Sibling and Step-Family Rules:
 * 1. Share both biological parents -> Full Siblings (FULL BROTHER / FULL SISTER).
 * 2. Share only one biological parent -> Half-Siblings (HALF-BROTHER / HALF-SISTER).
 * 3. Share no biological parent, but parents are spouses/partners -> Step-Siblings (STEPBROTHER / STEPSISTER).
 * 4. Spouse of a child's biological parent -> Step-Parent (STEPFATHER / STEPMOTHER), unless separate adoption record exists.
 * 5. Step-parents, step-siblings, and in-laws are NOT treated as blood relatives in consanguinity calculation (0 degrees).
 * 6. Half-siblings share one biological parent and remain blood relatives (2nd degree collateral consanguinity).
 */
object KinshipTitleHelper {

    enum class SiblingCategory {
        FULL_SIBLING,
        HALF_SIBLING,
        STEP_SIBLING,
        ADOPTIVE_SIBLING,
        NONE
    }

    data class SiblingGroup(
        val fullSiblings: List<Person> = emptyList(),
        val halfSiblings: List<Person> = emptyList(),
        val stepSiblings: List<Person> = emptyList(),
        val adoptiveSiblings: List<Person> = emptyList()
    ) {
        val all: List<Person> get() = (fullSiblings + halfSiblings + stepSiblings + adoptiveSiblings).distinctBy { it.id }
        val hasAny: Boolean get() = all.isNotEmpty()
        val totalCount: Int get() = all.size
    }

    data class StepFamilyGroup(
        val stepParents: List<Person> = emptyList(),
        val stepChildren: List<Person> = emptyList(),
        val stepSiblings: List<Person> = emptyList()
    ) {
        val hasAny: Boolean get() = stepParents.isNotEmpty() || stepChildren.isNotEmpty() || stepSiblings.isNotEmpty()
    }

    fun isBio(relType: String?): Boolean =
        relType.isNullOrBlank() || relType.equals("Biological", ignoreCase = true)

    fun isAdopt(relType: String?): Boolean =
        relType != null && (relType.equals("Adopted", ignoreCase = true) || relType.equals("Adoptive", ignoreCase = true))

    /**
     * Classifies the sibling relationship between [a] and [b].
     */
    fun classifySibling(
        a: Person,
        b: Person,
        byId: Map<String, Person>
    ): SiblingCategory {
        if (a.id == b.id) return SiblingCategory.NONE

        val aFatherId = a.fatherId?.takeIf { it.isNotBlank() }
        val aMotherId = a.motherId?.takeIf { it.isNotBlank() }
        val bFatherId = b.fatherId?.takeIf { it.isNotBlank() }
        val bMotherId = b.motherId?.takeIf { it.isNotBlank() }

        val aBioFather = if (isBio(a.fatherRelationshipType)) aFatherId else null
        val aBioMother = if (isBio(a.motherRelationshipType)) aMotherId else null
        val bBioFather = if (isBio(b.fatherRelationshipType)) bFatherId else null
        val bBioMother = if (isBio(b.motherRelationshipType)) bMotherId else null

        val sharesBioFather = !aBioFather.isNullOrBlank() && aBioFather == bBioFather
        val sharesBioMother = !aBioMother.isNullOrBlank() && aBioMother == bBioMother

        // Rule 1: Full siblings (both biological parents shared)
        if (sharesBioFather && sharesBioMother) {
            return SiblingCategory.FULL_SIBLING
        }

        // Rule 2: Half-siblings (25% shared biological blood via one parent — must NOT be hidden by adoptive link on the other parent!)
        if (sharesBioFather || sharesBioMother) {
            return SiblingCategory.HALF_SIBLING
        }

        // Rule 3: Adoptive sibling (no biological parent shared, but shares an adoptive/legal parent across dual or legacy slots)
        val aAdoptParents = a.allAdoptiveParentIds()
        val bAdoptParents = b.allAdoptiveParentIds()
        val aAllNonStepParents = a.allBiologicalParentIds() + aAdoptParents
        val bAllNonStepParents = b.allBiologicalParentIds() + bAdoptParents
        val isAdoptive = (aAdoptParents.any { ap -> bAllNonStepParents.any { bp -> ap.equals(bp, ignoreCase = true) } } ||
                bAdoptParents.any { bp -> aAllNonStepParents.any { ap -> ap.equals(bp, ignoreCase = true) } })
        if (isAdoptive) {
            return SiblingCategory.ADOPTIVE_SIBLING
        }

        // Rule 3: If two children share no biological parent, but their parents are spouses or partners, label them as step-siblings.
        val aParents = listOfNotNull(aFatherId?.let { byId[it] }, aMotherId?.let { byId[it] })
        val bParents = listOfNotNull(bFatherId?.let { byId[it] }, bMotherId?.let { byId[it] })

        val parentsAreSpouses = aParents.any { pA ->
            bParents.any { pB ->
                pA.id != pB.id && (pA.hasSpouseId(pB.id) || pB.hasSpouseId(pA.id))
            }
        }

        if (parentsAreSpouses) {
            return SiblingCategory.STEP_SIBLING
        }

        return SiblingCategory.NONE
    }

    /**
     * Resolves categorized siblings (Full, Half, Step, Adoptive) for a person.
     */
    fun getSiblingsForPerson(person: Person, allMembers: List<Person>): SiblingGroup {
        val byId = allMembers.associateBy { it.id }
        val full = mutableListOf<Person>()
        val half = mutableListOf<Person>()
        val step = mutableListOf<Person>()
        val adopt = mutableListOf<Person>()

        for (other in allMembers) {
            if (other.id == person.id) continue
            when (classifySibling(other, person, byId)) {
                SiblingCategory.FULL_SIBLING -> full.add(other)
                SiblingCategory.HALF_SIBLING -> half.add(other)
                SiblingCategory.STEP_SIBLING -> step.add(other)
                SiblingCategory.ADOPTIVE_SIBLING -> adopt.add(other)
                SiblingCategory.NONE -> {}
            }
        }
        return SiblingGroup(
            fullSiblings = full,
            halfSiblings = half,
            stepSiblings = step,
            adoptiveSiblings = adopt
        )
    }

    /**
     * Returns true if [spouse]'s marriage to [parent] definitively ended BEFORE [child] was born
     * (e.g., a late/divorced 1st spouse cannot be the step-parent of a child born later to Spouse 2).
     */
    private fun wasUnionEndedBeforeChildBirth(parent: Person, spouse: Person, child: Person): Boolean {
        if (child.birthDate.isBlank()) return false
        val isCurrentActiveSpouse = parent.spouseId?.equals(spouse.id, ignoreCase = true) == true &&
            (spouse.spouseId.isNullOrBlank() || spouse.spouseId.equals(parent.id, ignoreCase = true)) &&
            parent.formerSpouseIds.none { it.equals(spouse.id, ignoreCase = true) }
        val rec = parent.marriageRecordFor(spouse.id) ?: spouse.marriageRecordFor(parent.id)
        val endDate = rec?.endDate?.takeIf { it.isNotBlank() }
            ?: spouse.deathDate.takeIf { !spouse.isLiving && it.isNotBlank() }
            ?: parent.deathDate.takeIf { !parent.isLiving && it.isNotBlank() }
            ?: ""
        if (endDate.isNotBlank()) {
            val cmp = FamilyLinkValidator.compareDatesChronologically(endDate, child.birthDate)
            if (cmp != null && cmp < 0) return true
        }
        // If spouse is explicitly marked deceased/former and child is much younger than a second marriage start date
        if (!isCurrentActiveSpouse && !spouse.isLiving && spouse.deathDate.isBlank() &&
            parent.spouseId?.equals(spouse.id, ignoreCase = true) != true
        ) {
            val activeStart = parent.marriageDate.takeIf { it.isNotBlank() }
            if (activeStart != null && parent.formerSpouseIds.any { it.equals(spouse.id, ignoreCase = true) }) {
                val cmp2 = FamilyLinkValidator.compareDatesChronologically(activeStart, child.birthDate)
                if (cmp2 != null && cmp2 <= 0) return true
            }
        }
        return false
    }

    /**
     * Resolves step-family members (step-parents, step-children, step-siblings) for a person.
     */
    fun getStepFamilyForPerson(person: Person, allMembers: List<Person>): StepFamilyGroup {
        val byId = allMembers.associateBy { it.id }
        val stepParents = mutableListOf<Person>()
        val stepChildren = mutableListOf<Person>()

        val father = person.fatherId?.let { byId[it] }
        val mother = person.motherId?.let { byId[it] }

        // Step-parents: any spouse of biological mother or father whose union existed during person's lifetime
        if (father != null && isBio(person.fatherRelationshipType)) {
            val fatherSpouses = (father.allSpouseIds().mapNotNull { byId[it] } +
                allMembers.filter { it.hasSpouseId(father.id) }).distinctBy { it.id }
            for (fatherSpouse in fatherSpouses) {
                if (fatherSpouse.id != person.motherId && !isAdopt(person.motherRelationshipType) &&
                    !wasUnionEndedBeforeChildBirth(father, fatherSpouse, person)
                ) {
                    stepParents.add(fatherSpouse)
                }
            }
        }
        if (mother != null && isBio(person.motherRelationshipType)) {
            val motherSpouses = (mother.allSpouseIds().mapNotNull { byId[it] } +
                allMembers.filter { it.hasSpouseId(mother.id) }).distinctBy { it.id }
            for (motherSpouse in motherSpouses) {
                if (motherSpouse.id != person.fatherId && !isAdopt(person.fatherRelationshipType) &&
                    !wasUnionEndedBeforeChildBirth(mother, motherSpouse, person)
                ) {
                    stepParents.add(motherSpouse)
                }
            }
        }

        // Step-children: children of any of person's spouses who are not person's children (and whose union hadn't already ended before child birth)
        val personSpouses = (person.allSpouseIds().mapNotNull { byId[it] } +
            allMembers.filter { it.hasSpouseId(person.id) }).distinctBy { it.id }
        for (spouse in personSpouses) {
            for (m in allMembers) {
                if (m.id == person.id) continue
                val isChildOfSpouse = m.fatherId == spouse.id || m.motherId == spouse.id
                val isChildOfPerson = m.fatherId == person.id || m.motherId == person.id
                if (isChildOfSpouse && !isChildOfPerson && !wasUnionEndedBeforeChildBirth(spouse, person, m)) {
                    stepChildren.add(m)
                }
            }
        }

        val stepSiblings = getSiblingsForPerson(person, allMembers).stepSiblings

        return StepFamilyGroup(
            stepParents = stepParents.distinctBy { it.id },
            stepChildren = stepChildren.distinctBy { it.id },
            stepSiblings = stepSiblings
        )
    }

    /**
     * Resolves a concise kinship title badge (e.g. "FATHER", "FULL BROTHER", "HALF-SISTER", "PATRIARCH")
     * for [target] relative to [focal].
     */
    fun resolveTitle(
        target: Person,
        focal: Person?,
        allMembers: List<Person>
    ): String {
        val (title, _) = resolveKinship(target, focal, allMembers)
        return title
    }

    /**
     * Batch-resolves kinship titles for ALL members in [allMembers] relative to [focal].
     * Computes the indexed graph ONCE in O(N) rather than allocating maps per member O(N^2).
     */
    fun resolveAllTitles(
        allMembers: List<Person>,
        focal: Person?
    ): Map<String, String> {
        if (allMembers.isEmpty()) return emptyMap()
        val byId = allMembers.associateBy { it.id }
        val childrenOf = mutableMapOf<String, MutableSet<String>>()
        val allChildrenOf = mutableMapOf<String, MutableSet<String>>()
        allMembers.forEach { m ->
            listOfNotNull(m.fatherId, m.motherId).filter { it.isNotBlank() }.forEach { pid ->
                childrenOf.getOrPut(pid) { mutableSetOf() }.add(m.id)
            }
            m.allParentIds().forEach { pid ->
                allChildrenOf.getOrPut(pid) { mutableSetOf() }.add(m.id)
            }
        }
        return allMembers.associate { p ->
            p.id to resolveKinshipIndexed(p, focal, allMembers, byId, childrenOf, allChildrenOf).first
        }
    }

    /**
     * Resolves a natural-language descriptive subtitle (e.g. "Father of Renzy", "Full Brother of Renzy")
     * for [target] relative to [focal].
     */
    fun resolveSubtitle(
        target: Person,
        focal: Person?,
        allMembers: List<Person>
    ): String {
        val (_, subtitle) = resolveKinship(target, focal, allMembers)
        return subtitle
    }

    private fun resolveKinship(
        target: Person,
        focal: Person?,
        allMembers: List<Person>
    ): Pair<String, String> {
        val byId = allMembers.associateBy { it.id }
        val childrenOf = mutableMapOf<String, MutableSet<String>>()
        val allChildrenOf = mutableMapOf<String, MutableSet<String>>()
        allMembers.forEach { m ->
            listOfNotNull(m.fatherId, m.motherId).filter { it.isNotBlank() }.forEach { pid ->
                childrenOf.getOrPut(pid) { mutableSetOf() }.add(m.id)
            }
            m.allParentIds().forEach { pid ->
                allChildrenOf.getOrPut(pid) { mutableSetOf() }.add(m.id)
            }
        }
        return resolveKinshipIndexed(target, focal, allMembers, byId, childrenOf, allChildrenOf)
    }

    private fun resolveKinshipIndexed(
        target: Person,
        focal: Person?,
        allMembers: List<Person>,
        byId: Map<String, Person>,
        childrenOf: Map<String, Set<String>>,
        allChildrenOf: Map<String, Set<String>> = childrenOf
    ): Pair<String, String> {
        val isMale = target.gender.trim().equals("Male", ignoreCase = true)
        val isFemale = target.gender.trim().equals("Female", ignoreCase = true)

        // 1. Same person or no focal person selected
        if (focal == null || target.id == focal.id) {
            if (focal != null && target.id == focal.id) {
                if (target.lineageRole.isNotBlank() && !target.lineageRole.equals("MEMBER", ignoreCase = true)) {
                    val role = target.lineageRole.trim()
                    return role.uppercase() to "Founding $role"
                }
                return "SELF" to "Current Member"
            }
            // Fallback when focal is null: determine structural position
            return resolveStructuralKinship(target, allMembers, isMale, isFemale, byId, childrenOf)
        }

        val focalName = focal.firstName.ifBlank { "You" }
        val focalSpouses = (focal.allSpouseIds().mapNotNull { byId[it] } +
            allMembers.filter { it.hasSpouseId(focal.id) }).distinctBy { it.id }
        val focalSpouse = focal.spouseId?.let { byId[it] } ?: focalSpouses.firstOrNull()

        // 2. Direct Parents (1st Degree Ascendant — checks biological first with pedigree-collapse dual roles, then legal/adoptive)
        if (focal.fatherId == target.id && isBio(focal.fatherRelationshipType)) {
            val bioMother = focal.effectiveBiologicalMotherId()?.let { byId[it] }
            val bioMotherParents = listOfNotNull(
                bioMother?.effectiveBiologicalFatherId()?.let { byId[it] },
                bioMother?.effectiveBiologicalMotherId()?.let { byId[it] }
            )
            val alsoGrandparent = bioMotherParents.any { it.id == target.id }
            val alsoGreatGrandparent = bioMotherParents.any { gp ->
                gp.effectiveBiologicalFatherId() == target.id || gp.effectiveBiologicalMotherId() == target.id
            }
            val bioMotherKids = bioMother?.let { bm ->
                (childrenOf[bm.id] ?: emptySet()).filter { cid -> cid != focal.id && byId[cid]?.hasBiologicalParent(bm.id) == true }
            }.orEmpty()
            val alsoNephew = bioMotherKids.any { sibId ->
                (childrenOf[sibId] ?: emptySet()).any { cid -> cid == target.id && byId[cid]?.hasBiologicalParent(sibId) == true }
            }
            return when {
                alsoGrandparent -> "FATHER · GRANDFATHER" to "Father & Grandfather of $focalName"
                alsoGreatGrandparent -> "FATHER · GREAT-GRANDFATHER" to "Father & Great-Grandfather of $focalName"
                alsoNephew -> "FATHER · NEPHEW" to "Father & Nephew of $focalName"
                else -> "FATHER" to "Father of $focalName"
            }
        }
        if (focal.motherId == target.id && isBio(focal.motherRelationshipType)) {
            val bioFather = focal.effectiveBiologicalFatherId()?.let { byId[it] }
            val bioFatherParents = listOfNotNull(
                bioFather?.effectiveBiologicalFatherId()?.let { byId[it] },
                bioFather?.effectiveBiologicalMotherId()?.let { byId[it] }
            )
            val alsoGrandparent = bioFatherParents.any { it.id == target.id }
            val alsoGreatGrandparent = bioFatherParents.any { gp ->
                gp.effectiveBiologicalFatherId() == target.id || gp.effectiveBiologicalMotherId() == target.id
            }
            val bioFatherKids = bioFather?.let { bf ->
                (childrenOf[bf.id] ?: emptySet()).filter { cid -> cid != focal.id && byId[cid]?.hasBiologicalParent(bf.id) == true }
            }.orEmpty()
            val alsoNiece = bioFatherKids.any { sibId ->
                (childrenOf[sibId] ?: emptySet()).any { cid -> cid == target.id && byId[cid]?.hasBiologicalParent(sibId) == true }
            }
            return when {
                alsoGrandparent -> "MOTHER · GRANDMOTHER" to "Mother & Grandmother of $focalName"
                alsoGreatGrandparent -> "MOTHER · GREAT-GRANDMOTHER" to "Mother & Great-Grandmother of $focalName"
                alsoNiece -> "MOTHER · NIECE" to "Mother & Niece of $focalName"
                else -> "MOTHER" to "Mother of $focalName"
            }
        }
        if (focal.effectiveAdoptiveFatherId()?.equals(target.id, ignoreCase = true) == true) {
            val baseTitle = if (isMale) "ADOPTIVE FATHER" else "ADOPTIVE PARENT"
            val baseLabel = if (isMale) "Adoptive Father" else "Adoptive Parent"
            val bioTie = RelativeAdoptionRuleEngine.classifyBiologicalTie(target, focal, allMembers)
            if (bioTie.isBloodRelated) {
                val shortBio = bioTie.adopterRoleLabel.removePrefix("Biological ").trim().uppercase()
                return "$baseTitle · BIO $shortBio" to "$baseLabel & ${bioTie.adopterRoleLabel} (${bioTie.formattedBloodPct} Blood) of $focalName"
            }
            if (RelativeAdoptionRuleEngine.isStepParentOf(target, focal, allMembers)) {
                return baseTitle to "$baseLabel (Step-Parent Adoption) of $focalName"
            }
            return baseTitle to "$baseLabel of $focalName"
        }
        if (focal.effectiveAdoptiveMotherId()?.equals(target.id, ignoreCase = true) == true) {
            val baseTitle = if (isFemale) "ADOPTIVE MOTHER" else "ADOPTIVE PARENT"
            val baseLabel = if (isFemale) "Adoptive Mother" else "Adoptive Parent"
            val bioTie = RelativeAdoptionRuleEngine.classifyBiologicalTie(target, focal, allMembers)
            if (bioTie.isBloodRelated) {
                val shortBio = bioTie.adopterRoleLabel.removePrefix("Biological ").trim().uppercase()
                return "$baseTitle · BIO $shortBio" to "$baseLabel & ${bioTie.adopterRoleLabel} (${bioTie.formattedBloodPct} Blood) of $focalName"
            }
            if (RelativeAdoptionRuleEngine.isStepParentOf(target, focal, allMembers)) {
                return baseTitle to "$baseLabel (Step-Parent Adoption) of $focalName"
            }
            return baseTitle to "$baseLabel of $focalName"
        }
        if (focal.fatherId == target.id) {
            return (if (isAdopt(focal.fatherRelationshipType)) "ADOPTIVE FATHER" else "FATHER") to
                (if (isAdopt(focal.fatherRelationshipType)) "Adoptive Father of $focalName" else "Father of $focalName")
        }
        if (focal.motherId == target.id) {
            return (if (isAdopt(focal.motherRelationshipType)) "ADOPTIVE MOTHER" else "MOTHER") to
                (if (isAdopt(focal.motherRelationshipType)) "Adoptive Mother of $focalName" else "Mother of $focalName")
        }

        // 3. Spouse (Current or Former/Late Spouse)
        if (focal.hasSpouseId(target.id) || target.hasSpouseId(focal.id)) {
            val isFormer = focal.formerSpouseIds.any { it.equals(target.id, ignoreCase = true) } ||
                target.formerSpouseIds.any { it.equals(focal.id, ignoreCase = true) }
            if (isFormer) {
                val prefix = if (!target.isLiving) "LATE" else "FORMER"
                val roleWord = if (isMale) "HUSBAND" else if (isFemale) "WIFE" else "SPOUSE"
                val subWord = if (!target.isLiving) {
                    if (isMale) "Late Husband" else if (isFemale) "Late Wife" else "Late Spouse"
                } else {
                    if (isMale) "Former Husband" else if (isFemale) "Former Wife" else "Former Spouse"
                }
                return "$prefix $roleWord" to "$subWord of $focalName"
            }
            val title = if (isMale) "HUSBAND" else if (isFemale) "WIFE" else "SPOUSE"
            val label = if (isMale) "Husband" else if (isFemale) "Wife" else "Spouse"
            return title to "$label of $focalName"
        }

        // 4. Direct Children (1st Degree Descendant — checks biological AND dual adoptive slots)
        val isBioChildOfFocal = (target.fatherId == focal.id && isBio(target.fatherRelationshipType)) ||
                (target.motherId == focal.id && isBio(target.motherRelationshipType))
        val isAdoptChildOfFocal = target.hasAdoptiveParent(focal.id)
        if (isBioChildOfFocal || isAdoptChildOfFocal || target.fatherId == focal.id || target.motherId == focal.id) {
            if (isAdoptChildOfFocal && !isBioChildOfFocal) {
                val title = if (isMale) "ADOPTIVE SON" else if (isFemale) "ADOPTIVE DAUGHTER" else "ADOPTIVE CHILD"
                val label = if (isMale) "Adoptive Son" else if (isFemale) "Adoptive Daughter" else "Adoptive Child"
                val bioTie = RelativeAdoptionRuleEngine.classifyBiologicalTie(focal, target, allMembers)
                if (bioTie.isBloodRelated) {
                    val shortBio = bioTie.childRoleLabel.removePrefix("Biological ").trim().uppercase()
                    return "$title · BIO $shortBio" to "$label & ${bioTie.childRoleLabel} (${bioTie.formattedBloodPct} Blood) of $focalName"
                }
                if (RelativeAdoptionRuleEngine.isStepParentOf(focal, target, allMembers)) {
                    val stepTitle = if (isMale) "STEP-ADOPTED SON" else if (isFemale) "STEP-ADOPTED DAUGHTER" else "STEP-ADOPTED CHILD"
                    val stepLabel = if (isMale) "Step-Adopted Son" else if (isFemale) "Step-Adopted Daughter" else "Step-Adopted Child"
                    return stepTitle to "$stepLabel of $focalName"
                }
                return title to "$label of $focalName"
            }
            val title = if (isMale) "SON" else if (isFemale) "DAUGHTER" else "CHILD"
            val label = if (isMale) "Son" else if (isFemale) "Daughter" else "Child"
            // Check pedigree-collapse dual descent (e.g. Juan's child with biological granddaughter Ana -> SON · GREAT-GRANDSON)
            val fKids = childrenOf[focal.id] ?: emptySet()
            val alsoGrandchild = fKids.any { cid -> cid != target.id && (childrenOf[cid] ?: emptySet()).contains(target.id) }
            val alsoGreatGrandchild = fKids.any { cid ->
                (childrenOf[cid] ?: emptySet()).any { gid -> gid != target.id && (childrenOf[gid] ?: emptySet()).contains(target.id) }
            }
            if (alsoGrandchild) {
                val gcTitle = if (isMale) "GRANDSON" else if (isFemale) "GRANDDAUGHTER" else "GRANDCHILD"
                val gcLabel = if (isMale) "Grandson" else if (isFemale) "Granddaughter" else "Grandchild"
                return "$title · $gcTitle" to "$label & $gcLabel of $focalName"
            }
            if (alsoGreatGrandchild) {
                val ggcTitle = if (isMale) "GREAT-GRANDSON" else if (isFemale) "GREAT-GRANDDAUGHTER" else "GREAT-GRANDCHILD"
                val ggcLabel = if (isMale) "Great-Grandson" else if (isFemale) "Great-Granddaughter" else "Great-Grandchild"
                return "$title · $ggcTitle" to "$label & $ggcLabel of $focalName"
            }
            return title to "$label of $focalName"
        }

        val focalFather = focal.fatherId?.let { byId[it] }
        val focalMother = focal.motherId?.let { byId[it] }

        // Precompute Step-Family Affinity Roles (DO NOT return early before biological blood checks!
        // In cross-generation cases like Juan + Pedro's wife Clara -> Laon, Pedro is BOTH Half-Brother
        // AND Stepfather of Laon; checking blood first ensures 25%/12.5% shared blood is NEVER hidden!)
        val focalAdoptMother = focal.adoptiveMotherId?.takeIf { it.isNotBlank() }?.let { byId[it] }
        val focalAdoptFather = focal.adoptiveFatherId?.takeIf { it.isNotBlank() }?.let { byId[it] }
        val isStepFather = ((focalMother != null && isBio(focal.motherRelationshipType) &&
                (focalMother.hasSpouseId(target.id) || target.hasSpouseId(focalMother.id)) &&
                target.id != focal.fatherId && !isAdopt(focal.fatherRelationshipType) &&
                !wasUnionEndedBeforeChildBirth(focalMother, target, focal)) ||
                (focalAdoptMother != null &&
                (focalAdoptMother.hasSpouseId(target.id) || target.hasSpouseId(focalAdoptMother.id)) &&
                !focal.allParentIds().contains(target.id) &&
                !wasUnionEndedBeforeChildBirth(focalAdoptMother, target, focal)))
        val isStepMother = ((focalFather != null && isBio(focal.fatherRelationshipType) &&
                (focalFather.hasSpouseId(target.id) || target.hasSpouseId(focalFather.id)) &&
                target.id != focal.motherId && !isAdopt(focal.motherRelationshipType) &&
                !wasUnionEndedBeforeChildBirth(focalFather, target, focal)) ||
                (focalAdoptFather != null &&
                (focalAdoptFather.hasSpouseId(target.id) || target.hasSpouseId(focalAdoptFather.id)) &&
                !focal.allParentIds().contains(target.id) &&
                !wasUnionEndedBeforeChildBirth(focalAdoptFather, target, focal)))
        val isStepChild = focalSpouses.any { sp ->
                target.allParentIds().contains(sp.id) &&
                    !wasUnionEndedBeforeChildBirth(sp, focal, target)
            } &&
            !target.allParentIds().contains(focal.id)
        val bioGrandparents = listOfNotNull(
            focalFather?.fatherId?.let { byId[it] },
            focalFather?.motherId?.let { byId[it] },
            focalMother?.fatherId?.let { byId[it] },
            focalMother?.motherId?.let { byId[it] }
        )
        val isStepGrandparent = bioGrandparents.any { gp ->
            gp.id != target.id && (gp.hasSpouseId(target.id) || target.hasSpouseId(gp.id))
        } && bioGrandparents.none { it.id == target.id }
        val isStepGrandchild = focalSpouses.any { sp ->
            val spChildren = childrenOf[sp.id] ?: emptySet()
            spChildren.any { spChildId ->
                (childrenOf[spChildId] ?: emptySet()).contains(target.id)
            }
        } || (childrenOf[focal.id] ?: emptySet()).any { childId ->
            val ch = byId[childId] ?: return@any false
            val chSpouses = (ch.allSpouseIds().mapNotNull { byId[it] } + allMembers.filter { it.hasSpouseId(ch.id) }).distinctBy { it.id }
            chSpouses.any { csp ->
                (target.fatherId == csp.id || target.motherId == csp.id) &&
                    target.fatherId != ch.id && target.motherId != ch.id &&
                    !wasUnionEndedBeforeChildBirth(csp, ch, target)
            }
        }

        val stepAffinityRole: Pair<String, String>? = when {
            isStepFather -> "STEPFATHER" to "Stepfather"
            isStepMother -> "STEPMOTHER" to "Stepmother"
            isStepChild -> (if (isMale) "STEPSON" else if (isFemale) "STEPDAUGHTER" else "STEPCHILD") to
                (if (isMale) "Stepson" else if (isFemale) "Stepdaughter" else "Stepchild")
            isStepGrandparent -> (if (isMale) "STEP-GRANDFATHER" else if (isFemale) "STEP-GRANDMOTHER" else "STEP-GRANDPARENT") to
                (if (isMale) "Step-Grandfather" else if (isFemale) "Step-Grandmother" else "Step-Grandparent")
            isStepGrandchild -> (if (isMale) "STEP-GRANDSON" else if (isFemale) "STEP-GRANDDAUGHTER" else "STEP-GRANDCHILD") to
                (if (isMale) "Step-Grandson" else if (isFemale) "Step-Granddaughter" else "Step-Grandchild")
            else -> null
        }

        val sibCategory = classifySibling(target, focal, byId)

        // 5. Grandparents (2nd Degree Ascendant — combines with Half/Full-Sibling for pedigree collapse e.g. Feliz -> Rizaldy Sr.!)
        val gpMatchSide: Pair<String, String>? = when {
            focalFather?.fatherId == target.id -> "GRANDFATHER" to "Paternal Grandfather"
            focalFather?.motherId == target.id -> "GRANDMOTHER" to "Paternal Grandmother"
            focalMother?.fatherId == target.id -> "GRANDFATHER" to "Maternal Grandfather"
            focalMother?.motherId == target.id -> "GRANDMOTHER" to "Maternal Grandmother"
            else -> null
        }
        if (gpMatchSide != null) {
            val (gpTitle, gpLabel) = gpMatchSide
            if (sibCategory == SiblingCategory.HALF_SIBLING || sibCategory == SiblingCategory.FULL_SIBLING) {
                val isFull = sibCategory == SiblingCategory.FULL_SIBLING
                val sTitle = if (isFull) {
                    if (isMale) "FULL BROTHER" else if (isFemale) "FULL SISTER" else "FULL SIBLING"
                } else {
                    if (isMale) "HALF-BROTHER" else if (isFemale) "HALF-SISTER" else "HALF-SIBLING"
                }
                val sLabel = if (isFull) {
                    if (isMale) "Full Brother" else if (isFemale) "Full Sister" else "Full Sibling"
                } else {
                    if (isMale) "Half-Brother" else if (isFemale) "Half-Sister" else "Half-Sibling"
                }
                return "$gpTitle · $sTitle" to "$gpLabel & $sLabel of $focalName"
            }
            return gpTitle to "$gpLabel of $focalName"
        }

        // 6. Grandchildren (2nd Degree Descendant — combines with Half-Sibling for pedigree collapse e.g. Pedro -> Miguel!)
        val focalChildIds = childrenOf[focal.id] ?: emptySet()
        val isGrandchild = focalChildIds.any { childId ->
            val childKids = childrenOf[childId] ?: emptySet()
            childKids.contains(target.id)
        }
        if (isGrandchild) {
            val gcTitle = if (isMale) "GRANDSON" else if (isFemale) "GRANDDAUGHTER" else "GRANDCHILD"
            val gcLabel = if (isMale) "Grandson" else if (isFemale) "Granddaughter" else "Grandchild"
            if (sibCategory == SiblingCategory.HALF_SIBLING) {
                val hTitle = if (isMale) "HALF-BROTHER" else if (isFemale) "HALF-SISTER" else "HALF-SIBLING"
                val hLabel = if (isMale) "Half-Brother" else if (isFemale) "Half-Sister" else "Half-Sibling"
                return "$hTitle · $gcTitle" to "$hLabel & $gcLabel of $focalName"
            }
            return gcTitle to "$gcLabel of $focalName"
        }

        // 7. Biological Siblings FIRST (Full & Half Siblings — combine cleanly with step-affinity role if both exist!)
        when (sibCategory) {
            SiblingCategory.FULL_SIBLING -> {
                val title = if (isMale) "FULL BROTHER" else if (isFemale) "FULL SISTER" else "FULL SIBLING"
                val label = if (isMale) "Full Brother" else if (isFemale) "Full Sister" else "Full Sibling"
                if (stepAffinityRole != null) {
                    return "$title · ${stepAffinityRole.first}" to "$label & ${stepAffinityRole.second} of $focalName"
                }
                return title to "$label of $focalName"
            }
            SiblingCategory.HALF_SIBLING -> {
                val title = if (isMale) "HALF-BROTHER" else if (isFemale) "HALF-SISTER" else "HALF-SIBLING"
                val label = if (isMale) "Half-Brother" else if (isFemale) "Half-Sister" else "Half-Sibling"
                if (stepAffinityRole != null) {
                    return "$title · ${stepAffinityRole.first}" to "$label & ${stepAffinityRole.second} of $focalName"
                }
                return title to "$label of $focalName"
            }
            else -> {}
        }

        // 8. Great-Grandparents (3rd Degree Ascendant)
        val grandparents = listOfNotNull(
            focalFather?.fatherId?.let { byId[it] },
            focalFather?.motherId?.let { byId[it] },
            focalMother?.fatherId?.let { byId[it] },
            focalMother?.motherId?.let { byId[it] }
        )
        val isGreatGrandparent = grandparents.any { gp ->
            gp.fatherId == target.id || gp.motherId == target.id
        }
        if (isGreatGrandparent) {
            val title = if (isMale) "GREAT-GRANDFATHER" else if (isFemale) "GREAT-GRANDMOTHER" else "GREAT-GRANDPARENT"
            val label = if (isMale) "Great-Grandfather" else if (isFemale) "Great-Grandmother" else "Great-Grandparent"
            return title to "$label of $focalName"
        }

        // 9. Great-Grandchildren (3rd Degree Descendant)
        val isGreatGrandchild = focalChildIds.any { cId ->
            val gKids = childrenOf[cId] ?: emptySet()
            gKids.any { gId ->
                (childrenOf[gId] ?: emptySet()).contains(target.id)
            }
        }
        if (isGreatGrandchild) {
            val title = if (isMale) "GREAT-GRANDSON" else if (isFemale) "GREAT-GRANDDAUGHTER" else "GREAT-GRANDCHILD"
            val label = if (isMale) "Great-Grandson" else if (isFemale) "Great-Granddaughter" else "Great-Grandchild"
            return title to "$label of $focalName"
        }

        // 10. Great-Great-Grandparents (4th Degree Ascendant)
        val greatGrandparents = grandparents.flatMap { gp ->
            listOfNotNull(gp.fatherId?.let { byId[it] }, gp.motherId?.let { byId[it] })
        }
        val isGreatGreatGrandparent = greatGrandparents.any { ggp ->
            ggp.fatherId == target.id || ggp.motherId == target.id
        }
        if (isGreatGreatGrandparent) {
            val title = if (isMale) "GR-GREAT-GRANDFATHER" else if (isFemale) "GR-GREAT-GRANDMOTHER" else "GR-GREAT-GRANDPARENT"
            val label = if (isMale) "Great-Great-Grandfather" else if (isFemale) "Great-Great-Grandmother" else "Great-Great-Grandparent"
            return title to "$label of $focalName"
        }

        // 10b. Great-Great-Grandchildren (4th Degree Descendant)
        val isGreatGreatGrandchild = focalChildIds.any { cId ->
            val gKids = childrenOf[cId] ?: emptySet()
            gKids.any { gId ->
                val ggKids = childrenOf[gId] ?: emptySet()
                ggKids.any { ggId ->
                    (childrenOf[ggId] ?: emptySet()).contains(target.id)
                }
            }
        }
        if (isGreatGreatGrandchild) {
            val title = if (isMale) "GR-GREAT-GRANDSON" else if (isFemale) "GR-GREAT-GRANDDAUGHTER" else "GR-GREAT-GRANDCHILD"
            val label = if (isMale) "Great-Great-Grandson" else if (isFemale) "Great-Great-Granddaughter" else "Great-Great-Grandchild"
            return title to "$label of $focalName"
        }

        // 11. Aunts & Uncles (3rd Degree Collateral: Biological Parent's Biological Siblings)
        fun bioChildrenOf(parentId: String): Set<String> =
            (childrenOf[parentId] ?: emptySet()).filter { cid ->
                val c = byId[cid]
                c != null && c.hasBiologicalParent(parentId)
            }.toSet()

        val bioFocalFather = focal.effectiveBiologicalFatherId()?.let { byId[it] }
        val bioFocalMother = focal.effectiveBiologicalMotherId()?.let { byId[it] }

        val paternalSiblingIds = mutableSetOf<String>()
        bioFocalFather?.let { f ->
            f.effectiveBiologicalFatherId()?.let { paternalSiblingIds.addAll(bioChildrenOf(it)) }
            f.effectiveBiologicalMotherId()?.let { paternalSiblingIds.addAll(bioChildrenOf(it)) }
            paternalSiblingIds.remove(f.id)
        }
        val maternalSiblingIds = mutableSetOf<String>()
        bioFocalMother?.let { m ->
            m.effectiveBiologicalFatherId()?.let { maternalSiblingIds.addAll(bioChildrenOf(it)) }
            m.effectiveBiologicalMotherId()?.let { maternalSiblingIds.addAll(bioChildrenOf(it)) }
            maternalSiblingIds.remove(m.id)
        }
        val parentSiblingIds = mutableSetOf<String>().apply {
            addAll(paternalSiblingIds)
            addAll(maternalSiblingIds)
        }
        val focalSiblingIds = mutableSetOf<String>()
        focal.effectiveBiologicalFatherId()?.let { focalSiblingIds.addAll(bioChildrenOf(it)) }
        focal.effectiveBiologicalMotherId()?.let { focalSiblingIds.addAll(bioChildrenOf(it)) }
        focalSiblingIds.remove(focal.id)
        val isNephewOrNiece = focalSiblingIds.any { sibId ->
            bioChildrenOf(sibId).contains(target.id)
        }
        val isBioPaternalCousin = paternalSiblingIds.any { auntUncleId ->
            bioChildrenOf(auntUncleId).contains(target.id)
        }
        val isBioMaternalCousin = maternalSiblingIds.any { auntUncleId ->
            bioChildrenOf(auntUncleId).contains(target.id)
        }
        val isBioCousin = isBioPaternalCousin || isBioMaternalCousin || parentSiblingIds.any { auntUncleId ->
            bioChildrenOf(auntUncleId).contains(target.id)
        }

        if (parentSiblingIds.contains(target.id)) {
            val isHalfUncleAunt = listOfNotNull(bioFocalFather, bioFocalMother).any { parent ->
                classifySibling(target, parent, byId) == SiblingCategory.HALF_SIBLING
            } && listOfNotNull(bioFocalFather, bioFocalMother).none { parent ->
                classifySibling(target, parent, byId) == SiblingCategory.FULL_SIBLING
            }
            val baseTitle = if (isMale) "UNCLE" else if (isFemale) "AUNT" else "AUNT/UNCLE"
            val baseLabel = if (isMale) "Uncle" else if (isFemale) "Aunt" else "Aunt/Uncle"
            if (isNephewOrNiece) {
                val nibTitle = if (isMale) "NEPHEW" else if (isFemale) "NIECE" else "NEPHEW/NIECE"
                val nibLabel = if (isMale) "Nephew" else if (isFemale) "Niece" else "Nephew/Niece"
                return "$baseTitle · $nibTitle" to "$baseLabel & $nibLabel of $focalName"
            }
            if (stepAffinityRole != null) {
                val prefT = if (isHalfUncleAunt) "HALF-$baseTitle" else baseTitle
                val prefL = if (isHalfUncleAunt) "Half-$baseLabel" else baseLabel
                return "$prefT · ${stepAffinityRole.first}" to "$prefL & ${stepAffinityRole.second} of $focalName"
            }
            return baseTitle to "$baseLabel of $focalName"
        }

        // 11b. Great-Aunts & Great-Uncles (4th Degree Collateral: Grandparent's Siblings)
        val grandparentSiblingIds = mutableSetOf<String>()
        grandparents.forEach { gp ->
            gp.effectiveBiologicalFatherId()?.let { grandparentSiblingIds.addAll(bioChildrenOf(it)) }
            gp.effectiveBiologicalMotherId()?.let { grandparentSiblingIds.addAll(bioChildrenOf(it)) }
            grandparentSiblingIds.remove(gp.id)
        }
        if (grandparentSiblingIds.contains(target.id)) {
            val title = if (isMale) "GREAT-UNCLE" else if (isFemale) "GREAT-AUNT" else "GREAT-AUNT/UNCLE"
            val label = if (isMale) "Great-Uncle" else if (isFemale) "Great-Aunt" else "Great-Aunt/Uncle"
            if (isBioCousin) {
                return "$title · 1ST COUSIN" to "$label & First Cousin of $focalName"
            }
            return title to "$label of $focalName"
        }

        // 12. Nieces & Nephews (3rd Degree Collateral: Biological Sibling's Biological Children)
        if (isNephewOrNiece) {
            val isHalfNibling = focalSiblingIds.any { sibId ->
                bioChildrenOf(sibId).contains(target.id) &&
                    byId[sibId]?.let { classifySibling(it, focal, byId) == SiblingCategory.HALF_SIBLING } == true
            } && focalSiblingIds.none { sibId ->
                bioChildrenOf(sibId).contains(target.id) &&
                    byId[sibId]?.let { classifySibling(it, focal, byId) == SiblingCategory.FULL_SIBLING } == true
            }
            val baseTitle = if (isMale) "NEPHEW" else if (isFemale) "NIECE" else "NEPHEW/NIECE"
            val baseLabel = if (isMale) "Nephew" else if (isFemale) "Niece" else "Nephew/Niece"
            if (stepAffinityRole != null) {
                val prefT = if (isHalfNibling) "HALF-$baseTitle" else baseTitle
                val prefL = if (isHalfNibling) "Half-$baseLabel" else baseLabel
                return "$prefT · ${stepAffinityRole.first}" to "$prefL & ${stepAffinityRole.second} of $focalName"
            }
            return baseTitle to "$baseLabel of $focalName"
        }

        // 12b. Grandnieces & Grandnephews (4th Degree Collateral: Sibling's Grandchildren)
        val isGrandnephewOrGrandniece = focalSiblingIds.any { sibId ->
            val niblingIds = bioChildrenOf(sibId)
            niblingIds.any { nibId ->
                bioChildrenOf(nibId).contains(target.id)
            }
        }
        if (isGrandnephewOrGrandniece) {
            val title = if (isMale) "GRANDNEPHEW" else if (isFemale) "GRANDNIECE" else "GRANDNEPHEW/NIECE"
            val label = if (isMale) "Grandnephew" else if (isFemale) "Grandniece" else "Grandnephew/Grandniece"
            if (isBioCousin) {
                return "1ST COUSIN · $title" to "First Cousin & $label of $focalName"
            }
            return title to "$label of $focalName"
        }

        // 13. First Cousins (4th Degree Collateral: Biological Aunt/Uncle's Biological Children)
        if (isBioCousin) {
            val targetFather = target.effectiveBiologicalFatherId()?.let { byId[it] }
            val targetMother = target.effectiveBiologicalMotherId()?.let { byId[it] }
            fun areAnySiblings(p1: Person?, p2: Person?): Boolean {
                if (p1 == null || p2 == null || p1.id == p2.id) return false
                val p1F = p1.effectiveBiologicalFatherId()
                val p2F = p2.effectiveBiologicalFatherId()
                val p1M = p1.effectiveBiologicalMotherId()
                val p2M = p2.effectiveBiologicalMotherId()
                val shareF = !p1F.isNullOrBlank() && p1F == p2F
                val shareM = !p1M.isNullOrBlank() && p1M == p2M
                return shareF || shareM
            }
            fun areFullSiblings(p1: Person?, p2: Person?): Boolean {
                if (p1 == null || p2 == null || p1.id == p2.id) return false
                val p1F = p1.effectiveBiologicalFatherId()
                val p2F = p2.effectiveBiologicalFatherId()
                val p1M = p1.effectiveBiologicalMotherId()
                val p2M = p2.effectiveBiologicalMotherId()
                val shareF = !p1F.isNullOrBlank() && p1F == p2F
                val shareM = !p1M.isNullOrBlank() && p1M == p2M
                return shareF && shareM
            }
            fun areConfirmedHalfSiblings(p1: Person?, p2: Person?): Boolean {
                if (p1 == null || p2 == null || p1.id == p2.id || !areAnySiblings(p1, p2) || areFullSiblings(p1, p2)) return false
                val p1F = p1.effectiveBiologicalFatherId()
                val p2F = p2.effectiveBiologicalFatherId()
                val p1M = p1.effectiveBiologicalMotherId()
                val p2M = p2.effectiveBiologicalMotherId()
                val diffMotherConfirmed = p1F != null && p1F == p2F && !p1M.isNullOrBlank() && !p2M.isNullOrBlank() && p1M != p2M
                val diffFatherConfirmed = p1M != null && p1M == p2M && !p1F.isNullOrBlank() && !p2F.isNullOrBlank() && p1F != p2F
                return diffMotherConfirmed || diffFatherConfirmed
            }
            val isFullDouble = (areFullSiblings(bioFocalFather, targetFather) && areFullSiblings(bioFocalMother, targetMother)) ||
                (areFullSiblings(bioFocalFather, targetMother) && areFullSiblings(bioFocalMother, targetFather))
            val isHalfDouble = !isFullDouble && (
                (areAnySiblings(bioFocalFather, targetFather) && areAnySiblings(bioFocalMother, targetMother)) ||
                    (areAnySiblings(bioFocalFather, targetMother) && areAnySiblings(bioFocalMother, targetFather))
                )
            val isConfirmedHalfCousin = (isBioPaternalCousin && !isBioMaternalCousin &&
                (areConfirmedHalfSiblings(bioFocalFather, targetFather) || areConfirmedHalfSiblings(bioFocalFather, targetMother))) ||
                (isBioMaternalCousin && !isBioPaternalCousin &&
                    (areConfirmedHalfSiblings(bioFocalMother, targetFather) || areConfirmedHalfSiblings(bioFocalMother, targetMother)))
            return when {
                isFullDouble -> "DOUBLE COUSIN" to "Double First Cousin of $focalName"
                isHalfDouble -> "HALF-DOUBLE COUSIN" to "Half-Double First Cousin of $focalName"
                isConfirmedHalfCousin -> "HALF-COUSIN" to "Half-First Cousin of $focalName"
                isBioMaternalCousin && !isBioPaternalCousin -> "COUSIN" to "Maternal First Cousin (Pinsang Buo sa Ina) of $focalName"
                isBioPaternalCousin && !isBioMaternalCousin -> "COUSIN" to "Paternal First Cousin (Pinsang Buo sa Ama) of $focalName"
                else -> "COUSIN" to "First Cousin of $focalName"
            }
        }

        // 13a. Pure Non-Blood Step-Family & Adoptive Sibling Roles (0% biological blood — reached only after all blood checks!)
        if (stepAffinityRole != null) {
            val descLabel = when (stepAffinityRole.first) {
                "STEPSON" -> "Step-son"
                "STEPDAUGHTER" -> "Step-daughter"
                "STEPCHILD" -> "Step-child"
                else -> stepAffinityRole.second
            }
            return stepAffinityRole.first to "$descLabel of $focalName"
        }
        when (sibCategory) {
            SiblingCategory.STEP_SIBLING -> {
                val title = if (isMale) "STEPBROTHER" else if (isFemale) "STEPSISTER" else "STEP-SIBLING"
                val label = if (isMale) "Stepbrother" else if (isFemale) "Stepsister" else "Step-sibling"
                return title to "$label of $focalName"
            }
            SiblingCategory.ADOPTIVE_SIBLING -> {
                val title = if (isMale) "ADOPTIVE BROTHER" else if (isFemale) "ADOPTIVE SISTER" else "ADOPTIVE SIBLING"
                val label = if (isMale) "Adoptive Brother" else if (isFemale) "Adoptive Sister" else "Adoptive Sibling"
                return title to "$label of $focalName"
            }
            else -> {}
        }

        // 13b. Non-biological Legal Adoptive Kinship (RA 11642 Sec. 41 & 0% Bloodline Accuracy)
        // Reached ONLY after all biological bloodline, step-family, and adoptive-sibling checks!
        val focalAllParents = focal.allParentIds().mapNotNull { byId[it] }
        val focalAllChildren = allChildrenOf[focal.id] ?: emptySet()

        // 13b-i. Adoptive Grandparent (Adopter's parent -> Legal Grandparent under RA 11642 Sec. 41)
        val isAdoptiveGrandparent = focalAllParents.any { fp ->
            fp.allParentIds().contains(target.id)
        }
        if (isAdoptiveGrandparent) {
            val title = if (isMale) "ADOPTIVE GRANDFATHER" else if (isFemale) "ADOPTIVE GRANDMOTHER" else "ADOPTIVE GRANDPARENT"
            val label = if (isMale) "Adoptive Grandfather" else if (isFemale) "Adoptive Grandmother" else "Adoptive Grandparent"
            return title to "$label (RA 11642 · 0% Blood) of $focalName"
        }

        // 13b-ii. Adoptive Grandchild (Child's adopted child or adopted child's child -> RA 11642 Sec. 41)
        val isAdoptiveGrandchild = focalAllChildren.any { cid ->
            (allChildrenOf[cid] ?: emptySet()).contains(target.id)
        }
        if (isAdoptiveGrandchild) {
            val title = if (isMale) "ADOPTIVE GRANDSON" else if (isFemale) "ADOPTIVE GRANDDAUGHTER" else "ADOPTIVE GRANDCHILD"
            val label = if (isMale) "Adoptive Grandson" else if (isFemale) "Adoptive Granddaughter" else "Adoptive Grandchild"
            return title to "$label (RA 11642 · 0% Blood) of $focalName"
        }

        // 13b-iii. Adoptive Uncle / Aunt (Adopter's sibling -> Legal Aunt/Uncle under RA 11642 Sec. 41)
        val focalAllParentSiblings = mutableSetOf<String>()
        focalAllParents.forEach { fp ->
            fp.allParentIds().forEach { gpId ->
                allChildrenOf[gpId]?.let { focalAllParentSiblings.addAll(it) }
            }
            focalAllParentSiblings.remove(fp.id)
        }
        if (focalAllParentSiblings.contains(target.id)) {
            val title = if (isMale) "ADOPTIVE UNCLE" else if (isFemale) "ADOPTIVE AUNT" else "ADOPTIVE AUNT/UNCLE"
            val label = if (isMale) "Adoptive Uncle" else if (isFemale) "Adoptive Aunt" else "Adoptive Aunt/Uncle"
            return title to "$label (RA 11642 · 0% Blood) of $focalName"
        }

        // 13b-iv. Adoptive Nephew / Niece (Sibling's legally adopted child -> RA 11642 Sec. 41)
        val focalAllSiblings = mutableSetOf<String>()
        focal.allParentIds().forEach { pid ->
            allChildrenOf[pid]?.let { focalAllSiblings.addAll(it) }
        }
        focalAllSiblings.remove(focal.id)
        val isAdoptiveNibling = focalAllSiblings.any { sibId ->
            (allChildrenOf[sibId] ?: emptySet()).contains(target.id)
        }
        if (isAdoptiveNibling) {
            val title = if (isMale) "ADOPTIVE NEPHEW" else if (isFemale) "ADOPTIVE NIECE" else "ADOPTIVE NEPHEW/NIECE"
            val label = if (isMale) "Adoptive Nephew" else if (isFemale) "Adoptive Niece" else "Adoptive Nephew/Niece"
            return title to "$label (RA 11642 · 0% Blood) of $focalName"
        }

        // 13b-v. Adoptive First Cousin (Aunt/Uncle's legally adopted child, e.g. Darius <-> Francis)
        val isAdoptiveCousin = focalAllParentSiblings.any { auntUncleId ->
            (allChildrenOf[auntUncleId] ?: emptySet()).contains(target.id)
        }
        if (isAdoptiveCousin) {
            return "ADOPTIVE COUSIN" to "Adoptive Cousin (0% Blood) of $focalName"
        }

        // 14. In-Laws (Spouse Parents / Siblings / Child's Spouse across all marriages)
        for (sp in focalSpouses) {
            if (sp.fatherId == target.id) {
                return "FATHER-IN-LAW" to "Father-in-law of $focalName"
            }
            if (sp.motherId == target.id) {
                return "MOTHER-IN-LAW" to "Mother-in-law of $focalName"
            }
            val spouseSiblingIds = mutableSetOf<String>()
            sp.fatherId?.let { childrenOf[it]?.let { s -> spouseSiblingIds.addAll(s) } }
            sp.motherId?.let { childrenOf[it]?.let { s -> spouseSiblingIds.addAll(s) } }
            spouseSiblingIds.remove(sp.id)
            if (spouseSiblingIds.contains(target.id)) {
                val title = if (isMale) "BROTHER-IN-LAW" else if (isFemale) "SISTER-IN-LAW" else "SIBLING-IN-LAW"
                return title to "In-law of $focalName"
            }
        }

        // Sibling's spouse
        val isSiblingSpouse = focalSiblingIds.any { sibId ->
            val sib = byId[sibId]
            sib?.hasSpouseId(target.id) == true || target.hasSpouseId(sibId)
        }
        if (isSiblingSpouse) {
            val title = if (isMale) "BROTHER-IN-LAW" else if (isFemale) "SISTER-IN-LAW" else "SIBLING-IN-LAW"
            return title to "In-law of $focalName"
        }

        // Child's spouse
        val isChildSpouse = focalChildIds.any { cId ->
            val c = byId[cId]
            c?.hasSpouseId(target.id) == true || target.hasSpouseId(cId)
        }
        if (isChildSpouse) {
            val title = if (isMale) "SON-IN-LAW" else if (isFemale) "DAUGHTER-IN-LAW" else "CHILD-IN-LAW"
            return title to "In-law of $focalName"
        }

        // Direct unmarried biological co-parent (shares a biological child with focal, not married)
        val isDirectCoParent = allMembers.any { ch ->
            val bf = ch.effectiveBiologicalFatherId()
            val bm = ch.effectiveBiologicalMotherId()
            (bf == target.id && bm == focal.id) || (bf == focal.id && bm == target.id)
        }
        if (isDirectCoParent) {
            return "CO-PARENT" to "Unmarried Co-Parent of $focalName"
        }

        // 14b. Extended Bloodline & Universal Marriage-Bridge Affinity (via BloodlineTracer)
        val traceResult = BloodlineTracer().trace(target.id, focal.id, byId)
        if (traceResult.isRelated) {
            val relType = traceResult.relationshipType
            when {
                relType.contains(" / ") -> {
                    // Format is "TargetRole / FocalRole" because target is passed as personA
                    val targetRole = relType.substringBefore(" / ").trim().uppercase()
                    val targetLabel = relType.substringBefore(" / ").trim()
                    return targetRole to "$targetLabel of $focalName"
                }
                relType.equals("First Cousins-in-Law", ignoreCase = true) ||
                relType.equals("First Cousin-in-Law", ignoreCase = true) -> {
                    return "COUSIN-IN-LAW" to "First Cousin-in-Law of $focalName"
                }
                relType.contains("Cousins-in-Law", ignoreCase = true) ||
                relType.contains("Cousin-in-Law", ignoreCase = true) -> {
                    return "COUSIN-IN-LAW" to "$relType of $focalName"
                }
                relType.contains("Balae", ignoreCase = true) -> {
                    return "BALAE (IN-LAW)" to "Co-Parent-in-Law (Balae) of $focalName"
                }
                relType.contains("Bilas", ignoreCase = true) -> {
                    return "BILAS (IN-LAW)" to "Co-Sibling-in-Law (Bilas) of $focalName"
                }
                relType.contains("First Cousin", ignoreCase = true) && relType.contains("Once Removed", ignoreCase = true) -> {
                    return "COUSIN (1X REM)" to "First Cousin Once Removed of $focalName"
                }
                relType.contains("Second Cousin", ignoreCase = true) -> {
                    return "2ND COUSIN" to "Second Cousin of $focalName"
                }
                relType.contains("Third Cousin", ignoreCase = true) -> {
                    return "3RD COUSIN" to "Third Cousin of $focalName"
                }
                relType.contains("Cousin", ignoreCase = true) -> {
                    return "EXTENDED COUSIN" to "$relType of $focalName"
                }
                relType.contains("by Marriage", ignoreCase = true) || relType.contains("In-Law", ignoreCase = true) -> {
                    return "IN-LAW KIN" to "$relType of $focalName"
                }
            }
        }

        // 14c. Extended Adoptive Kin (deeper parent/child chain involving legal adoption, e.g. Gen 4 Nino <-> Francis)
        // Runs AFTER BloodlineTracer (so biological 2nd/3rd cousins & 1x removed keep their exact blood titles),
        // uses ONLY parent/child + adoptive-parent/child edges (zero spouse hops), AND requires crossing at least
        // ONE genuine adoptive edge so non-adoptive relatives (e.g. unmarried co-parent's kin) are NEVER mislabeled!
        val visitedAdoptBfs = mutableSetOf(focal.id to false)
        val adoptQueue = ArrayDeque<Triple<String, Int, Boolean>>()
        adoptQueue.add(Triple(focal.id, 0, false))
        var reachedViaAdoptiveLine = false
        while (adoptQueue.isNotEmpty()) {
            val (currId, depth, usedAdoptive) = adoptQueue.removeFirst()
            if (depth >= 6) continue
            val curr = byId[currId] ?: continue
            val neighbors = mutableListOf<Pair<String, Boolean>>()
            curr.allParentIds().forEach { pid ->
                neighbors.add(pid to curr.hasAdoptiveParent(pid))
            }
            allChildrenOf[currId]?.forEach { cid ->
                val childObj = byId[cid]
                neighbors.add(cid to (childObj?.hasAdoptiveParent(currId) == true))
            }
            for ((nextId, edgeIsAdoptive) in neighbors) {
                val nextUsedAdoptive = usedAdoptive || edgeIsAdoptive
                if (nextId == target.id && nextUsedAdoptive) {
                    reachedViaAdoptiveLine = true
                    break
                }
                val stateKey = nextId to nextUsedAdoptive
                if (visitedAdoptBfs.add(stateKey)) {
                    adoptQueue.add(Triple(nextId, depth + 1, nextUsedAdoptive))
                }
            }
            if (reachedViaAdoptiveLine) break
        }
        if (reachedViaAdoptiveLine) {
            return "ADOPTIVE KIN" to "Extended Adoptive Relative (0% Blood) of $focalName"
        }

        // 15. Safe Fallback when a specific focal person IS selected:
        // Never label an unrelated branch member as "FATHER", "MOTHER", "SON", "DAUGHTER", "HUSBAND", or "WIFE"
        // when "Kinship relative to: [focal]" is active, as that falsely implies they are focal's parent/child/spouse!
        val hasNoParents = (target.fatherId.isNullOrBlank() || !byId.containsKey(target.fatherId)) &&
                (target.motherId.isNullOrBlank() || !byId.containsKey(target.motherId))
        val hasChildren = childrenOf[target.id]?.isNotEmpty() == true ||
                allMembers.any { it.fatherId == target.id || it.motherId == target.id }

        if (hasNoParents && hasChildren) {
            val title = if (isMale) "CLAN PATRIARCH" else if (isFemale) "CLAN MATRIARCH" else "CLAN FOUNDER"
            val sub = if (isMale) "Branch Patriarch" else if (isFemale) "Branch Matriarch" else "Branch Founder"
            return title to sub
        }

        return "IN-LAW BRANCH" to "Extended / Married-In Branch Relative of $focalName"
    }

    private fun resolveStructuralKinship(
        target: Person,
        allMembers: List<Person>,
        isMale: Boolean,
        isFemale: Boolean,
        byId: Map<String, Person> = allMembers.associateBy { it.id },
        childrenOf: Map<String, Set<String>> = emptyMap()
    ): Pair<String, String> {
        if (target.lineageRole.isNotBlank() && !target.lineageRole.equals("MEMBER", ignoreCase = true)) {
            val role = target.lineageRole.trim()
            val title = role.uppercase()
            val sub = "Founding $role"
            return title to sub
        }

        val hasNoParents = (target.fatherId.isNullOrBlank() || !byId.containsKey(target.fatherId)) &&
                (target.motherId.isNullOrBlank() || !byId.containsKey(target.motherId))

        val hasChildren = childrenOf[target.id]?.isNotEmpty() == true ||
                allMembers.any { it.fatherId == target.id || it.motherId == target.id }

        if (hasNoParents && hasChildren) {
            val title = if (isMale) "PATRIARCH" else if (isFemale) "MATRIARCH" else "ANCESTOR"
            val sub = if (isMale) "Founding Patriarch" else if (isFemale) "Founding Matriarch" else "Family Founder"
            return title to sub
        }

        if (hasChildren) {
            val title = if (isMale) "FATHER" else if (isFemale) "MOTHER" else "PARENT"
            val sub = if (isMale) "Father / Parent" else if (isFemale) "Mother / Parent" else "Parent"
            return title to sub
        }

        val hasParents = (!target.fatherId.isNullOrBlank() && byId.containsKey(target.fatherId)) ||
                (!target.motherId.isNullOrBlank() && byId.containsKey(target.motherId))
        if (hasParents) {
            val title = if (isMale) "SON" else if (isFemale) "DAUGHTER" else "CHILD"
            val sub = if (isMale) "Son" else if (isFemale) "Daughter" else "Child"
            return title to sub
        }

        if (!target.spouseId.isNullOrBlank() && byId.containsKey(target.spouseId)) {
            val title = if (isMale) "HUSBAND" else if (isFemale) "WIFE" else "SPOUSE"
            val sub = if (isMale) "Husband" else if (isFemale) "Wife" else "Spouse"
            return title to sub
        }

        return "MEMBER" to "Family Member"
    }
}
