package com.example.btproject2.engine

import com.example.btproject2.models.Person
import com.example.btproject2.models.SecondaryRelationshipLink
import com.example.btproject2.models.TraceResult
import java.util.concurrent.atomic.AtomicBoolean

class BloodlineTracer {

    private val ancestorFinder = AncestorFinder()
    private val classifier = RelationshipClassifier()
    private val explainer = RelationshipExplainer()

    fun trace(
        personAId: String,
        personBId: String,
        personMap: Map<String, Person>
    ): TraceResult {
        return trace(
            personAId = personAId,
            personBId = personBId,
            personMap = personMap,
            prebuiltSnapshot = null,
            cancelToken = AtomicBoolean(false)
        )
    }

    fun trace(
        personAId: String,
        personBId: String,
        personMap: Map<String, Person>,
        prebuiltSnapshot: BloodlineStateEngine.BloodlineGraphSnapshot?,
        cancelToken: AtomicBoolean = AtomicBoolean(false)
    ): TraceResult {
        val snapshot = prebuiltSnapshot ?: BloodlineStateEngine.BloodlineGraphSnapshot.fromPersonMap(personMap)
        val resolvedA = snapshot.resolveId(personAId) ?: personAId.trim()
        val resolvedB = snapshot.resolveId(personBId) ?: personBId.trim()
        val personA = snapshot.getPerson(resolvedA) ?: personMap[personAId] ?: personMap[resolvedA]
        val personB = snapshot.getPerson(resolvedB) ?: personMap[personBId] ?: personMap[resolvedB]
        if (personA == null || personB == null) {
            val fallbackA = personA ?: Person(id = resolvedA.ifBlank { personAId }, firstName = "Unknown", lastName = "Member")
            val fallbackB = personB ?: Person(id = resolvedB.ifBlank { personBId }, firstName = "Unknown", lastName = "Member")
            return TraceResult(
                personA = fallbackA,
                personB = fallbackB,
                isRelated = false,
                relationshipType = "Member Unavailable",
                relationshipCategory = "None",
                degreeOfConsanguinity = 0,
                commonAncestor = null,
                pathFromA = emptyList(),
                pathFromB = emptyList(),
                explanation = "One of the selected family members is missing or was just removed from this tree.",
                distanceA = 0,
                distanceB = 0,
                legalStatus = "Member Not Found",
                legalArticle = "N/A",
                isMarriageProhibited = false,
                legalDescription = "Refresh the family tree to reload active member records.",
                isBiologicalBloodRelated = false,
                sharedBloodPercentage = 0.0,
                lineageSide = BloodlineStateEngine.LineageSide.NONE.displayLabel,
                confidenceScore = 50,
                confidenceSummary = "50% Confidence — selected member is no longer in this tree.",
                brokenLinkWarnings = listOf("One of the selected family members is missing or was recently deleted from this tree.")
            )
        }

        if (resolvedA == resolvedB) {
            return TraceResult(
                personA = personA, personB = personB,
                isRelated = false,
                relationshipType = "Same Person",
                relationshipCategory = "None",
                degreeOfConsanguinity = 0,
                commonAncestor = null,
                pathFromA = emptyList(), pathFromB = emptyList(),
                explanation = "You selected the same individual.",
                distanceA = 0, distanceB = 0,
                legalStatus = "Same Person",
                legalArticle = "N/A",
                isMarriageProhibited = true,
                legalDescription = "An individual cannot enter into a marriage contract with themselves.",
                isBiologicalBloodRelated = false,
                sharedBloodPercentage = 0.0,
                lineageSide = "None",
                brokenLinkWarnings = snapshot.brokenLinksByNodeId[resolvedA].orEmpty()
            )
        }

        val stateResult = BloodlineStateEngine.tracePair(
            personAId = resolvedA,
            personBId = resolvedB,
            snapshot = snapshot,
            cancelToken = cancelToken,
            classifier = classifier
        )

        if (!stateResult.isBiologicalBloodRelated) {
            // Check non-biological legal impediments under the Family Code of the Philippines
            val nonBioCheck = checkNonBiologicalImpediments(personA, personB, snapshot.personById)
            if (nonBioCheck != null) {
                return nonBioCheck.copy(
                    isBiologicalBloodRelated = false,
                    sharedBloodPercentage = 0.0,
                    lineageSide = BloodlineStateEngine.LineageSide.NONE.displayLabel,
                    confidenceScore = stateResult.confidenceScore,
                    sharedDescendants = stateResult.sharedDescendants,
                    brokenLinkWarnings = (nonBioCheck.brokenLinkWarnings + stateResult.brokenLinkWarnings).distinct()
                )
            }

            // Downward Ignored-Node Fix: Unmarried Biological Co-Parents / Shared Descendant
            if (stateResult.sharedDescendants.isNotEmpty()) {
                val descNames = stateResult.sharedDescendants.joinToString(", ") { "${it.firstName} ${it.lastName}".trim() }
                val firstChild = stateResult.sharedDescendants.first()
                return TraceResult(
                    personA = personA,
                    personB = personB,
                    isRelated = true,
                    relationshipType = "Biological Co-Parents (0% Blood)",
                    relationshipCategory = "Co-Parent / Shared Descendant",
                    degreeOfConsanguinity = 0,
                    commonAncestor = firstChild,
                    pathFromA = listOf(personA, firstChild),
                    pathFromB = listOf(personB, firstChild),
                    explanation = "${personA.firstName} and ${personB.firstName} share 0% biological bloodline with each other (not blood relatives), but are connected through their shared biological descendant(s): $descNames.",
                    distanceA = 1,
                    distanceB = 1,
                    legalStatus = "0° Blood Consanguinity (Unrelated Co-Parents)",
                    legalArticle = "Shared Biological Descendant ($descNames)",
                    isMarriageProhibited = false,
                    legalDescription = "${personA.firstName} and ${personB.firstName} have no shared biological ancestors (0° consanguinity) and no blood impediment under Articles 37 or 38 of the Family Code.",
                    commonAncestors = stateResult.sharedDescendants,
                    bloodlineSubtype = "Shared Child: $descNames",
                    isBiologicalBloodRelated = false,
                    sharedBloodPercentage = 0.0,
                    lineageSide = BloodlineStateEngine.LineageSide.NONE.displayLabel,
                    confidenceScore = stateResult.confidenceScore,
                    confidenceSummary = stateResult.confidenceSummary,
                    sharedDescendants = stateResult.sharedDescendants,
                    brokenLinkWarnings = stateResult.brokenLinkWarnings
                )
            }

            val noBloodExplain = if (stateResult.isDisconnectedBranch && stateResult.disconnectedBranchNote.isNotBlank()) {
                "No biological blood connection was detected. ${stateResult.disconnectedBranchNote}"
            } else {
                "No biological blood connection was detected within the family tree records."
            }

            return TraceResult(
                personA = personA, personB = personB,
                isRelated = false,
                relationshipType = if (stateResult.isDisconnectedBranch) "No Bloodline Link (Unlinked Branches)" else "No Blood Relationship Found",
                relationshipCategory = "None",
                degreeOfConsanguinity = 0,
                commonAncestor = null,
                pathFromA = emptyList(), pathFromB = emptyList(),
                explanation = noBloodExplain,
                distanceA = 0, distanceB = 0,
                legalStatus = "No Consanguinity Impediment",
                legalArticle = if (stateResult.isDisconnectedBranch) "Unlinked Branch Islands" else "No Shared Biological Ancestor",
                isMarriageProhibited = false,
                legalDescription = "No shared biological ancestors exist in this family tree. No consanguinity impediment under Articles 37 or 38 of the Family Code of the Philippines.",
                isBiologicalBloodRelated = false,
                sharedBloodPercentage = 0.0,
                lineageSide = BloodlineStateEngine.LineageSide.NONE.displayLabel,
                confidenceScore = stateResult.confidenceScore,
                confidenceSummary = stateResult.confidenceSummary,
                isDisconnectedBranch = stateResult.isDisconnectedBranch,
                disconnectedBranchNote = stateResult.disconnectedBranchNote,
                brokenLinkWarnings = stateResult.brokenLinkWarnings
            )
        }

        val bestD1 = stateResult.minimalDistanceA
        val bestD2 = stateResult.minimalDistanceB
        val coEqualAncestors = stateResult.coEqualPeakAncestors
        val commonAncestor = stateResult.primaryPeakAncestor!!
        val pathA = stateResult.primaryPathFromA
        val pathB = stateResult.primaryPathFromB
        val pctDisplay = BloodlineStateEngine.formatPct(stateResult.sharedBloodPercentage)
        val routesCount = stateResult.allBloodlineRoutes.size

        // Case A: Direct Lineal Bloodline (Parent/Child, Grandparent/Grandchild, or Compound Lineal Diamond)
        if (stateResult.primaryIsLineal) {
            val classification = classifier.classify(bestD1, bestD2, isLineal = true)
            val baseExplanation = explainer.explain(personA, personB, classification.label, commonAncestor, bestD1, bestD2)
            val compoundNote = if (stateResult.compoundRoles.size >= 2) {
                " Compound multi-path bloodline detected across $routesCount biological routes (${stateResult.compoundRoles.joinToString(" + ")}) — Total Shared Blood: $pctDisplay%."
            } else ""
            val subtypeStr = if (stateResult.compoundRoles.size >= 2) {
                "Compound Lineal (${stateResult.compoundRoles.joinToString(" + ")})"
            } else ""

            val secondaryLinks = collectDualLegalSecondaryLinks(personA, personB, snapshot.personById)
            val legalBar = secondaryLinks.firstOrNull { it.isMarriageProhibited }
            val mergedProhibited = classification.isMarriageProhibited || (legalBar != null)
            val mergedStatus = when {
                !classification.isMarriageProhibited && legalBar != null -> "Void (Public Policy — Legal Rule Override)"
                else -> classification.legalStatus
            }
            val mergedArticle = when {
                !classification.isMarriageProhibited && legalBar != null -> legalBar.legalArticle
                legalBar != null && !classification.legalArticle.contains(legalBar.legalArticle, ignoreCase = true) ->
                    "${classification.legalArticle} & ${legalBar.legalArticle}"
                else -> classification.legalArticle
            }
            val secondaryNote = if (secondaryLinks.isNotEmpty()) {
                " Secondary Legal/Civil Role: ${secondaryLinks.joinToString("; ") { "${it.relationshipLabel} (${it.legalArticle})" }}."
            } else ""
            val baseLegalDesc = decorateLegalDescriptionWithStatusNote(personA, personB, classification.legalDescription, snapshot.personById)
            val finalLegalDesc = if (!classification.isMarriageProhibited && legalBar != null) {
                "$baseLegalDesc Legal Rule Override (${legalBar.legalArticle}): ${legalBar.explanation}"
            } else if (legalBar != null) {
                "$baseLegalDesc Also subject to ${legalBar.legalArticle}: ${legalBar.explanation}"
            } else {
                baseLegalDesc
            }

            return TraceResult(
                personA = personA,
                personB = personB,
                isRelated = true,
                relationshipType = classification.label,
                relationshipCategory = classification.category,
                degreeOfConsanguinity = classification.degree,
                commonAncestor = commonAncestor,
                pathFromA = pathA,
                pathFromB = pathB,
                explanation = baseExplanation + compoundNote + secondaryNote,
                distanceA = bestD1,
                distanceB = bestD2,
                legalStatus = mergedStatus,
                legalArticle = mergedArticle,
                isMarriageProhibited = mergedProhibited,
                legalDescription = finalLegalDesc,
                commonAncestors = listOf(commonAncestor),
                bloodlineSubtype = subtypeStr,
                isBiologicalBloodRelated = true,
                sharedBloodPercentage = stateResult.sharedBloodPercentage,
                lineageSide = stateResult.lineageSide,
                confidenceScore = stateResult.confidenceScore,
                confidenceSummary = stateResult.confidenceSummary,
                missingParentHints = stateResult.missingParentHints,
                allBloodlineRoutes = stateResult.allBloodlineRoutes,
                inspectedNodes = stateResult.inspectedNodes,
                compoundRoles = stateResult.compoundRoles,
                brokenLinkWarnings = stateResult.brokenLinkWarnings,
                secondaryRelationships = secondaryLinks
            )
        }

        // Case B: Collateral Bloodline
        val classification = classifier.classify(bestD1, bestD2, isLineal = false)
        val isDualAncestors = coEqualAncestors.size >= 2
        val doubleCousinCheck = if (bestD1 == 2 && bestD2 == 2) {
            val fA = snapshot.resolveId(personA.fatherId)?.takeIf { it != personA.id }?.let { snapshot.getPerson(it) }
            val mA = snapshot.resolveId(personA.motherId)?.takeIf { it != personA.id }?.let { snapshot.getPerson(it) }
            val fB = snapshot.resolveId(personB.fatherId)?.takeIf { it != personB.id }?.let { snapshot.getPerson(it) }
            val mB = snapshot.resolveId(personB.motherId)?.takeIf { it != personB.id }?.let { snapshot.getPerson(it) }
            fun areAnySiblings(p1: Person?, p2: Person?): Boolean {
                if (p1 == null || p2 == null || p1.id == p2.id) return false
                val p1F = snapshot.resolveId(p1.fatherId)?.takeIf { it != p1.id }
                val p2F = snapshot.resolveId(p2.fatherId)?.takeIf { it != p2.id }
                val p1M = snapshot.resolveId(p1.motherId)?.takeIf { it != p1.id }
                val p2M = snapshot.resolveId(p2.motherId)?.takeIf { it != p2.id }
                val shareFather = p1F != null && p1F == p2F && BloodlineStateEngine.isBiologicalEdge(p1.fatherRelationshipType) &&
                    BloodlineStateEngine.isBiologicalEdge(p2.fatherRelationshipType)
                val shareMother = p1M != null && p1M == p2M && BloodlineStateEngine.isBiologicalEdge(p1.motherRelationshipType) &&
                    BloodlineStateEngine.isBiologicalEdge(p2.motherRelationshipType)
                return shareFather || shareMother
            }
            fun areFullSiblings(p1: Person?, p2: Person?): Boolean {
                if (p1 == null || p2 == null || p1.id == p2.id) return false
                val p1F = snapshot.resolveId(p1.fatherId)?.takeIf { it != p1.id }
                val p2F = snapshot.resolveId(p2.fatherId)?.takeIf { it != p2.id }
                val p1M = snapshot.resolveId(p1.motherId)?.takeIf { it != p1.id }
                val p2M = snapshot.resolveId(p2.motherId)?.takeIf { it != p2.id }
                val shareFather = p1F != null && p1F == p2F && BloodlineStateEngine.isBiologicalEdge(p1.fatherRelationshipType) &&
                    BloodlineStateEngine.isBiologicalEdge(p2.fatherRelationshipType)
                val shareMother = p1M != null && p1M == p2M && BloodlineStateEngine.isBiologicalEdge(p1.motherRelationshipType) &&
                    BloodlineStateEngine.isBiologicalEdge(p2.motherRelationshipType)
                return shareFather && shareMother
            }
            val directPairs = areAnySiblings(fA, fB) && areAnySiblings(mA, mB)
            val crossPairs = areAnySiblings(fA, mB) && areAnySiblings(mA, fB)
            val isFullDouble = (areFullSiblings(fA, fB) && areFullSiblings(mA, mB)) ||
                (areFullSiblings(fA, mB) && areFullSiblings(mA, fB))
            when {
                isFullDouble -> "FULL_DOUBLE"
                directPairs || crossPairs -> "HALF_DOUBLE"
                else -> "NONE"
            }
        } else "NONE"

        val isThreeQuarterSiblings = bestD1 == 1 && bestD2 == 1 && !isDualAncestors &&
            stateResult.allBloodlineRoutes.any { !it.isLineal && it.distanceA == 2 && it.distanceB == 2 }
        val isMissingOtherAncestor = !isDualAncestors &&
            !stateResult.hasConfirmedDifferentOtherParents &&
            stateResult.missingParentHints.isNotEmpty()

        val effectiveRelLabel = when {
            isThreeQuarterSiblings -> "Three-Quarter Siblings"
            doubleCousinCheck == "FULL_DOUBLE" -> "Double First Cousins"
            doubleCousinCheck == "HALF_DOUBLE" -> "Half-Double First Cousins"
            else -> classification.label
        }
        val bloodlineSubtype = when {
            isThreeQuarterSiblings -> "Three-Quarter Siblings ($pctDisplay% Blood)"
            doubleCousinCheck == "FULL_DOUBLE" -> "Double First Cousins (Paternal & Maternal)"
            doubleCousinCheck == "HALF_DOUBLE" -> "Half-Double First Cousins (Paternal & Maternal Half-Lineage)"
            bestD1 == 1 && bestD2 == 1 -> if (isDualAncestors) "Full Siblings" else "Half-Siblings"
            bestD1 == 1 && bestD2 == 2 -> {
                val elderTitle = if (personA.gender.equals("Male", ignoreCase = true)) "Uncle" else if (personA.gender.equals("Female", ignoreCase = true)) "Aunt" else "Uncle/Aunt"
                val youngerTitle = if (personB.gender.equals("Male", ignoreCase = true)) "Nephew" else if (personB.gender.equals("Female", ignoreCase = true)) "Niece" else "Nibling"
                val prefix = when {
                    isDualAncestors -> "Full"
                    isMissingOtherAncestor -> "Unverified"
                    else -> "Half"
                }
                "$prefix $elderTitle & $youngerTitle (${personA.firstName} is $elderTitle)"
            }
            bestD1 == 2 && bestD2 == 1 -> {
                val youngerTitle = if (personA.gender.equals("Male", ignoreCase = true)) "Nephew" else if (personA.gender.equals("Female", ignoreCase = true)) "Niece" else "Nibling"
                val elderTitle = if (personB.gender.equals("Male", ignoreCase = true)) "Uncle" else if (personB.gender.equals("Female", ignoreCase = true)) "Aunt" else "Uncle/Aunt"
                val prefix = when {
                    isDualAncestors -> "Full"
                    isMissingOtherAncestor -> "Unverified"
                    else -> "Half"
                }
                "$prefix $youngerTitle & $elderTitle (${personB.firstName} is $elderTitle)"
            }
            bestD1 == 2 && bestD2 == 2 -> when {
                isDualAncestors -> "Full First Cousins"
                isMissingOtherAncestor -> "First Cousins (2nd Grandparent Unrecorded)"
                else -> "Half-First Cousins"
            }
            bestD1 == 3 && bestD2 == 3 -> when {
                isDualAncestors -> "Full Second Cousins"
                isMissingOtherAncestor -> "Second Cousins (2nd Ancestor Unrecorded)"
                else -> "Half-Second Cousins"
            }
            else -> when {
                isDualAncestors -> "Full Blood"
                isMissingOtherAncestor -> "Biological Bloodline (Unrecorded 2nd Parent)"
                else -> "Half Blood"
            }
        }

        val baseExplain = explainer.explain(
            personA, personB, effectiveRelLabel,
            commonAncestor, bestD1, bestD2,
            commonAncestors = coEqualAncestors,
            hasConfirmedDifferentOtherParents = stateResult.hasConfirmedDifferentOtherParents
        )
        val extraMultiNote = if (stateResult.compoundRoles.size >= 2) {
            " Multi-path trace also detected secondary bloodline routes (${stateResult.compoundRoles.joinToString(" + ")}) — Total Shared Blood: $pctDisplay%."
        } else if (stateResult.missingParentHints.isNotEmpty()) {
            " (${stateResult.confidenceSummary})"
        } else ""

        val secondaryLinks = collectDualLegalSecondaryLinks(personA, personB, snapshot.personById)
        val legalBar = secondaryLinks.firstOrNull { it.isMarriageProhibited }
        val mergedProhibited = classification.isMarriageProhibited || (legalBar != null)
        val mergedStatus = when {
            !classification.isMarriageProhibited && legalBar != null -> "Void (Public Policy — Legal Rule Override)"
            else -> classification.legalStatus
        }
        val mergedArticle = when {
            !classification.isMarriageProhibited && legalBar != null -> legalBar.legalArticle
            legalBar != null && !classification.legalArticle.contains(legalBar.legalArticle, ignoreCase = true) ->
                "${classification.legalArticle} & ${legalBar.legalArticle}"
            else -> classification.legalArticle
        }
        val secondaryNote = if (secondaryLinks.isNotEmpty()) {
            " Secondary Legal/Civil Role: ${secondaryLinks.joinToString("; ") { "${it.relationshipLabel} (${it.legalArticle})" }}."
        } else ""
        val baseLegalDesc = decorateLegalDescriptionWithStatusNote(personA, personB, classification.legalDescription, snapshot.personById)
        val finalLegalDesc = if (!classification.isMarriageProhibited && legalBar != null) {
            "$baseLegalDesc Legal Rule Override (${legalBar.legalArticle}): ${legalBar.explanation}"
        } else if (legalBar != null) {
            "$baseLegalDesc Also subject to ${legalBar.legalArticle}: ${legalBar.explanation}"
        } else {
            baseLegalDesc
        }

        return TraceResult(
            personA = personA,
            personB = personB,
            isRelated = true,
            relationshipType = effectiveRelLabel,
            relationshipCategory = classification.category,
            degreeOfConsanguinity = classification.degree,
            commonAncestor = commonAncestor,
            pathFromA = pathA,
            pathFromB = pathB,
            explanation = baseExplain + extraMultiNote + secondaryNote,
            distanceA = bestD1,
            distanceB = bestD2,
            legalStatus = mergedStatus,
            legalArticle = mergedArticle,
            isMarriageProhibited = mergedProhibited,
            legalDescription = finalLegalDesc,
            commonAncestors = coEqualAncestors,
            bloodlineSubtype = bloodlineSubtype,
            isBiologicalBloodRelated = true,
            sharedBloodPercentage = stateResult.sharedBloodPercentage,
            lineageSide = stateResult.lineageSide,
            confidenceScore = stateResult.confidenceScore,
            confidenceSummary = stateResult.confidenceSummary,
            missingParentHints = stateResult.missingParentHints,
            allBloodlineRoutes = stateResult.allBloodlineRoutes,
            inspectedNodes = stateResult.inspectedNodes,
            compoundRoles = stateResult.compoundRoles,
            brokenLinkWarnings = stateResult.brokenLinkWarnings,
            secondaryRelationships = secondaryLinks
        )
    }

    /**
     * Evaluates legal impediments under the Family Code of the Philippines
     * for non-biological relationships (Spousal, Adoptive, and Step).
     */
    private fun checkNonBiologicalImpediments(
        personA: Person,
        personB: Person,
        personMap: Map<String, Person>
    ): TraceResult? {
        fun normId(raw: String?): String? = raw?.trim()?.takeIf { it.isNotEmpty() }
        fun sameId(id1: String?, id2: String?): Boolean {
            val a = normId(id1) ?: return false
            val b = normId(id2) ?: return false
            return a.equals(b, ignoreCase = true)
        }
        fun lookupExisting(rawId: String?): Person? {
            val clean = normId(rawId) ?: return null
            return personMap[clean] ?: personMap.values.firstOrNull { it.id.trim().equals(clean, ignoreCase = true) }
        }
        fun relTypeEquals(raw: String?, expected: String): Boolean =
            raw?.trim()?.equals(expected, ignoreCase = true) == true

        // 1. Spousal check (Active Marriage, Late/Widowed, Annulled, or Former Marriage - Arts. 35(4) & 41)
        if (!sameId(personA.id, personB.id) && (personA.hasSpouseId(personB.id) || personB.hasSpouseId(personA.id))) {
            val rec = personA.marriageRecordFor(personB.id) ?: personB.marriageRecordFor(personA.id)
            val recStatus = rec?.status?.trim()?.lowercase().orEmpty()
            val isInFormerList = personA.formerSpouseIds.any { it.equals(personB.id, ignoreCase = true) } ||
                personB.formerSpouseIds.any { it.equals(personA.id, ignoreCase = true) }
            val isEitherDeceased = !personA.isLiving || !personB.isLiving
            val isAnnulled = recStatus == "annulled" ||
                (isInFormerList && (personA.maritalStatus.equals("Annulled", true) || personB.maritalStatus.equals("Annulled", true)))
            val isDivorced = recStatus == "divorced" ||
                (isInFormerList && (personA.maritalStatus.equals("Divorced", true) || personB.maritalStatus.equals("Divorced", true)))
            val isWidowed = !isAnnulled && !isDivorced && (recStatus == "widowed" || isEitherDeceased)
            val isFormerMarriage = isInFormerList || isAnnulled || isDivorced || isWidowed

            val relLabel = when {
                isAnnulled -> "Former Spouse (Annulled)"
                isWidowed -> "Former / Late Spouse (Prior Marriage)"
                isFormerMarriage -> "Former Spouse (Prior Marriage)"
                else -> "Spouse (Legally Married)"
            }
            val legalStatus = when {
                isAnnulled -> "Prior Marriage Record (Annulled)"
                isWidowed -> "Widowed Marriage Record"
                isFormerMarriage -> "Prior Marriage Record"
                else -> "Active Legal Marriage"
            }
            val explainText = when {
                isAnnulled ->
                    "${personA.firstName} and ${personB.firstName} share a recorded marriage that was legally annulled. They share 0% biological blood."
                isWidowed ->
                    "${personA.firstName} and ${personB.firstName} were legally married spouses until one passed away. Because they are linked by marriage rather than by birth, they share 0% biological blood."
                isFormerMarriage ->
                    "${personA.firstName} and ${personB.firstName} are recorded as former spouses from a prior ended marriage. They share 0% biological blood."
                else ->
                    "${personA.firstName} and ${personB.firstName} are legally married spouses. Because they are connected by marriage rather than by birth, they share 0% biological blood."
            }
            val legalDesc = when {
                isAnnulled ->
                    "Annulled Prior Marriage: Because this marriage was legally annulled, neither party is bound by this prior union."
                isWidowed ->
                    "Widowed Marriage Record: The prior marriage ended upon the passing of a spouse, so there is no active bigamy restriction from this union."
                isFormerMarriage ->
                    "Prior Marriage Ended: This earlier marriage record is no longer active."
                else ->
                    "While this marriage is active, neither ${personA.firstName} nor ${personB.firstName} can legally marry someone else unless this marriage is legally ended (by annulment, the passing of a spouse, or a court ruling)."
            }
            return TraceResult(
                personA = personA, personB = personB,
                isRelated = true,
                relationshipType = relLabel,
                relationshipCategory = "Affinity / Marital",
                degreeOfConsanguinity = 0,
                commonAncestor = null,
                pathFromA = listOf(personA),
                pathFromB = listOf(personB),
                explanation = explainText,
                distanceA = 0, distanceB = 0,
                legalStatus = legalStatus,
                legalArticle = "Arts. 35(4) & 41 Family Code",
                isMarriageProhibited = !isFormerMarriage,
                legalDescription = legalDesc
            )
        }

        // 2. Adoptive Parent & Adopted Child (Art. 38(4)) — checks BOTH dual adoptive slots AND legacy "Adoptive" slots
        val aAdoptedByB = personA.hasAdoptiveParent(personB.id)
        val bAdoptedByA = personB.hasAdoptiveParent(personA.id)

        if (aAdoptedByB || bAdoptedByA) {
            val adopter = if (bAdoptedByA) personA else personB
            val adoptee = if (bAdoptedByA) personB else personA
            return TraceResult(
                personA = personA, personB = personB,
                isRelated = true,
                relationshipType = if (bAdoptedByA) "Adopting Parent" else "Adopted Child",
                relationshipCategory = "Legal / Adoptive",
                degreeOfConsanguinity = 0,
                commonAncestor = null,
                commonAncestors = emptyList(),
                bloodlineSubtype = "Legal Adoption (0% Blood)",
                isBiologicalBloodRelated = false,
                sharedBloodPercentage = 0.0,
                pathFromA = listOf(personA),
                pathFromB = listOf(personB),
                explanation = "${adopter.firstName} is the legal adopting parent of ${adoptee.firstName}. They share 0% biological blood, and under Article 38(4) of the Family Code of the Philippines, marriage between an adopting parent and an adopted child is strictly not allowed (legally void from the start) for public policy.",
                distanceA = 1, distanceB = 0,
                legalStatus = "Void (Public Policy)",
                legalArticle = "Art. 38(4) Family Code",
                isMarriageProhibited = true,
                legalDescription = "Marriage between an adopting parent and an adopted child is strictly not allowed for public policy under Article 38(4) of the Family Code."
            )
        }

        // 2b. Surviving / Current Spouse of Adopter & Adopted Child (Art. 38(5)) and Adopter & Surviving / Current Spouse of Adopted Child (Art. 38(6))
        val aAdoptParentObjs = personA.allAdoptiveParentIds().mapNotNull { lookupExisting(it) }
        val bAdoptParentObjs = personB.allAdoptiveParentIds().mapNotNull { lookupExisting(it) }
        val bIsSpouseOfAAdopter = aAdoptParentObjs.firstOrNull { p ->
            !sameId(p.id, personB.id) && isNonAnnulledSpouse(p, personB)
        }
        val aIsSpouseOfBAdopter = bAdoptParentObjs.firstOrNull { p ->
            !sameId(p.id, personA.id) && isNonAnnulledSpouse(p, personA)
        }
        if (bIsSpouseOfAAdopter != null || aIsSpouseOfBAdopter != null) {
            val adopterSpouse = if (aIsSpouseOfBAdopter != null) personA else personB
            val adoptee = if (aIsSpouseOfBAdopter != null) personB else personA
            val adopter = (aIsSpouseOfBAdopter ?: bIsSpouseOfAAdopter)!!
            return TraceResult(
                personA = personA, personB = personB,
                isRelated = true,
                relationshipType = if (aIsSpouseOfBAdopter != null) "Spouse of Adopter / Adopted Child" else "Adopted Child / Spouse of Adopter",
                relationshipCategory = "Legal / Adoptive",
                degreeOfConsanguinity = 0,
                commonAncestor = adopter,
                commonAncestors = listOf(adopter),
                bloodlineSubtype = "Legal Adoption Affinity via ${adopter.firstName}",
                isBiologicalBloodRelated = false,
                sharedBloodPercentage = 0.0,
                pathFromA = listOf(personA, adopter),
                pathFromB = listOf(personB, adopter),
                explanation = "${adopterSpouse.firstName} is the spouse or surviving spouse of ${adopter.firstName}, who legally adopted ${adoptee.firstName}. Under Article 38(5) of the Family Code of the Philippines, marriage between the surviving spouse of an adopter and the adopted child is strictly not allowed (legally void from the start) for public policy.",
                distanceA = 1, distanceB = 1,
                legalStatus = "Void (Public Policy)",
                legalArticle = "Art. 38(5) Family Code",
                isMarriageProhibited = true,
                legalDescription = "Marriage between the spouse or surviving spouse of an adopting parent and the adopted child is strictly not allowed under Article 38(5) of the Family Code."
            )
        }

        val childAdoptedByASpouseOfB = personMap.values.firstOrNull { child ->
            !sameId(child.id, personA.id) && !sameId(child.id, personB.id) &&
                child.hasAdoptiveParent(personA.id) &&
                isNonAnnulledSpouse(child, personB)
        }
        val childAdoptedByBSpouseOfA = personMap.values.firstOrNull { child ->
            !sameId(child.id, personA.id) && !sameId(child.id, personB.id) &&
                child.hasAdoptiveParent(personB.id) &&
                isNonAnnulledSpouse(child, personA)
        }
        if (childAdoptedByASpouseOfB != null || childAdoptedByBSpouseOfA != null) {
            val aIsAdopter = childAdoptedByASpouseOfB != null
            val adopter = if (aIsAdopter) personA else personB
            val spouseOfAdopted = if (aIsAdopter) personB else personA
            val adoptedChild = (childAdoptedByASpouseOfB ?: childAdoptedByBSpouseOfA)!!
            return TraceResult(
                personA = personA, personB = personB,
                isRelated = true,
                relationshipType = if (aIsAdopter) "Adopter / Spouse of Adopted Child" else "Spouse of Adopted Child / Adopter",
                relationshipCategory = "Legal / Adoptive",
                degreeOfConsanguinity = 0,
                commonAncestor = adoptedChild,
                commonAncestors = listOf(adoptedChild),
                bloodlineSubtype = "Legal Adoption Affinity via ${adoptedChild.firstName}",
                isBiologicalBloodRelated = false,
                sharedBloodPercentage = 0.0,
                pathFromA = listOf(personA, adoptedChild),
                pathFromB = listOf(personB, adoptedChild),
                explanation = "${adopter.firstName} legally adopted ${adoptedChild.firstName}, who married ${spouseOfAdopted.firstName}. Under Article 38(6) of the Family Code of the Philippines, marriage between an adopting parent and the spouse or surviving spouse of the adopted child is strictly not allowed (legally void from the start) for public policy.",
                distanceA = 1, distanceB = 1,
                legalStatus = "Void (Public Policy)",
                legalArticle = "Art. 38(6) Family Code",
                isMarriageProhibited = true,
                legalDescription = "Marriage between an adopting parent and the spouse or surviving spouse of an adopted child is strictly not allowed under Article 38(6) of the Family Code."
            )
        }

        // 3. Step-Parent & Step-Child (Art. 38(2)) — excludes annulled unions & unions ended before child's birth
        val aFather = lookupExisting(personA.fatherId)?.takeIf { !sameId(it.id, personA.id) }
        val aMother = lookupExisting(personA.motherId)?.takeIf { !sameId(it.id, personA.id) }
        val bFather = lookupExisting(personB.fatherId)?.takeIf { !sameId(it.id, personB.id) }
        val bMother = lookupExisting(personB.motherId)?.takeIf { !sameId(it.id, personB.id) }

        val aBioFather = lookupExisting(personA.effectiveBiologicalFatherId())?.takeIf { !sameId(it.id, personA.id) }
        val aBioMother = lookupExisting(personA.effectiveBiologicalMotherId())?.takeIf { !sameId(it.id, personA.id) }
        val bBioFather = lookupExisting(personB.effectiveBiologicalFatherId())?.takeIf { !sameId(it.id, personB.id) }
        val bBioMother = lookupExisting(personB.effectiveBiologicalMotherId())?.takeIf { !sameId(it.id, personB.id) }

        val aStepChildOfB = !personA.hasBiologicalParent(personB.id) && (
                (aBioFather != null && isValidStepParentSpouse(aBioFather, personB, personA)) ||
                (aBioMother != null && isValidStepParentSpouse(aBioMother, personB, personA)) ||
                (sameId(personA.fatherId, personB.id) && relTypeEquals(personA.fatherRelationshipType, "Step")) ||
                (sameId(personA.motherId, personB.id) && relTypeEquals(personA.motherRelationshipType, "Step"))
            )
        val bStepChildOfA = !personB.hasBiologicalParent(personA.id) && (
                (bBioFather != null && isValidStepParentSpouse(bBioFather, personA, personB)) ||
                (bBioMother != null && isValidStepParentSpouse(bBioMother, personA, personB)) ||
                (sameId(personB.fatherId, personA.id) && relTypeEquals(personB.fatherRelationshipType, "Step")) ||
                (sameId(personB.motherId, personA.id) && relTypeEquals(personB.motherRelationshipType, "Step"))
            )

        if (aStepChildOfB || bStepChildOfA) {
            val stepParent = if (bStepChildOfA) personA else personB
            val stepChild = if (bStepChildOfA) personB else personA
            val spYr = FamilyLinkValidator.extractYear(stepParent.birthDate)
            val scYr = FamilyLinkValidator.extractYear(stepChild.birthDate)
            val ageInvNote = if (spYr != null && scYr != null && spYr > scYr) {
                val diff = spYr - scYr
                " Generational & Affinity Age Note: Although ${stepChild.firstName} (born $scYr) is $diff year(s) older than ${stepParent.firstName} (born $spYr), ${stepParent.firstName} holds the step-parent role through marriage to ${stepChild.firstName}'s parent."
            } else ""
            return TraceResult(
                personA = personA, personB = personB,
                isRelated = true,
                relationshipType = if (bStepChildOfA) "Step-Parent" else "Step-Child",
                relationshipCategory = "Affinity / Step",
                degreeOfConsanguinity = 0,
                commonAncestor = null,
                commonAncestors = emptyList(),
                bloodlineSubtype = "Step-Family Affinity (0% Blood)",
                isBiologicalBloodRelated = false,
                sharedBloodPercentage = 0.0,
                pathFromA = listOf(personA),
                pathFromB = listOf(personB),
                explanation = "${stepParent.firstName} is the step-parent of ${stepChild.firstName} (0% biological blood). Under Article 38(2) of the Family Code of the Philippines, marriage between step-parents and step-children is strictly not allowed (legally void from the start) for public policy.$ageInvNote",
                distanceA = 1, distanceB = 0,
                legalStatus = "Void (Public Policy)",
                legalArticle = "Art. 38(2) Family Code",
                isMarriageProhibited = true,
                legalDescription = "Marriage between step-parents and step-children is strictly not allowed for public policy under Article 38(2) of the Family Code."
            )
        }

        // 3b. Adoptive Siblings (Art. 38(7) & Art. 38(8)) across BOTH dual & legacy adoptive slots (Guardrail 4)
        val aAdoptParentIds = personA.allAdoptiveParentIds().mapNotNull { lookupExisting(it) }
        val bAdoptParentIds = personB.allAdoptiveParentIds().mapNotNull { lookupExisting(it) }
        val aBioParentIds = personA.allBiologicalParentIds().mapNotNull { lookupExisting(it) }
        val bBioParentIds = personB.allBiologicalParentIds().mapNotNull { lookupExisting(it) }

        val sharedBothAdopt = aAdoptParentIds.firstOrNull { ap -> bAdoptParentIds.any { bp -> sameId(ap.id, bp.id) } }
        val sharedAdoptBio = aAdoptParentIds.firstOrNull { ap -> bBioParentIds.any { bp -> sameId(ap.id, bp.id) } }
            ?: bAdoptParentIds.firstOrNull { bp -> aBioParentIds.any { ap -> sameId(ap.id, bp.id) } }

        if (sharedBothAdopt != null || sharedAdoptBio != null) {
            val sharedAdopter = (sharedBothAdopt ?: sharedAdoptBio)!!
            val article = if (sharedBothAdopt != null) "Art. 38(8) Family Code" else "Art. 38(7) Family Code"
            val desc = if (sharedBothAdopt != null) {
                "Marriage between adopted children of the same adopting parent is strictly not allowed for public policy under Article 38(8) of the Family Code."
            } else {
                "Marriage between an adopted child and a biological child of the same adopting parent is strictly not allowed for public policy under Article 38(7) of the Family Code."
            }
            val adopterName = "${sharedAdopter.firstName} ${sharedAdopter.lastName}".trim().ifBlank { "the same adopter" }
            return TraceResult(
                personA = personA, personB = personB,
                isRelated = true,
                relationshipType = "Adoptive Siblings",
                relationshipCategory = "Legal / Adoptive",
                degreeOfConsanguinity = 0,
                commonAncestor = null,
                commonAncestors = emptyList(),
                bloodlineSubtype = "Legal Adoption via $adopterName (0% Blood)",
                isBiologicalBloodRelated = false,
                sharedBloodPercentage = 0.0,
                pathFromA = listOf(personA, sharedAdopter),
                pathFromB = listOf(personB, sharedAdopter),
                explanation = "${personA.firstName} and ${personB.firstName} share 0% biological blood, but are legally siblings through adopting parent $adopterName. Under $article of the Family Code of the Philippines, marriage between them is strictly not allowed for public policy.",
                distanceA = 1, distanceB = 1,
                legalStatus = "Void (Public Policy)",
                legalArticle = article,
                isMarriageProhibited = true,
                legalDescription = desc
            )
        }

        // 4. Step-Siblings (Rule 3 & 5: Share no biological/adoptive parent, but parents are non-annulled spouses)
        val aParentsList = listOfNotNull(aFather, aMother)
        val bParentsList = listOfNotNull(bFather, bMother)
        val parentsAreMarried = aParentsList.any { ap ->
            bParentsList.any { bp ->
                !sameId(ap.id, bp.id) && isNonAnnulledSpouse(ap, bp)
            }
        }
        val isBioRel = { r: String? -> r.isNullOrBlank() || relTypeEquals(r, "Biological") }
        val sharesAnyBio = (aFather != null && bFather != null && sameId(aFather.id, bFather.id) && isBioRel(personA.fatherRelationshipType) && isBioRel(personB.fatherRelationshipType)) ||
                (aMother != null && bMother != null && sameId(aMother.id, bMother.id) && isBioRel(personA.motherRelationshipType) && isBioRel(personB.motherRelationshipType))

        if (parentsAreMarried && !sharesAnyBio) {
            val connectingParentA = aParentsList.first { ap ->
                bParentsList.any { bp -> !sameId(ap.id, bp.id) && isNonAnnulledSpouse(ap, bp) }
            }
            val connectingParentB = bParentsList.first { bp ->
                !sameId(connectingParentA.id, bp.id) && isNonAnnulledSpouse(connectingParentA, bp)
            }
            return TraceResult(
                personA = personA,
                personB = personB,
                isRelated = true,
                relationshipType = "Step-Siblings",
                relationshipCategory = "Affinity / Step",
                degreeOfConsanguinity = 0,
                commonAncestor = null,
                commonAncestors = emptyList(),
                isBiologicalBloodRelated = false,
                sharedBloodPercentage = 0.0,
                pathFromA = listOf(personA, connectingParentA),
                pathFromB = listOf(personB, connectingParentB),
                explanation = "${personA.firstName} and ${personB.firstName} are step-siblings through the marriage of their parents (${connectingParentA.firstName} and ${connectingParentB.firstName}). They share 0% biological blood, so close-blood marriage rules under Articles 37 and 38 do not block them.",
                distanceA = 1, distanceB = 1,
                legalStatus = "Permissible under Philippine Law",
                legalArticle = "Family Code (No Impediment)",
                isMarriageProhibited = false,
                legalDescription = "Step-siblings share no biological bloodline. There is no close-blood marriage restriction under the Family Code of the Philippines."
            )
        }

        // 5. Parent-in-Law & Child-in-Law (Art. 38(3) Family Code — Direct Affinity, excludes annulled & step slots)
        val childOfAMarriedToB = personMap.values.firstOrNull { child ->
            !sameId(child.id, personA.id) && !sameId(child.id, personB.id) &&
                child.hasBiologicalParent(personA.id) &&
                isNonAnnulledSpouse(child, personB)
        }
        val childOfBMarriedToA = personMap.values.firstOrNull { child ->
            !sameId(child.id, personA.id) && !sameId(child.id, personB.id) &&
                child.hasBiologicalParent(personB.id) &&
                isNonAnnulledSpouse(child, personA)
        }

        if (childOfAMarriedToB != null || childOfBMarriedToA != null) {
            val aIsParentInLaw = childOfAMarriedToB != null
            val parentInLaw = if (aIsParentInLaw) personA else personB
            val childInLaw = if (aIsParentInLaw) personB else personA
            val connectingChild = (childOfAMarriedToB ?: childOfBMarriedToA)!!

            val pInLawRole = when {
                parentInLaw.gender.equals("Male", ignoreCase = true) -> "Father-in-Law"
                parentInLaw.gender.equals("Female", ignoreCase = true) -> "Mother-in-Law"
                else -> "Parent-in-Law"
            }
            val cInLawRole = when {
                childInLaw.gender.equals("Male", ignoreCase = true) -> "Son-in-Law"
                childInLaw.gender.equals("Female", ignoreCase = true) -> "Daughter-in-Law"
                else -> "Child-in-Law"
            }
            val label = if (aIsParentInLaw) "$pInLawRole / $cInLawRole" else "$cInLawRole / $pInLawRole"
            val pInLawYear = FamilyLinkValidator.extractYear(parentInLaw.birthDate)
            val cInLawYear = FamilyLinkValidator.extractYear(childInLaw.birthDate)
            val ageInsightNote = if (pInLawYear != null && cInLawYear != null && pInLawYear > cInLawYear) {
                val diff = pInLawYear - cInLawYear
                " Generational & Affinity Age Note: Although ${childInLaw.firstName} (born $cInLawYear) is $diff year(s) older than ${parentInLaw.firstName} (born $pInLawYear), ${parentInLaw.firstName} holds the ${pInLawRole.lowercase()} title because ${parentInLaw.firstName} is the biological parent of ${connectingChild.firstName}, who is married to ${childInLaw.firstName}."
            } else {
                ""
            }

            return TraceResult(
                personA = personA,
                personB = personB,
                isRelated = true,
                relationshipType = label,
                relationshipCategory = "Affinity / In-Law",
                degreeOfConsanguinity = 0,
                commonAncestor = connectingChild,
                pathFromA = if (aIsParentInLaw) listOf(personA, connectingChild) else listOf(personA),
                pathFromB = if (aIsParentInLaw) listOf(personB) else listOf(personB, connectingChild),
                explanation = "${parentInLaw.firstName} is the ${pInLawRole.lowercase()} of ${childInLaw.firstName} through ${connectingChild.firstName} ${connectingChild.lastName}'s marriage to ${childInLaw.firstName}. While they share 0% biological blood, under Article 38(3) of the Family Code of the Philippines, marriage between a parent-in-law and child-in-law is strictly not allowed (legally void from the start) for public policy.$ageInsightNote",
                distanceA = 1,
                distanceB = 1,
                legalStatus = "Void (Public Policy)",
                legalArticle = "Art. 38(3) Family Code",
                isMarriageProhibited = true,
                legalDescription = "Under Philippine law, marriage between a parent-in-law and a child-in-law is strictly not allowed for public policy under Article 38(3) of the Family Code — unless the connecting marriage was legally annulled.",
                commonAncestors = listOf(connectingChild),
                bloodlineSubtype = "Affinity via ${connectingChild.firstName} ${connectingChild.lastName}".trim()
            )
        }

        // 6. Siblings-in-Law (Brother-in-Law / Sister-in-Law — Collateral Affinity)
        val spousesOfA = (personA.allSpouseIds().mapNotNull { lookupExisting(it) } +
            personMap.values.filter { it.hasSpouseId(personA.id) })
            .filter { !sameId(it.id, personA.id) }
            .distinctBy { it.id }
        val spousesOfB = (personB.allSpouseIds().mapNotNull { lookupExisting(it) } +
            personMap.values.filter { it.hasSpouseId(personB.id) })
            .filter { !sameId(it.id, personB.id) }
            .distinctBy { it.id }
        val spouseOfA = spousesOfA.firstOrNull()
        val spouseOfB = spousesOfB.firstOrNull()

        fun areBioOrAdoptiveSiblings(p1: Person, p2: Person): Boolean {
            if (sameId(p1.id, p2.id)) return false
            val f1 = lookupExisting(p1.fatherId)?.takeIf { !sameId(it.id, p1.id) }
            val f2 = lookupExisting(p2.fatherId)?.takeIf { !sameId(it.id, p2.id) }
            val m1 = lookupExisting(p1.motherId)?.takeIf { !sameId(it.id, p1.id) }
            val m2 = lookupExisting(p2.motherId)?.takeIf { !sameId(it.id, p2.id) }
            val sharesFather = f1 != null && f2 != null && sameId(f1.id, f2.id) &&
                !relTypeEquals(p1.fatherRelationshipType, "Step") && !relTypeEquals(p2.fatherRelationshipType, "Step")
            val sharesMother = m1 != null && m2 != null && sameId(m1.id, m2.id) &&
                !relTypeEquals(p1.motherRelationshipType, "Step") && !relTypeEquals(p2.motherRelationshipType, "Step")
            return sharesFather || sharesMother
        }

        val matchingSpouseOfA = spousesOfA.firstOrNull { areBioOrAdoptiveSiblings(it, personB) }
        val matchingSpouseOfB = spousesOfB.firstOrNull { areBioOrAdoptiveSiblings(it, personA) }
        val aSpouseIsSiblingOfB = matchingSpouseOfA != null
        val bSpouseIsSiblingOfA = matchingSpouseOfB != null

        if (aSpouseIsSiblingOfB || bSpouseIsSiblingOfA) {
            val connectingSpouse = if (aSpouseIsSiblingOfB) matchingSpouseOfA!! else matchingSpouseOfB!!
            return TraceResult(
                personA = personA,
                personB = personB,
                isRelated = true,
                relationshipType = "Siblings-in-Law",
                relationshipCategory = "Affinity / In-Law",
                degreeOfConsanguinity = 0,
                commonAncestor = connectingSpouse,
                pathFromA = if (aSpouseIsSiblingOfB) listOf(personA, connectingSpouse) else listOf(personA),
                pathFromB = if (bSpouseIsSiblingOfA) listOf(personB, connectingSpouse) else listOf(personB),
                explanation = "${personA.firstName} and ${personB.firstName} are siblings-in-law (collateral affinity) through the marriage of ${connectingSpouse.firstName} ${connectingSpouse.lastName}. They share 0 degrees of biological consanguinity.",
                distanceA = 1,
                distanceB = 1,
                legalStatus = "Permissible under Philippine Law",
                legalArticle = "Family Code (Collateral Affinity)",
                isMarriageProhibited = false,
                legalDescription = "Siblings-in-law share no biological bloodline (0 degrees of consanguinity). Collateral affinity is not an impediment under Articles 37 or 38 of the Family Code once any prior existing marriage is dissolved.",
                commonAncestors = listOf(connectingSpouse),
                bloodlineSubtype = "Affinity via ${connectingSpouse.firstName} ${connectingSpouse.lastName}".trim()
            )
        }

        // 7. Universal Extended Spouse-Bridge Affinity (Grandparent-in-Law, Uncle/Aunt-in-Law, Cousin-in-Law, etc.)
        val matchedSpouseBPair = spousesOfB
            .filter { it.id != personA.id }
            .mapNotNull { spB -> traceBiologicalOnly(personA.id, spB.id, personMap)?.let { spB to it } }
            .minByOrNull { it.second.distanceA + it.second.distanceB }
        val bioAToSpouseB = matchedSpouseBPair?.second

        val matchedSpouseAPair = spousesOfA
            .filter { it.id != personB.id }
            .mapNotNull { spA -> traceBiologicalOnly(spA.id, personB.id, personMap)?.let { spA to it } }
            .minByOrNull { it.second.distanceA + it.second.distanceB }
        val bioBToSpouseA = matchedSpouseAPair?.second

        if (bioAToSpouseB != null || bioBToSpouseA != null) {
            val viaSpouseB = bioAToSpouseB != null && (
                bioBToSpouseA == null ||
                    (bioAToSpouseB.distanceA + bioAToSpouseB.distanceB) <= (bioBToSpouseA.distanceA + bioBToSpouseA.distanceB)
                )
            val bioTrace = if (viaSpouseB) bioAToSpouseB!! else bioBToSpouseA!!
            val connectingSpouse = if (viaSpouseB) matchedSpouseBPair!!.first else matchedSpouseAPair!!.first
            val bloodRelative = if (viaSpouseB) personA else personB
            val marriedInPerson = if (viaSpouseB) personB else personA

            val distRelative = if (viaSpouseB) bioTrace.distanceA else bioTrace.distanceB
            val distSpouse = if (viaSpouseB) bioTrace.distanceB else bioTrace.distanceA

            val inLawLabel = formatExtendedInLawTitle(
                bloodRelative = bloodRelative,
                marriedInPerson = marriedInPerson,
                distRelative = distRelative,
                distSpouse = distSpouse,
                baseBioType = bioTrace.relationshipType,
                aIsBloodRelative = viaSpouseB
            )

            // Build complete route path across the bloodline + marriage bridge
            val fullPathFromA: List<Person>
            val fullPathFromB: List<Person>
            val bridgeHighlightNodes: List<Person>

            if (viaSpouseB) {
                // personA is blood-related to spouseOfB, and spouseOfB is married to personB
                val bioChainAtoSpouseB = buildCompleteBioChain(bioTrace)
                fullPathFromA = bioChainAtoSpouseB
                fullPathFromB = listOf(personB, connectingSpouse)
                bridgeHighlightNodes = listOf(connectingSpouse)
            } else {
                // personB is blood-related to spouseOfA, and spouseOfA is married to personA
                val bioChainBtoSpouseA = buildCompleteBioChain(bioTrace).reversed()
                fullPathFromA = listOf(personA, connectingSpouse)
                fullPathFromB = bioChainBtoSpouseA
                bridgeHighlightNodes = listOf(connectingSpouse)
            }

            val spouseFullName = "${connectingSpouse.firstName} ${connectingSpouse.lastName}".trim()
            val bioSummary = describeBioRoleToSpouse(bloodRelative, connectingSpouse, distRelative, distSpouse, bioTrace.relationshipType)
            val isStepGrandparentCase = distRelative >= 2 && distSpouse == 0
            val isLinealInLawAscendantCase = distRelative == 0 && distSpouse >= 1 &&
                isNonAnnulledSpouse(connectingSpouse, marriedInPerson)
            val relCategory = if (isStepGrandparentCase) "Affinity / Step" else "Affinity / In-Law"

            val stepAgeNote = if (isStepGrandparentCase) {
                val stepGpYear = FamilyLinkValidator.extractYear(marriedInPerson.birthDate)
                val stepGcYear = FamilyLinkValidator.extractYear(bloodRelative.birthDate)
                if (stepGpYear != null && stepGcYear != null && stepGpYear > stepGcYear) {
                    val diff = stepGpYear - stepGcYear
                    " Generational & Step-Family Age Note: Although ${marriedInPerson.firstName} (born $stepGpYear) is $diff year(s) younger than ${bloodRelative.firstName} (born $stepGcYear), ${marriedInPerson.firstName} is ${bloodRelative.firstName}'s step-grandparent by marriage to biological grandparent $spouseFullName."
                } else {
                    ""
                }
            } else {
                ""
            }

            val resolvedLegalStatus = if (isLinealInLawAscendantCase) {
                "Void (Public Policy)"
            } else {
                "0° Blood Consanguinity (Connected by Marriage)"
            }
            val resolvedLegalArticle = if (isLinealInLawAscendantCase) {
                "Art. 38(3) Family Code (Lineal Affinity via $spouseFullName)"
            } else {
                "Family Code (Extended Affinity via $spouseFullName)"
            }
            val resolvedLegalDesc = if (isLinealInLawAscendantCase) {
                "Under Article 38(3) of the Family Code of the Philippines, marriage between direct lineal ascendants and descendants by affinity ($inLawLabel via $spouseFullName) is prohibited for public policy and void from the beginning — even though they share 0 degrees of biological blood."
            } else {
                "${personA.firstName} and ${personB.firstName} are connected by marriage through $spouseFullName ($inLawLabel). They share no biological bloodline (0 degrees of consanguinity)."
            }

            return TraceResult(
                personA = personA,
                personB = personB,
                isRelated = true,
                relationshipType = inLawLabel,
                relationshipCategory = relCategory,
                degreeOfConsanguinity = 0,
                commonAncestor = connectingSpouse,
                pathFromA = fullPathFromA,
                pathFromB = fullPathFromB,
                explanation = "$bioSummary, and $spouseFullName is married to ${marriedInPerson.firstName} ${marriedInPerson.lastName}. Through this marriage bridge, ${personA.firstName} and ${personB.firstName} are connected as $inLawLabel (Affinity / By Marriage) with 0 degrees of biological blood consanguinity.$stepAgeNote",
                distanceA = if (viaSpouseB) maxOf(1, bioTrace.distanceA + bioTrace.distanceB) else 1,
                distanceB = if (viaSpouseB) 1 else maxOf(1, bioTrace.distanceA + bioTrace.distanceB),
                legalStatus = resolvedLegalStatus,
                legalArticle = resolvedLegalArticle,
                isMarriageProhibited = isLinealInLawAscendantCase,
                legalDescription = decorateLegalDescriptionWithStatusNote(
                    personA,
                    personB,
                    resolvedLegalDesc,
                    personMap
                ),
                commonAncestors = bridgeHighlightNodes,
                bloodlineSubtype = "Marriage Bridge: $spouseFullName"
            )
        }

        // 8. Co-Parents-in-Law (Balae) — Child of Person A is married to Child of Person B
        val childrenOfA = personMap.values.filter { it.fatherId == personA.id || it.motherId == personA.id }
        val childrenOfB = personMap.values.filter { it.fatherId == personB.id || it.motherId == personB.id }
        val marriedChildrenPair = childrenOfA.firstNotNullOfOrNull { cA ->
            val cB = childrenOfB.firstOrNull { it.id != cA.id && (cA.hasSpouseId(it.id) || it.hasSpouseId(cA.id)) }
            if (cB != null) cA to cB else null
        }
        if (marriedChildrenPair != null) {
            val (childA, childB) = marriedChildrenPair
            val coupleNames = "${childA.firstName} ${childA.lastName} & ${childB.firstName} ${childB.lastName}"
            return TraceResult(
                personA = personA,
                personB = personB,
                isRelated = true,
                relationshipType = "Co-Parents-in-Law (Balae)",
                relationshipCategory = "Affinity / In-Law",
                degreeOfConsanguinity = 0,
                commonAncestor = childA,
                pathFromA = listOf(personA, childA),
                pathFromB = listOf(personB, childB),
                explanation = "${personA.firstName} and ${personB.firstName} are co-parents-in-law (Filipino 'Balae') through the marriage of their children, $coupleNames. They share 0 degrees of biological consanguinity.",
                distanceA = 1,
                distanceB = 1,
                legalStatus = "0° Blood Consanguinity (Connected by Marriage)",
                legalArticle = "Family Code (No Blood Impediment)",
                isMarriageProhibited = false,
                legalDescription = decorateLegalDescriptionWithStatusNote(
                    personA,
                    personB,
                    "Co-parents-in-law (Balae) share no biological bloodline (0 degrees of consanguinity) and have no marriage impediment under Articles 37 or 38 of the Family Code.",
                    personMap
                ),
                commonAncestors = listOf(childA, childB),
                bloodlineSubtype = "Marriage Bridge: $coupleNames"
            )
        }

        // 9. Co-In-Laws (Bilas / Spouses of Blood Relatives — checks ALL current & former spouses)
        for (spA in spousesOfA) {
            for (spB in spousesOfB) {
                if (sameId(spA.id, spB.id)) continue
                val spousesBio = traceBiologicalOnly(spA.id, spB.id, personMap)
                if (spousesBio != null && spousesBio.isRelated) {
                    val isCoSiblingsInLaw = spousesBio.distanceA == 1 && spousesBio.distanceB == 1
                    val relTitle = if (isCoSiblingsInLaw) {
                        "Co-Siblings-in-Law (Bilas)"
                    } else {
                        "${spousesBio.relationshipType} by Marriage"
                    }
                    val coupleBridge = "${spA.firstName} ${spA.lastName} & ${spB.firstName} ${spB.lastName}"
                    return TraceResult(
                        personA = personA,
                        personB = personB,
                        isRelated = true,
                        relationshipType = relTitle,
                        relationshipCategory = "Affinity / In-Law",
                        degreeOfConsanguinity = 0,
                        commonAncestor = spA,
                        pathFromA = listOf(personA, spA) + spousesBio.pathFromA.drop(1),
                        pathFromB = listOf(personB, spB) + spousesBio.pathFromB.drop(1),
                        explanation = "${personA.firstName} is married to ${spA.firstName} ${spA.lastName}, and ${personB.firstName} is married to ${spB.firstName} ${spB.lastName} (${spousesBio.relationshipType.lowercase()}). Through their spouses, they are connected as $relTitle with 0 degrees of biological blood consanguinity.",
                        distanceA = 1 + spousesBio.distanceA,
                        distanceB = 1 + spousesBio.distanceB,
                        legalStatus = "0° Blood Consanguinity (Connected by Marriage)",
                        legalArticle = "Family Code (Extended Affinity)",
                        isMarriageProhibited = false,
                        legalDescription = decorateLegalDescriptionWithStatusNote(
                            personA,
                            personB,
                            "Connected through two marriages ($coupleBridge). They share no biological bloodline (0 degrees of consanguinity).",
                            personMap
                        ),
                        commonAncestors = (listOf(spA, spB) + spousesBio.commonAncestors).distinctBy { it.id },
                        bloodlineSubtype = "Marriage Bridge: $coupleBridge"
                    )
                }
            }
        }

        return null
    }

    /**
     * Collects secondary legal, adoptive, or affinity roles between [personA] and [personB] when they
     * ALREADY share a biological bloodline. Returns empty list for pure bloodlines (auto-hiding the
     * secondary Legal/Civil UI card unless an actual dual role exists).
     */
    private fun collectDualLegalSecondaryLinks(
        personA: Person,
        personB: Person,
        personMap: Map<String, Person>
    ): List<SecondaryRelationshipLink> {
        fun sameId(id1: String?, id2: String?): Boolean {
            if (id1.isNullOrBlank() || id2.isNullOrBlank()) return false
            return id1.trim().equals(id2.trim(), ignoreCase = true)
        }
        fun lookup(rawId: String?): Person? {
            val clean = rawId?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            return personMap[clean] ?: personMap.values.firstOrNull { it.id.trim().equals(clean, ignoreCase = true) }
        }

        val links = mutableListOf<SecondaryRelationshipLink>()

        // 1. Marital Link (e.g. 2nd Cousins who legally married each other)
        if (!sameId(personA.id, personB.id) && (personA.hasSpouseId(personB.id) || personB.hasSpouseId(personA.id))) {
            val isFormer = personA.formerSpouseIds.any { sameId(it, personB.id) } ||
                personB.formerSpouseIds.any { sameId(it, personA.id) }
            val eitherDeceased = !personA.isLiving || !personB.isLiving
            val label = when {
                isFormer && eitherDeceased -> "Also: Former / Late Spouse"
                isFormer -> "Also: Former Spouse"
                else -> "Also: Legally Married Spouse"
            }
            links.add(
                SecondaryRelationshipLink(
                    relationshipLabel = label,
                    category = "Affinity / Marital",
                    legalArticle = "Arts. 35(4) & 41 Family Code",
                    isMarriageProhibited = !isFormer,
                    explanation = if (isFormer) {
                        "${personA.firstName} and ${personB.firstName} also share a prior marriage record."
                    } else {
                        "${personA.firstName} and ${personB.firstName} are legally recorded as married spouses."
                    }
                )
            )
        }

        // 2. Direct Adoptive Parent / Adopted Child (Art. 38(4))
        val aAdoptedByB = personA.hasAdoptiveParent(personB.id)
        val bAdoptedByA = personB.hasAdoptiveParent(personA.id)
        if (aAdoptedByB || bAdoptedByA) {
            val adopter = if (bAdoptedByA) personA else personB
            val adoptee = if (bAdoptedByA) personB else personA
            val roleLabel = if (bAdoptedByA) {
                if (adopter.gender.equals("Male", ignoreCase = true)) "Also: Legal Adoptive Father"
                else if (adopter.gender.equals("Female", ignoreCase = true)) "Also: Legal Adoptive Mother"
                else "Also: Legal Adopting Parent"
            } else {
                "Also: Legally Adopted Child"
            }
            links.add(
                SecondaryRelationshipLink(
                    relationshipLabel = roleLabel,
                    category = "Legal / Adoptive",
                    legalArticle = "Art. 38(4) Family Code",
                    isMarriageProhibited = true,
                    explanation = "${adopter.firstName} is also the legal adopting parent of ${adoptee.firstName}; marriage between adopter and adopted child is void under Article 38(4)."
                )
            )
        }

        // 3. Spouse of Adopter / Adopted Child (Art. 38(5))
        val aAdoptParentObjs = personA.allAdoptiveParentIds().mapNotNull { lookup(it) }
        val bAdoptParentObjs = personB.allAdoptiveParentIds().mapNotNull { lookup(it) }
        val bSpouseOfAAdopter = aAdoptParentObjs.firstOrNull { p -> !sameId(p.id, personB.id) && isNonAnnulledSpouse(p, personB) }
        val aSpouseOfBAdopter = bAdoptParentObjs.firstOrNull { p -> !sameId(p.id, personA.id) && isNonAnnulledSpouse(p, personA) }
        if (bSpouseOfAAdopter != null || aSpouseOfBAdopter != null) {
            val adopter = (aSpouseOfBAdopter ?: bSpouseOfAAdopter)!!
            links.add(
                SecondaryRelationshipLink(
                    relationshipLabel = "Also: Spouse of Adopter / Adopted Child",
                    category = "Legal / Adoptive",
                    legalArticle = "Art. 38(5) Family Code",
                    isMarriageProhibited = true,
                    explanation = "One is the spouse/surviving spouse of adopter ${adopter.firstName}, creating an Article 38(5) marriage prohibition."
                )
            )
        }

        // 4. Adopter / Spouse of Adopted Child (Art. 38(6))
        val art386Child = personMap.values.firstOrNull { child ->
            !sameId(child.id, personA.id) && !sameId(child.id, personB.id) &&
                ((child.hasAdoptiveParent(personA.id) && isNonAnnulledSpouse(child, personB)) ||
                    (child.hasAdoptiveParent(personB.id) && isNonAnnulledSpouse(child, personA)))
        }
        if (art386Child != null) {
            links.add(
                SecondaryRelationshipLink(
                    relationshipLabel = "Also: Adopter / Spouse of Adopted Child",
                    category = "Legal / Adoptive",
                    legalArticle = "Art. 38(6) Family Code",
                    isMarriageProhibited = true,
                    explanation = "One legally adopted ${art386Child.firstName}, who married the other, creating an Article 38(6) marriage prohibition."
                )
            )
        }

        // 5. Adoptive Siblings (Art. 38(7) & Art. 38(8) — Guardrail 4 Safe Default)
        val aBioParentObjs = personA.allBiologicalParentIds().mapNotNull { lookup(it) }
        val bBioParentObjs = personB.allBiologicalParentIds().mapNotNull { lookup(it) }
        val sharedBothAdopt = aAdoptParentObjs.firstOrNull { ap -> bAdoptParentObjs.any { bp -> sameId(ap.id, bp.id) } }
        val sharedAdoptBio = aAdoptParentObjs.firstOrNull { ap -> bBioParentObjs.any { bp -> sameId(ap.id, bp.id) } }
            ?: bAdoptParentObjs.firstOrNull { bp -> aBioParentObjs.any { ap -> sameId(ap.id, bp.id) } }
        if (sharedBothAdopt != null || sharedAdoptBio != null) {
            val sharedAdopter = (sharedBothAdopt ?: sharedAdoptBio)!!
            val article = if (sharedBothAdopt != null) "Art. 38(8) Family Code" else "Art. 38(7) Family Code"
            links.add(
                SecondaryRelationshipLink(
                    relationshipLabel = "Also: Legal Adoptive Siblings",
                    category = "Legal / Adoptive",
                    legalArticle = article,
                    isMarriageProhibited = true,
                    explanation = "Linked legally under adopter ${sharedAdopter.firstName}; marriage is prohibited under $article even if shared blood is distant."
                )
            )
        }

        // 6. Step-Parent / Step-Child (Art. 38(2)) — excludes biological parents & adoption-captured roles
        if (!aAdoptedByB && !bAdoptedByA && bSpouseOfAAdopter == null && aSpouseOfBAdopter == null) {
            val aStepByB = !personA.hasBiologicalParent(personB.id) && (
                (aBioParentObjs.any { isValidStepParentSpouse(it, personB, personA) }) ||
                (sameId(personA.fatherId, personB.id) && personA.fatherRelationshipType.equals("Step", true)) ||
                (sameId(personA.motherId, personB.id) && personA.motherRelationshipType.equals("Step", true))
            )
            val bStepByA = !personB.hasBiologicalParent(personA.id) && (
                (bBioParentObjs.any { isValidStepParentSpouse(it, personA, personB) }) ||
                (sameId(personB.fatherId, personA.id) && personB.fatherRelationshipType.equals("Step", true)) ||
                (sameId(personB.motherId, personA.id) && personB.motherRelationshipType.equals("Step", true))
            )
            if (aStepByB || bStepByA) {
                links.add(
                    SecondaryRelationshipLink(
                        relationshipLabel = if (bStepByA) "Also: Step-Parent" else "Also: Step-Child",
                        category = "Affinity / Step",
                        legalArticle = "Art. 38(2) Family Code",
                        isMarriageProhibited = true,
                        explanation = "Step-parent and step-child affinity prohibits marriage under Article 38(2) of the Family Code."
                    )
                )
            }
        }

        // 7. Lineal In-Law Affinity (Art. 38(3)) — parent-in-law / grandparent-in-law / child-in-law / grandchild-in-law
        // Check O(1) spouse check FIRST before walking biological ancestry so 200+ member trees stay sub-millisecond!
        if (art386Child == null) {
            val inLawDescendant = personMap.values.firstOrNull { descendant ->
                !sameId(descendant.id, personA.id) && !sameId(descendant.id, personB.id) &&
                    ((isNonAnnulledSpouse(descendant, personB) &&
                        (descendant.hasBiologicalParent(personA.id) || isBiologicalDescendantOf(descendant, personA.id, personMap))) ||
                        (isNonAnnulledSpouse(descendant, personA) &&
                            (descendant.hasBiologicalParent(personB.id) || isBiologicalDescendantOf(descendant, personB.id, personMap))))
            }
            if (inLawDescendant != null) {
                val isDirectChild = inLawDescendant.hasBiologicalParent(personA.id) ||
                    inLawDescendant.hasBiologicalParent(personB.id)
                val label = if (isDirectChild) {
                    "Also: Parent-in-Law / Child-in-Law"
                } else {
                    "Also: Direct Lineal In-Law"
                }
                links.add(
                    SecondaryRelationshipLink(
                        relationshipLabel = label,
                        category = "Affinity / In-Law",
                        legalArticle = "Art. 38(3) Family Code",
                        isMarriageProhibited = true,
                        explanation = "Marriage between direct lineal in-laws (through ${inLawDescendant.firstName}) is prohibited under Article 38(3) of the Family Code."
                    )
                )
            }
        }

        return links
    }

    private fun isBiologicalDescendantOf(
        descendant: Person,
        ancestorId: String,
        personMap: Map<String, Person>
    ): Boolean {
        val cleanAncestor = ancestorId.trim()
        if (cleanAncestor.isBlank() || descendant.id.trim().equals(cleanAncestor, ignoreCase = true)) return false
        val visited = HashSet<String>()
        val queue = ArrayDeque<Person>()
        queue.add(descendant)
        visited.add(descendant.id.trim().lowercase())
        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            val bioParents = listOfNotNull(
                current.effectiveBiologicalFatherId(),
                current.effectiveBiologicalMotherId()
            )
            for (pid in bioParents) {
                val cleanPid = pid.trim()
                if (cleanPid.equals(cleanAncestor, ignoreCase = true)) return true
                val parent = personMap[pid] ?: personMap[cleanPid]
                    ?: personMap.values.firstOrNull { it.id.trim().equals(cleanPid, ignoreCase = true) }
                    ?: continue
                if (visited.add(parent.id.trim().lowercase())) {
                    queue.add(parent)
                }
            }
        }
        return false
    }

    private fun isNonAnnulledSpouse(a: Person, b: Person): Boolean {
        if (!a.hasSpouseId(b.id) && !b.hasSpouseId(a.id)) return false
        val recA = a.marriageRecordFor(b.id)
        val recB = b.marriageRecordFor(a.id)
        if (recA?.status.equals("Annulled", ignoreCase = true) ||
            recB?.status.equals("Annulled", ignoreCase = true)
        ) {
            return false
        }
        val isFormer = a.formerSpouseIds.any { it.equals(b.id, ignoreCase = true) } ||
            b.formerSpouseIds.any { it.equals(a.id, ignoreCase = true) }
        if (isFormer && (a.maritalStatus.equals("Annulled", ignoreCase = true) ||
                b.maritalStatus.equals("Annulled", ignoreCase = true))
        ) {
            return false
        }
        return true
    }

    private fun isValidStepParentSpouse(parent: Person, spouse: Person, child: Person): Boolean {
        if (!isNonAnnulledSpouse(parent, spouse)) return false
        if (parent.id.equals(spouse.id, ignoreCase = true)) return false
        if (child.birthDate.isNotBlank()) {
            val rec = parent.marriageRecordFor(spouse.id) ?: spouse.marriageRecordFor(parent.id)
            val endDate = rec?.endDate?.takeIf { it.isNotBlank() }
                ?: spouse.deathDate.takeIf { !spouse.isLiving && it.isNotBlank() }
                ?: parent.deathDate.takeIf { !parent.isLiving && it.isNotBlank() }
                ?: ""
            if (endDate.isNotBlank()) {
                val cmp = FamilyLinkValidator.compareDatesChronologically(endDate, child.birthDate)
                if (cmp != null && cmp < 0) return false
            }
        }
        return true
    }

    /**
     * Pure biological consanguinity trace between two members without non-biological recursion.
     */
    private fun traceBiologicalOnly(
        personAId: String,
        personBId: String,
        personMap: Map<String, Person>
    ): TraceResult? {
        if (personAId == personBId) return null
        val personA = personMap[personAId] ?: return null
        val personB = personMap[personBId] ?: return null

        val ancestorsA = ancestorFinder.findAncestors(personAId, personMap)
        val ancestorsB = ancestorFinder.findAncestors(personBId, personMap)

        if (ancestorsB.containsKey(personAId)) {
            val (distance, path) = ancestorsB[personAId]!!
            val classification = classifier.classify(0, distance, isLineal = true)
            return TraceResult(
                personA = personA, personB = personB,
                isRelated = true,
                relationshipType = classification.label,
                relationshipCategory = classification.category,
                degreeOfConsanguinity = classification.degree,
                commonAncestor = personA,
                pathFromA = listOf(personA),
                pathFromB = path,
                explanation = "",
                distanceA = 0, distanceB = distance,
                commonAncestors = listOf(personA)
            )
        }

        if (ancestorsA.containsKey(personBId)) {
            val (distance, path) = ancestorsA[personBId]!!
            val classification = classifier.classify(distance, 0, isLineal = true)
            return TraceResult(
                personA = personA, personB = personB,
                isRelated = true,
                relationshipType = classification.label,
                relationshipCategory = classification.category,
                degreeOfConsanguinity = classification.degree,
                commonAncestor = personB,
                pathFromA = path,
                pathFromB = listOf(personB),
                explanation = "",
                distanceA = distance, distanceB = 0,
                commonAncestors = listOf(personB)
            )
        }

        val commonAncestorIds = ancestorsA.keys.intersect(ancestorsB.keys)
        if (commonAncestorIds.isEmpty()) return null

        var nearestAncestorId = ""
        var minTotalDistance = Int.MAX_VALUE
        var bestD1 = 0
        var bestD2 = 0

        for (ancestorId in commonAncestorIds) {
            val d1 = ancestorsA[ancestorId]!!.first
            val d2 = ancestorsB[ancestorId]!!.first
            val total = d1 + d2
            if (total < minTotalDistance) {
                minTotalDistance = total
                nearestAncestorId = ancestorId
                bestD1 = d1
                bestD2 = d2
            }
        }

        val coEqualAncestors = commonAncestorIds
            .filter { id ->
                val d1 = ancestorsA[id]!!.first
                val d2 = ancestorsB[id]!!.first
                (d1 + d2) == minTotalDistance && d1 == bestD1 && d2 == bestD2
            }
            .mapNotNull { personMap[it] }
            .ifEmpty { listOfNotNull(personMap[nearestAncestorId]) }

        val commonAncestor = coEqualAncestors.firstOrNull() ?: personMap[nearestAncestorId] ?: return null
        val pathA = ancestorsA[commonAncestor.id]?.second ?: ancestorsA[nearestAncestorId]?.second ?: return null
        val pathB = ancestorsB[commonAncestor.id]?.second ?: ancestorsB[nearestAncestorId]?.second ?: return null
        val classification = classifier.classify(bestD1, bestD2, isLineal = false)

        return TraceResult(
            personA = personA,
            personB = personB,
            isRelated = true,
            relationshipType = classification.label,
            relationshipCategory = classification.category,
            degreeOfConsanguinity = classification.degree,
            commonAncestor = commonAncestor,
            pathFromA = pathA,
            pathFromB = pathB,
            explanation = "",
            distanceA = bestD1,
            distanceB = bestD2,
            commonAncestors = coEqualAncestors
        )
    }

    private fun buildCompleteBioChain(bioTrace: TraceResult): List<Person> {
        val upFromA = bioTrace.pathFromA
        val downToB = bioTrace.pathFromB.reversed().drop(1)
        return (upFromA + downToB).distinctBy { it.id }
    }

    private fun formatExtendedInLawTitle(
        bloodRelative: Person,
        marriedInPerson: Person,
        distRelative: Int,
        distSpouse: Int,
        baseBioType: String,
        aIsBloodRelative: Boolean
    ): String {
        val relMale = bloodRelative.gender.equals("Male", ignoreCase = true)
        val relFemale = bloodRelative.gender.equals("Female", ignoreCase = true)
        val marMale = marriedInPerson.gender.equals("Male", ignoreCase = true)
        val marFemale = marriedInPerson.gender.equals("Female", ignoreCase = true)

        // 1. Blood relative is Lineal Ancestor of Spouse (e.g. Grandparent-in-Law / Great-Grandparent-in-Law)
        if (distRelative == 0 && distSpouse >= 2) {
            val greats = if (distSpouse > 2) "Great-".repeat(distSpouse - 2) else ""
            val ancRole = when {
                relMale -> "${greats}Grandfather-in-Law"
                relFemale -> "${greats}Grandmother-in-Law"
                else -> "${greats}Grandparent-in-Law"
            }
            val descRole = when {
                marMale -> "${greats}Grandson-in-Law"
                marFemale -> "${greats}Granddaughter-in-Law"
                else -> "${greats}Grandchild-in-Law"
            }
            return if (aIsBloodRelative) "$ancRole / $descRole" else "$descRole / $ancRole"
        }

        // 2. Blood relative is Lineal Descendant of Spouse (e.g. Grandchild of Spouse -> Step-Grandparent / Step-Grandchild)
        if (distRelative >= 2 && distSpouse == 0) {
            val greats = if (distRelative > 2) "Great-".repeat(distRelative - 2) else ""
            val descRole = when {
                relMale -> "Step-${greats}Grandson"
                relFemale -> "Step-${greats}Granddaughter"
                else -> "Step-${greats}Grandchild"
            }
            val ancRole = when {
                marMale -> "Step-${greats}Grandfather"
                marFemale -> "Step-${greats}Grandmother"
                else -> "Step-${greats}Grandparent"
            }
            return if (aIsBloodRelative) "$descRole / $ancRole" else "$ancRole / $descRole"
        }

        // 3. Blood relative is Uncle/Aunt of Spouse (distRelative == 1 && distSpouse == 2)
        if (distRelative == 1 && distSpouse == 2) {
            val elderRole = when {
                relMale -> "Uncle-in-Law"
                relFemale -> "Aunt-in-Law"
                else -> "Uncle/Aunt-in-Law"
            }
            val youngerRole = when {
                marMale -> "Nephew-in-Law"
                marFemale -> "Niece-in-Law"
                else -> "Nibling-in-Law"
            }
            return if (aIsBloodRelative) "$elderRole / $youngerRole" else "$youngerRole / $elderRole"
        }

        // 4. Blood relative is Niece/Nephew of Spouse (distRelative == 2 && distSpouse == 1)
        if (distRelative == 2 && distSpouse == 1) {
            val youngerRole = when {
                relMale -> "Nephew-in-Law"
                relFemale -> "Niece-in-Law"
                else -> "Nibling-in-Law"
            }
            val elderRole = when {
                marMale -> "Uncle-in-Law"
                marFemale -> "Aunt-in-Law"
                else -> "Uncle/Aunt-in-Law"
            }
            return if (aIsBloodRelative) "$youngerRole / $elderRole" else "$elderRole / $youngerRole"
        }

        // 5. Great-Uncle/Aunt of Spouse (distRelative == 1 && distSpouse == 3, or 3 and 1)
        if (distRelative == 1 && distSpouse == 3) {
            val elderRole = when {
                relMale -> "Great-Uncle-in-Law"
                relFemale -> "Great-Aunt-in-Law"
                else -> "Great-Uncle/Aunt-in-Law"
            }
            val youngerRole = when {
                marMale -> "Grandnephew-in-Law"
                marFemale -> "Grandniece-in-Law"
                else -> "Grandnibling-in-Law"
            }
            return if (aIsBloodRelative) "$elderRole / $youngerRole" else "$youngerRole / $elderRole"
        }
        if (distRelative == 3 && distSpouse == 1) {
            val youngerRole = when {
                relMale -> "Grandnephew-in-Law"
                relFemale -> "Grandniece-in-Law"
                else -> "Grandnibling-in-Law"
            }
            val elderRole = when {
                marMale -> "Great-Uncle-in-Law"
                marFemale -> "Great-Aunt-in-Law"
                else -> "Great-Uncle/Aunt-in-Law"
            }
            return if (aIsBloodRelative) "$youngerRole / $elderRole" else "$elderRole / $youngerRole"
        }

        // 6. Cousins of Spouse (First Cousins-in-Law, Second Cousins-in-Law, etc.)
        if (baseBioType.contains("Cousins", ignoreCase = true)) {
            return if (baseBioType.endsWith("Cousins", ignoreCase = true)) {
                "$baseBioType-in-Law"
            } else {
                baseBioType.replace("Cousins", "Cousins-in-Law")
            }
        }

        return "$baseBioType (In-Law)"
    }

    private fun describeBioRoleToSpouse(
        bloodRelative: Person,
        connectingSpouse: Person,
        distRelative: Int,
        distSpouse: Int,
        baseBioType: String
    ): String {
        val relName = "${bloodRelative.firstName} ${bloodRelative.lastName}".trim()
        val spouseName = "${connectingSpouse.firstName} ${connectingSpouse.lastName}".trim()
        val relMale = bloodRelative.gender.equals("Male", ignoreCase = true)
        val relFemale = bloodRelative.gender.equals("Female", ignoreCase = true)

        return when {
            distRelative == 0 && distSpouse == 2 -> {
                val role = if (relMale) "biological grandfather" else if (relFemale) "biological grandmother" else "biological grandparent"
                "$relName is the $role of $spouseName"
            }
            distRelative == 0 && distSpouse >= 3 -> {
                val greats = "great-".repeat(distSpouse - 2)
                val role = if (relMale) "biological ${greats}grandfather" else if (relFemale) "biological ${greats}grandmother" else "biological ${greats}grandparent"
                "$relName is the $role of $spouseName"
            }
            distRelative == 2 && distSpouse == 0 -> {
                val role = if (relMale) "biological grandson" else if (relFemale) "biological granddaughter" else "biological grandchild"
                "$relName is the $role of $spouseName"
            }
            distRelative >= 3 && distSpouse == 0 -> {
                val greats = "great-".repeat(distRelative - 2)
                val role = if (relMale) "biological ${greats}grandson" else if (relFemale) "biological ${greats}granddaughter" else "biological ${greats}grandchild"
                "$relName is the $role of $spouseName"
            }
            distRelative == 1 && distSpouse == 2 -> {
                val role = if (relMale) "biological uncle" else if (relFemale) "biological aunt" else "biological uncle/aunt"
                "$relName is the $role of $spouseName"
            }
            distRelative == 2 && distSpouse == 2 -> {
                "$relName is the biological first cousin of $spouseName"
            }
            else -> {
                "$relName and $spouseName are biological ${baseBioType.lowercase()}"
            }
        }
    }

    private fun decorateLegalDescriptionWithStatusNote(
        personA: Person,
        personB: Person,
        baseDescription: String,
        personMap: Map<String, Person>
    ): String {
        val statusNotes = mutableListOf<String>()
        for (p in listOf(personA, personB)) {
            val fullName = "${p.firstName} ${p.lastName}".trim()
            if (!p.isLiving) {
                val dYr = p.deathDate.take(4).trim()
                statusNotes.add(if (dYr.isNotEmpty()) "$fullName is Deceased (d. $dYr)" else "$fullName is Deceased")
            } else if (!p.spouseId.isNullOrBlank()) {
                val spouse = personMap[p.spouseId]
                if (spouse != null && spouse.id != personA.id && spouse.id != personB.id) {
                    val spouseName = "${spouse.firstName} ${spouse.lastName}".trim()
                    val rec = p.marriageRecordFor(spouse.id) ?: spouse.marriageRecordFor(p.id)
                    val recStatus = rec?.status?.trim()?.lowercase().orEmpty()
                    val mStatus = p.maritalStatus.trim().lowercase()
                    val note = when {
                        recStatus == "annulled" || mStatus == "annulled" ->
                            "$fullName has an annulled prior marriage record with $spouseName"
                        recStatus == "divorced" || mStatus == "divorced" ->
                            "$fullName has a dissolved prior marriage record with $spouseName"
                        !spouse.isLiving || recStatus == "widowed" || mStatus == "widowed" ->
                            "$fullName is widowed (late spouse: $spouseName)"
                        mStatus == "separated" ->
                            "$fullName is legally separated from $spouseName (existing marriage remains legally active under Art. 63(1))"
                        else -> "$fullName is currently married to $spouseName"
                    }
                    statusNotes.add(note)
                }
            }
        }
        return if (statusNotes.isEmpty()) {
            baseDescription
        } else {
            "$baseDescription (Vital & Marital Status Note: This evaluates kinship degree only — ${statusNotes.joinToString("; ")}.)"
        }
    }
}