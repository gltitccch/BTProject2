package com.example.btproject2.utils

import com.example.btproject2.engine.FamilyLinkValidator
import com.example.btproject2.models.Person
import com.example.btproject2.models.UserProfile

/**
 * Pure Kotlin helper for new-user identity resolution, safe name pre-filling,
 * surname-based tree title suggestions, and the "Grow From You" (0 of 3 -> 3 of 3) starter checklist.
 */
object OnboardingIdentityHelper {

    data class InitialProfileFields(
        val firstName: String,
        val middleName: String,
        val lastName: String,
        val suffix: String,
        val wasPrefilled: Boolean
    )

    data class GrowFromYouState(
        val hasParent: Boolean,
        val hasSpouse: Boolean,
        val hasChild: Boolean
    ) {
        val completedCount: Int
            get() = listOf(hasParent, hasSpouse, hasChild).count { it }

        val isAllComplete: Boolean
            get() = hasParent && hasSpouse && hasChild
    }

    private val PLACEHOLDER_HANDLES = setOf("newuser", "user", "guest", "test", "demo")
    private val KNOWN_SUFFIX_TOKENS = setOf(
        "jr", "jr.", "sr", "sr.", "ii", "iii", "iv", "v", "vi", "esq", "esq."
    )

    /**
     * Returns true when [raw] is blank, looks like an email address, or is a generic placeholder.
     * Prevents raw emails such as `newuser@kintrace.ph` from ever leaking into personal name fields.
     */
    fun isLikelyEmailOrPlaceholder(raw: String?): Boolean {
        val clean = raw?.trim().orEmpty()
        if (clean.isEmpty()) return true
        if (clean.contains("@")) return true
        if (clean.contains(".") && !clean.contains(" ") && clean.length > 4 &&
            !KNOWN_SUFFIX_TOKENS.contains(clean.lowercase())
        ) {
            return true
        }
        return clean.lowercase() in PLACEHOLDER_HANDLES
    }

    /**
     * Resolves a warm, human greeting name without ever exposing a raw email address.
     */
    fun resolveFriendlyGreetingName(
        profile: UserProfile?,
        authDisplayName: String?,
        @Suppress("UNUSED_PARAMETER") authEmail: String? = null
    ): String {
        val profileFirst = profile?.firstName?.trim().orEmpty()
        if (!isLikelyEmailOrPlaceholder(profileFirst)) {
            return profileFirst
        }
        val profileStandard = profile?.standardDisplayName?.trim().orEmpty()
        if (!isLikelyEmailOrPlaceholder(profileStandard)) {
            return profileStandard
        }
        val profileDisplay = profile?.displayName?.trim().orEmpty()
        if (!isLikelyEmailOrPlaceholder(profileDisplay)) {
            return profileDisplay
        }
        val authClean = authDisplayName?.trim().orEmpty()
        if (!isLikelyEmailOrPlaceholder(authClean)) {
            return authClean
        }
        return "Friend"
    }

    /**
     * Resolves pre-fill values for Step 1 ("Start With Yourself") from [profile] or [authDisplayName],
     * preserving Philippine First, Middle, Last, and Suffix cleanly and returning empty fields
     * whenever only an email address or placeholder is present.
     */
    fun resolveInitialProfileFields(
        profile: UserProfile?,
        authDisplayName: String?
    ): InitialProfileFields {
        if (profile != null) {
            val f = profile.firstName.trim().takeUnless { isLikelyEmailOrPlaceholder(it) }.orEmpty()
            val m = profile.middleName.trim().takeUnless { isLikelyEmailOrPlaceholder(it) }.orEmpty()
            val l = profile.lastName.trim().takeUnless { isLikelyEmailOrPlaceholder(it) }.orEmpty()
            val s = PhilippineNameRules.normalizeSuffix(profile.suffix)
            if (f.isNotEmpty() || l.isNotEmpty()) {
                return InitialProfileFields(
                    firstName = f,
                    middleName = m,
                    lastName = l,
                    suffix = s,
                    wasPrefilled = true
                )
            }
            val disp = profile.displayName.trim()
            if (!isLikelyEmailOrPlaceholder(disp)) {
                return parseFullNameIntoFields(disp)
            }
        }

        val authClean = authDisplayName?.trim().orEmpty()
        if (!isLikelyEmailOrPlaceholder(authClean)) {
            return parseFullNameIntoFields(authClean)
        }

        return InitialProfileFields("", "", "", "", wasPrefilled = false)
    }

    private fun parseFullNameIntoFields(fullName: String): InitialProfileFields {
        val tokens = fullName.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.toMutableList()
        if (tokens.isEmpty()) return InitialProfileFields("", "", "", "", wasPrefilled = false)

        var suffix = ""
        if (tokens.size >= 2 && tokens.last().lowercase() in KNOWN_SUFFIX_TOKENS) {
            suffix = PhilippineNameRules.normalizeSuffix(tokens.removeAt(tokens.lastIndex))
        }

        val first = tokens.firstOrNull().orEmpty()
        val last = if (tokens.size >= 2) tokens.last() else ""
        val middle = if (tokens.size >= 3) {
            tokens.subList(1, tokens.size - 1).joinToString(" ")
        } else {
            ""
        }
        return InitialProfileFields(
            firstName = first,
            middleName = middle,
            lastName = last,
            suffix = suffix,
            wasPrefilled = first.isNotEmpty() || last.isNotEmpty()
        )
    }

    /**
     * Suggests up to 3 natural family tree names derived from the user's surname (and optional middle name).
     */
    fun suggestTreeNames(lastName: String, middleName: String = ""): List<String> {
        val cleanLast = lastName.trim()
        if (cleanLast.isEmpty() || isLikelyEmailOrPlaceholder(cleanLast)) {
            return listOf("My Family Tree")
        }
        val formattedLast = PhilippineNameRules.toTitleCaseName(cleanLast)
        val suggestions = mutableListOf(
            "$formattedLast Family",
            "$formattedLast Clan"
        )
        val cleanMid = middleName.trim()
        if (cleanMid.isNotEmpty() && !isLikelyEmailOrPlaceholder(cleanMid)) {
            val formattedMid = PhilippineNameRules.toTitleCaseName(cleanMid)
            if (!formattedMid.equals(formattedLast, ignoreCase = true)) {
                suggestions.add("$formattedLast–$formattedMid Family")
            }
        }
        return suggestions.distinct()
    }

    /**
     * Evaluates whether [selfPerson] currently has at least one Parent, Spouse, and Child
     * recorded inside [allMembers] so "Grow From You" updates cleanly in any completion order.
     */
    fun computeGrowFromYouState(
        selfPerson: Person?,
        allMembers: List<Person>
    ): GrowFromYouState {
        if (selfPerson == null || selfPerson.id.isBlank()) {
            return GrowFromYouState(hasParent = false, hasSpouse = false, hasChild = false)
        }
        val selfId = selfPerson.id

        val hasParent = !selfPerson.fatherId.isNullOrBlank() ||
            !selfPerson.motherId.isNullOrBlank() ||
            !selfPerson.adoptiveFatherId.isNullOrBlank() ||
            !selfPerson.adoptiveMotherId.isNullOrBlank() ||
            allMembers.any { candidate ->
                FamilyLinkValidator.isSameId(candidate.id, selfId) && (
                    !candidate.fatherId.isNullOrBlank() ||
                        !candidate.motherId.isNullOrBlank() ||
                        !candidate.adoptiveFatherId.isNullOrBlank() ||
                        !candidate.adoptiveMotherId.isNullOrBlank()
                    )
            }

        val hasSpouse = selfPerson.allSpouseIds().isNotEmpty() ||
            allMembers.any { other ->
                !FamilyLinkValidator.isSameId(other.id, selfId) && other.hasSpouseId(selfId)
            }

        val hasChild = allMembers.any { other ->
            !FamilyLinkValidator.isSameId(other.id, selfId) && (
                FamilyLinkValidator.isSameId(other.fatherId, selfId) ||
                    FamilyLinkValidator.isSameId(other.motherId, selfId) ||
                    FamilyLinkValidator.isSameId(other.adoptiveFatherId, selfId) ||
                    FamilyLinkValidator.isSameId(other.adoptiveMotherId, selfId)
                )
        }

        return GrowFromYouState(
            hasParent = hasParent,
            hasSpouse = hasSpouse,
            hasChild = hasChild
        )
    }
}
