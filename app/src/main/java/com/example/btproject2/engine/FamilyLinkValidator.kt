package com.example.btproject2.engine

import com.example.btproject2.models.Person
import com.example.btproject2.models.TraceResult
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Calendar
import java.util.Locale

/**
 * FamilyLinkValidator — Authoritative rule engine for validating family connections.
 *
 * Enforces:
 * 1. Philippine Family Code consanguinity & incest prohibitions (Arts. 37 & 38)
 *    for Co-Parents and Spouses:
 *    - Lineal ascendants & descendants to ANY degree (Parent & Child, Grandparent & Grandchild - Art. 37(1)).
 *    - Brothers & Sisters of full or half blood (Art. 37(2)).
 *    - Step-parents & Step-children (Art. 38(2)).
 *    - Parents-in-law & Children-in-law (Art. 38(3)).
 *    - Collateral blood relatives within 4th civil degree: Uncles/Aunts & Nieces/Nephews, First Cousins (Art. 38(1)).
 * 2. Human biological age gap feasibility (parent cannot be younger or same age, min 12-year gap).
 * 3. Deceased parent feasibility (mother cannot give birth after passing; father <= 1 yr after passing).
 * 4. Cycle prevention (circular ancestry).
 */
object FamilyLinkValidator {

    enum class IssueType {
        FATAL_ERROR,  // Non-bypassable: blocks save
        WARNING       // Soft warning: allows save with user confirmation
    }

    data class LinkIssue(
        val type: IssueType,
        val title: String,
        val message: String,
        val legalArticle: String = "",
        val field: String = ""
    )

    data class ValidationResult(
        val issues: List<LinkIssue>
    ) {
        val isValid: Boolean get() = issues.none { it.type == IssueType.FATAL_ERROR }
        val hasWarnings: Boolean get() = issues.any { it.type == IssueType.WARNING }
        val errors: List<LinkIssue> get() = issues.filter { it.type == IssueType.FATAL_ERROR }
        val warnings: List<LinkIssue> get() = issues.filter { it.type == IssueType.WARNING }
    }

    data class ExistingParentsInfo(
        val father: Person?,
        val mother: Person?,
        val parentCount: Int,
        val hasTwoParents: Boolean,
        val fatherName: String?,
        val motherName: String?
    )

    private val bloodlineTracer = BloodlineTracer()
    private val marriageValidationEngine = MarriageValidationEngine()

    fun getMarriageValidationEngine(): MarriageValidationEngine = marriageValidationEngine

    // ══════════════════════════════════════════════════════════════
    // ID NORMALIZATION & UTILITIES
    // ══════════════════════════════════════════════════════════════

    fun isSameId(id1: String?, id2: String?): Boolean {
        if (id1.isNullOrBlank() || id2.isNullOrBlank()) return false
        return id1.trim().equals(id2.trim(), ignoreCase = true)
    }

    fun findPersonInList(id: String?, persons: List<Person>): Person? {
        if (id.isNullOrBlank()) return null
        val target = id.trim()
        return persons.find { it.id.trim().equals(target, ignoreCase = true) }
    }

    fun normalizePersonMap(persons: List<Person>): MutableMap<String, Person> {
        val map = mutableMapOf<String, Person>()
        for (p in persons) {
            if (p.id.isNotBlank()) {
                map[p.id.trim().lowercase()] = p
            }
        }
        return map
    }

    fun isPersonNamed(person: Person?, query: String): Boolean {
        if (person == null) return false
        val q = query.trim().lowercase()
        val f = person.firstName.trim().lowercase()
        val m = person.middleName.trim().lowercase()
        val l = person.lastName.trim().lowercase()
        val full = "$f $m $l".trim()
        return f.contains(q) || l.contains(q) || full.contains(q)
    }

    /**
     * Resolves the existing biological parents of [child] from [allPersons].
     * Returns full details including parent count, resolved parent models, and formatted names.
     */
    fun getExistingParentsInfo(child: Person, allPersons: List<Person>): ExistingParentsInfo {
        val father = findPersonInList(child.fatherId, allPersons)
        val mother = findPersonInList(child.motherId, allPersons)
        val count = (if (father != null) 1 else 0) + (if (mother != null) 1 else 0)
        return ExistingParentsInfo(
            father = father,
            mother = mother,
            parentCount = count,
            hasTwoParents = count >= 2,
            fatherName = father?.let { "${it.firstName} ${it.lastName}".trim() },
            motherName = mother?.let { "${it.firstName} ${it.lastName}".trim() }
        )
    }

    // ══════════════════════════════════════════════════════════════
    // DATE & YEAR PARSING UTILITIES
    // ══════════════════════════════════════════════════════════════

    private val YEAR_REGEX = Regex("""\b(1[5-9]\d{2}|20\d{2}|2100)\b""")

    /**
     * Returns true when [dateStr] contains only a calendar year (e.g. "1890", "c. 1750", "2020")
     * without a specific month and day.
     */
    fun isYearOnlyDate(dateStr: String?): Boolean {
        if (dateStr.isNullOrBlank()) return false
        val trimmed = dateStr.trim()
        if (Regex("""^(?:c\.?\s*)?(1[5-9]\d{2}|20\d{2}|2100)$""", RegexOption.IGNORE_CASE).matches(trimmed)) {
            return true
        }
        val patterns = listOf(
            "yyyy-MM-dd",
            "yyyy/MM/dd",
            "yyyy.MM.dd",
            "MMM d, yyyy",
            "MMM dd, yyyy",
            "MMMM d, yyyy",
            "MMMM dd, yyyy",
            "MM/dd/yyyy",
            "dd/MM/yyyy",
            "dd-MM-yyyy"
        )
        for (pattern in patterns) {
            try {
                val sdf = SimpleDateFormat(pattern, Locale.US).apply { isLenient = false }
                if (sdf.parse(trimmed) != null) return false
            } catch (_: Exception) {
            }
        }
        return YEAR_REGEX.containsMatchIn(trimmed)
    }

    /** Returns true when a valid birth/death date string represents a calendar date in the future. */
    fun isDateInFuture(dateStr: String?): Boolean {
        if (dateStr.isNullOrBlank()) return false
        val today = Calendar.getInstance()
        if (isYearOnlyDate(dateStr)) {
            val yr = extractYear(dateStr) ?: return false
            return yr > today.get(Calendar.YEAR)
        }
        val cal = parseDateToCalendar(dateStr) ?: return false
        val calKey = cal.get(Calendar.YEAR) * 10000 + cal.get(Calendar.MONTH) * 100 + cal.get(Calendar.DAY_OF_MONTH)
        val todayKey = today.get(Calendar.YEAR) * 10000 + today.get(Calendar.MONTH) * 100 + today.get(Calendar.DAY_OF_MONTH)
        return calKey > todayKey
    }

    fun extractYear(dateStr: String?): Int? {
        if (dateStr.isNullOrBlank()) return null
        val trimmed = dateStr.trim()

        if (trimmed.length == 4) {
            trimmed.toIntOrNull()?.let { return it }
        }

        YEAR_REGEX.find(trimmed)?.value?.toIntOrNull()?.let { return it }

        val patterns = listOf(
            "yyyy-MM-dd",
            "MMM d, yyyy",
            "MMM dd, yyyy",
            "MMMM d, yyyy",
            "MMMM dd, yyyy",
            "yyyy/MM/dd",
            "MM/dd/yyyy",
            "dd/MM/yyyy",
            "yyyy.MM.dd"
        )
        for (pattern in patterns) {
            try {
                val sdf = SimpleDateFormat(pattern, Locale.US)
                sdf.isLenient = false
                val parsed = sdf.parse(trimmed)
                if (parsed != null) {
                    val cal = Calendar.getInstance().apply { time = parsed }
                    return cal.get(Calendar.YEAR)
                }
            } catch (_: Exception) {
            }
        }

        return null
    }

    fun parseDateToCalendar(dateStr: String?): Calendar? {
        if (dateStr.isNullOrBlank()) return null
        val trimmed = dateStr.trim()
        val patterns = listOf(
            "yyyy-MM-dd",
            "yyyy/MM/dd",
            "yyyy.MM.dd",
            "MMM d, yyyy",
            "MMM dd, yyyy",
            "MMMM d, yyyy",
            "MMMM dd, yyyy",
            "MM/dd/yyyy",
            "dd/MM/yyyy",
            "dd-MM-yyyy"
        )
        for (pattern in patterns) {
            try {
                val sdf = SimpleDateFormat(pattern, Locale.US).apply { isLenient = false }
                val parsed = sdf.parse(trimmed)
                if (parsed != null) {
                    return Calendar.getInstance().apply { time = parsed }
                }
            } catch (_: Exception) {
            }
        }
        val match = YEAR_REGEX.find(trimmed)
        if (match != null) {
            val yr = match.value.toIntOrNull()
            if (yr != null) {
                return Calendar.getInstance().apply {
                    clear()
                    set(yr, Calendar.JANUARY, 1)
                }
            }
        }
        return null
    }

    /**
     * Calculates the exact chronological age in completed years.
     * Uses [referenceDateStr] (e.g. death date if deceased) or current date.
     */
    fun calculateAgeYears(birthDateStr: String?, referenceDateStr: String? = null): Int? {
        if (birthDateStr.isNullOrBlank()) return null
        if (isYearOnlyDate(birthDateStr) || (!referenceDateStr.isNullOrBlank() && isYearOnlyDate(referenceDateStr))) {
            val birthYr = extractYear(birthDateStr) ?: return null
            val refYr = if (!referenceDateStr.isNullOrBlank()) {
                extractYear(referenceDateStr) ?: Calendar.getInstance().get(Calendar.YEAR)
            } else {
                Calendar.getInstance().get(Calendar.YEAR)
            }
            return refYr - birthYr
        }
        val birthCal = parseDateToCalendar(birthDateStr) ?: return null
        val refCal = if (!referenceDateStr.isNullOrBlank()) {
            parseDateToCalendar(referenceDateStr) ?: Calendar.getInstance()
        } else {
            Calendar.getInstance()
        }
        var age = refCal.get(Calendar.YEAR) - birthCal.get(Calendar.YEAR)
        val refMonth = refCal.get(Calendar.MONTH)
        val birthMonth = birthCal.get(Calendar.MONTH)
        if (refMonth < birthMonth ||
            (refMonth == birthMonth && refCal.get(Calendar.DAY_OF_MONTH) < birthCal.get(Calendar.DAY_OF_MONTH))
        ) {
            age--
        }
        return age
    }

    /**
     * Compares two date strings chronologically regardless of formatting ("MMM d, yyyy", "yyyy-MM-dd", "MM/dd/yyyy", "yyyy").
     * When either input is year-only (e.g. "2020" vs "2020-06-15"), compares at year precision so same-year events return 0.
     * Returns negative if [dateA] is earlier than [dateB], 0 if equal, positive if [dateA] is later than [dateB],
     * or null if either date cannot be parsed.
     */
    fun compareDatesChronologically(dateA: String?, dateB: String?): Int? {
        if (dateA.isNullOrBlank() || dateB.isNullOrBlank()) return null
        if (isYearOnlyDate(dateA) || isYearOnlyDate(dateB)) {
            val yrA = extractYear(dateA)
            val yrB = extractYear(dateB)
            if (yrA != null && yrB != null) {
                return yrA.compareTo(yrB)
            }
        }
        val calA = parseDateToCalendar(dateA)
        val calB = parseDateToCalendar(dateB)
        if (calA != null && calB != null) {
            val keyA = calA.get(Calendar.YEAR) * 10000 + calA.get(Calendar.MONTH) * 100 + calA.get(Calendar.DAY_OF_MONTH)
            val keyB = calB.get(Calendar.YEAR) * 10000 + calB.get(Calendar.MONTH) * 100 + calB.get(Calendar.DAY_OF_MONTH)
            return keyA.compareTo(keyB)
        }
        val yrA = extractYear(dateA)
        val yrB = extractYear(dateB)
        if (yrA != null && yrB != null) {
            return yrA.compareTo(yrB)
        }
        return null
    }

    /**
     * Returns the signed difference in years (`laterYear - earlierYear`) between two date strings,
     * accounting for month/day when full calendar dates are available.
     */
    fun yearsBetweenDates(earlierDateStr: String?, laterDateStr: String?): Int? {
        if (isYearOnlyDate(earlierDateStr) || isYearOnlyDate(laterDateStr)) {
            val yr1 = extractYear(earlierDateStr)
            val yr2 = extractYear(laterDateStr)
            if (yr1 != null && yr2 != null) {
                return yr2 - yr1
            }
        }
        val cal1 = parseDateToCalendar(earlierDateStr)
        val cal2 = parseDateToCalendar(laterDateStr)
        if (cal1 != null && cal2 != null) {
            var years = cal2.get(Calendar.YEAR) - cal1.get(Calendar.YEAR)
            if (cal2.get(Calendar.MONTH) < cal1.get(Calendar.MONTH) ||
                (cal2.get(Calendar.MONTH) == cal1.get(Calendar.MONTH) &&
                    cal2.get(Calendar.DAY_OF_MONTH) < cal1.get(Calendar.DAY_OF_MONTH))
            ) {
                years--
            }
            return years
        }
        val yr1 = extractYear(earlierDateStr)
        val yr2 = extractYear(laterDateStr)
        if (yr1 != null && yr2 != null) {
            return yr2 - yr1
        }
        return null
    }

    /**
     * Validates that lineage roles (PATRIARCH / MATRIARCH) meet minimum age requirements (18+).
     * Prevents minors or unverified infants from holding founding head-of-family titles.
     */
    fun validateLineageRole(person: Person): ValidationResult {
        val issues = mutableListOf<LinkIssue>()
        val role = person.lineageRole.trim()
        if (role.equals("PATRIARCH", ignoreCase = true) || role.equals("MATRIARCH", ignoreCase = true)) {
            val displayRole = if (role.equals("PATRIARCH", ignoreCase = true)) "Patriarch" else "Matriarch"
            if (person.birthDate.isBlank()) {
                issues.add(
                    LinkIssue(
                        type = IssueType.FATAL_ERROR,
                        title = "Birth Date Required for $displayRole",
                        message = "A member must have a recorded birth date to hold the $displayRole title (must be at least 18 years old).",
                        field = "birthDate"
                    )
                )
            } else {
                val age = calculateAgeYears(person.birthDate, person.deathDate.takeIf { !person.isLiving })
                if (age == null) {
                    issues.add(
                        LinkIssue(
                            type = IssueType.FATAL_ERROR,
                            title = "Invalid Birth Date for $displayRole",
                            message = "The birth date format could not be verified to confirm 18+ eligibility for the $displayRole title.",
                            field = "birthDate"
                        )
                    )
                } else if (age < 18) {
                    issues.add(
                        LinkIssue(
                            type = IssueType.FATAL_ERROR,
                            title = "Underage $displayRole Not Allowed",
                            message = "A member must be at least 18 years old to be designated as $displayRole (current age: $age). Youth researchers may hold the Family Member role.",
                            field = "birthDate"
                        )
                    )
                }
            }
        }
        return ValidationResult(issues)
    }

    data class ParentDeathChronologyResult(
        val isAllowed: Boolean,
        val isPosthumousWarning: Boolean = false,
        val message: String = "",
        val daysAfterDeath: Long = 0L
    )

    /**
     * Smart hybrid chronological validation rule for Parent-Child relationships:
     * - Mother: Strict biological limit. Child DOB > Mother DOD is a hard block.
     * - Father: Posthumous rule (Articles 168–169, Family Code of the Philippines).
     *   * Child DOB <= Father DOD + 300 days: Allowed automatically.
     *   * Child DOB in 301..450 days (or dYear + 1): Soft warning for user confirmation.
     */
    fun validateParentDeathChronology(
        parent: Person,
        child: Person,
        role: String = "parent"
    ): ParentDeathChronologyResult {
        if (parent.isLiving || parent.deathDate.isBlank() || child.birthDate.isBlank()) {
            return ParentDeathChronologyResult(isAllowed = true)
        }

        val isMother = role.equals("mother", ignoreCase = true) || parent.gender.equals("female", ignoreCase = true)
        val childCal = parseDateToCalendar(child.birthDate)
        val parentDeathCal = parseDateToCalendar(parent.deathDate)

        if (childCal == null || parentDeathCal == null ||
            isYearOnlyDate(child.birthDate) || isYearOnlyDate(parent.deathDate)
        ) {
            val cYear = extractYear(child.birthDate)
            val dYear = extractYear(parent.deathDate)
            if (cYear != null && dYear != null) {
                if (isMother && cYear > dYear) {
                    return ParentDeathChronologyResult(
                        isAllowed = false,
                        message = "Child birthdate cannot occur after the biological mother's date of death."
                    )
                }
                if (!isMother) {
                    if (cYear > dYear + 1) {
                        return ParentDeathChronologyResult(
                            isAllowed = false,
                            message = "Child birthdate cannot occur more than 1 year after the biological father's date of death."
                        )
                    }
                    if (cYear == dYear + 1) {
                        return ParentDeathChronologyResult(
                            isAllowed = true,
                            isPosthumousWarning = true,
                            message = "Child was born more than 10 months after the father's death. Do you want to proceed?"
                        )
                    }
                }
            }
            return ParentDeathChronologyResult(isAllowed = true)
        }

        // Compute UTC whole-day difference so daylight-saving shifts never skew day counts
        val childUtc = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply {
            clear()
            set(childCal.get(Calendar.YEAR), childCal.get(Calendar.MONTH), childCal.get(Calendar.DAY_OF_MONTH))
        }
        val deathUtc = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply {
            clear()
            set(parentDeathCal.get(Calendar.YEAR), parentDeathCal.get(Calendar.MONTH), parentDeathCal.get(Calendar.DAY_OF_MONTH))
        }
        val diffDays = (childUtc.timeInMillis - deathUtc.timeInMillis) / (1000L * 60 * 60 * 24)

        if (isMother) {
            if (diffDays > 0) {
                return ParentDeathChronologyResult(
                    isAllowed = false,
                    message = "Child birthdate cannot occur after the biological mother's date of death."
                )
            }
        } else {
            // Option A 3-tier paternal rule (Family Code Arts. 168-169 300-day presumption + 450-day hard biological ceiling)
            if (diffDays > 450) {
                return ParentDeathChronologyResult(
                    isAllowed = false,
                    isPosthumousWarning = false,
                    message = "Child birthdate cannot occur more than 450 days after the biological father's date of death.",
                    daysAfterDeath = diffDays
                )
            }
            if (diffDays > 300) {
                return ParentDeathChronologyResult(
                    isAllowed = true,
                    isPosthumousWarning = true,
                    message = "Child was born more than 10 months after the father's death. Do you want to proceed?",
                    daysAfterDeath = diffDays
                )
            }
        }

        return ParentDeathChronologyResult(isAllowed = true)
    }

    /**
     * Chronological validation for Marriage:
     * Marriage date cannot occur after either spouse's death date.
     */
    fun validateMarriageDeathChronology(
        personA: Person,
        personB: Person,
        marriageDate: String?
    ): ValidationResult {
        val issues = mutableListOf<LinkIssue>()
        if (marriageDate.isNullOrBlank()) return ValidationResult(issues)

        val mCal = parseDateToCalendar(marriageDate)

        if (!personA.isLiving && personA.deathDate.isNotBlank()) {
            val aDeathCal = parseDateToCalendar(personA.deathDate)
            val isAfter = if (mCal != null && aDeathCal != null) {
                mCal.after(aDeathCal)
            } else {
                val mYr = extractYear(marriageDate)
                val dYr = extractYear(personA.deathDate)
                mYr != null && dYr != null && mYr > dYr
            }
            if (isAfter) {
                issues.add(
                    LinkIssue(
                        type = IssueType.FATAL_ERROR,
                        title = "Invalid Marriage Date",
                        message = "Marriage date cannot occur after ${personA.firstName}'s date of death.",
                        field = "marriageDate"
                    )
                )
            }
        }

        if (!personB.isLiving && personB.deathDate.isNotBlank()) {
            val bDeathCal = parseDateToCalendar(personB.deathDate)
            val isAfter = if (mCal != null && bDeathCal != null) {
                mCal.after(bDeathCal)
            } else {
                val mYr = extractYear(marriageDate)
                val dYr = extractYear(personB.deathDate)
                mYr != null && dYr != null && mYr > dYr
            }
            if (isAfter) {
                issues.add(
                    LinkIssue(
                        type = IssueType.FATAL_ERROR,
                        title = "Invalid Marriage Date",
                        message = "Marriage date cannot occur after ${personB.firstName}'s date of death.",
                        field = "marriageDate"
                    )
                )
            }
        }

        return ValidationResult(issues)
    }

    // ══════════════════════════════════════════════════════════════
    // CO-PARENT VALIDATION (Father + Mother of same child)
    // ══════════════════════════════════════════════════════════════

    /**
     * Validates whether [father] and [mother] can biologically and legally be co-parents of any child.
     * Prevents incestuous co-parenting under Articles 37 & 38 of the Family Code of the Philippines.
     *
     * @param skipDeepTraces When true (used during fast dropdown candidate filtering), skips the
     *                       multi-generation BloodlineTracer while keeping direct incest/lineal checks active.
     */
    fun validateCoParents(
        father: Person?,
        mother: Person?,
        allPersons: List<Person>,
        skipDeepTraces: Boolean = false
    ): ValidationResult {
        val issues = mutableListOf<LinkIssue>()
        if (father == null || mother == null) return ValidationResult(issues)

        // 1. Same Person Check
        if (isSameId(father.id, mother.id)) {
            issues.add(
                LinkIssue(
                    type = IssueType.FATAL_ERROR,
                    title = "Invalid Parents: Same Individual",
                    message = "The same individual (${father.firstName} ${father.lastName}) cannot be assigned as both father and mother of a child.",
                    field = "parents"
                )
            )
            return ValidationResult(issues)
        }

        val personMap = normalizePersonMap(allPersons)
        if (father.id.isNotBlank()) personMap[father.id.trim().lowercase()] = father
        if (mother.id.isNotBlank()) personMap[mother.id.trim().lowercase()] = mother

        // 2. Direct Lineal Ascendant/Descendant Check (Parent & Child, Grandparent & Grandchild - Art. 37(1))
        // Check direct parentage both forwards and via reverse child lookups
        val isFatherParentOfMother = isSameId(father.id, mother.fatherId) || isSameId(father.id, mother.motherId) ||
                allPersons.any { isSameId(it.id, mother.id) && (isSameId(it.fatherId, father.id) || isSameId(it.motherId, father.id)) }
        val isMotherParentOfFather = isSameId(mother.id, father.fatherId) || isSameId(mother.id, father.motherId) ||
                allPersons.any { isSameId(it.id, father.id) && (isSameId(it.fatherId, mother.id) || isSameId(it.motherId, mother.id)) }

        val isFatherAncestor = isAncestorOf(father.id, mother.id, personMap)
        val isMotherAncestor = isAncestorOf(mother.id, father.id, personMap)
        val isFatherDescendant = isDescendantOf(father.id, mother.id, allPersons)
        val isMotherDescendant = isDescendantOf(mother.id, father.id, allPersons)

        if (isFatherParentOfMother || isMotherParentOfFather || isFatherAncestor || isMotherAncestor || isFatherDescendant || isMotherDescendant) {
            val relationDesc = when {
                isFatherParentOfMother -> "${father.firstName} is the parent of ${mother.firstName}"
                isMotherParentOfFather || isFatherDescendant -> "${mother.firstName} is the parent of ${father.firstName}"
                isFatherAncestor || isMotherDescendant -> "${father.firstName} is a direct ancestor (such as grandparent) of ${mother.firstName}"
                else -> "${mother.firstName} is a direct ancestor (such as grandparent) of ${father.firstName}"
            }
            issues.add(
                LinkIssue(
                    type = IssueType.FATAL_ERROR,
                    title = "Prohibited Co-Parents (Lineal Relatives - Art. 37)",
                    message = "${father.firstName} and ${mother.firstName} cannot normally be listed as parents of the same child because $relationDesc in the direct parent-to-child bloodline.\n\n" +
                            "Legal Note: Under Article 37 (1) of the Family Code of the Philippines, marriage or union between direct ancestors and descendants of any degree is void from the beginning.",
                    legalArticle = "Article 37 (1), Family Code of the Philippines",
                    field = "parents"
                )
            )
            return ValidationResult(issues)
        }

        // 3. Step-Parents and Step-Children Check (Art. 38(2)) — checks valid non-annulled, non-pre-birth unions only
        val fFather = findPersonInList(father.effectiveBiologicalFatherId(), allPersons)
        val fMother = findPersonInList(father.effectiveBiologicalMotherId(), allPersons)
        val mFather = findPersonInList(mother.effectiveBiologicalFatherId(), allPersons)
        val mMother = findPersonInList(mother.effectiveBiologicalMotherId(), allPersons)

        fun isValidStepSpouseForCoParent(bioParent: Person, candidateSpouse: Person, child: Person): Boolean {
            if (!areSpouses(bioParent.id, candidateSpouse.id, allPersons)) return false
            val rec = bioParent.marriageRecordFor(candidateSpouse.id) ?: candidateSpouse.marriageRecordFor(bioParent.id)
            if (rec?.status.equals("Annulled", ignoreCase = true)) return false
            if (child.birthDate.isNotBlank()) {
                val endDate = rec?.endDate?.takeIf { it.isNotBlank() }
                    ?: candidateSpouse.deathDate.takeIf { !candidateSpouse.isLiving && it.isNotBlank() }
                    ?: bioParent.deathDate.takeIf { !bioParent.isLiving && it.isNotBlank() }
                    ?: ""
                if (endDate.isNotBlank()) {
                    val cmp = compareDatesChronologically(endDate, child.birthDate)
                    if (cmp != null && cmp < 0) return false
                }
            }
            return true
        }

        val isMotherStepParentOfFather = !areSpouses(father.id, mother.id, allPersons) && (
            (fFather != null && isValidStepSpouseForCoParent(fFather, mother, father)) ||
            (fMother != null && isValidStepSpouseForCoParent(fMother, mother, father))
        )
        val isFatherStepParentOfMother = !areSpouses(father.id, mother.id, allPersons) && (
            (mFather != null && isValidStepSpouseForCoParent(mFather, father, mother)) ||
            (mMother != null && isValidStepSpouseForCoParent(mMother, father, mother))
        )

        if (isMotherStepParentOfFather || isFatherStepParentOfMother) {
            val stepDesc = when {
                isMotherStepParentOfFather -> "${mother.firstName} is the stepmother/step-parent of ${father.firstName}"
                isFatherStepParentOfMother -> "${father.firstName} is the stepfather/step-parent of ${mother.firstName}"
                else -> "one is the step-parent of the other"
            }
            issues.add(
                LinkIssue(
                    type = IssueType.FATAL_ERROR,
                    title = "Prohibited Co-Parents (Step-Relations - Art. 38)",
                    message = "${father.firstName} and ${mother.firstName} cannot normally be listed as parents of the same child because $stepDesc.\n\n" +
                            "Legal Note: Under Article 38 (2) of the Family Code of the Philippines, marriage between step-parents and step-children is prohibited for public policy and is void from the beginning.",
                    legalArticle = "Article 38 (2), Family Code of the Philippines",
                    field = "parents"
                )
            )
            return ValidationResult(issues)
        }

        // 3b. Parent-in-Law & Child-in-Law Check (Art. 38(3)) — checks non-annulled marriages of any biological child
        fun isNonAnnulledMarriageBetween(a: Person, b: Person): Boolean {
            val recA = a.marriageRecordFor(b.id)
            val recB = b.marriageRecordFor(a.id)
            if (recA?.status.equals("Annulled", ignoreCase = true) ||
                recB?.status.equals("Annulled", ignoreCase = true)
            ) {
                return false
            }
            val isFormer = a.formerSpouseIds.any { isSameId(it, b.id) } ||
                b.formerSpouseIds.any { isSameId(it, a.id) }
            if (isFormer && (a.maritalStatus.equals("Annulled", ignoreCase = true) ||
                    b.maritalStatus.equals("Annulled", ignoreCase = true))
            ) {
                return false
            }
            return true
        }

        val personByCanonFast = HashMap<String, Person>(allPersons.size * 2).apply {
            for (p in allPersons) {
                val k = p.id.trim().lowercase()
                if (k.isNotEmpty()) put(k, p)
            }
        }
        fun isBiologicalDescendantFast(descendant: Person, ancestorId: String): Boolean {
            if (ancestorId.isBlank() || isSameId(descendant.id, ancestorId)) return false
            val visited = HashSet<String>()
            val queue = ArrayDeque<Person>()
            queue.add(descendant)
            visited.add(descendant.id.trim().lowercase())
            while (queue.isNotEmpty()) {
                val cur = queue.removeFirst()
                val fPid = cur.effectiveBiologicalFatherId()
                if (!fPid.isNullOrBlank()) {
                    if (isSameId(fPid, ancestorId)) return true
                    val pObj = personByCanonFast[fPid.trim().lowercase()]
                    if (pObj != null && visited.add(pObj.id.trim().lowercase())) queue.add(pObj)
                }
                val mPid = cur.effectiveBiologicalMotherId()
                if (!mPid.isNullOrBlank()) {
                    if (isSameId(mPid, ancestorId)) return true
                    val pObj = personByCanonFast[mPid.trim().lowercase()]
                    if (pObj != null && visited.add(pObj.id.trim().lowercase())) queue.add(pObj)
                }
            }
            return false
        }

        if (!areSpouses(father.id, mother.id, allPersons)) {
            val descendantOfFatherMarriedToMother = allPersons.firstOrNull { descendant ->
                !isSameId(descendant.id, father.id) && !isSameId(descendant.id, mother.id) &&
                    (mother.hasSpouseId(descendant.id) || descendant.hasSpouseId(mother.id)) &&
                    isNonAnnulledMarriageBetween(descendant, mother) &&
                    (descendant.hasBiologicalParent(father.id) || isBiologicalDescendantFast(descendant, father.id))
            }
            val descendantOfMotherMarriedToFather = allPersons.firstOrNull { descendant ->
                !isSameId(descendant.id, father.id) && !isSameId(descendant.id, mother.id) &&
                    (father.hasSpouseId(descendant.id) || descendant.hasSpouseId(father.id)) &&
                    isNonAnnulledMarriageBetween(descendant, father) &&
                    (descendant.hasBiologicalParent(mother.id) || isBiologicalDescendantFast(descendant, mother.id))
            }

            if (descendantOfFatherMarriedToMother != null || descendantOfMotherMarriedToFather != null) {
                val connectingDescendant = (descendantOfFatherMarriedToMother ?: descendantOfMotherMarriedToFather)!!
                val isDirectParentInLaw = (descendantOfFatherMarriedToMother?.hasBiologicalParent(father.id) == true) ||
                    (descendantOfMotherMarriedToFather?.hasBiologicalParent(mother.id) == true)
                val titleLabel = if (isDirectParentInLaw) {
                    "Prohibited Co-Parents (Parent-in-Law / Child-in-Law - Art. 38)"
                } else {
                    "Prohibited Co-Parents (Lineal Affinity / In-Law - Art. 38)"
                }
                val inLawDesc = when {
                    descendantOfFatherMarriedToMother != null && isDirectParentInLaw ->
                        "${father.firstName} is the father-in-law of ${mother.firstName} (through ${connectingDescendant.firstName})"
                    descendantOfFatherMarriedToMother != null ->
                        "${father.firstName} is a direct lineal in-law (grandparent/ancestor-in-law) of ${mother.firstName} (through ${connectingDescendant.firstName})"
                    isDirectParentInLaw ->
                        "${mother.firstName} is the mother-in-law of ${father.firstName} (through ${connectingDescendant.firstName})"
                    else ->
                        "${mother.firstName} is a direct lineal in-law (grandparent/ancestor-in-law) of ${father.firstName} (through ${connectingDescendant.firstName})"
                }
                issues.add(
                    LinkIssue(
                        type = IssueType.FATAL_ERROR,
                        title = titleLabel,
                        message = "${father.firstName} and ${mother.firstName} cannot normally be listed as parents of the same child because $inLawDesc.\n\n" +
                                "Legal Note: Under Article 38 (3) of the Family Code of the Philippines, marriage between direct lineal parents-in-law/ascendants-in-law and children-in-law/descendants-in-law is prohibited for public policy and is void from the beginning.",
                        legalArticle = "Article 38 (3), Family Code of the Philippines",
                        field = "parents"
                    )
                )
                return ValidationResult(issues)
            }
        }

        // 4. Direct Sibling Check (Full, Half, or Step Siblings - Art. 37(2))
        if (isSiblingOf(father, mother, allPersons)) {
            val commonParentName = when {
                !father.fatherId.isNullOrBlank() && isSameId(father.fatherId, mother.fatherId) -> {
                    findPersonInList(father.fatherId, allPersons)?.let { "${it.firstName} ${it.lastName}" } ?: "their father"
                }
                !father.motherId.isNullOrBlank() && isSameId(father.motherId, mother.motherId) -> {
                    findPersonInList(father.motherId, allPersons)?.let { "${it.firstName} ${it.lastName}" } ?: "their mother"
                }
                else -> "a common parent"
            }
            issues.add(
                LinkIssue(
                    type = IssueType.FATAL_ERROR,
                    title = "Prohibited Co-Parents (Siblings - Art. 37)",
                    message = "${father.firstName} ${father.lastName} and ${mother.firstName} ${mother.lastName} cannot normally be listed as parents of the same child because they are siblings (sharing $commonParentName).\n\n" +
                            "Legal Note: Under Article 37 (2) of the Family Code of the Philippines, marriage between brothers and sisters (full or half blood) is void from the beginning.",
                    legalArticle = "Article 37 (2), Family Code of the Philippines",
                    field = "parents"
                )
            )
            return ValidationResult(issues)
        }

        // 5. Direct Uncle/Aunt & Niece/Nephew Check (Art. 38(1))
        val isFatherUncleOfMother = (mFather != null && isSiblingOf(father, mFather, allPersons)) ||
                (mMother != null && isSiblingOf(father, mMother, allPersons))
        val isMotherAuntOfFather = (fFather != null && isSiblingOf(mother, fFather, allPersons)) ||
                (fMother != null && isSiblingOf(mother, fMother, allPersons))

        if (isFatherUncleOfMother || isMotherAuntOfFather) {
            val relation = if (isFatherUncleOfMother) "${father.firstName} is the uncle of ${mother.firstName}" else "${mother.firstName} is the aunt of ${father.firstName}"
            issues.add(
                LinkIssue(
                    type = IssueType.FATAL_ERROR,
                    title = "Prohibited Co-Parents (Uncle/Aunt & Niece/Nephew - Art. 38)",
                    message = "${father.firstName} and ${mother.firstName} cannot normally be listed as parents of the same child because $relation.\n\n" +
                            "Legal Note: Under Article 38 (1) of the Family Code of the Philippines, marriage between close blood relatives within the 4th civil degree is prohibited for public policy.",
                    legalArticle = "Article 38 (1), Family Code of the Philippines",
                    field = "parents"
                )
            )
            return ValidationResult(issues)
        }

        // 6. Direct First Cousins Check (Art. 38(1))
        val isFirstCousins = (fFather != null && mFather != null && isSiblingOf(fFather, mFather, allPersons)) ||
                (fFather != null && mMother != null && isSiblingOf(fFather, mMother, allPersons)) ||
                (fMother != null && mFather != null && isSiblingOf(fMother, mFather, allPersons)) ||
                (fMother != null && mMother != null && isSiblingOf(fMother, mMother, allPersons))

        if (isFirstCousins) {
            issues.add(
                LinkIssue(
                    type = IssueType.FATAL_ERROR,
                    title = "Prohibited Co-Parents (First Cousins - Art. 38)",
                    message = "${father.firstName} ${father.lastName} and ${mother.firstName} ${mother.lastName} cannot normally be listed as parents of the same child because they are First Cousins (their parents are siblings).\n\n" +
                            "Legal Note: Under Article 38 (1) of the Family Code of the Philippines, marriage between First Cousins (4th degree blood relatives) is prohibited for public policy.",
                    legalArticle = "Article 38 (1), Family Code of the Philippines",
                    field = "parents"
                )
            )
            return ValidationResult(issues)
        }

        // 7. General Consanguinity Check via BloodlineTracer
        if (!skipDeepTraces && father.id.isNotBlank() && mother.id.isNotBlank()) {
            try {
                val map = allPersons.associateBy { it.id.trim() }.toMutableMap()
                map[father.id.trim()] = father
                map[mother.id.trim()] = mother
                val trace = bloodlineTracer.trace(father.id.trim(), mother.id.trim(), map)
                val isActualMutualSpouses = areSpouses(father.id, mother.id, allPersons) ||
                        (trace.relationshipCategory.contains("Marital", ignoreCase = true) &&
                            trace.relationshipType.contains("Spouse", ignoreCase = true))
                val isCoParentOnly = !trace.isMarriageProhibited &&
                        (trace.relationshipCategory.contains("Co-Parent", ignoreCase = true) ||
                            (!trace.isBiologicalBloodRelated && trace.sharedDescendants.isNotEmpty()))
                val isMutualSpouses = isActualMutualSpouses || isCoParentOnly
                val isLinealRelative = !isCoParentOnly &&
                        trace.relationshipCategory.equals("Lineal", ignoreCase = true)
                val isWithinFourthDegree = trace.isBiologicalBloodRelated && trace.degreeOfConsanguinity in 1..4
                if (!isMutualSpouses && (trace.isMarriageProhibited ||
                    isLinealRelative ||
                    isWithinFourthDegree)
                ) {
                    val reason = buildString {
                        append("${father.firstName} ${father.lastName} and ${mother.firstName} ${mother.lastName} ")
                        append("cannot normally be listed as parents of the same child because they are ${trace.relationshipType}")
                        if (trace.commonAncestor != null) {
                            append(" (sharing common ancestor ${trace.commonAncestor.firstName} ${trace.commonAncestor.lastName})")
                        }
                        append(".\n\n")
                        append("Legal Note: Under Philippine law, this pairing is ${trace.legalStatus} (${trace.legalArticle}) for marriage and family rules.")
                    }

                    issues.add(
                        LinkIssue(
                            type = IssueType.FATAL_ERROR,
                            title = "Prohibited Co-Parents (${trace.relationshipType})",
                            message = reason,
                            legalArticle = trace.legalArticle,
                            field = "parents"
                        )
                    )
                }
            } catch (_: Exception) {
            }
        }

        // 8. Historical Lifespan Overlap & 80-Year Birth-Gap Guard for Co-Parents
        val fatherBirthYr = extractYear(father.birthDate)
        val motherBirthYr = extractYear(mother.birthDate)
        val fatherDeathYr = if (!father.isLiving && father.deathDate.isNotBlank()) extractYear(father.deathDate) else null
        val motherDeathYr = if (!mother.isLiving && mother.deathDate.isNotBlank()) extractYear(mother.deathDate) else null

        if (fatherDeathYr != null && motherBirthYr != null && fatherDeathYr - motherBirthYr < 12) {
            val detail = if (fatherDeathYr < motherBirthYr) {
                "${father.firstName} ${father.lastName} passed away in $fatherDeathYr, which is ${motherBirthYr - fatherDeathYr} year(s) before ${mother.firstName} ${mother.lastName} was born in $motherBirthYr."
            } else {
                "${mother.firstName} ${mother.lastName} (born $motherBirthYr) was only ${fatherDeathYr - motherBirthYr} year(s) old when ${father.firstName} ${father.lastName} passed away in $fatherDeathYr."
            }
            issues.add(
                LinkIssue(
                    type = IssueType.FATAL_ERROR,
                    title = "Chronological Lifespan Conflict (Co-Parents)",
                    message = "Cannot register ${father.firstName} and ${mother.firstName} as biological co-parents: $detail",
                    legalArticle = "Biological & Chronological Lifespan Feasibility",
                    field = "parents"
                )
            )
            return ValidationResult(issues)
        }

        if (motherDeathYr != null && fatherBirthYr != null && motherDeathYr - fatherBirthYr < 12) {
            val detail = if (motherDeathYr < fatherBirthYr) {
                "${mother.firstName} ${mother.lastName} passed away in $motherDeathYr, which is ${fatherBirthYr - motherDeathYr} year(s) before ${father.firstName} ${father.lastName} was born in $fatherBirthYr."
            } else {
                "${father.firstName} ${father.lastName} (born $fatherBirthYr) was only ${motherDeathYr - fatherBirthYr} year(s) old when ${mother.firstName} ${mother.lastName} passed away in $motherDeathYr."
            }
            issues.add(
                LinkIssue(
                    type = IssueType.FATAL_ERROR,
                    title = "Chronological Lifespan Conflict (Co-Parents)",
                    message = "Cannot register ${father.firstName} and ${mother.firstName} as biological co-parents: $detail",
                    legalArticle = "Biological & Chronological Lifespan Feasibility",
                    field = "parents"
                )
            )
            return ValidationResult(issues)
        }

        if (fatherBirthYr != null && motherBirthYr != null) {
            val birthYearGap = kotlin.math.abs(fatherBirthYr - motherBirthYr)
            if (birthYearGap > MarriageValidationEngine.MAX_SPOUSE_BIRTH_YEAR_GAP) {
                issues.add(
                    LinkIssue(
                        type = IssueType.FATAL_ERROR,
                        title = "Historical Birth-Year Conflict (Co-Parents)",
                        message = "Cannot register ${father.firstName} ${father.lastName} (born $fatherBirthYr) and ${mother.firstName} ${mother.lastName} (born $motherBirthYr) as co-parents: their birth years are $birthYearGap years apart (exceeding the ${MarriageValidationEngine.MAX_SPOUSE_BIRTH_YEAR_GAP}-year human generation span).",
                        legalArticle = "Genealogical Lifespan Feasibility (Maximum 80-Year Birth Span)",
                        field = "parents"
                    )
                )
                return ValidationResult(issues)
            }
        }

        return ValidationResult(issues)
    }

    /**
     * Policy 1 Eligibility Gate: Returns true ONLY when every blocking error is a
     * Prohibited Co-Parents genealogical conflict (Article 37 / 38), so real-world
     * consanguineous parentage can be recorded via explicit user confirmation without marriage.
     * Always false for self-links, same-person co-parents, chronological impossibilities,
     * inverted parents, or missing parent errors.
     */
    fun isConsanguineousCoParentOverrideEligible(result: ValidationResult): Boolean {
        val errors = result.errors
        if (errors.isEmpty()) return false
        return errors.all { issue ->
            issue.field == "parents" &&
                issue.title.contains("Prohibited Co-Parents", ignoreCase = true) &&
                !issue.title.contains("Same Individual", ignoreCase = true)
        }
    }

    /**
     * Resolves a concise, plain-English relationship label between two biological co-parents
     * (e.g., "Grandfather & Granddaughter", "Uncle & Niece", "Full Siblings", "First Cousins").
     */
    fun resolveConsanguineousRelationshipSummary(
        father: Person,
        mother: Person,
        allPersons: List<Person>,
        fallbackTitle: String = ""
    ): String {
        val traced = runCatching {
            val map = allPersons.associateBy { it.id.trim() }.toMutableMap()
            if (father.id.isNotBlank()) map[father.id.trim()] = father
            if (mother.id.isNotBlank()) map[mother.id.trim()] = mother
            bloodlineTracer.trace(father.id.trim(), mother.id.trim(), map).relationshipType
        }.getOrDefault("")
        val cleanedFallback = fallbackTitle
            .removePrefix("Prohibited Co-Parents")
            .trim(' ', '(', ')', '-', '·')
        return traced.ifBlank { cleanedFallback }.ifBlank { "Close Family Relatives" }
    }

    /**
     * Returns true when [father] and [mother] share biological blood (true Pedigree Collapse),
     * vs. false for 0%-blood legal policy bars (e.g., step-parent/step-child under Art. 38(2)).
     */
    fun areCoParentsBloodRelated(
        father: Person,
        mother: Person,
        allPersons: List<Person>
    ): Boolean {
        if (isSameId(father.id, mother.id)) return false
        return runCatching {
            val map = allPersons.associateBy { it.id.trim() }.toMutableMap()
            if (father.id.isNotBlank()) map[father.id.trim()] = father
            if (mother.id.isNotBlank()) map[mother.id.trim()] = mother
            bloodlineTracer.trace(father.id.trim(), mother.id.trim(), map).isBiologicalBloodRelated
        }.getOrDefault(false)
    }

    /**
     * Plain-English confirmation message explaining Philippine family law vs. real-world biological
     * truth when a user records a real biological child of closely related / legally unacceptable co-parents.
     */
    fun buildPlainEnglishConsanguineousParentagePrompt(
        father: Person,
        mother: Person,
        relationshipSummary: String,
        isBloodRelated: Boolean = true
    ): String {
        val fName = "${father.firstName} ${father.lastName}".trim().ifEmpty { "Selected Father" }
        val mName = "${mother.firstName} ${mother.lastName}".trim().ifEmpty { "Selected Mother" }
        val cleanSummary = relationshipSummary.trim().ifEmpty { "close family relatives" }
        val tagName = if (isBloodRelated) "PEDIGREE COLLAPSE" else "NON-MARITAL"
        return "$fName and $mName are already recorded as close relatives ($cleanSummary).\n\n" +
            "Legally Unacceptable Union: Under Articles 37 & 38 of the Family Code of the Philippines, marriage between them is strictly prohibited and will NOT be created.\n\n" +
            "Real-World Family Tree Accuracy: If a real biological child was born from this union, KinTrace still allows you to record the child so ancestry and bloodline percentages remain true.\n\n" +
            "If you confirm, this child will be tagged as Legally Unacceptable ($tagName) and linked to both biological parents with double solid red lines (══) and no marriage link."
    }

    private fun isTraceProhibitedCoParents(
        father: Person,
        mother: Person,
        allPersons: List<Person>,
        trace: TraceResult?
    ): Boolean {
        if (trace == null) return false
        val isLinealBlood = trace.isBiologicalBloodRelated &&
            trace.relationshipCategory.equals("Lineal", ignoreCase = true)
        val isWithinFourthDegree = trace.isBiologicalBloodRelated && trace.degreeOfConsanguinity in 1..4
        if (isLinealBlood || isWithinFourthDegree) return true
        val isActualMutualSpouses = areSpouses(father.id, mother.id, allPersons) ||
            (trace.relationshipCategory.contains("Marital", ignoreCase = true) &&
                trace.relationshipType.contains("Spouse", ignoreCase = true))
        val isCoParentOnly = !trace.isMarriageProhibited &&
            (trace.relationshipCategory.contains("Co-Parent", ignoreCase = true) ||
                (!trace.isBiologicalBloodRelated && trace.sharedDescendants.isNotEmpty()))
        return !isActualMutualSpouses && !isCoParentOnly && trace.isMarriageProhibited
    }

    /**
     * Ultra-fast O(1)-amortized upward biological blood check between two parents:
     * returns `true` iff [father] and [mother] are lineal biological relatives (any depth)
     * or collateral blood relatives within the 4th civil degree (Art. 37 / Art. 38(1)).
     */
    private fun collectBioAncestorDistances(
        start: Person,
        personMap: Map<String, Person>,
        maxDepth: Int = 8
    ): Map<String, Int> {
        val dist = HashMap<String, Int>(16)
        val startKey = start.id.trim().lowercase()
        dist[startKey] = 0
        val queue = ArrayDeque<Pair<Person, Int>>()
        queue.add(start to 0)
        while (queue.isNotEmpty()) {
            val (cur, d) = queue.removeFirst()
            if (d >= maxDepth) continue
            val fId = cur.effectiveBiologicalFatherId()
            if (!fId.isNullOrBlank()) {
                val fKey = fId.trim().lowercase()
                if (!dist.containsKey(fKey)) {
                    dist[fKey] = d + 1
                    val pObj = personMap[fId] ?: personMap[fId.trim()]
                    if (pObj != null) queue.add(pObj to (d + 1))
                }
            }
            val mId = cur.effectiveBiologicalMotherId()
            if (!mId.isNullOrBlank()) {
                val mKey = mId.trim().lowercase()
                if (!dist.containsKey(mKey)) {
                    dist[mKey] = d + 1
                    val pObj = personMap[mId] ?: personMap[mId.trim()]
                    if (pObj != null) queue.add(pObj to (d + 1))
                }
            }
        }
        return dist
    }

    private fun hasProhibitedBloodRelationshipFast(
        father: Person,
        mother: Person,
        personMap: Map<String, Person>
    ): Boolean {
        val fAnc = collectBioAncestorDistances(father, personMap)
        val mAnc = collectBioAncestorDistances(mother, personMap)
        val fKey = father.id.trim().lowercase()
        val mKey = mother.id.trim().lowercase()
        if (fAnc.containsKey(mKey) || mAnc.containsKey(fKey)) return true // Lineal blood (any depth)
        for ((ancKey, dF) in fAnc) {
            val dM = mAnc[ancKey] ?: continue
            if (dF + dM in 1..4) return true // ≤4th civil degree collateral blood
        }
        return false
    }

    /**
     * Live single source of truth: returns true whenever [child]'s two biological parents are
     * CURRENTLY prohibited co-parents under Articles 37 & 38 (either lineal/≤4th-degree blood
     * relatives OR legally barred step/lineal-in-law/adoptive relatives) — evaluated dynamically
     * from the live family graph rather than relying solely on a cached `isVerifiedConsanguineousBirth` flag.
     *
     * Fast-pathed for normal 0%-blood married couples so 100+ member trees render in < 2ms with zero ANR.
     */
    fun isActivelyProhibitedBirth(
        child: Person,
        personMap: Map<String, Person>,
        snapshot: BloodlineStateEngine.BloodlineGraphSnapshot? = null
    ): Boolean {
        val fId = child.effectiveBiologicalFatherId() ?: return false
        val mId = child.effectiveBiologicalMotherId() ?: return false
        if (isSameId(fId, mId)) return false
        val father = personMap[fId] ?: personMap[fId.trim()] ?: personMap.values.firstOrNull { isSameId(it.id, fId) }
            ?: return false
        val mother = personMap[mId] ?: personMap[mId.trim()] ?: personMap.values.firstOrNull { isSameId(it.id, mId) }
            ?: return false

        // 1. Instant O(1) biological blood check (catches ALL Art. 37 / Art. 38(1) Pedigree Collapse pairs!)
        if (hasProhibitedBloodRelationshipFast(father, mother, personMap)) {
            return true
        }

        // 2. Instant O(1) married-couple short-circuit: mutually married 0%-blood spouses are NEVER
        //    prohibited unmarried affinity/step co-parents!
        val isDirectlyMarried = father.hasSpouseId(mother.id) || mother.hasSpouseId(father.id)
        if (isDirectlyMarried) {
            return false
        }

        // 3. Unmarried 0%-blood co-parent pair (rare: typically 0–3 pairs per tree) — evaluate Art. 38(2)-(8)
        val allPersons = personMap.values.distinctBy { it.id.trim().lowercase() }
        val coCheck = validateCoParents(father, mother, allPersons, skipDeepTraces = true)
        if (!coCheck.isValid && isConsanguineousCoParentOverrideEligible(coCheck)) {
            return true
        }
        val trace = runCatching {
            bloodlineTracer.trace(father.id.trim(), mother.id.trim(), personMap, prebuiltSnapshot = snapshot)
        }.getOrNull()
        return isTraceProhibitedCoParents(father, mother, allPersons, trace)
    }

    /**
     * Authoritative single source of truth: returns true when [child] has biological parents who
     * CURRENTLY genuinely share prohibited blood (true genetic Pedigree Collapse: Grandparent+Grandchild,
     * Parent+Child, Uncle+Niece, Aunt+Nephew, Full/Half Siblings, 1st Cousins), vs. false for 0%-blood
     * Art. 38 affinity/step bars or parents who are no longer blood-related after an unlink.
     */
    fun isPedigreeCollapseBirth(
        child: Person,
        personMap: Map<String, Person>,
        snapshot: BloodlineStateEngine.BloodlineGraphSnapshot? = null
    ): Boolean {
        val fId = child.effectiveBiologicalFatherId() ?: return false
        val mId = child.effectiveBiologicalMotherId() ?: return false
        if (isSameId(fId, mId)) return false
        val father = personMap[fId] ?: personMap[fId.trim()] ?: personMap.values.firstOrNull { isSameId(it.id, fId) }
            ?: return false
        val mother = personMap[mId] ?: personMap[mId.trim()] ?: personMap.values.firstOrNull { isSameId(it.id, mId) }
            ?: return false
        return hasProhibitedBloodRelationshipFast(father, mother, personMap)
    }

    /**
     * Returns the standardized visual badge for an actively prohibited biological birth:
     * - `"PEDIGREE COLLAPSE"` when both biological parents CURRENTLY share prohibited blood.
     * - `"NON-MARITAL · ART. 38"` when parents are CURRENTLY legally barred (Art. 38 affinity/step/adoptive) with 0% shared blood.
     * - `null` for standard births (including previously flagged children whose parents are no longer related).
     */
    fun resolveProhibitedBirthBadgeLabel(
        child: Person,
        personMap: Map<String, Person>,
        snapshot: BloodlineStateEngine.BloodlineGraphSnapshot? = null
    ): String? {
        val fId = child.effectiveBiologicalFatherId() ?: return null
        val mId = child.effectiveBiologicalMotherId() ?: return null
        if (isSameId(fId, mId)) return null
        val father = personMap[fId] ?: personMap[fId.trim()] ?: personMap.values.firstOrNull { isSameId(it.id, fId) }
            ?: return null
        val mother = personMap[mId] ?: personMap[mId.trim()] ?: personMap.values.firstOrNull { isSameId(it.id, mId) }
            ?: return null
        if (hasProhibitedBloodRelationshipFast(father, mother, personMap)) {
            return "PEDIGREE COLLAPSE"
        }
        return if (isActivelyProhibitedBirth(child, personMap, snapshot)) {
            "NON-MARITAL"
        } else {
            null
        }
    }

    /**
     * Real-time reconciliation result for a single member whose `isVerifiedConsanguineousBirth` flag
     * drifted out of sync after an ancestor, parent, spouse, or member link was added or removed.
     */
    data class ConsanguineousBirthReconciliation(
        val child: Person,
        val shouldBeVerifiedConsanguineous: Boolean,
        val note: String
    )

    /**
     * Scans all members in a tree and computes the exact minimal list of children whose
     * `isVerifiedConsanguineousBirth` flag must be turned OFF (e.g., after unlinking Lorna from Carmella)
     * or turned ON (e.g., after linking Lorna under Carmella or Grace under Juan) in real time.
     */
    fun computeConsanguineousBirthReconciliations(
        allPersons: List<Person>
    ): List<ConsanguineousBirthReconciliation> {
        if (allPersons.isEmpty()) return emptyList()
        val deduped = allPersons.distinctBy { it.id.trim().lowercase() }
        val personMap = deduped.associateBy { it.id.trim() }
        val snapshot = runCatching { BloodlineStateEngine.BloodlineGraphSnapshot.fromPersonMap(personMap) }.getOrNull()
        val pairEvalCache = HashMap<String, Pair<Boolean, String>>()
        val changes = mutableListOf<ConsanguineousBirthReconciliation>()

        for (child in deduped) {
            val fId = child.effectiveBiologicalFatherId()
            val mId = child.effectiveBiologicalMotherId()
            val father = fId?.let { id -> personMap[id] ?: deduped.firstOrNull { isSameId(it.id, id) } }
            val mother = mId?.let { id -> personMap[id] ?: deduped.firstOrNull { isSameId(it.id, id) } }

            if (father == null || mother == null || isSameId(father.id, mother.id)) {
                if (child.isVerifiedConsanguineousBirth || child.consanguineousParentageNote.isNotBlank()) {
                    changes.add(ConsanguineousBirthReconciliation(child, false, ""))
                }
                continue
            }

            val fKey = father.id.trim().lowercase()
            val mKey = mother.id.trim().lowercase()
            val pairKey = if (fKey <= mKey) "$fKey|$mKey" else "$mKey|$fKey"
            val (isCurrentlyProhibited, noteIfProhibited) = pairEvalCache.getOrPut(pairKey) {
                val trace = runCatching {
                    bloodlineTracer.trace(father.id.trim(), mother.id.trim(), personMap, prebuiltSnapshot = snapshot)
                }.getOrNull()
                val coCheck = validateCoParents(father, mother, deduped, skipDeepTraces = true)
                val fastProhibited = !coCheck.isValid && isConsanguineousCoParentOverrideEligible(coCheck)
                val traceProhibited = isTraceProhibitedCoParents(father, mother, deduped, trace)
                val prohibited = fastProhibited || traceProhibited
                if (!prohibited) {
                    false to ""
                } else {
                    val summary = resolveConsanguineousRelationshipSummary(
                        father = father,
                        mother = mother,
                        allPersons = deduped,
                        fallbackTitle = coCheck.errors.firstOrNull()?.title.orEmpty()
                    )
                    true to "Legally unacceptable union ($summary) — biological child confirmed without marriage"
                }
            }

            if (isCurrentlyProhibited) {
                if (!child.isVerifiedConsanguineousBirth) {
                    changes.add(ConsanguineousBirthReconciliation(child, true, noteIfProhibited))
                }
            } else {
                if (child.isVerifiedConsanguineousBirth || child.consanguineousParentageNote.isNotBlank()) {
                    changes.add(ConsanguineousBirthReconciliation(child, false, ""))
                }
            }
        }
        return changes
    }

    // ══════════════════════════════════════════════════════════════
    // PARENT-CHILD VALIDATION
    // ══════════════════════════════════════════════════════════════

    /**
     * Validates age feasibility, circular ancestry, and relationship constraints between parent and child.
     */
    fun validateParentChild(
        parent: Person,
        child: Person,
        role: String = "parent",
        allPersons: List<Person> = emptyList(),
        checkCoParents: Boolean = true,
        incomingRelationshipType: String? = null,
        allowConsanguineousParentageReview: Boolean = false
    ): ValidationResult {
        val issues = mutableListOf<LinkIssue>()

        // 1. Self-link check
        if (isSameId(parent.id, child.id)) {
            issues.add(
                LinkIssue(
                    type = IssueType.FATAL_ERROR,
                    title = "Self-Relationship Error",
                    message = "A person (${parent.firstName} ${parent.lastName}) cannot be their own $role.",
                    field = role
                )
            )
            return ValidationResult(issues)
        }

        // 1b. Strict Gender-to-Parent-Slot Enforcement
        val parentGenderNorm = parent.gender.trim().lowercase()
        val parentLabelForSlot = "${parent.firstName} ${parent.lastName}".trim().ifEmpty { "Selected parent" }
        if (role.equals("father", ignoreCase = true) && parentGenderNorm == "female") {
            issues.add(
                LinkIssue(
                    type = IssueType.FATAL_ERROR,
                    title = "Wrong Parent Slot for Gender",
                    message = "$parentLabelForSlot is listed as Female and cannot be saved in the Father slot. Choose the Mother slot instead, or update their gender first.",
                    field = role
                )
            )
            return ValidationResult(issues)
        }
        if (role.equals("mother", ignoreCase = true) && parentGenderNorm == "male") {
            issues.add(
                LinkIssue(
                    type = IssueType.FATAL_ERROR,
                    title = "Wrong Parent Slot for Gender",
                    message = "$parentLabelForSlot is listed as Male and cannot be saved in the Mother slot. Choose the Father slot instead, or update their gender first.",
                    field = role
                )
            )
            return ValidationResult(issues)
        }

        // 2. Inverted relationship check (child is already registered as parent of proposed parent)
        val isChildParentOfProposedParent = isSameId(child.id, parent.fatherId) || isSameId(child.id, parent.motherId) ||
                allPersons.any { isSameId(it.id, parent.id) && (isSameId(it.fatherId, child.id) || isSameId(it.motherId, child.id)) }
        if (isChildParentOfProposedParent) {
            issues.add(
                LinkIssue(
                    type = IssueType.FATAL_ERROR,
                    title = "Impossible Inverted Parent-Child Relationship",
                    message = "Cannot link ${parent.firstName} as $role: ${child.firstName} is already registered as the parent of ${parent.firstName}.",
                    field = role
                )
            )
            return ValidationResult(issues)
        }

        val isFatherRole = when {
            role.equals("father", ignoreCase = true) -> true
            role.equals("mother", ignoreCase = true) -> false
            else -> parent.gender.equals("male", ignoreCase = true)
        }
        val effectiveRelType = incomingRelationshipType?.trim()?.takeIf { it.isNotEmpty() }
            ?: if (isFatherRole) {
                child.fatherRelationshipType.ifBlank { "Biological" }
            } else {
                child.motherRelationshipType.ifBlank { "Biological" }
            }
        val isBiologicalLink = effectiveRelType.equals("Biological", ignoreCase = true)
        val isAdoptiveLink = effectiveRelType.equals("Adoptive", ignoreCase = true) ||
            effectiveRelType.equals("Adopted", ignoreCase = true)
        val isStepLink = effectiveRelType.equals("Step", ignoreCase = true)

        // 2b. Two Parents Cap Check (Biological slots only — Dual Adoption uses dedicated adoptive slots up to 4 parents)
        val existingFather = findPersonInList(child.fatherId, allPersons)
        val existingMother = findPersonInList(child.motherId, allPersons)
        val isAlreadyChildOfProposedParent = (existingFather != null && isSameId(existingFather.id, parent.id)) ||
                (existingMother != null && isSameId(existingMother.id, parent.id)) ||
                (isAdoptiveLink && (isSameId(child.adoptiveFatherId, parent.id) || isSameId(child.adoptiveMotherId, parent.id)))

        val parentDisplayName = "${parent.firstName} ${parent.lastName}".trim().ifEmpty { "the selected parent" }
        val childDisplayName = "${child.firstName} ${child.lastName}".trim().ifEmpty { "The selected person" }

        if (!isAlreadyChildOfProposedParent && isBiologicalLink && existingFather != null && existingMother != null) {
            val fatherName = "${existingFather.firstName} ${existingFather.lastName}".trim().ifEmpty { "Father" }
            val motherName = "${existingMother.firstName} ${existingMother.lastName}".trim().ifEmpty { "Mother" }
            issues.add(
                LinkIssue(
                    type = IssueType.FATAL_ERROR,
                    title = "Cannot Add Child: Already Has Two Parents",
                    message = "It’s not possible to add $childDisplayName as a child of $parentDisplayName.\n\n" +
                            "$childDisplayName already has parents defined in this family tree: $fatherName and $motherName.\n\n" +
                            "A person who already has two parents cannot be added as another member’s child (use Legal Adoption instead if adding adoptive parents).",
                    legalArticle = "Biological Parentage Rule (Two Birth Parents Maximum)",
                    field = role
                )
            )
        }

        // 2c. Same-Role Biological Parent Slot Already Occupied Check
        val conflictingParent = if (isFatherRole) existingFather else existingMother
        if (!isAlreadyChildOfProposedParent && isBiologicalLink && conflictingParent != null && !isSameId(conflictingParent.id, parent.id)) {
            val roleName = if (isFatherRole) "father" else "mother"
            val existingParentName = "${conflictingParent.firstName} ${conflictingParent.lastName}".trim().ifEmpty { "Existing $roleName" }
            issues.add(
                LinkIssue(
                    type = IssueType.FATAL_ERROR,
                    title = "Parent Slot Already Occupied",
                    message = "It’s not possible to add $childDisplayName as a child of $parentDisplayName.\n\n" +
                            "$childDisplayName already has a $roleName defined in this family tree: $existingParentName.\n\n" +
                            "A person cannot have more than one biological $roleName.",
                    legalArticle = "Biological Parentage Rule (Single Biological Slot)",
                    field = role
                )
            )
        }

        // Dual Adoption priority: ALL legal adoptive links route through the single RA 11642 adoptive validator
        // (even when the biological slot is blank or re-validating a legacy adoptive link, so 25+ age, 16-yr gap /
        // step-parent waiver, and cycle safety apply uniformly without loopholes).
        if (isAdoptiveLink) {
            val adoptSlotResult = validateAdoptiveParentSlot(
                adopter = parent,
                child = child,
                role = if (isFatherRole) "adoptive father" else "adoptive mother",
                allPersons = allPersons
            )
            if (!adoptSlotResult.isValid) {
                issues.addAll(adoptSlotResult.errors)
                return ValidationResult(issues)
            }
            return ValidationResult(issues)
        }

        // 2d. Co-Parent Compatibility with Child's Existing Other Parent
        val otherParent = if (isFatherRole) existingMother else existingFather
        if (checkCoParents && isBiologicalLink && !child.isVerifiedConsanguineousBirth && otherParent != null && !isSameId(otherParent.id, parent.id)) {
            val f = if (isFatherRole) parent else otherParent
            val m = if (isFatherRole) otherParent else parent
            val coParentCheck = validateCoParents(f, m, allPersons)
            if (!coParentCheck.isValid) {
                issues.addAll(coParentCheck.errors)
            }
        }

        // 3. Spouse check (cannot be parent to own spouse)
        if (parent.hasSpouseId(child.id) || child.hasSpouseId(parent.id)) {
            issues.add(
                LinkIssue(
                    type = IssueType.FATAL_ERROR,
                    title = "Prohibited Parent-Child Link (Spouse)",
                    message = "Cannot link ${parent.firstName} as $role: ${parent.firstName} and ${child.firstName} are registered as spouses. A spouse cannot be the parent of their own spouse.",
                    field = role
                )
            )
        }

        val skipConsanguineousOverlapChecks = child.isVerifiedConsanguineousBirth || allowConsanguineousParentageReview

        // 4. Sibling check (biological parents only — relative adoption uses adoptive slots, and confirmed
        // Policy 1 Parent+Child births like Father+Daughter->Child cause mother and child to share the same
        // fatherId, so skip only when explicitly verified/under consanguineous parentage review).
        if (isBiologicalLink && !skipConsanguineousOverlapChecks && isSiblingOf(parent, child, allPersons)) {
            issues.add(
                LinkIssue(
                    type = IssueType.FATAL_ERROR,
                    title = "Prohibited Parent-Child Link (Sibling)",
                    message = "${parent.firstName} and ${child.firstName} are registered as siblings. A sibling cannot be registered as a biological parent of their own sibling.",
                    field = role
                )
            )
        }

        // 5. Circular ancestry check (checks combined biological + adoptive graph so no cycles can form)
        val personMap = normalizePersonMap(allPersons)
        if (parent.id.isNotBlank()) personMap[parent.id.trim().lowercase()] = parent
        if (child.id.isNotBlank()) personMap[child.id.trim().lowercase()] = child

        if (parent.id.isNotBlank() && child.id.isNotBlank() && isAncestorInCombinedGraph(child.id, parent.id, personMap)) {
            issues.add(
                LinkIssue(
                    type = IssueType.FATAL_ERROR,
                    title = "Circular Ancestry Loop",
                    message = "Cannot link ${parent.firstName} as $role: ${child.firstName} is already an ancestor of ${parent.firstName}.",
                    field = role
                )
            )
        }

        // 5a. MarriageValidationEngine check (Rule 8: Son/Daughter-in-Law as biological child; Rule 7: Cycles; Rule 5: Spouse-Parent)
        val pId = if (parent.id.isNotBlank()) parent.id.trim() else "temp_parent"
        val cId = if (child.id.isNotBlank()) child.id.trim() else "temp_child"
        val validationMap = allPersons.associateBy { it.id.trim() }.toMutableMap()
        validationMap[pId] = parent.copy(id = pId)
        validationMap[cId] = child.copy(id = cId)

        val mveParentChildResult = marriageValidationEngine.validateParentChildConnection(
            parentId = pId,
            childId = cId,
            relationshipType = effectiveRelType,
            personMap = validationMap
        )
        if (!mveParentChildResult.isAllowed) {
            issues.add(
                LinkIssue(
                    type = IssueType.FATAL_ERROR,
                    title = "Prohibited Parent Link (${mveParentChildResult.relationshipType})",
                    message = mveParentChildResult.reason,
                    legalArticle = mveParentChildResult.legalBasis,
                    field = role
                )
            )
        }

        // 5b. Grandparent / Generational Leap Check (biological parentage only; relative adoption such as Lola adopting grandchild is permitted)
        val isParentOfExistingFather = existingFather != null && (
            isSameId(parent.id, existingFather.fatherId) || 
            isSameId(parent.id, existingFather.motherId) || 
            isAncestorOf(parent.id, existingFather.id, personMap)
        )
        val isParentOfExistingMother = existingMother != null && (
            isSameId(parent.id, existingMother.fatherId) || 
            isSameId(parent.id, existingMother.motherId) || 
            isAncestorOf(parent.id, existingMother.id, personMap)
        )
        val isGrandparentThroughAnyChild = allPersons.any { intermediate ->
            (isSameId(intermediate.fatherId, parent.id) || isSameId(intermediate.motherId, parent.id)) &&
            (isSameId(child.fatherId, intermediate.id) || isSameId(child.motherId, intermediate.id))
        }
        val isExistingAncestor2ndDegree = isAncestorOf(parent.id, child.id, personMap) &&
                !isSameId(parent.id, child.fatherId) && !isSameId(parent.id, child.motherId)

        if (isBiologicalLink && !skipConsanguineousOverlapChecks && (isParentOfExistingFather || isParentOfExistingMother || isGrandparentThroughAnyChild || isExistingAncestor2ndDegree)) {
            val gpTerm = if (parent.gender.equals("Female", ignoreCase = true)) "biological grandmother" else if (parent.gender.equals("Male", ignoreCase = true)) "biological grandfather" else "grandparent"
            val relation = when {
                isParentOfExistingFather -> "the $gpTerm (parent of father ${existingFather?.firstName ?: "their father"})"
                isParentOfExistingMother -> "the $gpTerm (parent of mother ${existingMother?.firstName ?: "their mother"})"
                else -> "a $gpTerm / lineal ancestor"
            }
            issues.add(
                LinkIssue(
                    type = IssueType.FATAL_ERROR,
                    title = "Prohibited Parent Link (Grandparent / Generational Leap)",
                    message = "It’s not possible to add $childDisplayName as a child of $parentDisplayName.\n\n" +
                            "${parent.firstName} is already $relation of $childDisplayName.\n\n" +
                            "Under universal genealogical rules and Philippine Family Law (Article 37), a grandparent cannot be registered as the direct parent of their own grandchild.",
                    legalArticle = "Article 37 (1), Family Code of the Philippines",
                    field = role
                )
            )
        }

        // 5c. Collateral / Uncle-Aunt / Nephew-Niece / Cousin Parent Prohibition Check (Article 38(1))
        // Applies strictly to biological parentage; relative adoption uses adoptive slots and confirmed
        // consanguineous births (Policy 1) pass through the explicit "Close Family Parents Detected" confirmation.
        if (isBiologicalLink && !skipConsanguineousOverlapChecks) {
            val isFatherBrotherOfParent = existingFather != null && isSiblingOf(parent, existingFather, allPersons)
            val isMotherSisterOfParent = existingMother != null && isSiblingOf(parent, existingMother, allPersons)

            val isUncleThroughAnySibling = !isAlreadyChildOfProposedParent && allPersons.any { sibling ->
                !isSameId(sibling.id, child.id) &&
                !isSameId(sibling.fatherId, parent.id) &&
                !isSameId(sibling.motherId, parent.id) &&
                (
                    (existingFather != null && !isSameId(existingFather.id, parent.id) && isSameId(sibling.fatherId, existingFather.id)) ||
                    (existingMother != null && !isSameId(existingMother.id, parent.id) && isSameId(sibling.motherId, existingMother.id))
                ) &&
                (
                    (sibling.fatherId != null && isSiblingOf(parent, personMap[sibling.fatherId.trim().lowercase()] ?: Person(), allPersons)) ||
                    (sibling.motherId != null && isSiblingOf(parent, personMap[sibling.motherId.trim().lowercase()] ?: Person(), allPersons))
                )
            }

            val parentFatherObj = findPersonInList(parent.fatherId, allPersons)
            val parentMotherObj = findPersonInList(parent.motherId, allPersons)
            val isChildSiblingOfParentsParent = (parentFatherObj != null && isSiblingOf(child, parentFatherObj, allPersons)) ||
                (parentMotherObj != null && isSiblingOf(child, parentMotherObj, allPersons))

            var traceResultForCollateral: com.example.btproject2.models.TraceResult? = null
            if (!isAlreadyChildOfProposedParent && parent.id.isNotBlank() && child.id.isNotBlank()) {
                try {
                    val trace = bloodlineTracer.trace(pId, cId, validationMap)
                    if (trace.isRelated) {
                        traceResultForCollateral = trace
                    }
                } catch (_: Exception) {}
            }

            val isBioCollateralTrace = traceResultForCollateral != null &&
                traceResultForCollateral.isBiologicalBloodRelated &&
                traceResultForCollateral.degreeOfConsanguinity in 1..4

            val isCollateralUncleAuntViaTrace = isBioCollateralTrace &&
                (traceResultForCollateral!!.relationshipType.contains("Uncle", ignoreCase = true) ||
                    traceResultForCollateral.relationshipType.contains("Aunt", ignoreCase = true)) &&
                traceResultForCollateral.distanceA <= traceResultForCollateral.distanceB

            val isReverseNephewNieceParentage = isChildSiblingOfParentsParent || (
                isBioCollateralTrace &&
                    (traceResultForCollateral!!.relationshipType.contains("Uncle", ignoreCase = true) ||
                        traceResultForCollateral.relationshipType.contains("Aunt", ignoreCase = true)) &&
                    traceResultForCollateral.distanceA > traceResultForCollateral.distanceB
                )

            val isCollateralCousinParentage = isBioCollateralTrace &&
                traceResultForCollateral!!.relationshipCategory.equals("Collateral", ignoreCase = true) &&
                traceResultForCollateral.degreeOfConsanguinity in 2..4 &&
                !isCollateralUncleAuntViaTrace && !isReverseNephewNieceParentage &&
                !isSiblingOf(parent, child, allPersons)

            if (isReverseNephewNieceParentage) {
                val parentRoleWord = if (parent.gender.equals("Female", ignoreCase = true)) "niece" else "nephew"
                val childRoleWord = if (child.gender.equals("Female", ignoreCase = true)) "aunt" else "uncle"
                val sharedParentObj = when {
                    parentFatherObj != null && isSiblingOf(child, parentFatherObj, allPersons) -> parentFatherObj
                    parentMotherObj != null && isSiblingOf(child, parentMotherObj, allPersons) -> parentMotherObj
                    else -> null
                }
                val siblingContext = sharedParentObj?.let { " (sibling of ${parent.firstName}'s parent ${it.firstName} ${it.lastName})".trimEnd() } ?: ""

                issues.add(
                    LinkIssue(
                        type = IssueType.FATAL_ERROR,
                        title = "Prohibited Parent Link (Nephew/Niece to Aunt/Uncle)",
                        message = "It’s not possible to add $childDisplayName as a child of $parentDisplayName.\n\n" +
                                "$parentDisplayName is the biological $parentRoleWord of $childDisplayName, meaning $childDisplayName is already ${parent.firstName}'s biological $childRoleWord$siblingContext.\n\n" +
                                "Even when a nephew or niece is older in years than a young aunt or uncle, generational steps in the family tree cannot be reversed. Under Philippine Family Law (Article 38), a $parentRoleWord cannot be registered as the parent of their own $childRoleWord.",
                        legalArticle = "Article 38 (1), Family Code of the Philippines",
                        field = role
                    )
                )
            } else if (isFatherBrotherOfParent || isMotherSisterOfParent || isUncleThroughAnySibling || isCollateralUncleAuntViaTrace) {
                val siblingPerson = when {
                    isFatherBrotherOfParent -> existingFather
                    isMotherSisterOfParent -> existingMother
                    else -> findPersonInList(child.fatherId ?: child.motherId, allPersons)
                }
                val siblingName = siblingPerson?.let { "${it.firstName} ${it.lastName}".trim() } ?: "the child's biological parent"
                val roleTitle = if (isFatherRole) "Uncle" else "Aunt"
                val roleWord = if (isFatherRole) "uncle" else "aunt"

                issues.add(
                    LinkIssue(
                        type = IssueType.FATAL_ERROR,
                        title = "Prohibited Parent Link ($roleTitle)",
                        message = "It’s not possible to add $childDisplayName as a child of $parentDisplayName.\n\n" +
                                "${parent.firstName} ${parent.lastName} is the biological $roleWord of $childDisplayName (sibling of $siblingName).\n\n" +
                                "Under universal genealogical rules and Philippine Family Law (Article 38), an $roleWord cannot be registered as the direct biological parent of their niece or nephew.",
                        legalArticle = "Article 38 (1), Family Code of the Philippines",
                        field = role
                    )
                )
            } else if (isCollateralCousinParentage) {
                val relLabel = traceResultForCollateral?.relationshipType ?: "Collateral Relative"
                issues.add(
                    LinkIssue(
                        type = IssueType.FATAL_ERROR,
                        title = "Prohibited Parent Link ($relLabel)",
                        message = "It’s not possible to add $childDisplayName as a biological child of $parentDisplayName.\n\n" +
                                "$parentDisplayName and $childDisplayName are already connected as $relLabel (${traceResultForCollateral?.degreeOfConsanguinity ?: 4}th Civil Degree).\n\n" +
                                "Under universal genealogical rules and Article 38(1) of the Family Code of the Philippines, close collateral blood relatives within the 4th civil degree cannot be linked as direct biological parent and child.",
                        legalArticle = "Article 38 (1), Family Code of the Philippines",
                        field = role
                    )
                )
            }
        }

        // 6. Direct & Multi-Generation Age Gap Checks
        val parentYear = extractYear(parent.birthDate)
        val childYear = extractYear(child.birthDate)
        val isNonBioAgeExempt = isAdoptiveLink || isStepLink

        if (parentYear != null && childYear != null) {
            val gap = childYear - parentYear

            if (gap < 0) {
                issues.add(
                    LinkIssue(
                        type = IssueType.FATAL_ERROR,
                        title = "Impossible Age Gap (Younger Parent)",
                        message = "Cannot assign ${parent.firstName} (born $parentYear) as $role of ${child.firstName} (born $childYear).\n\n" +
                                "${parent.firstName} is ${-gap} year(s) younger than the child. A parent cannot be younger than their child.",
                        field = role
                    )
                )
            } else if (gap == 0) {
                issues.add(
                    LinkIssue(
                        type = IssueType.FATAL_ERROR,
                        title = "Impossible Age Gap (Same Year)",
                        message = "Cannot assign ${parent.firstName} as $role of ${child.firstName}.\n\n" +
                                "Both were born in $parentYear. A parent cannot be born in the exact same year as their child.",
                        field = role
                    )
                )
            } else if (gap < 12) {
                if (!isNonBioAgeExempt) {
                    issues.add(
                        LinkIssue(
                            type = IssueType.FATAL_ERROR,
                            title = "Biologically Impossible Age Gap",
                            message = "Cannot assign ${parent.firstName} (born $parentYear) as $role of ${child.firstName} (born $childYear).\n\n" +
                                    "The parent would be only $gap year(s) old at childbirth. The minimum biological age for human reproduction is 12 years.",
                            field = role
                        )
                    )
                }
            } else if (!isNonBioAgeExempt && gap < 15) {
                issues.add(
                    LinkIssue(
                        type = IssueType.WARNING,
                        title = "Unusually Young Parent Warning",
                        message = "${parent.firstName} was only $gap years old at childbirth.",
                        field = role
                    )
                )
            } else if (!isNonBioAgeExempt && gap > 65) {
                issues.add(
                    LinkIssue(
                        type = IssueType.WARNING,
                        title = "Unusually Large Age Gap",
                        message = "Large age gap of $gap years between parent ${parent.firstName} and child ${child.firstName}.",
                        field = role
                    )
                )
            }
        }

        // 6b. Multi-Generation Ancestor-Descendant Age Feasibility Guard
        issues.addAll(
            validateMultiGenerationAgeFeasibility(
                parent = parent,
                child = child,
                role = role,
                isAdoptiveLink = isNonBioAgeExempt,
                allPersons = allPersons
            )
        )

        // 7. Death date feasibility
        if (isNonBioAgeExempt) {
            val nonBioRole = if (isStepLink) {
                if (isFatherRole) "step-father" else "step-mother"
            } else {
                role
            }
            val adoptDeath = validateAdoptiveParentDeathChronology(parent, child, nonBioRole)
            if (!adoptDeath.isAllowed) {
                issues.add(
                    LinkIssue(
                        type = IssueType.FATAL_ERROR,
                        title = if (isStepLink) "Deceased Step-Parent Conflict" else "Deceased Adoptive Parent Conflict",
                        message = adoptDeath.message,
                        legalArticle = if (isStepLink) {
                            "Chronological Feasibility & Family Code of the Philippines"
                        } else {
                            "RA 11642 (Domestic Administrative Adoption Act) & Chronological Feasibility"
                        },
                        field = role
                    )
                )
            }
        } else {
            val deathChrono = validateParentDeathChronology(parent, child, role)
            if (!deathChrono.isAllowed) {
                issues.add(
                    LinkIssue(
                        type = IssueType.FATAL_ERROR,
                        title = "Incompatible Passing Date (Parent Passed Before Birth)",
                        message = deathChrono.message,
                        legalArticle = "Chronological Feasibility & Family Code of the Philippines",
                        field = role
                    )
                )
            } else if (deathChrono.isPosthumousWarning) {
                issues.add(
                    LinkIssue(
                        type = IssueType.WARNING,
                        title = "Posthumous Birth Timeline Gap",
                        message = deathChrono.message,
                        legalArticle = "Articles 168–169, Family Code of the Philippines",
                        field = role
                    )
                )
            }
        }

        return ValidationResult(issues)
    }

    /**
     * Enforces 0-day death chronology for adoptive/step parents: an adoptive or step parent cannot have passed away before the child's birth.
     */
    fun validateAdoptiveParentDeathChronology(
        adopter: Person,
        child: Person,
        role: String = "adoptive parent"
    ): ParentDeathChronologyResult {
        if (adopter.isLiving || adopter.deathDate.isBlank() || child.birthDate.isBlank()) {
            return ParentDeathChronologyResult(isAllowed = true)
        }
        val cmp = compareDatesChronologically(adopter.deathDate, child.birthDate)
        if (cmp != null && cmp < 0) {
            val slotLabel = role.lowercase().replaceFirstChar { it.uppercase() }
            val actionClause = if (role.contains("step", ignoreCase = true)) {
                "A step-parent cannot be linked to a child born after their passing."
            } else {
                "An adoptive parent cannot adopt a child born after their passing."
            }
            return ParentDeathChronologyResult(
                isAllowed = false,
                message = "$slotLabel ${adopter.firstName} ${adopter.lastName} passed away (${adopter.deathDate}) before ${child.firstName} was born (${child.birthDate}). $actionClause"
            )
        }
        return ParentDeathChronologyResult(isAllowed = true)
    }

    /**
     * Validates an explicit dual adoptive parent slot (`adoptiveFatherId` or `adoptiveMotherId`) through the
     * unified [RelativeAdoptionRuleEngine] (RA 11642 Sec. 21(a): 25+ adopter age, 16-year age gap waived only
     * for step-parent adoption, 4-parent cap, cross-slot duplicate prevention, gender/cycle/0-day death safety,
     * and optional mandatory joint-spouse verification under RA 11642 Sec. 21).
     */
    fun validateAdoptiveParentSlot(
        adopter: Person,
        child: Person,
        role: String = "adoptive father",
        allPersons: List<Person> = emptyList(),
        enforceJointSpouse: Boolean = false,
        checkSlotOccupancy: Boolean = false
    ): ValidationResult {
        val eval = RelativeAdoptionRuleEngine.evaluateAdoption(
            primaryAdopter = adopter,
            child = child,
            allPersons = allPersons,
            expectedRole = role,
            enforceJointSpouse = enforceJointSpouse,
            checkSlotOccupancy = checkSlotOccupancy
        )
        return ValidationResult(eval.blockingIssues)
    }

    /**
     * Returns all children that hold [personId] in an adoptive slot (`adoptiveFatherId`, `adoptiveMotherId`,
     * or legacy `fatherRelationshipType`/`motherRelationshipType == "Adoptive"`), paired with the slot label.
     * Used to enforce Guardrail 3 (gender lock on adoptive parents).
     */
    fun findAdoptiveChildrenLockingGender(personId: String, allPersons: List<Person>): List<Pair<Person, String>> {
        if (personId.isBlank()) return emptyList()
        return allPersons.mapNotNull { child ->
            when {
                isSameId(child.adoptiveFatherId, personId) -> child to "Adoptive Father"
                isSameId(child.adoptiveMotherId, personId) -> child to "Adoptive Mother"
                isSameId(child.fatherId, personId) && child.fatherRelationshipType.equals("Adoptive", ignoreCase = true) ->
                    child to "Adoptive Father"
                isSameId(child.motherId, personId) && child.motherRelationshipType.equals("Adoptive", ignoreCase = true) ->
                    child to "Adoptive Mother"
                else -> null
            }
        }
    }

    /**
     * Traverses both biological and adoptive parent edges to detect circular ancestry loops.
     */
    fun isAncestorInCombinedGraph(
        possibleAncestorId: String?,
        personId: String?,
        personMap: Map<String, Person>
    ): Boolean {
        if (possibleAncestorId.isNullOrBlank() || personId.isNullOrBlank()) return false
        val targetId = possibleAncestorId.trim().lowercase()
        val visited = mutableSetOf<String>()
        val queue = ArrayDeque<String>()
        queue.add(personId.trim().lowercase())
        while (queue.isNotEmpty()) {
            val currentId = queue.removeFirst()
            if (currentId == targetId && visited.isNotEmpty()) return true
            if (!visited.add(currentId)) continue
            val current = personMap[currentId] ?: personMap.values.find { isSameId(it.id, currentId) } ?: continue
            if (isSameId(current.id, possibleAncestorId) && currentId != personId.trim().lowercase()) return true
            current.allParentIds().forEach { pid ->
                queue.add(pid.trim().lowercase())
            }
        }
        return false
    }

    // ══════════════════════════════════════════════════════════════
    // SPOUSE VALIDATION
    // ══════════════════════════════════════════════════════════════

    /**
     * Validates whether [personA] and [spouse] can be linked as spouses/married couple.
     * Prevents incestuous marriages under Philippine Family Code Arts. 37 & 38.
     */
    fun validateSpouse(
        personA: Person,
        spouse: Person?,
        allPersons: List<Person>,
        marriageDate: String? = null
    ): ValidationResult {
        val issues = mutableListOf<LinkIssue>()
        if (spouse == null) return ValidationResult(issues)

        // 1. Self marriage
        if (isSameId(personA.id, spouse.id)) {
            issues.add(
                LinkIssue(
                    type = IssueType.FATAL_ERROR,
                    title = "Invalid Spouse",
                    message = "A person cannot marry themselves.",
                    field = "spouseId"
                )
            )
            return ValidationResult(issues)
        }

        val effectiveMDate = resolveEffectiveMarriageDateForSpouseProposal(
            subject = personA,
            candidate = spouse,
            explicitMarriageDate = marriageDate
        )
        issues.addAll(validateMarriageDeathChronology(personA, spouse, effectiveMDate).issues)

        val personMap = normalizePersonMap(allPersons)
        val aId = if (personA.id.isNotBlank()) personA.id.trim().lowercase() else "temp_a"
        val sId = if (spouse.id.isNotBlank()) spouse.id.trim().lowercase() else "temp_s"
        personMap[aId] = sanitizePersonForFreshSpouseProposal(personA, spouse.id, effectiveMDate).copy(id = aId)
        personMap[sId] = sanitizePersonForFreshSpouseProposal(spouse, personA.id, effectiveMDate).copy(id = sId)

        // Authoritative MarriageValidationEngine evaluation (Age, Gender, Active Spouse, Consanguinity, Affinity, Death Chronology)
        val mveSpouseResult = marriageValidationEngine.validateSpouseConnection(aId, sId, personMap)
        if (!mveSpouseResult.isAllowed) {
            val msgs = mveSpouseResult.failureMessages.ifEmpty { listOf(mveSpouseResult.reason) }
            for (msg in msgs) {
                issues.add(
                    LinkIssue(
                        type = IssueType.FATAL_ERROR,
                        title = "Prohibited Marriage (${mveSpouseResult.relationshipType})",
                        message = msg,
                        legalArticle = mveSpouseResult.legalBasis,
                        field = "spouseId"
                    )
                )
            }
            return ValidationResult(issues)
        }

        // Soft warning for large birth-year gap (41..80 years) if marriage is otherwise valid
        val birthYearA = extractYear(personA.birthDate)
        val birthYearB = extractYear(spouse.birthDate)
        if (birthYearA != null && birthYearB != null) {
            val gap = kotlin.math.abs(birthYearA - birthYearB)
            if (gap > 40) {
                issues.add(
                    LinkIssue(
                        type = IssueType.WARNING,
                        title = "Large Age Gap Between Spouses",
                        message = "Large birth-year gap of $gap years between spouses ${personA.firstName} (born $birthYearA) and ${spouse.firstName} (born $birthYearB).",
                        field = "spouseId"
                    )
                )
            }
        }

        return ValidationResult(issues)
    }

    // ══════════════════════════════════════════════════════════════
    // COMPREHENSIVE PERSON VALIDATION (For Add & Edit Member)
    // ══════════════════════════════════════════════════════════════

    fun validatePersonComprehensive(
        person: Person,
        allPersons: List<Person>,
        linkedChildren: List<Person> = emptyList(),
        linkedChildSelections: List<ChildLinkingEligibilityEngine.ChildLinkSelection> = emptyList()
    ): ValidationResult {
        val issues = mutableListOf<LinkIssue>()

        // Vital chronology & future-date sanity checks
        if (isDateInFuture(person.birthDate)) {
            issues.add(
                LinkIssue(
                    type = IssueType.FATAL_ERROR,
                    title = "Future Birthdate",
                    message = "Birthdate (${person.birthDate}) cannot be in the future.",
                    field = "birthDate"
                )
            )
        }
        if (!person.isLiving && isDateInFuture(person.deathDate)) {
            issues.add(
                LinkIssue(
                    type = IssueType.FATAL_ERROR,
                    title = "Future Date of Passing",
                    message = "Date of passing (${person.deathDate}) cannot be in the future.",
                    field = "deathDate"
                )
            )
        }
        if (!person.isLiving && person.birthDate.isNotBlank() && person.deathDate.isNotBlank()) {
            val cmp = compareDatesChronologically(person.deathDate, person.birthDate)
            if (cmp != null && cmp < 0) {
                issues.add(
                    LinkIssue(
                        type = IssueType.FATAL_ERROR,
                        title = "Invalid Date of Passing",
                        message = "Date of passing (${person.deathDate}) cannot be earlier than birthdate (${person.birthDate}).",
                        field = "deathDate"
                    )
                )
            }
        }
        if (person.isLiving && person.birthDate.isNotBlank()) {
            val age = calculateAgeYears(person.birthDate)
            if (age != null && age > 130) {
                val label = person.firstName.ifBlank { "Member" }
                issues.add(
                    LinkIssue(
                        type = IssueType.FATAL_ERROR,
                        title = "Biological Age Limit Exceeded",
                        message = "$label cannot still be marked Living at age $age (maximum 130 years). Please mark as Deceased or verify the birthdate.",
                        field = "isLiving"
                    )
                )
            }
        }

        val father = findPersonInList(person.fatherId, allPersons)
        val mother = findPersonInList(person.motherId, allPersons)
        val spouse = findPersonInList(person.spouseId, allPersons)

        // 0. Same person in Father & Mother slots (ALWAYS invalid, even on confirmed consanguineous births)
        if (!person.fatherId.isNullOrBlank() && !person.motherId.isNullOrBlank() &&
            isSameId(person.fatherId, person.motherId)
        ) {
            issues.add(
                LinkIssue(
                    type = IssueType.FATAL_ERROR,
                    title = "Duplicate Parent Link",
                    message = "The same person cannot be assigned as both father and mother.",
                    field = "parents"
                )
            )
        }

        // 0b. Dangling / nonexistent or self-referencing links when evaluating against tree members
        if (allPersons.isNotEmpty()) {
            if (!person.fatherId.isNullOrBlank() && father == null) {
                issues.add(
                    LinkIssue(
                        type = IssueType.FATAL_ERROR,
                        title = "Missing Father Reference",
                        message = "The selected father record no longer exists in this family tree. Clear or pick an existing member.",
                        field = "fatherId"
                    )
                )
            }
            if (!person.motherId.isNullOrBlank() && mother == null) {
                issues.add(
                    LinkIssue(
                        type = IssueType.FATAL_ERROR,
                        title = "Missing Mother Reference",
                        message = "The selected mother record no longer exists in this family tree. Clear or pick an existing member.",
                        field = "motherId"
                    )
                )
            }
            if (!person.spouseId.isNullOrBlank() && spouse == null) {
                issues.add(
                    LinkIssue(
                        type = IssueType.FATAL_ERROR,
                        title = "Missing Spouse Reference",
                        message = "The selected spouse record no longer exists in this family tree. Clear or pick an existing member.",
                        field = "spouseId"
                    )
                )
            }
            for (rawFormer in person.formerSpouseIds) {
                val cleanFormer = rawFormer.trim()
                if (cleanFormer.isEmpty()) continue
                if (isSameId(cleanFormer, person.id)) {
                    issues.add(
                        LinkIssue(
                            type = IssueType.FATAL_ERROR,
                            title = "Invalid Former Spouse Link",
                            message = "A member cannot be listed as their own former spouse.",
                            field = "formerSpouseIds"
                        )
                    )
                } else if (findPersonInList(cleanFormer, allPersons) == null) {
                    issues.add(
                        LinkIssue(
                            type = IssueType.FATAL_ERROR,
                            title = "Missing Former Spouse Reference",
                            message = "A former spouse record linked on this profile no longer exists in this family tree.",
                            field = "formerSpouseIds"
                        )
                    )
                }
            }
        }

        // 1. Co-parents validation (strictly for biological co-parents; never treat adoptive slots as biological co-parents)
        val bothBioCoParents = !person.fatherRelationshipType.equals("Adoptive", ignoreCase = true) &&
            !person.fatherRelationshipType.equals("Adopted", ignoreCase = true) &&
            !person.motherRelationshipType.equals("Adoptive", ignoreCase = true) &&
            !person.motherRelationshipType.equals("Adopted", ignoreCase = true)
        if (father != null && mother != null && bothBioCoParents && !person.isVerifiedConsanguineousBirth) {
            issues.addAll(validateCoParents(father, mother, allPersons).issues)
        }

        // 2. Parent-child validation for Father
        if (father != null) {
            issues.addAll(validateParentChild(father, person, "father", allPersons).issues)
        }

        // 3. Parent-child validation for Mother
        if (mother != null) {
            issues.addAll(validateParentChild(mother, person, "mother", allPersons).issues)
        }

        // 3b. Dual-Slot Adoptive Parent validation (Guardrail 2 + 3)
        val adoptiveFather = findPersonInList(person.adoptiveFatherId, allPersons)
        val adoptiveMother = findPersonInList(person.adoptiveMotherId, allPersons)
        if (!person.adoptiveFatherId.isNullOrBlank() && adoptiveFather == null && allPersons.isNotEmpty()) {
            issues.add(
                LinkIssue(
                    type = IssueType.FATAL_ERROR,
                    title = "Missing Adoptive Father Reference",
                    message = "The selected adoptive father record no longer exists in this family tree. Clear or pick an existing member.",
                    field = "adoptiveFatherId"
                )
            )
        } else if (adoptiveFather != null) {
            issues.addAll(validateAdoptiveParentSlot(adoptiveFather, person, "adoptive father", allPersons).issues)
        }
        if (!person.adoptiveMotherId.isNullOrBlank() && adoptiveMother == null && allPersons.isNotEmpty()) {
            issues.add(
                LinkIssue(
                    type = IssueType.FATAL_ERROR,
                    title = "Missing Adoptive Mother Reference",
                    message = "The selected adoptive mother record no longer exists in this family tree. Clear or pick an existing member.",
                    field = "adoptiveMotherId"
                )
            )
        } else if (adoptiveMother != null) {
            issues.addAll(validateAdoptiveParentSlot(adoptiveMother, person, "adoptive mother", allPersons).issues)
        }

        // 4. Spouse validation
        if (spouse != null) {
            issues.addAll(validateSpouse(person, spouse, allPersons, person.marriageDate).issues)
        }

        // 5. Linked Children validation (honors explicit Adoptive vs Biological relationship types!)
        val selectionsById = linkedChildSelections.associateBy { it.child.id.trim().lowercase() }
        val effectiveChildren = if (linkedChildSelections.isNotEmpty()) {
            linkedChildSelections.map { sel ->
                val base = linkedChildren.firstOrNull { isSameId(it.id, sel.child.id) } ?: sel.child
                base to sel.relationshipType.ifBlank { "Biological" }
            }
        } else {
            linkedChildren.map { child ->
                val key = child.id.trim().lowercase()
                val explicitType = selectionsById[key]?.relationshipType
                    ?: when {
                        person.id.isNotBlank() && child.hasAdoptiveParent(person.id) && !child.hasBiologicalParent(person.id) -> "Adoptive"
                        person.gender.equals("female", ignoreCase = true) -> child.motherRelationshipType.ifBlank { "Biological" }
                        else -> child.fatherRelationshipType.ifBlank { "Biological" }
                    }
                child to explicitType
            }
        }
        for ((child, relType) in effectiveChildren) {
            val isFemaleParent = person.gender.equals("female", ignoreCase = true)
            val isAdoptiveChild = relType.equals("Adoptive", ignoreCase = true) ||
                relType.equals("Adopted", ignoreCase = true)
            if (isAdoptiveChild) {
                val adoptEval = RelativeAdoptionRuleEngine.evaluateAdoption(
                    primaryAdopter = person,
                    child = child,
                    allPersons = allPersons,
                    expectedRole = if (isFemaleParent) "adoptive mother" else "adoptive father",
                    enforceJointSpouse = true,
                    checkSlotOccupancy = true
                )
                issues.addAll(adoptEval.blockingIssues)
            } else {
                val role = if (isFemaleParent) "mother" else "father"
                issues.addAll(
                    validateParentChild(
                        parent = person,
                        child = child,
                        role = role,
                        allPersons = allPersons,
                        incomingRelationshipType = "Biological"
                    ).issues
                )

                val otherParentId = if (isFemaleParent) child.effectiveBiologicalFatherId() else child.effectiveBiologicalMotherId()
                if (!otherParentId.isNullOrBlank() && !child.isVerifiedConsanguineousBirth) {
                    val otherParent = findPersonInList(otherParentId, allPersons)
                    if (otherParent != null) {
                        val f = if (isFemaleParent) otherParent else person
                        val m = if (isFemaleParent) person else otherParent
                        issues.addAll(validateCoParents(f, m, allPersons).issues)
                    }
                }
            }
        }

        // 6. Existing children check if editing an existing person
        if (person.id.isNotBlank()) {
            val existingChildren = allPersons.filter { isSameId(it.fatherId, person.id) || isSameId(it.motherId, person.id) }
            for (child in existingChildren) {
                if (effectiveChildren.none { isSameId(it.first.id, child.id) }) {
                    val isFemaleParent = person.gender.equals("female", ignoreCase = true)
                    val role = if (isFemaleParent) "mother" else "father"
                    val existingRelType = if (isFemaleParent) child.motherRelationshipType else child.fatherRelationshipType
                    val isLegacyAdoptive = existingRelType.equals("Adoptive", ignoreCase = true) ||
                        existingRelType.equals("Adopted", ignoreCase = true)
                    issues.addAll(validateParentChild(person, child, role, allPersons).issues)

                    val otherParentId = if (isFemaleParent) child.effectiveBiologicalFatherId() else child.effectiveBiologicalMotherId()
                    if (!isLegacyAdoptive && !otherParentId.isNullOrBlank() && !child.isVerifiedConsanguineousBirth) {
                        val otherParent = findPersonInList(otherParentId, allPersons)
                        if (otherParent != null) {
                            val f = if (isFemaleParent) otherParent else person
                            val m = if (isFemaleParent) person else otherParent
                            issues.addAll(validateCoParents(f, m, allPersons).issues)
                        }
                    }
                }
            }
        }

        // 7. Lineage role age validation (18+ requirement for Patriarch / Matriarch)
        issues.addAll(validateLineageRole(person).issues)

        // 8. Multi-generation ancestor/descendant age guard when editing a person's birth date
        // Ensures that even if a middle parent has no birth date recorded, editing a grandparent's or grandchild's
        // birth date cannot create a 3-year-old grandmother above a 27-year-old grandchild.
        issues.addAll(validatePersonMultiGenerationAgeConsistency(person, allPersons))

        return ValidationResult(issues.distinctBy { "${it.type}|${it.title}|${it.message}" })
    }

    /**
     * Multi-Generation Biological Age Feasibility Check (`12 * N` years minimum gap across `N >= 2` steps).
     * Walks upward through biological ancestors of [parent] and downward through biological descendants of [child]
     * so that even when an intermediate parent has no birth date recorded, an ancestor `N` steps above a descendant
     * must be born at least `12 * N` years earlier (or strictly earlier if an adoptive link is present).
     */
    fun validateMultiGenerationAgeFeasibility(
        parent: Person,
        child: Person,
        role: String,
        isAdoptiveLink: Boolean,
        allPersons: List<Person>
    ): List<LinkIssue> {
        val issues = mutableListOf<LinkIssue>()
        val personMap = normalizePersonMap(allPersons)
        if (parent.id.isNotBlank()) personMap[parent.id.trim().lowercase()] = parent
        if (child.id.isNotBlank()) personMap[child.id.trim().lowercase()] = child

        // Collect ancestors of parent:Pair(Person, stepsAboveParent, hasAdoptiveStep)
        val ancestors = collectAncestorsWithDepth(parent, personMap, maxDepth = 5)
        // Collect descendants of child:Pair(Person, stepsBelowChild, hasAdoptiveStep)
        val descendants = collectDescendantsWithDepth(child, personMap, maxDepth = 5)

        for ((ancestor, upSteps, upHasAdoptive) in ancestors) {
            val ancYear = extractYear(ancestor.birthDate) ?: continue
            for ((descendant, downSteps, downHasAdoptive) in descendants) {
                val totalSteps = upSteps + 1 + downSteps
                if (totalSteps < 2) continue // 1-step direct parent-child is already checked in step 6
                if (isSameId(ancestor.id, descendant.id)) continue

                val descYear = extractYear(descendant.birthDate) ?: continue
                val gap = descYear - ancYear
                val anyAdoptiveInChain = isAdoptiveLink || upHasAdoptive || downHasAdoptive
                val minRequiredBioGap = 12 * totalSteps

                val ancestorLabel = when (totalSteps) {
                    2 -> if (ancestor.gender.equals("Female", ignoreCase = true)) "grandmother" else if (ancestor.gender.equals("Male", ignoreCase = true)) "grandfather" else "grandparent"
                    3 -> if (ancestor.gender.equals("Female", ignoreCase = true)) "great-grandmother" else if (ancestor.gender.equals("Male", ignoreCase = true)) "great-grandfather" else "great-grandparent"
                    else -> "${"great-".repeat((totalSteps - 2).coerceAtLeast(1))}grandparent"
                }
                val descendantLabel = when (totalSteps) {
                    2 -> if (descendant.gender.equals("Female", ignoreCase = true)) "granddaughter" else if (descendant.gender.equals("Male", ignoreCase = true)) "grandson" else "grandchild"
                    3 -> if (descendant.gender.equals("Female", ignoreCase = true)) "great-granddaughter" else if (descendant.gender.equals("Male", ignoreCase = true)) "great-grandson" else "great-grandchild"
                    else -> "${"great-".repeat((totalSteps - 2).coerceAtLeast(1))}grandchild"
                }

                if (gap <= 0) {
                    val youngerMsg = if (gap < 0) "${-gap} year(s) younger than" else "born in the exact same year as"
                    issues.add(
                        LinkIssue(
                            type = IssueType.FATAL_ERROR,
                            title = "Impossible Multi-Generation Age Gap (${ancestorLabel.replaceFirstChar { it.uppercase() }})",
                            message = "Cannot link ${parent.firstName} as $role of ${child.firstName}: " +
                                    "${ancestor.firstName} ${ancestor.lastName} (born $ancYear) would become the $ancestorLabel of " +
                                    "${descendant.firstName} ${descendant.lastName} (born $descYear), making the $ancestorLabel $youngerMsg their own $descendantLabel.",
                            field = role
                        )
                    )
                } else if (!anyAdoptiveInChain && gap < minRequiredBioGap) {
                    issues.add(
                        LinkIssue(
                            type = IssueType.FATAL_ERROR,
                            title = "Biologically Impossible Multi-Generation Age Gap",
                            message = "Cannot link ${parent.firstName} as $role of ${child.firstName}: " +
                                    "${ancestor.firstName} ${ancestor.lastName} (born $ancYear) is $totalSteps biological generations above " +
                                    "${descendant.firstName} ${descendant.lastName} (born $descYear) — a gap of only $gap year(s).\n\n" +
                                    "Across $totalSteps biological generations, a $ancestorLabel must be at least $minRequiredBioGap years older than their $descendantLabel (12 years minimum per generation).",
                            field = role
                        )
                    )
                }
            }
        }

        return issues
    }

    /**
     * Checks multi-generation age feasibility when editing an existing [person]'s birthDate directly,
     * even if their immediate parents or children have blank birth dates.
     */
    private fun validatePersonMultiGenerationAgeConsistency(
        person: Person,
        allPersons: List<Person>
    ): List<LinkIssue> {
        val issues = mutableListOf<LinkIssue>()
        val personYear = extractYear(person.birthDate) ?: return issues
        val personMap = normalizePersonMap(allPersons)
        if (person.id.isNotBlank()) personMap[person.id.trim().lowercase()] = person

        // Check ancestors >= 2 steps above person
        val ancestors = collectAncestorsWithDepth(person, personMap, maxDepth = 5)
        for ((ancestor, steps, hasAdoptive) in ancestors) {
            if (steps < 2) continue
            val ancYear = extractYear(ancestor.birthDate) ?: continue
            val gap = personYear - ancYear
            val minBioGap = 12 * steps
            val ancRole = if (steps == 2) "grandparent" else "${"great-".repeat(steps - 2)}grandparent"
            if (gap <= 0 || (!hasAdoptive && gap < minBioGap)) {
                issues.add(
                    LinkIssue(
                        type = IssueType.FATAL_ERROR,
                        title = "Biologically Impossible Multi-Generation Age Gap",
                        message = "${ancestor.firstName} ${ancestor.lastName} (born $ancYear) is $steps generations above ${person.firstName} (born $personYear). " +
                                "A biological $ancRole must be at least $minBioGap years older than their descendant (found $gap year(s) difference).",
                        field = "birthDate"
                    )
                )
            }
        }

        // Check descendants >= 2 steps below person
        val descendants = collectDescendantsWithDepth(person, personMap, maxDepth = 5)
        for ((descendant, steps, hasAdoptive) in descendants) {
            if (steps < 2) continue
            val descYear = extractYear(descendant.birthDate) ?: continue
            val gap = descYear - personYear
            val minBioGap = 12 * steps
            val ancRole = if (steps == 2) "grandparent" else "${"great-".repeat(steps - 2)}grandparent"
            if (gap <= 0 || (!hasAdoptive && gap < minBioGap)) {
                issues.add(
                    LinkIssue(
                        type = IssueType.FATAL_ERROR,
                        title = "Biologically Impossible Multi-Generation Age Gap",
                        message = "${person.firstName} ${person.lastName} (born $personYear) is $steps generations above ${descendant.firstName} ${descendant.lastName} (born $descYear). " +
                                "A biological $ancRole must be at least $minBioGap years older than their descendant (found $gap year(s) difference).",
                        field = "birthDate"
                    )
                )
            }
        }

        return issues
    }

    private fun collectAncestorsWithDepth(
        start: Person,
        personMap: Map<String, Person>,
        maxDepth: Int
    ): List<Triple<Person, Int, Boolean>> {
        val result = mutableListOf<Triple<Person, Int, Boolean>>()
        val visited = mutableSetOf<String>()
        val queue = ArrayDeque<Triple<Person, Int, Boolean>>()
        queue.add(Triple(start, 0, false))
        if (start.id.isNotBlank()) visited.add(start.id.trim().lowercase())

        while (queue.isNotEmpty()) {
            val (curr, depth, hasAdoptive) = queue.removeFirst()
            result.add(Triple(curr, depth, hasAdoptive))
            if (depth >= maxDepth) continue

            val fId = curr.fatherId?.trim()?.lowercase()
            if (!fId.isNullOrBlank() && visited.add(fId)) {
                val fObj = personMap[fId]
                val isStep = curr.fatherRelationshipType.equals("Step", ignoreCase = true)
                val isAdopt = curr.fatherRelationshipType.equals("Adoptive", ignoreCase = true)
                if (fObj != null && !isStep) {
                    queue.add(Triple(fObj, depth + 1, hasAdoptive || isAdopt))
                }
            }

            val mId = curr.motherId?.trim()?.lowercase()
            if (!mId.isNullOrBlank() && visited.add(mId)) {
                val mObj = personMap[mId]
                val isStep = curr.motherRelationshipType.equals("Step", ignoreCase = true)
                val isAdopt = curr.motherRelationshipType.equals("Adoptive", ignoreCase = true)
                if (mObj != null && !isStep) {
                    queue.add(Triple(mObj, depth + 1, hasAdoptive || isAdopt))
                }
            }
        }
        return result
    }

    private fun collectDescendantsWithDepth(
        start: Person,
        personMap: Map<String, Person>,
        maxDepth: Int
    ): List<Triple<Person, Int, Boolean>> {
        val result = mutableListOf<Triple<Person, Int, Boolean>>()
        val visited = mutableSetOf<String>()
        val queue = ArrayDeque<Triple<Person, Int, Boolean>>()
        queue.add(Triple(start, 0, false))
        if (start.id.isNotBlank()) visited.add(start.id.trim().lowercase())

        while (queue.isNotEmpty()) {
            val (curr, depth, hasAdoptive) = queue.removeFirst()
            result.add(Triple(curr, depth, hasAdoptive))
            if (depth >= maxDepth || curr.id.isBlank()) continue

            val children = personMap.values.filter {
                isSameId(it.fatherId, curr.id) || isSameId(it.motherId, curr.id)
            }
            for (c in children) {
                val cId = c.id.trim().lowercase()
                if (cId.isNotBlank() && visited.add(cId)) {
                    val isFather = isSameId(c.fatherId, curr.id)
                    val relType = if (isFather) c.fatherRelationshipType else c.motherRelationshipType
                    val isStep = relType.equals("Step", ignoreCase = true)
                    val isAdopt = relType.equals("Adoptive", ignoreCase = true)
                    if (!isStep) {
                        queue.add(Triple(c, depth + 1, hasAdoptive || isAdopt))
                    }
                }
            }
        }
        return result
    }

    // ══════════════════════════════════════════════════════════════
    // CANDIDATE FILTERING HELPERS FOR DROPDOWNS & PICKERS
    // ══════════════════════════════════════════════════════════════

    /**
     * Resolves all linked spouses (current [Person.spouseId], [Person.formerSpouseIds], reciprocal links,
     * and existing co-parent links) of [person] from [allPersons].
     */
    fun findLinkedSpouses(person: Person?, allPersons: List<Person>): List<Person> {
        if (person == null || person.id.isBlank()) return emptyList()
        val result = mutableListOf<Person>()
        fun addUnique(p: Person?) {
            if (p != null && !isSameId(p.id, person.id) && result.none { isSameId(it.id, p.id) }) {
                result.add(p)
            }
        }
        for (sId in person.allSpouseIds()) {
            addUnique(findPersonInList(sId, allPersons))
        }
        allPersons.forEach { other ->
            if (!isSameId(other.id, person.id) && other.hasSpouseId(person.id)) {
                addUnique(other)
            }
        }
        allPersons.forEach { other ->
            if (!isSameId(other.id, person.id) && areCoParents(person.id, other.id, allPersons)) {
                addUnique(other)
            }
        }
        return result
    }

    /**
     * Resolves the primary linked spouse or existing co-parent partner of [person] from [allPersons].
     * Checks direct `spouseId`, `formerSpouseIds`, reciprocal links, and existing co-parent links.
     */
    fun findLinkedSpouse(person: Person?, allPersons: List<Person>): Person? {
        return findLinkedSpouses(person, allPersons).firstOrNull()
    }

    /**
     * Authoritative single source of truth: returns true ONLY when [a] and [b] have an explicit
     * marital link (active `spouseId`, `formerSpouseIds`, or a historical former/widowed/annulled
     * marriage record — never orphaned `"Active"` records when both `spouseId`s are null, and never
     * unmarried biological co-parents).
     */
    fun isExplicitMaritalPartner(a: Person, b: Person): Boolean {
        if (isSameId(a.id, b.id)) return false
        if (isSameId(a.spouseId, b.id) || isSameId(b.spouseId, a.id)) return true
        if (a.formerSpouseIds.any { isSameId(it, b.id) } ||
            b.formerSpouseIds.any { isSameId(it, a.id) }
        ) {
            return true
        }
        val recA = a.marriageRecordFor(b.id)
        val recB = b.marriageRecordFor(a.id)
        return listOfNotNull(recA, recB).any { rec ->
            val st = rec.status.trim()
            st.isNotEmpty() && !st.equals("Active", ignoreCase = true) && !st.equals("Married", ignoreCase = true)
        }
    }

    /**
     * Returns ONLY actual married, late, or former spouses of [person] (never unmarried co-parents).
     */
    fun findExplicitMaritalSpouses(person: Person?, allPersons: List<Person>): List<Person> {
        if (person == null || person.id.isBlank()) return emptyList()
        return findLinkedSpouses(person, allPersons).filter { isExplicitMaritalPartner(person, it) }
    }

    /**
     * Returns ONLY biological co-parents of [person] who are NOT married or formerly married to [person].
     */
    fun findUnmarriedCoParents(person: Person?, allPersons: List<Person>): List<Person> {
        if (person == null || person.id.isBlank()) return emptyList()
        return findLinkedSpouses(person, allPersons).filter { !isExplicitMaritalPartner(person, it) }
    }

    fun getEligibleFathers(
        child: Person,
        existingMother: Person?,
        allPersons: List<Person>,
        preferredOtherParentId: String? = null,
        allowConsanguineousCoParentsForReview: Boolean = false
    ): List<Person> {
        val existingParents = getExistingParentsInfo(child, allPersons)
        if (existingParents.hasTwoParents) return emptyList()
        if (existingParents.father != null && child.fatherId != null) {
            // Already has a father
            return emptyList()
        }

        val mother = existingMother ?: findPersonInList(child.motherId, allPersons)
        val childEffective = if (mother != null && child.motherId.isNullOrBlank()) child.copy(motherId = mother.id) else child

        val eligible = allPersons.filter { candidate ->
            if (candidate.gender.lowercase() != "male") return@filter false
            if (child.id.isNotBlank() && isSameId(candidate.id, child.id)) return@filter false

            val parentCheck = validateParentChild(candidate, childEffective, "father", allPersons)
            if (!parentCheck.isValid) return@filter false

            if (mother != null && mother.id.isNotBlank()) {
                val coParentCheck = validateCoParents(candidate, mother, allPersons, skipDeepTraces = true)
                if (!coParentCheck.isValid && !(allowConsanguineousCoParentsForReview && isConsanguineousCoParentOverrideEligible(coParentCheck))) {
                    return@filter false
                }
            }

            true
        }

        val linkedHusbands = findLinkedSpouses(mother, allPersons)
        return eligible.sortedWith(
            compareBy<Person> { candidate ->
                when {
                    !preferredOtherParentId.isNullOrBlank() && isSameId(candidate.id, preferredOtherParentId) -> 0
                    mother != null && isSameId(candidate.id, mother.spouseId) -> 1
                    linkedHusbands.any { isSameId(candidate.id, it.id) } -> 2
                    else -> 3
                }
            }.thenBy { "${it.firstName} ${it.lastName}".trim().lowercase() }
        )
    }

    fun getEligibleMothers(
        child: Person,
        existingFather: Person?,
        allPersons: List<Person>,
        preferredOtherParentId: String? = null,
        allowConsanguineousCoParentsForReview: Boolean = false
    ): List<Person> {
        val existingParents = getExistingParentsInfo(child, allPersons)
        if (existingParents.hasTwoParents) return emptyList()
        if (existingParents.mother != null && child.motherId != null) {
            // Already has a mother
            return emptyList()
        }

        val father = existingFather ?: findPersonInList(child.fatherId, allPersons)
        val childEffective = if (father != null && child.fatherId.isNullOrBlank()) child.copy(fatherId = father.id) else child

        val eligible = allPersons.filter { candidate ->
            if (candidate.gender.lowercase() != "female") return@filter false
            if (child.id.isNotBlank() && isSameId(candidate.id, child.id)) return@filter false

            val parentCheck = validateParentChild(candidate, childEffective, "mother", allPersons)
            if (!parentCheck.isValid) return@filter false

            if (father != null && father.id.isNotBlank()) {
                val coParentCheck = validateCoParents(father, candidate, allPersons, skipDeepTraces = true)
                if (!coParentCheck.isValid && !(allowConsanguineousCoParentsForReview && isConsanguineousCoParentOverrideEligible(coParentCheck))) {
                    return@filter false
                }
            }

            true
        }

        val linkedWives = findLinkedSpouses(father, allPersons)
        return eligible.sortedWith(
            compareBy<Person> { candidate ->
                when {
                    !preferredOtherParentId.isNullOrBlank() && isSameId(candidate.id, preferredOtherParentId) -> 0
                    father != null && isSameId(candidate.id, father.spouseId) -> 1
                    linkedWives.any { isSameId(candidate.id, it.id) } -> 2
                    else -> 3
                }
            }.thenBy { "${it.firstName} ${it.lastName}".trim().lowercase() }
        )
    }

    /**
     * Returns true when [person] is currently Single with zero active or former spouse links.
     * Any leftover `marriageDate` on such a profile is an orphaned relic from a prior unlink/import
     * and must never poison fresh spouse eligibility checks across the tree.
     */
    fun isOrphanSinglePerson(person: Person): Boolean {
        val noSpouseLinks = person.spouseId.isNullOrBlank() && person.formerSpouseIds.isEmpty()
        val statusSingle = person.maritalStatus.isBlank() || person.maritalStatus.equals("Single", ignoreCase = true)
        return noSpouseLinks && statusSingle
    }

    /**
     * Single source of truth for resolving which `marriageDate` (if any) applies when evaluating a
     * spouse pair across Select Spouse pickers, `FamilyLinkValidator.validateSpouse`, and Firestore saves.
     *
     * - Explicit user-provided [explicitMarriageDate] is always honored and validated.
     * - Already-linked active/former couples keep their recorded pair marriage date.
     * - Fresh/unlinked proposals NEVER inherit an orphan `marriageDate` from a Single member or an
     *   unrelated prior `marriageDate` stored on the candidate.
     */
    fun resolveEffectiveMarriageDateForSpouseProposal(
        subject: Person,
        candidate: Person,
        explicitMarriageDate: String? = null
    ): String {
        if (!explicitMarriageDate.isNullOrBlank()) return explicitMarriageDate.trim()
        val isAlreadyLinkedToCandidate = subject.hasSpouseId(candidate.id) || candidate.hasSpouseId(subject.id)
        if (isAlreadyLinkedToCandidate) {
            val pairRec = subject.marriageRecordFor(candidate.id) ?: candidate.marriageRecordFor(subject.id)
            if (pairRec != null && pairRec.startDate.isNotBlank()) return pairRec.startDate.trim()
            val isHistorical = (subject.formerSpouseIds.any { isSameId(it, candidate.id) } && !isSameId(subject.spouseId, candidate.id)) ||
                (candidate.formerSpouseIds.any { isSameId(it, subject.id) } && !isSameId(candidate.spouseId, subject.id))
            return if (isHistorical) {
                if (!candidate.isLiving || candidate.deathDate.isNotBlank()) candidate.marriageDate
                else if (!subject.isLiving || subject.deathDate.isNotBlank()) subject.marriageDate
                else subject.marriageDate.ifBlank { candidate.marriageDate }
            } else {
                subject.marriageDate.ifBlank { candidate.marriageDate }
            }
        }
        val subjectPriorDissolved = subject.maritalStatus.trim().lowercase() in setOf("widowed", "annulled", "divorced")
        val subjectHasOtherPrior = subject.allSpouseIds().any { !isSameId(it, candidate.id) } || subjectPriorDissolved
        return if (!isOrphanSinglePerson(subject) && !subjectHasOtherPrior) {
            subject.marriageDate.trim()
        } else {
            ""
        }
    }

    /**
     * Returns a validation-safe copy of [person] for checking a spouse connection with [otherId].
     * Strips stale ghost `marriageRecords` pointing to [otherId] when the pair is not currently linked
     * in `spouseId` or `formerSpouseIds`, preventing deleted/unlinked historical dates from locking
     * adult partners out of re-linking.
     */
    fun sanitizePersonForFreshSpouseProposal(
        person: Person,
        otherId: String,
        effectiveMarriageDate: String
    ): Person {
        val isAlreadyLinked = person.hasSpouseId(otherId)
        val cleanedRecords = when {
            isOrphanSinglePerson(person) -> emptyList()
            isAlreadyLinked -> person.marriageRecords
            else -> person.marriageRecords.filterNot { isSameId(it.spouseId, otherId) }
        }
        return person.copy(
            marriageDate = effectiveMarriageDate,
            marriageRecords = cleanedRecords
        )
    }

    fun getEligibleSpouses(
        person: Person,
        allPersons: List<Person>
    ): List<Person> {
        val baseMap = normalizePersonMap(allPersons)
        val pGender = person.gender.trim().lowercase()
        val aId = if (person.id.isNotBlank()) person.id.trim().lowercase() else "temp_a"

        return allPersons.filter { candidate ->
            if (person.id.isNotBlank() && isSameId(candidate.id, person.id)) return@filter false

            // Fast gender pre-filter before running full bloodline consanguinity traversal
            if (!marriageValidationEngine.allowSameGenderSpouse && pGender.isNotEmpty()) {
                val cGender = candidate.gender.trim().lowercase()
                if (cGender.isEmpty() || cGender == pGender) return@filter false
            }

            val effectiveMDate = resolveEffectiveMarriageDateForSpouseProposal(person, candidate)
            if (!validateMarriageDeathChronology(person, candidate, effectiveMDate).isValid) {
                return@filter false
            }

            val sId = if (candidate.id.isNotBlank()) candidate.id.trim().lowercase() else "temp_s"
            val prevA = baseMap[aId]
            val prevS = baseMap[sId]
            baseMap[aId] = sanitizePersonForFreshSpouseProposal(person, candidate.id, effectiveMDate).copy(id = aId)
            baseMap[sId] = sanitizePersonForFreshSpouseProposal(candidate, person.id, effectiveMDate).copy(id = sId)

            val allowed = marriageValidationEngine.validateSpouseConnection(aId, sId, baseMap).isAllowed

            if (prevA != null) baseMap[aId] = prevA else baseMap.remove(aId)
            if (prevS != null) baseMap[sId] = prevS else baseMap.remove(sId)

            allowed
        }
    }

    fun getEligibleChildren(
        parent: Person,
        allPersons: List<Person>
    ): List<Person> {
        val role = if (parent.gender.lowercase() == "female") "mother" else "father"
        val isFather = parent.gender.lowercase() == "male"

        return allPersons.filter { candidate ->
            if (parent.id.isNotBlank() && isSameId(candidate.id, parent.id)) return@filter false

            // Exclude if already child
            if (parent.id.isNotBlank() && (isSameId(candidate.fatherId, parent.id) || isSameId(candidate.motherId, parent.id))) return@filter false

            // Exclude if candidate already has two parents
            val existingParents = getExistingParentsInfo(candidate, allPersons)
            if (existingParents.hasTwoParents) return@filter false

            // Exclude if candidate already has a parent of this gender/role
            if (isFather && existingParents.father != null && !isSameId(existingParents.father.id, parent.id)) return@filter false
            if (!isFather && existingParents.mother != null && !isSameId(existingParents.mother.id, parent.id)) return@filter false

            val parentCheck = validateParentChild(parent, candidate, role, allPersons)
            if (!parentCheck.isValid) return@filter false

            val otherParent = if (isFather) existingParents.mother else existingParents.father
            if (otherParent != null) {
                val f = if (isFather) parent else otherParent
                val m = if (isFather) otherParent else parent
                val coParentCheck = validateCoParents(f, m, allPersons)
                if (!coParentCheck.isValid) return@filter false
            }

            true
        }
    }

    // ══════════════════════════════════════════════════════════════
    // GRAPH TRAVERSAL & RELATIONSHIP UTILITIES
    // ══════════════════════════════════════════════════════════════

    fun isAncestorOf(possibleAncestorId: String?, personId: String?, personMap: Map<String, Person>): Boolean {
        if (possibleAncestorId.isNullOrBlank() || personId.isNullOrBlank()) return false
        val targetId = possibleAncestorId.trim().lowercase()

        val visited = mutableSetOf<String>()
        val queue = ArrayDeque<String>()
        queue.add(personId.trim().lowercase())

        while (queue.isNotEmpty()) {
            val currentId = queue.removeFirst()
            if (currentId == targetId && visited.isNotEmpty()) return true
            if (!visited.add(currentId)) continue

            val current = personMap[currentId] ?: personMap.values.find { isSameId(it.id, currentId) } ?: continue
            if (isSameId(current.id, possibleAncestorId) && currentId != personId.trim().lowercase()) return true

            current.fatherId?.let { if (!it.isNullOrBlank()) queue.add(it.trim().lowercase()) }
            current.motherId?.let { if (!it.isNullOrBlank()) queue.add(it.trim().lowercase()) }
        }

        return false
    }

    fun isSiblingOf(a: Person, b: Person, allPersons: List<Person> = emptyList()): Boolean {
        if (isSameId(a.id, b.id)) return false

        val aF = a.effectiveBiologicalFatherId()
        val bF = b.effectiveBiologicalFatherId()
        val sameFather = !aF.isNullOrEmpty() && !bF.isNullOrEmpty() && aF.equals(bF, ignoreCase = true)

        val aM = a.effectiveBiologicalMotherId()
        val bM = b.effectiveBiologicalMotherId()
        val sameMother = !aM.isNullOrEmpty() && !bM.isNullOrEmpty() && aM.equals(bM, ignoreCase = true)

        if (sameFather || sameMother) return true

        val cross1 = !aF.isNullOrEmpty() && !bM.isNullOrEmpty() && aF.equals(bM, ignoreCase = true)
        val cross2 = !aM.isNullOrEmpty() && !bF.isNullOrEmpty() && aM.equals(bF, ignoreCase = true)
        if (cross1 || cross2) return true

        return false
    }

    /**
     * Checks whether [a] and [b] are unrelated step-siblings (share zero biological/adoptive parents,
     * but a parent of [a] is married to a parent of [b]). Step-siblings have 0 degrees of consanguinity.
     */
    fun isStepSiblingOf(a: Person, b: Person, allPersons: List<Person>): Boolean {
        if (isSameId(a.id, b.id)) return false
        if (isSiblingOf(a, b, allPersons)) return false
        if (allPersons.isEmpty()) return false

        val aFatherObj = findPersonInList(a.fatherId, allPersons)
        val aMotherObj = findPersonInList(a.motherId, allPersons)
        val bFatherObj = findPersonInList(b.fatherId, allPersons)
        val bMotherObj = findPersonInList(b.motherId, allPersons)

        val step1 = aFatherObj != null && bMotherObj != null && areSpouses(aFatherObj.id, bMotherObj.id, allPersons)
        val step2 = aMotherObj != null && bFatherObj != null && areSpouses(aMotherObj.id, bFatherObj.id, allPersons)
        val step3 = aFatherObj != null && bFatherObj != null && areSpouses(aFatherObj.id, bFatherObj.id, allPersons)
        val step4 = aMotherObj != null && bMotherObj != null && areSpouses(aMotherObj.id, bMotherObj.id, allPersons)
        return step1 || step2 || step3 || step4
    }

    fun areSpouses(id1: String?, id2: String?, allPersons: List<Person>): Boolean {
        if (id1.isNullOrBlank() || id2.isNullOrBlank()) return false
        if (isSameId(id1, id2)) return false
        val p1 = findPersonInList(id1, allPersons)
        val p2 = findPersonInList(id2, allPersons)
        if (p1 != null && p1.hasSpouseId(id2)) return true
        if (p2 != null && p2.hasSpouseId(id1)) return true
        return allPersons.any {
            (isSameId(it.id, id1) && it.hasSpouseId(id2)) ||
            (isSameId(it.id, id2) && it.hasSpouseId(id1))
        }
    }

    fun areCoParents(id1: String?, id2: String?, allPersons: List<Person>): Boolean {
        if (id1.isNullOrBlank() || id2.isNullOrBlank()) return false
        if (isSameId(id1, id2)) return false
        return allPersons.any {
            (isSameId(it.fatherId, id1) && isSameId(it.motherId, id2)) ||
            (isSameId(it.fatherId, id2) && isSameId(it.motherId, id1)) ||
            (isSameId(it.adoptiveFatherId, id1) && isSameId(it.adoptiveMotherId, id2)) ||
            (isSameId(it.adoptiveFatherId, id2) && isSameId(it.adoptiveMotherId, id1))
        }
    }

    fun isDescendantOf(possibleDescendantId: String?, personId: String?, allPersons: List<Person>): Boolean {
        if (possibleDescendantId.isNullOrBlank() || personId.isNullOrBlank()) return false
        val targetId = possibleDescendantId.trim()

        val visited = mutableSetOf<String>()
        val queue = ArrayDeque<String>()
        queue.add(personId.trim())

        while (queue.isNotEmpty()) {
            val currentId = queue.removeFirst()
            if (!visited.add(currentId.lowercase())) continue

            val children = allPersons.filter {
                isSameId(it.fatherId, currentId) || isSameId(it.motherId, currentId) ||
                    isSameId(it.adoptiveFatherId, currentId) || isSameId(it.adoptiveMotherId, currentId)
            }

            for (child in children) {
                if (isSameId(child.id, targetId)) return true
                if (!visited.contains(child.id.trim().lowercase())) {
                    queue.add(child.id.trim())
                }
            }
        }
        return false
    }

    /**
     * Downward Parent-to-Existing-Children Validation Gate.
     *
     * Whenever an existing member's profile (birthDate, deathDate, gender, or lineage) is updated,
     * checks EVERY existing biological and legal adoptive child referencing [updatedParent] so no
     * parent edit can silently create a <12-year biological age gap, younger-than-child paradox,
     * multi-generation 12*N violation, wrong parent gender, or RA 11642 adoptive violation.
     */
    fun validateDownwardChildrenForPersonUpdate(
        updatedParent: Person,
        allPersons: List<Person>
    ): ValidationResult {
        if (updatedParent.id.isBlank() || allPersons.isEmpty()) {
            return ValidationResult(emptyList())
        }
        val parentTree = updatedParent.treeId.trim()
        val updatedAll = allPersons.map { existing ->
            if (isSameId(existing.id, updatedParent.id)) updatedParent else existing
        }.let { list ->
            if (list.any { isSameId(it.id, updatedParent.id) }) list else list + updatedParent
        }

        val issues = mutableListOf<LinkIssue>()
        for (child in updatedAll) {
            if (isSameId(child.id, updatedParent.id)) continue
            val childTree = child.treeId.trim()
            if (parentTree.isNotEmpty() && childTree.isNotEmpty() && parentTree != childTree) continue

            if (isSameId(child.fatherId, updatedParent.id)) {
                val res = validateParentChild(
                    parent = updatedParent,
                    child = child,
                    role = "father",
                    allPersons = updatedAll,
                    checkCoParents = !child.isVerifiedConsanguineousBirth
                )
                if (!res.isValid) {
                    issues.addAll(res.errors)
                    return ValidationResult(issues)
                }
            }
            if (isSameId(child.motherId, updatedParent.id)) {
                val res = validateParentChild(
                    parent = updatedParent,
                    child = child,
                    role = "mother",
                    allPersons = updatedAll,
                    checkCoParents = !child.isVerifiedConsanguineousBirth
                )
                if (!res.isValid) {
                    issues.addAll(res.errors)
                    return ValidationResult(issues)
                }
            }
            if (isSameId(child.adoptiveFatherId, updatedParent.id)) {
                val res = validateAdoptiveParentSlot(
                    adopter = updatedParent,
                    child = child,
                    role = "adoptive father",
                    allPersons = updatedAll
                )
                if (!res.isValid) {
                    issues.addAll(res.errors)
                    return ValidationResult(issues)
                }
            }
            if (isSameId(child.adoptiveMotherId, updatedParent.id)) {
                val res = validateAdoptiveParentSlot(
                    adopter = updatedParent,
                    child = child,
                    role = "adoptive mother",
                    allPersons = updatedAll
                )
                if (!res.isValid) {
                    issues.addAll(res.errors)
                    return ValidationResult(issues)
                }
            }
        }
        return ValidationResult(issues)
    }
}
