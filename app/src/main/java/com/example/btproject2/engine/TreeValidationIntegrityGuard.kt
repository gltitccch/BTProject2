package com.example.btproject2.engine

import com.example.btproject2.models.Person

/**
 * Silent behind-the-scenes Tree Plotting Safety Filter.
 *
 * Guarantees that even if a pre-existing or imported record in Cloud Firestore violates KinTrace's
 * strict biological 12-year minimum parent-child age gap (or impossible younger-than-child / cycle
 * paradox), that invalid parent-child edge is NEVER plotted as an accepted biological or adoptive
 * link on the Interactive Tree, Ancestor Pedigree, or Fan Chart.
 *
 * Operates strictly in memory during plotting (zero Firestore mutation, zero banner clutter).
 */
object TreeValidationIntegrityGuard {

    const val MIN_BIOLOGICAL_PARENT_AGE_GAP_YEARS = 12

    /**
     * Returns a plotting-safe copy of [persons] with any parent-child edge that violates the
     * 12-year minimum biological age gap (or impossible same-year/younger-parent or cycle paradox)
     * silently withheld from parent pointers.
     *
     * Valid biological edges (gap >= 12 or unknown birth year), valid RA 11642 adoptive edges
     * (including legal step-parent adoptions where parent is older than child), and all person
     * nodes remain intact.
     */
    fun sanitizeForTreePlotting(persons: List<Person>): List<Person> {
        if (persons.isEmpty()) return persons

        val byId = persons.associateBy { it.id.trim().lowercase() }
        val sanitizedList = ArrayList<Person>(persons.size)

        for (child in persons) {
            val childYear = FamilyLinkValidator.extractYear(child.birthDate)
            var fixed = child

            // 1. Biological Father slot check
            val fId = fixed.fatherId?.trim()?.takeIf { it.isNotEmpty() }
            if (fId != null) {
                val father = byId[fId.lowercase()]?.takeIf { sameTreeOrUnscoped(it, fixed) }
                if (father != null) {
                    val isBio = BloodlineStateEngine.isBiologicalEdge(fixed.fatherRelationshipType)
                    val fatherYear = FamilyLinkValidator.extractYear(father.birthDate)
                    val invalidBioGap = isBio && childYear != null && fatherYear != null &&
                        (childYear - fatherYear) < MIN_BIOLOGICAL_PARENT_AGE_GAP_YEARS
                    val invalidNonBioOrder = !isBio && childYear != null && fatherYear != null &&
                        (childYear - fatherYear) <= 0
                    val isSelf = FamilyLinkValidator.isSameId(father.id, fixed.id)
                    if (isSelf || invalidBioGap || invalidNonBioOrder) {
                        fixed = fixed.copy(fatherId = null, fatherRelationshipType = "")
                    }
                }
            }

            // 2. Biological Mother slot check
            val mId = fixed.motherId?.trim()?.takeIf { it.isNotEmpty() }
            if (mId != null) {
                val mother = byId[mId.lowercase()]?.takeIf { sameTreeOrUnscoped(it, fixed) }
                if (mother != null) {
                    val isBio = BloodlineStateEngine.isBiologicalEdge(fixed.motherRelationshipType)
                    val motherYear = FamilyLinkValidator.extractYear(mother.birthDate)
                    val invalidBioGap = isBio && childYear != null && motherYear != null &&
                        (childYear - motherYear) < MIN_BIOLOGICAL_PARENT_AGE_GAP_YEARS
                    val invalidNonBioOrder = !isBio && childYear != null && motherYear != null &&
                        (childYear - motherYear) <= 0
                    val isSelf = FamilyLinkValidator.isSameId(mother.id, fixed.id)
                    if (isSelf || invalidBioGap || invalidNonBioOrder) {
                        fixed = fixed.copy(motherId = null, motherRelationshipType = "")
                    }
                }
            }

            // 3. Dedicated Legal Adoptive slots check (reject self-link or adopter born same year/after child)
            val afId = fixed.adoptiveFatherId?.trim()?.takeIf { it.isNotEmpty() }
            if (afId != null) {
                val adopter = byId[afId.lowercase()]?.takeIf { sameTreeOrUnscoped(it, fixed) }
                if (adopter != null) {
                    val adopterYear = FamilyLinkValidator.extractYear(adopter.birthDate)
                    val impossibleOrder = childYear != null && adopterYear != null && (childYear - adopterYear) <= 0
                    if (FamilyLinkValidator.isSameId(adopter.id, fixed.id) || impossibleOrder) {
                        fixed = fixed.copy(adoptiveFatherId = null)
                    }
                }
            }

            val amId = fixed.adoptiveMotherId?.trim()?.takeIf { it.isNotEmpty() }
            if (amId != null) {
                val adopter = byId[amId.lowercase()]?.takeIf { sameTreeOrUnscoped(it, fixed) }
                if (adopter != null) {
                    val adopterYear = FamilyLinkValidator.extractYear(adopter.birthDate)
                    val impossibleOrder = childYear != null && adopterYear != null && (childYear - adopterYear) <= 0
                    if (FamilyLinkValidator.isSameId(adopter.id, fixed.id) || impossibleOrder) {
                        fixed = fixed.copy(adoptiveMotherId = null)
                    }
                }
            }

            sanitizedList.add(fixed)
        }

        // 4. Multi-generation biological safety pass (guard against circular ancestry surviving older data)
        val safeMap = sanitizedList.associateBy { it.id.trim().lowercase() }.toMutableMap()
        val finalResult = ArrayList<Person>(sanitizedList.size)
        for (p in sanitizedList) {
            var clean = p
            if (!clean.fatherId.isNullOrBlank() &&
                FamilyLinkValidator.isAncestorOf(clean.id, clean.fatherId!!, safeMap)
            ) {
                clean = clean.copy(fatherId = null, fatherRelationshipType = "")
                safeMap[clean.id.trim().lowercase()] = clean
            }
            if (!clean.motherId.isNullOrBlank() &&
                FamilyLinkValidator.isAncestorOf(clean.id, clean.motherId!!, safeMap)
            ) {
                clean = clean.copy(motherId = null, motherRelationshipType = "")
                safeMap[clean.id.trim().lowercase()] = clean
            }
            finalResult.add(clean)
        }

        return finalResult
    }

    /**
     * Counts how many invalid parent-child links were silently withheld by [sanitizeForTreePlotting].
     */
    fun countWithheldInvalidParentLinks(persons: List<Person>): Int {
        if (persons.isEmpty()) return 0
        val sanitized = sanitizeForTreePlotting(persons).associateBy { it.id.trim().lowercase() }
        var withheld = 0
        for (orig in persons) {
            val clean = sanitized[orig.id.trim().lowercase()] ?: continue
            if (!orig.fatherId.isNullOrBlank() && clean.fatherId.isNullOrBlank()) withheld++
            if (!orig.motherId.isNullOrBlank() && clean.motherId.isNullOrBlank()) withheld++
            if (!orig.adoptiveFatherId.isNullOrBlank() && clean.adoptiveFatherId.isNullOrBlank()) withheld++
            if (!orig.adoptiveMotherId.isNullOrBlank() && clean.adoptiveMotherId.isNullOrBlank()) withheld++
        }
        return withheld
    }

    private fun sameTreeOrUnscoped(a: Person, b: Person): Boolean {
        val ta = a.treeId.trim()
        val tb = b.treeId.trim()
        return ta.isEmpty() || tb.isEmpty() || ta == tb
    }
}
