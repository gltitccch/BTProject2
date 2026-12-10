package com.example.btproject2.engine

import com.example.btproject2.models.Person

class RelationshipExplainer {

    fun explain(
        personA: Person,
        personB: Person,
        label: String,
        commonAncestor: Person?,
        distanceA: Int,
        distanceB: Int,
        commonAncestors: List<Person> = listOfNotNull(commonAncestor),
        hasConfirmedDifferentOtherParents: Boolean = false
    ): String {
        val nameA = "${personA.firstName} ${personA.lastName}".trim()
        val nameB = "${personB.firstName} ${personB.lastName}".trim()
        val effectiveAncestors = if (commonAncestors.isNotEmpty()) commonAncestors else listOfNotNull(commonAncestor)
        val isDualAncestors = effectiveAncestors.size >= 2
        val ancestorName = when {
            effectiveAncestors.size >= 2 -> effectiveAncestors.joinToString(" & ") { "${it.firstName} ${it.lastName}".trim() }
            effectiveAncestors.size == 1 -> "${effectiveAncestors[0].firstName} ${effectiveAncestors[0].lastName}".trim()
            else -> "a shared ancestor"
        }

        return when (label) {
            "Parent / Child" -> {
                val (parent, child) = if (distanceA == 0) personA to personB else personB to personA
                val pName = "${parent.firstName} ${parent.lastName}".trim()
                val cName = "${child.firstName} ${child.lastName}".trim()
                val pRole = if (parent.gender.equals("Male", ignoreCase = true)) "father" else if (parent.gender.equals("Female", ignoreCase = true)) "mother" else "parent"
                val cRole = if (child.gender.equals("Male", ignoreCase = true)) "son" else if (child.gender.equals("Female", ignoreCase = true)) "daughter" else "child"
                "$nameA and $nameB are in a direct parent-child relationship (1st Civil Degree, Lineal): $pName is the $pRole and $cName is the $cRole."
            }

            "Grandparent / Grandchild" -> {
                val (gp, gc) = if (distanceA == 0) personA to personB else personB to personA
                val gpName = "${gp.firstName} ${gp.lastName}".trim()
                val gcName = "${gc.firstName} ${gc.lastName}".trim()
                val gpRole = if (gp.gender.equals("Male", ignoreCase = true)) "grandfather" else if (gp.gender.equals("Female", ignoreCase = true)) "grandmother" else "grandparent"
                val gcRole = if (gc.gender.equals("Male", ignoreCase = true)) "grandson" else if (gc.gender.equals("Female", ignoreCase = true)) "granddaughter" else "grandchild"
                "$nameA and $nameB are grandparent and grandchild, separated by two generational steps in a direct bloodline (2nd Civil Degree, Lineal): $gpName is the $gpRole and $gcName is the $gcRole."
            }

            "Great-Grandparent / Great-Grandchild" ->
                "$nameA and $nameB are great-grandparent and great-grandchild, separated by three generations in a direct bloodline (3rd Civil Degree, Lineal)."

            "Great-Great-Grandparent / Great-Great-Grandchild" ->
                "$nameA and $nameB are great-great-grandparent and great-great-grandchild (4th Civil Degree, Lineal)."

            "Siblings" ->
                if (isDualAncestors) {
                    "$nameA and $nameB are full siblings because they share both biological parents ($ancestorName), separated by 2 civil degrees."
                } else {
                    "$nameA and $nameB are half-siblings because they share biological parent $ancestorName, separated by 2 civil degrees."
                }

            "Three-Quarter Siblings" ->
                "$nameA and $nameB are three-quarter siblings: they share one biological parent ($ancestorName) AND their unshared biological parents are siblings, combining sibling and first-cousin bloodlines (2nd Civil Degree)."

            "Uncle/Aunt and Niece/Nephew" -> {
                val aIsElderGen = distanceA < distanceB
                val elderGen = if (aIsElderGen) personA else personB
                val youngerGen = if (aIsElderGen) personB else personA
                val elderName = "${elderGen.firstName} ${elderGen.lastName}".trim()
                val youngerName = "${youngerGen.firstName} ${youngerGen.lastName}".trim()
                val elderRole = if (elderGen.gender.equals("Male", ignoreCase = true)) "uncle" else if (elderGen.gender.equals("Female", ignoreCase = true)) "aunt" else "uncle/aunt"
                val youngerRole = if (youngerGen.gender.equals("Male", ignoreCase = true)) "nephew" else if (youngerGen.gender.equals("Female", ignoreCase = true)) "niece" else "niece/nephew"

                val baseText = if (isDualAncestors) {
                    "$nameA and $nameB are full uncle/aunt and niece/nephew (3rd Civil Degree): $elderName is the full $elderRole and $youngerName is the $youngerRole through common ancestors $ancestorName."
                } else {
                    "$nameA and $nameB are uncle/aunt and niece/nephew (3rd Civil Degree): $elderName is the $elderRole and $youngerName is the $youngerRole through common ancestor $ancestorName."
                }

                val elderBirthYr = FamilyLinkValidator.extractYear(elderGen.birthDate)
                val youngerBirthYr = FamilyLinkValidator.extractYear(youngerGen.birthDate)
                val ageNote = if (elderBirthYr != null && youngerBirthYr != null && elderBirthYr > youngerBirthYr) {
                    val diff = elderBirthYr - youngerBirthYr
                    " Generational vs. Age Note: Although $youngerName (born $youngerBirthYr) is $diff year(s) older than $elderName (born $elderBirthYr), $elderName is 1 generation closer to $ancestorName (a child of $ancestorName), whereas $youngerName is a grandchild of $ancestorName (2 steps down). In genealogy, generational steps from the shared ancestor — not chronological age — determine the $elderRole and $youngerRole titles."
                } else {
                    ""
                }
                baseText + ageNote
            }

            "First Cousins" ->
                when {
                    isDualAncestors -> "$nameA and $nameB are full first cousins (4th Civil Degree, Collateral). They share both common grandparents ($ancestorName), with each being 2 generational steps away."
                    hasConfirmedDifferentOtherParents -> "$nameA and $nameB are half-first cousins (4th Civil Degree, Collateral). They share common grandparent $ancestorName, with each being 2 generational steps away."
                    else -> "$nameA and $nameB are first cousins (4th Civil Degree, Collateral) through common grandparent $ancestorName (2nd grandparent unrecorded yet)."
                }

            "Double First Cousins" ->
                "$nameA and $nameB are double first cousins (4th Civil Degree, Collateral). Both of their paternal and maternal parent lines are full siblings, meaning they share grandparents on both sides of the family ($ancestorName), with each being 2 generational steps away."

            "Half-Double First Cousins" ->
                "$nameA and $nameB are half-double first cousins (4th Civil Degree, Collateral). They are first cousins through both sides of their family ($ancestorName), where at least one pair of connecting parents are half-siblings rather than full siblings (2 generational steps each)."

            "Great-Uncle/Aunt and Grandniece/Grandnephew" -> {
                val aIsElderGen = distanceA < distanceB
                val elderGen = if (aIsElderGen) personA else personB
                val youngerGen = if (aIsElderGen) personB else personA
                val elderName = "${elderGen.firstName} ${elderGen.lastName}".trim()
                val youngerName = "${youngerGen.firstName} ${youngerGen.lastName}".trim()
                val elderRole = if (elderGen.gender.equals("Male", ignoreCase = true)) "great-uncle" else if (elderGen.gender.equals("Female", ignoreCase = true)) "great-aunt" else "great-uncle/aunt"
                val youngerRole = if (youngerGen.gender.equals("Male", ignoreCase = true)) "grandnephew" else if (youngerGen.gender.equals("Female", ignoreCase = true)) "grandniece" else "grandniece/nephew"
                "$nameA and $nameB are great-uncle/aunt and grandniece/nephew (4th Civil Degree, Collateral): $elderName is the $elderRole and $youngerName is the $youngerRole through common ancestor(s) $ancestorName."
            }

            "First Cousin Once Removed" ->
                "$nameA and $nameB are first cousins once removed (5th Civil Degree). They share common ancestor(s) $ancestorName at different generational levels ($distanceA and $distanceB steps)."

            "Great-Great-Uncle/Aunt and Great-Grandniece/Nephew" ->
                "$nameA and $nameB are great-great-uncle/aunt and great-grandniece/nephew (5th Civil Degree) through common ancestor(s) $ancestorName."

            "Second Cousins" ->
                if (isDualAncestors) {
                    "$nameA and $nameB are full second cousins (6th Civil Degree, Collateral). They both descend from great-grandparents $ancestorName (3 generational steps each)."
                } else {
                    "$nameA and $nameB are second cousins (6th Civil Degree, Collateral). They both descend from great-grandparent $ancestorName (3 generational steps each)."
                }

            "First Cousin Twice Removed" ->
                "$nameA and $nameB are first cousins twice removed (6th Civil Degree) through common ancestor(s) $ancestorName."

            "Second Cousin Once Removed" ->
                "$nameA and $nameB are second cousins once removed (7th Civil Degree) through common ancestor(s) $ancestorName."

            "Third Cousins" ->
                "$nameA and $nameB are third cousins (8th Civil Degree, Collateral). They descend from great-great-grandparent(s) $ancestorName (4 generational steps each)."

            else ->
                "$nameA and $nameB are blood relatives through their shared ancestor(s) $ancestorName. " +
                        "$nameA is $distanceA generation(s) away and $nameB is $distanceB generation(s) away (${distanceA + distanceB}th Civil Degree)."
        }
    }

    /**
     * Plain-English, gender-accurate step item used by the Generation Explorer Story Sheet
     * and Official Relationship Report.
     */
    data class NaturalChainStep(
        val person: Person,
        val roleDescription: String,
        val badgeText: String,
        val isPeakAncestor: Boolean = false
    )

    /**
     * Authoritative plain-English summary built from a real [com.example.btproject2.models.TraceResult].
     * Avoids raw slashes ("uncle/aunt") and robotic wording ("step(s)") while staying 100% true to
     * Philippine Civil Code Articles 963-966 and Family Code Articles 37-38.
     */
    data class NaturalRelationshipSummary(
        val shortRoleOfTarget: String,
        val roleGroup: String,
        val twoWayRole: String,
        val plainStory: String,
        val percentageLabel: String,
        val degreeLabel: String,
        val routesLabel: String,
        val isMarriageProhibited: Boolean,
        val lawTitle: String,
        val lawDescription: String,
        val lawReference: String,
        val steps: List<NaturalChainStep>
    )

    companion object {

        fun formatOrdinal(n: Int): String {
            if (n <= 0) return "${n}th"
            val mod100 = n % 100
            val suffix = when {
                mod100 in 11..13 -> "th"
                n % 10 == 1 -> "st"
                n % 10 == 2 -> "nd"
                n % 10 == 3 -> "rd"
                else -> "th"
            }
            return "$n$suffix"
        }

        fun formatBloodPercentage(pct: Double): String {
            if (pct <= 0.0001) return "0%"
            val roundedWhole = kotlin.math.round(pct)
            if (kotlin.math.abs(pct - roundedWhole) < 0.001) return "${roundedWhole.toInt()}%"
            return if (pct >= 10.0) {
                String.format(java.util.Locale.US, "%.1f", pct).trimEnd('0').trimEnd('.') + "%"
            } else {
                String.format(java.util.Locale.US, "%.3f", pct).trimEnd('0').trimEnd('.') + "%"
            }
        }

        private fun displayName(p: Person): String =
            listOf(p.firstName.trim(), p.lastName.trim(), p.suffix.trim())
                .filter { it.isNotEmpty() }
                .joinToString(" ")
                .ifEmpty { "Member" }

        private fun firstNameOrFallback(p: Person): String =
            p.firstName.trim().ifEmpty { p.lastName.trim().ifEmpty { "Member" } }

        private fun isMale(p: Person): Boolean = p.gender.equals("Male", ignoreCase = true)
        private fun isFemale(p: Person): Boolean = p.gender.equals("Female", ignoreCase = true)

        private fun linealElderRole(p: Person, steps: Int): String = when (steps) {
            1 -> when { isMale(p) -> "Father"; isFemale(p) -> "Mother"; else -> "Parent" }
            2 -> when { isMale(p) -> "Grandfather"; isFemale(p) -> "Grandmother"; else -> "Grandparent" }
            3 -> when { isMale(p) -> "Great-Grandfather"; isFemale(p) -> "Great-Grandmother"; else -> "Great-Grandparent" }
            4 -> when { isMale(p) -> "2x Great-Grandfather"; isFemale(p) -> "2x Great-Grandmother"; else -> "2x Great-Grandparent" }
            else -> "${steps - 2}x Great-Grandparent"
        }

        private fun linealYoungerRole(p: Person, steps: Int): String = when (steps) {
            1 -> when { isMale(p) -> "Son"; isFemale(p) -> "Daughter"; else -> "Child" }
            2 -> when { isMale(p) -> "Grandson"; isFemale(p) -> "Granddaughter"; else -> "Grandchild" }
            3 -> when { isMale(p) -> "Great-Grandson"; isFemale(p) -> "Great-Granddaughter"; else -> "Great-Grandchild" }
            4 -> when { isMale(p) -> "2x Great-Grandson"; isFemale(p) -> "2x Great-Granddaughter"; else -> "2x Great-Grandchild" }
            else -> "${steps - 2}x Great-Grandchild"
        }

        private fun collateralAvuncularRole(p: Person, greats: Int): String = when (greats) {
            0 -> when { isMale(p) -> "Uncle"; isFemale(p) -> "Aunt"; else -> "Aunt or Uncle" }
            1 -> when { isMale(p) -> "Great-Uncle"; isFemale(p) -> "Great-Aunt"; else -> "Great-Aunt or Great-Uncle" }
            2 -> when { isMale(p) -> "2x Great-Uncle"; isFemale(p) -> "2x Great-Aunt"; else -> "2x Great-Aunt or Uncle" }
            else -> "${greats}x Great-Aunt or Uncle"
        }

        private fun collateralNiblingRole(p: Person, greats: Int): String = when (greats) {
            0 -> when { isMale(p) -> "Nephew"; isFemale(p) -> "Niece"; else -> "Niece or Nephew" }
            1 -> when { isMale(p) -> "Grandnephew"; isFemale(p) -> "Grandniece"; else -> "Grandniece or Grandnephew" }
            2 -> when { isMale(p) -> "Great-Grandnephew"; isFemale(p) -> "Great-Grandniece"; else -> "Great-Grandniece or Nephew" }
            else -> "${greats}x Grandniece or Nephew"
        }

        private fun removedWords(removed: Int): String = when (removed) {
            1 -> "Once Removed"
            2 -> "Twice Removed"
            3 -> "Three Times Removed"
            else -> "$removed Times Removed"
        }

        private fun cousinOrdinalWord(n: Int): String = when (n) {
            1 -> "First"
            2 -> "Second"
            3 -> "Third"
            4 -> "Fourth"
            else -> formatOrdinal(n)
        }

        /**
         * Builds a natural, defense-ready plain-English summary from any [com.example.btproject2.models.TraceResult].
         * `result.personA` is the starting member ("Anchor"), and `result.personB` is the target member.
         */
        fun buildNaturalSummary(
            result: com.example.btproject2.models.TraceResult,
            genByPersonId: Map<String, Int> = emptyMap()
        ): NaturalRelationshipSummary {
            val a = result.personA
            val b = result.personB
            val aFirst = firstNameOrFallback(a)
            val bFirst = firstNameOrFallback(b)
            val aFull = displayName(a)
            val bFull = displayName(b)
            val pctStr = formatBloodPercentage(result.sharedBloodPercentage)

            // Non-biological cases (Spouse, In-Law, Adoptive, Unrelated)
            if (!result.isBiologicalBloodRelated) {
                val isSpouse = result.relationshipType.contains("Spouse", ignoreCase = true) ||
                    result.relationshipCategory.contains("Spousal", ignoreCase = true)
                val shortRel = when {
                    isSpouse -> "Spouse"
                    result.relationshipType.isNotBlank() -> result.relationshipType
                    else -> "Not Blood Related"
                }
                val twoWay = if (isSpouse) {
                    "$aFirst and $bFirst are Married Spouses (0% biological blood)"
                } else {
                    "$aFirst and $bFirst — $shortRel"
                }
                val steps = listOf(
                    NaturalChainStep(a, "Starting Relative", "Start"),
                    NaturalChainStep(b, if (isSpouse) "Married Spouse (♥)" else shortRel, "0%")
                )
                return NaturalRelationshipSummary(
                    shortRoleOfTarget = shortRel,
                    roleGroup = if (isSpouse) "Spouse" else "Non-Blood",
                    twoWayRole = twoWay,
                    plainStory = result.explanation.ifBlank {
                        "$aFull and $bFull are not connected by shared biological ancestors."
                    },
                    percentageLabel = "0%",
                    degreeLabel = if (isSpouse) "Marriage" else "0% Blood",
                    routesLabel = if (isSpouse) "Marriage Link" else "No Blood Link",
                    isMarriageProhibited = result.isMarriageProhibited,
                    lawTitle = result.legalStatus.ifBlank { if (isSpouse) "Legal Marriage (Affinity)" else "No Blood Impediment" },
                    lawDescription = result.legalDescription.ifBlank { "No biological blood consanguinity between $aFirst and $bFirst." },
                    lawReference = result.legalArticle.takeIf { it.isNotBlank() && it != "N/A" } ?: "Family Code of the Philippines",
                    steps = steps
                )
            }

            val dA = result.distanceA
            val dB = result.distanceB
            val degree = if (result.degreeOfConsanguinity > 0) result.degreeOfConsanguinity else (dA + dB)
            val degStr = "${formatOrdinal(degree)} Degree"
            val isDirect = (dA == 0 || dB == 0)
            val lcas = if (result.commonAncestors.isNotEmpty()) result.commonAncestors else listOfNotNull(result.commonAncestor)
            val lcaNames = when {
                lcas.size >= 2 -> lcas.joinToString(" & ") { firstNameOrFallback(it) }
                lcas.size == 1 -> firstNameOrFallback(lcas[0])
                else -> "shared ancestors"
            }

            // Gender-accurate roles from Anchor (A) and Target (B) perspectives
            val roleA: String
            val roleB: String
            val shortRel: String
            val roleGroup: String
            val symmetricPlural: String?

            when {
                dA == 0 && dB > 0 -> {
                    roleA = linealElderRole(a, dB)
                    roleB = linealYoungerRole(b, dB)
                    shortRel = roleB
                    roleGroup = when (dB) {
                        1 -> "Children"
                        2 -> "Grandchildren"
                        3 -> "Great-Grandchildren"
                        else -> "${formatOrdinal(dB + 1)}-Gen Descendants"
                    }
                    symmetricPlural = null
                }
                dB == 0 && dA > 0 -> {
                    roleA = linealYoungerRole(a, dA)
                    roleB = linealElderRole(b, dA)
                    shortRel = roleB
                    roleGroup = when (dA) {
                        1 -> "Parents"
                        2 -> "Grandparents"
                        3 -> "Great-Grandparents"
                        else -> "${formatOrdinal(dA + 1)}-Gen Ancestors"
                    }
                    symmetricPlural = null
                }
                dA == 1 && dB == 1 -> {
                    roleA = when { isMale(a) -> "Brother"; isFemale(a) -> "Sister"; else -> "Sibling" }
                    roleB = when { isMale(b) -> "Brother"; isFemale(b) -> "Sister"; else -> "Sibling" }
                    val isThreeQuarter = result.relationshipType.contains("Three-Quarter", ignoreCase = true)
                    val prefix = when {
                        isThreeQuarter -> "3/4 "
                        lcas.size >= 2 -> "Full "
                        else -> "Half "
                    }
                    shortRel = "$prefix$roleB"
                    roleGroup = "Siblings"
                    symmetricPlural = null
                }
                dA == 1 && dB >= 2 -> {
                    val greats = dB - 2
                    roleA = collateralAvuncularRole(a, greats)
                    roleB = collateralNiblingRole(b, greats)
                    shortRel = roleB
                    roleGroup = when (greats) {
                        0 -> "Nieces & Nephews"
                        1 -> "Grandnieces & Nephews"
                        else -> "Extended Descendants"
                    }
                    symmetricPlural = null
                }
                dB == 1 && dA >= 2 -> {
                    val greats = dA - 2
                    roleA = collateralNiblingRole(a, greats)
                    roleB = collateralAvuncularRole(b, greats)
                    shortRel = roleB
                    roleGroup = when (greats) {
                        0 -> "Aunts & Uncles"
                        1 -> "Great-Aunts & Uncles"
                        else -> "Extended Ancestors"
                    }
                    symmetricPlural = null
                }
                else -> {
                    val minD = minOf(dA, dB)
                    val removed = kotlin.math.abs(dA - dB)
                    val cousinRank = maxOf(1, minD - 1)
                    val rankWord = cousinOrdinalWord(cousinRank)
                    val isDouble = result.relationshipType.contains("Double First", ignoreCase = true)
                    if (removed == 0) {
                        val singleLbl = if (isDouble) "Double First Cousin" else "$rankWord Cousin"
                        roleA = singleLbl
                        roleB = singleLbl
                        shortRel = singleLbl
                        roleGroup = if (isDouble) "Double 1st Cousins" else "${formatOrdinal(cousinRank)} Cousins"
                        symmetricPlural = if (isDouble) "Double First Cousins" else "$rankWord Cousins"
                    } else {
                        val shortRank = "${formatOrdinal(cousinRank)} Cousin"
                        roleA = "$rankWord Cousin ${removedWords(removed)}"
                        roleB = roleA
                        shortRel = "$shortRank ${removed}x Rem."
                        roleGroup = "${formatOrdinal(cousinRank)} Cousins ${removed}x Removed"
                        symmetricPlural = "$rankWord Cousins ${removedWords(removed)}"
                    }
                }
            }

            // Detect overlapping Pedigree Collapse blood roles across ALL biological routes (e.g. Grandfather · Half-Brother,
            // Daughter · Great-Granddaughter, Uncle · Nephew, 1st Cousin · Grandnephew) while keeping normal Full Siblings
            // and normal Full/Double Cousins clean!
            data class RouteRoleEntry(
                val roleA: String,
                val roleB: String,
                val shortB: String,
                val degree: Int,
                val isLineal: Boolean,
                val pct: Double
            )
            fun routeToRoleEntry(d1: Int, d2: Int, lineal: Boolean, peakCount: Int, pct: Double): RouteRoleEntry {
                val deg = if (lineal) maxOf(d1, d2) else (d1 + d2)
                return when {
                    d1 == 0 && d2 > 0 -> {
                        val rA = linealElderRole(a, d2)
                        val rB = linealYoungerRole(b, d2)
                        RouteRoleEntry(rA, rB, rB, deg, true, pct)
                    }
                    d2 == 0 && d1 > 0 -> {
                        val rA = linealYoungerRole(a, d1)
                        val rB = linealElderRole(b, d1)
                        RouteRoleEntry(rA, rB, rB, deg, true, pct)
                    }
                    d1 == 1 && d2 == 1 -> {
                        val baseA = when { isMale(a) -> "Brother"; isFemale(a) -> "Sister"; else -> "Sibling" }
                        val baseB = when { isMale(b) -> "Brother"; isFemale(b) -> "Sister"; else -> "Sibling" }
                        val pref = if (peakCount >= 2) "Full " else "Half-"
                        RouteRoleEntry("$pref$baseA", "$pref$baseB", "$pref$baseB", 2, false, pct)
                    }
                    d1 == 1 && d2 >= 2 -> {
                        val g = d2 - 2
                        val rA = collateralAvuncularRole(a, g)
                        val rB = collateralNiblingRole(b, g)
                        RouteRoleEntry(rA, rB, rB, deg, false, pct)
                    }
                    d2 == 1 && d1 >= 2 -> {
                        val g = d1 - 2
                        val rA = collateralNiblingRole(a, g)
                        val rB = collateralAvuncularRole(b, g)
                        RouteRoleEntry(rA, rB, rB, deg, false, pct)
                    }
                    else -> {
                        val minD = minOf(d1, d2)
                        val rem = kotlin.math.abs(d1 - d2)
                        val cRank = maxOf(1, minD - 1)
                        val rWord = cousinOrdinalWord(cRank)
                        if (rem == 0) {
                            val lbl = "$rWord Cousin"
                            val shortLbl = "${formatOrdinal(cRank)} Cousin"
                            RouteRoleEntry(lbl, lbl, shortLbl, deg, false, pct)
                        } else {
                            val lbl = "$rWord Cousin ${removedWords(rem)}"
                            val shortLbl = "${formatOrdinal(cRank)} Cousin ${rem}x Rem."
                            RouteRoleEntry(lbl, lbl, shortLbl, deg, false, pct)
                        }
                    }
                }
            }

            val primaryPatternKey = "$isDirect:$dA:$dB"
            val groupedRoutes = result.allBloodlineRoutes.groupBy { "${it.isLineal}:${it.distanceA}:${it.distanceB}" }
            val isFullSiblingsPrimary = !isDirect && dA == 1 && dB == 1 && lcas.size >= 2
            val isThreeQuarterPrimary = result.relationshipType.contains("Three-Quarter", ignoreCase = true)

            val secondaryRouteEntries: List<RouteRoleEntry> = if (groupedRoutes.size >= 2) {
                groupedRoutes.entries
                    .filter { it.key != primaryPatternKey }
                    .map { (_, routes) ->
                        val rep = routes.first()
                        val distinctPeaks = routes.map { it.peakAncestor.id }.distinct().size
                        val sumPct = routes.sumOf { it.bloodContributionPercentage }
                        routeToRoleEntry(rep.distanceA, rep.distanceB, rep.isLineal, distinctPeaks, sumPct)
                    }
                    .sortedWith(compareBy<RouteRoleEntry>({ it.degree }, { !it.isLineal }, { -it.pct }))
                    .distinctBy { it.shortB.lowercase(java.util.Locale.ROOT) }
                    .filter { !it.shortB.equals(shortRel, ignoreCase = true) }
            } else {
                emptyList()
            }

            val topSecondary = if (!isFullSiblingsPrimary && !isThreeQuarterPrimary) {
                secondaryRouteEntries.firstOrNull()
            } else {
                null
            }

            val finalShortRel = if (topSecondary != null) {
                val primaryCompact = if (shortRel.equals("First Cousin", ignoreCase = true)) "1st Cousin" else shortRel
                val secCompact = if (topSecondary.shortB.equals("First Cousin", ignoreCase = true)) "1st Cousin" else topSecondary.shortB
                "$primaryCompact · $secCompact"
            } else {
                shortRel
            }

            val twoWay = if (topSecondary != null) {
                val aRoles = listOf(roleA, topSecondary.roleA).distinct().joinToString(" & ")
                val bRoles = listOf(roleB, topSecondary.roleB).distinct().joinToString(" & ")
                "$aFirst is $bFirst's $aRoles · $bFirst is $aFirst's $bRoles"
            } else if (symmetricPlural != null) {
                "$aFirst and $bFirst are $symmetricPlural"
            } else {
                "$aFirst is $bFirst's $roleA · $bFirst is $aFirst's $roleB"
            }

            // Build ordered chain A -> ... -> B for step list & narrative
            val combinedPath = buildList {
                if (result.pathFromA.isNotEmpty()) {
                    addAll(result.pathFromA)
                } else {
                    add(a)
                }
                val tailFromB = result.pathFromB.reversed()
                for (p in tailFromB) {
                    if (none { it.id == p.id }) add(p)
                }
                if (none { it.id == b.id }) add(b)
            }

            val baseStory = when {
                dA == 0 -> {
                    val mids = combinedPath.drop(1).dropLast(1).map { firstNameOrFallback(it) }
                    val via = if (mids.isNotEmpty()) "directly through ${mids.joinToString(" and ")}" else "directly as parent and child"
                    val endDot = if (aFull.endsWith(".")) "" else "."
                    "$bFirst descends $via from $aFull$endDot Across $degree ${if (degree == 1) "generation" else "generations"} in a direct bloodline, they share $pctStr biological blood."
                }
                dB == 0 -> {
                    val mids = combinedPath.drop(1).dropLast(1).map { firstNameOrFallback(it) }
                    val via = if (mids.isNotEmpty()) "upward through ${mids.joinToString(" and ")}" else "directly as child and parent"
                    "Tracing from $aFull $via leads directly to $bFull ($roleB). Across $degree ${if (degree == 1) "generation" else "generations"}, they share $pctStr biological blood."
                }
                else -> {
                    val peakWord = if (dA == 1 && dB == 1) {
                        if (lcas.size >= 2) "parents" else "parent"
                    } else {
                        if (lcas.size >= 2) "ancestors" else "ancestor"
                    }
                    "Following Civil Code Art. 966, $aFirst and $bFirst trace $dA ${if (dA == 1) "generation" else "generations"} up to their shared $peakWord $lcaNames, then $dB ${if (dB == 1) "generation" else "generations"} down to $bFirst, sharing $pctStr biological blood ($degStr)."
                }
            }

            val overlapStoryNote = if (groupedRoutes.size >= 2) {
                val allEntries = buildList {
                    val primRoutes = groupedRoutes[primaryPatternKey].orEmpty()
                    val primPct = if (primRoutes.isNotEmpty()) primRoutes.sumOf { it.bloodContributionPercentage } else result.sharedBloodPercentage
                    add("$roleB (${formatBloodPercentage(primPct)})")
                    secondaryRouteEntries.forEach { sec ->
                        add("${sec.roleB} (${formatBloodPercentage(sec.pct)})")
                    }
                }
                " Because of pedigree collapse, $aFirst and $bFirst connect through ${result.allBloodlineRoutes.size} overlapping blood paths: ${allEntries.joinToString(" + ")}, totaling $pctStr shared biological blood."
            } else {
                ""
            }

            // Preserve Generational vs. Age Note if BloodlineTracer produced one!
            val ageNoteIdx = result.explanation.indexOf("Generational vs. Age Note:")
            val plainStory = if (ageNoteIdx >= 0) {
                "$baseStory$overlapStoryNote ${result.explanation.substring(ageNoteIdx).trim()}"
            } else {
                "$baseStory$overlapStoryNote"
            }

            val prohibited = result.isMarriageProhibited
            val lawTitle = when {
                isDirect -> "Direct Bloodline ($degStr — Marriage Not Allowed)"
                prohibited -> "Close Blood Relatives ($degStr — Marriage Not Allowed)"
                else -> "Extended Blood Relatives ($degStr — Beyond 4th-Degree Limit)"
            }
            val lawDesc = when {
                isDirect -> "$aFirst and $bFirst are directly connected along the same bloodline ($degree ${if (degree == 1) "generation" else "generations"} apart). Under Philippine law, direct ancestors and descendants can never marry."
                prohibited -> "$aFirst and $bFirst are ${degStr.lowercase(java.util.Locale.ROOT)} blood relatives ($dA up to $lcaNames, $dB down). Under Philippine law, blood relatives within the 4th civil degree cannot marry."
                else -> "$aFirst and $bFirst are ${degStr.lowercase(java.util.Locale.ROOT)} blood relatives ($dA up to $lcaNames, $dB down), which is beyond the 4th civil degree marriage prohibition."
            }
            val lawRef = if (isDirect) {
                "Reference: Family Code Art. 37(1) · Civil Code Arts. 963–966"
            } else {
                "Reference: Civil Code Arts. 963–966 · Family Code Art. 38"
            }

            val peakId = lcas.firstOrNull()?.id
            val steps = combinedPath.mapIndexed { idx, p ->
                val genTag = genByPersonId[p.id]?.let { "Gen $it" } ?: "Step ${idx + 1}"
                val isPeak = !isDirect && peakId != null && p.id == peakId
                val roleDesc = when {
                    idx == 0 -> "Starting Relative ($genTag)"
                    isPeak -> if (lcas.size >= 2) "Shared Ancestors ($lcaNames · $genTag)" else "Shared Ancestor ($genTag)"
                    idx == combinedPath.lastIndex -> "$aFirst's $finalShortRel ($genTag)"
                    idx < dA -> {
                        val childPrev = combinedPath[idx - 1]
                        val parentWord = when { isMale(p) -> "Father"; isFemale(p) -> "Mother"; else -> "Parent" }
                        "Going Up · Biological $parentWord of ${firstNameOrFallback(childPrev)}"
                    }
                    else -> {
                        val parentPrev = combinedPath[idx - 1]
                        "Going Down · Biological Child of ${firstNameOrFallback(parentPrev)}"
                    }
                }
                val badge = when {
                    idx == 0 -> "Start"
                    isPeak -> "Peak"
                    idx == combinedPath.lastIndex -> pctStr
                    else -> genTag
                }
                NaturalChainStep(p, roleDesc, badge, isPeakAncestor = isPeak)
            }

            val routeCount = maxOf(result.allBloodlineRoutes.size, lcas.size, 1)
            val routesLabel = when {
                groupedRoutes.size >= 2 -> "$routeCount Blood Paths (Overlap)"
                isDirect -> "Direct Line"
                routeCount == 1 -> "1 Blood Path"
                else -> "$routeCount Blood Paths"
            }

            return NaturalRelationshipSummary(
                shortRoleOfTarget = finalShortRel,
                roleGroup = roleGroup,
                twoWayRole = twoWay,
                plainStory = plainStory,
                percentageLabel = pctStr,
                degreeLabel = degStr,
                routesLabel = routesLabel,
                isMarriageProhibited = prohibited,
                lawTitle = lawTitle,
                lawDescription = lawDesc,
                lawReference = lawRef,
                steps = steps
            )
        }
    }
}
