package com.example.btproject2.utils

import com.example.btproject2.models.Person

class DuplicateDetector {

    fun findPossibleDuplicates(
        newPerson: Person,
        existingPersons: List<Person>,
        threshold: Double = 0.85
    ): List<Person> {
        return existingPersons.filter { existing ->
            // Cousin Disambiguation: If both individuals have distinct middle names, they are distinct cousins
            val midNew = newPerson.middleName.trim().lowercase()
            val midEx = existing.middleName.trim().lowercase()
            if (midNew.isNotEmpty() && midEx.isNotEmpty() && midNew != midEx) {
                return@filter false
            }

            // Suffix Disambiguation: e.g., "Juan Sr." vs "Juan Jr." or "Juan" vs "Juan Jr." are distinct generations
            val sufNew = resolveEffectiveSuffix(newPerson)
            val sufEx = resolveEffectiveSuffix(existing)
            if (sufNew != sufEx) {
                return@filter false
            }

            // Gender Disambiguation: Male and Female profiles cannot be the same individual
            val genNew = newPerson.gender.trim().lowercase()
            val genEx = existing.gender.trim().lowercase()
            if (genNew.isNotEmpty() && genEx.isNotEmpty() && genNew != genEx) {
                return@filter false
            }

            // Birth-Year Disambiguation: divergent birth years (> 2 years apart) are distinct relatives/generations
            val birthYrNew = com.example.btproject2.engine.FamilyLinkValidator.extractYear(newPerson.birthDate)
            val birthYrEx = com.example.btproject2.engine.FamilyLinkValidator.extractYear(existing.birthDate)
            if (birthYrNew != null && birthYrEx != null && kotlin.math.abs(birthYrNew - birthYrEx) > 2) {
                return@filter false
            }

            // If both have distinct biological fathers or distinct biological mothers recorded, they are distinct relatives
            val fNew = newPerson.fatherId?.trim()
            val fEx = existing.fatherId?.trim()
            if (!fNew.isNullOrBlank() && !fEx.isNullOrBlank() && !fNew.equals(fEx, ignoreCase = true)) {
                return@filter false
            }
            val mNew = newPerson.motherId?.trim()
            val mEx = existing.motherId?.trim()
            if (!mNew.isNullOrBlank() && !mEx.isNullOrBlank() && !mNew.equals(mEx, ignoreCase = true)) {
                return@filter false
            }

            val similarity = calculateSimilarity(
                "${newPerson.firstName} ${newPerson.lastName}",
                "${existing.firstName} ${existing.lastName}"
            )
            similarity >= threshold
        }
    }

    private fun calculateSimilarity(str1: String, str2: String): Double {
        val s1 = str1.lowercase().trim()
        val s2 = str2.lowercase().trim()

        if (s1 == s2) return 1.0
        if (s1.isEmpty() || s2.isEmpty()) return 0.0

        val maxLen = maxOf(s1.length, s2.length)
        val distance = levenshteinDistance(s1, s2)

        return 1.0 - (distance.toDouble() / maxLen.toDouble())
    }

    private fun levenshteinDistance(s1: String, s2: String): Int {
        val dp = Array(s1.length + 1) { IntArray(s2.length + 1) }

        for (i in 0..s1.length) dp[i][0] = i
        for (j in 0..s2.length) dp[0][j] = j

        for (i in 1..s1.length) {
            for (j in 1..s2.length) {
                val cost = if (s1[i - 1] == s2[j - 1]) 0 else 1
                dp[i][j] = minOf(
                    dp[i - 1][j] + 1,
                    dp[i][j - 1] + 1,
                    dp[i - 1][j - 1] + cost
                )
            }
        }

        return dp[s1.length][s2.length]
    }

    private fun resolveEffectiveSuffix(person: Person): String {
        val explicit = PhilippineNameRules.normalizeSuffix(person.suffix)
        if (explicit.isNotEmpty()) return explicit
        val trailingLast = person.lastName.trim().split(Regex("\\s+")).lastOrNull().orEmpty()
        val normLast = PhilippineNameRules.normalizeSuffix(trailingLast)
        if (normLast in setOf("Jr.", "Sr.", "II", "III", "IV", "V", "VI")) return normLast
        val trailingFirst = person.firstName.trim().split(Regex("\\s+")).lastOrNull().orEmpty()
        val normFirst = PhilippineNameRules.normalizeSuffix(trailingFirst)
        return if (normFirst in setOf("Jr.", "Sr.", "II", "III", "IV", "V", "VI")) normFirst else ""
    }
}