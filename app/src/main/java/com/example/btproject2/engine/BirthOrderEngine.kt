package com.example.btproject2.engine

import com.example.btproject2.models.Person
import java.util.Calendar
import java.util.Locale

/**
 * Pure-Kotlin Birth Order & Multiple-Birth Engine grounded in:
 * - PSA Municipal Form No. 102 (Item 5a Type of Birth, Item 5b Multiple Birth Order, Item 5c Birth Order)
 * - McGoldrick & Gerson international genogram conventions (left = oldest, right = youngest; shared V-fork for twins)
 *
 * Contains zero Android View or Firestore dependencies so sibling ordering, twin grouping,
 * and chronological consistency checks are 100% deterministic and unit-testable.
 */
object BirthOrderEngine {

    val BIRTH_TYPES = listOf("Single", "Twin", "Triplet", "Multiple")

    data class MultipleBirthCluster(
        val clusterKey: String,
        val memberIds: List<String>, // Ordered left-to-right (Twin 1 -> Twin 2 -> ...)
        val birthType: String,       // "Twin", "Triplet", "Multiple"
        val isIdentical: Boolean
    )

    data class BirthOrderConflict(
        val parentLabel: String,
        val youngerMarkedEarlier: Person,
        val olderMarkedLater: Person,
        val message: String,
        val suggestedOrders: Map<String, Int>
    )

    data class TwinSuggestion(
        val siblingIds: List<String>,
        val siblingNames: List<String>,
        val sharedBirthDate: String,
        val message: String
    )

    /**
     * Converts a birth date string into a deterministic sortable integer key:
     * - Full date (`1991-01-12` / `Jan 12, 1991`) -> `19910112`
     * - Year-only (`1991`) -> `19919999` (places year-only entries after exact dates in the same year)
     * - Blank / unparseable -> `Int.MAX_VALUE`
     */
    fun fullDateSortKey(dateStr: String?): Int {
        if (dateStr.isNullOrBlank()) return Int.MAX_VALUE
        val trimmed = dateStr.trim()
        if (FamilyLinkValidator.isYearOnlyDate(trimmed)) {
            val yr = FamilyLinkValidator.extractYear(trimmed) ?: return Int.MAX_VALUE
            return yr * 10000 + 9999
        }
        val cal = FamilyLinkValidator.parseDateToCalendar(trimmed)
        if (cal != null) {
            val y = cal.get(Calendar.YEAR)
            val m = cal.get(Calendar.MONTH) + 1 // 1..12
            val d = cal.get(Calendar.DAY_OF_MONTH)
            return y * 10000 + m * 100 + d
        }
        val yr = FamilyLinkValidator.extractYear(trimmed) ?: return Int.MAX_VALUE
        return yr * 10000 + 9999
    }

    /**
     * Normalizes a full birth date into `yyyy-MM-dd` (or `yyyy` for year-only) for twin/same-day matching.
     */
    fun normalizedBirthDateKey(dateStr: String?): String {
        if (dateStr.isNullOrBlank()) return ""
        val trimmed = dateStr.trim()
        if (FamilyLinkValidator.isYearOnlyDate(trimmed)) {
            return FamilyLinkValidator.extractYear(trimmed)?.toString().orEmpty()
        }
        val cal = FamilyLinkValidator.parseDateToCalendar(trimmed)
        if (cal != null) {
            return String.format(
                Locale.US,
                "%04d-%02d-%02d",
                cal.get(Calendar.YEAR),
                cal.get(Calendar.MONTH) + 1,
                cal.get(Calendar.DAY_OF_MONTH)
            )
        }
        return trimmed.lowercase(Locale.US)
    }

    /**
     * Deterministic left-to-right comparator for siblings in the same parent union:
     * 1. When BOTH have an explicit [Person.birthOrder], respects explicit birth order first (handles ancestors
     *    without birth dates AND manual overrides).
     * 2. When BOTH have parseable [Person.birthDate]s (and do not both specify explicit birthOrder), sorts by
     *    full chronological date (`Year -> Month -> Day`, fixing same-year alphabetical bugs).
     * 3. When dates are missing on one or both, honors any explicit [Person.birthOrder] before falling back.
     * 4. For ties (such as Twins/Triplets sharing a birthday or birthOrder), sorts by [Person.multipleBirthOrder]
     *    (`Twin 1` on the left, `Twin 2` on the right).
     * 5. Final tie-breaker: [Person.firstName] (case-insensitive), then [Person.id].
     */
    fun compareSiblings(a: Person, b: Person): Int {
        val ordA = a.birthOrder?.takeIf { it > 0 }
        val ordB = b.birthOrder?.takeIf { it > 0 }
        val dateA = fullDateSortKey(a.birthDate)
        val dateB = fullDateSortKey(b.birthDate)
        val hasDateA = dateA != Int.MAX_VALUE
        val hasDateB = dateB != Int.MAX_VALUE

        if (ordA != null && ordB != null) {
            if (ordA != ordB) return ordA.compareTo(ordB)
        } else if (hasDateA && hasDateB) {
            if (dateA != dateB) return dateA.compareTo(dateB)
        } else if (ordA != null || ordB != null) {
            val effA = ordA ?: Int.MAX_VALUE
            val effB = ordB ?: Int.MAX_VALUE
            if (effA != effB) return effA.compareTo(effB)
        } else if (hasDateA || hasDateB) {
            if (dateA != dateB) return dateA.compareTo(dateB)
        }

        // Secondary chronological tie-breaker when explicit birthOrders match (e.g. twins or same order)
        val multiA = a.multipleBirthOrder?.takeIf { it > 0 } ?: Int.MAX_VALUE
        val multiB = b.multipleBirthOrder?.takeIf { it > 0 } ?: Int.MAX_VALUE
        if (multiA != multiB) return multiA.compareTo(multiB)

        if (dateA != dateB) return dateA.compareTo(dateB)

        val nameCmp = a.firstName.trim().compareTo(b.firstName.trim(), ignoreCase = true)
        if (nameCmp != 0) return nameCmp
        return a.id.compareTo(b.id)
    }

    /**
     * Sorts any list of siblings cleanly left-to-right (oldest -> youngest).
     */
    fun sortSiblings(siblings: List<Person>): List<Person> {
        if (siblings.size <= 1) return siblings
        return siblings.sortedWith(Comparator { a, b -> compareSiblings(a, b) })
    }

    /**
     * Detects multiple-birth clusters (Twins, Triplets, etc.) among a parent union's ordered children
     * so the Interactive Tree can draw standard McGoldrick & Gerson Genogram V-forks (`/\`) and
     * identical-twin crossbars (`A`).
     */
    fun detectMultipleBirthClusters(orderedChildren: List<Person>): List<MultipleBirthCluster> {
        val multiples = orderedChildren.filter { it.isMultipleBirth() }
        if (multiples.size < 2) return emptyList()

        val grouped = linkedMapOf<String, MutableList<Person>>()
        for (child in multiples) {
            val explicitGroup = child.twinGroupId.trim().lowercase(Locale.US)
            val normDate = normalizedBirthDateKey(child.birthDate)
            val typeKey = child.birthType.trim().lowercase(Locale.US)
            val key = when {
                explicitGroup.isNotEmpty() -> "grp:$explicitGroup"
                normDate.isNotEmpty() -> "date:$normDate:$typeKey"
                child.birthOrder != null && child.birthOrder > 0 -> "ord:${child.birthOrder}:$typeKey"
                else -> "type:$typeKey"
            }
            grouped.getOrPut(key) { mutableListOf() }.add(child)
        }

        val clusters = mutableListOf<MultipleBirthCluster>()
        for ((key, members) in grouped) {
            if (members.size < 2) continue
            val sorted = sortSiblings(members)
            val typeLabel = when {
                sorted.size >= 3 || sorted.any { it.birthType.equals("Triplet", ignoreCase = true) } -> "Triplet"
                sorted.any { it.birthType.equals("Twin", ignoreCase = true) } -> "Twin"
                else -> "Multiple"
            }
            val identical = sorted.any { it.isIdenticalTwin }
            clusters.add(
                MultipleBirthCluster(
                    clusterKey = key,
                    memberIds = sorted.map { it.id },
                    birthType = typeLabel,
                    isIdentical = identical
                )
            )
        }
        return clusters
    }

    /**
     * Formats an integer rank into a clean English ordinal (`1 -> "1st"`, `2 -> "2nd"`, `11 -> "11th"`).
     */
    fun formatOrdinal(n: Int): String {
        if (n <= 0) return ""
        val mod100 = n % 100
        if (mod100 in 11..13) return "${n}th"
        return when (n % 10) {
            1 -> "${n}st"
            2 -> "${n}nd"
            3 -> "${n}rd"
            else -> "${n}th"
        }
    }

    /**
     * Computes a compact, uncluttered rank label for optional Tree Canvas display (`Rank: On` lens)
     * or Member Profile chips (e.g. `"1st · Eldest"`, `"2nd"`, `"Twin 1"`, `"Twin 2"`).
     */
    fun formatCompactRankChip(
        person: Person,
        sortedSiblingsIncludingSelf: List<Person>
    ): String? {
        if (person.isMultipleBirth()) {
            val prefix = when {
                person.birthType.equals("Triplet", ignoreCase = true) -> "Triplet"
                person.birthType.equals("Twin", ignoreCase = true) -> "Twin"
                else -> "Multiple"
            }
            val seq = person.multipleBirthOrder?.takeIf { it > 0 }
            return if (seq != null) "$prefix $seq" else prefix
        }

        val explicitOrder = person.birthOrder?.takeIf { it > 0 }
        if (explicitOrder != null) {
            val isEldestOfGroup = explicitOrder == 1 && sortedSiblingsIncludingSelf.size >= 2
            return if (isEldestOfGroup) "1st · Eldest" else formatOrdinal(explicitOrder)
        }

        // Only derive an implicit rank if there are 2+ siblings and dates are present to justify order
        if (sortedSiblingsIncludingSelf.size >= 2) {
            val allHaveDates = sortedSiblingsIncludingSelf.all { fullDateSortKey(it.birthDate) != Int.MAX_VALUE }
            if (allHaveDates) {
                val idx = sortedSiblingsIncludingSelf.indexOfFirst { FamilyLinkValidator.isSameId(it.id, person.id) }
                if (idx >= 0) {
                    return if (idx == 0) "1st · Eldest" else formatOrdinal(idx + 1)
                }
            }
        }
        return null
    }

    /**
     * Formats a clean, plain-English Birth Order summary for Member Detail / Profile cards.
     */
    fun formatProfileBirthOrderLabel(person: Person): String {
        val parts = mutableListOf<String>()
        val ord = person.birthOrder?.takeIf { it > 0 }
        if (ord != null) {
            parts.add("${formatOrdinal(ord)} Child")
        }
        if (person.isMultipleBirth()) {
            val seq = person.multipleBirthOrder?.takeIf { it > 0 }
            val kind = when {
                person.birthType.equals("Twin", ignoreCase = true) && person.isIdenticalTwin -> "Identical Twin"
                person.birthType.equals("Twin", ignoreCase = true) -> "Fraternal Twin"
                else -> person.birthType.trim()
            }
            parts.add(if (seq != null) "$kind (${formatOrdinal(seq)} born)" else kind)
        }
        return parts.joinToString(" · ")
    }

    /**
     * Detects non-blocking chronological inversions where sibling A has a smaller explicit [Person.birthOrder]
     * than sibling B under the same biological mother (or father when mother is unlinked), yet sibling A
     * has a strictly later (younger) full birth date.
     */
    fun findBirthOrderConflicts(allPersons: List<Person>): List<BirthOrderConflict> {
        if (allPersons.size < 2) return emptyList()
        val byId = allPersons.associateBy { it.id.trim().lowercase(Locale.US) }

        // Group biological children by mother first (PSA Item 5c is mother-based), falling back to father if mother is blank
        val groups = linkedMapOf<String, MutableList<Person>>()
        for (p in allPersons) {
            val bioMom = p.effectiveBiologicalMotherId()?.trim()?.lowercase(Locale.US)
            val bioDad = p.effectiveBiologicalFatherId()?.trim()?.lowercase(Locale.US)
            val key = when {
                !bioMom.isNullOrEmpty() -> "m:$bioMom"
                !bioDad.isNullOrEmpty() -> "f:$bioDad"
                else -> continue
            }
            groups.getOrPut(key) { mutableListOf() }.add(p)
        }

        val conflicts = mutableListOf<BirthOrderConflict>()
        for ((groupKey, kids) in groups) {
            val withBoth = kids.filter {
                (it.birthOrder ?: 0) > 0 && fullDateSortKey(it.birthDate) != Int.MAX_VALUE
            }
            if (withBoth.size < 2) continue

            val byOrder = withBoth.sortedBy { it.birthOrder!! }
            var foundInversion: Pair<Person, Person>? = null
            for (i in byOrder.indices) {
                for (j in i + 1 until byOrder.size) {
                    val earlierOrd = byOrder[i]
                    val laterOrd = byOrder[j]
                    if (earlierOrd.birthOrder == laterOrd.birthOrder) continue
                    val cmp = FamilyLinkValidator.compareDatesChronologically(earlierOrd.birthDate, laterOrd.birthDate)
                    if (cmp != null && cmp > 0) {
                        foundInversion = earlierOrd to laterOrd
                        break
                    }
                }
                if (foundInversion != null) break
            }

            if (foundInversion != null) {
                val (youngerMarkedEarlier, olderMarkedLater) = foundInversion
                val parentId = groupKey.substringAfter(":")
                val parentName = byId[parentId]?.standardDisplayName?.ifBlank { "Parent" } ?: "Parent"

                // Build a clean 1-tap auto-align map sorting dated siblings chronologically while preserving shared twin orders
                val sortedByDate = withBoth.sortedWith(
                    compareBy<Person> { fullDateSortKey(it.birthDate) }
                        .thenBy { it.multipleBirthOrder ?: Int.MAX_VALUE }
                        .thenBy { it.firstName.lowercase(Locale.US) }
                )
                val suggested = linkedMapOf<String, Int>()
                var rank = 0
                var prevTwinDate = ""
                for (k in sortedByDate) {
                    val normD = normalizedBirthDateKey(k.birthDate)
                    val sameTwinDelivery = k.isMultipleBirth() && normD.isNotEmpty() && normD == prevTwinDate
                    if (!sameTwinDelivery) {
                        rank++
                        prevTwinDate = if (k.isMultipleBirth()) normD else ""
                    }
                    suggested[k.id] = rank
                }

                conflicts.add(
                    BirthOrderConflict(
                        parentLabel = parentName,
                        youngerMarkedEarlier = youngerMarkedEarlier,
                        olderMarkedLater = olderMarkedLater,
                        message = "${youngerMarkedEarlier.standardDisplayName} (${youngerMarkedEarlier.birthDate}) is marked ${formatOrdinal(youngerMarkedEarlier.birthOrder!!)}, " +
                            "but ${olderMarkedLater.standardDisplayName} (${olderMarkedLater.birthDate}) is older and marked ${formatOrdinal(olderMarkedLater.birthOrder!!)}.",
                        suggestedOrders = suggested
                    )
                )
            }
        }
        return conflicts
    }

    /**
     * Suggests twin tagging when two or more biological siblings share the same mother and exact same full
     * birth date (Year + Month + Day) but are still marked as `"Single"` births.
     */
    fun findAutoTwinSuggestions(allPersons: List<Person>): List<TwinSuggestion> {
        if (allPersons.size < 2) return emptyList()
        val buckets = linkedMapOf<String, MutableList<Person>>()
        for (p in allPersons) {
            val mom = p.effectiveBiologicalMotherId()?.trim()?.lowercase(Locale.US) ?: continue
            if (p.birthDate.isBlank() || FamilyLinkValidator.isYearOnlyDate(p.birthDate)) continue
            val normDate = normalizedBirthDateKey(p.birthDate)
            if (normDate.length != 10) continue // Require exact YYYY-MM-DD
            buckets.getOrPut("$mom::$normDate") { mutableListOf() }.add(p)
        }

        val suggestions = mutableListOf<TwinSuggestion>()
        for ((key, list) in buckets) {
            if (list.size < 2) continue
            if (list.all { it.isMultipleBirth() }) continue
            val dateStr = key.substringAfter("::")
            val names = list.map { it.standardDisplayName.ifBlank { it.firstName } }
            suggestions.add(
                TwinSuggestion(
                    siblingIds = list.map { it.id },
                    siblingNames = names,
                    sharedBirthDate = dateStr,
                    message = "${names.joinToString(" & ")} share the same mother and exact birthday ($dateStr). Mark them as Twins?"
                )
            )
        }
        return suggestions
    }
}
