package com.example.btproject2.engine

import com.example.btproject2.models.FamilyTree
import com.example.btproject2.models.Person
import java.util.ArrayDeque
import kotlin.math.abs

/**
 * Pure-Kotlin matching, deduplication guard, and floating-branch scanner for Merged Clan Space.
 */
object ClanBridgeMatcher {

    data class BridgeSuggestion(
        val personA: Person,
        val personB: Person,
        val mode: MergeBridgeValidator.BridgeMode,
        val parentIsTreeB: Boolean = false,
        val score: Int,
        val reason: String
    )

    data class FloatingBranchCluster(
        val anchorPerson: Person,
        val members: List<Person>,
        val summaryTitle: String
    )

    /**
     * Scans strictly between [treeAMembers] and [treeBMembers] to suggest compatible merge anchors
     * validated through [MergeBridgeValidator].
     */
    fun findTopSuggestions(
        treeAMembers: List<Person>,
        treeBMembers: List<Person>,
        maxResults: Int = 3,
        validator: MergeBridgeValidator = MergeBridgeValidator()
    ): List<BridgeSuggestion> {
        if (treeAMembers.isEmpty() || treeBMembers.isEmpty() || maxResults <= 0) return emptyList()

        val combinedMap = buildIsolationSafeMap(treeAMembers, treeBMembers)
        val candidates = mutableListOf<BridgeSuggestion>()

        for (a in treeAMembers) {
            for (b in treeBMembers) {
                evaluatePair(a, b, combinedMap, validator)?.let { candidates.add(it) }
            }
        }

        return candidates
            .sortedByDescending { it.score }
            .distinctBy { "${it.personA.id}|${it.personB.id}|${it.mode}" }
            .take(maxResults)
    }

    /**
     * Returns an existing Combined Clan that already connects both [sourceTreeAId] and [sourceTreeBId],
     * preventing duplicate merged clones of the same family pair.
     */
    fun findDuplicateMergedClan(
        sourceTreeAId: String,
        sourceTreeBId: String,
        existingClanTrees: List<FamilyTree>
    ): FamilyTree? {
        val idA = sourceTreeAId.trim()
        val idB = sourceTreeBId.trim()
        if (idA.isEmpty() || idB.isEmpty() || idA == idB) return null

        return existingClanTrees.firstOrNull { clan ->
            if (!clan.isMergedClan()) return@firstOrNull false
            val sources = clan.effectiveSourceTreeIds()
            sources.contains(idA) && sources.contains(idB)
        }
    }

    /**
     * Scans an internal family tree's [persons] graph and returns any disconnected floating clusters
     * outside the largest main connected family branch, sorted largest cluster first.
     */
    fun findFloatingClusters(persons: List<Person>): List<FloatingBranchCluster> {
        if (persons.size < 2) return emptyList()

        val byNormId = mutableMapOf<String, Person>()
        val adj = mutableMapOf<String, MutableSet<String>>()
        for (p in persons) {
            val key = p.id.trim().lowercase()
            if (key.isEmpty()) continue
            byNormId[key] = p
            adj.putIfAbsent(key, linkedSetOf())
        }

        fun connect(k1: String, rawId2: String?) {
            val k2 = rawId2?.trim()?.lowercase()?.takeIf { it.isNotEmpty() && it != k1 } ?: return
            if (!byNormId.containsKey(k2)) return
            adj.getOrPut(k1) { linkedSetOf() }.add(k2)
            adj.getOrPut(k2) { linkedSetOf() }.add(k1)
        }

        for ((k1, p) in byNormId) {
            connect(k1, p.fatherId)
            connect(k1, p.motherId)
            connect(k1, p.spouseId)
            for (formerId in p.formerSpouseIds) {
                connect(k1, formerId)
            }
            for (rec in p.marriageRecords) {
                connect(k1, rec.spouseId)
            }
        }

        val visited = hashSetOf<String>()
        val components = mutableListOf<List<Person>>()

        for (startKey in byNormId.keys) {
            if (!visited.add(startKey)) continue
            val queue = ArrayDeque<String>()
            queue.add(startKey)
            val comp = mutableListOf<Person>()
            while (queue.isNotEmpty()) {
                val curr = queue.removeFirst()
                byNormId[curr]?.let { comp.add(it) }
                for (next in adj[curr].orEmpty()) {
                    if (visited.add(next)) queue.add(next)
                }
            }
            if (comp.isNotEmpty()) components.add(comp)
        }

        if (components.size <= 1) return emptyList()

        val sortedComponents = components.sortedWith(
            compareByDescending<List<Person>> { it.size }
                .thenBy { comp -> comp.minOfOrNull { FamilyLinkValidator.extractYear(it.birthDate) ?: 9999 } ?: 9999 }
        )
        // Drop the largest connected component (the main branch) and return floating clusters.
        return sortedComponents.drop(1).map { cluster ->
            val anchor = cluster.sortedWith(
                compareBy<Person> { FamilyLinkValidator.extractYear(it.birthDate) ?: 9999 }
                    .thenBy { it.firstName.lowercase() }
            ).first()
            val fullName = "${anchor.firstName} ${anchor.lastName}".trim().ifBlank { "Unnamed Relative" }
            val extra = cluster.size - 1
            val summaryTitle = if (extra > 0) {
                val noun = if (extra == 1) "relative" else "relatives"
                "$fullName + $extra $noun"
            } else {
                fullName
            }
            FloatingBranchCluster(
                anchorPerson = anchor,
                members = cluster,
                summaryTitle = summaryTitle
            )
        }
    }

    private fun buildIsolationSafeMap(
        treeAMembers: List<Person>,
        treeBMembers: List<Person>
    ): Map<String, Person> {
        val map = LinkedHashMap<String, Person>()
        for (p in treeAMembers) {
            if (p.id.isNotBlank()) map[p.id.trim()] = p
        }
        for (p in treeBMembers) {
            if (p.id.isNotBlank()) map[p.id.trim()] = p
        }
        return map
    }

    private fun evaluatePair(
        a: Person,
        b: Person,
        combinedMap: Map<String, Person>,
        validator: MergeBridgeValidator
    ): BridgeSuggestion? {
        if (FamilyLinkValidator.isSameId(a.id, b.id)) return null

        val firstA = normalizeToken(a.firstName)
        val firstB = normalizeToken(b.firstName)
        val lastA = normalizeToken(a.lastName)
        val lastB = normalizeToken(b.lastName)
        val maidenA = normalizeToken(a.maidenName)
        val maidenB = normalizeToken(b.maidenName)

        val yearA = FamilyLinkValidator.extractYear(a.birthDate)
        val yearB = FamilyLinkValidator.extractYear(b.birthDate)
        val nameA = "${a.firstName} ${a.lastName}".trim()
        val nameB = "${b.firstName} ${b.lastName}".trim()

        val lastMatchesIncludingMaiden =
            (lastA.isNotEmpty() && (lastA == lastB || lastA == maidenB)) ||
                (maidenA.isNotEmpty() && (maidenA == lastB || maidenA == maidenB))

        // 1. Exact Shared Relative / Ancestor candidate
        if (firstA.isNotEmpty() && firstA == firstB && lastMatchesIncludingMaiden) {
            val res = validator.validateSharedAncestor(a, b, combinedMap)
            if (res.isAllowed) {
                val exactYearMatch = yearA != null && yearA == yearB
                val score = if (exactYearMatch) 100 else 82
                val reason = if (exactYearMatch) {
                    "Shared relative match: $nameA (b. $yearA)"
                } else {
                    "Likely same person: $nameA & $nameB"
                }
                return BridgeSuggestion(
                    personA = a,
                    personB = b,
                    mode = MergeBridgeValidator.BridgeMode.SHARED_ANCESTOR,
                    score = score,
                    reason = reason
                )
            }
        }

        // 2. Spousal Union candidate
        val oppositeCompatibleGenders =
            (a.gender.equals("Male", ignoreCase = true) && b.gender.equals("Female", ignoreCase = true)) ||
                (a.gender.equals("Female", ignoreCase = true) && b.gender.equals("Male", ignoreCase = true))

        if (oppositeCompatibleGenders) {
            val spousesMarriedHint = a.spouseId.isNullOrBlank() && b.spouseId.isNullOrBlank()
            val closeAge = yearA == null || yearB == null || abs(yearA - yearB) in 0..15
            val sharesFamilyHint = lastMatchesIncludingMaiden ||
                (maidenA.isNotEmpty() && maidenA == lastB) ||
                (maidenB.isNotEmpty() && maidenB == lastA)

            if (spousesMarriedHint && closeAge && sharesFamilyHint) {
                val res = validator.validateSpousalUnion(a, b, combinedMap)
                if (res.isAllowed) {
                    val ageBoost = if (yearA != null && yearB != null && abs(yearA - yearB) <= 6) 4 else 0
                    return BridgeSuggestion(
                        personA = a,
                        personB = b,
                        mode = MergeBridgeValidator.BridgeMode.SPOUSAL_UNION,
                        score = 70 + ageBoost,
                        reason = "Suggested marriage link: $nameA & $nameB"
                    )
                }
            }
        }

        // 3. Parent-Child candidate (same surname + plausible generational gap + empty slot)
        if (lastMatchesIncludingMaiden && yearA != null && yearB != null) {
            val gapAB = yearB - yearA // A older than B
            val gapBA = yearA - yearB // B older than A
            when {
                gapAB in 18..48 -> {
                    val res = validator.validateParentChildLink(a, b, combinedMap)
                    if (res.isAllowed) {
                        val role = if (a.gender.equals("Female", ignoreCase = true)) "Mother" else "Father"
                        return BridgeSuggestion(
                            personA = a,
                            personB = b,
                            mode = MergeBridgeValidator.BridgeMode.PARENT_CHILD,
                            parentIsTreeB = false,
                            score = 58,
                            reason = "Suggested $role-child link: $nameA to $nameB"
                        )
                    }
                }
                gapBA in 18..48 -> {
                    val res = validator.validateParentChildLink(b, a, combinedMap)
                    if (res.isAllowed) {
                        val role = if (b.gender.equals("Female", ignoreCase = true)) "Mother" else "Father"
                        return BridgeSuggestion(
                            personA = a,
                            personB = b,
                            mode = MergeBridgeValidator.BridgeMode.PARENT_CHILD,
                            parentIsTreeB = true,
                            score = 58,
                            reason = "Suggested $role-child link: $nameB to $nameA"
                        )
                    }
                }
            }
        }

        return null
    }

    private fun normalizeToken(value: String): String {
        return value.trim()
            .lowercase()
            .replace(Regex("[^a-z0-9 ]"), "")
            .replace(Regex("\\s+"), " ")
    }
}
