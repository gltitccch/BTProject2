package com.example.btproject2.engine

import com.example.btproject2.models.Person

/**
 * Universal Family Tree Generation & Hierarchy Engine.
 *
 * Enforces global hierarchy rules across ALL family trees in the system:
 * 1. Strict Parent-Child Hierarchy: Every parent is positioned on a higher level
 *    (lower generation index, closer to the top of the canvas) than all of their children:
 *      parentGeneration < childGeneration
 * 2. Spouses and co-parents who share children or are registered as spouses appear
 *    on the exact same generation level:
 *      generation(A) == generation(B)
 * 3. Siblings sharing parent(s) are placed on the same generation level.
 * 4. Automatic Re-organization: Whenever members or relationships are added, updated,
 *    or deleted, the hierarchy is recalculated globally so newly linked parents move above
 *    their children and newly linked children move below their parents.
 * 5. Pre-Render Validation & Recalculation:
 *    Validates every parent-child pair. If parentGeneration >= childGeneration is ever detected,
 *    it recalculates and pushes descendants down before the tree renders.
 */
object GenerationHierarchyEngine {

    /**
     * Represents a cross-generation marriage/union created by Adaptive Direction D:
     * a non-lineal in-law co-parent ([upperSpouseId], e.g. Clara or Liza) sits side-by-side
     * with their earlier biological co-parent ([coParentAnchorId], e.g. Juan on Gen 1) so
     * their shared child stays on the exact same bloodline row as half-siblings, while remaining
     * legally married to [lowerSpouseId] (e.g. Pedro on Gen 2 or Carlo on Gen 3).
     */
    data class CrossGenInLawMarriage(
        val upperSpouseId: String,
        val lowerSpouseId: String,
        val coParentAnchorId: String,
        val upperGen1Based: Int,
        val lowerGen1Based: Int
    )

    private fun canonicalPairKey(a: String, b: String): String =
        if (a <= b) "$a|$b" else "$b|$a"

    /**
     * Detects every cross-generation in-law marriage pair under Adaptive Direction D:
     * Person M (e.g. Clara or Liza, gender-neutral) is explicitly married to S_late (e.g. Pedro
     * or Carlo), AND also shares a biological child with P_early (e.g. Juan), where P_early is
     * a direct biological ancestor of S_late AND M is NOT a direct biological descendant/ancestor
     * of P_early (non-lineal in-law!).
     *
     * Returns:
     *  - `excludedSpousePairs`: (M, S_late) marriage edges that must NOT pull M down to S_late's row
     *  - `anchoredCoParentPairs`: (M, P_early) pairs that MUST align horizontally on P_early's row
     *  - `liftedUpperByLowerChildPairs`: map of excludedPairKey -> (upperInLawCanon, lowerSpouseCanon)
     */
    private data class DirectionDAnchorPlan(
        val excludedSpousePairs: Set<String>,
        val anchoredCoParentPairs: List<Pair<String, String>>,
        val upperInLawCanons: Set<String>,
        val lowerByUpperAndPair: Map<String, Pair<String, String>>, // pairKey -> (upperM, lowerS)
        val anchorCoParentByUpper: Map<String, String> // upperM -> earliest P_early
    )

    private fun computeDirectionDAnchorPlan(
        persons: List<Person>,
        byCanonId: Map<String, Person>,
        explicitMarriageAdj: Map<String, Set<String>>,
        bioCoParentAdj: Map<String, Set<String>>
    ): DirectionDAnchorPlan {
        val excludedSpousePairs = mutableSetOf<String>()
        val anchoredCoParentPairs = mutableListOf<Pair<String, String>>()
        val upperInLawCanons = mutableSetOf<String>()
        val lowerByUpperAndPair = mutableMapOf<String, Pair<String, String>>()
        val anchorCoParentByUpper = mutableMapOf<String, String>()

        // Depth helper to choose the EARLIEST ancestor P_early when M has multiple co-parents
        fun ancestorCount(id: String, seen: MutableSet<String> = mutableSetOf()): Int {
            if (!seen.add(id)) return 0
            val p = byCanonId[id] ?: return 0
            val f = p.fatherId?.trim()?.lowercase()?.takeIf { it.isNotEmpty() && it != id && byCanonId.containsKey(it) }
            val m = p.motherId?.trim()?.lowercase()?.takeIf { it.isNotEmpty() && it != id && byCanonId.containsKey(it) }
            var best = 0
            if (f != null) best = maxOf(best, 1 + ancestorCount(f, seen))
            if (m != null) best = maxOf(best, 1 + ancestorCount(m, seen))
            seen.remove(id)
            return best
        }

        // Check whether a partner/spouse S_late is strictly below P_early via biological ancestry
        for ((mCanon, bioPartners) in bioCoParentAdj) {
            if (bioPartners.isEmpty()) continue
            val allKnownPartners = (explicitMarriageAdj[mCanon].orEmpty() + bioPartners)
                .filter { it != mCanon && byCanonId.containsKey(it) }
            if (allKnownPartners.size < 2) continue

            // Find all non-lineal biological co-parents P_early who are ancestors of another partner S_late of M
            val validEarlyAnchors = bioPartners.filter { pEarly ->
                pEarly != mCanon &&
                    byCanonId.containsKey(pEarly) &&
                    !isDirectAnyAncestor(pEarly, mCanon, byCanonId) &&
                    !isDirectAnyAncestor(mCanon, pEarly, byCanonId) &&
                    allKnownPartners.any { sLate ->
                        sLate != pEarly &&
                            !isDirectAnyAncestor(sLate, mCanon, byCanonId) &&
                            !isDirectAnyAncestor(mCanon, sLate, byCanonId) &&
                            isDirectAnyAncestor(pEarly, sLate, byCanonId)
                    }
            }
            if (validEarlyAnchors.isEmpty()) continue

            // Pick the earliest (highest/most ancestral) biological co-parent P_early
            val chosenEarly = validEarlyAnchors.minWithOrNull(
                compareBy<String> { ancestorCount(it) }.thenBy { it }
            ) ?: continue

            upperInLawCanons.add(mCanon)
            anchorCoParentByUpper[mCanon] = chosenEarly
            anchoredCoParentPairs.add(mCanon to chosenEarly)

            // Every partner S_late who is a descendant of chosenEarly becomes a cross-gen marriage/union
            // (do NOT equalize M down to S_late's row!)
            allKnownPartners.forEach { sLate ->
                if (sLate != chosenEarly && isDirectAnyAncestor(chosenEarly, sLate, byCanonId)) {
                    val pk = canonicalPairKey(mCanon, sLate)
                    excludedSpousePairs.add(pk)
                    lowerByUpperAndPair[pk] = mCanon to sLate
                }
            }
        }

        return DirectionDAnchorPlan(
            excludedSpousePairs = excludedSpousePairs,
            anchoredCoParentPairs = anchoredCoParentPairs,
            upperInLawCanons = upperInLawCanons,
            lowerByUpperAndPair = lowerByUpperAndPair,
            anchorCoParentByUpper = anchorCoParentByUpper
        )
    }

    /**
     * Public single-source-of-truth query returning every Adaptive Direction D cross-generation
     * marriage/partnership where [upperSpouseId] was anchored beside [coParentAnchorId] while
     * remaining married/partnered to [lowerSpouseId] on a deeper generation row.
     */
    fun findCrossGenAnchoredInLawMarriages(
        persons: List<Person>,
        gen1Map: Map<String, Int> = computeGenerations1Based(persons)
    ): List<CrossGenInLawMarriage> {
        if (persons.isEmpty()) return emptyList()
        fun canon(id: String?): String = id?.trim()?.lowercase().orEmpty()
        val byCanonId = persons.associateBy { canon(it.id) }
        val explicitMarriageAdj = mutableMapOf<String, MutableSet<String>>()
        val bioCoParentAdj = mutableMapOf<String, MutableSet<String>>()

        persons.forEach { p ->
            val pId = canon(p.id)
            if (pId.isEmpty()) return@forEach
            val combinedSpouses = (p.allSpouseIds() + p.marriageRecords.map { it.spouseId })
                .map { canon(it) }
                .filter { it.isNotEmpty() && it != pId && byCanonId.containsKey(it) }
                .distinct()
            combinedSpouses.forEach { sId ->
                explicitMarriageAdj.getOrPut(pId) { mutableSetOf() }.add(sId)
                explicitMarriageAdj.getOrPut(sId) { mutableSetOf() }.add(pId)
            }
            val fId = canon(p.fatherId).takeIf { it.isNotEmpty() && it != pId && byCanonId.containsKey(it) }
            val mId = canon(p.motherId).takeIf { it.isNotEmpty() && it != pId && byCanonId.containsKey(it) }
            if (fId != null && mId != null && fId != mId) {
                bioCoParentAdj.getOrPut(fId) { mutableSetOf() }.add(mId)
                bioCoParentAdj.getOrPut(mId) { mutableSetOf() }.add(fId)
            }
        }

        val plan = computeDirectionDAnchorPlan(persons, byCanonId, explicitMarriageAdj, bioCoParentAdj)
        val out = mutableListOf<CrossGenInLawMarriage>()
        val seenKeys = mutableSetOf<String>()
        plan.lowerByUpperAndPair.forEach { (pk, pair) ->
            if (!seenKeys.add(pk)) return@forEach
            val (upperC, lowerC) = pair
            val upperObj = byCanonId[upperC] ?: return@forEach
            val lowerObj = byCanonId[lowerC] ?: return@forEach
            val anchorC = plan.anchorCoParentByUpper[upperC] ?: return@forEach
            val anchorObj = byCanonId[anchorC] ?: return@forEach
            val uGen = getGeneration(gen1Map, upperObj.id) ?: return@forEach
            val lGen = getGeneration(gen1Map, lowerObj.id) ?: return@forEach
            if (lGen > uGen) {
                out.add(
                    CrossGenInLawMarriage(
                        upperSpouseId = upperObj.id,
                        lowerSpouseId = lowerObj.id,
                        coParentAnchorId = anchorObj.id,
                        upperGen1Based = uGen,
                        lowerGen1Based = lGen
                    )
                )
            }
        }
        return out
    }

    /**
     * Computes 0-based generation indices for the Interactive Family Tree canvas.
     * Generation 0 = topmost founding ancestors / roots.
     * Generation 1 = children of roots.
     * Generation 2 = grandchildren, etc.
     */
    fun computeGenerations0Based(
        persons: List<Person>,
        explicitSpouseMap: Map<String, String> = emptyMap()
    ): Map<String, Int> {
        val gen1Map = computeGenerations1Based(persons, explicitSpouseMap)
        val minGen = gen1Map.values.minOrNull() ?: 1
        return gen1Map.mapValues { (_, g) -> maxOf(0, g - minGen) }
    }

    /**
     * Computes 1-based generation indices for pedigree, fan canvas, insights, and statistics.
     * Generation 1 = topmost founding ancestors / roots.
     * Generation 2 = children of roots.
     * Generation 3 = grandchildren, etc.
     */
    fun computeGenerations1Based(
        persons: List<Person>,
        explicitSpouseMap: Map<String, String> = emptyMap()
    ): Map<String, Int> {
        if (persons.isEmpty()) return emptyMap()

        fun canon(id: String?): String = id?.trim()?.lowercase().orEmpty()

        val byCanonId = persons.associateBy { canon(it.id) }

        // Comprehensive spouse and co-parent mapping (supports multi-spouse remarriage triads + Adaptive Direction D)
        val spouseMultiMap = mutableMapOf<String, MutableSet<String>>()
        val explicitMarriageAdj = mutableMapOf<String, MutableSet<String>>()
        val bioCoParentAdj = mutableMapOf<String, MutableSet<String>>()

        fun linkSpouses(id1: String, id2: String) {
            if (id1.isNotBlank() && id2.isNotBlank() && id1 != id2 &&
                !isDirectAnyAncestor(id1, id2, byCanonId) &&
                !isDirectAnyAncestor(id2, id1, byCanonId) &&
                !isCrossGenBloodRelativePair(id1, id2, byCanonId)
            ) {
                spouseMultiMap.getOrPut(id1) { mutableSetOf() }.add(id2)
                spouseMultiMap.getOrPut(id2) { mutableSetOf() }.add(id1)
            }
        }
        explicitSpouseMap.forEach { (k, v) ->
            if (k.isNotBlank() && v.isNotBlank()) {
                val ck = canon(k)
                val cv = canon(v)
                if (ck != cv && byCanonId.containsKey(ck) && byCanonId.containsKey(cv)) {
                    explicitMarriageAdj.getOrPut(ck) { mutableSetOf() }.add(cv)
                    explicitMarriageAdj.getOrPut(cv) { mutableSetOf() }.add(ck)
                }
            }
        }
        val rawCoParentPairs = mutableListOf<Pair<String, String>>()
        persons.forEach { p ->
            val pId = canon(p.id)
            val combinedSpouses = (p.allSpouseIds() + p.marriageRecords.map { it.spouseId })
                .map { canon(it) }
                .filter { it.isNotEmpty() && it != pId }
                .distinct()
            combinedSpouses.forEach { sId ->
                if (byCanonId.containsKey(sId)) {
                    explicitMarriageAdj.getOrPut(pId) { mutableSetOf() }.add(sId)
                    explicitMarriageAdj.getOrPut(sId) { mutableSetOf() }.add(pId)
                }
            }
            val fId = canon(p.fatherId).takeIf { it != pId }.orEmpty()
            val mId = canon(p.motherId).takeIf { it != pId }.orEmpty()
            if (fId.isNotEmpty() && mId.isNotEmpty() && fId != mId && byCanonId.containsKey(fId) && byCanonId.containsKey(mId)) {
                // Only treat as true lineal consanguineous (cannot share a row) when one biological parent
                // is literally a direct biological ancestor of the other (e.g. Father+Daughter, Grandfather+Granddaughter).
                // Non-lineal affinity pairs (e.g. Father-in-law Juan + Daughter-in-law Clara/Liza) CAN share a row!
                val isTrueLinealPair = isDirectAnyAncestor(fId, mId, byCanonId) || isDirectAnyAncestor(mId, fId, byCanonId)
                if (!isTrueLinealPair) {
                    bioCoParentAdj.getOrPut(fId) { mutableSetOf() }.add(mId)
                    bioCoParentAdj.getOrPut(mId) { mutableSetOf() }.add(fId)
                    rawCoParentPairs.add(fId to mId)
                }
            }
        }

        // Adaptive Direction D: detect non-lineal in-law co-parents (e.g. Clara married to Pedro or Liza married
        // to Carlo, who also shares a biological child with ancestor Juan) so Clara/Liza anchors side-by-side
        // with Juan on Gen 1 (and her own outside parents Reyes Sr. & Sra. cleanly prepend ABOVE her!),
        // while keeping her marriage to Pedro/Carlo as a cross-gen marriage without pulling Juan down!
        val dirDPlan = computeDirectionDAnchorPlan(persons, byCanonId, explicitMarriageAdj, bioCoParentAdj)

        // Link explicit marriages EXCEPT cross-gen in-law marriages excluded by Adaptive Direction D
        explicitMarriageAdj.forEach { (u, partners) ->
            partners.forEach { v ->
                if (canonicalPairKey(u, v) !in dirDPlan.excludedSpousePairs) {
                    linkSpouses(u, v)
                }
            }
        }

        // Link Direction D anchored co-parent pairs (e.g. Clara <-> Juan, Liza <-> Juan) on the same row!
        dirDPlan.anchoredCoParentPairs.forEach { (mCanon, earlyAnchor) ->
            linkSpouses(mCanon, earlyAnchor)
        }

        // Build partner adjacency so remaining cross-generation triangles don't create feedback loops,
        // and prevent unmarried non-triangle cross-gen co-parents from pulling an earlier ancestor down!
        val allPartnerAdj = mutableMapOf<String, MutableSet<String>>()
        explicitMarriageAdj.forEach { (k, v) -> allPartnerAdj.getOrPut(k) { mutableSetOf() }.addAll(v) }
        rawCoParentPairs.forEach { (a, b) ->
            allPartnerAdj.getOrPut(a) { mutableSetOf() }.add(b)
            allPartnerAdj.getOrPut(b) { mutableSetOf() }.add(a)
        }
        rawCoParentPairs.forEach { (fId, mId) ->
            val pk = canonicalPairKey(fId, mId)
            if (pk in dirDPlan.excludedSpousePairs) return@forEach
            val isExplicitMarriage = spouseMultiMap[fId]?.contains(mId) == true
            val isCrossGenTriangle = !isExplicitMarriage && (
                allPartnerAdj[fId].orEmpty().any { other -> other != mId && isDirectAnyAncestor(mId, other, byCanonId) } ||
                    allPartnerAdj[mId].orEmpty().any { other -> other != fId && isDirectAnyAncestor(fId, other, byCanonId) }
                )
            if (!isCrossGenTriangle) {
                // Guard against non-triangle cross-gen unmarried co-parents dragging an ancestor down:
                // check if both already sit at different biological depths from a common ancestor.
                val sharesLineageMismatch = isCrossGenBloodRelativePair(fId, mId, byCanonId)
                if (!sharesLineageMismatch) {
                    linkSpouses(fId, mId)
                }
            }
        }

        /**
         * Returns primary placement parent IDs: biological (or legacy) fatherId/motherId first;
         * falls back to adoptiveFatherId/adoptiveMotherId only when BOTH legacy parent slots are empty
         * so dual-parented children stay anchored strictly under birth parents while adoptive-only
         * children remain cleanly connected below their adopters.
         */
        fun placementParentIds(person: Person): Pair<String?, String?> {
            val fRaw = person.fatherId?.let { canon(it) }?.takeIf { it.isNotEmpty() && byCanonId.containsKey(it) }
            val mRaw = person.motherId?.let { canon(it) }?.takeIf { it.isNotEmpty() && byCanonId.containsKey(it) }
            if (fRaw != null || mRaw != null) return fRaw to mRaw
            val af = person.adoptiveFatherId?.let { canon(it) }?.takeIf { it.isNotEmpty() && byCanonId.containsKey(it) }
            val am = person.adoptiveMotherId?.let { canon(it) }?.takeIf { it.isNotEmpty() && byCanonId.containsKey(it) }
            return af to am
        }

        // Detect cycle nodes upfront so corrupted circular links never trigger Gen 17-32 runaway cascades
        val cycleNodes = mutableSetOf<String>()
        byCanonId.forEach { (pId, p) ->
            val (pf, pm) = placementParentIds(p)
            val f = pf?.takeIf { it != pId }
            val m = pm?.takeIf { it != pId }
            if ((f != null && isDirectAnyAncestor(pId, f, byCanonId)) ||
                (m != null && isDirectAnyAncestor(pId, m, byCanonId))
            ) {
                cycleNodes.add(pId)
            }
        }

        val genMap = mutableMapOf<String, Int>()
        val memo = mutableMapOf<String, Int>()

        // 1. Initial Topological Pass: Longest ancestor path from root (Memoized O(V+E))
        fun computeDepth(pId: String, visited: MutableSet<String>): Int {
            memo[pId]?.let { return it }
            if (!visited.add(pId)) return 1 // Cycle guard
            val p = byCanonId[pId] ?: return 1
            var maxParentDepth = 0
            val (f, m) = placementParentIds(p)
            if (!f.isNullOrEmpty() && f != pId && byCanonId.containsKey(f)) {
                val d = computeDepth(f, visited)
                if (d > maxParentDepth) maxParentDepth = d
            }
            if (!m.isNullOrEmpty() && m != pId && byCanonId.containsKey(m)) {
                val d = computeDepth(m, visited)
                if (d > maxParentDepth) maxParentDepth = d
            }
            visited.remove(pId)
            val result = if (maxParentDepth > 0) maxParentDepth + 1 else 1
            memo[pId] = result
            return result
        }

        val canonicalIds = persons.map { canon(it.id) }.filter { it.isNotEmpty() }.distinct()
        canonicalIds.forEach { pid ->
            genMap[pid] = computeDepth(pid, mutableSetOf())
        }

        // 2. Connected-Component Bidirectional Solver:
        // Propagates relative levels across BOTH parent->child (+1), child->parent (-1), and spouse (0) edges
        // starting from the deepest ancestral chain in each component so unequal-depth merged clans &
        // in-law branches align automatically on their true generational rows.
        data class BidirectionalEdge(val to: String, val delta: Int)
        val adj = mutableMapOf<String, MutableList<BidirectionalEdge>>()
        canonicalIds.forEach { adj[it] = mutableListOf() }

        byCanonId.forEach { (cId, child) ->
            val (pf, pm) = placementParentIds(child)
            val fId = pf?.takeIf {
                it.isNotEmpty() && it != cId && byCanonId.containsKey(it) && !(cId in cycleNodes && it in cycleNodes)
            }
            val mId = pm?.takeIf {
                it.isNotEmpty() && it != cId && byCanonId.containsKey(it) && !(cId in cycleNodes && it in cycleNodes)
            }
            // 1. If child's parents are a Direction D cross-gen marriage pair (e.g. Pedro Gen 2 ♥ Clara lifted to Gen 1 -> Ana Gen 3),
            //    only traverse the closer parent (Pedro <-> Ana) during bidirectional BFS so Ana -> Clara (-1) never pulls Clara
            //    back down onto Pedro's row!
            // 2. Real-time generation-lane auto-adjuster: if child's two biological parents are cross-generation blood relatives
            //    (e.g., Uncle Tomas Gen 2 + Niece Lorna Gen 3, or Grandfather Juan Gen 1 + Granddaughter Sofia Gen 3, or
            //    Gen-3 Grace newly linked as Gen-1 Juan's daughter -> Gen 2 Aunt + Gen 3 Nephew Carlo), traverse ONLY the deeper
            //    biological parent's ±1 BFS edge so the child never pulls the shallower-generation parent down onto the deeper row!
            //    The strict relaxation loop still enforces gen[child] >= max(parents) + 1.
            val crossGenPair = if (fId != null && mId != null) {
                dirDPlan.lowerByUpperAndPair[canonicalPairKey(fId, mId)]
            } else null
            val isBloodCrossGenParents = fId != null && mId != null && (
                isDirectAnyAncestor(fId, mId, byCanonId) ||
                    isDirectAnyAncestor(mId, fId, byCanonId) ||
                    isCrossGenBloodRelativePair(fId, mId, byCanonId)
                )
            val fDepth = fId?.let { genMap[it] ?: 1 } ?: 0
            val mDepth = mId?.let { genMap[it] ?: 1 } ?: 0
            val skipFatherBfs = (crossGenPair != null && crossGenPair.first == fId) ||
                (isBloodCrossGenParents && fDepth < mDepth)
            val skipMotherBfs = (crossGenPair != null && crossGenPair.first == mId) ||
                (isBloodCrossGenParents && mDepth < fDepth)
            if (fId != null && !skipFatherBfs) {
                adj[fId]?.add(BidirectionalEdge(cId, +1))
                adj[cId]?.add(BidirectionalEdge(fId, -1))
            }
            if (mId != null && !skipMotherBfs) {
                adj[mId]?.add(BidirectionalEdge(cId, +1))
                adj[cId]?.add(BidirectionalEdge(mId, -1))
            }
        }
        spouseMultiMap.forEach { (u, partners) ->
            partners.forEach { v ->
                if (u != v && byCanonId.containsKey(v)) {
                    adj[u]?.add(BidirectionalEdge(v, 0))
                }
            }
        }

        val visitedComp = mutableSetOf<String>()
        val relGen = mutableMapOf<String, Int>()
        val componentList = mutableListOf<List<String>>()

        for (start in canonicalIds) {
            if (!visitedComp.add(start)) continue
            val compNodes = mutableListOf<String>()
            val collectQueue = ArrayDeque<String>()
            collectQueue.add(start)
            while (collectQueue.isNotEmpty()) {
                val cur = collectQueue.removeFirst()
                compNodes.add(cur)
                adj[cur]?.forEach { e ->
                    if (visitedComp.add(e.to)) {
                        collectQueue.add(e.to)
                    }
                }
            }
            componentList.add(compNodes)

            // Seed BFS from the node with the deepest pure ancestral chain in this component
            val seed = compNodes.maxWithOrNull(compareBy<String> { genMap[it] ?: 1 }.thenBy { it }) ?: start
            val bfsSeen = mutableSetOf(seed)
            relGen[seed] = 0
            val bfsQueue = ArrayDeque<String>()
            bfsQueue.add(seed)
            while (bfsQueue.isNotEmpty()) {
                val cur = bfsQueue.removeFirst()
                val curRel = relGen[cur] ?: 0
                adj[cur]?.forEach { e ->
                    if (bfsSeen.add(e.to)) {
                        relGen[e.to] = curRel + e.delta
                        bfsQueue.add(e.to)
                    }
                }
            }

            // Enforce strict DAG hierarchy invariants within this component (for pedigree-collapse DAG triangles):
            // 1) Non-cycle parent < child (gen[child] >= max(parents) + 1)
            // 2) Non-lineal spouse equality (gen[u] == gen[v]), capped per cross-gen pair to prevent Gen 65+ feedback spirals
            val compSet = compNodes.toHashSet()
            val spouseEqualizeCount = mutableMapOf<String, Int>()
            var changed = true
            var iteration = 0
            val maxIter = maxOf(compNodes.size * 4, 64)
            while (changed && iteration++ < maxIter) {
                changed = false
                compNodes.forEach { pId ->
                    spouseMultiMap[pId]?.forEach { spId ->
                        if (spId in compSet && spId != pId) {
                            val pairKey = if (pId < spId) "$pId|$spId" else "$spId|$pId"
                            val eqCount = spouseEqualizeCount[pairKey] ?: 0
                            val g1 = relGen[pId] ?: 0
                            val g2 = relGen[spId] ?: 0
                            if (g1 != g2 && eqCount < 2) {
                                val maxG = maxOf(g1, g2)
                                if (g1 != maxG) {
                                    relGen[pId] = maxG
                                    changed = true
                                }
                                if (g2 != maxG) {
                                    relGen[spId] = maxG
                                    changed = true
                                }
                                spouseEqualizeCount[pairKey] = eqCount + 1
                            }
                        }
                    }
                }
                compNodes.forEach { cId ->
                    val child = byCanonId[cId] ?: return@forEach
                    val (pf, pm) = placementParentIds(child)
                    val fId = pf?.takeIf {
                        it.isNotEmpty() && it != cId && it in compSet && !(cId in cycleNodes && it in cycleNodes)
                    }
                    val mId = pm?.takeIf {
                        it.isNotEmpty() && it != cId && it in compSet && !(cId in cycleNodes && it in cycleNodes)
                    }
                    val highestParent = listOfNotNull(fId?.let { relGen[it] }, mId?.let { relGen[it] }).maxOrNull()
                    if (highestParent != null) {
                        val req = highestParent + 1
                        val cur = relGen[cId] ?: 0
                        if (cur < req) {
                            relGen[cId] = req
                            changed = true
                        }
                    }
                }
            }

            // Normalize this component to start cleanly at Gen 1
            val minRel = compNodes.minOfOrNull { relGen[it] ?: 0 } ?: 0
            compNodes.forEach { pid ->
                genMap[pid] = (relGen[pid] ?: 0) - minRel + 1
            }
        }

        // Fallback: any unresolved person is placed below max
        val rawMaxGen = genMap.values.maxOrNull() ?: 1
        persons.forEach { p ->
            val pId = canon(p.id)
            if (!genMap.containsKey(pId)) {
                genMap[pId] = rawMaxGen + 1
            }
        }

        // Global min normalization safeguard (always starts at Gen 1)
        val minGen = genMap.values.minOrNull() ?: 1
        val resultMap = mutableMapOf<String, Int>()
        persons.forEach { p ->
            val cId = canon(p.id)
            val rawG = genMap[cId] ?: 1
            val g = (rawG - minGen) + 1
            resultMap[p.id] = g
            if (cId != p.id) {
                resultMap[cId] = g
            }
        }
        return resultMap
    }

    /**
     * Normalized lookup for [personId] across canonical lowercase or exact ID keys.
     */
    fun getGeneration(genMap: Map<String, Int>, personId: String?): Int? {
        val raw = personId ?: return null
        return genMap[raw] ?: genMap[raw.trim().lowercase()]
    }

    /**
     * Computes plain-English decade/era labels for each 1-based generation row (e.g., 1 -> "1890s"),
     * gracefully supporting 10, 15, or 20+ generations even when some members lack birthdates.
     */
    fun computeGenerationEraLabels(
        persons: List<Person>,
        gen1Map: Map<String, Int>
    ): Map<Int, String> {
        if (persons.isEmpty()) return emptyMap()
        val maxGen = gen1Map.values.maxOrNull() ?: 1
        // Exclude cross-gen lifted in-law spouses (e.g. b. 2005 Liza lifted beside b. 1955 Juan) from skewing
        // their row's decade era label whenever other members on that same row have recorded birth years!
        val liftedInLawCanonIds = findCrossGenAnchoredInLawMarriages(persons, gen1Map)
            .map { it.upperSpouseId.trim().lowercase() }
            .toSet()
        val yearsByGen = mutableMapOf<Int, MutableList<Int>>()
        val fallbackYearsByGen = mutableMapOf<Int, MutableList<Int>>()
        persons.forEach { p ->
            val g = getGeneration(gen1Map, p.id) ?: return@forEach
            val yr = FamilyLinkValidator.extractYear(p.birthDate) ?: return@forEach
            fallbackYearsByGen.getOrPut(g) { mutableListOf() }.add(yr)
            if (p.id.trim().lowercase() !in liftedInLawCanonIds) {
                yearsByGen.getOrPut(g) { mutableListOf() }.add(yr)
            }
        }
        val labels = linkedMapOf<Int, String>()
        for (g in 1..maxGen) {
            val yrs = (yearsByGen[g]?.takeIf { it.isNotEmpty() } ?: fallbackYearsByGen[g])?.sorted().orEmpty()
            labels[g] = if (yrs.isNotEmpty()) {
                val median = yrs[yrs.size / 2]
                val decade = (median / 10) * 10
                "${decade}s"
            } else {
                when {
                    g == 1 -> "Founders"
                    else -> "Tier $g"
                }
            }
        }
        return labels
    }

    /**
     * Validates whether all parent-child relationships in [persons] satisfy parentGeneration < childGeneration.
     * Returns true if valid, false if any hierarchy inversion exists.
     */
    fun validateHierarchy(
        persons: List<Person>,
        generationMap: Map<String, Int>
    ): Boolean {
        fun canon(id: String?): String = id?.trim()?.lowercase().orEmpty()
        val byCanonId = persons.associateBy { canon(it.id) }
        persons.forEach { child ->
            val cId = canon(child.id)
            val cGen = generationMap[child.id] ?: generationMap[cId] ?: return false
            child.fatherId?.let { canon(it) }?.let { fId ->
                if (fId.isNotEmpty() && byCanonId.containsKey(fId)) {
                    val fGen = generationMap[child.fatherId!!] ?: generationMap[fId] ?: return false
                    if (fGen >= cGen) return false
                }
            }
            child.motherId?.let { canon(it) }?.let { mId ->
                if (mId.isNotEmpty() && byCanonId.containsKey(mId)) {
                    val mGen = generationMap[child.motherId!!] ?: generationMap[mId] ?: return false
                    if (mGen >= cGen) return false
                }
            }
        }
        return true
    }

    /**
     * Returns true when [a] and [b] share a common biological ancestor at DIFFERENT generational distances
     * (e.g. Uncle Gen 2 + Niece Gen 3, Aunt Gen 2 + Nephew Gen 3, or Great-Uncle Gen 1 + Grand-Niece Gen 3),
     * so neither a marriage link nor a shared-child edge can drag the earlier-generation blood relative down
     * onto the younger generation's row.
     */
    private fun isCrossGenBloodRelativePair(
        a: String,
        b: String,
        byCanonId: Map<String, Person>
    ): Boolean {
        fun ancestorDists(start: String): Map<String, Int> {
            val dist = mutableMapOf(start to 0)
            val q = ArrayDeque<String>()
            q.add(start)
            while (q.isNotEmpty()) {
                val cur = q.removeFirst()
                val d = dist[cur] ?: continue
                if (d >= 12) continue
                val p = byCanonId[cur] ?: continue
                val f = p.fatherId?.trim()?.lowercase()?.takeIf { it.isNotEmpty() && it != cur && byCanonId.containsKey(it) }
                val m = p.motherId?.trim()?.lowercase()?.takeIf { it.isNotEmpty() && it != cur && byCanonId.containsKey(it) }
                if (f != null && f !in dist) { dist[f] = d + 1; q.add(f) }
                if (m != null && m !in dist) { dist[m] = d + 1; q.add(m) }
            }
            return dist
        }
        val dA = ancestorDists(a)
        val dB = ancestorDists(b)
        var bestSum = Int.MAX_VALUE
        var bestDiff = 0
        for ((anc, da) in dA) {
            val db = dB[anc] ?: continue
            if (da + db < bestSum) {
                bestSum = da + db
                bestDiff = kotlin.math.abs(da - db)
            }
        }
        return bestSum < Int.MAX_VALUE && bestDiff > 0
    }

    internal fun isDirectAnyAncestor(
        candidateAncestorCanonId: String,
        descendantCanonId: String,
        byCanonId: Map<String, Person>,
        depth: Int = 0,
        visited: MutableSet<String> = mutableSetOf()
    ): Boolean {
        if (depth >= 64 || !visited.add(descendantCanonId)) return false
        val desc = byCanonId[descendantCanonId] ?: return false
        val f = desc.fatherId?.trim()?.lowercase()?.takeIf { it.isNotEmpty() && it != descendantCanonId }
        val m = desc.motherId?.trim()?.lowercase()?.takeIf { it.isNotEmpty() && it != descendantCanonId }
        if (f == candidateAncestorCanonId || m == candidateAncestorCanonId) return true
        if (f != null && isDirectAnyAncestor(candidateAncestorCanonId, f, byCanonId, depth + 1, visited)) return true
        if (m != null && isDirectAnyAncestor(candidateAncestorCanonId, m, byCanonId, depth + 1, visited)) return true
        return false
    }

    /**
     * Computes the upward biological ancestor depth (default capped at 4 for focal summaries,
     * configurable via [maxDepth] for 10+ generation trees) for a given [person].
     */
    fun computeUpwardAncestorDepth(
        person: Person,
        byId: Map<String, Person>,
        visited: MutableSet<String> = mutableSetOf(),
        maxDepth: Int = 4
    ): Int {
        if (!visited.add(person.id) || visited.size > maxDepth + 2) return 0
        val fDepth = person.fatherId?.trim()?.takeIf { it.isNotEmpty() && it != person.id && it !in visited && BloodlineStateEngine.isBiologicalEdge(person.fatherRelationshipType) }
            ?.let { byId[it] }
            ?.let { 1 + computeUpwardAncestorDepth(it, byId, visited.toMutableSet(), maxDepth) } ?: 0
        val mDepth = person.motherId?.trim()?.takeIf { it.isNotEmpty() && it != person.id && it !in visited && BloodlineStateEngine.isBiologicalEdge(person.motherRelationshipType) }
            ?.let { byId[it] }
            ?.let { 1 + computeUpwardAncestorDepth(it, byId, visited.toMutableSet(), maxDepth) } ?: 0
        return maxOf(fDepth, mDepth).coerceAtMost(maxDepth)
    }

    /**
     * Counts the total number of distinct biological ancestors within 4 upward generations of [person].
     */
    fun countUpwardAncestorsWithin4Degrees(person: Person, byId: Map<String, Person>): Int {
        val visited = mutableSetOf(person.id)
        val ancestors = mutableSetOf<String>()
        var frontier = listOf(person)
        for (deg in 1..4) {
            val next = mutableListOf<Person>()
            for (curr in frontier) {
                curr.fatherId?.trim()?.takeIf { it.isNotEmpty() && BloodlineStateEngine.isBiologicalEdge(curr.fatherRelationshipType) }
                    ?.let { byId[it] }?.let {
                        if (visited.add(it.id) && ancestors.add(it.id)) next.add(it)
                    }
                curr.motherId?.trim()?.takeIf { it.isNotEmpty() && BloodlineStateEngine.isBiologicalEdge(curr.motherRelationshipType) }
                    ?.let { byId[it] }?.let {
                        if (visited.add(it.id) && ancestors.add(it.id)) next.add(it)
                    }
            }
            frontier = next
            if (frontier.isEmpty()) break
        }
        return ancestors.size
    }

    /**
     * Selects the best default focal member for an upward Ancestor Pedigree or Fan Chart
     * (preferring the deepest-generation descendant with the richest upward ancestor tree
     * rather than a 0-parent root founder).
     */
    fun findBestPedigreeFocalMember(persons: List<Person>): Person? {
        if (persons.isEmpty()) return null
        val byId = persons.associateBy { it.id }
        return persons.maxWithOrNull(
            compareBy<Person> { computeUpwardAncestorDepth(it, byId) }
                .thenBy { countUpwardAncestorsWithin4Degrees(it, byId) }
        )
    }
}

