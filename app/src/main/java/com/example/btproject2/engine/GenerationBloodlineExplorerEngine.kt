package com.example.btproject2.engine

import com.example.btproject2.models.Person
import com.example.btproject2.models.TraceResult
import java.util.ArrayDeque
import java.util.Locale

/**
 * Pure-Kotlin Generation-by-Generation Biological Bloodline Explorer Engine.
 *
 * Implements Philippine Civil Code Articles 963-966 cumulative generation scoping while
 * delegating every single blood percentage, degree, and legal prohibition directly to
 * [BloodlineTracer] and [BloodlineStateEngine] (zero duplicated bloodline math).
 *
 * Core guarantees:
 * 1. Downward (`DESCENDANTS`): Shows & lights all biological descendants up to `genDepth`
 *    (children, grandchildren, great-grandchildren, etc.), keeping the starting member's
 *    spouse softly dimmed beside `♥` as co-parent while hiding all 0%-blood descendant spouses.
 * 2. Upward (`ASCENDANTS`):
 *    - 2nd Gen: Parents (`Father ♥ Mother`) + Full/Half Siblings.
 *    - 3rd Gen: Climbs to all Grandparents (paternal & maternal) + Aunts/Uncles + 1st Cousins.
 *    - 4th Gen: Climbs to Great-Grandparents + Great-Aunts/Great-Uncles + 1st Cousins 1x Removed + 2nd Cousins.
 *    - 5th+ Gen: Extends naturally for deeper trees using the exact same biological-descendant closure rule.
 *    - Zero 0%-blood in-law spouses ever leak onto the map.
 * 3. Full Cumulative `All` Mode: Every biological blood relative visible up to the chosen generation
 *    lights up together in outward wave order (Parents & Full Siblings stay brightly lit on 3rd/4th Gen!).
 * 4. Single-Target Isolation: Focusing or tapping any relative isolates ONLY the exact biological path(s)
 *    (including dual-parent shared ancestor peaks) while dimming all other visible relatives.
 */
object GenerationBloodlineExplorerEngine {

    const val SPOUSE_SPACING_DP = 110f
    const val SIBLING_SPACING_DP = 186f
    const val MIN_UNIT_GAP_DP = 172f
    const val ROW_PITCH_Y_DP = 192f
    const val TOP_Y_DP = 96f

    enum class TraceDirection(val label: String, val arrowLabel: String) {
        DESCENDANTS("Descendants", "Descendants ↓"),
        ASCENDANTS("Ascendants", "Ascendants ↑")
    }

    enum class RolePillTone {
        ACCENT, // Anchor ("START") or focused Target
        GOLD,   // Newly unlocked generation relative in All mode
        MALE,   // Active/dimmed male relative
        FEMALE  // Active/dimmed female relative
    }

    data class DirectionAvailability(
        val hasDescendants: Boolean,
        val hasAscendants: Boolean,
        val maxDownDepth: Int,
        val maxUpDepth: Int,
        val descendantsByRelGen: Map<Int, List<String>>,
        val ancestorsByRelGen: Map<Int, List<String>>,
        val totalDescendantsCount: Int,
        val totalDirectAncestorsCount: Int,
        val directMaxUpDepth: Int = maxUpDepth
    ) {
        val hasBothDirections: Boolean get() = hasDescendants && hasAscendants
    }

    data class GenDepthOption(
        val depth: Int,
        val title: String,
        val subtitle: String,
        val cumulativeCount: Int
    )

    data class GenerationGraphNode(
        val person: Person,
        val treeGen: Int,
        val x: Float,
        val y: Float,
        val rolePillText: String,
        val rolePillTone: RolePillTone,
        val isAnchor: Boolean,
        val isFocusedTarget: Boolean,
        val isActive: Boolean,
        val isNewlyUnlocked: Boolean,
        val isCoParentSpouse: Boolean,
        val isVerifiedConsanguineousBirth: Boolean = false,
        val prohibitedBadgeText: String? = null,
        val brokenLinkTag: String? = null
    )

    data class GenerationCoupleBar(
        val leftId: String,
        val rightId: String,
        val isActive: Boolean
    )

    data class GenerationConsangUnion(
        val childId: String,
        val closeParentId: String,
        val farParentId: String,
        val isSameGenParents: Boolean,
        val isActive: Boolean,
        val badgeLabel: String,
        val isPedigreeCollapse: Boolean = (badgeLabel == "PEDIGREE COLLAPSE")
    )

    data class GenerationBaseEdge(
        val parentIds: List<String>,
        val childId: String,
        val isActive: Boolean
    )

    data class GenerationAnimatedEdge(
        val uId: String,
        val vId: String,
        val partnerToLightId: String?,
        val stepIndex: Int,
        val totalStages: Int,
        val isDownward: Boolean,
        val useCoupleCenter: Boolean,
        val isConsanguineousEdge: Boolean = false
    )

    data class GenerationFocusItem(
        val person: Person,
        val traceResult: TraceResult,
        val summary: RelationshipExplainer.NaturalRelationshipSummary,
        val isNewlyUnlocked: Boolean
    )

    data class MemberPickerGroup(
        val title: String,
        val genTag: String,
        val treeGen: Int,
        val members: List<Person>
    )

    data class FocusPickerGroup(
        val title: String,
        val degreeTag: String,
        val items: List<GenerationFocusItem>
    )

    data class GenerationExplorerState(
        val anchor: Person,
        val anchorTreeGen: Int,
        val direction: TraceDirection,
        val availability: DirectionAvailability,
        val selectedGenDepth: Int,
        val availableGenOptions: List<GenDepthOption>,
        val focusedTargetId: String?, // null means "ALL"
        val focusedTraceResult: TraceResult?,
        val focusedSummary: RelationshipExplainer.NaturalRelationshipSummary?,
        val visibleIds: Set<String>,
        val allBloodIds: List<String>,
        val newlyUnlockedIds: Set<String>,
        val activeNodeIds: Set<String>,
        val nodes: List<GenerationGraphNode>,
        val nodesById: Map<String, GenerationGraphNode>,
        val visibleTreeGens: List<Int>,
        val coupleBars: List<GenerationCoupleBar>,
        val baseEdges: List<GenerationBaseEdge>,
        val animatedEdges: List<GenerationAnimatedEdge>,
        val focusItems: List<GenerationFocusItem>,
        val treeGenById: Map<String, Int>,
        val secondGenHint: String?,
        val consanguineousUnions: List<GenerationConsangUnion> = emptyList(),
        val brokenLinkWarnings: List<String> = emptyList(),
        val brokenLinkTagByNodeId: Map<String, String> = emptyMap()
    )

    private val sharedTracer = BloodlineTracer()

    fun getBioParentIds(
        personId: String,
        snapshot: BloodlineStateEngine.BloodlineGraphSnapshot
    ): List<String> {
        val node = snapshot.nodeById[personId] ?: return emptyList()
        val result = ArrayList<String>(2)
        if (node.hasBioFather && node.fatherId != null && snapshot.nodeById.containsKey(node.fatherId)) {
            result.add(node.fatherId)
        }
        if (node.hasBioMother && node.motherId != null && snapshot.nodeById.containsKey(node.motherId) &&
            node.motherId != node.fatherId
        ) {
            result.add(node.motherId)
        }
        return result
    }

    fun getBioChildIds(
        personId: String,
        snapshot: BloodlineStateEngine.BloodlineGraphSnapshot
    ): List<String> = snapshot.bioChildrenByParentId[personId].orEmpty()
        .filter { snapshot.nodeById.containsKey(it) }

    fun getPrimaryVisibleSpouseId(
        personId: String,
        visibleIds: Set<String>,
        treeGenById: Map<String, Int>,
        snapshot: BloodlineStateEngine.BloodlineGraphSnapshot
    ): String? {
        val myGen = treeGenById[personId] ?: return null
        val p = snapshot.personById[personId] ?: return null
        val preferred = snapshot.resolveId(p.spouseId)
        if (preferred != null && preferred != personId && visibleIds.contains(preferred) && treeGenById[preferred] == myGen) {
            return preferred
        }
        // Fallback: ONLY explicitly recorded spouses currently visible on the same generation row.
        // NEVER infer a married ♥ heart between unmarried biological co-parents!
        val candidates = snapshot.spousesById[personId].orEmpty()
        for (spId in candidates) {
            if (spId != personId && visibleIds.contains(spId) && treeGenById[spId] == myGen) {
                return spId
            }
        }
        return null
    }

    fun getDirectionAvailability(
        anchorId: String,
        snapshot: BloodlineStateEngine.BloodlineGraphSnapshot,
        treeGenById: Map<String, Int>? = null
    ): DirectionAvailability {
        val resolved = snapshot.resolveId(anchorId) ?: anchorId

        // Downward BFS by relative generation (1 = anchor, 2 = children, 3 = grandchildren...)
        val descByRel = LinkedHashMap<Int, MutableList<String>>()
        descByRel[1] = mutableListOf(resolved)
        val seenDown = HashSet<String>().apply { add(resolved) }
        val qDown = ArrayDeque<Pair<String, Int>>().apply { add(resolved to 1) }
        while (qDown.isNotEmpty()) {
            val (cur, rel) = qDown.removeFirst()
            if (rel >= BloodlineStateEngine.MAX_GENERATION_DEPTH) continue
            for (childId in getBioChildIds(cur, snapshot)) {
                if (seenDown.add(childId)) {
                    val nr = rel + 1
                    descByRel.getOrPut(nr) { mutableListOf() }.add(childId)
                    qDown.add(childId to nr)
                }
            }
        }

        // Upward BFS by relative generation (1 = anchor, 2 = parents, 3 = grandparents...)
        val ancByRel = LinkedHashMap<Int, MutableList<String>>()
        ancByRel[1] = mutableListOf(resolved)
        val seenUp = HashSet<String>().apply { add(resolved) }
        val qUp = ArrayDeque<Pair<String, Int>>().apply { add(resolved to 1) }
        while (qUp.isNotEmpty()) {
            val (cur, rel) = qUp.removeFirst()
            if (rel >= BloodlineStateEngine.MAX_GENERATION_DEPTH) continue
            for (parentId in getBioParentIds(cur, snapshot)) {
                if (seenUp.add(parentId)) {
                    val nr = rel + 1
                    ancByRel.getOrPut(nr) { mutableListOf() }.add(parentId)
                    qUp.add(parentId to nr)
                }
            }
        }

        val maxDown = descByRel.keys.maxOrNull() ?: 1
        val directMaxUp = ancByRel.keys.maxOrNull() ?: 1

        // Collateral sibling-line depth (Art. 966): when anchor's siblings/half-siblings have
        // younger blood descendants (nephews/nieces at 3rd degree, grandnephews/grandnieces at 4th degree),
        // extend upward explorer depth so members whose parents are founding elders (like Nozel) unlock
        // 3rd Gen and 4th Gen tabs cleanly without leaking any 0%-blood in-laws.
        var maxCollateralSteps = 0
        val immediateParentIds = ancByRel[2].orEmpty().toSet()
        if (immediateParentIds.isNotEmpty()) {
            val anchorGen = treeGenById?.get(resolved)
            val immediateChildren = LinkedHashSet<String>()
            for (pid in immediateParentIds) {
                immediateChildren.addAll(getBioChildIds(pid, snapshot))
            }
            val siblingSeeds = immediateChildren.filter { it != resolved }
            val seenCollat = HashSet<String>().apply {
                add(resolved)
                addAll(immediateParentIds)
                addAll(siblingSeeds)
            }
            val qCollat = ArrayDeque<Pair<String, Int>>()
            for (sib in siblingSeeds) {
                qCollat.add(sib to 0)
            }
            while (qCollat.isNotEmpty()) {
                val (cur, hop) = qCollat.removeFirst()
                if (directMaxUp + hop >= BloodlineStateEngine.MAX_GENERATION_DEPTH) continue
                for (childId in getBioChildIds(cur, snapshot)) {
                    if (childId == resolved || childId in immediateChildren) continue
                    if (seenCollat.add(childId)) {
                        val nextHop = hop + 1
                        val relStep = if (anchorGen != null) {
                            val cGen = treeGenById[childId]
                            if (cGen != null && cGen > anchorGen) (cGen - anchorGen) else 0
                        } else {
                            nextHop
                        }
                        if (relStep > maxCollateralSteps) {
                            maxCollateralSteps = relStep
                        }
                        qCollat.add(childId to nextHop)
                    }
                }
            }
        }

        val maxUp = minOf(BloodlineStateEngine.MAX_GENERATION_DEPTH, directMaxUp + maxCollateralSteps)
        val totalDesc = descByRel.filterKeys { it > 1 }.values.sumOf { it.size }
        val totalAnc = ancByRel.filterKeys { it > 1 }.values.sumOf { it.size }

        return DirectionAvailability(
            hasDescendants = maxDown >= 2,
            hasAscendants = maxUp >= 2,
            maxDownDepth = maxDown,
            maxUpDepth = maxUp,
            descendantsByRelGen = descByRel,
            ancestorsByRelGen = ancByRel,
            totalDescendantsCount = totalDesc,
            totalDirectAncestorsCount = totalAnc,
            directMaxUpDepth = directMaxUp
        )
    }

    /**
     * Exact Philippine Civil Code Art. 966 Upward Bloodline Closure up to `depth`.
     *
     * Climbs `2..min(depth, directMaxUpDepth)` ancestor levels from `anchorId`, then collects ALL
     * biological descendants of every reached ancestor down to `anchorTreeGen`. When `depth` extends
     * beyond the highest recorded direct ancestor (`depth > directMaxUpDepth`), also descends sibling
     * and half-sibling lines to unlock collateral blood relatives (nephews/nieces at 3rd degree,
     * grandnephews/grandnieces at 4th degree) while keeping ZERO 0%-blood in-law spouses on the map.
     */
    fun getUpwardBloodlineUpToDepth(
        anchorId: String,
        depth: Int,
        availability: DirectionAvailability,
        treeGenById: Map<String, Int>,
        snapshot: BloodlineStateEngine.BloodlineGraphSnapshot
    ): Set<String> {
        val anchorGen = treeGenById[anchorId] ?: 1
        val visible = LinkedHashSet<String>()
        visible.add(anchorId)

        val directMaxUp = availability.directMaxUpDepth
        val climbMax = minOf(depth, directMaxUp)
        val reachedAncestors = ArrayList<String>()
        for (r in 2..climbMax) {
            val ancList = availability.ancestorsByRelGen[r].orEmpty()
            for (aid in ancList) {
                visible.add(aid)
                reachedAncestors.add(aid)
            }
        }

        // Collect all biological descendants of every reached ancestor, capped at anchor's generation
        // — EXCEPT direct biological children of reached immediate parents (half-siblings, including
        // pedigree-collapse half-siblings like Miguel Gen 4 for Pedro Gen 2!) are ALWAYS kept visible!
        val immediateParentIds = availability.ancestorsByRelGen[2].orEmpty().toSet()
        for (aid in reachedAncestors) {
            val q = ArrayDeque<String>()
            val seen = HashSet<String>()
            q.add(aid)
            seen.add(aid)
            while (q.isNotEmpty()) {
                val cur = q.removeFirst()
                val isImmediateParent = cur in immediateParentIds
                for (childId in getBioChildIds(cur, snapshot)) {
                    if (seen.add(childId)) {
                        val childGen = treeGenById[childId] ?: Int.MAX_VALUE
                        if (childGen <= anchorGen) {
                            visible.add(childId)
                            q.add(childId)
                        } else if (isImmediateParent) {
                            visible.add(childId)
                        }
                    }
                }
            }
        }

        // When depth steps beyond recorded direct ancestors (e.g., Gen 2 child of Gen 1 founders tapping
        // 3rd Gen / 4th Gen), unlock collateral descendants of siblings/half-siblings down to anchorGen + extraSteps!
        if (depth > directMaxUp && immediateParentIds.isNotEmpty()) {
            val maxCollateralGen = anchorGen + (depth - directMaxUp)
            val siblingSeeds = LinkedHashSet<String>()
            for (pid in immediateParentIds) {
                for (sibId in getBioChildIds(pid, snapshot)) {
                    if (sibId != anchorId) {
                        siblingSeeds.add(sibId)
                    }
                }
            }
            val qCollat = ArrayDeque<String>()
            val seenCollat = HashSet<String>().apply {
                add(anchorId)
                addAll(immediateParentIds)
            }
            for (sib in siblingSeeds) {
                if (seenCollat.add(sib)) {
                    visible.add(sib)
                    qCollat.add(sib)
                }
            }
            while (qCollat.isNotEmpty()) {
                val cur = qCollat.removeFirst()
                for (childId in getBioChildIds(cur, snapshot)) {
                    if (childId == anchorId) continue
                    val childGen = treeGenById[childId] ?: Int.MAX_VALUE
                    if (childGen <= maxCollateralGen && seenCollat.add(childId)) {
                        visible.add(childId)
                        qCollat.add(childId)
                    }
                }
            }
        }
        return visible
    }

    /**
     * Computes a deterministic, branch-coherent left-to-right ordering of all family members so
     * siblings stay grouped under their parents and zero branch connectors cross in real Firestore trees.
     */
    fun computeCanonicalBranchOrder(
        persons: List<Person>,
        treeGenById: Map<String, Int>,
        snapshot: BloodlineStateEngine.BloodlineGraphSnapshot
    ): Map<String, Int> {
        val orderMap = HashMap<String, Int>(persons.size)
        var counter = 0
        val visited = HashSet<String>()

        val sortedRoots = persons
            .filter { getBioParentIds(it.id, snapshot).isEmpty() }
            .sortedWith(
                compareBy<Person>(
                    { treeGenById[it.id] ?: Int.MAX_VALUE },
                    { -(snapshot.bioChildrenByParentId[it.id]?.size ?: 0) },
                    { it.firstName.lowercase(Locale.ROOT) },
                    { it.id }
                )
            )

        fun dfs(id: String) {
            if (!visited.add(id)) return
            orderMap[id] = counter++
            val p = snapshot.personById[id]
            val sp = snapshot.resolveId(p?.spouseId)
                ?: snapshot.spousesById[id]?.firstOrNull { !visited.contains(it) && treeGenById[it] == treeGenById[id] }
            if (sp != null && sp != id && treeGenById[sp] == treeGenById[id] && visited.add(sp)) {
                orderMap[sp] = counter++
            }
            val kids = LinkedHashSet<String>()
            kids.addAll(getBioChildIds(id, snapshot))
            if (sp != null) kids.addAll(getBioChildIds(sp, snapshot))
            val sortedKids = kids.sortedWith(
                compareBy<String>(
                    { kidId ->
                        // Exit-Port Child Grouping: Left-parent solo kids strictly LEFT, shared ♥ couple kids CENTER,
                        // Right-parent solo kids strictly RIGHT — eliminates half-sibling X-crossings before drawing!
                        if (sp == null) 1
                        else {
                            val parents = getBioParentIds(kidId, snapshot)
                            val hasLeft = parents.contains(id)
                            val hasRight = parents.contains(sp)
                            when {
                                hasLeft && !hasRight -> 0
                                hasLeft && hasRight -> 1
                                !hasLeft && hasRight -> 2
                                else -> 1
                            }
                        }
                    },
                    { snapshot.personById[it]?.birthOrder ?: Int.MAX_VALUE },
                    { FamilyLinkValidator.extractYear(snapshot.personById[it]?.birthDate ?: "") ?: Int.MAX_VALUE },
                    { snapshot.personById[it]?.firstName?.lowercase(Locale.ROOT) ?: it },
                    { it }
                )
            )
            val myGen = treeGenById[id] ?: 1
            for (kid in sortedKids) {
                // Closest-Generation Biological Parent Order Rule: if a cross-gen child has another
                // biological parent on a closer (deeper) generation row, defer so the child orders
                // cleanly beneath their closer biological parent (e.g., Select beneath Pichi!).
                val kidParents = getBioParentIds(kid, snapshot)
                val otherParent = kidParents.firstOrNull { it != id && it != sp }
                val otherGen = otherParent?.let { treeGenById[it] }
                val kidGen = treeGenById[kid] ?: Int.MAX_VALUE
                if (otherGen != null && otherGen > myGen && otherGen < kidGen) {
                    continue
                }
                dfs(kid)
            }
        }

        for (root in sortedRoots) {
            dfs(root.id)
        }
        // Catch any remaining members (e.g., cycles or disconnected islands)
        for (p in persons.sortedWith(compareBy({ treeGenById[it.id] ?: Int.MAX_VALUE }, { it.firstName.lowercase(Locale.ROOT) }))) {
            dfs(p.id)
        }
        return orderMap
    }

    /**
     * Builds the complete, ready-to-render [GenerationExplorerState] for `TraceActivity`
     * and `GenerationBloodlineCanvasView`.
     */
    fun buildState(
        persons: List<Person>,
        anchorId: String,
        requestedDirection: TraceDirection? = null,
        requestedGenDepth: Int? = null,
        requestedFocusTargetId: String? = null,
        tracer: BloodlineTracer = sharedTracer
    ): GenerationExplorerState? {
        if (persons.isEmpty()) return null
        val personMap = persons.associateBy { it.id }
        val snapshot = BloodlineStateEngine.BloodlineGraphSnapshot.fromPersonMap(personMap)
        val resolvedAnchorId = snapshot.resolveId(anchorId) ?: persons.first().id
        val anchor = snapshot.personById[resolvedAnchorId] ?: return null

        val treeGenById = GenerationHierarchyEngine.computeGenerations1Based(snapshot.personById.values.toList())
        val anchorTreeGen = treeGenById[resolvedAnchorId] ?: 1
        val avail = getDirectionAvailability(resolvedAnchorId, snapshot, treeGenById)

        // Resolve valid direction (auto-fallback if requested direction has no relatives)
        val direction = when {
            requestedDirection == TraceDirection.DESCENDANTS && avail.hasDescendants -> TraceDirection.DESCENDANTS
            requestedDirection == TraceDirection.ASCENDANTS && avail.hasAscendants -> TraceDirection.ASCENDANTS
            avail.hasDescendants -> TraceDirection.DESCENDANTS
            avail.hasAscendants -> TraceDirection.ASCENDANTS
            else -> TraceDirection.DESCENDANTS
        }

        val maxDepth = if (direction == TraceDirection.DESCENDANTS) avail.maxDownDepth else avail.maxUpDepth
        val minDepth = minOf(2, maxDepth)
        // For huge 5+ gen trees, default initially to 3rd Gen (or 4th Gen for <= 4 gen trees) so the active
        // tile is immediately visible and the initial map opens cleanly without overwhelming the viewport.
        val smartDefaultDepth = if (maxDepth >= 5) 3 else minOf(4, maxDepth)
        val selectedGenDepth = (requestedGenDepth ?: smartDefaultDepth).coerceIn(minDepth, maxDepth)

        // Build generation depth selector options (2nd Gen, 3rd Gen, 4th Gen, ...)
        val genOptions = if (maxDepth >= 2) {
            (2..maxDepth).map { d ->
                val count = if (direction == TraceDirection.DESCENDANTS) {
                    (2..d).sumOf { r -> avail.descendantsByRelGen[r]?.size ?: 0 }
                } else {
                    getUpwardBloodlineUpToDepth(resolvedAnchorId, d, avail, treeGenById, snapshot).size - 1
                }
                val sub = if (direction == TraceDirection.DESCENDANTS) {
                    if (d == 2) "$count ${if (count == 1) "Child" else "Children"}"
                    else "$count ${if (count == 1) "Descendant" else "Descendants"}"
                } else {
                    "$count Blood ${if (count == 1) "Relative" else "Relatives"}"
                }
                GenDepthOption(
                    depth = d,
                    title = "${RelationshipExplainer.formatOrdinal(d)} Gen",
                    subtitle = sub,
                    cumulativeCount = count
                )
            }
        } else {
            emptyList()
        }

        // Compute visible IDs, allBloodIds, newlyUnlockedIds, and co-parent spouse (if Downward)
        val visibleIds = LinkedHashSet<String>()
        val newlyUnlockedSet = LinkedHashSet<String>()
        var anchorCoParentSpouseId: String? = null

        if (direction == TraceDirection.DESCENDANTS) {
            for (r in 1..selectedGenDepth) {
                avail.descendantsByRelGen[r].orEmpty().forEach { visibleIds.add(it) }
            }
            // Show Anchor's spouse/co-parent softly dimmed beside ♥ if recorded (matches FamilyTreeView!)
            val spCandidate = snapshot.resolveId(anchor.spouseId)
                ?: getBioChildIds(resolvedAnchorId, snapshot)
                    .asSequence()
                    .flatMap { getBioParentIds(it, snapshot).asSequence() }
                    .firstOrNull { it != resolvedAnchorId && treeGenById[it] == anchorTreeGen }
            if (spCandidate != null && spCandidate != resolvedAnchorId &&
                snapshot.nodeById.containsKey(spCandidate) && treeGenById[spCandidate] == anchorTreeGen
            ) {
                visibleIds.add(spCandidate)
                anchorCoParentSpouseId = spCandidate
            }
            avail.descendantsByRelGen[selectedGenDepth].orEmpty()
                .filter { it != resolvedAnchorId }
                .forEach { newlyUnlockedSet.add(it) }
        } else {
            visibleIds.addAll(getUpwardBloodlineUpToDepth(resolvedAnchorId, selectedGenDepth, avail, treeGenById, snapshot))
            val prevIds = if (selectedGenDepth > 2) {
                getUpwardBloodlineUpToDepth(resolvedAnchorId, selectedGenDepth - 1, avail, treeGenById, snapshot)
            } else {
                setOf(resolvedAnchorId)
            }
            visibleIds.forEach { id ->
                if (id != resolvedAnchorId && !prevIds.contains(id)) {
                    newlyUnlockedSet.add(id)
                }
            }
        }

        // Trace every visible relative against Anchor using authoritative BloodlineTracer!
        val traceById = HashMap<String, TraceResult>()
        val summaryById = HashMap<String, RelationshipExplainer.NaturalRelationshipSummary>()
        for (id in visibleIds) {
            if (id == resolvedAnchorId) continue
            val tr = tracer.trace(resolvedAnchorId, id, snapshot.personById, prebuiltSnapshot = snapshot)
            traceById[id] = tr
            summaryById[id] = RelationshipExplainer.buildNaturalSummary(tr, treeGenById)
        }

        // All biological blood relatives visible up to selectedGenDepth (sorted by shortest degree first for wave flow!)
        val allBloodIds = visibleIds
            .filter { id ->
                id != resolvedAnchorId &&
                    id != anchorCoParentSpouseId &&
                    (traceById[id]?.isBiologicalBloodRelated == true)
            }
            .sortedWith(
                compareBy<String>(
                    { traceById[it]?.degreeOfConsanguinity ?: Int.MAX_VALUE },
                    { treeGenById[it] ?: Int.MAX_VALUE },
                    { snapshot.personById[it]?.firstName?.lowercase(Locale.ROOT) ?: it }
                )
            )

        // Resolve valid single focus target (null == "ALL")
        val resolvedFocusId = requestedFocusTargetId
            ?.let { snapshot.resolveId(it) ?: it }
            ?.takeIf { it != resolvedAnchorId && visibleIds.contains(it) && traceById[it]?.isBiologicalBloodRelated == true }

        val focusedTrace = resolvedFocusId?.let { traceById[it] }
        val focusedSummary = resolvedFocusId?.let { summaryById[it] }

        // Build all active directed biological paths (preserving ALL visible compound routes for Pedigree Collapse!)
        val activePaths = ArrayList<List<String>>()
        if (resolvedFocusId == null) {
            for (tid in allBloodIds) {
                val tr = traceById[tid] ?: continue
                activePaths.addAll(extractShortestNodePaths(resolvedAnchorId, tid, tr, snapshot, visibleIds))
            }
        } else if (focusedTrace != null) {
            activePaths.addAll(extractShortestNodePaths(resolvedAnchorId, resolvedFocusId, focusedTrace, snapshot, visibleIds))
        }

        // Compute activeNodeIds + minimum wave stepIndex per directed edge!
        val activeNodeIds = LinkedHashSet<String>()
        activeNodeIds.add(resolvedAnchorId)
        val activeDirectedEdges = LinkedHashMap<Pair<String, String>, Int>()
        for (path in activePaths) {
            for (id in path) activeNodeIds.add(id)
            for (i in 0 until path.lastIndex) {
                val key = path[i] to path[i + 1]
                val prevStep = activeDirectedEdges[key]
                if (prevStep == null || i < prevStep) {
                    activeDirectedEdges[key] = i
                }
            }
        }
        val hasHighlight = activeDirectedEdges.isNotEmpty()

        // Layout visible nodes in FamilyTreeView-identical row geometry (zero overlaps, co-parent proximity, bottom-up centered)
        val canonicalOrder = computeCanonicalBranchOrder(snapshot.personById.values.toList(), treeGenById, snapshot)
        val rowsByGen = TreeMapIntList()
        for (id in visibleIds) {
            val g = treeGenById[id] ?: 1
            rowsByGen.getOrPut(g) { mutableListOf() }.add(id)
        }
        val visibleTreeGens = rowsByGen.keys.sorted()
        for (g in visibleTreeGens) {
            rowsByGen[g]?.sortBy { canonicalOrder[it] ?: Int.MAX_VALUE }
        }

        // Precompute visible biological children per visible parent for co-parent proximity & barycenter ordering
        val visChildrenByParent = HashMap<String, List<String>>(visibleIds.size)
        for (id in visibleIds) {
            val kids = getBioChildIds(id, snapshot).filter { visibleIds.contains(it) }
            if (kids.isNotEmpty()) visChildrenByParent[id] = kids
        }

        val posX = HashMap<String, Float>()
        val posY = HashMap<String, Float>()
        val rowRankById = HashMap<String, Int>(visibleIds.size)
        val maxRowCount = visibleTreeGens.maxOfOrNull { rowsByGen[it]?.size ?: 1 } ?: 1
        val worldW = maxOf(560f, maxRowCount * 186f + 220f)

        visibleTreeGens.forEachIndexed { rowIdx, g ->
            val y = TOP_Y_DP + rowIdx * ROW_PITCH_Y_DP
            val raw = rowsByGen[g].orEmpty()

            // Step A: Group explicitly married visible spouses on this row into atomic units (never split ♥ couples!)
            val rowUnits = ArrayList<MutableList<String>>(raw.size)
            val placed = HashSet<String>()
            for (id in raw) {
                if (!placed.add(id)) continue
                val sp = getPrimaryVisibleSpouseId(id, visibleIds, treeGenById, snapshot)
                if (sp != null && raw.contains(sp) && placed.add(sp)) {
                    rowUnits.add(mutableListOf(id, sp))
                } else {
                    rowUnits.add(mutableListOf(id))
                }
            }

            // Step B: Parent-Order Barycenter Sort on child rows (rowIdx > 0) so every child unit sits
            // in the exact left-to-right order of its visible biological parents on upper rows!
            if (rowIdx > 0 && rowUnits.size > 1) {
                rowUnits.sortWith(
                    compareBy<MutableList<String>>(
                        { u ->
                            val ranks = u.flatMap { uid ->
                                getBioParentIds(uid, snapshot)
                                    .filter { visibleIds.contains(it) }
                                    .mapNotNull { rowRankById[it] }
                            }
                            if (ranks.isNotEmpty()) ranks.average() else Double.MAX_VALUE
                        },
                        { u -> u.minOfOrNull { canonicalOrder[it] ?: Int.MAX_VALUE } ?: Int.MAX_VALUE }
                    )
                )
            }

            // Step C: Same-Row Unmarried/Prohibited Co-Parent Adjacency — pull co-parents who share a visible
            // child (e.g., Grace + Juan -> Nozel; Tomas + Luna -> Darius) immediately side-by-side so no
            // unrelated sibling (like Carmella) is ever trapped between them and zero parent trunks cross!
            if (rowUnits.size > 1) {
                val movedIds = HashSet<String>()
                var changed = true
                var passGuard = 0
                while (changed && passGuard < rowUnits.size * 2) {
                    changed = false
                    passGuard++
                    outer@ for (i in rowUnits.indices) {
                        val uA = rowUnits[i]
                        if (uA.size != 1) continue // Only move single-person units (never disturb married ♥ couples)
                        val idA = uA.first()
                        if (idA in movedIds) continue
                        val kidsA = visChildrenByParent[idA].orEmpty()
                        if (kidsA.isEmpty()) continue
                        // Find another unit on this same row that shares at least one visible biological child with idA
                        var partnerUnitIdx = -1
                        var partnerMemberId: String? = null
                        var bestSharedCount = 0
                        for (j in rowUnits.indices) {
                            if (j == i) continue
                            for (mId in rowUnits[j]) {
                                val sharedCount = kidsA.count { kid ->
                                    getBioParentIds(kid, snapshot).contains(mId)
                                }
                                if (sharedCount > bestSharedCount) {
                                    bestSharedCount = sharedCount
                                    partnerUnitIdx = j
                                    partnerMemberId = mId
                                }
                            }
                        }
                        if (partnerUnitIdx < 0 || partnerMemberId == null) continue
                        val partnerKidsCount = visChildrenByParent[partnerMemberId].orEmpty().size
                        val isAlreadyAdjacent = kotlin.math.abs(i - partnerUnitIdx) == 1
                        val partnerUnit = rowUnits[partnerUnitIdx]
                        // Decide preferred side of partnerUnit:
                        // - If partnerUnit is a married couple [L, R], attach on partnerMemberId's outer edge (LEFT if L, RIGHT if R)
                        // - If idA is a root/unmarried co-parent with fewer kids than partner (e.g., Grace beside Juan),
                        //   place LEFT of partner (1-to-1 parity with Interactive Tree: Grace — Juan ♥ Maria)!
                        // - If both are siblings on a child row (e.g., Tomas & Luna), pull the later one adjacent on RIGHT of the earlier one!
                        val preferLeftOfPartner = when {
                            partnerUnit.size == 2 -> partnerUnit.first() == partnerMemberId
                            rowIdx == 0 && kidsA.size < partnerKidsCount -> true
                            rowIdx == 0 && kidsA.size == partnerKidsCount -> i < partnerUnitIdx
                            else -> i < partnerUnitIdx
                        }
                        val desiredAdj = if (preferLeftOfPartner) partnerUnitIdx - 1 else partnerUnitIdx + 1
                        if (isAlreadyAdjacent && ((preferLeftOfPartner && i == partnerUnitIdx - 1) || (!preferLeftOfPartner && i == partnerUnitIdx + 1))) {
                            movedIds.add(idA)
                            continue
                        }
                        // Only move idA if idA has fewer or equal children than partner (keep the main trunk anchored!)
                        if (kidsA.size <= partnerKidsCount) {
                            val removed = rowUnits.removeAt(i)
                            val newPartnerIdx = rowUnits.indexOf(partnerUnit)
                            val insertIdx = if (preferLeftOfPartner) newPartnerIdx else newPartnerIdx + 1
                            rowUnits.add(insertIdx.coerceIn(0, rowUnits.size), removed)
                            movedIds.add(idA)
                            changed = true
                            break@outer
                        }
                    }
                }
            }

            val ordered = ArrayList<String>(raw.size)
            for (u in rowUnits) ordered.addAll(u)
            ordered.forEachIndexed { idx, id -> rowRankById[id] = idx }

            var curX = 0f
            val rawXs = HashMap<String, Float>(ordered.size)
            ordered.forEachIndexed { idx, id ->
                if (idx > 0) {
                    val prevId = ordered[idx - 1]
                    val isCouple = getPrimaryVisibleSpouseId(prevId, visibleIds, treeGenById, snapshot) == id ||
                        getPrimaryVisibleSpouseId(id, visibleIds, treeGenById, snapshot) == prevId
                    curX += if (isCouple) SPOUSE_SPACING_DP else SIBLING_SPACING_DP
                }
                rawXs[id] = curX
            }
            val shift = (worldW - curX) / 2f
            for (id in ordered) {
                posX[id] = (rawXs[id] ?: 0f) + shift
                posY[id] = y
            }
        }

        // Bottom-up parent-couple centering directly over their visible children (preserving order + min gap
        // AND keeping adjacent sole-child co-parents like Grace beside Juan or Luna beside Tomas within crisp ══ reach!)
        for (rowIdx in (visibleTreeGens.size - 2) downTo 0) {
            val g = visibleTreeGens[rowIdx]
            val rowIds = visibleIds.filter { (treeGenById[it] ?: 1) == g }.sortedBy { posX[it] ?: 0f }
            val units = ArrayList<List<String>>()
            val seen = HashSet<String>()
            for (id in rowIds) {
                if (!seen.add(id)) continue
                val sp = getPrimaryVisibleSpouseId(id, visibleIds, treeGenById, snapshot)
                if (sp != null && rowIds.contains(sp) && seen.add(sp)) {
                    units.add(listOf(id, sp))
                } else {
                    units.add(listOf(id))
                }
            }

            // Compute desired centers for units with visible children
            val desiredCenters = FloatArray(units.size) { idx ->
                val u = units[idx]
                if (u.size == 2) ((posX[u[0]] ?: 0f) + (posX[u[1]] ?: 0f)) / 2f
                else (posX[u[0]] ?: 0f)
            }
            val hasKids = BooleanArray(units.size)
            units.forEachIndexed { idx, u ->
                val visKids = visibleIds.filter { kId ->
                    val parents = getBioParentIds(kId, snapshot)
                    u.any { pid -> parents.contains(pid) }
                }
                if (visKids.isNotEmpty()) {
                    desiredCenters[idx] = visKids.map { posX[it] ?: 0f }.average().toFloat()
                    hasKids[idx] = true
                }
            }

            // Keep an adjacent solo co-parent (e.g., Grace beside Juan, or Luna beside Tomas) docked cleanly
            // at SIBLING_SPACING_DP when ALL of its visible children are shared with the adjacent unit!
            for (idx in units.indices) {
                val u = units[idx]
                if (u.size != 1 || !hasKids[idx]) continue
                val uid = u.first()
                val myKids = visChildrenByParent[uid].orEmpty()
                if (myKids.isEmpty()) continue
                val rightAdj = if (idx + 1 < units.size) units[idx + 1] else null
                val leftAdj = if (idx - 1 >= 0) units[idx - 1] else null
                val sharesAllWithRight = rightAdj != null && hasKids[idx + 1] &&
                    myKids.all { k -> getBioParentIds(k, snapshot).any { it in rightAdj } } &&
                    rightAdj.flatMap { visChildrenByParent[it].orEmpty() }.distinct().size > myKids.size
                val sharesAllWithLeft = leftAdj != null && hasKids[idx - 1] &&
                    myKids.all { k -> getBioParentIds(k, snapshot).any { it in leftAdj } } &&
                    leftAdj.flatMap { visChildrenByParent[it].orEmpty() }.distinct().size > myKids.size
                if (sharesAllWithRight) {
                    val rightEdge = if (rightAdj!!.size == 2) desiredCenters[idx + 1] - SPOUSE_SPACING_DP / 2f else desiredCenters[idx + 1]
                    desiredCenters[idx] = rightEdge - SIBLING_SPACING_DP
                } else if (sharesAllWithLeft) {
                    val leftEdge = if (leftAdj!!.size == 2) desiredCenters[idx - 1] + SPOUSE_SPACING_DP / 2f else desiredCenters[idx - 1]
                    desiredCenters[idx] = leftEdge + SIBLING_SPACING_DP
                }
            }

            // Apply centers while strictly preserving unit left-to-right order (never jump past a sibling unit!)
            for (idx in units.indices) {
                val u = units[idx]
                if (hasKids[idx]) {
                    val c = desiredCenters[idx]
                    if (u.size == 2) {
                        posX[u[0]] = c - SPOUSE_SPACING_DP / 2f
                        posX[u[1]] = c + SPOUSE_SPACING_DP / 2f
                    } else {
                        posX[u[0]] = c
                    }
                }
            }
            // Enforce strict non-overlapping left-to-right gap across consecutive units
            for (uIdx in 1 until units.size) {
                val prevRight = posX[units[uIdx - 1].last()] ?: 0f
                val currLeft = posX[units[uIdx].first()] ?: 0f
                if (currLeft - prevRight < MIN_UNIT_GAP_DP) {
                    val delta = MIN_UNIT_GAP_DP - (currLeft - prevRight)
                    for (id in units[uIdx]) {
                        posX[id] = (posX[id] ?: 0f) + delta
                    }
                }
            }
        }

        // Top-down refinement ONLY for leaf/consanguineous rows (nodes with zero visible children below them)
        // so cross-gen children (e.g., Select right below Pichi) align straight beneath their closest parent
        // WITHOUT disturbing multi-child parent rows like G2 centered above G3!
        for (rowIdx in 1 until visibleTreeGens.size) {
            val g = visibleTreeGens[rowIdx]
            val rowIds = visibleIds.filter { (treeGenById[it] ?: 1) == g }.sortedBy { posX[it] ?: 0f }
            if (rowIds.isEmpty()) continue
            val units = ArrayList<List<String>>()
            val seen = HashSet<String>()
            for (id in rowIds) {
                if (!seen.add(id)) continue
                val sp = getPrimaryVisibleSpouseId(id, visibleIds, treeGenById, snapshot)
                if (sp != null && rowIds.contains(sp) && seen.add(sp)) {
                    units.add(listOf(id, sp))
                } else {
                    units.add(listOf(id))
                }
            }
            var adjustedAny = false
            for (u in units) {
                val primaryId = u.first()
                val primaryPerson = snapshot.personById[primaryId]
                val hasVisKidsBelow = visibleIds.any { kId ->
                    val parents = getBioParentIds(kId, snapshot)
                    u.any { pid -> parents.contains(pid) }
                }
                if (hasVisKidsBelow) continue
                val isActiveProhibited = primaryPerson != null &&
                    FamilyLinkValidator.isActivelyProhibitedBirth(primaryPerson, snapshot.personById, snapshot)
                val shouldSnapToClosestParent = isActiveProhibited || units.size == 1
                if (!shouldSnapToClosestParent) continue

                val visParents = getBioParentIds(primaryId, snapshot).filter { visibleIds.contains(it) }
                if (visParents.isEmpty()) continue
                val maxParentGen = visParents.maxOf { treeGenById[it] ?: 1 }
                val closestParents = visParents.filter { (treeGenById[it] ?: 1) == maxParentGen }
                val desiredCenter = closestParents.mapNotNull { posX[it] }.average().toFloat()
                if (!desiredCenter.isNaN()) {
                    val curCenter = if (u.size == 2) ((posX[u[0]] ?: 0f) + (posX[u[1]] ?: 0f)) / 2f else (posX[u[0]] ?: 0f)
                    if (kotlin.math.abs(desiredCenter - curCenter) > 4f) {
                        if (u.size == 2) {
                            posX[u[0]] = desiredCenter - SPOUSE_SPACING_DP / 2f
                            posX[u[1]] = desiredCenter + SPOUSE_SPACING_DP / 2f
                        } else {
                            posX[u[0]] = desiredCenter
                        }
                        adjustedAny = true
                    }
                }
            }
            if (adjustedAny && units.size > 1) {
                for (uIdx in 1 until units.size) {
                    val prevRight = posX[units[uIdx - 1].last()] ?: 0f
                    val currLeft = posX[units[uIdx].first()] ?: 0f
                    if (currLeft - prevRight < MIN_UNIT_GAP_DP) {
                        val delta = MIN_UNIT_GAP_DP - (currLeft - prevRight)
                        for (id in units[uIdx]) {
                            posX[id] = (posX[id] ?: 0f) + delta
                        }
                    }
                }
            }
        }

        // Build Official NSGC Consanguineous / Prohibited Unions (Double Parallel Solid Red Line ══)
        val consanguineousUnions = ArrayList<GenerationConsangUnion>()
        val consangBadgeById = HashMap<String, String>()
        val activeProhibitedIds = HashSet<String>()
        val prohibitedBadgePairCache = HashMap<String, String>()
        for (id in visibleIds) {
            val p = snapshot.personById[id] ?: continue
            val fBio = p.effectiveBiologicalFatherId()?.trim().orEmpty()
            val mBio = p.effectiveBiologicalMotherId()?.trim().orEmpty()
            if (fBio.isEmpty() || mBio.isEmpty() || FamilyLinkValidator.isSameId(fBio, mBio)) continue
            val pairKey = if (fBio.lowercase() <= mBio.lowercase()) {
                "${fBio.lowercase()}|${mBio.lowercase()}"
            } else {
                "${mBio.lowercase()}|${fBio.lowercase()}"
            }
            val badge = prohibitedBadgePairCache.getOrPut(pairKey) {
                FamilyLinkValidator.resolveProhibitedBirthBadgeLabel(p, snapshot.personById, snapshot).orEmpty()
            }.takeIf { it.isNotEmpty() } ?: continue
            activeProhibitedIds.add(id)
            consangBadgeById[id] = badge
            val visParents = getBioParentIds(id, snapshot).filter { visibleIds.contains(it) }
            if (visParents.size >= 2) {
                val p1 = visParents[0]
                val p2 = visParents[1]
                val g1 = treeGenById[p1] ?: 1
                val g2 = treeGenById[p2] ?: 1
                val sameGen = g1 == g2
                val (closeId, farId) = when {
                    g1 > g2 -> p1 to p2
                    g2 > g1 -> p2 to p1
                    (posX[p1] ?: 0f) <= (posX[p2] ?: 0f) -> p1 to p2
                    else -> p2 to p1
                }
                val isUnionHit = !hasHighlight ||
                    activeDirectedEdges.containsKey(closeId to id) ||
                    activeDirectedEdges.containsKey(farId to id) ||
                    activeDirectedEdges.containsKey(id to closeId) ||
                    activeDirectedEdges.containsKey(id to farId)
                consanguineousUnions.add(
                    GenerationConsangUnion(
                        childId = id,
                        closeParentId = closeId,
                        farParentId = farId,
                        isSameGenParents = sameGen,
                        isActive = isUnionHit,
                        badgeLabel = badge
                    )
                )
            }
        }
        val consangChildIds = consanguineousUnions.map { it.childId }.toSet()

        // Collect Broken Link Warnings & Crisp On-Node Warning Tags (Amber — zero clash with Solid Red!)
        val brokenLinkWarnings = LinkedHashSet<String>()
        val brokenLinkTagByNodeId = LinkedHashMap<String, String>()
        fun deriveShortBrokenTag(messages: List<String>): String {
            val joined = messages.joinToString(" ").lowercase(Locale.ROOT)
            return when {
                joined.contains("own father") || joined.contains("own mother") || joined.contains("own spouse") || joined.contains("self-link") -> "! Self-Link"
                joined.contains("both father and mother") -> "! Duplicate Parent"
                joined.contains("broken mother") -> "! Missing Mother"
                joined.contains("broken father") -> "! Missing Father"
                joined.contains("broken spouse") -> "! Missing Spouse"
                else -> "! Broken Link"
            }
        }
        for (id in visibleIds) {
            val msgs = snapshot.brokenLinksByNodeId[id].orEmpty()
            if (msgs.isNotEmpty()) {
                brokenLinkWarnings.addAll(msgs)
                brokenLinkTagByNodeId[id] = deriveShortBrokenTag(msgs)
            }
        }
        // Also surface any remaining broken links elsewhere in the tree so users never miss a broken branch!
        for ((nid, msgs) in snapshot.brokenLinksByNodeId) {
            if (msgs.isNotEmpty()) {
                brokenLinkWarnings.addAll(msgs)
                if (!brokenLinkTagByNodeId.containsKey(nid)) {
                    brokenLinkTagByNodeId[nid] = deriveShortBrokenTag(msgs)
                }
            }
        }

        // Build Couple Bars (♥)
        val coupleBars = ArrayList<GenerationCoupleBar>()
        val drawnCouples = HashSet<String>()
        for (id in visibleIds) {
            val sp = getPrimaryVisibleSpouseId(id, visibleIds, treeGenById, snapshot) ?: continue
            val ck = if (id < sp) "$id|$sp" else "$sp|$id"
            if (!drawnCouples.add(ck)) continue
            val leftId = if ((posX[id] ?: 0f) <= (posX[sp] ?: 0f)) id else sp
            val rightId = if (leftId == id) sp else id
            val isHit = !hasHighlight || activeNodeIds.contains(leftId) || activeNodeIds.contains(rightId)
            coupleBars.add(GenerationCoupleBar(leftId, rightId, isHit))
        }

        // Build Base Parent-Child Connectors
        val baseEdges = ArrayList<GenerationBaseEdge>()
        for (childId in visibleIds) {
            val visParents = getBioParentIds(childId, snapshot).filter { visibleIds.contains(it) }
            if (visParents.isEmpty()) continue
            val anyHit = !hasHighlight || visParents.any { pid ->
                activeDirectedEdges.containsKey(pid to childId) || activeDirectedEdges.containsKey(childId to pid)
            }
            baseEdges.add(GenerationBaseEdge(visParents, childId, anyHit))
        }

        // Build Deduplicated Animated Liquid-Copper Edges (matching Prototype v6 wave & ♥ routing!)
        val maxStepIdx = activeDirectedEdges.values.maxOrNull() ?: 0
        val totalStages = maxStepIdx + 1
        val animatedEdges = ArrayList<GenerationAnimatedEdge>()
        val renderedCoupleStems = HashSet<String>()

        for ((edgePair, stepIdx) in activeDirectedEdges.entries.sortedBy { it.value }) {
            val (uId, vId) = edgePair
            val vParents = getBioParentIds(vId, snapshot)
            val isDown = vParents.contains(uId)

            if (isDown) {
                val sp = getPrimaryVisibleSpouseId(uId, visibleIds, treeGenById, snapshot)
                val spouseIsCoParentOfChild = sp != null && vParents.contains(sp)
                val bothParentsActive = spouseIsCoParentOfChild && activeDirectedEdges.containsKey(sp to vId)
                if (bothParentsActive) {
                    val ck = "D:${if (uId < sp) "$uId+$sp" else "$sp+$uId"}->$vId"
                    if (!renderedCoupleStems.add(ck)) continue
                }
                val isConsangChild = vId in activeProhibitedIds
                animatedEdges.add(
                    GenerationAnimatedEdge(
                        uId = uId,
                        vId = vId,
                        partnerToLightId = null,
                        stepIndex = stepIdx,
                        totalStages = totalStages,
                        isDownward = true,
                        useCoupleCenter = spouseIsCoParentOfChild && !isConsangChild,
                        isConsanguineousEdge = isConsangChild
                    )
                )
            } else {
                val isConsangChild = uId in activeProhibitedIds
                val sp = getPrimaryVisibleSpouseId(vId, visibleIds, treeGenById, snapshot)
                val uParents = getBioParentIds(uId, snapshot)
                val spouseIsCoParentOfChild = !isConsangChild && sp != null && uParents.contains(sp)
                val bothUp = spouseIsCoParentOfChild && activeDirectedEdges.containsKey(uId to sp)
                if (bothUp) {
                    val ck = "U:$uId->${if (vId < sp) "$vId+$sp" else "$sp+$vId"}"
                    if (!renderedCoupleStems.add(ck)) continue
                    animatedEdges.add(
                        GenerationAnimatedEdge(
                            uId = uId,
                            vId = vId,
                            partnerToLightId = sp,
                            stepIndex = stepIdx,
                            totalStages = totalStages,
                            isDownward = false,
                            useCoupleCenter = true,
                            isConsanguineousEdge = false
                        )
                    )
                } else {
                    animatedEdges.add(
                        GenerationAnimatedEdge(
                            uId = uId,
                            vId = vId,
                            partnerToLightId = null,
                            stepIndex = stepIdx,
                            totalStages = totalStages,
                            isDownward = false,
                            useCoupleCenter = spouseIsCoParentOfChild,
                            isConsanguineousEdge = isConsangChild
                        )
                    )
                }
            }
        }

        // Build Graph Nodes with crisp floating top role pills
        val nodes = ArrayList<GenerationGraphNode>(visibleIds.size)
        val nodesById = LinkedHashMap<String, GenerationGraphNode>(visibleIds.size)
        for (id in visibleIds) {
            val p = snapshot.personById[id] ?: continue
            val isAnchor = (id == resolvedAnchorId)
            val isTarget = (id == resolvedFocusId)
            val isCoParent = (id == anchorCoParentSpouseId)
            val isHit = !hasHighlight || activeNodeIds.contains(id)
            val isNew = newlyUnlockedSet.contains(id)
            val isFemale = p.gender.equals("Female", ignoreCase = true)

            val pillText = when {
                isAnchor -> "START"
                isCoParent -> "Spouse"
                else -> summaryById[id]?.shortRoleOfTarget
                    ?.replace("Great-Grand", "Gt-Grand")
                    ?.replace("Great-", "Gt-")
                    .orEmpty()
            }
            val pillTone = when {
                isAnchor || isTarget -> RolePillTone.ACCENT
                isHit && isNew -> RolePillTone.GOLD
                isFemale -> RolePillTone.FEMALE
                else -> RolePillTone.MALE
            }

            val gNode = GenerationGraphNode(
                person = p,
                treeGen = treeGenById[id] ?: 1,
                x = posX[id] ?: 0f,
                y = posY[id] ?: 0f,
                rolePillText = pillText,
                rolePillTone = pillTone,
                isAnchor = isAnchor,
                isFocusedTarget = isTarget,
                isActive = isHit,
                isNewlyUnlocked = isNew,
                isCoParentSpouse = isCoParent,
                isVerifiedConsanguineousBirth = id in activeProhibitedIds,
                prohibitedBadgeText = consangBadgeById[id],
                brokenLinkTag = brokenLinkTagByNodeId[id]
            )
            nodes.add(gNode)
            nodesById[id] = gNode
        }

        // Build Focus Items list (all visible biological blood relatives!)
        val focusItems = allBloodIds.mapNotNull { id ->
            val p = snapshot.personById[id] ?: return@mapNotNull null
            val tr = traceById[id] ?: return@mapNotNull null
            val sm = summaryById[id] ?: return@mapNotNull null
            GenerationFocusItem(
                person = p,
                traceResult = tr,
                summary = sm,
                isNewlyUnlocked = newlyUnlockedSet.contains(id)
            )
        }

        val secondGenHint = if (direction == TraceDirection.ASCENDANTS && selectedGenDepth == 2 && avail.maxUpDepth >= 3) {
            if (avail.directMaxUpDepth >= 3) {
                "Showing parents & siblings connected through your parents. Tap 3rd Gen to climb to grandparents and include aunts, uncles, and 1st cousins."
            } else {
                "Showing parents & siblings connected through your parents. Tap 3rd Gen to follow your siblings' branches to nieces, nephews, and grandnephews."
            }
        } else null

        return GenerationExplorerState(
            anchor = anchor,
            anchorTreeGen = anchorTreeGen,
            direction = direction,
            availability = avail,
            selectedGenDepth = selectedGenDepth,
            availableGenOptions = genOptions,
            focusedTargetId = resolvedFocusId,
            focusedTraceResult = focusedTrace,
            focusedSummary = focusedSummary,
            visibleIds = visibleIds,
            allBloodIds = allBloodIds,
            newlyUnlockedIds = newlyUnlockedSet,
            activeNodeIds = activeNodeIds,
            nodes = nodes,
            nodesById = nodesById,
            visibleTreeGens = visibleTreeGens,
            coupleBars = coupleBars,
            baseEdges = baseEdges,
            animatedEdges = animatedEdges,
            focusItems = focusItems,
            treeGenById = treeGenById,
            secondGenHint = secondGenHint,
            consanguineousUnions = consanguineousUnions,
            brokenLinkWarnings = brokenLinkWarnings.toList(),
            brokenLinkTagByNodeId = brokenLinkTagByNodeId
        )
    }

    /**
     * Extracts ALL independent biological paths from `anchorId` to `targetId` visible on screen
     * (including co-equal Father+Mother peaks AND multi-path compound / Pedigree Collapse routes
     * like `Rizaldy Sr. -> Select` [50%] + `Rizaldy Sr. -> Rizaldy Jr. -> Pichi -> Select` [+12.5%])
     * using the authoritative [TraceResult].
     */
    private fun extractShortestNodePaths(
        anchorId: String,
        targetId: String,
        trace: TraceResult,
        snapshot: BloodlineStateEngine.BloodlineGraphSnapshot,
        visibleIds: Set<String> = emptySet()
    ): List<List<String>> {
        if (!trace.isBiologicalBloodRelated) return emptyList()

        // Prefer authoritative multi-routes from BloodlineStateEngine when present
        if (trace.allBloodlineRoutes.isNotEmpty()) {
            val minDeg = trace.allBloodlineRoutes.minOf { it.degreeOfConsanguinity }
            val allVisiblePaths = trace.allBloodlineRoutes
                .mapNotNull { route ->
                    val combined = ArrayList<String>()
                    route.pathFromA.forEach { if (combined.lastOrNull() != it.id) combined.add(it.id) }
                    route.pathFromB.reversed().forEach { if (combined.lastOrNull() != it.id) combined.add(it.id) }
                    val validEnds = combined.size >= 2 && combined.first() == anchorId && combined.last() == targetId
                    val isMinOrVisibleCompound = route.degreeOfConsanguinity == minDeg ||
                        (visibleIds.isNotEmpty() && combined.all { visibleIds.contains(it) })
                    if (validEnds && isMinOrVisibleCompound) combined else null
                }
                .distinct()
            if (allVisiblePaths.isNotEmpty()) return allVisiblePaths
        }

        // Direct fallback from trace.pathFromA + trace.pathFromB
        val fallback = ArrayList<String>()
        trace.pathFromA.forEach { if (fallback.lastOrNull() != it.id) fallback.add(it.id) }
        trace.pathFromB.reversed().forEach { if (fallback.lastOrNull() != it.id) fallback.add(it.id) }
        if (fallback.size >= 2 && fallback.first() == anchorId && fallback.last() == targetId) {
            return listOf(fallback)
        }

        // Pure biological BFS fallback if paths weren't populated
        val directDown = findDirectedBioPath(anchorId, targetId, downward = true, snapshot = snapshot)
        if (directDown.isNotEmpty()) return listOf(directDown)
        val directUp = findDirectedBioPath(anchorId, targetId, downward = false, snapshot = snapshot)
        if (directUp.isNotEmpty()) return listOf(directUp)
        return emptyList()
    }

    private fun findDirectedBioPath(
        startId: String,
        targetId: String,
        downward: Boolean,
        snapshot: BloodlineStateEngine.BloodlineGraphSnapshot
    ): List<String> {
        val q = ArrayDeque<List<String>>().apply { add(listOf(startId)) }
        val seen = HashSet<String>().apply { add(startId) }
        while (q.isNotEmpty()) {
            val path = q.removeFirst()
            val last = path.last()
            if (last == targetId) return path
            val nexts = if (downward) getBioChildIds(last, snapshot) else getBioParentIds(last, snapshot)
            for (nx in nexts) {
                if (seen.add(nx)) {
                    q.add(path + nx)
                }
            }
        }
        return emptyList()
    }

    /**
     * Groups family members cleanly by Parent Household & Generation for the Smart Member Picker
     * (ZERO Quick Picks — Filter Pills + Search + 2-Column Household Cards).
     */
    fun buildMemberPickerGroups(
        persons: List<Person>,
        query: String,
        selectedGenFilter: Int? // null == ALL
    ): List<MemberPickerGroup> {
        if (persons.isEmpty()) return emptyList()
        val personMap = persons.associateBy { it.id }
        val snapshot = BloodlineStateEngine.BloodlineGraphSnapshot.fromPersonMap(personMap)
        val genById = GenerationHierarchyEngine.computeGenerations1Based(persons)
        val q = query.trim().lowercase(Locale.ROOT)

        fun parentHouseholdLabel(p: Person): String {
            val f = snapshot.resolveId(p.fatherId)?.let { snapshot.personById[it] }
            val m = snapshot.resolveId(p.motherId)?.let { snapshot.personById[it] }
            return when {
                f != null && m != null -> "${f.firstName.trim()} & ${m.firstName.trim()}'s Children"
                f != null -> "${f.firstName.trim()}'s Children"
                m != null -> "${m.firstName.trim()}'s Children"
                (genById[p.id] ?: 1) == 1 -> "Founding Elders"
                else -> "Spouses & Extended Family"
            }
        }

        val filtered = persons.filter { p ->
            val g = genById[p.id] ?: 1
            if (selectedGenFilter != null && g != selectedGenFilter) return@filter false
            if (q.isEmpty()) return@filter true
            val hh = parentHouseholdLabel(p).lowercase(Locale.ROOT)
            ChildLinkingEligibilityEngine.matchesSearchQuery(p, query) || hh.contains(q)
        }

        val grouped = LinkedHashMap<Pair<Int, String>, MutableList<Person>>()
        val sorted = filtered.sortedWith(
            compareBy<Person>(
                { genById[it.id] ?: Int.MAX_VALUE },
                { parentHouseholdLabel(it).lowercase(Locale.ROOT) },
                { it.firstName.lowercase(Locale.ROOT) }
            )
        )
        for (p in sorted) {
            val g = genById[p.id] ?: 1
            val title = parentHouseholdLabel(p)
            grouped.getOrPut(g to title) { mutableListOf() }.add(p)
        }

        return grouped.map { (key, list) ->
            MemberPickerGroup(
                title = key.second,
                genTag = "Gen ${key.first}",
                treeGen = key.first,
                members = list
            )
        }
    }

    /**
     * Groups Focus picker targets cleanly by Role Group (e.g., Parents, Siblings, Grandparents,
     * Aunts & Uncles, 1st Cousins) with search & filter support.
     */
    fun buildFocusPickerGroups(
        state: GenerationExplorerState,
        query: String,
        selectedRoleGroup: String? // null == ALL
    ): List<FocusPickerGroup> {
        val q = query.trim().lowercase(Locale.ROOT)
        val filtered = state.focusItems.filter { item ->
            if (selectedRoleGroup != null && !item.summary.roleGroup.equals(selectedRoleGroup, ignoreCase = true)) {
                return@filter false
            }
            if (q.isEmpty()) return@filter true
            ChildLinkingEligibilityEngine.matchesSearchQuery(item.person, query) ||
                item.summary.shortRoleOfTarget.lowercase(Locale.ROOT).contains(q) ||
                item.summary.roleGroup.lowercase(Locale.ROOT).contains(q)
        }

        val grouped = LinkedHashMap<String, MutableList<GenerationFocusItem>>()
        for (item in filtered) {
            grouped.getOrPut(item.summary.roleGroup) { mutableListOf() }.add(item)
        }
        return grouped.map { (title, items) ->
            FocusPickerGroup(
                title = title,
                degreeTag = items.firstOrNull()?.summary?.degreeLabel.orEmpty(),
                items = items
            )
        }
    }

    private class TreeMapIntList : LinkedHashMap<Int, MutableList<String>>()
}
