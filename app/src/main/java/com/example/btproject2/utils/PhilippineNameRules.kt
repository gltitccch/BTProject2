package com.example.btproject2.utils

import com.example.btproject2.models.Person

/**
 * Pure Kotlin central naming utility grounded in Philippine Civil Code naming conventions
 * (Civil Code Articles 364–370, Article 176, RA 9255, and Supreme Court Alanis III v. CA, 2020).
 *
 * All parent-based name derivations are strictly optional suggestions — manual user overrides
 * are always respected so modern preferences (Father's Only, Mother's Only, Custom) work seamlessly.
 */
object PhilippineNameRules {

    enum class SurnameStyle {
        STANDARD_PH,
        FATHER_ONLY,
        MOTHER_ONLY,
        CUSTOM
    }

    val STANDARD_SUFFIXES = listOf("None", "Jr.", "Sr.", "II", "III", "IV")

    private val LOWERCASE_PARTICLES = setOf("de", "del", "dela", "las", "los", "van", "von", "da", "dos", "la", "y", "ng")
    private val LEADING_SURNAME_PARTICLES = setOf("de", "del", "dela", "van", "von", "da", "dos")

    // Letters (ASCII + Latin accented including Ñ/ñ), spaces, hyphens, apostrophes, periods.
    private val VALID_NAME_REGEX = Regex("^[A-Za-zÀ-ÖØ-öø-ÿ.'\\- ]+$")

    /**
     * Normalizes common generational suffixes consistently across forms, comparisons, and dedup.
     * Blank or "None" maps to "".
     */
    fun normalizeSuffix(raw: String): String {
        val cleaned = raw.trim().replace("\\s+".toRegex(), " ")
        if (cleaned.isEmpty() || cleaned.equals("none", ignoreCase = true)) return ""
        return when (cleaned.lowercase().trimEnd('.')) {
            "jr" -> "Jr."
            "sr" -> "Sr."
            "ii", "2", "2nd" -> "II"
            "iii", "3", "3rd" -> "III"
            "iv", "4", "4th" -> "IV"
            "v", "5", "5th" -> "V"
            "vi", "6", "6th" -> "VI"
            "i" -> "I"
            "esq" -> "Esq."
            else -> cleaned
        }
    }

    /**
     * Formats personal names to clean Title Case while preserving Spanish/Filipino particles
     * both inside full names ("juan de la cruz" -> "Juan de la Cruz") and at the start of
     * standalone compound surnames ("de la cruz" -> "de la Cruz", "del rosario" -> "del Rosario").
     */
    fun toTitleCaseName(raw: String): String {
        val collapsed = raw.trim().replace("\\s+".toRegex(), " ")
        if (collapsed.isEmpty()) return ""
        val tokens = collapsed.split(" ")
        val lastIdx = tokens.lastIndex
        return tokens.mapIndexed { idx, token ->
            val lower = token.lowercase()
            if (token.isEmpty()) {
                token
            } else if (idx < lastIdx && ((idx > 0 && lower in LOWERCASE_PARTICLES) || (idx == 0 && lower in LEADING_SURNAME_PARTICLES))) {
                lower
            } else if (token.contains("-")) {
                token.split("-").joinToString("-") { sub ->
                    capitalizeWordSegment(sub)
                }
            } else if (token.contains("'")) {
                token.split("'").joinToString("'") { sub ->
                    capitalizeWordSegment(sub)
                }
            } else {
                capitalizeWordSegment(token)
            }
        }.joinToString(" ")
    }

    private fun capitalizeWordSegment(segment: String): String {
        if (segment.isEmpty()) return ""
        return segment.lowercase().replaceFirstChar { it.uppercaseChar() }
    }

    /**
     * Validates a name input field. Rejects digits and illegal symbols while permitting
     * accented letters (including Ñ/ñ), hyphens, apostrophes, periods, and blank optional fields.
     * Returns an error message string if invalid, or null if valid.
     */
    fun validateNameField(value: String, fieldLabel: String, required: Boolean): String? {
        val trimmed = value.trim().replace("\\s+".toRegex(), " ")
        if (trimmed.isEmpty()) {
            return if (required) "$fieldLabel is required." else null
        }
        if (trimmed.any { it.isDigit() }) {
            return "$fieldLabel cannot contain numbers."
        }
        if (!VALID_NAME_REGEX.matches(trimmed)) {
            return "$fieldLabel contains invalid characters (use letters, spaces, -, ', or . only)."
        }
        val letterCount = trimmed.count { it.isLetter() }
        if (letterCount == 0) {
            return "Please enter valid letters for $fieldLabel."
        }
        return null
    }

    /**
     * Suggests (Middle Name, Last Name) for a child based on optional [style] and linked parents.
     * For [SurnameStyle.CUSTOM], returns empty pair — callers preserve user input unchanged.
     */
    fun suggestChildNames(
        father: Person?,
        mother: Person?,
        style: SurnameStyle
    ): Pair<String, String> {
        val fatherLast = father?.lastName?.trim().orEmpty()
        val motherBirth = mother?.effectiveBirthSurname.orEmpty()

        return when (style) {
            SurnameStyle.STANDARD_PH -> when {
                father != null && mother != null -> motherBirth to fatherLast
                mother != null -> "" to motherBirth // Civil Code Art. 176: solo mother -> blank middle name
                father != null -> "" to fatherLast
                else -> "" to ""
            }
            SurnameStyle.FATHER_ONLY -> "" to fatherLast
            SurnameStyle.MOTHER_ONLY -> "" to motherBirth
            SurnameStyle.CUSTOM -> "" to ""
        }
    }

    /**
     * Non-blocking gentle warning for generational suffixes ("Jr." / "Sr.").
     * Returns null when everything looks typical or suffix is blank.
     */
    fun softSuffixWarning(gender: String, suffix: String, father: Person?): String? {
        val norm = normalizeSuffix(suffix)
        if (norm.isEmpty()) return null
        val isFemale = gender.equals("Female", ignoreCase = true)
        if (isFemale && (norm == "Jr." || norm == "Sr.")) {
            return "\"$norm\" is typically used for male descendants sharing a father's full name. Double-check against their birth record — you can still save if accurate."
        }
        if (!isFemale && norm == "Jr.") {
            if (father == null) {
                return "\"Jr.\" usually matches a linked father's exact full name. No father is linked yet — still allowed to save."
            }
            val fatherFn = father.firstName.trim()
            if (fatherFn.isNotEmpty() && norm == "Jr.") {
                // Suffix alone doesn't include child's first name here, keep check general if father isn't matching elsewhere
                return null
            }
        }
        return null
    }

    /**
     * Overload when child's firstName is also known so we can compare father's firstName directly.
     */
    fun softSuffixWarning(
        childFirstName: String,
        gender: String,
        suffix: String,
        father: Person?
    ): String? {
        val norm = normalizeSuffix(suffix)
        if (norm.isEmpty()) return null
        val isFemale = gender.equals("Female", ignoreCase = true)
        if (isFemale && (norm == "Jr." || norm == "Sr.")) {
            return "\"$norm\" is typically used for male descendants sharing a father's full name. Double-check against their birth record — you can still save if accurate."
        }
        if (!isFemale && norm == "Jr.") {
            if (father == null) {
                return "\"Jr.\" normally matches a linked father's full name. You can still save if accurate."
            }
            val fFirst = father.firstName.trim()
            val cFirst = childFirstName.trim()
            if (fFirst.isNotEmpty() && cFirst.isNotEmpty() && !fFirst.equals(cFirst, ignoreCase = true)) {
                return "\"Jr.\" normally shares the father's first name (${father.standardDisplayName}). You can still save if accurate."
            }
        }
        return null
    }
}
