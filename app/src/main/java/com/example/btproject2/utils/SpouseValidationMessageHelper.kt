package com.example.btproject2.utils

import com.example.btproject2.engine.MarriageValidationEngine
import com.example.btproject2.engine.MarriageValidationEngine.RelationshipValidationResult
import com.example.btproject2.engine.MarriageValidationEngine.SpouseValidationFailureReason
import com.example.btproject2.models.Person

/**
 * Helper to generate consistent, user-friendly error messages for spouse relationship validations
 * across all parts of the application (Interactive Tree, Pedigree View, Member Detail, Add/Edit Member,
 * Bulk Import, and Firestore gatekeeping).
 */
object SpouseValidationMessageHelper {

    /**
     * Formats a clear, user-facing error message based on the failed validations in [result].
     *
     * Adheres to the standardized message guidelines:
     * - "Unable to add this person as a spouse because both members do not meet the minimum age requirement."
     * - "Unable to add this person as a spouse because this relationship is not allowed under the current gender relationship rules."
     * - "Unable to add this person as a spouse because one member already has an active spouse relationship."
     * - "Unable to add this person as a spouse because they are directly related by blood."
     */
    fun formatErrorMessage(
        personA: Person,
        personB: Person,
        result: RelationshipValidationResult
    ): String {
        if (result.isAllowed) return ""

        val bulletPoints = mutableListOf<String>()

        for (reason in result.failedValidations) {
            when (reason) {
                SpouseValidationFailureReason.SELF_MARRIAGE -> {
                    bulletPoints.add("Unable to add this person as a spouse because a person cannot marry themselves.")
                }
                SpouseValidationFailureReason.MINIMUM_AGE -> {
                    val ageA = MarriageValidationEngine.calculateAge(personA)
                    val ageB = MarriageValidationEngine.calculateAge(personB)
                    val minAge = MarriageValidationEngine.DEFAULT_MINIMUM_SPOUSE_AGE
                    var isAUnderage = ageA != null && ageA < minAge
                    var isBUnderage = ageB != null && ageB < minAge

                    if (!isAUnderage && !isBUnderage) {
                        val effectiveMDate = personA.marriageRecordFor(personB.id)?.startDate?.takeIf { it.isNotBlank() }
                            ?: personB.marriageRecordFor(personA.id)?.startDate?.takeIf { it.isNotBlank() }
                            ?: personA.marriageDate.ifBlank { personB.marriageDate }
                        val wedCal = com.example.btproject2.engine.FamilyLinkValidator.parseDateToCalendar(effectiveMDate)
                        val wedAgeA = wedCal?.let { MarriageValidationEngine.calculateAgeOnEventDate(personA.birthDate, it) }
                        val wedAgeB = wedCal?.let { MarriageValidationEngine.calculateAgeOnEventDate(personB.birthDate, it) }
                        if (wedAgeA != null || wedAgeB != null) {
                            isAUnderage = wedAgeA != null && wedAgeA < minAge
                            isBUnderage = wedAgeB != null && wedAgeB < minAge
                        } else {
                            val ageLine = result.failureMessages.firstOrNull {
                                it.contains("minimum marriage age", ignoreCase = true) ||
                                    it.contains("minimum age requirement", ignoreCase = true)
                            }.orEmpty()
                            if (personA.firstName.isNotBlank() && ageLine.contains(personA.firstName, ignoreCase = true)) {
                                isAUnderage = true
                            }
                            if (personB.firstName.isNotBlank() && ageLine.contains(personB.firstName, ignoreCase = true)) {
                                isBUnderage = true
                            }
                        }
                    }

                    if (isAUnderage && isBUnderage) {
                        bulletPoints.add("Unable to add this person as a spouse because both members do not meet the minimum age requirement.")
                    } else if (isAUnderage) {
                        val nameA = "${personA.firstName} ${personA.lastName}".trim().ifEmpty { "Person A" }
                        bulletPoints.add("Unable to add this person as a spouse because $nameA does not meet the minimum age requirement.")
                    } else {
                        val nameB = "${personB.firstName} ${personB.lastName}".trim().ifEmpty { "Person B" }
                        bulletPoints.add("Unable to add this person as a spouse because $nameB does not meet the minimum age requirement.")
                    }
                }
                SpouseValidationFailureReason.GENDER_NOT_ALLOWED -> {
                    bulletPoints.add("Unable to add this person as a spouse because this relationship is not allowed under the current gender relationship rules.")
                }
                SpouseValidationFailureReason.ACTIVE_SPOUSE_EXISTS -> {
                    bulletPoints.add("Unable to add this person as a spouse because one member already has an active spouse relationship.")
                }
                SpouseValidationFailureReason.LINEAL_CONSANGUINITY,
                SpouseValidationFailureReason.SIBLING_CONSANGUINITY,
                SpouseValidationFailureReason.COLLATERAL_CONSANGUINITY_4TH_DEGREE -> {
                    bulletPoints.add("Unable to add this person as a spouse because they are directly related by blood. Close family members within the 4th degree cannot be listed as husband and wife.")
                }
                SpouseValidationFailureReason.PARENT_SPOUSE_CONFLICT -> {
                    bulletPoints.add("A parent and child cannot be linked as husband and wife.")
                }
                SpouseValidationFailureReason.STEP_RELATIONSHIP -> {
                    bulletPoints.add("A step-parent and step-child cannot be linked as husband and wife under Philippine family law.")
                }
                SpouseValidationFailureReason.AFFINITY_IN_LAW -> {
                    bulletPoints.add("A parent-in-law and child-in-law cannot be linked as husband and wife under Philippine family law.")
                }
                SpouseValidationFailureReason.ADOPTIVE_RELATIONSHIP -> {
                    bulletPoints.add("Members connected by an adoptive parent-child or adoptive sibling bond cannot be linked as husband and wife under Philippine Family Code Article 38.")
                }
                SpouseValidationFailureReason.IMPOSSIBLE_CYCLE -> {
                    bulletPoints.add("Linking these two people as spouses would create a circular family loop (someone ending up as their own ancestor or descendant).")
                }
                SpouseValidationFailureReason.MARRIAGE_AFTER_DEATH -> {
                    bulletPoints.add("A marriage date cannot happen after either partner has already passed away.")
                }
                SpouseValidationFailureReason.CHRONOLOGICAL_LIFESPAN_CONFLICT -> {
                    bulletPoints.add("Their recorded birth or death years show they did not live at the same time as adults.")
                }
            }
        }

        // Fallback if no specific enum failure was added
        if (bulletPoints.isEmpty()) {
            bulletPoints.add("Unable to add this person as a spouse because: ${result.reason}")
        }

        val uniqueBullets = bulletPoints.distinct()
        val mainText = if (uniqueBullets.size == 1) {
            uniqueBullets.first()
        } else {
            uniqueBullets.joinToString("\n• ", prefix = "• ")
        }

        val legal = if (result.legalBasis.isNotBlank()) "\n\nLegal Reference: ${result.legalBasis}" else ""
        val reasonClean = result.reason.trim()
        val isReasonRedundant = reasonClean.isBlank() ||
            mainText.contains(reasonClean, ignoreCase = true) ||
            (uniqueBullets.size == 1 && (
                reasonClean.contains("minimum age", ignoreCase = true) && mainText.contains("minimum age", ignoreCase = true) &&
                    !reasonClean.contains("wedding date", ignoreCase = true) ||
                reasonClean.contains("gender", ignoreCase = true) && mainText.contains("gender", ignoreCase = true) ||
                reasonClean.contains("already", ignoreCase = true) && mainText.contains("active spouse", ignoreCase = true) &&
                    !reasonClean.contains("Legal Separation", ignoreCase = true) &&
                    !reasonClean.contains("Prior marriage", ignoreCase = true) &&
                    !reasonClean.contains("remained active", ignoreCase = true)
            ))
        val details = if (!isReasonRedundant) "\n\nDetails: $reasonClean" else ""
        val path = if (result.familyPath.isNotEmpty()) {
            "\n\nConnecting Path: " + result.familyPath.joinToString(" ➔ ") { "${it.firstName} ${it.lastName}" }
        } else ""

        return "$mainText$details$legal$path"
    }

    /**
     * Builds a single primary title/summary sentence for dialogs and toasts.
     */
    fun getPrimaryErrorMessage(
        personA: Person,
        personB: Person,
        result: RelationshipValidationResult
    ): String {
        val firstReason = result.failedValidations.firstOrNull() ?: return result.reason
        return when (firstReason) {
            SpouseValidationFailureReason.SELF_MARRIAGE ->
                "Unable to add this person as a spouse because a person cannot marry themselves."
            SpouseValidationFailureReason.MINIMUM_AGE -> {
                val ageA = MarriageValidationEngine.calculateAge(personA)
                val ageB = MarriageValidationEngine.calculateAge(personB)
                val minAge = MarriageValidationEngine.DEFAULT_MINIMUM_SPOUSE_AGE
                val isAUnderageNow = ageA != null && ageA < minAge
                val isBUnderageNow = ageB != null && ageB < minAge
                if (isAUnderageNow && isBUnderageNow) {
                    "Unable to add this person as a spouse because both members do not meet the minimum age requirement."
                } else if (!isAUnderageNow && !isBUnderageNow) {
                    // Both partners are 18+ adults today — the block came from a recorded wedding date!
                    val wedLine = result.failureMessages.firstOrNull {
                        it.contains("On the wedding date", ignoreCase = true)
                    }?.substringBefore(" Under Articles")?.trim()
                    if (!wedLine.isNullOrBlank()) {
                        "$wedLine Update or clear the wedding date first."
                    } else {
                        "Recorded wedding date places one partner under age $minAge — update or clear the wedding date first."
                    }
                } else {
                    "Unable to add this person as a spouse because a member does not meet the minimum age requirement."
                }
            }
            SpouseValidationFailureReason.GENDER_NOT_ALLOWED ->
                "Unable to add this person as a spouse because this relationship is not allowed under the current gender relationship rules."
            SpouseValidationFailureReason.ACTIVE_SPOUSE_EXISTS ->
                "Unable to add this person as a spouse because one member already has an active spouse relationship."
            SpouseValidationFailureReason.LINEAL_CONSANGUINITY,
            SpouseValidationFailureReason.SIBLING_CONSANGUINITY,
            SpouseValidationFailureReason.COLLATERAL_CONSANGUINITY_4TH_DEGREE ->
                "Unable to link as husband and wife because they are closely related by blood."
            SpouseValidationFailureReason.PARENT_SPOUSE_CONFLICT ->
                "A parent and child cannot be linked as husband and wife."
            SpouseValidationFailureReason.STEP_RELATIONSHIP ->
                "A step-parent and step-child cannot be linked as husband and wife."
            SpouseValidationFailureReason.AFFINITY_IN_LAW ->
                "A parent-in-law and child-in-law cannot be linked as husband and wife."
            SpouseValidationFailureReason.ADOPTIVE_RELATIONSHIP ->
                "Members in an adoptive parent-child or adoptive sibling family bond cannot be linked as husband and wife."
            SpouseValidationFailureReason.IMPOSSIBLE_CYCLE ->
                "Cannot save because this link creates a circular family loop."
            SpouseValidationFailureReason.MARRIAGE_AFTER_DEATH ->
                "A marriage date cannot happen after either partner has passed away."
            SpouseValidationFailureReason.CHRONOLOGICAL_LIFESPAN_CONFLICT ->
                "Their recorded birth or death years do not overlap as adults."
        }
    }
}

