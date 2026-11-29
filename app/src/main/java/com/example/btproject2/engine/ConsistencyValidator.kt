package com.example.btproject2.engine

import com.example.btproject2.models.Person
import java.util.Calendar

/**
 * ConsistencyValidator — Central rule engine for all genealogical data validation.
 *
 * Validates relationships before saving to prevent impossible family structures.
 * Returns ValidationResult with HARD errors (block save) and SOFT warnings (allow save but notify).
 */
class ConsistencyValidator {

    // ══════════════════════════════════════════════════════════════
    // RESULT TYPES
    // ══════════════════════════════════════════════════════════════

    enum class Severity { ERROR, WARNING }

    data class ValidationIssue(
        val severity: Severity,
        val message: String,
        val field: String = ""
    )

    data class ValidationResult(
        val issues: List<ValidationIssue>
    ) {
        val isValid: Boolean get() = issues.none { it.severity == Severity.ERROR }
        val hasWarnings: Boolean get() = issues.any { it.severity == Severity.WARNING }
        val errors: List<ValidationIssue> get() = issues.filter { it.severity == Severity.ERROR }
        val warnings: List<ValidationIssue> get() = issues.filter { it.severity == Severity.WARNING }
    }

    // ══════════════════════════════════════════════════════════════
    // MAIN VALIDATION — RUN BEFORE ADDING/EDITING A MEMBER
    // ══════════════════════════════════════════════════════════════

    fun validatePerson(
        person: Person,
        allPersons: List<Person>,
        isEditing: Boolean = false
    ): ValidationResult {
        val issues = mutableListOf<ValidationIssue>()
        val personMap = allPersons.associateBy { it.id }

        // 1. Self-relationship checks
        validateSelfRelationship(person, issues)

        // 2. Same father and mother check
        validateSameParents(person, issues)

        // 3. Parent-child age validation
        validateParentChildAge(person, personMap, issues)

        // 4. Circular ancestry detection
        validateCircularAncestry(person, personMap, issues)

        // 5. Spouse validation
        validateSpouse(person, personMap, allPersons, issues)

        // 6. Marriage date validation
        validateMarriageDate(person, issues)

        // 7. Profile completeness warnings
        validateCompleteness(person, issues)

        // 8. Civil status consistency
        validateCivilStatusConsistency(person, issues)

        // 9. Consanguinity, biological age gap, and co-parent incest validation
        val linkResult = FamilyLinkValidator.validatePersonComprehensive(person, allPersons)
        for (error in linkResult.errors) {
            issues.add(ValidationIssue(Severity.ERROR, error.message, error.field))
        }
        for (warning in linkResult.warnings) {
            issues.add(ValidationIssue(Severity.WARNING, warning.message, warning.field))
        }

        return ValidationResult(issues)
    }

    // ══════════════════════════════════════════════════════════════
    // RULE 1: SELF-RELATIONSHIP
    // ══════════════════════════════════════════════════════════════

    private fun validateSelfRelationship(person: Person, issues: MutableList<ValidationIssue>) {
        if (person.id.isNotBlank()) {
            val cleanId = person.id.trim()
            if (person.fatherId?.trim()?.equals(cleanId, ignoreCase = true) == true) {
                issues.add(ValidationIssue(Severity.ERROR, "A person cannot be their own father.", "fatherId"))
            }
            if (person.motherId?.trim()?.equals(cleanId, ignoreCase = true) == true) {
                issues.add(ValidationIssue(Severity.ERROR, "A person cannot be their own mother.", "motherId"))
            }
            if (person.adoptiveFatherId?.trim()?.equals(cleanId, ignoreCase = true) == true) {
                issues.add(ValidationIssue(Severity.ERROR, "A person cannot be their own adoptive father.", "adoptiveFatherId"))
            }
            if (person.adoptiveMotherId?.trim()?.equals(cleanId, ignoreCase = true) == true) {
                issues.add(ValidationIssue(Severity.ERROR, "A person cannot be their own adoptive mother.", "adoptiveMotherId"))
            }
            if (person.spouseId?.trim()?.equals(cleanId, ignoreCase = true) == true ||
                person.formerSpouseIds.any { it.trim().equals(cleanId, ignoreCase = true) }
            ) {
                issues.add(ValidationIssue(Severity.ERROR, "A person cannot be their own spouse.", "spouseId"))
            }
        }
    }

    // ══════════════════════════════════════════════════════════════
    // RULE 2: SAME FATHER AND MOTHER
    // ══════════════════════════════════════════════════════════════

    private fun validateSameParents(person: Person, issues: MutableList<ValidationIssue>) {
        val f = person.fatherId?.trim()?.takeIf { it.isNotBlank() }
        val m = person.motherId?.trim()?.takeIf { it.isNotBlank() }
        val af = person.adoptiveFatherId?.trim()?.takeIf { it.isNotBlank() }
        val am = person.adoptiveMotherId?.trim()?.takeIf { it.isNotBlank() }
        if (f != null && m != null && f.equals(m, ignoreCase = true)) {
            issues.add(ValidationIssue(Severity.ERROR, "Father and mother cannot be the same person.", "parents"))
        }
        if (af != null && am != null && af.equals(am, ignoreCase = true)) {
            issues.add(ValidationIssue(Severity.ERROR, "Adoptive father and adoptive mother cannot be the same person.", "adoptiveParents"))
        }
        if ((af != null && ((f != null && af.equals(f, true)) || (m != null && af.equals(m, true)))) ||
            (am != null && ((f != null && am.equals(f, true)) || (m != null && am.equals(m, true))))
        ) {
            issues.add(ValidationIssue(Severity.ERROR, "A person cannot occupy both a birth parent slot and an adoptive parent slot.", "adoptiveParents"))
        }
    }

    // ══════════════════════════════════════════════════════════════
    // RULE 3: PARENT-CHILD AGE VALIDATION
    // ══════════════════════════════════════════════════════════════

    private fun validateParentChildAge(
        person: Person,
        personMap: Map<String, Person>,
        issues: MutableList<ValidationIssue>
    ) {
        if (person.birthDate.isEmpty()) return

        // Check father
        person.fatherId?.trim()?.takeIf { it.isNotEmpty() }?.let { fatherId ->
            val father = personMap[fatherId] ?: personMap.values.firstOrNull { it.id.trim().equals(fatherId, ignoreCase = true) }
            if (father != null && father.birthDate.isNotEmpty()) {
                val ageAtBirth = yearsBetween(father.birthDate, person.birthDate)
                val isBioFather = BloodlineStateEngine.isBiologicalEdge(person.fatherRelationshipType)

                if (ageAtBirth < 0) {
                    issues.add(ValidationIssue(Severity.ERROR,
                        "Child cannot be born before father (${father.firstName} ${father.lastName}).",
                        "fatherId"))
                } else if (isBioFather && ageAtBirth < 12) {
                    issues.add(ValidationIssue(Severity.ERROR,
                        "Father ${father.firstName} would be only $ageAtBirth at childbirth — biologically impossible.",
                        "fatherId"))
                } else if (isBioFather && ageAtBirth < 16) {
                    issues.add(ValidationIssue(Severity.WARNING,
                        "Father ${father.firstName} would be only $ageAtBirth at childbirth — unusually young.",
                        "fatherId"))
                } else if (isBioFather && ageAtBirth > 80) {
                    issues.add(ValidationIssue(Severity.WARNING,
                        "Father ${father.firstName} would be $ageAtBirth at childbirth — unusually old.",
                        "fatherId"))
                }
            }
        }

        // Check mother
        person.motherId?.trim()?.takeIf { it.isNotEmpty() }?.let { motherId ->
            val mother = personMap[motherId] ?: personMap.values.firstOrNull { it.id.trim().equals(motherId, ignoreCase = true) }
            if (mother != null && mother.birthDate.isNotEmpty()) {
                val ageAtBirth = yearsBetween(mother.birthDate, person.birthDate)
                val isBioMother = BloodlineStateEngine.isBiologicalEdge(person.motherRelationshipType)

                if (ageAtBirth < 0) {
                    issues.add(ValidationIssue(Severity.ERROR,
                        "Child cannot be born before mother (${mother.firstName} ${mother.lastName}).",
                        "motherId"))
                } else if (isBioMother && ageAtBirth < 12) {
                    issues.add(ValidationIssue(Severity.ERROR,
                        "Mother ${mother.firstName} would be only $ageAtBirth at childbirth — biologically impossible.",
                        "motherId"))
                } else if (isBioMother && ageAtBirth < 16) {
                    issues.add(ValidationIssue(Severity.WARNING,
                        "Mother ${mother.firstName} would be only $ageAtBirth at childbirth — unusually young.",
                        "motherId"))
                } else if (isBioMother && ageAtBirth > 55) {
                    issues.add(ValidationIssue(Severity.WARNING,
                        "Mother ${mother.firstName} would be $ageAtBirth at childbirth — unusually old.",
                        "motherId"))
                }
            }
        }
    }

    // ══════════════════════════════════════════════════════════════
    // RULE 4: CIRCULAR ANCESTRY DETECTION
    // ══════════════════════════════════════════════════════════════

    private fun validateCircularAncestry(
        person: Person,
        personMap: Map<String, Person>,
        issues: MutableList<ValidationIssue>
    ) {
        // Check if assigning this person's parents would create a cycle
        val cleanPersonId = person.id.trim()
        person.fatherId?.trim()?.takeIf { it.isNotEmpty() }?.let { fatherId ->
            if (isAncestorOf(cleanPersonId, fatherId, personMap)) {
                issues.add(ValidationIssue(Severity.ERROR,
                    "Circular ancestry detected: this person is already an ancestor of the assigned father.",
                    "fatherId"))
            }
        }

        person.motherId?.trim()?.takeIf { it.isNotEmpty() }?.let { motherId ->
            if (isAncestorOf(cleanPersonId, motherId, personMap)) {
                issues.add(ValidationIssue(Severity.ERROR,
                    "Circular ancestry detected: this person is already an ancestor of the assigned mother.",
                    "motherId"))
            }
        }
        person.adoptiveFatherId?.trim()?.takeIf { it.isNotEmpty() }?.let { afId ->
            if (isAncestorOfCombined(cleanPersonId, afId, personMap)) {
                issues.add(ValidationIssue(Severity.ERROR,
                    "Circular ancestry detected: this person is already an ancestor of the assigned adoptive father.",
                    "adoptiveFatherId"))
            }
        }

        person.adoptiveMotherId?.trim()?.takeIf { it.isNotEmpty() }?.let { amId ->
            if (isAncestorOfCombined(cleanPersonId, amId, personMap)) {
                issues.add(ValidationIssue(Severity.ERROR,
                    "Circular ancestry detected: this person is already an ancestor of the assigned adoptive mother.",
                    "adoptiveMotherId"))
            }
        }
    }

    /**
     * Returns true if [possibleAncestorId] is a biological ancestor of [personId].
     */
    private fun isAncestorOf(possibleAncestorId: String, personId: String, personMap: Map<String, Person>): Boolean {
        val cleanAnc = possibleAncestorId.trim()
        val cleanPer = personId.trim()
        if (cleanAnc.isEmpty() || cleanPer.isEmpty()) return false

        val visited = mutableSetOf<String>()
        val queue = ArrayDeque<String>()
        queue.add(cleanPer)

        while (queue.isNotEmpty()) {
            val currentId = queue.removeFirst()
            if (currentId.equals(cleanAnc, ignoreCase = true)) return true
            if (visited.contains(currentId)) continue
            visited.add(currentId)

            val current = personMap[currentId] ?: personMap.values.firstOrNull { it.id.trim().equals(currentId, ignoreCase = true) } ?: continue
            current.effectiveBiologicalFatherId()?.takeIf { !visited.contains(it) }?.let { queue.add(it) }
            current.effectiveBiologicalMotherId()?.takeIf { !visited.contains(it) }?.let { queue.add(it) }
        }

        return false
    }

    private fun isAncestorOfCombined(possibleAncestorId: String, personId: String, personMap: Map<String, Person>): Boolean {
        val cleanAnc = possibleAncestorId.trim()
        val cleanPer = personId.trim()
        if (cleanAnc.isEmpty() || cleanPer.isEmpty()) return false
        val visited = mutableSetOf<String>()
        val queue = ArrayDeque<String>()
        queue.add(cleanPer)
        while (queue.isNotEmpty()) {
            val currentId = queue.removeFirst()
            if (currentId.equals(cleanAnc, ignoreCase = true)) return true
            if (!visited.add(currentId)) continue
            val current = personMap[currentId] ?: personMap.values.firstOrNull { it.id.trim().equals(currentId, ignoreCase = true) } ?: continue
            current.allParentIds().filter { !visited.contains(it) }.forEach { queue.add(it) }
        }
        return false
    }

    // ══════════════════════════════════════════════════════════════
    // RULE 5: SPOUSE VALIDATION
    // ══════════════════════════════════════════════════════════════

    private fun validateSpouse(
        person: Person,
        personMap: Map<String, Person>,
        allPersons: List<Person>,
        issues: MutableList<ValidationIssue>
    ) {
        for (spouseId in person.allSpouseIds()) {
            val cleanSpouseId = spouseId.trim()
            val spouse = personMap[cleanSpouseId] ?: personMap.values.firstOrNull { it.id.trim().equals(cleanSpouseId, ignoreCase = true) } ?: continue

            // Spouse cannot be parent
            if (cleanSpouseId.equals(person.fatherId?.trim(), ignoreCase = true) ||
                cleanSpouseId.equals(person.motherId?.trim(), ignoreCase = true)
            ) {
                issues.add(ValidationIssue(Severity.ERROR,
                    "Cannot marry a parent (${spouse.firstName} ${spouse.lastName}).",
                    "spouseId"))
            }

            // Spouse cannot be child
            val isChild = allPersons.any { it.fatherId == person.id && it.id == spouseId } ||
                    allPersons.any { it.motherId == person.id && it.id == spouseId }
            if (isChild) {
                issues.add(ValidationIssue(Severity.ERROR,
                    "Cannot marry a child (${spouse.firstName} ${spouse.lastName}).",
                    "spouseId"))
            }

            // Spouse cannot be ancestor
            if (person.id.isNotEmpty() && isAncestorOf(spouseId, person.id, personMap)) {
                issues.add(ValidationIssue(Severity.ERROR,
                    "Cannot marry an ancestor (${spouse.firstName} ${spouse.lastName}).",
                    "spouseId"))
            }

            // Spouse cannot be descendant
            if (person.id.isNotEmpty() && isAncestorOf(person.id, spouseId, personMap)) {
                issues.add(ValidationIssue(Severity.ERROR,
                    "Cannot marry a descendant (${spouse.firstName} ${spouse.lastName}).",
                    "spouseId"))
            }

            // Spouse age gap warning
            if (person.birthDate.isNotEmpty() && spouse.birthDate.isNotEmpty()) {
                val gap = Math.abs(yearsBetween(person.birthDate, spouse.birthDate))
                if (gap > 40) {
                    issues.add(ValidationIssue(Severity.WARNING,
                        "Large age gap of $gap years with spouse ${spouse.firstName} ${spouse.lastName}.",
                        "spouseId"))
                }
            }
        }
    }

    // ══════════════════════════════════════════════════════════════
    // RULE 6: MARRIAGE DATE VALIDATION
    // ══════════════════════════════════════════════════════════════

    private fun validateMarriageDate(person: Person, issues: MutableList<ValidationIssue>) {
        if (person.marriageDate.isEmpty() || person.birthDate.isEmpty()) return

        val ageAtMarriage = yearsBetween(person.birthDate, person.marriageDate)

        if (ageAtMarriage < 0) {
            issues.add(ValidationIssue(Severity.ERROR,
                "Marriage date cannot be before birth date.",
                "marriageDate"))
        } else if (ageAtMarriage < 18) {
            issues.add(ValidationIssue(Severity.WARNING,
                "Person would be only $ageAtMarriage at marriage — under legal age in most jurisdictions.",
                "marriageDate"))
        }
    }

    // ══════════════════════════════════════════════════════════════
    // RULE 7: PROFILE COMPLETENESS
    // ══════════════════════════════════════════════════════════════

    private fun validateCompleteness(person: Person, issues: MutableList<ValidationIssue>) {
        if (person.birthDate.isEmpty()) {
            issues.add(ValidationIssue(Severity.WARNING, "Birth date is not set.", "birthDate"))
        }
        if (person.gender.isEmpty()) {
            issues.add(ValidationIssue(Severity.WARNING, "Gender is not set.", "gender"))
        }
        if (person.allParentIds().isEmpty()) {
            issues.add(ValidationIssue(Severity.WARNING, "No parents are linked.", "parents"))
        }
    }

    // ══════════════════════════════════════════════════════════════
    // RULE 8: CIVIL STATUS CONSISTENCY
    // ══════════════════════════════════════════════════════════════

    private fun validateCivilStatusConsistency(person: Person, issues: MutableList<ValidationIssue>) {
        val hasSpouse = !person.spouseId.isNullOrBlank()
        if (person.maritalStatus == "Married" && !hasSpouse) {
            issues.add(ValidationIssue(Severity.WARNING,
                "Status is 'Married' but no spouse is linked.",
                "maritalStatus"))
        }
        if (person.maritalStatus == "Single" && hasSpouse) {
            issues.add(ValidationIssue(Severity.WARNING,
                "Status is 'Single' but a spouse is linked.",
                "maritalStatus"))
        }
        if (person.marriageDate.isNotBlank() && person.allSpouseIds().isEmpty()) {
            issues.add(ValidationIssue(Severity.WARNING,
                "Marriage date is set but no spouse is linked.",
                "marriageDate"))
        }
    }

    // ══════════════════════════════════════════════════════════════
    // SPOUSE PICKER FILTERING — excludes invalid candidates
    // ══════════════════════════════════════════════════════════════

    fun getEligibleSpouses(person: Person, allPersons: List<Person>): List<Person> {
        return FamilyLinkValidator.getEligibleSpouses(person, allPersons)
    }

    // ══════════════════════════════════════════════════════════════
    // CHILD PICKER FILTERING — excludes invalid candidates
    // ══════════════════════════════════════════════════════════════

    fun getEligibleChildren(person: Person, allPersons: List<Person>): List<Person> {
        return FamilyLinkValidator.getEligibleChildren(person, allPersons)
    }

    // ══════════════════════════════════════════════════════════════
    // PARENT PICKER FILTERING
    // ══════════════════════════════════════════════════════════════

    fun getEligibleFathers(person: Person, allPersons: List<Person>): List<Person> {
        val existingMother = FamilyLinkValidator.findPersonInList(person.motherId, allPersons)
        return FamilyLinkValidator.getEligibleFathers(person, existingMother, allPersons)
    }

    fun getEligibleMothers(person: Person, allPersons: List<Person>): List<Person> {
        val existingFather = FamilyLinkValidator.findPersonInList(person.fatherId, allPersons)
        return FamilyLinkValidator.getEligibleMothers(person, existingFather, allPersons)
    }

    // ══════════════════════════════════════════════════════════════
    // UTILITY
    // ══════════════════════════════════════════════════════════════

    private fun yearsBetween(earlier: String, later: String): Int {
        return FamilyLinkValidator.yearsBetweenDates(earlier, later) ?: 99
    }
}
