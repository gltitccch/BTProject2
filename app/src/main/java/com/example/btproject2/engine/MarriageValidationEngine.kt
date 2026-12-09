package com.example.btproject2.engine

import com.example.btproject2.models.Person
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Calendar
import java.util.Locale

/**
 * Marriage and Relationship Validation Engine for Philippine Family Trees.
 *
 * Implements the marriage prohibitions and impediments under Philippine Law:
 * - Article 1 & 2 of the Family Code of the Philippines (Essential Requisites & Gender Union)
 * - Article 5 of the Family Code of the Philippines & RA 11596 (Minimum Marriage Age of 18 / Child Marriage Prohibition)
 * - Articles 35(4), 40 & 41 of the Family Code of the Philippines (Bigamy & Prior Existing Marriage)
 * - Article 63(1) of the Family Code of the Philippines (Legal Separation does NOT dissolve marriage bond)
 * - Article 37 of the Family Code of the Philippines (Incestuous Marriages: Lineal & Siblings)
 * - Article 38 of the Family Code of the Philippines (Void for Reasons of Public Policy: Collateral to 4th Degree, Affinity & In-Laws)
 * - Articles 963–967 of the Civil Code of the Philippines (Consanguinity Computation)
 * - Universal Genealogical Graph Integrity (Self-ancestry & Cycle Prevention)
 */
class MarriageValidationEngine(
    private val bloodEngine: BloodRelationshipEngine = BloodRelationshipEngine(),
    val minimumSpouseAge: Int = DEFAULT_MINIMUM_SPOUSE_AGE,
    val allowSameGenderSpouse: Boolean = DEFAULT_ALLOW_SAME_GENDER_SPOUSE
) {

    companion object {
        const val DEFAULT_MINIMUM_SPOUSE_AGE = 18
        const val DEFAULT_ALLOW_SAME_GENDER_SPOUSE = false
        const val MAX_SPOUSE_BIRTH_YEAR_GAP = 80

        /**
         * Calculates the chronological age of a person in years using their date of birth whenever available.
         * Uses [referenceDate] (defaults to current system time) or death date if deceased.
         * Returns null if birth date is unrecorded.
         */
        fun calculateAge(person: Person, referenceDate: Calendar = Calendar.getInstance()): Int? {
            if (person.birthDate.isBlank()) return null
            val trimmed = person.birthDate.trim()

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
                        val birthCal = Calendar.getInstance().apply { time = parsed }
                        val targetCal = if (!person.isLiving && person.deathDate.isNotBlank()) {
                            parseDateToCalendar(person.deathDate) ?: referenceDate
                        } else {
                            referenceDate
                        }
                        var age = targetCal.get(Calendar.YEAR) - birthCal.get(Calendar.YEAR)
                        val tMonth = targetCal.get(Calendar.MONTH)
                        val bMonth = birthCal.get(Calendar.MONTH)
                        if (tMonth < bMonth || (tMonth == bMonth && targetCal.get(Calendar.DAY_OF_MONTH) < birthCal.get(Calendar.DAY_OF_MONTH))) {
                            age--
                        }
                        return age.coerceAtLeast(0)
                    }
                } catch (_: Exception) {
                }
            }

            // Fallback for 4-digit year format (e.g., "1785" or "2010")
            val yearMatch = Regex("""\b(1[5-9]\d{2}|20\d{2}|2100)\b""").find(trimmed)
            if (yearMatch != null) {
                val birthYear = yearMatch.value.toIntOrNull()
                if (birthYear != null) {
                    val targetYear = if (!person.isLiving && person.deathDate.isNotBlank()) {
                        extractYear(person.deathDate) ?: referenceDate.get(Calendar.YEAR)
                    } else {
                        referenceDate.get(Calendar.YEAR)
                    }
                    return (targetYear - birthYear).coerceAtLeast(0)
                }
            }

            return null
        }

        /**
         * Evaluates exact chronological age of a birth date string against an exact event date
         * (such as [marriageDate]), returning negative values when [targetCal] precedes birth.
         */
        fun calculateAgeOnEventDate(birthDateStr: String, targetCal: Calendar): Int? {
            if (birthDateStr.isBlank()) return null
            val trimmed = birthDateStr.trim()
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
                        val birthCal = Calendar.getInstance().apply { time = parsed }
                        var age = targetCal.get(Calendar.YEAR) - birthCal.get(Calendar.YEAR)
                        val tMonth = targetCal.get(Calendar.MONTH)
                        val bMonth = birthCal.get(Calendar.MONTH)
                        if (tMonth < bMonth || (tMonth == bMonth && targetCal.get(Calendar.DAY_OF_MONTH) < birthCal.get(Calendar.DAY_OF_MONTH))) {
                            age--
                        }
                        return age
                    }
                } catch (_: Exception) {
                }
            }
            val bYear = extractYear(trimmed) ?: return null
            return targetCal.get(Calendar.YEAR) - bYear
        }

        private fun parseDateToCalendar(dateStr: String): Calendar? {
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
            val match = Regex("""\b(1[5-9]\d{2}|20\d{2}|2100)\b""").find(trimmed)
            if (match != null) {
                val yr = match.value.toIntOrNull()
                if (yr != null) {
                    return Calendar.getInstance().apply { set(yr, Calendar.JANUARY, 1) }
                }
            }
            return null
        }

        private fun extractYear(dateStr: String): Int? {
            val match = Regex("""\b(1[5-9]\d{2}|20\d{2}|2100)\b""").find(dateStr)
            return match?.value?.toIntOrNull()
        }
    }

    enum class SpouseValidationFailureReason {
        SELF_MARRIAGE,
        MINIMUM_AGE,
        GENDER_NOT_ALLOWED,
        ACTIVE_SPOUSE_EXISTS,
        LINEAL_CONSANGUINITY,
        SIBLING_CONSANGUINITY,
        COLLATERAL_CONSANGUINITY_4TH_DEGREE,
        PARENT_SPOUSE_CONFLICT,
        STEP_RELATIONSHIP,
        AFFINITY_IN_LAW,
        ADOPTIVE_RELATIONSHIP,
        IMPOSSIBLE_CYCLE,
        MARRIAGE_AFTER_DEATH,
        CHRONOLOGICAL_LIFESPAN_CONFLICT
    }

    /**
     * Clear, structured result for an attempted marriage or relationship link.
     */
    data class RelationshipValidationResult(
        val isAllowed: Boolean,
        val reason: String,
        val legalBasis: String,
        val relationshipType: String,
        val degree: Int,
        val familyPath: List<Person>,
        val explanation: String = reason,
        val failedValidations: List<SpouseValidationFailureReason> = emptyList(),
        val failureMessages: List<String> = emptyList()
    )

    // =========================================================================
    // SECTION 1: SPOUSE / PARTNER VALIDATION
    // =========================================================================

    /**
     * Validates whether [personAId] and [personBId] can legally and genealogically be linked as spouses.
     * Evaluates Age, Gender, Existing Spouse, and Family Relationships.
     *
     * @param personAId The ID of the first individual.
     * @param personBId The ID of the proposed spouse.
     * @param personMap Complete lookup map of individuals in the family tree.
     * @return [RelationshipValidationResult] containing permission status, reason, legal citation, degree, and path.
     */
    fun validateSpouseConnection(
        personAId: String,
        personBId: String,
        personMap: Map<String, Person>
    ): RelationshipValidationResult {
        val personA = personMap[personAId] ?: personMap[personAId.trim().lowercase()] ?: personMap.values.find { it.id.trim().equals(personAId.trim(), ignoreCase = true) }
            ?: throw IllegalArgumentException("Person A ($personAId) not found in family tree.")
        val personB = personMap[personBId] ?: personMap[personBId.trim().lowercase()] ?: personMap.values.find { it.id.trim().equals(personBId.trim(), ignoreCase = true) }
            ?: throw IllegalArgumentException("Person B ($personBId) not found in family tree.")

        // ---------------------------------------------------------------------
        // RULE 6: Self-Relationship Check (Individual Identity)
        // ---------------------------------------------------------------------
        if (personAId.trim().equals(personBId.trim(), ignoreCase = true)) {
            val selfMsg = "A person cannot marry themselves. An individual cannot be linked as their own spouse."
            return RelationshipValidationResult(
                isAllowed = false,
                reason = selfMsg,
                legalBasis = "Civil Law Principle of Individual Identity",
                relationshipType = "Self",
                degree = 0,
                familyPath = listOf(personA),
                failedValidations = listOf(SpouseValidationFailureReason.SELF_MARRIAGE),
                failureMessages = listOf(selfMsg)
            )
        }

        val failures = mutableListOf<SpouseValidationFailureReason>()
        val failureMessages = mutableListOf<String>()
        val legalBases = mutableListOf<String>()

        // ---------------------------------------------------------------------
        // 1. AGE VALIDATION
        // ---------------------------------------------------------------------
        val ageA = calculateAge(personA)
        val ageB = calculateAge(personB)
        val isAUnderage = ageA != null && ageA < minimumSpouseAge
        val isBUnderage = ageB != null && ageB < minimumSpouseAge

        if (isAUnderage || isBUnderage) {
            failures.add(SpouseValidationFailureReason.MINIMUM_AGE)
            val ageMsg = when {
                isAUnderage && isBUnderage -> {
                    "Both ${personA.firstName} and ${personB.firstName} do not meet the minimum age requirement for a spouse relationship (minimum age is $minimumSpouseAge years; ${personA.firstName} is $ageA years old and ${personB.firstName} is $ageB years old)."
                }
                isAUnderage -> {
                    "${personA.firstName} ${personA.lastName} does not meet the minimum age requirement for a spouse relationship (minimum age is $minimumSpouseAge years; currently $ageA years old)."
                }
                else -> {
                    "${personB.firstName} ${personB.lastName} does not meet the minimum age requirement for a spouse relationship (minimum age is $minimumSpouseAge years; currently $ageB years old)."
                }
            }
            failureMessages.add("$ageMsg Under Article 5 of the Family Code of the Philippines and Republic Act No. 11596, marriage of any person under the age of 18 is void from the beginning.")
            legalBases.add("Article 5, Family Code of the Philippines & Republic Act No. 11596")
        }

        // ---------------------------------------------------------------------
        // 2. GENDER VALIDATION
        // ---------------------------------------------------------------------
        val genderA = personA.gender.trim().lowercase()
        val genderB = personB.gender.trim().lowercase()
        if (!allowSameGenderSpouse && genderA.isNotBlank() && genderB.isNotBlank() && genderA == genderB) {
            failures.add(SpouseValidationFailureReason.GENDER_NOT_ALLOWED)
            val displayGender = personA.gender.trim().replaceFirstChar { it.uppercase() }
            val genderMsg = "The spouse relationship is not allowed under the application’s current gender relationship rules. Philippine Family Code Articles 1 and 2 define marriage as a permanent union between a male and a female, but both ${personA.firstName} and ${personB.firstName} are recorded as $displayGender."
            failureMessages.add(genderMsg)
            legalBases.add("Articles 1 & 2, Family Code of the Philippines")
        }

        // ---------------------------------------------------------------------
        // 2b. MARRIAGE DATE VS. DEATH DATE VALIDATION
        // ---------------------------------------------------------------------
        val recordForPairA = personA.marriageRecordFor(personB.id)
        val recordForPairB = personB.marriageRecordFor(personA.id)
        val aIsHistoricalOfB = (personB.formerSpouseIds.any { isSameId(it, personA.id) } && !isSameId(personB.spouseId, personA.id)) ||
            ((!personA.isLiving || personA.deathDate.isNotBlank()) && !personB.spouseId.isNullOrBlank() && !isSameId(personB.spouseId, personA.id))
        val bIsHistoricalOfA = (personA.formerSpouseIds.any { isSameId(it, personB.id) } && !isSameId(personA.spouseId, personB.id)) ||
            ((!personB.isLiving || personB.deathDate.isNotBlank()) && !personA.spouseId.isNullOrBlank() && !isSameId(personA.spouseId, personB.id))
        val mDateStr = when {
            recordForPairA != null && recordForPairA.startDate.isNotBlank() -> recordForPairA.startDate
            recordForPairB != null && recordForPairB.startDate.isNotBlank() -> recordForPairB.startDate
            aIsHistoricalOfB -> personA.marriageDate
            bIsHistoricalOfA -> personB.marriageDate
            else -> personA.marriageDate.ifBlank { personB.marriageDate }
        }
        if (mDateStr.isNotBlank()) {
            val mCal = parseDateToCalendar(mDateStr)
            // Enforce marriageDate >= birthDate AND age at marriage >= minimumSpouseAge (RA 11596 & Art. 5 / Art. 35(1))
            val isYearOnlyM = Regex("""^(?:c\.?\s*)?(1[5-9]\d{2}|20\d{2}|2100)$""", RegexOption.IGNORE_CASE).matches(mDateStr.trim())
            val isYearOnlyA = Regex("""^(?:c\.?\s*)?(1[5-9]\d{2}|20\d{2}|2100)$""", RegexOption.IGNORE_CASE).matches(personA.birthDate.trim())
            val isYearOnlyB = Regex("""^(?:c\.?\s*)?(1[5-9]\d{2}|20\d{2}|2100)$""", RegexOption.IGNORE_CASE).matches(personB.birthDate.trim())
            val mYear = extractYear(mDateStr)
            val ageAtMarA = when {
                personA.birthDate.isBlank() -> null
                (isYearOnlyM || isYearOnlyA) && mYear != null -> extractYear(personA.birthDate)?.let { mYear - it }
                mCal != null -> Companion.calculateAgeOnEventDate(personA.birthDate, mCal)
                else -> null
            }
            val ageAtMarB = when {
                personB.birthDate.isBlank() -> null
                (isYearOnlyM || isYearOnlyB) && mYear != null -> extractYear(personB.birthDate)?.let { mYear - it }
                mCal != null -> Companion.calculateAgeOnEventDate(personB.birthDate, mCal)
                else -> null
            }
            if (mCal != null || mYear != null) {
                if ((ageAtMarA != null && ageAtMarA < 0) || (ageAtMarB != null && ageAtMarB < 0)) {
                    if (!failures.contains(SpouseValidationFailureReason.CHRONOLOGICAL_LIFESPAN_CONFLICT)) {
                        failures.add(SpouseValidationFailureReason.CHRONOLOGICAL_LIFESPAN_CONFLICT)
                    }
                    failureMessages.add("Chronological Conflict: Marriage date ($mDateStr) cannot occur before either spouse's recorded date of birth.")
                    legalBases.add("Chronological Feasibility & Article 5, Family Code of the Philippines")
                } else {
                    val mUnderA = ageAtMarA != null && ageAtMarA < minimumSpouseAge
                    val mUnderB = ageAtMarB != null && ageAtMarB < minimumSpouseAge
                    if (mUnderA || mUnderB) {
                        if (!failures.contains(SpouseValidationFailureReason.MINIMUM_AGE)) {
                            failures.add(SpouseValidationFailureReason.MINIMUM_AGE)
                        }
                        val wedMsg = when {
                            mUnderA && mUnderB -> "On the wedding date ($mDateStr), ${personA.firstName} ($ageAtMarA yrs) and ${personB.firstName} ($ageAtMarB yrs) were both under the minimum marriage age of $minimumSpouseAge."
                            mUnderA -> "On the wedding date ($mDateStr), ${personA.firstName} ${personA.lastName} was only $ageAtMarA year(s) old (minimum marriage age is $minimumSpouseAge)."
                            else -> "On the wedding date ($mDateStr), ${personB.firstName} ${personB.lastName} was only $ageAtMarB year(s) old (minimum marriage age is $minimumSpouseAge)."
                        }
                        failureMessages.add("$wedMsg Under Articles 5 and 35 (1) of the Family Code of the Philippines and Republic Act No. 11596, child marriage is void from the beginning.")
                        legalBases.add("Articles 5 & 35 (1), Family Code of the Philippines & Republic Act No. 11596")
                    }
                }
            }
            if (!personA.isLiving && personA.deathDate.isNotBlank()) {
                val dCal = parseDateToCalendar(personA.deathDate)
                val isAfter = if (mCal != null && dCal != null) mCal.after(dCal)
                else {
                    val mYr = extractYear(mDateStr)
                    val dYr = extractYear(personA.deathDate)
                    mYr != null && dYr != null && mYr > dYr
                }
                if (isAfter) {
                    failures.add(SpouseValidationFailureReason.MARRIAGE_AFTER_DEATH)
                    failureMessages.add("Marriage date cannot occur after ${personA.firstName} ${personA.lastName}'s date of death.")
                    legalBases.add("Chronological Feasibility & Philippine Civil Law")
                }
            }
            if (!personB.isLiving && personB.deathDate.isNotBlank()) {
                val dCal = parseDateToCalendar(personB.deathDate)
                val isAfter = if (mCal != null && dCal != null) mCal.after(dCal)
                else {
                    val mYr = extractYear(mDateStr)
                    val dYr = extractYear(personB.deathDate)
                    mYr != null && dYr != null && mYr > dYr
                }
                if (isAfter) {
                    failures.add(SpouseValidationFailureReason.MARRIAGE_AFTER_DEATH)
                    failureMessages.add("Marriage date cannot occur after ${personB.firstName} ${personB.lastName}'s date of death.")
                    legalBases.add("Chronological Feasibility & Philippine Civil Law")
                }
            }
        }

        // ---------------------------------------------------------------------
        // 2c. HISTORICAL LIFESPAN OVERLAP & CROSS-CENTURY BIRTH-YEAR GAP GUARD
        // ---------------------------------------------------------------------
        val birthYearA = extractYear(personA.birthDate)
        val birthYearB = extractYear(personB.birthDate)
        val deathYearA = if (!personA.isLiving && personA.deathDate.isNotBlank()) extractYear(personA.deathDate) else null
        val deathYearB = if (!personB.isLiving && personB.deathDate.isNotBlank()) extractYear(personB.deathDate) else null

        if (deathYearA != null && birthYearB != null) {
            if (deathYearA < birthYearB) {
                failures.add(SpouseValidationFailureReason.CHRONOLOGICAL_LIFESPAN_CONFLICT)
                failureMessages.add(
                    "Chronological Lifespan Conflict: ${personA.firstName} ${personA.lastName} passed away in $deathYearA, which is ${birthYearB - deathYearA} year(s) before ${personB.firstName} ${personB.lastName} was born in $birthYearB. Two individuals whose lifespans never overlapped cannot be linked as spouses."
                )
                legalBases.add("Chronological Lifespan Feasibility & Philippine Civil Law")
            } else if (deathYearA - birthYearB < minimumSpouseAge) {
                val ageAtPartnerDeath = deathYearA - birthYearB
                failures.add(SpouseValidationFailureReason.CHRONOLOGICAL_LIFESPAN_CONFLICT)
                failureMessages.add(
                    "Chronological Lifespan Conflict: ${personB.firstName} ${personB.lastName} (born $birthYearB) was only $ageAtPartnerDeath year(s) old when ${personA.firstName} ${personA.lastName} passed away in $deathYearA (minimum marriage age is $minimumSpouseAge years under Article 5 of the Family Code & RA 11596)."
                )
                legalBases.add("Article 5, Family Code of the Philippines & Chronological Lifespan Feasibility")
            }
        }

        if (deathYearB != null && birthYearA != null) {
            if (deathYearB < birthYearA) {
                if (!failures.contains(SpouseValidationFailureReason.CHRONOLOGICAL_LIFESPAN_CONFLICT)) {
                    failures.add(SpouseValidationFailureReason.CHRONOLOGICAL_LIFESPAN_CONFLICT)
                }
                failureMessages.add(
                    "Chronological Lifespan Conflict: ${personB.firstName} ${personB.lastName} passed away in $deathYearB, which is ${birthYearA - deathYearB} year(s) before ${personA.firstName} ${personA.lastName} was born in $birthYearA. Two individuals whose lifespans never overlapped cannot be linked as spouses."
                )
                legalBases.add("Chronological Lifespan Feasibility & Philippine Civil Law")
            } else if (deathYearB - birthYearA < minimumSpouseAge) {
                val ageAtPartnerDeath = deathYearB - birthYearA
                if (!failures.contains(SpouseValidationFailureReason.CHRONOLOGICAL_LIFESPAN_CONFLICT)) {
                    failures.add(SpouseValidationFailureReason.CHRONOLOGICAL_LIFESPAN_CONFLICT)
                }
                failureMessages.add(
                    "Chronological Lifespan Conflict: ${personA.firstName} ${personA.lastName} (born $birthYearA) was only $ageAtPartnerDeath year(s) old when ${personB.firstName} ${personB.lastName} passed away in $deathYearB (minimum marriage age is $minimumSpouseAge years under Article 5 of the Family Code & RA 11596)."
                )
                legalBases.add("Article 5, Family Code of the Philippines & Chronological Lifespan Feasibility")
            }
        }

        if (birthYearA != null && birthYearB != null) {
            val birthYearGap = kotlin.math.abs(birthYearA - birthYearB)
            if (birthYearGap > MAX_SPOUSE_BIRTH_YEAR_GAP) {
                if (!failures.contains(SpouseValidationFailureReason.CHRONOLOGICAL_LIFESPAN_CONFLICT)) {
                    failures.add(SpouseValidationFailureReason.CHRONOLOGICAL_LIFESPAN_CONFLICT)
                }
                failureMessages.add(
                    "Historical Birth-Year Conflict: ${personA.firstName} ${personA.lastName} (born $birthYearA) and ${personB.firstName} ${personB.lastName} (born $birthYearB) were born $birthYearGap years apart, exceeding the maximum $MAX_SPOUSE_BIRTH_YEAR_GAP-year human marriage generation span. Please verify you did not select an ancestor or descendant with a similar name."
                )
                legalBases.add("Genealogical Lifespan Feasibility (Maximum 80-Year Birth Span)")
            }
        }

        // ---------------------------------------------------------------------
        // 3. EXISTING ACTIVE SPOUSE VALIDATION (BIGAMY PROHIBITION)
        // ---------------------------------------------------------------------
        val (hasActiveA, existingSpouseA) = hasActiveSpouse(personA, personB.id, personMap)
        val (hasActiveB, existingSpouseB) = hasActiveSpouse(personB, personA.id, personMap)

        if (hasActiveA || hasActiveB) {
            failures.add(SpouseValidationFailureReason.ACTIVE_SPOUSE_EXISTS)
            val spouseAName = existingSpouseA?.let { "${it.firstName} ${it.lastName}".trim() } ?: "an existing spouse"
            val spouseBName = existingSpouseB?.let { "${it.firstName} ${it.lastName}".trim() } ?: "an existing spouse"
            val activeSpouseMsg = when {
                hasActiveA && hasActiveB -> {
                    "Both ${personA.firstName} and ${personB.firstName} already have an undissolved existing marriage (${personA.firstName} with $spouseAName; ${personB.firstName} with $spouseBName). Under Philippine law (Articles 35(4), 40, and 63(1), Family Code of the Philippines), a person cannot remarry unless the prior marriage was ended by death (Widowed), Annulment/Declaration of Nullity, or recognized Foreign/PD 1083 Divorce — Legal Separation (Art. 63(1)) does not sever the marriage bond."
                }
                hasActiveA -> {
                    "${personA.firstName} ${personA.lastName} is already married or legally separated with an active marriage bond to $spouseAName. Under Philippine law (Articles 35(4), 40, and 63(1), Family Code of the Philippines), a person cannot remarry while an existing marriage remains undissolved (Legal Separation does not allow remarriage; only death, annulment/nullity, or recognized divorce ends the bond)."
                }
                else -> {
                    "${personB.firstName} ${personB.lastName} is already married or legally separated with an active marriage bond to $spouseBName. Under Philippine law (Articles 35(4), 40, and 63(1), Family Code of the Philippines), a person cannot remarry while an existing marriage remains undissolved (Legal Separation does not allow remarriage; only death, annulment/nullity, or recognized divorce ends the bond)."
                }
            }
            failureMessages.add(activeSpouseMsg)
            val basisTag = if (personA.maritalStatus.equals("Separated", ignoreCase = true) ||
                personB.maritalStatus.equals("Separated", ignoreCase = true) ||
                existingSpouseA?.maritalStatus.equals("Separated", ignoreCase = true) == true ||
                existingSpouseB?.maritalStatus.equals("Separated", ignoreCase = true) == true
            ) {
                "Articles 35 (4), 40 & 63 (1), Family Code of the Philippines"
            } else {
                "Articles 35 (4) & 40, Family Code of the Philippines"
            }
            legalBases.add(basisTag)
        }

        // ---------------------------------------------------------------------
        // 3b. CHRONOLOGICAL REMARRIAGE & PRIOR SPOUSE OVERLAP GUARD (Art. 35(4))
        // ---------------------------------------------------------------------
        validatePriorMarriageChronology(personA, personB, personMap)?.let { chronoConflictMsg ->
            if (!failures.contains(SpouseValidationFailureReason.ACTIVE_SPOUSE_EXISTS)) {
                failures.add(SpouseValidationFailureReason.ACTIVE_SPOUSE_EXISTS)
            }
            failureMessages.add(chronoConflictMsg)
            legalBases.add("Articles 35 (4) & 41, Family Code of the Philippines (Prior Marriage Still Active)")
        }
        validatePriorMarriageChronology(personB, personA, personMap)?.let { chronoConflictMsg ->
            if (!failures.contains(SpouseValidationFailureReason.ACTIVE_SPOUSE_EXISTS)) {
                failures.add(SpouseValidationFailureReason.ACTIVE_SPOUSE_EXISTS)
            }
            failureMessages.add(chronoConflictMsg)
            legalBases.add("Articles 35 (4) & 41, Family Code of the Philippines (Prior Marriage Still Active)")
        }

        // ---------------------------------------------------------------------
        // 4. BIOLOGICAL PARENT AND SPOUSE CONFLICT (RULE 5)
        // ---------------------------------------------------------------------
        val isABioParentOfB = (isSameId(personB.fatherId, personA.id) && isBiological(personB.fatherRelationshipType)) ||
                (isSameId(personB.motherId, personA.id) && isBiological(personB.motherRelationshipType))
        val isBBioParentOfA = (isSameId(personA.fatherId, personB.id) && isBiological(personA.fatherRelationshipType)) ||
                (isSameId(personA.motherId, personB.id) && isBiological(personA.motherRelationshipType))

        if (isABioParentOfB || isBBioParentOfA) {
            failures.add(SpouseValidationFailureReason.PARENT_SPOUSE_CONFLICT)
            val parent = if (isABioParentOfB) personA else personB
            val child = if (isABioParentOfB) personB else personA
            failureMessages.add("A person cannot be linked as both biological parent and spouse of the same person. ${parent.firstName} ${parent.lastName} is already registered as the biological parent of ${child.firstName} ${child.lastName}.")
            legalBases.add("Article 37 (1), Family Code of the Philippines & Universal Genealogical Integrity")
        }

        // ---------------------------------------------------------------------
        // 5. BLOOD RELATIONSHIP VALIDATION (CONSANGUINITY)
        // ---------------------------------------------------------------------
        val bloodResult = bloodEngine.determineBloodRelationship(personAId, personBId, personMap)

        // Lineal blood relatives of ANY degree
        if (bloodResult.category == BloodRelationshipEngine.BloodCategory.LINEAL) {
            failures.add(SpouseValidationFailureReason.LINEAL_CONSANGUINITY)
            val degreeStr = "${bloodResult.degree}${getOrdinalSuffix(bloodResult.degree)}"
            val lineDesc = when (bloodResult.degree) {
                1 -> "Parent and Child"
                2 -> "Grandparent and Grandchild"
                3 -> "Great-Grandparent and Great-Grandchild"
                else -> "${bloodResult.degree}-generation Direct Lineal Descendant"
            }
            failureMessages.add("${personA.firstName} and ${personB.firstName} cannot be listed as husband and wife because they belong to the same direct parent-to-child bloodline ($lineDesc — $degreeStr degree).\n\nLegal Note: Under Article 37 (1) of the Family Code of the Philippines, marriages between direct ancestors and descendants of any degree are considered void from the beginning.")
            legalBases.add("Article 37 (1), Family Code of the Philippines")
        }

        // Full or half siblings
        if (bloodResult.category == BloodRelationshipEngine.BloodCategory.COLLATERAL && bloodResult.degree == 2) {
            failures.add(SpouseValidationFailureReason.SIBLING_CONSANGUINITY)
            val isFull = isFullSibling(personA, personB)
            val sibType = if (isFull) "Full Siblings" else "Half Siblings"
            failureMessages.add("${personA.firstName} and ${personB.firstName} cannot be listed as husband and wife because they are $sibType (sharing a biological parent).\n\nLegal Note: Under Article 37 (2) of the Family Code of the Philippines, marriages between brothers and sisters (whether full or half blood) are void from the beginning.")
            legalBases.add("Article 37 (2), Family Code of the Philippines")
        }

        // Collateral up to 4th civil degree
        if (bloodResult.category == BloodRelationshipEngine.BloodCategory.COLLATERAL && bloodResult.degree in 3..4) {
            failures.add(SpouseValidationFailureReason.COLLATERAL_CONSANGUINITY_4TH_DEGREE)
            val degreeStr = "${bloodResult.degree}${getOrdinalSuffix(bloodResult.degree)}"
            val mrcaName = bloodResult.commonAncestor?.let { "${it.firstName} ${it.lastName}" } ?: "a common biological ancestor"
            val displayLabel = when (bloodResult.degree) {
                3 -> "Uncle/Aunt & Niece/Nephew"
                4 -> if (bloodResult.generationsA == 2 && bloodResult.generationsB == 2) "First Cousins" else "Great-Uncle/Aunt & Grandniece/Nephew"
                else -> bloodResult.relationshipLabel
            }
            failureMessages.add("${personA.firstName} and ${personB.firstName} cannot be listed as husband and wife because they are close family relatives ($displayLabel — $degreeStr degree apart through $mrcaName).\n\nLegal Note: Under Article 38 (1) of the Family Code of the Philippines, marriages between close blood relatives up to the 4th civil degree are prohibited for public policy and void from the beginning.")
            legalBases.add("Article 38 (1), Family Code of the Philippines")
        }

        // ---------------------------------------------------------------------
        // 6. AFFINITY, STEP-RELATIONSHIP & ADOPTIVE VALIDATION (ART. 38(2)-(8))
        // ---------------------------------------------------------------------
        fun lookupMember(rawId: String?): Person? {
            val clean = rawId?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            return personMap[clean] ?: personMap[clean.lowercase()]
                ?: personMap.values.firstOrNull { isSameId(it.id, clean) }
        }

        val aAdoptParents = personA.allAdoptiveParentIds().mapNotNull { lookupMember(it) }
        val bAdoptParents = personB.allAdoptiveParentIds().mapNotNull { lookupMember(it) }
        val aBioParents = personA.allBiologicalParentIds().mapNotNull { lookupMember(it) }
        val bBioParents = personB.allBiologicalParentIds().mapNotNull { lookupMember(it) }

        val isAdopterAndAdopted = aAdoptParents.any { isSameId(it.id, personB.id) } ||
                bAdoptParents.any { isSameId(it.id, personA.id) }
        val isSpouseOfAdopterAndAdopted = aAdoptParents.any { p ->
            !isSameId(p.id, personB.id) && isNonAnnulledSpouseForAffinity(p, personB)
        } || bAdoptParents.any { p ->
            !isSameId(p.id, personA.id) && isNonAnnulledSpouseForAffinity(p, personA)
        }
        val isAdopterAndSpouseOfAdopted = personMap.values.any { child ->
            val bAdoptsChild = child.hasAdoptiveParent(personB.id)
            val aAdoptsChild = child.hasAdoptiveParent(personA.id)
            (bAdoptsChild && isNonAnnulledSpouseForAffinity(child, personA)) ||
                    (aAdoptsChild && isNonAnnulledSpouseForAffinity(child, personB))
        }
        val isAdoptedAndBioChildOfAdopter = aAdoptParents.any { aP -> bBioParents.any { bP -> isSameId(aP.id, bP.id) } } ||
                bAdoptParents.any { bP -> aBioParents.any { aP -> isSameId(aP.id, bP.id) } }
        val areBothAdoptedBySameAdopter = aAdoptParents.any { aP -> bAdoptParents.any { bP -> isSameId(aP.id, bP.id) } }

        val hasAnyAdoptiveImpediment = isAdopterAndAdopted || isSpouseOfAdopterAndAdopted ||
            isAdopterAndSpouseOfAdopted || isAdoptedAndBioChildOfAdopter || areBothAdoptedBySameAdopter

        // Evaluate Step-Parent (Art. 38(2)) only for biological/step parents (not already Art. 38(4)-(6)),
        // and ignore annulled unions or former marriages that ended before child's birth.
        val isBStepParentOfA = !isAdopterAndAdopted && !isSpouseOfAdopterAndAdopted && (
            aBioParents.any { bp -> isValidStepParentSpouse(bp, personB, personA) } ||
                (isSameId(personA.fatherId, personB.id) && personA.fatherRelationshipType.equals("Step", true)) ||
                (isSameId(personA.motherId, personB.id) && personA.motherRelationshipType.equals("Step", true))
            )
        val isAStepParentOfB = !isAdopterAndAdopted && !isSpouseOfAdopterAndAdopted && (
            bBioParents.any { bp -> isValidStepParentSpouse(bp, personA, personB) } ||
                (isSameId(personB.fatherId, personA.id) && personB.fatherRelationshipType.equals("Step", true)) ||
                (isSameId(personB.motherId, personA.id) && personB.motherRelationshipType.equals("Step", true))
            )

        if (isBStepParentOfA || isAStepParentOfB) {
            failures.add(SpouseValidationFailureReason.STEP_RELATIONSHIP)
            failureMessages.add("${personA.firstName} and ${personB.firstName} cannot be listed as husband and wife because one is the step-parent of the other.\n\nLegal Note: Under Article 38 (2) of the Family Code of the Philippines, marriage between step-parents and step-children is not allowed for public policy and is void from the beginning.")
            legalBases.add("Article 38 (2), Family Code of the Philippines")
        }

        // Lineal In-Law Affinity (Art. 38(3) — Parent-in-Law, Grandparent-in-Law, or any direct lineal ascendant/descendant by affinity)
        // Skip duplicating Art. 38(6) adoptive spouse bar. Check O(1) spouse check first before walking ancestry.
        val directChildInLawOfA = !isAdopterAndSpouseOfAdopted && personMap.values.any {
            !isSameId(it.id, personA.id) && !isSameId(it.id, personB.id) &&
                isNonAnnulledSpouseForAffinity(it, personB) && it.hasBiologicalParent(personA.id)
        }
        val directChildInLawOfB = !isAdopterAndSpouseOfAdopted && personMap.values.any {
            !isSameId(it.id, personA.id) && !isSameId(it.id, personB.id) &&
                isNonAnnulledSpouseForAffinity(it, personA) && it.hasBiologicalParent(personB.id)
        }
        val isBLinealInLawOfA = directChildInLawOfA || (!isAdopterAndSpouseOfAdopted && personMap.values.any {
            !isSameId(it.id, personA.id) && !isSameId(it.id, personB.id) &&
                isNonAnnulledSpouseForAffinity(it, personB) &&
                isBiologicalDescendantOf(it, personA.id, personMap)
        })
        val isALinealInLawOfB = directChildInLawOfB || (!isAdopterAndSpouseOfAdopted && personMap.values.any {
            !isSameId(it.id, personA.id) && !isSameId(it.id, personB.id) &&
                isNonAnnulledSpouseForAffinity(it, personA) &&
                isBiologicalDescendantOf(it, personB.id, personMap)
        })
        if (isBLinealInLawOfA || isALinealInLawOfB) {
            val isDirectParentInLaw = directChildInLawOfA || directChildInLawOfB
            val rolePhrase = if (isDirectParentInLaw) {
                "parent-in-law and child-in-law"
            } else {
                "direct lineal in-laws (such as grandparent-in-law and grandchild-in-law)"
            }
            failures.add(SpouseValidationFailureReason.AFFINITY_IN_LAW)
            failureMessages.add("${personA.firstName} and ${personB.firstName} cannot be listed as husband and wife because they are $rolePhrase.\n\nLegal Note: Under Article 38 (3) of the Family Code of the Philippines, marriage between direct lineal parents-in-law/ascendants-in-law and children-in-law/descendants-in-law is not allowed for public policy and is void from the beginning.")
            legalBases.add("Article 38 (3), Family Code of the Philippines")
        }

        val bloodSuffix = if (bloodResult.isBloodRelated) "" else " (0% biological blood)"
        val adoptiveReasonDetail = when {
            isAdopterAndAdopted -> "one is recorded as the adoptive parent of the other$bloodSuffix"
            isSpouseOfAdopterAndAdopted -> "one is the spouse or surviving spouse of the other's adoptive parent$bloodSuffix"
            isAdopterAndSpouseOfAdopted -> "one is the adoptive parent of the other's spouse or late spouse$bloodSuffix"
            isAdoptedAndBioChildOfAdopter -> "one is an adopted child and the other is a child of the same adoptive parent$bloodSuffix"
            areBothAdoptedBySameAdopter -> "both were adopted by the same adoptive parent$bloodSuffix"
            else -> null
        }

        if (adoptiveReasonDetail != null) {
            failures.add(SpouseValidationFailureReason.ADOPTIVE_RELATIONSHIP)
            failureMessages.add("${personA.firstName} and ${personB.firstName} cannot be listed as husband and wife because $adoptiveReasonDetail.\n\nLegal Note: Under Article 38 (4)–(8) of the Family Code of the Philippines, marriage between these adoptive family members is prohibited for public policy and void from the beginning.")
            legalBases.add("Article 38 (4)–(8), Family Code of the Philippines (Public Policy)")
        }

        // ---------------------------------------------------------------------
        // 7. COMPILE FINAL RESULT
        // ---------------------------------------------------------------------
        if (failures.isNotEmpty()) {
            val primaryReason = failureMessages.joinToString("\n\n")
            val primaryLegal = legalBases.distinct().joinToString("; ")
            val relType = buildRelationshipTypeLabel(failures, bloodResult, personA, personB)
            val path = if (bloodResult.familyPath.isNotEmpty()) bloodResult.familyPath else listOf(personA, personB)
            val resolvedDegree = if (failures.contains(SpouseValidationFailureReason.ADOPTIVE_RELATIONSHIP) &&
                bloodResult.category == BloodRelationshipEngine.BloodCategory.NO_BLOOD_RELATIONSHIP) {
                0
            } else {
                bloodResult.degree
            }

            return RelationshipValidationResult(
                isAllowed = false,
                reason = primaryReason,
                legalBasis = primaryLegal,
                relationshipType = relType,
                degree = resolvedDegree,
                familyPath = path,
                failedValidations = failures,
                failureMessages = failureMessages
            )
        }

        // Allowed: Collateral from 5th civil degree onward
        if (bloodResult.category == BloodRelationshipEngine.BloodCategory.COLLATERAL && bloodResult.degree >= 5) {
            val degreeStr = "${bloodResult.degree}${getOrdinalSuffix(bloodResult.degree)}"
            val mrcaName = bloodResult.commonAncestor?.let { "${it.firstName} ${it.lastName}" } ?: "a shared biological ancestor"
            val displayLabel = when {
                (bloodResult.generationsA == 2 && bloodResult.generationsB == 3) || (bloodResult.generationsA == 3 && bloodResult.generationsB == 2) -> "First Cousins Once Removed"
                bloodResult.generationsA == 3 && bloodResult.generationsB == 3 -> "Second Cousins"
                else -> bloodResult.relationshipLabel
            }
            return RelationshipValidationResult(
                isAllowed = true,
                reason = "Allowed to marry. Although ${personA.firstName} and ${personB.firstName} share $mrcaName ($displayLabel, $degreeStr degree collateral consanguinity), collateral blood relatives from the fifth civil degree onward have no civil legal impediment under Philippine Family Code Articles 37 and 38.",
                legalBasis = "Articles 37 & 38, Family Code of the Philippines (No Civil Legal Impediment)",
                relationshipType = "$displayLabel ($degreeStr Degree Collateral Consanguinity)",
                degree = bloodResult.degree,
                familyPath = bloodResult.familyPath
            )
        }

        // Allowed: Unrelated individuals
        return RelationshipValidationResult(
            isAllowed = true,
            reason = "Allowed to marry. No biological blood relationship or consanguinity impediment exists between ${personA.firstName} and ${personB.firstName}.",
            legalBasis = "Family Code of the Philippines (Eligible)",
            relationshipType = "Unrelated Persons",
            degree = 0,
            familyPath = emptyList()
        )
    }

    /**
     * Calculates the chronological age of a person in years using their date of birth whenever available.
     * Uses [referenceDate] (defaults to current system time) or death date if deceased.
     * Returns null if birth date is unrecorded.
     */
    fun calculateAge(person: Person, referenceDate: Calendar = Calendar.getInstance()): Int? =
        Companion.calculateAge(person, referenceDate)

    /**
     * Checks whether [person] already has an active/undissolved marriage bond in [personMap].
     * An existing marriage is dissolved only by:
     * - Death of the spouse (isLiving == false or deathDate set)
     * - Legal dissolution (maritalStatus is Widowed, Annulled, or recognized Divorced)
     * Note: Legal Separation ("Separated") under Art. 63(1) does NOT sever the marriage bond!
     */
    fun hasActiveSpouse(
        person: Person,
        candidateSpouseId: String,
        personMap: Map<String, Person>
    ): Pair<Boolean, Person?> {
        val dissolvedStatuses = setOf("divorced", "annulled", "widowed")
        val candidateSpouse = personMap[candidateSpouseId] ?: personMap[candidateSpouseId.trim().lowercase()]
            ?: personMap.values.find { isSameId(it.id, candidateSpouseId) }

        // If candidateSpouse is already recorded as a former spouse of [person] and that marriage
        // ended by death or legal dissolution, validating the historical 1st marriage is not bigamy.
        if (candidateSpouse != null && person.formerSpouseIds.any { isSameId(it, candidateSpouseId) }) {
            val isCandidateEnded = !candidateSpouse.isLiving ||
                candidateSpouse.deathDate.isNotBlank() ||
                candidateSpouse.maritalStatus.trim().lowercase() in dissolvedStatuses
            if (isCandidateEnded) {
                return Pair(false, null)
            }
        }

        // Legal Separation (Art. 63(1)) does NOT dissolve marriage even if spouseId is null/unlisted!
        // Never block a member from their own separated spouse.
        val isOwnSeparatedSpouse = isSameId(person.spouseId, candidateSpouseId) ||
            (candidateSpouse != null && isSameId(candidateSpouse.spouseId, person.id))
        if (person.maritalStatus.trim().equals("Separated", ignoreCase = true) &&
            !isOwnSeparatedSpouse
        ) {
            val sepSpouse = person.spouseId?.let { sId ->
                personMap[sId] ?: personMap[sId.lowercase()] ?: personMap.values.find { isSameId(it.id, sId) }
            }
            if (sepSpouse == null || (sepSpouse.isLiving && sepSpouse.deathDate.isBlank())) {
                return Pair(
                    true,
                    sepSpouse ?: Person(id = person.spouseId ?: "legally_separated", firstName = "their legally separated", lastName = "spouse")
                )
            }
        }

        // Check per-union marriageRecords for another active/separated marriage first
        for (rec in person.marriageRecords) {
            val otherId = rec.spouseId.trim()
            if (otherId.isEmpty() || isSameId(otherId, candidateSpouseId) || isSameId(otherId, person.id)) continue
            val recStatus = rec.status.trim().lowercase()
            if (recStatus in setOf("active", "married", "separated") || recStatus.isBlank()) {
                val otherPartner = personMap[otherId] ?: personMap[otherId.lowercase()]
                    ?: personMap.values.find { isSameId(it.id, otherId) }
                val partnerEnded = otherPartner != null && (
                    !otherPartner.isLiving ||
                        otherPartner.deathDate.isNotBlank() ||
                        otherPartner.maritalStatus.trim().lowercase() in dissolvedStatuses
                    )
                val personSelfEnded = person.maritalStatus.trim().lowercase() in dissolvedStatuses &&
                    !recStatus.equals("separated", ignoreCase = true)
                if (!partnerEnded && !personSelfEnded && rec.endDate.isBlank()) {
                    return Pair(true, otherPartner ?: Person(id = otherId, firstName = "existing", lastName = "spouse"))
                }
            }
        }

        val existingSpouseId = person.spouseId?.trim()
        val directSpouse = if (!existingSpouseId.isNullOrBlank() && !isSameId(existingSpouseId, candidateSpouseId)) {
            personMap[existingSpouseId] ?: personMap[existingSpouseId.lowercase()] ?: personMap.values.find { isSameId(it.id, existingSpouseId) }
        } else null

        val existingSpouse = if (directSpouse != null && directSpouse.isLiving && directSpouse.deathDate.isBlank() &&
            directSpouse.maritalStatus.trim().lowercase() !in dissolvedStatuses
        ) {
            directSpouse
        } else {
            // Check reverse link: someone else in tree pointing to person as their active living spouseId
            personMap.values.find {
                isSameId(it.spouseId, person.id) &&
                    !isSameId(it.id, candidateSpouseId) &&
                    !isSameId(it.id, person.id) &&
                    !person.formerSpouseIds.any { fId -> isSameId(fId, it.id) } &&
                    it.isLiving &&
                    it.deathDate.isBlank() &&
                    it.maritalStatus.trim().lowercase() !in dissolvedStatuses
            } ?: directSpouse
        }

        if (existingSpouse == null) {
            // Check if person has an un-ended marriage status with an unknown/unloaded spouse ID
            if (!existingSpouseId.isNullOrBlank() && !isSameId(existingSpouseId, candidateSpouseId)) {
                val pairRec = person.marriageRecordFor(existingSpouseId)
                val pairDissolved = pairRec?.status?.trim()?.lowercase() in dissolvedStatuses
                if (!pairDissolved && person.maritalStatus.trim().lowercase() !in dissolvedStatuses) {
                    return Pair(true, Person(id = existingSpouseId, firstName = "existing", lastName = "spouse"))
                }
            }
            return Pair(false, null)
        }

        // Check per-union marriageRecord status between person and existingSpouse
        val existingUnionRec = person.marriageRecordFor(existingSpouse.id) ?: existingSpouse.marriageRecordFor(person.id)
        if (existingUnionRec != null && existingUnionRec.status.trim().lowercase() in dissolvedStatuses) {
            return Pair(false, null)
        }

        // 1. Check death of existing spouse
        val isSpouseDeceased = !existingSpouse.isLiving || existingSpouse.deathDate.isNotBlank()
        if (isSpouseDeceased) {
            return Pair(false, null)
        }

        // 2. Check marital status indicating true legal dissolution (Art. 63(1): "Separated" does NOT dissolve!)
        val personStatus = person.maritalStatus.trim().lowercase()
        val spouseStatus = existingSpouse.maritalStatus.trim().lowercase()

        if (personStatus in dissolvedStatuses || spouseStatus in dissolvedStatuses) {
            return Pair(false, null)
        }

        // 3. Case 2 (Retroactive Historical 1st Spouse): If candidateSpouse is DECEASED and passed away
        // strictly BEFORE the current active marriage began, allow recording the historical 1st spouse.
        if (candidateSpouse != null && (!candidateSpouse.isLiving || candidateSpouse.deathDate.isNotBlank())) {
            val currentMarriageDate = existingSpouse.marriageDate.ifBlank { person.marriageDate }
            val candidateDeathDate = candidateSpouse.deathDate
            val candidateMarriageDate = candidateSpouse.marriageDate
            if (candidateDeathDate.isNotBlank() && currentMarriageDate.isNotBlank()) {
                val deathVsCurrentMarriage = compareChronology(candidateDeathDate, currentMarriageDate)
                val firstMarriageVsCurrent = if (candidateMarriageDate.isNotBlank()) {
                    compareChronology(candidateMarriageDate, currentMarriageDate)
                } else -1
                if (deathVsCurrentMarriage != null && deathVsCurrentMarriage < 0 &&
                    (firstMarriageVsCurrent == null || firstMarriageVsCurrent < 0)
                ) {
                    return Pair(false, null)
                }
            }
        }

        return Pair(true, existingSpouse)
    }

    /**
     * Validates that when [remarryingPerson] has a prior spouse in [personMap] (excluding [newPartner]),
     * a newly proposed marriage date with a living [newPartner] does not precede the prior marriage date
     * or occur while the prior spouse was still living (Article 35(4), Family Code of the Philippines).
     */
    fun validatePriorMarriageChronology(
        remarryingPerson: Person,
        newPartner: Person,
        personMap: Map<String, Person>
    ): String? {
        // Only enforce against a living new partner who is NOT already recorded as a historical former spouse
        val isNewPartnerHistorical = remarryingPerson.formerSpouseIds.any { isSameId(it, newPartner.id) } &&
            (!newPartner.isLiving || newPartner.deathDate.isNotBlank())
        if (isNewPartnerHistorical || !newPartner.isLiving || newPartner.deathDate.isNotBlank()) {
            return null
        }

        // Find all prior spouses of remarryingPerson (excluding newPartner)
        val priorSpouses = mutableListOf<Person>()
        for (sId in remarryingPerson.allSpouseIds()) {
            if (isSameId(sId, newPartner.id) || isSameId(sId, remarryingPerson.id)) continue
            val sp = personMap[sId] ?: personMap[sId.trim().lowercase()]
                ?: personMap.values.find { isSameId(it.id, sId) }
            if (sp != null && priorSpouses.none { isSameId(it.id, sp.id) }) {
                priorSpouses.add(sp)
            }
        }
        for (other in personMap.values) {
            if (isSameId(other.id, newPartner.id) || isSameId(other.id, remarryingPerson.id)) continue
            if (other.hasSpouseId(remarryingPerson.id) && priorSpouses.none { isSameId(it.id, other.id) }) {
                priorSpouses.add(other)
            }
        }
        if (priorSpouses.isEmpty()) return null

        for (prior in priorSpouses) {
            val priorRec = remarryingPerson.marriageRecordFor(prior.id) ?: prior.marriageRecordFor(remarryingPerson.id)
            val proposedRec = remarryingPerson.marriageRecordFor(newPartner.id) ?: newPartner.marriageRecordFor(remarryingPerson.id)
            val priorMDate = priorRec?.startDate?.takeIf { it.isNotBlank() } ?: prior.marriageDate.trim()
            val priorEndDate = priorRec?.endDate?.takeIf { it.isNotBlank() } ?: prior.deathDate.trim()
            val proposedMDate = when {
                proposedRec != null && proposedRec.startDate.isNotBlank() -> proposedRec.startDate.trim()
                newPartner.marriageDate.isNotBlank() -> newPartner.marriageDate.trim()
                remarryingPerson.marriageDate.isNotBlank() &&
                    !remarryingPerson.marriageDate.trim().equals(priorMDate, ignoreCase = true) ->
                    remarryingPerson.marriageDate.trim()
                else -> ""
            }
            if (proposedMDate.isBlank()) continue

            // Rule 1: Proposed marriage date with new spouse is earlier than or equal to prior marriage date
            if (priorMDate.isNotBlank()) {
                val cmpMarriage = compareChronology(proposedMDate, priorMDate)
                if (cmpMarriage != null && cmpMarriage <= 0) {
                    return "Chronological & Legal Conflict (Article 35(4), Family Code): The marriage date ($proposedMDate) between ${remarryingPerson.firstName} ${remarryingPerson.lastName} and ${newPartner.firstName} ${newPartner.lastName} cannot be earlier than or on the same date as ${remarryingPerson.firstName}'s prior marriage to ${prior.firstName} ${prior.lastName} ($priorMDate). Under Philippine law, a remarriage after widowhood or dissolution must take place after the prior marriage ended."
                }
            }

            // Rule 2: Proposed marriage date with new spouse is earlier than or on prior spouse's passing/dissolution date
            if (priorEndDate.isNotBlank()) {
                val cmpDeath = compareChronology(proposedMDate, priorEndDate)
                if (cmpDeath != null && cmpDeath <= 0) {
                    val priorMTag = if (priorMDate.isNotBlank()) " (married on $priorMDate)" else ""
                    return "Chronological & Legal Conflict (Article 35(4), Family Code): ${remarryingPerson.firstName} ${remarryingPerson.lastName} cannot marry ${newPartner.firstName} ${newPartner.lastName} on $proposedMDate because their prior marriage to ${prior.firstName} ${prior.lastName} remained active until $priorEndDate$priorMTag. Under Article 35(4) of the Family Code of the Philippines, a marriage contracted while a prior marriage remains active is bigamous and void from the beginning."
                }
            }
        }
        return null
    }

    private fun isNonAnnulledSpouseForAffinity(a: Person, b: Person): Boolean {
        if (!a.hasSpouseId(b.id) && !b.hasSpouseId(a.id)) return false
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

    private fun isValidStepParentSpouse(parent: Person, spouse: Person, child: Person): Boolean {
        if (!isNonAnnulledSpouseForAffinity(parent, spouse)) return false
        if (isSameId(parent.id, spouse.id)) return false
        if (child.birthDate.isNotBlank()) {
            val rec = parent.marriageRecordFor(spouse.id) ?: spouse.marriageRecordFor(parent.id)
            val endDate = rec?.endDate?.takeIf { it.isNotBlank() }
                ?: spouse.deathDate.takeIf { !spouse.isLiving && it.isNotBlank() }
                ?: parent.deathDate.takeIf { !parent.isLiving && it.isNotBlank() }
                ?: ""
            if (endDate.isNotBlank()) {
                val cmp = compareChronology(endDate, child.birthDate)
                if (cmp != null && cmp < 0) return false
            }
        }
        return true
    }

    private fun compareChronology(dateA: String, dateB: String): Int? {
        val calA = parseDateToCalendar(dateA)
        val calB = parseDateToCalendar(dateB)
        if (calA != null && calB != null) {
            return calA.timeInMillis.compareTo(calB.timeInMillis)
        }
        val yrA = extractYear(dateA)
        val yrB = extractYear(dateB)
        if (yrA != null && yrB != null) {
            return yrA.compareTo(yrB)
        }
        return null
    }

    private fun parseDateToCalendar(dateStr: String): Calendar? = Companion.parseDateToCalendar(dateStr)

    private fun extractYear(dateStr: String): Int? = Companion.extractYear(dateStr)

    private fun buildRelationshipTypeLabel(
        failures: List<SpouseValidationFailureReason>,
        bloodResult: BloodRelationshipEngine.BloodRelationshipResult,
        personA: Person,
        personB: Person
    ): String {
        if (failures.size == 1) {
            return when (failures.first()) {
                SpouseValidationFailureReason.SELF_MARRIAGE -> "Self"
                SpouseValidationFailureReason.MINIMUM_AGE -> "Underage Member"
                SpouseValidationFailureReason.GENDER_NOT_ALLOWED -> "Same-Gender Union"
                SpouseValidationFailureReason.ACTIVE_SPOUSE_EXISTS -> "Active Existing Marriage"
                SpouseValidationFailureReason.PARENT_SPOUSE_CONFLICT -> "Biological Parent and Child (Lineal)"
                SpouseValidationFailureReason.LINEAL_CONSANGUINITY -> {
                    val lineDesc = when (bloodResult.degree) {
                        1 -> "Parent and Child"
                        2 -> "Grandparent and Grandchild"
                        3 -> "Great-Grandparent and Great-Grandchild"
                        else -> "${bloodResult.degree}-generation Direct Lineal Descendant"
                    }
                    "$lineDesc (Lineal Consanguinity)"
                }
                SpouseValidationFailureReason.SIBLING_CONSANGUINITY -> {
                    val isFull = isFullSibling(personA, personB)
                    val sibType = if (isFull) "Full Siblings" else "Half Siblings"
                    "$sibType (2nd Degree Collateral Consanguinity)"
                }
                SpouseValidationFailureReason.COLLATERAL_CONSANGUINITY_4TH_DEGREE -> {
                    val degreeStr = "${bloodResult.degree}${getOrdinalSuffix(bloodResult.degree)}"
                    val displayLabel = when (bloodResult.degree) {
                        3 -> "Uncle/Aunt & Niece/Nephew"
                        4 -> if (bloodResult.generationsA == 2 && bloodResult.generationsB == 2) "First Cousins" else "Great-Uncle/Aunt & Grandniece/Nephew"
                        else -> bloodResult.relationshipLabel
                    }
                    "$displayLabel ($degreeStr Degree Collateral Consanguinity)"
                }
                SpouseValidationFailureReason.STEP_RELATIONSHIP -> "Step-Parent and Step-Child"
                SpouseValidationFailureReason.AFFINITY_IN_LAW -> "Parent-in-Law and Child-in-Law"
                SpouseValidationFailureReason.ADOPTIVE_RELATIONSHIP ->
                    if (bloodResult.isBloodRelated) "Adoptive Family Relationship (Public Policy Bar)"
                    else "Adoptive Family Relationship (0% Blood · Public Policy Bar)"
                SpouseValidationFailureReason.IMPOSSIBLE_CYCLE -> "Impossible Ancestry Cycle"
                SpouseValidationFailureReason.MARRIAGE_AFTER_DEATH -> "Post-Mortem Marriage Error"
                SpouseValidationFailureReason.CHRONOLOGICAL_LIFESPAN_CONFLICT -> "Chronological Lifespan Conflict"
            }
        }

        val labels = mutableListOf<String>()
        if (failures.contains(SpouseValidationFailureReason.MINIMUM_AGE)) labels.add("Underage Member")
        if (failures.contains(SpouseValidationFailureReason.GENDER_NOT_ALLOWED)) labels.add("Same-Gender Union")
        if (failures.contains(SpouseValidationFailureReason.ACTIVE_SPOUSE_EXISTS)) labels.add("Active Existing Marriage")
        if (failures.contains(SpouseValidationFailureReason.PARENT_SPOUSE_CONFLICT)) labels.add("Parent-Spouse Conflict")
        if (failures.contains(SpouseValidationFailureReason.LINEAL_CONSANGUINITY)) labels.add("Lineal Relatives")
        if (failures.contains(SpouseValidationFailureReason.SIBLING_CONSANGUINITY)) {
            val isFull = isFullSibling(personA, personB)
            labels.add(if (isFull) "Full Siblings" else "Half Siblings")
        }
        if (failures.contains(SpouseValidationFailureReason.COLLATERAL_CONSANGUINITY_4TH_DEGREE)) labels.add("Collateral Relatives (4th Degree or Below)")
        if (failures.contains(SpouseValidationFailureReason.STEP_RELATIONSHIP)) labels.add("Step-Relation")
        if (failures.contains(SpouseValidationFailureReason.AFFINITY_IN_LAW)) labels.add("In-Law Relation")
        if (failures.contains(SpouseValidationFailureReason.ADOPTIVE_RELATIONSHIP)) {
            labels.add(if (bloodResult.isBloodRelated) "Adoptive Relation" else "Adoptive Relation (0% Blood)")
        }
        if (failures.contains(SpouseValidationFailureReason.MARRIAGE_AFTER_DEATH)) labels.add("Marriage After Death")
        if (failures.contains(SpouseValidationFailureReason.CHRONOLOGICAL_LIFESPAN_CONFLICT)) labels.add("Chronological Lifespan Conflict")
        return labels.joinToString(", ").ifEmpty { "Prohibited Spouse Relationship" }
    }

    // =========================================================================
    // SECTION 2: PARENT-CHILD & ANCESTRY VALIDATION
    // =========================================================================

    /**
     * Validates whether [parentId] can be linked as a parent of [childId].
     * Evaluates Rules 5, 6, 7, and 8.
     *
     * @param parentId The ID of the proposed parent.
     * @param childId The ID of the proposed child.
     * @param relationshipType "Biological" or "Adoptive".
     * @param personMap Complete lookup map of individuals in the family tree.
     * @return [RelationshipValidationResult] containing permission status, reason, legal citation, degree, and path.
     */
    fun validateParentChildConnection(
        parentId: String,
        childId: String,
        relationshipType: String = "Biological",
        personMap: Map<String, Person>
    ): RelationshipValidationResult {
        val parent = personMap[parentId]
            ?: throw IllegalArgumentException("Parent ($parentId) not found in family tree.")
        val child = personMap[childId]
            ?: throw IllegalArgumentException("Child ($childId) not found in family tree.")

        // ---------------------------------------------------------------------
        // RULE 6: A person cannot become their own ancestor or descendant
        // ---------------------------------------------------------------------
        if (parentId.trim().equals(childId.trim(), ignoreCase = true)) {
            return RelationshipValidationResult(
                isAllowed = false,
                reason = "A person cannot become their own ancestor or descendant. ${parent.firstName} ${parent.lastName} cannot be linked as their own parent.",
                legalBasis = "Universal Genealogical Graph Integrity",
                relationshipType = "Self-Parenting (Self-Cycle)",
                degree = 0,
                familyPath = listOf(parent)
            )
        }

        // ---------------------------------------------------------------------
        // RULE 5: A person cannot be linked as both parent and spouse
        // ---------------------------------------------------------------------
        val areSpouses = parent.hasSpouseId(child.id) || child.hasSpouseId(parent.id)
        if (areSpouses) {
            val isBio = isBiological(relationshipType)
            return RelationshipValidationResult(
                isAllowed = false,
                reason = if (isBio) {
                    "A person cannot be linked as both biological parent and spouse of the same person. ${parent.firstName} ${parent.lastName} and ${child.firstName} ${child.lastName} are already registered as spouses."
                } else {
                    "A person cannot be linked as both adoptive parent and spouse of the same person. ${parent.firstName} ${parent.lastName} and ${child.firstName} ${child.lastName} have a recorded marital link."
                },
                legalBasis = if (isBio) {
                    "Article 37 (1), Family Code of the Philippines & Universal Genealogical Integrity"
                } else {
                    "Article 38 (4), Family Code of the Philippines & Universal Genealogical Integrity"
                },
                relationshipType = if (isBio) "Spouse as Biological Parent" else "Spouse as Adoptive Parent",
                degree = 1,
                familyPath = listOf(parent, child)
            )
        }

        // ---------------------------------------------------------------------
        // RULE 7: Family connections must not create impossible cycles
        // (e.g., child becoming parent of their own parent, or loop ancestry)
        // ---------------------------------------------------------------------
        val cyclePath = findAncestryPath(ancestorId = child.id, descendantId = parent.id, personMap = personMap)
        if (cyclePath != null && cyclePath.isNotEmpty()) {
            // cyclePath is [parent (descendant), ..., child (ancestor)]. Appending parent gives the closed cycle loop.
            val fullLoop = cyclePath + parent
            val cycleLength = cyclePath.size - 1
            val cycleDesc = if (cycleLength == 1) {
                "${child.firstName} is already registered as the parent of ${parent.firstName}"
            } else {
                "${child.firstName} is already an ancestor (${cycleLength} generations up) of ${parent.firstName}"
            }
            return RelationshipValidationResult(
                isAllowed = false,
                reason = "Family connections must not create impossible cycles, such as a child becoming the parent of their own parent. $cycleDesc. Linking ${parent.firstName} as parent of ${child.firstName} creates a circular ancestry loop.",
                legalBasis = "Universal Genealogical Graph Integrity (Cycle Prevention)",
                relationshipType = "Impossible Ancestry Cycle",
                degree = cycleLength,
                familyPath = fullLoop
            )
        }

        // ---------------------------------------------------------------------
        // RULE 8: Son-in-law or daughter-in-law must be connected as spouse of
        // an existing child; NEVER as a biological child of the parent-in-law.
        // ---------------------------------------------------------------------
        if (isBiological(relationshipType)) {
            // Case 8A: Candidate child is married to an existing child of parent
            val parentChildren = personMap.values.filter {
                isSameId(it.fatherId, parent.id) || isSameId(it.motherId, parent.id)
            }
            for (pChild in parentChildren) {
                if (pChild.hasSpouseId(child.id) || child.hasSpouseId(pChild.id)) {
                    val inLawTitle = if (child.gender.equals("female", ignoreCase = true)) "daughter-in-law" else "son-in-law"
                    val inLawLabel = if (child.gender.equals("female", ignoreCase = true)) "Daughter-in-Law" else "Son-in-Law"
                    val childName = "${child.firstName} ${child.lastName}".trim()
                    val parentName = "${parent.firstName} ${parent.lastName}".trim()
                    val spouseChildName = "${pChild.firstName} ${pChild.lastName}".trim()

                    return RelationshipValidationResult(
                        isAllowed = false,
                        reason = "A son-in-law or daughter-in-law must be connected as the spouse of an existing child. They must never be connected as a biological child of the parent-in-law. $childName is the $inLawTitle of $parentName (married to $parentName's child, $spouseChildName).",
                        legalBasis = "Article 38 (3), Family Code of the Philippines & Philippine Family Law on Affinity",
                        relationshipType = "$inLawLabel (Affinity)",
                        degree = 1,
                        familyPath = listOf(parent, pChild, child)
                    )
                }
            }

            // Case 8B: Parent is married to an existing child of child (inversion of in-law)
            val childChildren = personMap.values.filter {
                isSameId(it.fatherId, child.id) || isSameId(it.motherId, child.id)
            }
            for (cChild in childChildren) {
                if (cChild.hasSpouseId(parent.id) || parent.hasSpouseId(cChild.id)) {
                    val inLawTitle = if (parent.gender.equals("female", ignoreCase = true)) "daughter-in-law" else "son-in-law"
                    val inLawLabel = if (parent.gender.equals("female", ignoreCase = true)) "Daughter-in-Law" else "Son-in-Law"
                    val parentName = "${parent.firstName} ${parent.lastName}".trim()
                    val childName = "${child.firstName} ${child.lastName}".trim()
                    val spouseChildName = "${cChild.firstName} ${cChild.lastName}".trim()

                    return RelationshipValidationResult(
                        isAllowed = false,
                        reason = "A son-in-law or daughter-in-law must be connected as the spouse of an existing child. They must never be connected as a biological parent of their parent-in-law. $parentName is the $inLawTitle of $childName (married to $childName's child, $spouseChildName).",
                        legalBasis = "Article 38 (3), Family Code of the Philippines & Philippine Family Law on Affinity",
                        relationshipType = "$inLawLabel (Affinity)",
                        degree = 1,
                        familyPath = listOf(child, cChild, parent)
                    )
                }
            }
        }

        // ---------------------------------------------------------------------
        // ALLOWED PARENT-CHILD CONNECTION
        // ---------------------------------------------------------------------
        return RelationshipValidationResult(
            isAllowed = true,
            reason = "Valid parent-child connection. No cycles, in-law conflicts, or biological incest impediments detected.",
            legalBasis = "Genealogical Graph Integrity (Valid)",
            relationshipType = "$relationshipType Parent and Child",
            degree = 1,
            familyPath = listOf(parent, child)
        )
    }

    // =========================================================================
    // GRAPH HELPER METHODS
    // =========================================================================

    /**
     * Discovers a directed ancestry path from [ancestorId] down to [descendantId].
     * Returns the ordered list of persons: [ancestor, ..., descendant], or null if no path exists.
     */
    fun findAncestryPath(
        ancestorId: String,
        descendantId: String,
        personMap: Map<String, Person>
    ): List<Person>? {
        if (ancestorId.isBlank() || descendantId.isBlank()) return null
        val targetAncestorId = ancestorId.trim().lowercase()
        val startDescendant = personMap[descendantId] ?: return null

        data class SearchNode(val person: Person, val path: List<Person>)
        val queue = ArrayDeque<SearchNode>()
        val visited = mutableSetOf(startDescendant.id.trim().lowercase())

        queue.add(SearchNode(startDescendant, listOf(startDescendant)))

        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            val currentPerson = current.person

            // Ascend across both biological and adoptive parents to catch any cycle
            val parents = currentPerson.allParentIds().mapNotNull { pid ->
                personMap[pid] ?: personMap.values.firstOrNull { isSameId(it.id, pid) }
            }

            for (p in parents) {
                if (p.id.trim().lowercase() == targetAncestorId) {
                    return current.path + p // Returns [descendant, ..., ancestor]
                }

                if (visited.add(p.id.trim().lowercase())) {
                    queue.add(SearchNode(p, current.path + p))
                }
            }
        }

        return null
    }

    private fun isBiologicalDescendantOf(
        descendant: Person,
        ancestorId: String,
        personMap: Map<String, Person>
    ): Boolean {
        if (ancestorId.isBlank() || isSameId(descendant.id, ancestorId)) return false
        val visited = HashSet<String>()
        val queue = ArrayDeque<Person>()
        queue.add(descendant)
        visited.add(descendant.id.trim().lowercase())
        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            val bioParentIds = listOfNotNull(
                current.effectiveBiologicalFatherId(),
                current.effectiveBiologicalMotherId()
            )
            for (pid in bioParentIds) {
                if (isSameId(pid, ancestorId)) return true
                val parent = personMap[pid] ?: personMap[pid.trim()]
                    ?: personMap.values.firstOrNull { isSameId(it.id, pid) }
                    ?: continue
                val key = parent.id.trim().lowercase()
                if (visited.add(key)) {
                    queue.add(parent)
                }
            }
        }
        return false
    }

    private fun isFullSibling(a: Person, b: Person): Boolean {
        val sameFather = !a.fatherId.isNullOrBlank() && !b.fatherId.isNullOrBlank() &&
                isSameId(a.fatherId, b.fatherId) && isBiological(a.fatherRelationshipType) && isBiological(b.fatherRelationshipType)
        val sameMother = !a.motherId.isNullOrBlank() && !b.motherId.isNullOrBlank() &&
                isSameId(a.motherId, b.motherId) && isBiological(a.motherRelationshipType) && isBiological(b.motherRelationshipType)
        return sameFather && sameMother
    }

    private fun isSameId(id1: String?, id2: String?): Boolean {
        if (id1.isNullOrBlank() || id2.isNullOrBlank()) return false
        return id1.trim().equals(id2.trim(), ignoreCase = true)
    }

    private fun isBiological(relType: String?): Boolean {
        return relType.isNullOrBlank() || relType.equals("Biological", ignoreCase = true)
    }

    private fun isAdoptive(relType: String?): Boolean {
        return !relType.isNullOrBlank() &&
            (relType.equals("Adoptive", ignoreCase = true) || relType.equals("Adopted", ignoreCase = true))
    }

    private fun getOrdinalSuffix(n: Int): String {
        return when {
            n % 100 in 11..13 -> "th"
            n % 10 == 1 -> "st"
            n % 10 == 2 -> "nd"
            n % 10 == 3 -> "rd"
            else -> "th"
        }
    }
}

