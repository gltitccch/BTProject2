package com.example.btproject2.engine

import com.example.btproject2.models.CustomNodePosition
import com.example.btproject2.models.Person
import java.util.Locale

/**
 * Pure-Kotlin logical Grid-Slot Tree Layout Engine for KinTrace.
 *
 * Replaces fragile raw-pixel layout & mutable-HashSet claiming with:
 * 1. Immutable string-keyed FamilyUnits (eliminating double-claimed couples & 10,000px horizontal bars).
 * 2. Strict generation-row locking (`genRow` from [GenerationHierarchyEngine], zero Tier-2 sibling row drop).
 * 3. Deterministic bloodline-edge sibling & spouse ordering so converging in-law parents drop straight down.
 * 4. Inline-unfoldable merged/in-law clans (`↗ Surname Clan (N)` pills at ANY tree size) aligned on true gen rows.
 * 5. Downward branch folding (`+N` / `−`), Focus Fold accordion, Auto-Unfold search reveal, and collision-safe
 *    horizontal Grid-Slot positioning for Organize Mode.
 */
object TreeGridLayoutEngine {

    enum class NodeColorRole {
        PRIMARY_CLAN,
        IN_LAW_CLAN,
        MERGED_DESCENDANT,
        FORMER_UNION,
        DECEASED
    }

    enum class UnionKind {
        MARRIED,
        WIDOWED,
        ENDED,
        BRIDGED
    }

    enum class WingSide {
        LEFT,
        RIGHT
    }

    data class FormerSpouseEntry(
        val person: Person,
        val unionKey: String,
        val unionKind: UnionKind,
        val smartLabel: String,
        val headerLabel: String,
        val childCount: Int
    )

    data class FormerSpouseWingSpec(
        val hubPersonId: String,
        val unitId: String,
        val side: WingSide,
        val genRow: Int,
        val entries: List<FormerSpouseEntry>,
        val isExpanded: Boolean,
        val activeIndex: Int,
        val activeFormerId: String?,
        val activeUnionKey: String?,
        val collapsedLabel: String,
        val actionLabel: String = collapsedLabel
    )

    data class ExtraCoParentEntry(
        val otherParent: Person,
        val otherUnitId: String,
        val sharedChildCount: Int,
        val hasFamilyClan: Boolean,
        val clanSurname: String
    )

    data class ExtraCoParentWingSpec(
        val hubPersonId: String,
        val unitId: String,
        val side: WingSide,
        val genRow: Int,
        val entries: List<ExtraCoParentEntry>,
        val activeIndex: Int,
        val activeOtherParentId: String,
        val pillLabel: String
    )

    data class ConnectedClanSummary(
        val clanKey: String,
        val surname: String,
        val memberCount: Int,
        val bridgePersonId: String,
        val bridgePersonName: String,
        val isHomeClan: Boolean,
        val isOpen: Boolean,
        val attachSide: WingSide,
        val isUnmarriedCoParentClan: Boolean = false
    )

    data class RevealStateResult(
        val unfoldedClans: Set<String>,
        val foldedUnions: Set<String>,
        val expandedFormerWingHubIds: Set<String>,
        val activeFormerIndexByHub: Map<String, Int>,
        val clanGenDepthByKey: Map<String, Int> = emptyMap(),
        val clanSiblingPageByKey: Map<String, Int> = emptyMap(),
        val unfoldedPaginatedChildUnions: Set<String> = emptySet(),
        val foldedHomeClans: Set<String> = emptySet(),
        val activeCoParentIndexByHub: Map<String, Int> = emptyMap(),
        val fullExpandedClanKeys: Set<String> = emptySet()
    )

    data class GridNodePlacement(
        val person: Person,
        val unitId: String,
        val genRow: Int,
        val colSlot: Float,
        val colorRole: NodeColorRole,
        val clanKey: String? = null,
        val clanPill: ClanUnfoldPill? = null
    )

    data class UnionPlacement(
        val unionKey: String,
        val unitId: String,
        val genRow: Int,
        val leftPersonId: String,
        val rightPersonId: String,
        val kind: UnionKind,
        val midColSlot: Float,
        val hasChildren: Boolean,
        val isFolded: Boolean,
        val hiddenDescendantCount: Int,
        val childIds: List<String>,
        val busLaneOffsetIndex: Int = 0,
        val isNonBiologicalAny: Boolean = false
    )

    data class ClanUnfoldPill(
        val clanKey: String,
        val surname: String,
        val memberCount: Int,
        val bridgePersonId: String,
        val isUnfolded: Boolean,
        val attachSide: WingSide = WingSide.RIGHT,
        val isHomeClan: Boolean = false
    )

    data class ClanRowColSpan(
        val genRow: Int,
        val minColSlot: Float,
        val maxColSlot: Float,
        val includesSteppedBridgeSpouse: Boolean = false
    )

    data class ClanHighlightBox(
        val clanKey: String,
        val label: String,
        val minGenRow: Int,
        val maxGenRow: Int,
        val minColSlot: Float,
        val maxColSlot: Float,
        val attachSide: WingSide = WingSide.RIGHT,
        val rowSpans: List<ClanRowColSpan> = emptyList(),
        val bridgePersonId: String? = null,
        val steppedBridgeSpouseId: String? = null
    )

    data class UnmarriedCoParentUnionSpec(
        val pairKey: String,
        val fatherId: String,
        val motherId: String,
        val leftParentId: String,
        val rightParentId: String,
        val parentGenRow: Int,
        val childIds: List<String>,
        val midColSlot: Float,
        val unionKey: String = pairKey,
        val hasChildren: Boolean = childIds.isNotEmpty(),
        val isFolded: Boolean = false,
        val hiddenDescendantCount: Int = 0,
        val busLaneOffsetIndex: Int = 0,
        val isProhibitedConsanguineous: Boolean = false,
        val isPedigreeCollapse: Boolean = false
    )

    data class ClanPaginationControlSpec(
        val clanKey: String,
        val surname: String,
        val attachSide: WingSide,
        val bridgePersonId: String,
        val topAncestorUnitId: String?,
        val topAncestorCenterCol: Float?,
        val topAncestorGenRow: Int?,
        val parentAnchorUnitId: String?,
        val parentAnchorCenterCol: Float?,
        val parentAnchorGenRow: Int?,
        val siblingPillCol: Float?,
        val siblingPillGenRow: Int?,
        val currentGenDepth: Int,
        val maxGenDepth: Int,
        val hasMoreAncestors: Boolean,
        val totalSiblings: Int,
        val currentSiblingPage: Int,
        val totalSiblingPages: Int,
        val shownMemberCount: Int,
        val totalMemberCount: Int,
        val isFullExpanded: Boolean = false,
        val hiddenSideMemberCount: Int = 0
    )

    data class ConsanguineousUnionSpec(
        val childId: String,
        val closeParentId: String,
        val farParentId: String,
        val isSameGenParents: Boolean,
        val isPedigreeCollapse: Boolean,
        val badgeLabel: String,
        val linkedRefId: String? = null,
        val useDirectLongSpanCorridor: Boolean = false
    )

    data class SecondaryBioParentEdge(
        val parentId: String,
        val childId: String,
        val isProhibitedUnmarried: Boolean = false,
        val linkedRefId: String? = null
    )

    /**
     * Represents a cross-generation marriage or partnership produced by Adaptive Direction D:
     * [upperSpouseId] (e.g., Clara / Liza / Wife 2 / Partner 4) anchors beside their earlier
     * co-parent ([coParentAnchorId], e.g., Juan / AO on Gen 1) so their shared biological child
     * stays on the exact same bloodline row as half-siblings, while remaining legally married or
     * partnered to [lowerSpouseId] (e.g., Pedro / Carlo / Son 2 / You) on a deeper row.
     *
     * Live Auto-Switch:
     * - [useDirectCorridor] == true (compact / clear outer corridor): draws a clean 90° Gold `♥`
     *   Marriage Corridor through [TreeOrthogonalLineRouter] with ZERO clones.
     * - [useDirectCorridor] == false (dense multi-branch interior tree or unfolded `+2` siblings):
     *   reserves a real Partner Reference Slot ([partnerRefId]) beside [lowerSpouseId] so
     *   `[lowerSpouse ♥ PartnerRef]` and all shared children + `+2` fold pills stay 100% intact!
     */
    data class CrossGenMarriageSpec(
        val pairKey: String,
        val upperSpouseId: String,
        val lowerSpouseId: String,
        val coParentAnchorId: String,
        val upperGenRow: Int,
        val lowerGenRow: Int,
        val sharedChildIds: List<String>,
        val marriageStatus: String = "ACTIVE",
        val isLegallyMarried: Boolean = true,
        val useDirectCorridor: Boolean = true,
        val partnerRefId: String? = null,
        val unionKey: String? = null,
        val isFolded: Boolean = false,
        val hiddenDescendantCount: Int = 0
    )

    /**
     * Industry-standard (Ancestry / Family Echo / NSGC Clinical Pedigree) Linked Reference Card
     * placed cleanly beside an anchor parent whenever the second biological parent lives on a
     * different generation row or across unrelated branches — eliminating long crossing wires
     * while preserving ONE single underlying database record (`originPersonId`).
     */
    data class LinkedReferenceNodeSpec(
        val refId: String,
        val originPersonId: String,
        val originGenNumber: Int,
        val anchorParentId: String,
        val genRow: Int,
        val colSlot: Float,
        val attachSide: WingSide,
        val isConsanguineous: Boolean,
        val isPedigreeCollapse: Boolean = true,
        val childIds: List<String>,
        val badgeLabel: String = "",
        val isPartnerMarriageRef: Boolean = false,
        val partnerMarriageStatus: String = "UNMARRIED",
        val unionKey: String? = null,
        val isFolded: Boolean = false,
        val hiddenDescendantCount: Int = 0
    )

    /**
     * Vertical segment obstacle (e.g., couple heart stem, solo parent drop, or child drop leg)
     * consumed by [pickObstacleAwareCorridor] to prevent avoidable line crossings.
     */
    data class VerticalStemObstacle(
        val x: Float,
        val minY: Float,
        val maxY: Float
    )

    /**
     * Horizontal bus bar obstacle consumed by [pickObstacleAwareCorridor] to keep jogs clear
     * and compute exact schematic bridge cutouts on unavoidable cross-generation overpasses.
     */
    data class HorizontalBarObstacle(
        val minX: Float,
        val maxX: Float,
        val y: Float
    )

    data class CorridorRouteResult(
        val corridorX: Float,
        val jogY: Float,
        val crossedHorizontalBars: List<HorizontalBarObstacle>
    )

    /**
     * Single-source safe horizontal turn height (`busY`) for orthogonal parent->child lines.
     * When one or more intermediate generation rows sit between [startY] and [endY], places the
     * horizontal turn strictly BELOW the lowest intermediate row's caption bottom ([maxIntermediateBottomY])
     * and strictly ABOVE the child's top clearance ([endY]), so cross-generation lines never cut
     * horizontally through intermediate circles or name labels.
     */
    fun computeSafeCrossGenBusY(
        startY: Float,
        endY: Float,
        maxIntermediateBottomY: Float?,
        topMargin: Float = 14f,
        bottomMargin: Float = 14f
    ): Float {
        if (maxIntermediateBottomY == null || maxIntermediateBottomY <= startY) {
            return (startY + endY) / 2f
        }
        val minSafeY = maxIntermediateBottomY + topMargin
        val maxSafeY = maxOf(minSafeY, endY - bottomMargin)
        return ((maxIntermediateBottomY + endY) / 2f).coerceIn(minSafeY, maxSafeY)
    }

    /**
     * Single-source obstacle-aware orthogonal grid corridor router shared across Interactive Tree
     * and Bloodline Trace. Scores vertical grid gutters against ALL intermediate nodes, existing
     * vertical parent/child stems (eliminating heart-stem crossings), and horizontal family buses.
     */
    fun pickObstacleAwareCorridor(
        farX: Float,
        farStartY: Float,
        targetX: Float,
        barY: Float,
        blockingNodeXs: List<Float>,
        verticalStems: List<VerticalStemObstacle>,
        horizontalBars: List<HorizontalBarObstacle>,
        nodeClearance: Float,
        stemClearance: Float,
        outerPad: Float,
        preferredJogY: Float
    ): CorridorRouteResult {
        val minJog = farStartY + 6f
        val maxJog = maxOf(minJog, barY - 12f)
        // Keep the horizontal jog strictly ABOVE any parent-row horizontal bus bar right under farStartY
        val firstBarBelowFar = horizontalBars
            .filter { it.y > farStartY + 2f && it.y < barY - 6f }
            .minOfOrNull { it.y }
        val safeJogY = if (firstBarBelowFar != null && firstBarBelowFar - 10f >= minJog) {
            minOf(preferredJogY, firstBarBelowFar - 10f).coerceIn(minJog, maxJog)
        } else {
            preferredJogY.coerceIn(minJog, maxJog)
        }

        val sortedNodes = blockingNodeXs.sorted()
        val relevantStems = verticalStems.filter { s -> s.maxY >= safeJogY - 4f && s.minY <= barY + 4f }
        val allXForBounds = (sortedNodes + relevantStems.map { it.x } + listOf(farX, targetX)).sorted()
        val leftOuter = (allXForBounds.firstOrNull() ?: farX) - outerPad
        val rightOuter = (allXForBounds.lastOrNull() ?: farX) + outerPad

        val candidates = linkedSetOf<Float>()
        candidates.add(farX)
        candidates.add(leftOuter)
        candidates.add(rightOuter)

        // Add open grid gutters between intermediate nodes (midpoint + left/right stem-cleared sub-gutters)
        if (sortedNodes.isNotEmpty()) {
            candidates.add(sortedNodes.first() - outerPad)
            candidates.add(sortedNodes.last() + outerPad)
            for (i in 0 until sortedNodes.lastIndex) {
                val leftNode = sortedNodes[i]
                val rightNode = sortedNodes[i + 1]
                val gap = rightNode - leftNode
                if (gap >= nodeClearance * 1.65f) {
                    val mid = (leftNode + rightNode) / 2f
                    candidates.add(mid)
                    if (gap >= nodeClearance * 2f + stemClearance * 2.2f) {
                        candidates.add(mid - stemClearance - 4f)
                        candidates.add(mid + stemClearance + 4f)
                    }
                    val leftGutter = leftNode + nodeClearance + 6f
                    val rightGutter = rightNode - nodeClearance - 6f
                    if (leftGutter < rightGutter) {
                        candidates.add(leftGutter)
                        candidates.add(rightGutter)
                    }
                }
            }
        }
        // Also test clean flanking lanes just left/right of farX (staying strictly on farX's side of any couple heart stem)
        candidates.add(farX - stemClearance * 2.2f)
        candidates.add(farX + stemClearance * 2.2f)

        val eps = 2f
        val unitScale = outerPad.coerceAtLeast(24f)
        fun scoreCandidate(candX: Float): Float {
            var score = 0f
            // 1. Hard penalty if vertical shaft collides with any intermediate node circle/caption
            val nodeHits = sortedNodes.count { kotlin.math.abs(it - candX) < nodeClearance }
            score += nodeHits * (1_000f * unitScale)

            // 2. Huge penalty if the horizontal jog (farX -> candX at safeJogY) crosses ANY vertical parent stem
            //    (e.g., Rizaldy Sr. ♥ Jocelyn's vertical heart drop stem!)
            val jogMinX = minOf(farX, candX)
            val jogMaxX = maxOf(farX, candX)
            if (jogMaxX - jogMinX > eps) {
                val jogStemCrosses = verticalStems.count { s ->
                    s.x > jogMinX + eps && s.x < jogMaxX - eps &&
                        safeJogY >= s.minY - 2f && safeJogY <= s.maxY + 2f
                }
                score += jogStemCrosses * (200f * unitScale)

                // Avoid riding horizontally right on top of an existing horizontal bar
                val jogBarOverlaps = horizontalBars.count { b ->
                    kotlin.math.abs(b.y - safeJogY) < 8f &&
                        !(jogMaxX < b.minX || jogMinX > b.maxX)
                }
                score += jogBarOverlaps * (50f * unitScale)
            }

            // 3. Strong penalty if vertical shaft overlaps an existing vertical stem
            val shaftStemHits = relevantStems.count { s ->
                kotlin.math.abs(s.x - candX) < stemClearance
            }
            score += shaftStemHits * (80f * unitScale)

            // 4. Mild preference for fewer horizontal family bus bars crossed (equivalent to ~0.9 col detour)
            //    so nearby 0-crossing edges win while deep-tree cases pick the cleanest local gutter + bridge cutout
            val crossedBars = horizontalBars.count { b ->
                b.y > safeJogY + 3f && b.y < barY - 3f &&
                    candX >= b.minX - 2f && candX <= b.maxX + 2f
            }
            score += crossedBars * (1.8f * unitScale)

            // 5. Smooth geometric distance tie-breaker
            score += kotlin.math.abs(candX - farX) * 0.65f + kotlin.math.abs(candX - targetX) * 0.35f
            return score
        }

        val bestX = candidates.minByOrNull { scoreCandidate(it) } ?: leftOuter
        val crossed = horizontalBars
            .filter { b ->
                b.y > safeJogY + 3f && b.y < barY - 3f &&
                    bestX >= b.minX - 2f && bestX <= b.maxX + 2f
            }
            .sortedBy { it.y }

        return CorridorRouteResult(
            corridorX = bestX,
            jogY = safeJogY,
            crossedHorizontalBars = crossed
        )
    }

    /**
     * Deterministic zero-crossing planar bus-lane solver for a single generation row.
     * Enforces:
     * 1. Parent-Stem Clearance: If Bus A's horizontal span passes across Bus B's parent stem `dropX`,
     *    Bus B MUST sit on a strictly higher shelf (`lane(B) < lane(A)`).
     * 2. Child-Drop Clearance: If Bus A's horizontal span passes across any of Bus B's downward child drops `childX`,
     *    Bus A MUST sit on a strictly higher shelf (`lane(A) < lane(B)`).
     * 3. Neighbor Separation: Distinct buses on the same shelf keep >= 0.35 column separation so adjacent
     *    households never visually fuse into one unbroken bar.
     */
    internal fun solvePlanarBusLanesForRow(
        buses: List<UnionPlacement>,
        nodeByPersonId: Map<String, GridNodePlacement>,
        unmarriedBuses: List<UnmarriedCoParentUnionSpec> = emptyList()
    ): Map<String, Int> {
        if (buses.isEmpty() && unmarriedBuses.isEmpty()) return emptyMap()

        data class BusGeom(
            val unionKey: String,
            val dropXs: List<Float>,
            val childXs: List<Float>,
            val spanMin: Float,
            val spanMax: Float,
            val padMin: Float,
            val padMax: Float,
            val isInnerCoupleHeart: Boolean
        )

        val geoms = mutableListOf<BusGeom>()
        buses.forEach { up ->
            val kXs = up.childIds.mapNotNull { cid ->
                (nodeByPersonId[cid] ?: nodeByPersonId[canon(cid)])?.colSlot
            }
            if (kXs.isEmpty()) return@forEach
            val sMin = minOf(up.midColSlot, kXs.minOrNull()!!)
            val sMax = maxOf(up.midColSlot, kXs.maxOrNull()!!)
            geoms.add(
                BusGeom(
                    unionKey = up.unionKey,
                    dropXs = listOf(up.midColSlot),
                    childXs = kXs,
                    spanMin = sMin,
                    spanMax = sMax,
                    padMin = sMin - 0.35f,
                    padMax = sMax + 0.35f,
                    isInnerCoupleHeart = up.leftPersonId != up.rightPersonId && up.unionKey.endsWith("__main")
                )
            )
        }
        unmarriedBuses.forEach { uu ->
            if (uu.isFolded || uu.childIds.isEmpty()) return@forEach
            val kXs = uu.childIds.mapNotNull { cid ->
                (nodeByPersonId[cid] ?: nodeByPersonId[canon(cid)])?.colSlot
            }
            if (kXs.isEmpty()) return@forEach
            val lCol = (nodeByPersonId[uu.leftParentId] ?: nodeByPersonId[canon(uu.leftParentId)])?.colSlot ?: uu.midColSlot
            val rCol = (nodeByPersonId[uu.rightParentId] ?: nodeByPersonId[canon(uu.rightParentId)])?.colSlot ?: uu.midColSlot
            // Inner-side drop stems sit slightly inside each parent when co-parents also have solo unions/bubbles
            val lStem = if (rCol > lCol + 0.3f) lCol + 0.16f else lCol
            val rStem = if (rCol > lCol + 0.3f) rCol - 0.16f else rCol
            val allDrops = listOf(lStem, rStem)
            val sMin = minOf(lStem, rStem, kXs.minOrNull()!!)
            val sMax = maxOf(lStem, rStem, kXs.maxOrNull()!!)
            geoms.add(
                BusGeom(
                    unionKey = uu.unionKey,
                    dropXs = allDrops,
                    childXs = kXs,
                    spanMin = sMin,
                    spanMax = sMax,
                    padMin = sMin - 0.35f,
                    padMax = sMax + 0.35f,
                    isInnerCoupleHeart = true
                )
            )
        }
        if (geoms.isEmpty()) return emptyMap()

        val n = geoms.size
        val adj = Array(n) { mutableSetOf<Int>() } // edge u -> v means lane(u) < lane(v) (u sits ABOVE v)
        val eps = 0.04f

        for (a in 0 until n) {
            val gA = geoms[a]
            for (b in 0 until n) {
                if (a == b) continue
                val gB = geoms[b]
                // Constraint 1: Bus A's horizontal bar spans strictly across any of Bus B's parent drop stems -> B above A
                if (gB.dropXs.any { dx -> gA.spanMin + eps < dx && dx < gA.spanMax - eps }) {
                    adj[b].add(a)
                }
                // Constraint 2: Bus A's horizontal bar spans strictly across any of Bus B's child drops -> A above B
                if (gB.childXs.any { cx -> gA.spanMin + eps < cx && cx < gA.spanMax - eps }) {
                    adj[a].add(b)
                }
            }
        }

        // Break any contradictory 2-cycle (only possible under manual user Organize drags) preferring outer solo/former above heart
        for (a in 0 until n) {
            for (b in (a + 1) until n) {
                if (b in adj[a] && a in adj[b]) {
                    if (geoms[a].isInnerCoupleHeart && !geoms[b].isInnerCoupleHeart) {
                        adj[a].remove(b)
                    } else {
                        adj[b].remove(a)
                    }
                }
            }
        }

        val inDeg = IntArray(n)
        for (u in 0 until n) {
            for (v in adj[u]) inDeg[v]++
        }

        val topoOrder = ArrayList<Int>(n)
        val placed = BooleanArray(n)
        while (topoOrder.size < n) {
            val ready = (0 until n).filter { !placed[it] && inDeg[it] == 0 }
            val pick = if (ready.isNotEmpty()) {
                ready.minWith(
                    compareBy<Int> { if (geoms[it].isInnerCoupleHeart) 1 else 0 }
                        .thenBy { geoms[it].spanMin }
                )
            } else {
                // Cycle fallback: pick unplaced node with smallest in-degree, preferring outer buses above inner heart
                (0 until n).filter { !placed[it] }.minWith(
                    compareBy<Int> { inDeg[it] }
                        .thenBy { if (geoms[it].isInnerCoupleHeart) 1 else 0 }
                        .thenBy { geoms[it].spanMin }
                )
            }
            placed[pick] = true
            topoOrder.add(pick)
            for (v in adj[pick]) {
                inDeg[v] = (inDeg[v] - 1).coerceAtLeast(0)
            }
        }

        val assignedLane = IntArray(n) { 0 }
        val occupiedByLane = mutableMapOf<Int, MutableList<Pair<Float, Float>>>()
        val predecessors = Array(n) { mutableListOf<Int>() }
        for (u in 0 until n) {
            for (v in adj[u]) predecessors[v].add(u)
        }
        val processedSet = BooleanArray(n)

        for (idx in topoOrder) {
            val g = geoms[idx]
            var minLane = 0
            for (pred in predecessors[idx]) {
                if (processedSet[pred]) {
                    minLane = maxOf(minLane, assignedLane[pred] + 1)
                }
            }
            var lane = minLane
            while (occupiedByLane[lane].orEmpty().any { (a, b) -> !(g.padMax < a || g.padMin > b) }) {
                lane++
            }
            assignedLane[idx] = lane
            occupiedByLane.getOrPut(lane) { mutableListOf() }.add(g.padMin to g.padMax)
            processedSet[idx] = true
        }

        return (0 until n).associate { geoms[it].unionKey to assignedLane[it] }
    }

    data class GridLayoutResult(
        val nodes: List<GridNodePlacement>,
        val nodeByPersonId: Map<String, GridNodePlacement>,
        val unions: List<UnionPlacement>,
        val clanBoxes: List<ClanHighlightBox>,
        val generationEraLabels: Map<Int, String>,
        val maxGenRow: Int,
        val maxColSlot: Float,
        val activeUnfoldedClans: Set<String>,
        val activeFoldedUnions: Set<String>,
        val allUnionKeysWithChildren: Set<String>,
        val clanKeysByBridgePerson: Map<String, String>,
        val formerSpouseWings: List<FormerSpouseWingSpec> = emptyList(),
        val consanguineousUnions: List<ConsanguineousUnionSpec> = emptyList(),
        val secondaryBioParentEdges: List<SecondaryBioParentEdge> = emptyList(),
        val unmarriedCoParentUnions: List<UnmarriedCoParentUnionSpec> = emptyList(),
        val clanPaginationControls: List<ClanPaginationControlSpec> = emptyList(),
        val connectedClans: List<ConnectedClanSummary> = emptyList(),
        val extraCoParentWings: List<ExtraCoParentWingSpec> = emptyList(),
        val activeFoldedHomeClans: Set<String> = emptySet(),
        val linkedReferenceNodes: List<LinkedReferenceNodeSpec> = emptyList(),
        val linkedRefCountByOriginId: Map<String, Int> = emptyMap(),
        val crossGenMarriages: List<CrossGenMarriageSpec> = emptyList()
    )

    private data class InternalUnit(
        val unitId: String,
        val primary: Person,
        val spouse: Person?,
        var genRow: Int,
        val formerSpouses: MutableList<Person> = mutableListOf(),
        val childUnitIdsByUnion: MutableMap<String, MutableList<String>> = linkedMapOf(),
        val directChildIdsByUnion: MutableMap<String, MutableList<String>> = linkedMapOf(),
        val orderedPersonIds: MutableList<String> = mutableListOf(),
        var spanCols: Float = 1f
    )

    private fun canon(id: String?): String = id?.trim()?.lowercase(Locale.ROOT).orEmpty()

    /**
     * Evaluates a clean initial set of folded unions so large / 10+ generation trees start
     * slim and uncluttered while keeping the main focal lineage open.
     */
    fun computeInitialFoldedUnions(
        persons: List<Person>,
        focalPersonId: String? = null,
        mergedBridgePersonIds: Set<String> = emptySet()
    ): Set<String> {
        if (persons.size <= 24) return emptySet()
        val graph = buildStructuralUnits(persons, focalPersonId, mergedBridgePersonIds = mergedBridgePersonIds)
        val focalCanon = canon(focalPersonId).takeIf { it.isNotEmpty() }
            ?: canon(GenerationHierarchyEngine.findBestPedigreeFocalMember(persons)?.id)
            ?: canon(persons.firstOrNull()?.id)

        // Protect focal lineage + top founder backbone + founding merged clan bridge & its direct children
        // + unmarried co-parent shared children so bridge couples & their children ALWAYS start cleanly visible!
        val protectedUnits = mutableSetOf<String>()
        if (focalCanon.isNotEmpty()) {
            var curUnit = graph.personToUnitId[focalCanon]
            val seen = mutableSetOf<String>()
            while (curUnit != null && seen.add(curUnit)) {
                protectedUnits.add(curUnit)
                curUnit = graph.parentUnitOf[curUnit]
            }
        }
        // Protect founding merged clan bridge unit and all of its own direct children (e.g. Leon ♥ Carmella -> Z)
        graph.homeClanSpec?.let { hc ->
            protectedUnits.add(hc.bridgeUnitId)
            graph.unitsById[hc.bridgeUnitId]?.childUnitIdsByUnion?.values?.flatten()?.forEach { cid ->
                protectedUnits.add(cid)
            }
        }
        mergedBridgePersonIds.map { canon(it) }.filter { it.isNotEmpty() }.forEach { bCanon ->
            val bUid = graph.personToUnitId[bCanon] ?: return@forEach
            protectedUnits.add(bUid)
            graph.unitsById[bUid]?.childUnitIdsByUnion?.values?.flatten()?.forEach { cid ->
                protectedUnits.add(cid)
            }
        }
        graph.unmarriedCoParentBridges.forEach { br ->
            protectedUnits.add(br.primaryUnitId)
            protectedUnits.add(br.otherUnitId)
            protectedUnits.addAll(br.sharedChildUnitIds)
            var walk = graph.parentUnitOf[br.primaryUnitId]
            val seen = mutableSetOf<String>()
            while (walk != null && seen.add(walk)) {
                protectedUnits.add(walk)
                walk = graph.parentUnitOf[walk]
            }
        }
        // Protect level 0 & level 1 backbone units down toward focal
        graph.primaryRoots.forEach { rid ->
            protectedUnits.add(rid)
            val ru = graph.unitsById[rid]
            ru?.childUnitIdsByUnion?.values?.flatten()?.forEach { cid ->
                if (protectedUnits.contains(cid)) protectedUnits.add(rid)
            }
        }

        val folded = linkedSetOf<String>()
        graph.unitsById.values.forEach { unit ->
            unit.childUnitIdsByUnion.forEach { (unionKey, childUids) ->
                if (childUids.isEmpty()) return@forEach
                val containsProtectedChild = childUids.any { it in protectedUnits }
                val unitIsDeepOrSide = unit.genRow >= 2 && !containsProtectedChild
                if (unitIsDeepOrSide) {
                    folded.add(unionKey)
                }
            }
        }
        return folded
    }

    /**
     * Pure Bridge-First Dual-Fold initializer for Merged Clan Space:
     * Returns the Home Clan key so BOTH the Home Clan (left) and In-Law Clan(s) (right)
     * start neatly folded behind their own "Open <Clan> Tree (N) ▸" pills above the
     * original founding bridge couple (e.g., Leon ♥ Carmella + child Z).
     */
    fun computeInitialFoldedHomeClans(
        persons: List<Person>,
        focalPersonId: String? = null,
        mergedBridgePersonIds: Set<String> = emptySet()
    ): Set<String> {
        if (persons.isEmpty()) return emptySet()
        val graph = buildStructuralUnits(persons, focalPersonId, mergedBridgePersonIds = mergedBridgePersonIds)
        val hc = graph.homeClanSpec ?: return emptySet()
        if (graph.inLawClans.isEmpty()) return emptySet()
        return setOf(hc.clanKey)
    }

    /**
     * When Focus Fold (Accordion) is active and user unfolds [targetUnionKey], folds sibling unions
     * on the same generation row so the screen never explodes sideways.
     */
    fun applyFocusFoldToggle(
        persons: List<Person>,
        targetUnionKey: String,
        currentFoldedUnions: Set<String>,
        focalPersonId: String? = null
    ): Set<String> {
        val next = currentFoldedUnions.toMutableSet()
        if (targetUnionKey in next) {
            next.remove(targetUnionKey)
            val graph = buildStructuralUnits(persons, focalPersonId)
            val targetUnitId = graph.unionToUnitId[targetUnionKey] ?: return next
            val targetGen = graph.unitsById[targetUnitId]?.genRow ?: return next
            // Keep both halves of the SAME unmarried co-parent household exempt from folding each other!
            val siblingProtectedUnits = mutableSetOf(targetUnitId)
            graph.unmarriedCoParentBridges.forEach { br ->
                if (br.primaryUnitId == targetUnitId || br.otherUnitId == targetUnitId) {
                    siblingProtectedUnits.add(br.primaryUnitId)
                    siblingProtectedUnits.add(br.otherUnitId)
                }
            }
            graph.unitsById.values.forEach { u ->
                if (u.genRow == targetGen && u.unitId !in siblingProtectedUnits) {
                    u.childUnitIdsByUnion.forEach { (uKey, kids) ->
                        if (uKey != targetUnionKey && kids.isNotEmpty()) {
                            next.add(uKey)
                        }
                    }
                }
            }
        } else {
            next.add(targetUnionKey)
        }
        return next
    }

    /**
     * Computes updated `(unfoldedClans, foldedUnions)` required so [targetPersonId] is guaranteed
     * to be visible on the canvas (used by Search Auto-Unfold!).
     */
    fun computeRevealStateForPerson(
        persons: List<Person>,
        targetPersonId: String,
        currentUnfoldedClans: Set<String>,
        currentFoldedUnions: Set<String>
    ): Pair<Set<String>, Set<String>> {
        val full = computeFullRevealStateForPerson(
            persons = persons,
            targetPersonId = targetPersonId,
            currentUnfoldedClans = currentUnfoldedClans,
            currentFoldedUnions = currentFoldedUnions
        )
        return full.unfoldedClans to full.foldedUnions
    }

    private data class ClanPaginationPlan(
        val clan: InLawClanSpec,
        val ancestorsByHop: Map<Int, List<String>>,
        val maxGenDepth: Int,
        val requestedDepth: Int,
        val visibleAncestorUnits: List<String>,
        val allSiblingUnits: List<String>,
        val visibleSiblingUnits: List<String>,
        val currentSiblingPage: Int,
        val totalSiblingPages: Int,
        val visibleUnitIds: Set<String>
    )

    private fun buildClanPaginationPlan(
        graph: StructuralGraph,
        clan: InLawClanSpec,
        requestedDepthRaw: Int,
        requestedSiblingPageRaw: Int,
        siblingsPerPage: Int
    ): ClanPaginationPlan {
        val bridgeCanon = canon(clan.bridgePersonId)
        val bridgeObj = graph.byCanonId[bridgeCanon]
        val memberSet = clan.memberUnitIds

        fun directParentUnitsOfPersonInClan(p: Person): List<String> {
            val ids = listOfNotNull(
                p.effectiveBiologicalFatherId(),
                p.effectiveBiologicalMotherId(),
                p.effectiveAdoptiveFatherId(),
                p.effectiveAdoptiveMotherId()
            ).map { canon(it) }.filter { it.isNotEmpty() }.distinct()
            val out = linkedSetOf<String>()
            ids.forEach { pid ->
                val pUid = graph.personToUnitId[pid]
                if (pUid != null && pUid in memberSet) out.add(pUid)
            }
            return out.toList()
        }

        val ancestorsByHop = linkedMapOf<Int, List<String>>()
        val seenAncestors = mutableSetOf<String>()
        val hop1 = if (bridgeObj != null) directParentUnitsOfPersonInClan(bridgeObj) else emptyList()
        if (hop1.isNotEmpty()) {
            ancestorsByHop[1] = hop1
            seenAncestors.addAll(hop1)
            var h = 1
            while (true) {
                val prevUnits = ancestorsByHop[h].orEmpty()
                val nextUnits = linkedSetOf<String>()
                prevUnits.forEach { uId ->
                    val u = graph.unitsById[uId] ?: return@forEach
                    listOfNotNull(u.primary, u.spouse).forEach { m ->
                        directParentUnitsOfPersonInClan(m).forEach { pUid ->
                            if (pUid !in seenAncestors) nextUnits.add(pUid)
                        }
                    }
                }
                if (nextUnits.isEmpty()) break
                h++
                ancestorsByHop[h] = nextUnits.toList()
                seenAncestors.addAll(nextUnits)
            }
        }

        val maxGenDepth = ancestorsByHop.keys.maxOrNull() ?: 0
        val requestedDepth = if (maxGenDepth == 0) 0 else requestedDepthRaw.coerceIn(1, maxGenDepth)

        // Direct siblings of the bridge person under hop-1 parent unit(s), sorted by PSA birth order
        val sibSet = linkedSetOf<String>()
        hop1.forEach { pUid ->
            val pu = graph.unitsById[pUid] ?: return@forEach
            pu.childUnitIdsByUnion.values.flatten().forEach { cUid ->
                if (cUid in memberSet && cUid != clan.bridgeUnitId && cUid !in seenAncestors) {
                    sibSet.add(cUid)
                }
            }
        }
        val allSiblingUnits = sibSet.sortedWith { a, b ->
            val pA = graph.unitsById[a]?.primary
            val pB = graph.unitsById[b]?.primary
            if (pA != null && pB != null) BirthOrderEngine.compareSiblings(pA, pB) else a.compareTo(b)
        }

        val perPage = siblingsPerPage.coerceAtLeast(1)
        val totalPages = if (allSiblingUnits.isEmpty()) 0 else (allSiblingUnits.size + perPage - 1) / perPage
        val activePage = if (totalPages == 0) 0 else requestedSiblingPageRaw.coerceIn(0, totalPages)
        val visibleSibs = if (activePage <= 0) {
            emptyList()
        } else {
            val fromIdx = (activePage - 1) * perPage
            val toIdx = minOf(activePage * perPage, allSiblingUnits.size)
            if (fromIdx < toIdx) allSiblingUnits.subList(fromIdx, toIdx) else emptyList()
        }

        val visibleAncestors = (1..requestedDepth).flatMap { ancestorsByHop[it].orEmpty() }
        val visibleSet = linkedSetOf<String>()
        visibleSet.addAll(visibleAncestors)
        visibleSet.addAll(visibleSibs)

        return ClanPaginationPlan(
            clan = clan,
            ancestorsByHop = ancestorsByHop,
            maxGenDepth = maxGenDepth,
            requestedDepth = requestedDepth,
            visibleAncestorUnits = visibleAncestors,
            allSiblingUnits = allSiblingUnits,
            visibleSiblingUnits = visibleSibs,
            currentSiblingPage = activePage,
            totalSiblingPages = totalPages,
            visibleUnitIds = visibleSet
        )
    }

    /**
     * Computes complete reveal state (unfolded in-law clans, unfolded downward unions,
     * paginated clan depth/page, AND any collapsed Direction-1 former-spouse outer wing) for [targetPersonId].
     */
    fun computeFullRevealStateForPerson(
        persons: List<Person>,
        targetPersonId: String,
        currentUnfoldedClans: Set<String>,
        currentFoldedUnions: Set<String>,
        currentExpandedFormerWingHubIds: Set<String> = emptySet(),
        currentActiveFormerIndexByHub: Map<String, Int> = emptyMap(),
        currentClanGenDepthByKey: Map<String, Int> = emptyMap(),
        currentClanSiblingPageByKey: Map<String, Int> = emptyMap(),
        currentUnfoldedPaginatedChildUnions: Set<String> = emptySet(),
        clanSiblingsPerPage: Int = 2,
        focalPersonId: String? = null,
        currentFoldedHomeClans: Set<String> = emptySet(),
        currentActiveCoParentIndexByHub: Map<String, Int> = emptyMap(),
        currentFullExpandedClanKeys: Set<String> = emptySet(),
        mergedBridgePersonIds: Set<String> = emptySet()
    ): RevealStateResult {
        var nextActiveCoParentIdx = currentActiveCoParentIndexByHub.toMutableMap()
        var graph = buildStructuralUnits(persons, focalPersonId, nextActiveCoParentIdx, mergedBridgePersonIds)
        val nextClans = currentUnfoldedClans.toMutableSet()
        val nextFolded = currentFoldedUnions.toMutableSet()
        val nextExpandedWings = currentExpandedFormerWingHubIds.toMutableSet()
        val nextActiveFormerIdx = currentActiveFormerIndexByHub.toMutableMap()
        val nextClanDepth = currentClanGenDepthByKey.toMutableMap()
        val nextClanSibPage = currentClanSiblingPageByKey.toMutableMap()
        val nextUnfoldedPaginatedKids = currentUnfoldedPaginatedChildUnions.toMutableSet()
        val nextFoldedHomeClans = currentFoldedHomeClans.toMutableSet()
        val nextFullExpandedClans = currentFullExpandedClanKeys.toMutableSet()

        val targetCanon = canon(targetPersonId)
        var targetUnitId = graph.personToUnitId[targetCanon]
            ?: return RevealStateResult(
                nextClans, nextFolded, nextExpandedWings, nextActiveFormerIdx,
                nextClanDepth, nextClanSibPage, nextUnfoldedPaginatedKids,
                nextFoldedHomeClans, nextActiveCoParentIdx, nextFullExpandedClans
            )

        // Scenario 5: If target belongs to an inactive extra unmarried co-parent (or their child/clan),
        // activate that co-parent slot first and recompute the structural graph so we also auto-unfold their clan!
        graph.unitToExtraCoParentSlot[targetUnitId]?.let { (hubId, slotIdx) ->
            nextActiveCoParentIdx[hubId] = slotIdx
            graph = buildStructuralUnits(persons, focalPersonId, nextActiveCoParentIdx, mergedBridgePersonIds)
            targetUnitId = graph.personToUnitId[targetCanon] ?: targetUnitId
        }

        // If target sits in the folded outer Home family (parents/siblings/ancestors above the bridge),
        // unfold the Home clan — while keeping it folded when focusing the bridge couple or their own child Z!
        graph.homeClanSpec?.let { hc ->
            if (targetUnitId in hc.outerUnitIds) {
                nextFoldedHomeClans.remove(hc.clanKey)
            }
        }

        // If target belongs to an in-law / parent clan, unfold & page directly to it automatically
        graph.unitClanKey[targetUnitId]?.let { clanKey ->
            nextClans.add(clanKey)
            val clan = graph.inLawClans.firstOrNull { it.clanKey == clanKey }
            if (clan != null) {
                val probe = buildClanPaginationPlan(graph, clan, requestedDepthRaw = Int.MAX_VALUE, requestedSiblingPageRaw = 0, siblingsPerPage = clanSiblingsPerPage)
                var matchedDirectOrSib = false
                // 1. Check if target sits on an ancestor hop
                probe.ancestorsByHop.forEach { (hop, uIds) ->
                    if (targetUnitId in uIds) {
                        nextClanDepth[clanKey] = maxOf(nextClanDepth[clanKey] ?: 1, hop)
                        matchedDirectOrSib = true
                    }
                }
                // 2. Check if target is a sibling or descendant of a sibling of the bridge person
                var walkUid: String? = targetUnitId
                val seenWalk = mutableSetOf<String>()
                val unionsAlongPath = mutableListOf<String>()
                while (walkUid != null && seenWalk.add(walkUid)) {
                    val sibIdx = probe.allSiblingUnits.indexOf(walkUid)
                    if (sibIdx >= 0) {
                        val reqPage = (sibIdx / clanSiblingsPerPage.coerceAtLeast(1)) + 1
                        nextClanSibPage[clanKey] = reqPage
                        nextClanDepth[clanKey] = maxOf(nextClanDepth[clanKey] ?: 1, 1)
                        nextUnfoldedPaginatedKids.addAll(unionsAlongPath)
                        matchedDirectOrSib = true
                        break
                    }
                    graph.parentUnionOf[walkUid]?.let { unionsAlongPath.add(it) }
                    walkUid = graph.parentUnitOf[walkUid]
                }
                // 3. If target is a side-branch relative (e.g., grandparent's other children / aunts, uncles, cousins),
                //    auto-expand the full clan so Search Auto-Reveal ALWAYS finds and displays them cleanly!
                if (!matchedDirectOrSib) {
                    nextFullExpandedClans.add(clanKey)
                }
            }
        }

        fun expandWingForFormer(unit: InternalUnit, formerPerson: Person) {
            val (formerLeft, formerRight) = partitionFormerSpouses(unit)
            val leftIdx = formerLeft.indexOfFirst { canon(it.id) == canon(formerPerson.id) }
            if (leftIdx >= 0) {
                nextExpandedWings.add(unit.primary.id)
                nextActiveFormerIdx[unit.primary.id] = leftIdx
                return
            }
            val rightIdx = formerRight.indexOfFirst { canon(it.id) == canon(formerPerson.id) }
            val rightHub = unit.spouse
            if (rightIdx >= 0 && rightHub != null) {
                nextExpandedWings.add(rightHub.id)
                nextActiveFormerIdx[rightHub.id] = rightIdx
            }
        }

        // Target is directly a former spouse inside targetUnit
        graph.unitsById[targetUnitId]?.let { tUnit ->
            tUnit.formerSpouses.firstOrNull { canon(it.id) == targetCanon }?.let { formerObj ->
                expandWingForFormer(tUnit, formerObj)
            }
        }

        // Walk upward to root removing every folded union AND expanding any ancestor former-spouse wing
        var curUnitId: String? = targetUnitId
        val seen = mutableSetOf<String>()
        while (curUnitId != null && seen.add(curUnitId)) {
            val parentUId = graph.parentUnitOf[curUnitId]
            val parentUnionKey = graph.parentUnionOf[curUnitId]
            if (parentUnionKey != null) {
                nextFolded.remove(parentUnionKey)
                if (parentUId != null && parentUnionKey.contains("__former__")) {
                    val formerCanon = parentUnionKey.substringAfter("__former__")
                    val pUnit = graph.unitsById[parentUId]
                    val fPerson = pUnit?.formerSpouses?.firstOrNull { canon(it.id) == formerCanon }
                    if (pUnit != null && fPerson != null) {
                        expandWingForFormer(pUnit, fPerson)
                    }
                }
            }
            if (parentUId != null) {
                graph.unitClanKey[parentUId]?.let { nextClans.add(it) }
            }
            curUnitId = parentUId
        }
        return RevealStateResult(
            nextClans, nextFolded, nextExpandedWings, nextActiveFormerIdx,
            nextClanDepth, nextClanSibPage, nextUnfoldedPaginatedKids,
            nextFoldedHomeClans, nextActiveCoParentIdx, nextFullExpandedClans
        )
    }

    /**
     * Computes the complete logical `(genRow, colSlot)` Grid Layout for [persons].
     */
    fun computeLayout(
        persons: List<Person>,
        unfoldedClanKeys: Set<String> = emptySet(),
        foldedUnionIds: Set<String> = emptySet(),
        customPositions: Map<String, CustomNodePosition> = emptyMap(),
        autoCollapseUnclaimedInLaws: Boolean = true,
        collapseFormerSpouseWings: Boolean = false,
        expandedFormerWingHubIds: Set<String> = emptySet(),
        activeFormerIndexByHub: Map<String, Int> = emptyMap(),
        paginateUnfoldedClans: Boolean = false,
        clanGenDepthByKey: Map<String, Int> = emptyMap(),
        clanSiblingPageByKey: Map<String, Int> = emptyMap(),
        clanSiblingsPerPage: Int = 2,
        unfoldedPaginatedChildUnions: Set<String> = emptySet(),
        focalPersonId: String? = null,
        foldedHomeClanKeys: Set<String> = emptySet(),
        activeCoParentIndexByHub: Map<String, Int> = emptyMap(),
        fullExpandedClanKeys: Set<String> = emptySet(),
        enableMergedClanFolding: Boolean = autoCollapseUnclaimedInLaws,
        mergedBridgePersonIds: Set<String> = emptySet(),
        showHomeClanBoxWhenOpen: Boolean = false
    ): GridLayoutResult {
        if (persons.isEmpty()) {
            return GridLayoutResult(
                nodes = emptyList(),
                nodeByPersonId = emptyMap(),
                unions = emptyList(),
                clanBoxes = emptyList(),
                generationEraLabels = emptyMap(),
                maxGenRow = 0,
                maxColSlot = 0f,
                activeUnfoldedClans = unfoldedClanKeys,
                activeFoldedUnions = foldedUnionIds,
                allUnionKeysWithChildren = emptySet(),
                clanKeysByBridgePerson = emptyMap(),
                formerSpouseWings = emptyList()
            )
        }

        val graph = buildStructuralUnits(persons, focalPersonId, activeCoParentIndexByHub, mergedBridgePersonIds)
        val eraLabels = GenerationHierarchyEngine.computeGenerationEraLabels(persons, graph.gen1Map)

        // Identify all union keys that have children in the full graph
        val allUnionKeysWithChildren = mutableSetOf<String>()
        graph.unitsById.values.forEach { u ->
            u.childUnitIdsByUnion.forEach { (uKey, kids) ->
                if (kids.isNotEmpty()) allUnionKeysWithChildren.add(uKey)
            }
        }

        // Direction 1 Smart Former-Spouse Wing visibility resolution (per remarried hub)
        val expandedHubCanons = expandedFormerWingHubIds.map { canon(it) }.toSet()
        val hiddenFormerUnionKeys = mutableSetOf<String>()
        val visibleFormerIdsByUnit = mutableMapOf<String, Pair<Set<String>, Set<String>>>()
        val collapsedLeftPillHubCanons = mutableSetOf<String>()
        val collapsedRightPillHubCanons = mutableSetOf<String>()
        val pendingWings = mutableListOf<FormerSpouseWingSpec>()

        fun resolveWingForHub(
            u: InternalUnit,
            hub: Person,
            hubFormers: List<Person>,
            side: WingSide,
            visibleFormerSet: MutableSet<String>
        ) {
            if (hubFormers.isEmpty()) return
            val needsWing = collapseFormerSpouseWings && (u.spouse != null || hubFormers.size >= 2)
            if (!needsWing) {
                hubFormers.forEach { visibleFormerSet.add(canon(it.id)) }
                return
            }

            val isExpanded = hub.id in expandedFormerWingHubIds || canon(hub.id) in expandedHubCanons
            val requestedIdx = activeFormerIndexByHub[hub.id]
                ?: activeFormerIndexByHub[canon(hub.id)]
                ?: 0
            val activeIdx = requestedIdx.coerceIn(0, hubFormers.lastIndex)

            val entries = hubFormers.map { f ->
                val fKey = formerUnionKey(u.unitId, f.id)
                val uKind = when (resolveMaritalStyle(hub, f, isFormerSlot = true)) {
                    "WIDOWED" -> UnionKind.WIDOWED
                    else -> UnionKind.ENDED
                }
                val smartLabel = if (uKind == UnionKind.WIDOWED) "Late Spouse" else "Former Spouse"
                val headerLabel = if (uKind == UnionKind.WIDOWED) "LATE SPOUSE" else "FORMER SPOUSE"
                val kidCount = u.directChildIdsByUnion[fKey]?.size ?: 0
                FormerSpouseEntry(
                    person = f,
                    unionKey = fKey,
                    unionKind = uKind,
                    smartLabel = smartLabel,
                    headerLabel = headerLabel,
                    childCount = kidCount
                )
            }

            entries.forEachIndexed { idx, entry ->
                if (isExpanded && idx == activeIdx) {
                    visibleFormerSet.add(canon(entry.person.id))
                } else {
                    hiddenFormerUnionKeys.add(entry.unionKey)
                }
            }

            if (!isExpanded) {
                if (side == WingSide.LEFT) collapsedLeftPillHubCanons.add(canon(hub.id))
                else collapsedRightPillHubCanons.add(canon(hub.id))
            }

            val collapsedLabel = if (entries.size == 1) {
                val e = entries.first()
                if (e.unionKind == UnionKind.WIDOWED) "† Late Spouse" else "× Former Spouse"
            } else {
                "${entries.size} Former Spouses"
            }
            val actionLabel = if (entries.size == 1) {
                val e = entries.first()
                if (e.unionKind == UnionKind.WIDOWED) "View Late Spouse ▸" else "View Former Spouse ▸"
            } else {
                "View ${entries.size} Former Spouses ▸"
            }

            val activeEntry = if (isExpanded) entries[activeIdx] else null
            pendingWings.add(
                FormerSpouseWingSpec(
                    hubPersonId = hub.id,
                    unitId = u.unitId,
                    side = side,
                    genRow = u.genRow,
                    entries = entries,
                    isExpanded = isExpanded,
                    activeIndex = activeIdx,
                    activeFormerId = activeEntry?.person?.id,
                    activeUnionKey = activeEntry?.unionKey,
                    collapsedLabel = collapsedLabel,
                    actionLabel = actionLabel
                )
            )
        }

        graph.unitsById.values.forEach { u ->
            val (formerLeft, formerRight) = partitionFormerSpouses(u)
            val visLeft = mutableSetOf<String>()
            val visRight = mutableSetOf<String>()
            resolveWingForHub(u, u.primary, formerLeft, WingSide.LEFT, visLeft)
            val rightHub = u.spouse
            if (rightHub != null) {
                resolveWingForHub(u, rightHub, formerRight, WingSide.RIGHT, visRight)
            }
            visibleFormerIdsByUnit[u.unitId] = visLeft to visRight
        }

        val effectiveFoldedUnionsMutable = (foldedUnionIds + hiddenFormerUnionKeys).toMutableSet()
        val unmarriedBridgeByPrimaryUnit = graph.unmarriedCoParentBridges.associateBy { it.primaryUnitId }
        val unmarriedBridgeByOtherUnit = graph.unmarriedCoParentBridges.associateBy { it.otherUnitId }

        val effectiveAutoCollapseInLaws = autoCollapseUnclaimedInLaws && enableMergedClanFolding
        val effectivePaginateClans = paginateUnfoldedClans && enableMergedClanFolding

        // Precompute progressive pagination plans for unfolded merged/in-law clans when paginateUnfoldedClans is active
        val paginatedPlanByClanKey = linkedMapOf<String, ClanPaginationPlan>()
        val paginatedPlanByBridgeUnit = linkedMapOf<String, ClanPaginationPlan>()
        val paginatedAncestorUnits = mutableSetOf<String>()

        if (effectivePaginateClans) {
            graph.inLawClans.forEach { clan ->
                val shouldShow = !effectiveAutoCollapseInLaws || clan.clanKey in unfoldedClanKeys
                if (!shouldShow) return@forEach
                if (clan.clanKey in fullExpandedClanKeys) {
                    // User tapped "Show All (+N More)" — reveal EVERY member & branch of this clan with zero hidden ghosts!
                    clan.memberUnitIds.forEach { mUid ->
                        graph.unitsById[mUid]?.childUnitIdsByUnion?.keys?.forEach { uKey ->
                            effectiveFoldedUnionsMutable.remove(uKey)
                        }
                    }
                    return@forEach
                }
                val reqDepth = (clanGenDepthByKey[clan.clanKey] ?: 1).coerceAtLeast(1)
                val reqPage = (clanSiblingPageByKey[clan.clanKey] ?: 0).coerceAtLeast(0)
                val plan = buildClanPaginationPlan(
                    graph = graph,
                    clan = clan,
                    requestedDepthRaw = reqDepth,
                    requestedSiblingPageRaw = reqPage,
                    siblingsPerPage = clanSiblingsPerPage
                )
                if (plan.maxGenDepth > 0) {
                    paginatedPlanByClanKey[clan.clanKey] = plan
                    paginatedPlanByBridgeUnit[clan.bridgeUnitId] = plan
                    paginatedAncestorUnits.addAll(plan.visibleAncestorUnits)
                    // Keep every paged sibling's own downward children cleanly folded behind +N unless user tapped it open
                    plan.visibleSiblingUnits.forEach { sibUid ->
                        val su = graph.unitsById[sibUid] ?: return@forEach
                        su.childUnitIdsByUnion.forEach { (uKey, kids) ->
                            if (kids.isNotEmpty() && uKey !in unfoldedPaginatedChildUnions) {
                                effectiveFoldedUnionsMutable.add(uKey)
                            }
                        }
                    }
                }
            }
        }
        val effectiveFoldedUnions: Set<String> = effectiveFoldedUnionsMutable

        // Determine which units are hidden by downward folded unions, collapsed former-spouse wings,
        // OR inactive Scenario-5 extra unmarried co-parents
        val hiddenUnitIds = graph.suppressedExtraCoParentUnits.toMutableSet()
        fun markSubtreeHidden(unitId: String) {
            if (!hiddenUnitIds.add(unitId)) return
            val u = graph.unitsById[unitId] ?: return
            u.childUnitIdsByUnion.values.flatten().forEach { cid ->
                markSubtreeHidden(cid)
            }
        }
        graph.unitsById.values.forEach { u ->
            u.childUnitIdsByUnion.forEach { (uKey, childIds) ->
                if (uKey in effectiveFoldedUnions) {
                    childIds.forEach { cid -> markSubtreeHidden(cid) }
                }
            }
        }

        // Determine visible roots & visible units (supporting independent Home-Clan folding as well as external clans!)
        val homeSpec = graph.homeClanSpec
        val isHomeClanFolded = homeSpec != null && effectiveAutoCollapseInLaws && homeSpec.clanKey in foldedHomeClanKeys

        val visibleUnitSet = mutableSetOf<String>()
        fun collectVisibleSubtree(unitId: String) {
            if (unitId in hiddenUnitIds || !visibleUnitSet.add(unitId)) return
            val u = graph.unitsById[unitId] ?: return
            u.childUnitIdsByUnion.forEach { (uKey, childUids) ->
                if (uKey !in effectiveFoldedUnions) {
                    childUids.forEach { cid -> collectVisibleSubtree(cid) }
                }
            }
        }
        if (isHomeClanFolded && homeSpec != null) {
            collectVisibleSubtree(homeSpec.bridgeUnitId)
        } else {
            graph.primaryRoots.forEach { rid -> collectVisibleSubtree(rid) }
        }

        // ALWAYS make BOTH unmarried biological parents (plus otherUnit's own marital children if unfolded!) visible
        graph.unmarriedCoParentBridges.forEach { br ->
            if (br.primaryUnitId in visibleUnitSet) {
                collectVisibleSubtree(br.otherUnitId)
            }
        }

        data class ActiveClanBoxSeed(
            val clanKey: String,
            val label: String,
            val memberUnits: Set<String>,
            val bridgePersonId: String,
            val bridgeUnitId: String,
            val attachSide: WingSide,
            val isUnmarriedBridge: Boolean
        )
        val activeClanBoxesRaw = mutableListOf<ActiveClanBoxSeed>()
        if (showHomeClanBoxWhenOpen && enableMergedClanFolding && !isHomeClanFolded && homeSpec != null && graph.inLawClans.isNotEmpty()) {
            val inLawReservedUnits = graph.inLawClans.flatMap { it.memberUnitIds + it.bridgeUnitId }.toSet()
            val visibleOuterHomeUnits = homeSpec.outerUnitIds.filter { it in visibleUnitSet }.toMutableSet()
            // Include internal unmarried co-parents inside the Home Clan (e.g. Grace C. Santos beside Juan R. Santos!)
            // so their Gen-1 card sits cleanly inside the Home Clan highlight frame rather than poking outside!
            graph.unmarriedCoParentBridges.forEach { br ->
                if (br.primaryUnitId in visibleOuterHomeUnits &&
                    br.otherUnitId in visibleUnitSet &&
                    br.otherUnitId !in inLawReservedUnits
                ) {
                    visibleOuterHomeUnits.add(br.otherUnitId)
                }
            }
            if (visibleOuterHomeUnits.isNotEmpty()) {
                val homeIsUnmarried = graph.unmarriedCoParentBridges.any { br ->
                    br.primaryUnitId == homeSpec.bridgeUnitId &&
                        graph.inLawClans.any { it.bridgeUnitId == br.otherUnitId && it.isUnmarriedCoParentClan }
                }
                activeClanBoxesRaw.add(
                    ActiveClanBoxSeed(
                        clanKey = homeSpec.clanKey,
                        label = "${homeSpec.surname} Clan",
                        memberUnits = visibleOuterHomeUnits,
                        bridgePersonId = homeSpec.bridgePersonId,
                        bridgeUnitId = homeSpec.bridgeUnitId,
                        attachSide = homeSpec.attachSide,
                        isUnmarriedBridge = homeIsUnmarried
                    )
                )
            }
        }
        val attachedInLawSideByPrimaryChild = mutableMapOf<String, Pair<MutableList<String>, MutableList<String>>>()
        graph.inLawClans.forEach { clan ->
            val shouldShow = !effectiveAutoCollapseInLaws || clan.clanKey in unfoldedClanKeys
            if (shouldShow) {
                val plan = paginatedPlanByClanKey[clan.clanKey]
                if (plan != null) {
                    // Progressive paginated unfolding: add ONLY requested ancestor hops + active sibling page!
                    plan.visibleAncestorUnits.forEach { ancUid -> visibleUnitSet.add(ancUid) }
                    plan.visibleSiblingUnits.forEach { sibUid -> collectVisibleSubtree(sibUid) }
                } else {
                    // Full clan unfolding (default for legacy callers, personal trees & export)
                    clan.rootUnitIds.forEach { rid -> collectVisibleSubtree(rid) }
                    val listPair = attachedInLawSideByPrimaryChild.getOrPut(clan.bridgeUnitId) {
                        mutableListOf<String>() to mutableListOf()
                    }
                    if (clan.attachSide == AttachSide.RIGHT) {
                        listPair.second.addAll(clan.rootUnitIds)
                    } else {
                        listPair.first.addAll(clan.rootUnitIds)
                    }
                }
                if (enableMergedClanFolding) {
                    // Promote any internal unmarried co-parents inside this unfolded clan into visibleUnitSet BEFORE boxing!
                    var addedInLawUnm = true
                    while (addedInLawUnm) {
                        addedInLawUnm = false
                        graph.unmarriedCoParentBridges.forEach { br ->
                            if (br.primaryUnitId in visibleUnitSet && br.otherUnitId !in visibleUnitSet) {
                                val before = visibleUnitSet.size
                                collectVisibleSubtree(br.otherUnitId)
                                if (visibleUnitSet.size > before) addedInLawUnm = true
                            }
                        }
                    }
                    val clanMemberUnits = clan.memberUnitIds.filter { it in visibleUnitSet }.toMutableSet()
                    activeClanBoxesRaw.add(
                        ActiveClanBoxSeed(
                            clanKey = clan.clanKey,
                            label = "${clan.surname} Clan",
                            memberUnits = clanMemberUnits,
                            bridgePersonId = clan.bridgePersonId,
                            bridgeUnitId = clan.bridgeUnitId,
                            attachSide = if (clan.attachSide == AttachSide.LEFT) WingSide.LEFT else WingSide.RIGHT,
                            isUnmarriedBridge = clan.isUnmarriedCoParentClan
                        )
                    )
                } else {
                    var addedInLawUnm = true
                    while (addedInLawUnm) {
                        addedInLawUnm = false
                        graph.unmarriedCoParentBridges.forEach { br ->
                            if (br.primaryUnitId in visibleUnitSet && br.otherUnitId !in visibleUnitSet) {
                                val before = visibleUnitSet.size
                                collectVisibleSubtree(br.otherUnitId)
                                if (visibleUnitSet.size > before) addedInLawUnm = true
                            }
                        }
                    }
                }
            }
        }

        // Include any floating/orphan components not in primary or in-law clans
        val visibleRootsOrdered = mutableListOf<String>()
        if (isHomeClanFolded && homeSpec != null) {
            if (homeSpec.bridgeUnitId in visibleUnitSet) visibleRootsOrdered.add(homeSpec.bridgeUnitId)
        } else {
            graph.primaryRoots.forEach { rid ->
                if (rid in visibleUnitSet) visibleRootsOrdered.add(rid)
            }
        }
        val alreadyAttachedInLawRoots = attachedInLawSideByPrimaryChild.values.flatMap { it.first + it.second }.toSet()
        // In Merged Clan Space, disconnected islands (such as unmarried co-parents or spouses of folded/paginated
        // relatives, e.g. Lorna/Grace inside folded Santos) must stay tucked with their host clan and NEVER float
        // beside the founding bridge while their connected family is folded!
        val anyClanCurrentlyFolded = enableMergedClanFolding && (
            isHomeClanFolded ||
                graph.inLawClans.any { effectiveAutoCollapseInLaws && it.clanKey !in unfoldedClanKeys } ||
                paginatedPlanByClanKey.values.any { plan ->
                    plan.clan.memberUnitIds.any { uid -> uid !in visibleUnitSet }
                }
            )
        fun personCanonsInUnits(unitIds: Set<String>): Set<String> = buildSet {
            unitIds.forEach { uid ->
                graph.unitsById[uid]?.let { u ->
                    add(canon(u.primary.id))
                    u.spouse?.let { add(canon(it.id)) }
                    u.formerSpouses.forEach { add(canon(it.id)) }
                }
            }
        }
        val currentlyVisiblePersonCanons = if (anyClanCurrentlyFolded || enableMergedClanFolding) {
            personCanonsInUnits(visibleUnitSet)
        } else {
            emptySet()
        }
        val leftClanBoxSeed = activeClanBoxesRaw.firstOrNull { it.attachSide == WingSide.LEFT }
        val rightClanBoxSeed = activeClanBoxesRaw.firstOrNull { it.attachSide == WingSide.RIGHT }
        val leftClanCanons = if (leftClanBoxSeed != null) personCanonsInUnits(leftClanBoxSeed.memberUnits) else emptySet()
        val rightClanCanons = if (rightClanBoxSeed != null) personCanonsInUnits(rightClanBoxSeed.memberUnits) else emptySet()

        fun collectIslandSubtree(rootUid: String): Set<String> {
            val islandUids = mutableSetOf<String>()
            val q = ArrayDeque<String>()
            q.add(rootUid)
            while (q.isNotEmpty()) {
                val cur = q.removeFirst()
                if (!islandUids.add(cur)) continue
                graph.unitsById[cur]?.childUnitIdsByUnion?.values?.flatten()?.forEach { q.add(it) }
            }
            return islandUids
        }
        fun isIslandLinkedToCanons(islandCanons: Set<String>, targetCanons: Set<String>): Boolean {
            if (targetCanons.isEmpty()) return false
            return islandCanons.any { ic ->
                val p = graph.byCanonId[ic] ?: return@any false
                val directNeighbors = buildList {
                    p.fatherId?.let { add(canon(it)) }
                    p.motherId?.let { add(canon(it)) }
                    p.effectiveAdoptiveFatherId()?.let { add(canon(it)) }
                    p.effectiveAdoptiveMotherId()?.let { add(canon(it)) }
                    p.spouseId?.let { add(canon(it)) }
                    p.marriageRecords.forEach { add(canon(it.spouseId)) }
                }
                if (directNeighbors.any { it in targetCanons }) return@any true
                graph.childrenOfPerson[ic].orEmpty().any { ch ->
                    canon(ch.id) in targetCanons ||
                        ch.fatherId?.let { canon(it) in targetCanons } == true ||
                        ch.motherId?.let { canon(it) in targetCanons } == true ||
                        ch.effectiveAdoptiveFatherId()?.let { canon(it) in targetCanons } == true ||
                        ch.effectiveAdoptiveMotherId()?.let { canon(it) in targetCanons } == true
                }
            }
        }
        graph.disconnectedIslandRoots.forEach { rid ->
            val islandUids = collectIslandSubtree(rid)
            val islandCanons = personCanonsInUnits(islandUids)
            if (anyClanCurrentlyFolded && !isIslandLinkedToCanons(islandCanons, currentlyVisiblePersonCanons)) {
                return@forEach
            }
            collectVisibleSubtree(rid)
            if (rid in visibleUnitSet) {
                val linkedLeft = enableMergedClanFolding && isIslandLinkedToCanons(islandCanons, leftClanCanons)
                val linkedRight = enableMergedClanFolding && isIslandLinkedToCanons(islandCanons, rightClanCanons)
                when {
                    linkedLeft && !linkedRight -> {
                        // Strictly contain Left-clan islands on the LEFT (never leak past the right bridge spouse!)
                        visibleRootsOrdered.add(0, rid)
                        if (leftClanBoxSeed != null) {
                            val idx = activeClanBoxesRaw.indexOf(leftClanBoxSeed)
                            if (idx >= 0) {
                                activeClanBoxesRaw[idx] = activeClanBoxesRaw[idx].copy(
                                    memberUnits = activeClanBoxesRaw[idx].memberUnits + islandUids.filter { it in visibleUnitSet }
                                )
                            }
                        }
                    }
                    linkedRight && !linkedLeft -> {
                        visibleRootsOrdered.add(rid)
                        if (rightClanBoxSeed != null) {
                            val idx = activeClanBoxesRaw.indexOf(rightClanBoxSeed)
                            if (idx >= 0) {
                                activeClanBoxesRaw[idx] = activeClanBoxesRaw[idx].copy(
                                    memberUnits = activeClanBoxesRaw[idx].memberUnits + islandUids.filter { it in visibleUnitSet }
                                )
                            }
                        }
                    }
                    else -> visibleRootsOrdered.add(rid)
                }
            }
        }
        // Fallback: if an unpaginated in-law root's bridge wasn't reached via primary (e.g. folded away), render at top level if unfolded
        graph.inLawClans.forEach { clan ->
            if (clan.clanKey !in paginatedPlanByClanKey && (!effectiveAutoCollapseInLaws || clan.clanKey in unfoldedClanKeys)) {
                clan.rootUnitIds.forEach { rid ->
                    if (rid in visibleUnitSet && rid !in alreadyAttachedInLawRoots && rid !in visibleRootsOrdered) {
                        visibleRootsOrdered.add(rid)
                    }
                }
            }
        }

        // Order persons horizontally inside every visible unit cleanly:
        // [Visible former spouses left of hub] + [Left partner] + [Right partner] + [Visible former spouses right of spouse]
        // For promoted unmarried co-parent units that are married to someone else (e.g. [Angelica ♥ Mark James] on RIGHT,
        // or [Wife A ♥ Father] on LEFT), orient the biological co-parent on the INNER edge facing their co-parent!
        visibleUnitSet.forEach { uid ->
            val u = graph.unitsById[uid] ?: return@forEach
            val ordered = mutableListOf<String>()
            val unmarriedOtherBr = unmarriedBridgeByOtherUnit[uid]
            val unmarriedPrimBr = unmarriedBridgeByPrimaryUnit[uid]
            val flipSpouseOrder = u.spouse != null && (
                (unmarriedOtherBr != null && (
                    (unmarriedOtherBr.otherSide == AttachSide.RIGHT && canon(unmarriedOtherBr.otherParent.id) == canon(u.spouse.id)) ||
                        (unmarriedOtherBr.otherSide == AttachSide.LEFT && canon(unmarriedOtherBr.otherParent.id) == canon(u.primary.id))
                    )) ||
                    (unmarriedPrimBr != null && (
                        (unmarriedPrimBr.otherSide == AttachSide.RIGHT && canon(unmarriedPrimBr.primaryParent.id) == canon(u.primary.id)) ||
                            (unmarriedPrimBr.otherSide == AttachSide.LEFT && canon(unmarriedPrimBr.primaryParent.id) == canon(u.spouse.id))
                        ))
                )
            val leftPartnerId = if (flipSpouseOrder) canon(u.spouse!!.id) else canon(u.primary.id)
            val rightPartnerId = if (flipSpouseOrder) canon(u.primary.id) else u.spouse?.let { canon(it.id) }
            val (formerLeft, formerRight) = partitionFormerSpouses(u)
            val (visLeft, visRight) = visibleFormerIdsByUnit[uid]
                ?: (formerLeft.map { canon(it.id) }.toSet() to formerRight.map { canon(it.id) }.toSet())

            if (flipSpouseOrder) {
                formerRight.filter { canon(it.id) in visRight }.forEach { ordered.add(canon(it.id)) }
                ordered.add(leftPartnerId)
                if (rightPartnerId != null) ordered.add(rightPartnerId)
                formerLeft.filter { canon(it.id) in visLeft }.forEach { ordered.add(canon(it.id)) }
            } else {
                formerLeft.filter { canon(it.id) in visLeft }.forEach { ordered.add(canon(it.id)) }
                ordered.add(leftPartnerId)
                if (rightPartnerId != null) ordered.add(rightPartnerId)
                formerRight.filter { canon(it.id) in visRight }.forEach { ordered.add(canon(it.id)) }
            }

            u.orderedPersonIds.clear()
            u.orderedPersonIds.addAll(ordered.distinct())
        }

        // ── Pre-plan Zero-Crossing Linked Reference Cards (Ancestry / Family Echo / NSGC Standard) ──
        // Reserve clean horizontal wing slots on anchor units BEFORE measuring/assigning subtrees so
        // every neighboring branch and parent-child column stays 100% aligned with ZERO crossing wires!
        data class PlannedLinkedRef(
            val refId: String,
            val anchorParentId: String,
            val anchorCanon: String,
            val anchorUnitId: String,
            val originParentId: String,
            val originCanon: String,
            val originUnitId: String,
            val side: AttachSide,
            val slotGap: Float,
            var isConsanguineous: Boolean,
            val childIds: MutableList<String> = mutableListOf(),
            var isPartnerMarriageRef: Boolean = false,
            var partnerMarriageStatus: String = "UNMARRIED",
            var unionKey: String? = null,
            var isFolded: Boolean = false,
            var hiddenDescendantCount: Int = 0
        )
        val preUnitByCanon = mutableMapOf<String, String>()
        visibleUnitSet.forEach { uid ->
            val u = graph.unitsById[uid] ?: return@forEach
            u.orderedPersonIds.forEach { pCanon -> preUnitByCanon[pCanon] = uid }
        }
        val visiblePersonCount = preUnitByCanon.size
        val unmarriedBridgePairKeys = graph.unmarriedCoParentBridges
            .filter { it.primaryUnitId in visibleUnitSet && it.otherUnitId in visibleUnitSet }
            .map { br ->
                val a = canon(br.primaryParent.id)
                val b = canon(br.otherParent.id)
                if (a <= b) "$a|$b" else "$b|$a"
            }.toSet()

        fun isUnitInteriorTrapped(targetUid: String): Boolean {
            if (visiblePersonCount > 10) return true
            val parentUid = graph.parentUnitOf[targetUid] ?: return false
            val parentUnit = graph.unitsById[parentUid] ?: return false
            val allVisibleSiblings = parentUnit.childUnitIdsByUnion.entries
                .filter { (uKey, _) -> uKey !in effectiveFoldedUnions && !uKey.contains("__unmarried__") }
                .flatMap { it.value }
                .filter { it in visibleUnitSet }
                .distinct()
            if (allVisibleSiblings.size >= 2) return true
            // Also check if an ancestor above targetUid already has 2+ visible sibling branches
            var cur = parentUid
            val seen = mutableSetOf(targetUid)
            while (seen.add(cur)) {
                val pOfCur = graph.parentUnitOf[cur] ?: break
                val pObj = graph.unitsById[pOfCur] ?: break
                val nonUnmSibs = pObj.childUnitIdsByUnion.entries
                    .filter { (uKey, _) -> uKey !in effectiveFoldedUnions && !uKey.contains("__unmarried__") }
                    .flatMap { it.value }
                    .filter { it in visibleUnitSet }
                    .distinct()
                if (nonUnmSibs.size >= 2) return true
                cur = pOfCur
            }
            return false
        }

        // Evaluate Adaptive Direction D Cross-Gen Marriages dynamically on EVERY rebuild
        // (`+ Child`, `+ Spouse`, `Add Member`, `+2` pagination fold/unfold):
        //  - Compact & unobstructed outer corridor -> `useDirectCorridor = true` (0 clones, 90° Gold ♥ corridor)
        //  - Dense or interior-trapped multi-branch tree -> `useDirectCorridor = false` (Intact Partner Reference Slot)
        data class PlannedCrossGenMarriage(
            val pairKey: String,
            val upperSpouse: Person,
            val lowerSpouse: Person,
            val coParentAnchor: Person,
            val upperUid: String,
            val lowerUid: String,
            val upperCanon: String,
            val lowerCanon: String,
            val isLegallyMarried: Boolean,
            val marriageStatus: String,
            val useDirectCorridor: Boolean,
            val sharedChildIds: List<String>,
            val unionKey: String,
            val isFolded: Boolean,
            val hiddenDescendantCount: Int
        )
        val plannedCrossGenMarriages = mutableListOf<PlannedCrossGenMarriage>()
        val directCorridorCrossGenPairKeys = mutableSetOf<String>()
        val partnerRefCrossGenPairKeys = mutableMapOf<String, PlannedCrossGenMarriage>()

        graph.crossGenInLawMarriages.forEach { cgm ->
            val uCanon = canon(cgm.upperSpouseId)
            val lCanon = canon(cgm.lowerSpouseId)
            val aCanon = canon(cgm.coParentAnchorId)
            val uUid = preUnitByCanon[uCanon] ?: return@forEach
            val lUid = preUnitByCanon[lCanon] ?: return@forEach
            val uObj = graph.byCanonId[uCanon] ?: return@forEach
            val lObj = graph.byCanonId[lCanon] ?: return@forEach
            val aObj = graph.byCanonId[aCanon] ?: return@forEach
            val uUnit = graph.unitsById[uUid] ?: return@forEach
            val lUnit = graph.unitsById[lUid] ?: return@forEach
            if (uUnit.genRow >= lUnit.genRow) return@forEach

            val pKey = if (uCanon <= lCanon) "$uCanon|$lCanon" else "$lCanon|$uCanon"
            val isMarried = pKey in graph.crossGenLegallyMarriedPairKeys
            val mStatus = if (isMarried) resolveMaritalStyle(lObj, uObj, isFormerSlot = false) else "UNMARRIED"
            val sharedKids = persons.filter { ch ->
                val fC = canon(ch.effectiveBiologicalFatherId())
                val mC = canon(ch.effectiveBiologicalMotherId())
                (fC == uCanon && mC == lCanon) || (fC == lCanon && mC == uCanon)
            }.sortedWith { a, b -> BirthOrderEngine.compareSiblings(a, b) }
            val sharedKidIds = sharedKids.map { it.id }
            val lowerMainUnionKey = mainUnionKey(lUid)
            val isFolded = lowerMainUnionKey in effectiveFoldedUnions
            val sharedKidUids = sharedKids.mapNotNull { graph.personToUnitId[canon(it.id)] }.distinct()
            val hiddenCount = if (isFolded) countDescendantPeople(sharedKidUids, graph.unitsById) else 0
            val trapped = isUnitInteriorTrapped(lUid) || lUnit.spouse != null
            val useDirect = !trapped

            val planned = PlannedCrossGenMarriage(
                pairKey = pKey,
                upperSpouse = uObj,
                lowerSpouse = lObj,
                coParentAnchor = aObj,
                upperUid = uUid,
                lowerUid = lUid,
                upperCanon = uCanon,
                lowerCanon = lCanon,
                isLegallyMarried = isMarried,
                marriageStatus = mStatus,
                useDirectCorridor = useDirect,
                sharedChildIds = sharedKidIds,
                unionKey = lowerMainUnionKey,
                isFolded = isFolded,
                hiddenDescendantCount = hiddenCount
            )
            plannedCrossGenMarriages.add(planned)
            if (useDirect) {
                directCorridorCrossGenPairKeys.add(pKey)
            } else {
                partnerRefCrossGenPairKeys[pKey] = planned
            }
        }

        val directLongSpanBloodPairKeys = mutableSetOf<String>()

        fun areNaturallyAdjacentSingleSiblings(uidA: String, uidB: String, fCanon: String, mCanon: String): Boolean {
            val uA = graph.unitsById[uidA] ?: return false
            val uB = graph.unitsById[uidB] ?: return false
            if (uA.spouse != null || uB.spouse != null) return false
            if (uidA in unmarriedBridgeByPrimaryUnit || uidB in unmarriedBridgeByPrimaryUnit ||
                uidA in unmarriedBridgeByOtherUnit || uidB in unmarriedBridgeByOtherUnit
            ) {
                return false
            }
            val (visLA, visRA) = visibleFormerIdsByUnit[uidA] ?: (emptySet<String>() to emptySet())
            val (visLB, visRB) = visibleFormerIdsByUnit[uidB] ?: (emptySet<String>() to emptySet())
            if (visLA.isNotEmpty() || visRA.isNotEmpty() || visLB.isNotEmpty() || visRB.isNotEmpty()) {
                return false
            }
            fun hasNonSharedVisibleChildren(unit: InternalUnit): Boolean {
                val visKids = unit.childUnitIdsByUnion.entries
                    .filter { (uKey, _) -> uKey !in effectiveFoldedUnions }
                    .flatMap { it.value }
                    .filter { it in visibleUnitSet }
                return visKids.any { kUid ->
                    val kUnit = graph.unitsById[kUid] ?: return@any false
                    val kPerson = kUnit.primary
                    val kf = canon(kPerson.effectiveBiologicalFatherId())
                    val km = canon(kPerson.effectiveBiologicalMotherId())
                    !((kf == fCanon && km == mCanon) || (kf == mCanon && km == fCanon))
                }
            }
            if (hasNonSharedVisibleChildren(uA) || hasNonSharedVisibleChildren(uB)) return false

            visibleUnitSet.forEach { pUid ->
                val pu = graph.unitsById[pUid] ?: return@forEach
                pu.childUnitIdsByUnion.values.forEach { kids ->
                    val visibleKids = kids.filter { it in visibleUnitSet }
                    val iA = visibleKids.indexOf(uidA)
                    val iB = visibleKids.indexOf(uidB)
                    if (iA >= 0 && iB >= 0 && kotlin.math.abs(iA - iB) == 1) {
                        return true
                    }
                }
            }
            return false
        }

        val plannedRefsByPairKey = linkedMapOf<String, PlannedLinkedRef>()
        val plannedRefSideUsageByAnchor = mutableMapOf<String, MutableSet<AttachSide>>()

        // 1) Reserve Intact Partner Reference Slots FIRST for dense/interior Adaptive Direction D couples
        //    so `[Son 2 ♥ Wife 2 (↗ G1)]` / `[You — Partner 4 (↗ G1)]` stays intact even when 0 children or folded!
        partnerRefCrossGenPairKeys.values.forEach { cgm ->
            val anchorUnit = graph.unitsById[cgm.lowerUid] ?: return@forEach
            val usedSides = plannedRefSideUsageByAnchor.getOrPut(cgm.lowerCanon) { mutableSetOf() }
            val preferRight = cgm.lowerSpouse.gender.equals("Male", ignoreCase = true) ||
                cgm.upperSpouse.gender.equals("Female", ignoreCase = true)
            val preferredSide = if (preferRight) AttachSide.RIGHT else AttachSide.LEFT
            val side = when {
                preferredSide !in usedSides -> preferredSide
                preferredSide == AttachSide.RIGHT && AttachSide.LEFT !in usedSides -> AttachSide.LEFT
                preferredSide == AttachSide.LEFT && AttachSide.RIGHT !in usedSides -> AttachSide.RIGHT
                else -> preferredSide
            }
            usedSides.add(side)
            val directedKey = "${cgm.lowerCanon}|${cgm.upperCanon}"
            plannedRefsByPairKey[directedKey] = PlannedLinkedRef(
                refId = "ref:${cgm.upperSpouse.id}:${cgm.lowerSpouse.id}",
                anchorParentId = cgm.lowerSpouse.id,
                anchorCanon = cgm.lowerCanon,
                anchorUnitId = cgm.lowerUid,
                originParentId = cgm.upperSpouse.id,
                originCanon = cgm.upperCanon,
                originUnitId = cgm.upperUid,
                side = side,
                slotGap = if (cgm.isLegallyMarried) 1.15f else 1.48f,
                isConsanguineous = false,
                childIds = cgm.sharedChildIds.toMutableList(),
                isPartnerMarriageRef = true,
                partnerMarriageStatus = cgm.marriageStatus,
                unionKey = cgm.unionKey,
                isFolded = cgm.isFolded,
                hiddenDescendantCount = cgm.hiddenDescendantCount
            )
        }

        preUnitByCanon.keys.forEach { cCanon ->
            val child = graph.byCanonId[cCanon] ?: return@forEach
            val fRaw = child.effectiveBiologicalFatherId()
            val mRaw = child.effectiveBiologicalMotherId()
            val fCanon = canon(fRaw)
            val mCanon = canon(mRaw)
            if (fCanon.isEmpty() || mCanon.isEmpty() || fCanon == mCanon) return@forEach
            val fUid = preUnitByCanon[fCanon] ?: return@forEach
            val mUid = preUnitByCanon[mCanon] ?: return@forEach
            if (fUid == mUid) return@forEach
            val unorderedPairKey = if (fCanon <= mCanon) "$fCanon|$mCanon" else "$mCanon|$fCanon"
            if (unorderedPairKey in unmarriedBridgePairKeys) return@forEach
            // Compact Adaptive Direction D cross-gen marriages use a direct 90° Gold ♥ corridor (ZERO clones!)
            if (unorderedPairKey in directCorridorCrossGenPairKeys) return@forEach

            val fUnit = graph.unitsById[fUid] ?: return@forEach
            val mUnit = graph.unitsById[mUid] ?: return@forEach
            if (fUnit.genRow == mUnit.genRow && areNaturallyAdjacentSingleSiblings(fUid, mUid, fCanon, mCanon)) {
                return@forEach
            }

            // Pick closer-generation parent as anchor (so reference card sits on anchor's row!)
            val (anchorCanon, anchorUid, originCanon, originUid) = when {
                fUnit.genRow > mUnit.genRow -> listOf(fCanon, fUid, mCanon, mUid)
                mUnit.genRow > fUnit.genRow -> listOf(mCanon, mUid, fCanon, fUid)
                else -> {
                    val fOwns = fUnit.directChildIdsByUnion.values.any { list -> list.any { canon(it) == cCanon } }
                    val mOwns = mUnit.directChildIdsByUnion.values.any { list -> list.any { canon(it) == cCanon } }
                    if (mOwns && !fOwns) listOf(mCanon, mUid, fCanon, fUid)
                    else listOf(fCanon, fUid, mCanon, mUid)
                }
            }

            // For compact unobstructed true lineal blood descendants (e.g. 6-person Juan G1 + Ana G3 -> Miguel G4),
            // use a clean direct 90° NSGC double-red corridor with mid-shaft tag instead of spawning a clone!
            val isChildActivelyProhibited = cCanon in graph.activeProhibitedChildCanons
            if (isChildActivelyProhibited && fUnit.genRow != mUnit.genRow && !isUnitInteriorTrapped(anchorUid)) {
                val isLineal = GenerationHierarchyEngine.isDirectAnyAncestor(originCanon, anchorCanon, graph.byCanonId) ||
                    GenerationHierarchyEngine.isDirectAnyAncestor(anchorCanon, originCanon, graph.byCanonId)
                if (isLineal) {
                    directLongSpanBloodPairKeys.add(unorderedPairKey)
                    return@forEach
                }
            }

            val anchorPerson = graph.byCanonId[anchorCanon] ?: return@forEach
            val originPerson = graph.byCanonId[originCanon] ?: return@forEach
            val anchorUnit = graph.unitsById[anchorUid] ?: return@forEach

            val directedKey = "$anchorCanon|$originCanon"
            val existing = plannedRefsByPairKey[directedKey]
            if (existing != null) {
                if (isChildActivelyProhibited && !existing.isPartnerMarriageRef) existing.isConsanguineous = true
                if (child.id !in existing.childIds) existing.childIds.add(child.id)
            } else {
                val primBridge = unmarriedBridgeByPrimaryUnit[anchorUid]?.takeIf { it.otherUnitId in visibleUnitSet }
                val otherBridge = unmarriedBridgeByOtherUnit[anchorUid]?.takeIf { it.primaryUnitId in visibleUnitSet }
                val hasUnmarriedPartnerOnRight =
                    (primBridge != null && primBridge.otherSide == AttachSide.RIGHT && canon(primBridge.primaryParent.id) == anchorCanon) ||
                        (otherBridge != null && otherBridge.otherSide == AttachSide.LEFT && canon(otherBridge.otherParent.id) == anchorCanon)
                val hasUnmarriedPartnerOnLeft =
                    (primBridge != null && primBridge.otherSide == AttachSide.LEFT && canon(primBridge.primaryParent.id) == anchorCanon) ||
                        (otherBridge != null && otherBridge.otherSide == AttachSide.RIGHT && canon(otherBridge.otherParent.id) == anchorCanon)
                val usedSides = plannedRefSideUsageByAnchor.getOrPut(anchorCanon) { mutableSetOf() }
                val leftBlocked = (anchorUnit.orderedPersonIds.size >= 2 && anchorUnit.orderedPersonIds.last() == anchorCanon) || hasUnmarriedPartnerOnLeft
                val rightBlocked = (anchorUnit.orderedPersonIds.size >= 2 && anchorUnit.orderedPersonIds.first() == anchorCanon) || hasUnmarriedPartnerOnRight
                val preferredSide = when {
                    anchorUnit.orderedPersonIds.size >= 2 && anchorUnit.orderedPersonIds.first() == anchorCanon -> AttachSide.LEFT
                    anchorUnit.orderedPersonIds.size >= 2 && anchorUnit.orderedPersonIds.last() == anchorCanon -> AttachSide.RIGHT
                    hasUnmarriedPartnerOnRight && !hasUnmarriedPartnerOnLeft -> AttachSide.LEFT
                    hasUnmarriedPartnerOnLeft && !hasUnmarriedPartnerOnRight -> AttachSide.RIGHT
                    anchorCanon in collapsedRightPillHubCanons && anchorCanon !in collapsedLeftPillHubCanons -> AttachSide.LEFT
                    else -> AttachSide.RIGHT
                }
                // If an anchor parent gets a 2nd Linked Reference Card and the opposite side is unobstructed,
                // split across LEFT & RIGHT so Ref 2's horizontal tether never slices through Ref 1's medallion!
                val side = when {
                    preferredSide !in usedSides -> preferredSide
                    preferredSide == AttachSide.RIGHT && !leftBlocked && AttachSide.LEFT !in usedSides -> AttachSide.LEFT
                    preferredSide == AttachSide.LEFT && !rightBlocked && AttachSide.RIGHT !in usedSides -> AttachSide.RIGHT
                    else -> preferredSide
                }
                usedSides.add(side)
                val isConsang = isChildActivelyProhibited
                plannedRefsByPairKey[directedKey] = PlannedLinkedRef(
                    refId = "ref:${originPerson.id}:${anchorPerson.id}",
                    anchorParentId = anchorPerson.id,
                    anchorCanon = anchorCanon,
                    anchorUnitId = anchorUid,
                    originParentId = originPerson.id,
                    originCanon = originCanon,
                    originUnitId = originUid,
                    side = side,
                    slotGap = if (isConsang) 1.08f else 1.48f,
                    isConsanguineous = isConsang,
                    childIds = mutableListOf(child.id)
                )
            }
        }

        val linkedRefLeftPadByUnitId = mutableMapOf<String, Float>()
        val linkedRefRightPadByUnitId = mutableMapOf<String, Float>()
        val linkedRefLeftPadByPersonCanon = mutableMapOf<String, Float>()
        val linkedRefRightPadByPersonCanon = mutableMapOf<String, Float>()
        val linkedRefLeftChildUnitsByAnchorUnit = mutableMapOf<String, MutableSet<String>>()
        val linkedRefRightChildUnitsByAnchorUnit = mutableMapOf<String, MutableSet<String>>()
        plannedRefsByPairKey.values.forEach { plan ->
            if (plan.side == AttachSide.LEFT) {
                linkedRefLeftPadByUnitId[plan.anchorUnitId] = (linkedRefLeftPadByUnitId[plan.anchorUnitId] ?: 0f) + plan.slotGap
                linkedRefLeftPadByPersonCanon[plan.anchorCanon] = (linkedRefLeftPadByPersonCanon[plan.anchorCanon] ?: 0f) + plan.slotGap
                val cSet = linkedRefLeftChildUnitsByAnchorUnit.getOrPut(plan.anchorUnitId) { mutableSetOf() }
                plan.childIds.forEach { cid -> graph.personToUnitId[canon(cid)]?.let { cSet.add(it) } }
            } else {
                linkedRefRightPadByUnitId[plan.anchorUnitId] = (linkedRefRightPadByUnitId[plan.anchorUnitId] ?: 0f) + plan.slotGap
                linkedRefRightPadByPersonCanon[plan.anchorCanon] = (linkedRefRightPadByPersonCanon[plan.anchorCanon] ?: 0f) + plan.slotGap
                val cSet = linkedRefRightChildUnitsByAnchorUnit.getOrPut(plan.anchorUnitId) { mutableSetOf() }
                plan.childIds.forEach { cid -> graph.personToUnitId[canon(cid)]?.let { cSet.add(it) } }
            }
        }

        fun orderChildUnitsForLinkedRefs(anchorUnitId: String, childUnitIds: List<String>): List<String> {
            val leftSet = linkedRefLeftChildUnitsByAnchorUnit[anchorUnitId]
            val rightSet = linkedRefRightChildUnitsByAnchorUnit[anchorUnitId]
            if (leftSet.isNullOrEmpty() && rightSet.isNullOrEmpty()) return childUnitIds
            val leftKids = mutableListOf<String>()
            val middleKids = mutableListOf<String>()
            val rightKids = mutableListOf<String>()
            childUnitIds.forEach { cid ->
                when {
                    leftSet != null && cid in leftSet -> leftKids.add(cid)
                    rightSet != null && cid in rightSet -> rightKids.add(cid)
                    else -> middleKids.add(cid)
                }
            }
            return leftKids + middleKids + rightKids
        }

        // ── Measure logical Grid Column spans cleanly (zero Tier-2 sibling drop, split-wing unmarried co-parents & paginated clans!) ──
        val UNMARRIED_PAIR_GAP = 0.55f
        val unitSpanMemo = mutableMapOf<String, Float>()
        fun unitWingPads(u: InternalUnit): Pair<Float, Float> {
            val leftPad = (if (canon(u.primary.id) in collapsedLeftPillHubCanons) 0.65f else 0f) +
                (linkedRefLeftPadByUnitId[u.unitId] ?: 0f)
            val rightHubCanon = canon((u.spouse ?: u.primary).id)
            val rightPad = (if (rightHubCanon in collapsedRightPillHubCanons) 0.65f else 0f) +
                (linkedRefRightPadByUnitId[u.unitId] ?: 0f)
            return leftPad to rightPad
        }

        // Forward reference wrapper so paginated clan measurement can measure visible sibling subtrees cleanly
        lateinit var measureSubtreeCols: (String, MutableSet<String>) -> Float

        fun anchorColsToOuterEdge(plan: ClanPaginationPlan): Float {
            val bUnit = graph.unitsById[plan.clan.bridgeUnitId] ?: return 1.0f
            val unitSize = bUnit.orderedPersonIds.size.coerceAtLeast(1)
            val bridgeIdx = bUnit.orderedPersonIds.indexOf(canon(plan.clan.bridgePersonId)).coerceAtLeast(0)
            return if (plan.clan.attachSide == AttachSide.RIGHT) {
                (unitSize - bridgeIdx).coerceAtLeast(1).toFloat()
            } else {
                (bridgeIdx + 1).coerceAtLeast(1).toFloat()
            }
        }

        fun measurePaginatedClanExtraCols(plan: ClanPaginationPlan, bridgeSelfCols: Float, visiting: MutableSet<String>): Float {
            val visibleSibs = plan.visibleSiblingUnits.filter { it in visibleUnitSet }
            var sibsSpan = 0f
            if (visibleSibs.isNotEmpty()) {
                visibleSibs.forEach { sibUid ->
                    sibsSpan += 0.35f + measureSubtreeCols(sibUid, visiting)
                }
            } else if (plan.allSiblingUnits.isNotEmpty()) {
                // Clean grid space beside the bridge parent unit for the inline "+N Siblings ▸" pill
                sibsSpan = 0.95f
            }
            var maxHopSpan = 0f
            (1..plan.requestedDepth).forEach { h ->
                val hopUnits = plan.ancestorsByHop[h].orEmpty().filter { it in visibleUnitSet }
                if (hopUnits.isNotEmpty()) {
                    var rowW = 0f
                    hopUnits.forEachIndexed { idx, ancUid ->
                        if (idx > 0) rowW += 0.45f
                        rowW += (graph.unitsById[ancUid]?.orderedPersonIds?.size ?: 1).coerceAtLeast(1).toFloat()
                    }
                    if (rowW > maxHopSpan) maxHopSpan = rowW
                }
            }
            val anchorCols = anchorColsToOuterEdge(plan)
            val totalFromAnchor = maxOf(anchorCols + sibsSpan, maxHopSpan)
            return (totalFromAnchor - anchorCols).coerceAtLeast(0f)
        }

        fun measureExternalWingForUnit(unitId: String, side: AttachSide, visiting: MutableSet<String>): Float {
            val u = graph.unitsById[unitId] ?: return 0f
            var extra = 0f
            val plan = paginatedPlanByBridgeUnit[unitId]
            if (plan != null && plan.clan.attachSide == side) {
                extra += measurePaginatedClanExtraCols(plan, u.orderedPersonIds.size.coerceAtLeast(1).toFloat(), visiting)
            }
            val attached = attachedInLawSideByPrimaryChild[unitId]
            val legacyRoots = if (side == AttachSide.LEFT) attached?.first else attached?.second
            legacyRoots?.forEach { rootId ->
                extra += measureSubtreeCols(rootId, visiting) + 0.45f
            }
            return extra
        }

        fun buildOrderedUnmarriedChildGroups(
            primUnit: InternalUnit,
            otherUnit: InternalUnit,
            bridge: UnmarriedCoParentBridgeInternal
        ): List<Pair<String, List<String>>> {
            val sharedSet = bridge.sharedChildUnitIds.toSet()
            val primRaw = getVisibleChildrenGroupedByUnion(primUnit, visibleUnitSet, effectiveFoldedUnions)
            val primOwn = mutableListOf<Pair<String, List<String>>>()
            val sharedVisible = mutableListOf<String>()
            primRaw.forEach { (uKey, kids) ->
                val nonShared = orderChildUnitsForLinkedRefs(primUnit.unitId, kids.filter { it !in sharedSet })
                val shared = kids.filter { it in sharedSet }
                if (nonShared.isNotEmpty()) primOwn.add(uKey to nonShared)
                shared.forEach { if (it !in sharedVisible) sharedVisible.add(it) }
            }
            val otherOwn = getVisibleChildrenGroupedByUnion(otherUnit, visibleUnitSet, effectiveFoldedUnions)
                .map { (uKey, kids) -> uKey to orderChildUnitsForLinkedRefs(otherUnit.unitId, kids) }
            val out = mutableListOf<Pair<String, List<String>>>()
            if (bridge.otherSide == AttachSide.RIGHT) {
                out.addAll(primOwn)
                if (sharedVisible.isNotEmpty()) out.add(bridge.pairKey to sharedVisible)
                out.addAll(otherOwn)
            } else {
                out.addAll(otherOwn)
                if (sharedVisible.isNotEmpty()) out.add(bridge.pairKey to sharedVisible)
                out.addAll(primOwn)
            }
            return out
        }

        // Precompute ancestor chains above any paired in-law clan bridge so Home-clan ancestors
        // (e.g., Ramon ♥ Lilia above Leon ♥ Carmella, or Grace + Juan ♥ Maria above Carmella) stay
        // strictly on their own side of the bridge meridian — BOTH when one clan is open AND when both are open!
        val ancestorOfOpenRightBridge = mutableMapOf<String, String>() // ancestorUid -> bridgeUid
        val ancestorOfOpenLeftBridge = mutableMapOf<String, String>()  // ancestorUid -> bridgeUid
        graph.inLawClans.forEach { clan ->
            val isOpen = !effectiveAutoCollapseInLaws || clan.clanKey in unfoldedClanKeys
            val isPairedWithOpenHome = showHomeClanBoxWhenOpen && enableMergedClanFolding && !isHomeClanFolded &&
                homeSpec != null && clan.bridgeUnitId == homeSpec.bridgeUnitId
            if (!isOpen && !isPairedWithOpenHome) return@forEach
            val targetMap = if (clan.attachSide == AttachSide.RIGHT) ancestorOfOpenRightBridge else ancestorOfOpenLeftBridge
            var walk = graph.parentUnitOf[clan.bridgeUnitId]
            val seen = mutableSetOf<String>()
            while (walk != null && seen.add(walk)) {
                if (walk in graph.primaryUnits) {
                    targetMap.putIfAbsent(walk, clan.bridgeUnitId)
                }
                walk = graph.parentUnitOf[walk]
            }
        }

        measureSubtreeCols = { unitId, visiting ->
            unitSpanMemo[unitId] ?: if (unitId !in visibleUnitSet || !visiting.add(unitId)) {
                0f
            } else {
                val u = graph.unitsById[unitId]
                if (u == null) {
                    visiting.remove(unitId)
                    0f
                } else {
                    val (wingPadL, wingPadR) = unitWingPads(u)
                    val ownCols = u.orderedPersonIds.size.coerceAtLeast(1).toFloat() + wingPadL + wingPadR

                    val unmarriedBridge = unmarriedBridgeByPrimaryUnit[unitId]?.takeIf { it.otherUnitId in visibleUnitSet }
                    val total = if (unmarriedBridge != null) {
                        val otherUnit = graph.unitsById[unmarriedBridge.otherUnitId]!!
                        val (oPadL, oPadR) = unitWingPads(otherUnit)
                        val otherOwnCols = otherUnit.orderedPersonIds.size.coerceAtLeast(1).toFloat() + oPadL + oPadR
                        val orderedGroups = buildOrderedUnmarriedChildGroups(u, otherUnit, unmarriedBridge)
                        var childSpanSum = 0f
                        var hasAnyChild = false
                        orderedGroups.forEach { (_, groupKids) ->
                            if (groupKids.isEmpty()) return@forEach
                            if (hasAnyChild) childSpanSum += 0.55f
                            groupKids.forEachIndexed { idx, cid ->
                                if (idx > 0) childSpanSum += 0.35f
                                childSpanSum += measureSubtreeCols(cid, visiting)
                            }
                            hasAnyChild = true
                        }
                        val otherClanExtra = measureExternalWingForUnit(unmarriedBridge.otherUnitId, unmarriedBridge.otherSide, visiting)
                        val primOwnClanExtra = measureExternalWingForUnit(
                            unitId,
                            if (unmarriedBridge.otherSide == AttachSide.RIGHT) AttachSide.LEFT else AttachSide.RIGHT,
                            visiting
                        )
                        val pairTopSpan = ownCols + UNMARRIED_PAIR_GAP + otherOwnCols
                        val corePair = maxOf(pairTopSpan, childSpanSum)
                        corePair + otherClanExtra + primOwnClanExtra
                    } else {
                        val childGroups = getVisibleChildrenGroupedByUnion(u, visibleUnitSet, effectiveFoldedUnions)
                            .map { (uKey, kids) -> uKey to orderChildUnitsForLinkedRefs(unitId, kids) }
                        var childSpanSum = 0f
                        var hasAnyChild = false
                        childGroups.forEach { (_, groupKids) ->
                            if (groupKids.isEmpty()) return@forEach
                            if (hasAnyChild) childSpanSum += 0.55f
                            groupKids.forEachIndexed { idx, cid ->
                                if (idx > 0) childSpanSum += 0.35f
                                childSpanSum += measureSubtreeCols(cid, visiting)
                            }
                            hasAnyChild = true
                        }
                        val extraLeft = measureExternalWingForUnit(unitId, AttachSide.LEFT, visiting)
                        val extraRight = measureExternalWingForUnit(unitId, AttachSide.RIGHT, visiting)
                        val ownPeopleCols = u.orderedPersonIds.size.coerceAtLeast(1).toFloat()
                        val childCountAll = childGroups.sumOf { it.second.size }
                        val onlyChildBridgePadL = if (unitId in ancestorOfOpenRightBridge && childCountAll == 1 && ownPeopleCols > 1f) (ownPeopleCols - 1f) else 0f
                        val onlyChildBridgePadR = if (unitId in ancestorOfOpenLeftBridge && childCountAll == 1 && ownPeopleCols > 1f) (ownPeopleCols - 1f) else 0f
                        val core = maxOf(ownCols, childSpanSum + onlyChildBridgePadL + onlyChildBridgePadR)
                        core + extraLeft + extraRight
                    }
                    visiting.remove(unitId)
                    u.spanCols = total
                    unitSpanMemo[unitId] = total
                    total
                }
            }
        }

        // ── Recursively Assign Logical Grid Columns (GenRow locked strictly, split-wing unmarried co-parents & paginated clans!) ──
        val unitLeftCol = mutableMapOf<String, Float>()
        val unitOwnStartCol = mutableMapOf<String, Float>()
        val assignedUnits = mutableSetOf<String>()
        val clanSiblingPillColByKey = mutableMapOf<String, Pair<Float, Int>>() // clanKey -> (colSlot, rawGenRow)

        lateinit var assignUnitCols: (String, Float) -> Unit

        fun assignPaginatedClanWing(plan: ClanPaginationPlan, bridgeAnchorCol: Float) {
            val side = plan.clan.attachSide
            val visibleSibs = plan.visibleSiblingUnits.filter { it in visibleUnitSet }
            val bridgeGenRow = graph.unitsById[plan.clan.bridgeUnitId]?.genRow ?: 0
            val outerEdgeCols = anchorColsToOuterEdge(plan)

            if (side == AttachSide.RIGHT) {
                // Strictly RIGHT of bridgeAnchorCol (and siblings strictly RIGHT of bridge unit's outer edge, e.g. Mark James!)
                val unitOuterRight = bridgeAnchorCol + outerEdgeCols
                var sibCursor = unitOuterRight + 0.35f
                var sibSpanRight = unitOuterRight
                if (visibleSibs.isNotEmpty()) {
                    visibleSibs.forEachIndexed { idx, sibUid ->
                        if (idx > 0) sibCursor += 0.35f
                        val sw = measureSubtreeCols(sibUid, mutableSetOf())
                        assignUnitCols(sibUid, sibCursor)
                        sibCursor += sw
                    }
                    sibSpanRight = sibCursor
                    clanSiblingPillColByKey[plan.clan.clanKey] = (sibSpanRight - 0.5f) to bridgeGenRow
                } else if (plan.allSiblingUnits.isNotEmpty()) {
                    clanSiblingPillColByKey[plan.clan.clanKey] = (unitOuterRight + 0.15f) to bridgeGenRow
                }

                // Assign ancestor hops upward, strictly clamped >= bridgeAnchorCol
                var prevCenter = (bridgeAnchorCol + sibSpanRight) / 2f
                (1..plan.requestedDepth).forEach { h ->
                    val hopUnits = plan.ancestorsByHop[h].orEmpty().filter { it in visibleUnitSet && it !in assignedUnits }
                    if (hopUnits.isEmpty()) return@forEach
                    var hopW = 0f
                    hopUnits.forEachIndexed { idx, ancUid ->
                        if (idx > 0) hopW += 0.45f
                        hopW += (graph.unitsById[ancUid]?.orderedPersonIds?.size ?: 1).coerceAtLeast(1).toFloat()
                    }
                    var cursor = (prevCenter - hopW / 2f).coerceAtLeast(bridgeAnchorCol)
                    val rowStart = cursor
                    hopUnits.forEachIndexed { idx, ancUid ->
                        if (idx > 0) cursor += 0.45f
                        val uw = (graph.unitsById[ancUid]?.orderedPersonIds?.size ?: 1).coerceAtLeast(1).toFloat()
                        assignedUnits.add(ancUid)
                        unitLeftCol[ancUid] = cursor
                        unitOwnStartCol[ancUid] = cursor
                        cursor += uw
                    }
                    prevCenter = (rowStart + cursor) / 2f
                }
            } else {
                // Strictly LEFT of bridgeAnchorCol + 1.0f (and siblings strictly LEFT of bridge unit's outer left edge!)
                val anchorRightEdge = bridgeAnchorCol + 1.0f
                val unitOuterLeft = anchorRightEdge - outerEdgeCols
                var sibSpanLeft = unitOuterLeft
                if (visibleSibs.isNotEmpty()) {
                    var totalSibW = 0f
                    visibleSibs.forEachIndexed { idx, sibUid ->
                        if (idx > 0) totalSibW += 0.35f
                        totalSibW += measureSubtreeCols(sibUid, mutableSetOf())
                    }
                    var sibCursor = unitOuterLeft - 0.35f - totalSibW
                    sibSpanLeft = sibCursor
                    visibleSibs.forEachIndexed { idx, sibUid ->
                        if (idx > 0) sibCursor += 0.35f
                        val sw = measureSubtreeCols(sibUid, mutableSetOf())
                        assignUnitCols(sibUid, sibCursor)
                        sibCursor += sw
                    }
                    clanSiblingPillColByKey[plan.clan.clanKey] = (sibSpanLeft + 0.5f) to bridgeGenRow
                } else if (plan.allSiblingUnits.isNotEmpty()) {
                    clanSiblingPillColByKey[plan.clan.clanKey] = (unitOuterLeft - 1.15f) to bridgeGenRow
                }

                // Assign ancestor hops upward, strictly clamped so rightEdge <= anchorRightEdge
                var prevCenter = (sibSpanLeft + anchorRightEdge) / 2f
                (1..plan.requestedDepth).forEach { h ->
                    val hopUnits = plan.ancestorsByHop[h].orEmpty().filter { it in visibleUnitSet && it !in assignedUnits }
                    if (hopUnits.isEmpty()) return@forEach
                    var hopW = 0f
                    hopUnits.forEachIndexed { idx, ancUid ->
                        if (idx > 0) hopW += 0.45f
                        hopW += (graph.unitsById[ancUid]?.orderedPersonIds?.size ?: 1).coerceAtLeast(1).toFloat()
                    }
                    var cursor = (prevCenter - hopW / 2f).coerceAtMost(anchorRightEdge - hopW)
                    val rowStart = cursor
                    hopUnits.forEachIndexed { idx, ancUid ->
                        if (idx > 0) cursor += 0.45f
                        val uw = (graph.unitsById[ancUid]?.orderedPersonIds?.size ?: 1).coerceAtLeast(1).toFloat()
                        assignedUnits.add(ancUid)
                        unitLeftCol[ancUid] = cursor
                        unitOwnStartCol[ancUid] = cursor
                        cursor += uw
                    }
                    prevCenter = (rowStart + cursor) / 2f
                }
            }
        }

        assignUnitCols = { unitId, startCol ->
            if (unitId in visibleUnitSet && assignedUnits.add(unitId)) {
                val u = graph.unitsById[unitId]
                if (u != null) {
                    val unmarriedBridge = unmarriedBridgeByPrimaryUnit[unitId]?.takeIf { it.otherUnitId in visibleUnitSet }
                    if (unmarriedBridge != null) {
                        // Split-wing Unmarried Co-Parent layout (supports single+single, single+married, AND married+married!)
                        val otherUid = unmarriedBridge.otherUnitId
                        val otherUnit = graph.unitsById[otherUid]!!
                        val otherSide = unmarriedBridge.otherSide
                        val (pPadL, pPadR) = unitWingPads(u)
                        val (oPadL, oPadR) = unitWingPads(otherUnit)
                        val primPeopleCols = u.orderedPersonIds.size.coerceAtLeast(1).toFloat()
                        val otherPeopleCols = otherUnit.orderedPersonIds.size.coerceAtLeast(1).toFloat()
                        val primCols = primPeopleCols + pPadL + pPadR
                        val otherCols = otherPeopleCols + oPadL + oPadR
                        val otherExtra = measureExternalWingForUnit(otherUid, otherSide, mutableSetOf())
                        val primOppositeSide = if (otherSide == AttachSide.RIGHT) AttachSide.LEFT else AttachSide.RIGHT
                        val primExtra = measureExternalWingForUnit(unitId, primOppositeSide, mutableSetOf())

                        val orderedChildGroups = buildOrderedUnmarriedChildGroups(u, otherUnit, unmarriedBridge)
                        var childSpanSum = 0f
                        var hasAnyChild = false
                        val groupSpans = mutableListOf<Triple<String, List<String>, Float>>()
                        orderedChildGroups.forEach { (uKey, groupKids) ->
                            if (groupKids.isEmpty()) return@forEach
                            if (hasAnyChild) childSpanSum += 0.55f
                            var gSpan = 0f
                            groupKids.forEachIndexed { idx, cid ->
                                if (idx > 0) gSpan += 0.35f
                                gSpan += measureSubtreeCols(cid, mutableSetOf())
                            }
                            groupSpans.add(Triple(uKey, groupKids, gSpan))
                            childSpanSum += gSpan
                            hasAnyChild = true
                        }

                        val pairTopSpan = primCols + UNMARRIED_PAIR_GAP + otherCols
                        val corePairWidth = maxOf(pairTopSpan, childSpanSum)

                        var curCol = startCol
                        if (otherSide == AttachSide.RIGHT) {
                            // [primExtra on Left if any] -> [corePair: primUnit (Left) + gap + otherUnit (Right)] -> [otherExtra on Right]
                            val primPlanL = paginatedPlanByBridgeUnit[unitId]?.takeIf { it.clan.attachSide == AttachSide.LEFT }
                            if (primPlanL != null) {
                                curCol += primExtra
                            } else {
                                attachedInLawSideByPrimaryChild[unitId]?.first?.forEach { leftClanRoot ->
                                    val w = measureSubtreeCols(leftClanRoot, mutableSetOf())
                                    assignUnitCols(leftClanRoot, curCol)
                                    curCol += w + 0.45f
                                }
                            }
                            val coreStart = curCol
                            val defaultPairLeft = coreStart + (corePairWidth - pairTopSpan) / 2f
                            val minPairLeft = coreStart
                            val maxPairLeft = (coreStart + corePairWidth - pairTopSpan).coerceAtLeast(minPairLeft)
                            val gapCenterOffset = primCols + UNMARRIED_PAIR_GAP / 2f

                            // Lay out Left (primUnit own kids) -> Center (shared unmarried kids) -> Right (otherUnit marital kids)
                            val onlySharedKids = groupSpans.size == 1 && groupSpans.first().first == unmarriedBridge.pairKey
                            var childCursor = if (onlySharedKids && childSpanSum < pairTopSpan) {
                                (defaultPairLeft + gapCenterOffset - childSpanSum / 2f)
                                    .coerceIn(coreStart, (coreStart + corePairWidth - childSpanSum).coerceAtLeast(coreStart))
                            } else {
                                coreStart + (corePairWidth - childSpanSum) / 2f
                            }
                            var sharedRange: Pair<Float, Float>? = null
                            groupSpans.forEachIndexed { gIdx, (gKey, groupKids, _) ->
                                if (gIdx > 0) childCursor += 0.55f
                                val gStart = childCursor
                                groupKids.forEachIndexed { idx, cid ->
                                    if (idx > 0) childCursor += 0.35f
                                    val cw = measureSubtreeCols(cid, mutableSetOf())
                                    assignUnitCols(cid, childCursor)
                                    childCursor += cw
                                }
                                if (gKey == unmarriedBridge.pairKey) {
                                    sharedRange = gStart to childCursor
                                }
                            }

                            val rawPairLeft = if (sharedRange != null && !onlySharedKids) {
                                val sharedMid = (sharedRange!!.first + sharedRange!!.second) / 2f
                                (sharedMid - gapCenterOffset).coerceIn(minPairLeft, maxPairLeft)
                            } else {
                                defaultPairLeft
                            }
                            val pairLeft = when {
                                unitId in ancestorOfOpenRightBridge -> {
                                    val bOwn = unitOwnStartCol[ancestorOfOpenRightBridge[unitId]!!]
                                    if (bOwn != null) rawPairLeft.coerceAtMost(bOwn - (pairTopSpan - 1f)) else rawPairLeft
                                }
                                unitId in ancestorOfOpenLeftBridge -> {
                                    val bUid = ancestorOfOpenLeftBridge[unitId]!!
                                    val bOwn = unitOwnStartCol[bUid]
                                    val bSize = graph.unitsById[bUid]?.orderedPersonIds?.size?.coerceAtLeast(1) ?: 1
                                    if (bOwn != null) rawPairLeft.coerceAtLeast(bOwn + (bSize - 1).toFloat()) else rawPairLeft
                                }
                                else -> rawPairLeft
                            }
                            val primStart = pairLeft + pPadL
                            val otherStart = pairLeft + primCols + UNMARRIED_PAIR_GAP + oPadL

                            unitLeftCol[unitId] = coreStart
                            unitOwnStartCol[unitId] = primStart
                            assignedUnits.add(otherUid)
                            unitLeftCol[otherUid] = otherStart
                            unitOwnStartCol[otherUid] = otherStart

                            // Assign Mother's unfolded clan strictly RIGHTWARD from Angelica (otherStart)
                            // — or directly centered ABOVE lifted in-law parent (e.g. Reyes Sr. ♥ Reyes Sra. above Clara!)
                            val otherPlan = paginatedPlanByBridgeUnit[otherUid]
                            if (otherPlan != null) {
                                assignPaginatedClanWing(otherPlan, otherStart)
                            } else {
                                var rCur = maxOf(coreStart + corePairWidth, otherStart + otherPeopleCols)
                                attachedInLawSideByPrimaryChild[otherUid]?.second?.forEach { rightClanRoot ->
                                    val rootUnitObj = graph.unitsById[rightClanRoot]
                                    val rootHasOnlyBridgeChild = rootUnitObj != null &&
                                        rootUnitObj.genRow < otherUnit.genRow &&
                                        getVisibleChildrenOrdered(rootUnitObj, visibleUnitSet, effectiveFoldedUnions).isEmpty()
                                    val w = measureSubtreeCols(rightClanRoot, mutableSetOf())
                                    if (rootHasOnlyBridgeChild) {
                                        val centeredCol = (otherStart + (otherPeopleCols - w) / 2f).coerceAtLeast(otherStart - 0.5f)
                                        assignUnitCols(rightClanRoot, centeredCol)
                                    } else {
                                        rCur += 0.45f
                                        assignUnitCols(rightClanRoot, rCur)
                                        rCur += w
                                    }
                                }
                            }
                            primPlanL?.let { pPlan ->
                                assignPaginatedClanWing(pPlan, primStart)
                            }
                        } else {
                            // [otherExtra on Left] -> [corePair: otherUnit (Left) + gap + primUnit (Right)] -> [primExtra on Right]
                            val otherPlan = paginatedPlanByBridgeUnit[otherUid]
                            val deferredCenteredLeftRoots = mutableListOf<String>()
                            if (otherPlan == null) {
                                attachedInLawSideByPrimaryChild[otherUid]?.first?.forEach { leftClanRoot ->
                                    val rootUnitObj = graph.unitsById[leftClanRoot]
                                    val rootHasOnlyBridgeChild = rootUnitObj != null &&
                                        rootUnitObj.genRow < otherUnit.genRow &&
                                        getVisibleChildrenOrdered(rootUnitObj, visibleUnitSet, effectiveFoldedUnions).isEmpty()
                                    if (rootHasOnlyBridgeChild) {
                                        deferredCenteredLeftRoots.add(leftClanRoot)
                                    } else {
                                        val w = measureSubtreeCols(leftClanRoot, mutableSetOf())
                                        assignUnitCols(leftClanRoot, curCol)
                                        curCol += w + 0.45f
                                    }
                                }
                            } else {
                                curCol += otherExtra
                            }
                            val coreStart = curCol
                            val defaultPairLeft = coreStart + (corePairWidth - pairTopSpan) / 2f
                            val minPairLeft = coreStart
                            val maxPairLeft = (coreStart + corePairWidth - pairTopSpan).coerceAtLeast(minPairLeft)
                            val gapCenterOffset = otherCols + UNMARRIED_PAIR_GAP / 2f

                            // Lay out Left (otherUnit marital/solo kids) -> Center (shared unmarried kids) -> Right (primUnit own kids)
                            val onlySharedKids = groupSpans.size == 1 && groupSpans.first().first == unmarriedBridge.pairKey
                            var childCursor = if (onlySharedKids && childSpanSum < pairTopSpan) {
                                (defaultPairLeft + gapCenterOffset - childSpanSum / 2f)
                                    .coerceIn(coreStart, (coreStart + corePairWidth - childSpanSum).coerceAtLeast(coreStart))
                            } else {
                                coreStart + (corePairWidth - childSpanSum) / 2f
                            }
                            var sharedRange: Pair<Float, Float>? = null
                            groupSpans.forEachIndexed { gIdx, (gKey, groupKids, _) ->
                                if (gIdx > 0) childCursor += 0.55f
                                val gStart = childCursor
                                groupKids.forEachIndexed { idx, cid ->
                                    if (idx > 0) childCursor += 0.35f
                                    val cw = measureSubtreeCols(cid, mutableSetOf())
                                    assignUnitCols(cid, childCursor)
                                    childCursor += cw
                                }
                                if (gKey == unmarriedBridge.pairKey) {
                                    sharedRange = gStart to childCursor
                                }
                            }

                            val rawPairLeft = if (sharedRange != null && !onlySharedKids) {
                                val sharedMid = (sharedRange!!.first + sharedRange!!.second) / 2f
                                (sharedMid - gapCenterOffset).coerceIn(minPairLeft, maxPairLeft)
                            } else {
                                defaultPairLeft
                            }
                            val pairLeft = when {
                                unitId in ancestorOfOpenRightBridge -> {
                                    val bOwn = unitOwnStartCol[ancestorOfOpenRightBridge[unitId]!!]
                                    if (bOwn != null) rawPairLeft.coerceAtMost(bOwn - (pairTopSpan - 1f)) else rawPairLeft
                                }
                                unitId in ancestorOfOpenLeftBridge -> {
                                    val bUid = ancestorOfOpenLeftBridge[unitId]!!
                                    val bOwn = unitOwnStartCol[bUid]
                                    val bSize = graph.unitsById[bUid]?.orderedPersonIds?.size?.coerceAtLeast(1) ?: 1
                                    if (bOwn != null) rawPairLeft.coerceAtLeast(bOwn + (bSize - 1).toFloat()) else rawPairLeft
                                }
                                else -> rawPairLeft
                            }
                            val otherStart = pairLeft + oPadL
                            val primStart = pairLeft + otherCols + UNMARRIED_PAIR_GAP + pPadL

                            assignedUnits.add(otherUid)
                            unitLeftCol[otherUid] = otherStart
                            unitOwnStartCol[otherUid] = otherStart
                            unitLeftCol[unitId] = coreStart
                            unitOwnStartCol[unitId] = primStart

                            if (otherPlan != null) {
                                assignPaginatedClanWing(otherPlan, otherStart + otherPeopleCols - 1f)
                            } else if (deferredCenteredLeftRoots.isNotEmpty()) {
                                deferredCenteredLeftRoots.forEach { leftClanRoot ->
                                    val w = measureSubtreeCols(leftClanRoot, mutableSetOf())
                                    val centeredCol = (otherStart + (otherPeopleCols - w) / 2f).coerceAtMost(otherStart + 0.5f)
                                    assignUnitCols(leftClanRoot, centeredCol)
                                }
                            }
                            val primPlan = paginatedPlanByBridgeUnit[unitId]?.takeIf { it.clan.attachSide == AttachSide.RIGHT }
                            if (primPlan != null) {
                                assignPaginatedClanWing(primPlan, primStart + primPeopleCols - 1f)
                            } else {
                                var rCur = coreStart + corePairWidth
                                attachedInLawSideByPrimaryChild[unitId]?.second?.forEach { rightClanRoot ->
                                    rCur += 0.45f
                                    val w = measureSubtreeCols(rightClanRoot, mutableSetOf())
                                    assignUnitCols(rightClanRoot, rCur)
                                    rCur += w
                                }
                            }
                        }
                    } else {
                        val attached = attachedInLawSideByPrimaryChild[unitId]
                        val ownPlan = paginatedPlanByBridgeUnit[unitId]
                        var curCol = startCol

                        if (ownPlan != null && ownPlan.clan.attachSide == AttachSide.LEFT) {
                            curCol += measurePaginatedClanExtraCols(ownPlan, u.orderedPersonIds.size.coerceAtLeast(1).toFloat(), mutableSetOf())
                        }
                        attached?.first?.forEach { leftClanRoot ->
                            val w = measureSubtreeCols(leftClanRoot, mutableSetOf())
                            assignUnitCols(leftClanRoot, curCol)
                            curCol += w + 0.45f
                        }

                        val childGroups = getVisibleChildrenGroupedByUnion(u, visibleUnitSet, effectiveFoldedUnions)
                            .map { (uKey, kids) -> uKey to orderChildUnitsForLinkedRefs(unitId, kids) }
                        val (wingPadL, wingPadR) = unitWingPads(u)
                        val ownPeopleCols = u.orderedPersonIds.size.coerceAtLeast(1).toFloat()
                        val ownTotalCols = ownPeopleCols + wingPadL + wingPadR

                        var childSpanSum = 0f
                        var hasAnyChild = false
                        val groupSpans = mutableListOf<Triple<String, List<String>, Float>>()
                        childGroups.forEach { (uKey, groupKids) ->
                            if (groupKids.isEmpty()) return@forEach
                            if (hasAnyChild) childSpanSum += 0.55f
                            var gSpan = 0f
                            groupKids.forEachIndexed { idx, cid ->
                                if (idx > 0) gSpan += 0.35f
                                gSpan += measureSubtreeCols(cid, mutableSetOf())
                            }
                            groupSpans.add(Triple(uKey, groupKids, gSpan))
                            childSpanSum += gSpan
                            hasAnyChild = true
                        }

                        val childCountAll = groupSpans.sumOf { it.second.size }
                        val onlyChildBridgePadL = if (unitId in ancestorOfOpenRightBridge && childCountAll == 1 && ownPeopleCols > 1f) (ownPeopleCols - 1f) else 0f
                        val onlyChildBridgePadR = if (unitId in ancestorOfOpenLeftBridge && childCountAll == 1 && ownPeopleCols > 1f) (ownPeopleCols - 1f) else 0f
                        val coreWidth = maxOf(ownTotalCols, childSpanSum + onlyChildBridgePadL + onlyChildBridgePadR)
                        val coreStart = curCol

                        var childCursor = when {
                            onlyChildBridgePadL > 0f -> coreStart + onlyChildBridgePadL
                            onlyChildBridgePadR > 0f -> coreStart
                            else -> coreStart + (coreWidth - childSpanSum) / 2f
                        }
                        val groupRangeByKey = mutableMapOf<String, Pair<Float, Float>>()
                        val directChildOwnCols = mutableListOf<Float>()
                        groupSpans.forEachIndexed { gIdx, (uKey, groupKids, _) ->
                            if (gIdx > 0) childCursor += 0.55f
                            val gStart = childCursor
                            groupKids.forEachIndexed { idx, cid ->
                                if (idx > 0) childCursor += 0.35f
                                val cw = measureSubtreeCols(cid, mutableSetOf())
                                assignUnitCols(cid, childCursor)
                                unitOwnStartCol[cid]?.let { cOwn ->
                                    directChildOwnCols.add(cOwn)
                                }
                                childCursor += cw
                            }
                            groupRangeByKey[uKey] = gStart to childCursor
                        }

                        val defaultOwnStart = coreStart + wingPadL + (coreWidth - ownTotalCols) / 2f
                        val minAllowedOwnStart = coreStart + wingPadL
                        val maxAllowedOwnStart = (coreStart + coreWidth - wingPadR - ownPeopleCols).coerceAtLeast(minAllowedOwnStart)

                        // Center parent directly over its ACTUAL own biological children (never drifting sideways over an unfolded external clan!)
                        val hasBridgedChildWithWing = groupSpans.any { (_, kids, _) ->
                            kids.any { cid ->
                                cid in unmarriedBridgeByPrimaryUnit || cid in paginatedPlanByBridgeUnit || cid in attachedInLawSideByPrimaryChild
                            }
                        }
                        val rawOwnStart = when {
                            u.spouse != null && groupSpans.size >= 2 -> {
                                val mainRange = groupRangeByKey[mainUnionKey(unitId)]
                                val leftSoloRange = groupRangeByKey[singleParentUnionKey(unitId, u.primary.id)]
                                val rightSoloRange = groupRangeByKey[singleParentUnionKey(unitId, u.spouse.id)]
                                val primaryIdx = u.orderedPersonIds.indexOf(canon(u.primary.id)).coerceAtLeast(0)
                                val targetHeartOffset = primaryIdx.toFloat() + 0.5f
                                val targetHeartCol = when {
                                    mainRange != null -> (mainRange.first + mainRange.second) / 2f - 0.5f
                                    leftSoloRange != null && rightSoloRange != null -> (leftSoloRange.second + rightSoloRange.first) / 2f - 0.5f
                                    else -> null
                                }
                                if (targetHeartCol != null) {
                                    (targetHeartCol - targetHeartOffset).coerceIn(minAllowedOwnStart, maxAllowedOwnStart)
                                } else {
                                    defaultOwnStart
                                }
                            }
                            hasBridgedChildWithWing && directChildOwnCols.isNotEmpty() -> {
                                val childMin = directChildOwnCols.minOrNull()!!
                                val childMax = directChildOwnCols.maxOrNull()!!
                                val targetCenter = (childMin + childMax) / 2f
                                (targetCenter - (ownPeopleCols - 1f) / 2f).coerceIn(minAllowedOwnStart, maxAllowedOwnStart)
                            }
                            else -> defaultOwnStart
                        }

                        // Strict Disjoint Dual-Open Clamp: when an opposite-side clan is open at a descendant bridge,
                        // keep this Home-clan ancestor strictly on its own side of the bridge spouse so BOTH clans'
                        // parents and highlight boxes remain 100% disjoint with zero overlap or crossing lines!
                        val ownStart = when {
                            unitId in ancestorOfOpenRightBridge -> {
                                val bUid = ancestorOfOpenRightBridge[unitId]!!
                                val bOwn = unitOwnStartCol[bUid]
                                if (bOwn != null) {
                                    val maxRightEdge = bOwn // Leon's column (left spouse of bridge)
                                    rawOwnStart.coerceAtMost(maxRightEdge - (ownPeopleCols - 1f))
                                } else rawOwnStart
                            }
                            unitId in ancestorOfOpenLeftBridge -> {
                                val bUid = ancestorOfOpenLeftBridge[unitId]!!
                                val bOwn = unitOwnStartCol[bUid]
                                val bSize = graph.unitsById[bUid]?.orderedPersonIds?.size?.coerceAtLeast(1) ?: 1
                                if (bOwn != null) {
                                    val minLeftEdge = bOwn + (bSize - 1).toFloat()
                                    rawOwnStart.coerceAtLeast(minLeftEdge)
                                } else rawOwnStart
                            }
                            else -> rawOwnStart
                        }

                        unitLeftCol[unitId] = coreStart
                        unitOwnStartCol[unitId] = ownStart

                        if (ownPlan != null) {
                            val bridgeCol = if (ownPlan.clan.attachSide == AttachSide.LEFT) ownStart else (ownStart + ownPeopleCols - 1f)
                            assignPaginatedClanWing(ownPlan, bridgeCol)
                        }

                        curCol = coreStart + coreWidth
                        attached?.second?.forEach { rightClanRoot ->
                            curCol += 0.45f
                            val w = measureSubtreeCols(rightClanRoot, mutableSetOf())
                            assignUnitCols(rightClanRoot, curCol)
                            curCol += w
                        }
                    }
                }
            }
        }

        var rootCursor = 0f
        visibleRootsOrdered.forEachIndexed { idx, rid ->
            if (idx > 0) rootCursor += 0.9f
            val w = measureSubtreeCols(rid, mutableSetOf())
            assignUnitCols(rid, rootCursor)
            rootCursor += w
        }

        // Safety catch for any visible unit missed by root traversal
        visibleUnitSet.forEach { uid ->
            if (uid !in assignedUnits) {
                val w = measureSubtreeCols(uid, mutableSetOf())
                assignUnitCols(uid, rootCursor)
                rootCursor += w + 0.9f
            }
        }

        // Compute base colSlot per visible person, apply Organize Grid colSlotOffset cleanly
        val personColSlot = mutableMapOf<String, Float>()
        val personUnitId = mutableMapOf<String, String>()
        val personObjMap = mutableMapOf<String, Person>()
        visibleUnitSet.forEach { uid ->
            val u = graph.unitsById[uid] ?: return@forEach
            val baseCol = unitOwnStartCol[uid] ?: 0f
            u.orderedPersonIds.forEachIndexed { idx, pCanon ->
                val pObj = graph.byCanonId[pCanon] ?: return@forEachIndexed
                personObjMap[pCanon] = pObj
                personUnitId[pCanon] = uid
                val customOffset = (customPositions[pObj.id] ?: customPositions[pCanon])?.colSlotOffset ?: 0f
                personColSlot[pCanon] = baseCol + idx.toFloat() + customOffset
            }
        }

        // Strict Symmetric Whole-Unit Meridian Barrier + Clean Founding Bridge Center Channel:
        // Whenever EITHER (or BOTH) clans of a Merged Clan Space are open across the founding bridge couple
        // (Left Spouse ♥ Right Spouse):
        // 1. Give the founding bridge couple clean center breathing room (+0.50 col -> 1.50 slots total) so
        //    the Copper box stops strictly LEFT of ♥ and shared children (e.g. Louiss), and the Teal box starts
        //    strictly RIGHT of ♥ and shared children — zero dashed borders ever slicing through ♥ or Louiss!
        // 2. Enforce exact symmetry whether ONE clan or BOTH clans are open: EVERY Left-clan unit stays strictly
        //    <= col(Left Spouse) (and <= col(Left Spouse) - 1 on the bridge row), and EVERY Right-clan unit stays
        //    strictly >= col(Right Spouse) (and >= col(Right Spouse) + 1 on the bridge row) — keeping Leon strictly
        //    outside Teal Santos and Carmella strictly outside Copper Cremen!
        val mergedBridgeCenterGapPairs = mutableSetOf<Pair<String, String>>()
        if (enableMergedClanFolding && homeSpec != null) {
            val pairedClan = graph.inLawClans.firstOrNull { it.bridgeUnitId == homeSpec.bridgeUnitId }
            val pairedClanIsOpen = pairedClan != null && (!effectiveAutoCollapseInLaws || pairedClan.clanKey in unfoldedClanKeys)
            val anySideOpen = pairedClanIsOpen || (showHomeClanBoxWhenOpen && !isHomeClanFolded)
            if (pairedClan != null && (showHomeClanBoxWhenOpen || pairedClanIsOpen)) {
                val hBridgeCanon = canon(homeSpec.bridgePersonId)
                val iBridgeCanon = canon(pairedClan.bridgePersonId)
                val hColInit = personColSlot[hBridgeCanon]
                val iColInit = personColSlot[iBridgeCanon]
                if (hColInit != null && iColInit != null && hBridgeCanon != iBridgeCanon) {
                    val (leftBridgeCanon, rightBridgeCanon) = if (hColInit <= iColInit) {
                        hBridgeCanon to iBridgeCanon
                    } else {
                        iBridgeCanon to hBridgeCanon
                    }
                    // Reserve clean +0.50 slot center breathing room between founding bridge spouses (Leon ♥ Carmella)
                    // in Merged Clan Space so ♥ and shared children (Louiss) sit cleanly in open air between Copper & Teal boxes!
                    val bridgeCoupleExtraGap = if (showHomeClanBoxWhenOpen) 0.50f else 0f
                    if (bridgeCoupleExtraGap > 0f) {
                        mergedBridgeCenterGapPairs.add(leftBridgeCanon to rightBridgeCanon)
                        mergedBridgeCenterGapPairs.add(rightBridgeCanon to leftBridgeCanon)
                    }
                    val curBridgeGap = (personColSlot[rightBridgeCanon] ?: 0f) - (personColSlot[leftBridgeCanon] ?: 0f)
                    if (curBridgeGap < 1.0f + bridgeCoupleExtraGap) {
                        val delta = (1.0f + bridgeCoupleExtraGap) - curBridgeGap
                        val rightStartBefore = personColSlot[rightBridgeCanon] ?: 0f
                        val bridgeUnit = graph.unitsById[homeSpec.bridgeUnitId]
                        val bridgeDescUnits = mutableSetOf<String>()
                        fun collectBridgeKids(uid: String) {
                            graph.unitsById[uid]?.childUnitIdsByUnion?.values?.flatten()?.forEach { cid ->
                                if (bridgeDescUnits.add(cid)) collectBridgeKids(cid)
                            }
                        }
                        collectBridgeKids(homeSpec.bridgeUnitId)
                        // Shift right bridge spouse + everything to the right of them by +delta, and shift
                        // shared bridge descendants (Louiss!) by +delta/2 so they stay dead-center under ♥!
                        personColSlot.keys.forEach { pCanon ->
                            val uid = personUnitId[pCanon]
                            when {
                                pCanon == rightBridgeCanon -> personColSlot[pCanon] = rightStartBefore + delta
                                uid != null && uid in bridgeDescUnits -> personColSlot[pCanon] = (personColSlot[pCanon] ?: 0f) + delta / 2f
                                pCanon != leftBridgeCanon && (personColSlot[pCanon] ?: 0f) >= rightStartBefore - 0.01f ->
                                    personColSlot[pCanon] = (personColSlot[pCanon] ?: 0f) + delta
                            }
                        }
                        // If a single direct child (Louiss) sits directly under Leon ♥ Carmella, center them
                        // squarely on the new midpoint (col(Leon) + col(Carmella)) / 2!
                        val directKids = bridgeUnit?.childUnitIdsByUnion?.values?.flatten().orEmpty().filter { it in visibleUnitSet }
                        if (directKids.size == 1) {
                            val soleKidUid = directKids.first()
                            val soleMembers = graph.unitsById[soleKidUid]?.orderedPersonIds.orEmpty().filter { personColSlot.containsKey(it) }
                            if (soleMembers.isNotEmpty()) {
                                val targetMid = ((personColSlot[leftBridgeCanon] ?: 0f) + (personColSlot[rightBridgeCanon] ?: 0f)) / 2f
                                val curMid = soleMembers.mapNotNull { personColSlot[it] }.let { (it.minOrNull()!! + it.maxOrNull()!!) / 2f }
                                val kidShift = targetMid - curMid
                                if (kotlin.math.abs(kidShift) > 0.01f) {
                                    fun shiftSub(uid: String) {
                                        graph.unitsById[uid]?.orderedPersonIds?.forEach { m ->
                                            if (personColSlot.containsKey(m)) personColSlot[m] = (personColSlot[m] ?: 0f) + kidShift
                                        }
                                        graph.unitsById[uid]?.childUnitIdsByUnion?.values?.flatten()?.forEach { cid ->
                                            if (cid in visibleUnitSet) shiftSub(cid)
                                        }
                                    }
                                    shiftSub(soleKidUid)
                                }
                            }
                        }
                    }

                    if (anySideOpen) {
                        val hBridgeCol = personColSlot[hBridgeCanon]!!
                        val iBridgeCol = personColSlot[iBridgeCanon]!!
                        val bridgeGenRow = graph.unitsById[homeSpec.bridgeUnitId]?.genRow ?: 0
                        val homeAllUnits = buildSet {
                            addAll(homeSpec.outerUnitIds)
                            homeSpec.outerUnitIds.forEach { uid ->
                                unmarriedBridgeByPrimaryUnit[uid]?.otherUnitId?.let { add(it) }
                            }
                        }
                        val inLawAllUnits = buildSet {
                            addAll(pairedClan.memberUnitIds)
                            pairedClan.memberUnitIds.forEach { uid ->
                                unmarriedBridgeByPrimaryUnit[uid]?.otherUnitId?.let { add(it) }
                            }
                        }
                        val (leftWallCol, leftClanUnits, rightWallCol, rightClanUnits) = if (hBridgeCol <= iBridgeCol) {
                            listOf(hBridgeCol, homeAllUnits, iBridgeCol, inLawAllUnits)
                        } else {
                            listOf(iBridgeCol, inLawAllUnits, hBridgeCol, homeAllUnits)
                        }
                        val leftLimit = leftWallCol as Float
                        @Suppress("UNCHECKED_CAST")
                        val leftUnitSet = (leftClanUnits as Set<String>).filter { it in visibleUnitSet && it != homeSpec.bridgeUnitId }.toSet()
                        val rightLimit = rightWallCol as Float
                        @Suppress("UNCHECKED_CAST")
                        val rightUnitSet = (rightClanUnits as Set<String>).filter { it in visibleUnitSet && it != homeSpec.bridgeUnitId }.toSet()

                        // Clamp every Left-clan unit strictly <= leftLimit (and <= leftLimit - 1 on bridgeGenRow)
                        leftUnitSet.forEach { uid ->
                            val u = graph.unitsById[uid] ?: return@forEach
                            val members = u.orderedPersonIds.filter { personColSlot.containsKey(it) }
                            val uMax = members.mapNotNull { personColSlot[it] }.maxOrNull() ?: return@forEach
                            val rowLimit = if (u.genRow == bridgeGenRow) leftLimit - 1.0f else leftLimit
                            if (uMax > rowLimit) {
                                val shift = uMax - rowLimit
                                members.forEach { m -> personColSlot[m] = (personColSlot[m] ?: 0f) - shift }
                            }
                        }
                        // Resolve intra-row Left-clan collisions RIGHT-TO-LEFT so no left node is ever pushed past leftLimit!
                        val leftByRow = leftUnitSet.flatMap { uid ->
                            graph.unitsById[uid]?.orderedPersonIds.orEmpty().filter { personColSlot.containsKey(it) }
                                .map { pCanon -> (graph.unitsById[uid]?.genRow ?: 0) to pCanon }
                        }.groupBy({ it.first }, { it.second })
                        leftByRow.values.forEach { ids ->
                            val sortedDesc = ids.distinct().sortedByDescending { personColSlot[it] ?: 0f }
                            for (i in 1 until sortedDesc.size) {
                                val rightId = sortedDesc[i - 1]
                                val leftId = sortedDesc[i]
                                val rCol = personColSlot[rightId] ?: 0f
                                val lCol = personColSlot[leftId] ?: 0f
                                val minReqGap = 1.0f +
                                    (if (leftId in collapsedRightPillHubCanons) 0.65f else 0f) +
                                    (if (rightId in collapsedLeftPillHubCanons) 0.65f else 0f) +
                                    (linkedRefRightPadByPersonCanon[leftId] ?: 0f) +
                                    (linkedRefLeftPadByPersonCanon[rightId] ?: 0f) +
                                    (if ((leftId to rightId) in graph.unmarriedCoParentBridges.flatMap {
                                            listOf(canon(it.primaryParent.id) to canon(it.otherParent.id), canon(it.otherParent.id) to canon(it.primaryParent.id))
                                        }) UNMARRIED_PAIR_GAP else 0f)
                                if (rCol - lCol < minReqGap) {
                                    val pushLeft = minReqGap - (rCol - lCol)
                                    for (j in i until sortedDesc.size) {
                                        val shiftId = sortedDesc[j]
                                        personColSlot[shiftId] = (personColSlot[shiftId] ?: 0f) - pushLeft
                                    }
                                }
                            }
                        }

                        // Clamp every Right-clan unit strictly >= rightLimit (and >= rightLimit + 1 on bridgeGenRow
                        // so Carmella always stays right next to Leon and never gets pushed right by Nozel/siblings!)
                        rightUnitSet.forEach { uid ->
                            val u = graph.unitsById[uid] ?: return@forEach
                            val members = u.orderedPersonIds.filter { personColSlot.containsKey(it) }
                            val uMin = members.mapNotNull { personColSlot[it] }.minOrNull() ?: return@forEach
                            val rowMin = if (u.genRow == bridgeGenRow) rightLimit + 1.0f else rightLimit
                            if (uMin < rowMin) {
                                val shift = rowMin - uMin
                                members.forEach { m -> personColSlot[m] = (personColSlot[m] ?: 0f) + shift }
                            }
                        }
                    }
                }
            }
        }

        // Protect active couples from letting a custom-dragged third relative sit physically between them
        if (customPositions.isNotEmpty()) {
            visibleUnitSet.forEach { uid ->
                val u = graph.unitsById[uid] ?: return@forEach
                val sp = u.spouse ?: return@forEach
                val pCanon = canon(u.primary.id)
                val sCanon = canon(sp.id)
                val pCol = personColSlot[pCanon] ?: return@forEach
                val sCol = personColSlot[sCanon] ?: return@forEach
                val uRow = graph.unitsById[uid]?.genRow ?: return@forEach
                val pairIds = setOf(pCanon, sCanon)
                val minPairCol = minOf(pCol, sCol)
                val maxPairCol = maxOf(pCol, sCol)
                val midPairCol = (minPairCol + maxPairCol) / 2f

                personColSlot.keys.filter { k ->
                    k !in pairIds && (graph.unitsById[personUnitId[k]]?.genRow ?: -1) == uRow
                }.forEach { otherCanon ->
                    val otherUnit = graph.unitsById[personUnitId[otherCanon]]
                    val isCustomMoved = customPositions.containsKey(personObjMap[otherCanon]?.id) || customPositions.containsKey(otherCanon)
                    if (!isCustomMoved && otherUnit?.spouse != null) return@forEach
                    val oCol = personColSlot[otherCanon] ?: return@forEach
                    if (oCol > minPairCol - 0.1f && oCol < maxPairCol + 0.1f) {
                        personColSlot[otherCanon] = if (oCol <= midPairCol) minPairCol - 1.0f else maxPairCol + 1.0f
                    }
                }
            }
        }

        // Preserve guaranteed clean gap between unmarried co-parent pairs (for the subtle "Unmarried" badge, zero ♥ overlap)
        val unmarriedPairGapPairs = mutableSetOf<Pair<String, String>>()
        graph.unmarriedCoParentBridges.forEach { br ->
            val a = canon(br.primaryParent.id)
            val b = canon(br.otherParent.id)
            unmarriedPairGapPairs.add(a to b)
            unmarriedPairGapPairs.add(b to a)
        }

        // Enforce strict collision-free spacing per Generation Row (`minGap >= 1.0f` + collapsed wing pill pad + unmarried pair gap)
        val minRowGen = visibleUnitSet.minOfOrNull { graph.unitsById[it]?.genRow ?: 0 } ?: 0
        val unitByCanon = personUnitId
        val byGenRow = personColSlot.keys.groupBy { pCanon ->
            val uid = unitByCanon[pCanon]
            (graph.unitsById[uid]?.genRow ?: 0) - minRowGen
        }
        val normalizedPersonGen = mutableMapOf<String, Int>()
        byGenRow.forEach { (gRow, ids) ->
            ids.forEach { normalizedPersonGen[it] = gRow }
            val sorted = ids.sortedBy { personColSlot[it] ?: 0f }
            for (i in 1 until sorted.size) {
                val prevId = sorted[i - 1]
                val curId = sorted[i]
                val prevCol = personColSlot[prevId] ?: 0f
                val curCol = personColSlot[curId] ?: 0f
                val extraPad = (if (prevId in collapsedRightPillHubCanons) 0.65f else 0f) +
                    (if (curId in collapsedLeftPillHubCanons) 0.65f else 0f) +
                    (linkedRefRightPadByPersonCanon[prevId] ?: 0f) +
                    (linkedRefLeftPadByPersonCanon[curId] ?: 0f) +
                    (if ((prevId to curId) in unmarriedPairGapPairs) UNMARRIED_PAIR_GAP else 0f) +
                    (if ((prevId to curId) in mergedBridgeCenterGapPairs) 0.50f else 0f)
                val minReqGap = 1.0f + extraPad
                if (curCol - prevCol < minReqGap) {
                    val push = (prevCol + minReqGap) - curCol
                    for (j in i until sorted.size) {
                        val shiftId = sorted[j]
                        personColSlot[shiftId] = (personColSlot[shiftId] ?: 0f) + push
                    }
                }
            }
        }

        // Shift everything left so minimum colSlot across ALL nodes & outer-left linked reference cards leaves clean margin
        val leftmostCanon = personColSlot.minByOrNull { it.value }?.key
        val hasLeftFoldedSibPill = clanSiblingPillColByKey.any { (cKey, colAndGen) ->
            paginatedPlanByClanKey[cKey]?.clan?.attachSide == AttachSide.LEFT &&
                colAndGen.first < (personColSlot.values.minOrNull() ?: 0f)
        }
        val minColWithOuterRefs = personColSlot.entries.minOfOrNull { (pCanon, col) ->
            col - (linkedRefLeftPadByPersonCanon[pCanon] ?: 0f)
        } ?: 0f
        val targetMinCol = when {
            leftmostCanon != null && leftmostCanon in collapsedLeftPillHubCanons -> 1.15f
            hasLeftFoldedSibPill -> 1.35f
            else -> 0.55f
        }
        val globalColShift = targetMinCol - minColWithOuterRefs
        if (globalColShift != 0f) {
            personColSlot.keys.forEach { k ->
                personColSlot[k] = (personColSlot[k] ?: 0f) + globalColShift
            }
        }

        // Build final Clan Pills & Bridge maps strictly when Merged Clan folding is enabled
        val clanPillByPersonCanon = mutableMapOf<String, ClanUnfoldPill>()
        val clanKeysByBridgePerson = mutableMapOf<String, String>()
        if (enableMergedClanFolding) {
            if (homeSpec != null && (isHomeClanFolded || (showHomeClanBoxWhenOpen && graph.inLawClans.isNotEmpty()))) {
                val hCanon = canon(homeSpec.bridgePersonId)
                val hObj = graph.byCanonId[hCanon]
                if (hObj != null) {
                    clanKeysByBridgePerson[hObj.id] = homeSpec.clanKey
                    clanKeysByBridgePerson[hCanon] = homeSpec.clanKey
                    clanPillByPersonCanon[hCanon] = ClanUnfoldPill(
                        clanKey = homeSpec.clanKey,
                        surname = homeSpec.surname,
                        memberCount = homeSpec.outerAncestorCount,
                        bridgePersonId = hObj.id,
                        isUnfolded = !isHomeClanFolded,
                        attachSide = homeSpec.attachSide,
                        isHomeClan = true
                    )
                }
            }
            graph.inLawClans.forEach { clan ->
                val bCanon = canon(clan.bridgePersonId)
                val bObj = graph.byCanonId[bCanon]
                if (bObj != null) {
                    clanKeysByBridgePerson[bObj.id] = clan.clanKey
                    clanKeysByBridgePerson[bCanon] = clan.clanKey
                    clanPillByPersonCanon[bCanon] = ClanUnfoldPill(
                        clanKey = clan.clanKey,
                        surname = clan.surname,
                        memberCount = clan.memberCount,
                        bridgePersonId = bObj.id,
                        isUnfolded = clan.clanKey in unfoldedClanKeys,
                        attachSide = if (clan.attachSide == AttachSide.LEFT) WingSide.LEFT else WingSide.RIGHT,
                        isHomeClan = false
                    )
                }
            }
        }

        // Build semantic color role per visible node
        val mergedCoupleChildUnitIds = graph.unitsById.values.filter { u ->
            u.spouse != null && graph.unitClanKey[u.unitId] == null &&
                listOfNotNull(canon(u.primary.id), canon(u.spouse.id)).any { graph.bridgePersonToClan.containsKey(it) }
        }.flatMap { it.childUnitIdsByUnion.values.flatten() }.toMutableSet()
        graph.unmarriedCoParentBridges.forEach { br -> mergedCoupleChildUnitIds.addAll(br.sharedChildUnitIds) }

        val nodePlacements = mutableListOf<GridNodePlacement>()
        val nodeByPersonId = linkedMapOf<String, GridNodePlacement>()

        personColSlot.keys.forEach { pCanon ->
            val pObj = personObjMap[pCanon] ?: return@forEach
            val uid = personUnitId[pCanon] ?: return@forEach
            val u = graph.unitsById[uid] ?: return@forEach
            val gRow = normalizedPersonGen[pCanon] ?: 0
            val cSlot = personColSlot[pCanon] ?: 0f
            val clanKey = graph.unitClanKey[uid]
            val isFormerMember = u.formerSpouses.any { canon(it.id) == pCanon }

            val role = when {
                !pObj.isLiving || pObj.deathDate.isNotBlank() -> NodeColorRole.DECEASED
                isFormerMember -> NodeColorRole.FORMER_UNION
                enableMergedClanFolding && uid in mergedCoupleChildUnitIds -> NodeColorRole.MERGED_DESCENDANT
                enableMergedClanFolding && (clanKey != null || graph.bridgePersonToClan.containsKey(pCanon) || uid in graph.promotedUnmarriedOtherUnits) -> NodeColorRole.IN_LAW_CLAN
                else -> NodeColorRole.PRIMARY_CLAN
            }

            val placement = GridNodePlacement(
                person = pObj,
                unitId = uid,
                genRow = gRow,
                colSlot = cSlot,
                colorRole = role,
                clanKey = clanKey,
                clanPill = clanPillByPersonCanon[pCanon]
            )
            nodePlacements.add(placement)
            nodeByPersonId[pObj.id] = placement
            if (pCanon != pObj.id) nodeByPersonId[pCanon] = placement
        }

        // Precompute Unmarried Co-Parent Union Specs (ALWAYS emitted when BOTH bio parents are visible — even when
        // shared children are folded — so the "Unmarried" chip + "+N" bubble NEVER disappear or leave parents floating!)
        val unmarriedCoParentUnions = mutableListOf<UnmarriedCoParentUnionSpec>()
        val unmarriedSharedChildCanonsByPrimaryUnit = mutableMapOf<String, MutableSet<String>>()
        graph.unmarriedCoParentBridges.forEach { br ->
            val primPos = nodeByPersonId[br.primaryParent.id] ?: return@forEach
            val otherPos = nodeByPersonId[br.otherParent.id] ?: return@forEach
            val uKey = unmarriedUnionKey(br.primaryUnitId, br.otherUnitId)
            val isFolded = uKey in effectiveFoldedUnions
            val visSharedKids = if (isFolded) emptyList() else br.sharedChildIds.filter { cid -> nodeByPersonId.containsKey(cid) }
            val hiddenCount = if (isFolded) countDescendantPeople(br.sharedChildUnitIds, graph.unitsById) else 0

            val fatherId = if (br.primaryParent.gender.equals("Male", ignoreCase = true) ||
                br.otherParent.gender.equals("Female", ignoreCase = true)
            ) br.primaryParent.id else br.otherParent.id
            val motherId = if (fatherId == br.primaryParent.id) br.otherParent.id else br.primaryParent.id
            val (leftId, rightId) = if (primPos.colSlot <= otherPos.colSlot) {
                br.primaryParent.id to br.otherParent.id
            } else {
                br.otherParent.id to br.primaryParent.id
            }

            unmarriedCoParentUnions.add(
                UnmarriedCoParentUnionSpec(
                    pairKey = br.pairKey,
                    fatherId = fatherId,
                    motherId = motherId,
                    leftParentId = leftId,
                    rightParentId = rightId,
                    parentGenRow = primPos.genRow,
                    childIds = visSharedKids,
                    midColSlot = (primPos.colSlot + otherPos.colSlot) / 2f,
                    unionKey = uKey,
                    hasChildren = br.sharedChildUnitIds.isNotEmpty(),
                    isFolded = isFolded,
                    hiddenDescendantCount = hiddenCount,
                    busLaneOffsetIndex = 0,
                    isProhibitedConsanguineous = br.isProhibitedConsanguineous,
                    isPedigreeCollapse = br.isPedigreeCollapse
                )
            )
            val handledSet = unmarriedSharedChildCanonsByPrimaryUnit.getOrPut(br.primaryUnitId) { mutableSetOf() }
            br.sharedChildIds.forEach { handledSet.add(canon(it)) }
        }

        // Precompute exact Union placements (Main union + Former Spouse unions inside each visible FamilyUnit)
        val unionPlacements = mutableListOf<UnionPlacement>()
        val busLaneCounterByGen = mutableMapOf<Int, Int>()

        visibleUnitSet.forEach { uid ->
            val u = graph.unitsById[uid] ?: return@forEach
            val unitRow = (u.genRow - minRowGen)
            val handledUnmarriedChildCanons = unmarriedSharedChildCanonsByPrimaryUnit[uid].orEmpty()
            val isPaginatedAncestorHop = uid in paginatedAncestorUnits

            fun buildUnionPlacement(unionKey: String, p1: Person, p2: Person?, isFormerSlot: Boolean) {
                val p1Pos = nodeByPersonId[p1.id]
                val p2Pos = p2?.let { nodeByPersonId[it.id] }
                if (p1Pos == null) return

                val directChildUids = u.childUnitIdsByUnion[unionKey].orEmpty()
                val directChildPersonIds = u.directChildIdsByUnion[unionKey].orEmpty()
                val isFolded = unionKey in effectiveFoldedUnions
                val hiddenCount = if (isFolded) countDescendantPeople(directChildUids, graph.unitsById) else 0

                val visibleKidIds = if (isFolded) emptyList() else directChildPersonIds.filter { cid ->
                    nodeByPersonId.containsKey(cid) && canon(cid) !in handledUnmarriedChildCanons
                }

                // Determine left/right visual order
                val (leftId, rightId, midCol) = if (p2Pos != null) {
                    if (p1Pos.colSlot <= p2Pos.colSlot) {
                        Triple(p1.id, p2!!.id, (p1Pos.colSlot + p2Pos.colSlot) / 2f)
                    } else {
                        Triple(p2!!.id, p1.id, (p1Pos.colSlot + p2Pos.colSlot) / 2f)
                    }
                } else {
                    Triple(p1.id, p1.id, p1Pos.colSlot)
                }

                val isBridgeUnion = p2 != null && (
                    graph.bridgePersonToClan.containsKey(canon(p1.id)) ||
                        graph.bridgePersonToClan.containsKey(canon(p2.id))
                    )
                val unionKind = when {
                    p2 == null -> UnionKind.MARRIED
                    else -> when (resolveMaritalStyle(p1, p2, isFormerSlot)) {
                        "ENDED" -> UnionKind.ENDED
                        "WIDOWED" -> UnionKind.WIDOWED
                        else -> if (isBridgeUnion) UnionKind.BRIDGED else UnionKind.MARRIED
                    }
                }

                val nonBioAny = visibleKidIds.any { kidId ->
                    val kid = graph.byCanonId[canon(kidId)] ?: return@any false
                    isNonBiologicalLink(kid, p1.id, p2?.id)
                }

                val laneIdx = if (visibleKidIds.isNotEmpty()) {
                    val c = busLaneCounterByGen.getOrDefault(unitRow, 0)
                    busLaneCounterByGen[unitRow] = c + 1
                    c
                } else 0

                // Suppress redundant fold bubble on ancestor hops inside a paginated clan (siblings are paged via pill!)
                // and suppress single-parent union entirely when ALL its children are rendered by UnmarriedCoParentUnionSpec!
                val remainingDirectKids = directChildPersonIds.filter { canon(it) !in handledUnmarriedChildCanons }
                val effectiveHasChildren = if (isPaginatedAncestorHop) false else {
                    directChildUids.isNotEmpty() && (p2 != null || remainingDirectKids.isNotEmpty())
                }
                val shouldEmit = p2 != null || effectiveHasChildren || visibleKidIds.isNotEmpty()

                if (shouldEmit) {
                    unionPlacements.add(
                        UnionPlacement(
                            unionKey = unionKey,
                            unitId = uid,
                            genRow = unitRow,
                            leftPersonId = leftId,
                            rightPersonId = rightId,
                            kind = unionKind,
                            midColSlot = midCol,
                            hasChildren = effectiveHasChildren,
                            isFolded = isFolded,
                            hiddenDescendantCount = hiddenCount,
                            childIds = visibleKidIds,
                            busLaneOffsetIndex = laneIdx,
                            isNonBiologicalAny = nonBioAny
                        )
                    )
                }
            }

            // Main couple (or single parent with children)
            val mainKey = mainUnionKey(uid)
            buildUnionPlacement(mainKey, u.primary, u.spouse, isFormerSlot = false)

            // Dedicated single-parent drops inside a coupled household (prevents hanging off current spouse's heart)
            if (u.spouse != null) {
                val leftSingleKey = singleParentUnionKey(uid, u.primary.id)
                if (!u.directChildIdsByUnion[leftSingleKey].isNullOrEmpty()) {
                    buildUnionPlacement(leftSingleKey, u.primary, null, isFormerSlot = false)
                }
                val rightSingleKey = singleParentUnionKey(uid, u.spouse.id)
                if (!u.directChildIdsByUnion[rightSingleKey].isNullOrEmpty()) {
                    buildUnionPlacement(rightSingleKey, u.spouse, null, isFormerSlot = false)
                }
            }

            // Visible former spouse unions
            val (visLeft, visRight) = visibleFormerIdsByUnit[uid]
                ?: (u.formerSpouses.map { canon(it.id) }.toSet() to emptySet())
            val visibleFormerSet = visLeft + visRight
            u.formerSpouses.forEach { fPerson ->
                if (canon(fPerson.id) !in visibleFormerSet) return@forEach
                val hub = findHubPartner(u, fPerson)
                val fKey = formerUnionKey(uid, fPerson.id)
                buildUnionPlacement(fKey, hub, fPerson, isFormerSlot = true)
            }
        }

        // Assign deterministic zero-crossing bus lane shelves per generation row across BOTH regular unions AND
        // UnmarriedCoParentUnionSpecs together so NO solo bus can EVER cross an unmarried copper/teal drop!
        val busesWithChildrenByGen = unionPlacements.indices
            .filter { unionPlacements[it].childIds.isNotEmpty() }
            .groupBy { unionPlacements[it].genRow }
        val unmarriedWithChildrenByGen = unmarriedCoParentUnions.indices
            .filter { !unmarriedCoParentUnions[it].isFolded && unmarriedCoParentUnions[it].childIds.isNotEmpty() }
            .groupBy { unmarriedCoParentUnions[it].parentGenRow }
        val allBusRows = (busesWithChildrenByGen.keys + unmarriedWithChildrenByGen.keys).toSet()
        allBusRows.forEach { row ->
            val uIndices = busesWithChildrenByGen[row].orEmpty()
            val uuIndices = unmarriedWithChildrenByGen[row].orEmpty()
            val rowBuses = uIndices.map { unionPlacements[it] }
            val rowUnmarried = uuIndices.map { unmarriedCoParentUnions[it] }
            val laneByUnionKey = solvePlanarBusLanesForRow(rowBuses, nodeByPersonId, rowUnmarried)
            uIndices.forEach { idx ->
                val up = unionPlacements[idx]
                val solvedLane = laneByUnionKey[up.unionKey] ?: 0
                unionPlacements[idx] = up.copy(busLaneOffsetIndex = solvedLane)
            }
            uuIndices.forEach { idx ->
                val uu = unmarriedCoParentUnions[idx]
                val solvedLane = laneByUnionKey[uu.unionKey] ?: 0
                unmarriedCoParentUnions[idx] = uu.copy(busLaneOffsetIndex = solvedLane)
            }
        }

        // Build Row-Aware 2-Box Venn Overlap frames around unfolded merged clans (ZERO 3rd box!):
        //  - Ancestral outer columns (`minColSlot..maxColSlot`) stay 100% disjoint on Gen 1 (never swallowing
        //    the other clan's parents/ancestors or colliding clan headers!).
        //  - `rowSpans` step row-by-row so:
        //      * MARRIED bridge couple (`♥`): BOTH clan boxes include BOTH married spouses + their shared/marital
        //        children (so Louiss naturally exists inside BOTH paternal & maternal boxes!).
        //      * UNMARRIED bridge pair: each clan box strictly excludes the unmarried other parent while still
        //        stepping on the children row to include their shared biological child(ren) in BOTH boxes!
        //      * Sole adoptive/single-parent children of ONE bridge partner stay cleanly inside that partner's clan!
        val clanBoxes = mutableListOf<ClanHighlightBox>()
        val visibleNodesByCanon = nodePlacements.associateBy { canon(it.person.id) }
        val visibleChildrenByParentCanon = mutableMapOf<String, MutableList<String>>()
        nodePlacements.forEach { np ->
            val cCanon = canon(np.person.id)
            val p = np.person
            listOfNotNull(
                p.fatherId,
                p.motherId,
                p.effectiveAdoptiveFatherId(),
                p.effectiveAdoptiveMotherId()
            ).map { canon(it) }
                .filter { it.isNotEmpty() && it != cCanon }
                .distinct()
                .forEach { parC ->
                    visibleChildrenByParentCanon.getOrPut(parC) { mutableListOf() }.add(cCanon)
                }
        }
        activeClanBoxesRaw.forEach { seed ->
            val bridgeCanon = canon(seed.bridgePersonId)
            val outerClanNodes = nodePlacements.filter {
                it.unitId in seed.memberUnits || canon(it.person.id) == bridgeCanon
            }
            if (outerClanNodes.size < 2) return@forEach

            // Determine married bridge spouse (ONLY when legally married in the same bridge unit — NEVER unmarried!)
            val bridgeUnit = graph.unitsById[seed.bridgeUnitId]
            val marriedBridgeSpouse = if (!seed.isUnmarriedBridge && bridgeUnit != null && bridgeUnit.spouse != null) {
                when {
                    canon(bridgeUnit.primary.id) == bridgeCanon -> bridgeUnit.spouse
                    canon(bridgeUnit.spouse.id) == bridgeCanon -> bridgeUnit.primary
                    else -> null
                }
            } else null
            val marriedSpouseCanon = marriedBridgeSpouse?.let { canon(it.id) }
            val marriedSpouseNode = marriedSpouseCanon?.let { visibleNodesByCanon[it] }

            // Collect all visible descendants of this clan's bridge person (biological + adoptive),
            // including shared children like Louiss (child of BOTH Leon & Carmella) and any married child's spouse!
            val bridgeDescendantCanons = mutableSetOf<String>()
            val descQueue = ArrayDeque<String>()
            val bridgeNode = visibleNodesByCanon[bridgeCanon]
            val bridgeGenRow = bridgeNode?.genRow ?: Int.MAX_VALUE
            visibleChildrenByParentCanon[bridgeCanon].orEmpty().forEach { chC ->
                val chNode = visibleNodesByCanon[chC]
                if (chNode != null && chNode.genRow > bridgeGenRow && bridgeDescendantCanons.add(chC)) {
                    descQueue.add(chC)
                }
            }
            while (descQueue.isNotEmpty()) {
                val curC = descQueue.removeFirst()
                val curNode = visibleNodesByCanon[curC] ?: continue
                // Include married spouse inside the same descendant unit (if any)
                val curUnit = graph.unitsById[curNode.unitId]
                if (curUnit != null && curUnit.spouse != null) {
                    val spC = if (canon(curUnit.primary.id) == curC) canon(curUnit.spouse.id) else canon(curUnit.primary.id)
                    if (spC.isNotEmpty() && visibleNodesByCanon.containsKey(spC) && bridgeDescendantCanons.add(spC)) {
                        descQueue.add(spC)
                    }
                }
                visibleChildrenByParentCanon[curC].orEmpty().forEach { nextC ->
                    val nextNode = visibleNodesByCanon[nextC]
                    if (nextNode != null && nextNode.genRow > curNode.genRow && bridgeDescendantCanons.add(nextC)) {
                        descQueue.add(nextC)
                    }
                }
            }

            // Build Clean Rectangle + Smart Anti-Swallow Row-Aware Venn spans from top visible row down to bottom visible row.
            // Every row starts at the clan's full clean rectangular width (ownMinCol..ownMaxCol) so Gen 1->Gen 2 sibling
            // bus lines stay 100% inside the box and narrower bottom generations (e.g. Gen 4) never form jagged staircase notches.
            // We ONLY step/notch a row's inner edge to include Venn bridge/shared-child nodes or to avoid swallowing an
            // opposite-clan-only visible node (such as Francis in Gen 3 or opposite-clan Gen 1 founders when both clans are open).
            val vennNodes = linkedSetOf<GridNodePlacement>().apply {
                addAll(outerClanNodes)
                marriedSpouseNode?.let { add(it) }
                bridgeDescendantCanons.mapNotNull { visibleNodesByCanon[it] }.forEach { add(it) }
            }
            val vennCanonIds = vennNodes.map { canon(it.person.id) }.toSet()
            val oppositeOnlyByRow = nodePlacements
                .filter { canon(it.person.id) !in vennCanonIds }
                .groupBy { it.genRow }
            val vMinGen = vennNodes.minOf { it.genRow }
            val vMaxGen = vennNodes.maxOf { it.genRow }
            val nodesByRow = vennNodes.groupBy { it.genRow }
            val globalMinCol = vennNodes.minOf { it.colSlot }
            val globalMaxCol = vennNodes.maxOf { it.colSlot }
            val ownMinCol = outerClanNodes.minOf { it.colSlot }
            val ownMaxCol = outerClanNodes.maxOf { it.colSlot }
            val isLeftBox = seed.attachSide == WingSide.LEFT
            val rowSpans = mutableListOf<ClanRowColSpan>()
            for (g in vMinGen..vMaxGen) {
                val rowList = nodesByRow[g].orEmpty()
                val rowOpp = oppositeOnlyByRow[g].orEmpty()
                val rMin: Float
                val rMax: Float
                if (isLeftBox) {
                    val rowMax = if (rowList.isNotEmpty()) rowList.maxOf { it.colSlot } else ownMaxCol
                    var desiredRight = maxOf(ownMaxCol, rowMax)
                    val nearestOpp = rowOpp.filter { it.colSlot > rowMax - 0.05f }.minOfOrNull { it.colSlot }
                    if (nearestOpp != null && desiredRight >= nearestOpp - 0.55f) {
                        desiredRight = maxOf(rowMax, nearestOpp - 0.95f)
                    }
                    rMin = globalMinCol
                    rMax = desiredRight
                } else {
                    val rowMin = if (rowList.isNotEmpty()) rowList.minOf { it.colSlot } else ownMinCol
                    var desiredLeft = minOf(ownMinCol, rowMin)
                    val nearestOpp = rowOpp.filter { it.colSlot < rowMin + 0.05f }.maxOfOrNull { it.colSlot }
                    if (nearestOpp != null && desiredLeft <= nearestOpp + 0.55f) {
                        desiredLeft = minOf(rowMin, nearestOpp + 0.95f)
                    }
                    rMin = desiredLeft
                    rMax = globalMaxCol
                }
                rowSpans.add(
                    ClanRowColSpan(
                        genRow = g,
                        minColSlot = minOf(rMin, rMax),
                        maxColSlot = maxOf(rMin, rMax),
                        includesSteppedBridgeSpouse = marriedSpouseNode != null && g == marriedSpouseNode.genRow
                    )
                )
            }

            clanBoxes.add(
                ClanHighlightBox(
                    clanKey = seed.clanKey,
                    label = seed.label,
                    minGenRow = vMinGen,
                    maxGenRow = vMaxGen,
                    minColSlot = outerClanNodes.minOf { it.colSlot },
                    maxColSlot = outerClanNodes.maxOf { it.colSlot },
                    attachSide = seed.attachSide,
                    rowSpans = rowSpans,
                    bridgePersonId = seed.bridgePersonId,
                    steppedBridgeSpouseId = marriedSpouseNode?.person?.id
                )
            )
        }

        // Build ClanPaginationControlSpecs for every unfolded paginated clan (Direct Parents -> Paginated Siblings -> ↑ +1 Gen -> Fold)
        val clanPaginationControls = mutableListOf<ClanPaginationControlSpec>()
        paginatedPlanByClanKey.values.forEach { plan ->
            val topUnits = plan.ancestorsByHop[plan.requestedDepth].orEmpty().filter { it in visibleUnitSet }
            val topUnitId = topUnits.firstOrNull()
            val topNodes = nodePlacements.filter { it.unitId in topUnits }
            val topCenterCol = if (topNodes.isNotEmpty()) {
                (topNodes.minOf { it.colSlot } + topNodes.maxOf { it.colSlot }) / 2f
            } else null
            val topGenRow = topNodes.minOfOrNull { it.genRow }

            val hop1Units = plan.ancestorsByHop[1].orEmpty().filter { it in visibleUnitSet }
            val hop1Nodes = nodePlacements.filter { it.unitId in hop1Units }
            val hop1CenterCol = if (hop1Nodes.isNotEmpty()) {
                (hop1Nodes.minOf { it.colSlot } + hop1Nodes.maxOf { it.colSlot }) / 2f
            } else null
            val hop1GenRow = hop1Nodes.minOfOrNull { it.genRow }

            val bridgeNode = nodeByPersonId[plan.clan.bridgePersonId] ?: nodeByPersonId[canon(plan.clan.bridgePersonId)]
            val rawSibColAndGen = clanSiblingPillColByKey[plan.clan.clanKey]
            val sibPillCol = when {
                plan.currentSiblingPage > 0 -> {
                    val visSibNodes = nodePlacements.filter { it.unitId in plan.visibleSiblingUnits }
                    if (visSibNodes.isNotEmpty()) {
                        (visSibNodes.minOf { it.colSlot } + visSibNodes.maxOf { it.colSlot }) / 2f
                    } else rawSibColAndGen?.first?.plus(globalColShift)
                }
                plan.allSiblingUnits.isNotEmpty() -> {
                    val bridgeUnitNodes = nodePlacements.filter { it.unitId == plan.clan.bridgeUnitId }
                    if (bridgeUnitNodes.isNotEmpty()) {
                        if (plan.clan.attachSide == AttachSide.RIGHT) {
                            bridgeUnitNodes.maxOf { it.colSlot } + 1.15f
                        } else {
                            bridgeUnitNodes.minOf { it.colSlot } - 1.15f
                        }
                    } else {
                        rawSibColAndGen?.first?.plus(globalColShift)
                            ?: bridgeNode?.let { if (plan.clan.attachSide == AttachSide.RIGHT) it.colSlot + 1.15f else it.colSlot - 1.15f }
                    }
                }
                else -> null
            }
            val sibPillGenRow = bridgeNode?.genRow ?: rawSibColAndGen?.second?.minus(minRowGen)

            val shownInClan = nodePlacements.count { it.unitId in plan.clan.memberUnitIds }
            // Count how many relatives in this clan sit on side branches beyond direct ancestors + direct siblings
            val reachableByCompactUnits = (plan.ancestorsByHop.values.flatten() + plan.allSiblingUnits).toSet()
            val reachableByCompactCount = reachableByCompactUnits.sumOf { uid ->
                val u = graph.unitsById[uid]
                if (u != null) listOfNotNull(u.primary, u.spouse).size + u.formerSpouses.size else 0
            }
            val hiddenSideMemberCount = (plan.clan.memberCount - reachableByCompactCount).coerceAtLeast(0)
            clanPaginationControls.add(
                ClanPaginationControlSpec(
                    clanKey = plan.clan.clanKey,
                    surname = plan.clan.surname,
                    attachSide = if (plan.clan.attachSide == AttachSide.LEFT) WingSide.LEFT else WingSide.RIGHT,
                    bridgePersonId = plan.clan.bridgePersonId,
                    topAncestorUnitId = topUnitId,
                    topAncestorCenterCol = topCenterCol,
                    topAncestorGenRow = topGenRow,
                    parentAnchorUnitId = hop1Units.firstOrNull(),
                    parentAnchorCenterCol = hop1CenterCol,
                    parentAnchorGenRow = hop1GenRow,
                    siblingPillCol = sibPillCol,
                    siblingPillGenRow = sibPillGenRow,
                    currentGenDepth = plan.requestedDepth,
                    maxGenDepth = plan.maxGenDepth,
                    hasMoreAncestors = plan.requestedDepth < plan.maxGenDepth,
                    totalSiblings = plan.allSiblingUnits.size,
                    currentSiblingPage = plan.currentSiblingPage,
                    totalSiblingPages = plan.totalSiblingPages,
                    shownMemberCount = shownInClan,
                    totalMemberCount = plan.clan.memberCount,
                    isFullExpanded = false,
                    hiddenSideMemberCount = hiddenSideMemberCount
                )
            )
        }
        // Emit a Compact toggle control for every unfolded clan currently in Full Expanded mode ("Show All")
        if (effectivePaginateClans) {
            graph.inLawClans.forEach { clan ->
                val shouldShow = !effectiveAutoCollapseInLaws || clan.clanKey in unfoldedClanKeys
                if (!shouldShow || clan.clanKey !in fullExpandedClanKeys) return@forEach
                val shownInClan = nodePlacements.count { it.unitId in clan.memberUnitIds }
                clanPaginationControls.add(
                    ClanPaginationControlSpec(
                        clanKey = clan.clanKey,
                        surname = clan.surname,
                        attachSide = if (clan.attachSide == AttachSide.LEFT) WingSide.LEFT else WingSide.RIGHT,
                        bridgePersonId = clan.bridgePersonId,
                        topAncestorUnitId = null,
                        topAncestorCenterCol = null,
                        topAncestorGenRow = null,
                        parentAnchorUnitId = null,
                        parentAnchorCenterCol = null,
                        parentAnchorGenRow = null,
                        siblingPillCol = null,
                        siblingPillGenRow = null,
                        currentGenDepth = 1,
                        maxGenDepth = 1,
                        hasMoreAncestors = false,
                        totalSiblings = 0,
                        currentSiblingPage = 0,
                        totalSiblingPages = 0,
                        shownMemberCount = shownInClan,
                        totalMemberCount = clan.memberCount,
                        isFullExpanded = true,
                        hiddenSideMemberCount = 0
                    )
                )
            }
        }

        // Precompute Official NSGC Consanguineous Unions (Double Solid Red Line ══),
        // Zero-Crossing Linked Reference Cards, and Secondary Biological Parent Edges
        val fullPersonMap = persons.associateBy { it.id }
        val bioSnapshot = BloodlineStateEngine.BloodlineGraphSnapshot.fromPersonMap(fullPersonMap)

        // Materialize LinkedReferenceNodeSpecs at their exact reserved slots beside each anchor parent
        val linkedReferenceNodes = mutableListOf<LinkedReferenceNodeSpec>()
        val linkedRefByDirectedKey = mutableMapOf<String, LinkedReferenceNodeSpec>()
        val linkedRefHandledChildCanonsByAnchor = mutableMapOf<String, MutableSet<String>>()
        val leftCursorByAnchor = mutableMapOf<String, Float>()
        val rightCursorByAnchor = mutableMapOf<String, Float>()

        plannedRefsByPairKey.values.forEach { plan ->
            val anchorNode = nodeByPersonId[plan.anchorParentId] ?: nodeByPersonId[plan.anchorCanon] ?: return@forEach
            val originNode = nodeByPersonId[plan.originParentId] ?: nodeByPersonId[plan.originCanon] ?: return@forEach
            val visibleRefChildren = if (plan.isFolded) emptyList() else plan.childIds.filter { cid -> nodeByPersonId.containsKey(cid) }
            if (visibleRefChildren.isEmpty() && !plan.isPartnerMarriageRef) return@forEach

            val refCol = if (plan.side == AttachSide.LEFT) {
                val prevOff = leftCursorByAnchor[plan.anchorCanon] ?: 0f
                val step = if (prevOff > 0f) maxOf(plan.slotGap, 1.18f) else plan.slotGap
                val nextOff = prevOff + step
                leftCursorByAnchor[plan.anchorCanon] = nextOff
                anchorNode.colSlot - nextOff
            } else {
                val prevOff = rightCursorByAnchor[plan.anchorCanon] ?: 0f
                val step = if (prevOff > 0f) maxOf(plan.slotGap, 1.18f) else plan.slotGap
                val nextOff = prevOff + step
                rightCursorByAnchor[plan.anchorCanon] = nextOff
                anchorNode.colSlot + nextOff
            }
            val anyCollapse = visibleRefChildren.any { cid ->
                val cObj = fullPersonMap[cid] ?: graph.byCanonId[canon(cid)]
                cObj != null && FamilyLinkValidator.isPedigreeCollapseBirth(cObj, fullPersonMap, bioSnapshot)
            }
            val badge = when {
                plan.isPartnerMarriageRef && plan.partnerMarriageStatus != "UNMARRIED" -> "MARRIED · GEN ${originNode.genRow + 1}"
                plan.isPartnerMarriageRef -> "Unmarried"
                plan.isConsanguineous && anyCollapse -> "PEDIGREE COLLAPSE"
                plan.isConsanguineous -> "NON-MARITAL · ART. 38"
                else -> "Unmarried"
            }
            val spec = LinkedReferenceNodeSpec(
                refId = plan.refId,
                originPersonId = originNode.person.id,
                originGenNumber = originNode.genRow + 1,
                anchorParentId = anchorNode.person.id,
                genRow = anchorNode.genRow,
                colSlot = refCol,
                attachSide = if (plan.side == AttachSide.LEFT) WingSide.LEFT else WingSide.RIGHT,
                isConsanguineous = plan.isConsanguineous,
                isPedigreeCollapse = anyCollapse,
                childIds = visibleRefChildren,
                badgeLabel = badge,
                isPartnerMarriageRef = plan.isPartnerMarriageRef,
                partnerMarriageStatus = plan.partnerMarriageStatus,
                unionKey = plan.unionKey,
                isFolded = plan.isFolded,
                hiddenDescendantCount = plan.hiddenDescendantCount
            )
            linkedReferenceNodes.add(spec)
            linkedRefByDirectedKey["${plan.anchorCanon}|${plan.originCanon}"] = spec
            linkedRefByDirectedKey["${plan.originCanon}|${plan.anchorCanon}"] = spec
            val handledSet = linkedRefHandledChildCanonsByAnchor.getOrPut(plan.anchorCanon) { mutableSetOf() }
            visibleRefChildren.forEach { handledSet.add(canon(it)) }
        }

        // Materialize Adaptive Direction D CrossGenMarriageSpecs (both direct 90° Gold ♥ corridor & dense Partner Ref modes!)
        val crossGenMarriages = mutableListOf<CrossGenMarriageSpec>()
        plannedCrossGenMarriages.forEach { cgm ->
            val uNode = nodeByPersonId[cgm.upperSpouse.id] ?: nodeByPersonId[cgm.upperCanon] ?: return@forEach
            val lNode = nodeByPersonId[cgm.lowerSpouse.id] ?: nodeByPersonId[cgm.lowerCanon] ?: return@forEach
            if (uNode.genRow >= lNode.genRow) return@forEach
            val visSharedKids = if (cgm.isFolded) emptyList() else cgm.sharedChildIds.filter { nodeByPersonId.containsKey(it) }
            val matchedPartnerRef = if (!cgm.useDirectCorridor) {
                linkedRefByDirectedKey["${cgm.lowerCanon}|${cgm.upperCanon}"]
            } else null
            crossGenMarriages.add(
                CrossGenMarriageSpec(
                    pairKey = cgm.pairKey,
                    upperSpouseId = uNode.person.id,
                    lowerSpouseId = lNode.person.id,
                    coParentAnchorId = cgm.coParentAnchor.id,
                    upperGenRow = uNode.genRow,
                    lowerGenRow = lNode.genRow,
                    sharedChildIds = visSharedKids,
                    marriageStatus = cgm.marriageStatus,
                    isLegallyMarried = cgm.isLegallyMarried,
                    useDirectCorridor = cgm.useDirectCorridor,
                    partnerRefId = matchedPartnerRef?.refId,
                    unionKey = cgm.unionKey,
                    isFolded = cgm.isFolded,
                    hiddenDescendantCount = cgm.hiddenDescendantCount
                )
            )
        }

        val linkedRefCountByOriginId = linkedReferenceNodes
            .groupingBy { it.originPersonId }
            .eachCount()

        val claimedParentsByChildCanon = mutableMapOf<String, MutableSet<String>>()
        unionPlacements.forEach { up ->
            if (up.isFolded) return@forEach
            val pLeft = canon(up.leftPersonId)
            val pRight = canon(up.rightPersonId)
            up.childIds.forEach { cid ->
                val set = claimedParentsByChildCanon.getOrPut(canon(cid)) { mutableSetOf() }
                set.add(pLeft)
                if (pRight != pLeft) set.add(pRight)
            }
        }
        // Mark both parents in UnmarriedCoParentUnionSpecs & CrossGenMarriageSpecs as cleanly connected (avoiding duplicate lines!)
        val unmarriedUnionPairKeysRendered = mutableSetOf<String>()
        unmarriedCoParentUnions.forEach { uu ->
            val fC = canon(uu.fatherId)
            val mC = canon(uu.motherId)
            unmarriedUnionPairKeysRendered.add(if (fC <= mC) "$fC|$mC" else "$mC|$fC")
            uu.childIds.forEach { cid ->
                val set = claimedParentsByChildCanon.getOrPut(canon(cid)) { mutableSetOf() }
                set.add(fC)
                set.add(mC)
            }
        }
        crossGenMarriages.filter { it.useDirectCorridor }.forEach { cgm ->
            val uC = canon(cgm.upperSpouseId)
            val lC = canon(cgm.lowerSpouseId)
            cgm.sharedChildIds.forEach { cid ->
                val set = claimedParentsByChildCanon.getOrPut(canon(cid)) { mutableSetOf() }
                set.add(uC)
                set.add(lC)
            }
        }

        val consanguineousUnions = mutableListOf<ConsanguineousUnionSpec>()
        val secondaryBioParentEdges = mutableListOf<SecondaryBioParentEdge>()
        val consangChildCanons = mutableSetOf<String>()

        nodePlacements.forEach { childNode ->
            val child = childNode.person
            val cCanon = canon(child.id)
            val fRaw = child.effectiveBiologicalFatherId()
            val mRaw = child.effectiveBiologicalMotherId()
            val fNode = fRaw?.let { nodeByPersonId[it] ?: nodeByPersonId[canon(it)] }
            val mNode = mRaw?.let { nodeByPersonId[it] ?: nodeByPersonId[canon(it)] }
            val bioPairKey = if (fNode != null && mNode != null) {
                val fc = canon(fNode.person.id); val mc = canon(mNode.person.id)
                if (fc <= mc) "$fc|$mc" else "$mc|$fc"
            } else ""

            // If BOTH parents are already bridged side-by-side via UnmarriedCoParentUnionSpec(isProhibitedConsanguineous=true),
            // do NOT emit a duplicate ConsanguineousUnionSpec (prevents double-drawn red bars & respects +N folding!).
            val isChildActivelyProhibited = cCanon in graph.activeProhibitedChildCanons
            if (isChildActivelyProhibited && fNode != null && mNode != null &&
                !FamilyLinkValidator.isSameId(fNode.person.id, mNode.person.id) &&
                bioPairKey !in unmarriedUnionPairKeysRendered
            ) {
                val sameGen = fNode.genRow == mNode.genRow
                val (closeNode, farNode) = when {
                    fNode.genRow > mNode.genRow -> fNode to mNode
                    mNode.genRow > fNode.genRow -> mNode to fNode
                    fNode.colSlot <= mNode.colSlot -> fNode to mNode
                    else -> mNode to fNode
                }
                val matchedRef = linkedRefByDirectedKey["${canon(closeNode.person.id)}|${canon(farNode.person.id)}"]
                val isCollapse = FamilyLinkValidator.isPedigreeCollapseBirth(child, fullPersonMap, bioSnapshot)
                val badge = if (isCollapse) "PEDIGREE COLLAPSE" else "NON-MARITAL · ART. 38"
                consanguineousUnions.add(
                    ConsanguineousUnionSpec(
                        childId = child.id,
                        closeParentId = closeNode.person.id,
                        farParentId = farNode.person.id,
                        isSameGenParents = sameGen,
                        isPedigreeCollapse = isCollapse,
                        badgeLabel = badge,
                        linkedRefId = matchedRef?.refId,
                        useDirectLongSpanCorridor = matchedRef == null && bioPairKey in directLongSpanBloodPairKeys
                    )
                )
                consangChildCanons.add(cCanon)
                val claimed = claimedParentsByChildCanon[cCanon].orEmpty()
                listOf(fNode.person.id, mNode.person.id).forEach { pid ->
                    if (canon(pid) !in claimed) {
                        secondaryBioParentEdges.add(
                            SecondaryBioParentEdge(
                                parentId = pid,
                                childId = child.id,
                                isProhibitedUnmarried = true,
                                linkedRefId = matchedRef?.refId
                            )
                        )
                    }
                }
            } else {
                // Non-consanguineous child whose biological second parent is visible in a different household unit
                // (e.g., unmarried or separated co-parents) — ensure BOTH biological parents still have solid lines!
                val claimed = claimedParentsByChildCanon[cCanon].orEmpty()
                val matchedRef = if (fNode != null && mNode != null) {
                    linkedRefByDirectedKey["${canon(fNode.person.id)}|${canon(mNode.person.id)}"]
                } else null
                listOfNotNull(fNode?.person?.id, mNode?.person?.id).distinctBy { canon(it) }.forEach { pid ->
                    if (canon(pid) !in claimed) {
                        secondaryBioParentEdges.add(
                            SecondaryBioParentEdge(
                                parentId = pid,
                                childId = child.id,
                                isProhibitedUnmarried = isChildActivelyProhibited,
                                linkedRefId = matchedRef?.refId
                            )
                        )
                    }
                }
            }
        }

        val visibleWings = pendingWings.mapNotNull { w ->
            val hubNode = nodeByPersonId[w.hubPersonId] ?: nodeByPersonId[canon(w.hubPersonId)] ?: return@mapNotNull null
            w.copy(genRow = hubNode.genRow)
        }

        // Build unified Connected Families list strictly in Merged Clan Space (never on standalone personal trees)
        val connectedClans = mutableListOf<ConnectedClanSummary>()
        if (enableMergedClanFolding) {
            if (homeSpec != null && graph.inLawClans.isNotEmpty()) {
                val hPerson = graph.byCanonId[canon(homeSpec.bridgePersonId)]
                connectedClans.add(
                    ConnectedClanSummary(
                        clanKey = homeSpec.clanKey,
                        surname = homeSpec.surname,
                        memberCount = homeSpec.totalMemberCount,
                        bridgePersonId = homeSpec.bridgePersonId,
                        bridgePersonName = hPerson?.let { "${it.firstName} ${it.lastName}".trim() } ?: homeSpec.surname,
                        isHomeClan = true,
                        isOpen = !isHomeClanFolded,
                        attachSide = homeSpec.attachSide,
                        isUnmarriedCoParentClan = graph.unmarriedCoParentBridges.any { it.primaryUnitId == homeSpec.bridgeUnitId }
                    )
                )
            }
            graph.inLawClans.forEach { clan ->
                val bPerson = graph.byCanonId[canon(clan.bridgePersonId)]
                connectedClans.add(
                    ConnectedClanSummary(
                        clanKey = clan.clanKey,
                        surname = clan.surname,
                        memberCount = clan.memberCount,
                        bridgePersonId = clan.bridgePersonId,
                        bridgePersonName = bPerson?.let { "${it.firstName} ${it.lastName}".trim() } ?: clan.surname,
                        isHomeClan = false,
                        isOpen = !effectiveAutoCollapseInLaws || clan.clanKey in unfoldedClanKeys,
                        attachSide = if (clan.attachSide == AttachSide.LEFT) WingSide.LEFT else WingSide.RIGHT,
                        isUnmarriedCoParentClan = clan.isUnmarriedCoParentClan
                    )
                )
            }
        }

        // Build Scenario-5 Extra Unmarried Co-Parent Switcher Wings (when 1 person has 2+ unmarried partners / one-night stands)
        val extraCoParentWings = graph.extraCoParentGroups.mapNotNull { grp ->
            val hubNode = nodeByPersonId[grp.hubPerson.id] ?: nodeByPersonId[canon(grp.hubPerson.id)] ?: return@mapNotNull null
            val entries = grp.bridges.map { br ->
                val matchingClan = graph.inLawClans.firstOrNull { it.bridgeUnitId == br.otherUnitId }
                ExtraCoParentEntry(
                    otherParent = br.otherParent,
                    otherUnitId = br.otherUnitId,
                    sharedChildCount = br.sharedChildIds.size,
                    hasFamilyClan = matchingClan != null || br.otherParent.fatherId?.isNotBlank() == true || br.otherParent.motherId?.isNotBlank() == true,
                    clanSurname = matchingClan?.surname ?: br.otherParent.effectiveBirthSurname.ifBlank { br.otherParent.lastName }
                )
            }
            val total = entries.size
            val active = entries[grp.activeIndex]
            val otherCount = total - 1
            val pillLabel = if (total == 2) {
                "Co-Parent ${grp.activeIndex + 1}/2 ▸"
            } else {
                "Co-Parents ${grp.activeIndex + 1}/$total (+$otherCount) ▸"
            }
            ExtraCoParentWingSpec(
                hubPersonId = grp.hubPerson.id,
                unitId = grp.primaryUnitId,
                side = if (grp.side == AttachSide.LEFT) WingSide.LEFT else WingSide.RIGHT,
                genRow = hubNode.genRow,
                entries = entries,
                activeIndex = grp.activeIndex,
                activeOtherParentId = active.otherParent.id,
                pillLabel = pillLabel
            )
        }

        val maxGen = nodePlacements.maxOfOrNull { it.genRow } ?: 0
        val maxSibPillCol = clanPaginationControls.mapNotNull { it.siblingPillCol }.maxOrNull()?.plus(0.9f) ?: 0f
        val maxRefCol = linkedReferenceNodes.maxOfOrNull { it.colSlot + 0.7f } ?: 0f
        val maxCol = maxOf(
            nodePlacements.maxOfOrNull { node ->
                val pad = (if (canon(node.person.id) in collapsedRightPillHubCanons) 1.1f else 0.6f) +
                    (linkedRefRightPadByPersonCanon[canon(node.person.id)] ?: 0f)
                node.colSlot + pad
            } ?: 1f,
            maxSibPillCol,
            maxRefCol,
            1f
        )

        return GridLayoutResult(
            nodes = nodePlacements,
            nodeByPersonId = nodeByPersonId,
            unions = unionPlacements,
            clanBoxes = clanBoxes,
            generationEraLabels = (0..maxGen).associateWith { rowIdx -> eraLabels[rowIdx + 1].orEmpty() },
            maxGenRow = maxGen,
            maxColSlot = maxCol,
            activeUnfoldedClans = unfoldedClanKeys,
            activeFoldedUnions = effectiveFoldedUnions,
            allUnionKeysWithChildren = allUnionKeysWithChildren,
            clanKeysByBridgePerson = clanKeysByBridgePerson,
            formerSpouseWings = visibleWings,
            consanguineousUnions = consanguineousUnions,
            secondaryBioParentEdges = secondaryBioParentEdges,
            unmarriedCoParentUnions = unmarriedCoParentUnions,
            clanPaginationControls = clanPaginationControls,
            connectedClans = connectedClans,
            extraCoParentWings = extraCoParentWings,
            activeFoldedHomeClans = if (isHomeClanFolded && homeSpec != null) setOf(homeSpec.clanKey) else emptySet(),
            linkedReferenceNodes = linkedReferenceNodes,
            linkedRefCountByOriginId = linkedRefCountByOriginId,
            crossGenMarriages = crossGenMarriages
        )
    }

    private enum class AttachSide { LEFT, RIGHT }

    private data class UnmarriedCoParentBridgeInternal(
        val pairKey: String,
        val primaryUnitId: String,
        val primaryParent: Person,
        val otherUnitId: String,
        val otherParent: Person,
        val otherSide: AttachSide,
        val sharedChildUnitIds: List<String>,
        val sharedChildIds: List<String>,
        val isProhibitedConsanguineous: Boolean = false,
        val isPedigreeCollapse: Boolean = false
    )

    private data class InLawClanSpec(
        val clanKey: String,
        val surname: String,
        val bridgePersonId: String,
        val bridgeUnitId: String,
        val rootUnitIds: List<String>,
        val memberUnitIds: Set<String>,
        val memberCount: Int,
        val attachSide: AttachSide,
        val isUnmarriedCoParentClan: Boolean = false
    )

    private data class HomeClanSpec(
        val clanKey: String,
        val surname: String,
        val bridgePersonId: String,
        val bridgeUnitId: String,
        val attachSide: WingSide,
        val totalMemberCount: Int,
        val outerAncestorCount: Int,
        val outerUnitIds: Set<String> = emptySet()
    )

    private data class ExtraCoParentGroupInternal(
        val hubPerson: Person,
        val primaryUnitId: String,
        val side: AttachSide,
        val activeIndex: Int,
        val bridges: List<UnmarriedCoParentBridgeInternal>
    )

    private data class StructuralGraph(
        val byCanonId: Map<String, Person>,
        val gen1Map: Map<String, Int>,
        val unitsById: Map<String, InternalUnit>,
        val personToUnitId: Map<String, String>,
        val parentUnitOf: Map<String, String>,
        val parentUnionOf: Map<String, String>,
        val unionToUnitId: Map<String, String>,
        val primaryRoots: List<String>,
        val primaryUnits: Set<String> = emptySet(),
        val inLawClans: List<InLawClanSpec>,
        val disconnectedIslandRoots: List<String>,
        val unitClanKey: Map<String, String>,
        val bridgePersonToClan: Map<String, String>,
        val unmarriedCoParentBridges: List<UnmarriedCoParentBridgeInternal> = emptyList(),
        val promotedUnmarriedOtherUnits: Set<String> = emptySet(),
        val originalParentUnitOfPromoted: Map<String, String> = emptyMap(),
        val childrenOfPerson: Map<String, List<Person>> = emptyMap(),
        val homeClanSpec: HomeClanSpec? = null,
        val extraCoParentGroups: List<ExtraCoParentGroupInternal> = emptyList(),
        val suppressedExtraCoParentUnits: Set<String> = emptySet(),
        val unitToExtraCoParentSlot: Map<String, Pair<String, Int>> = emptyMap(),
        val crossGenInLawMarriages: List<GenerationHierarchyEngine.CrossGenInLawMarriage> = emptyList(),
        val crossGenLegallyMarriedPairKeys: Set<String> = emptySet(),
        val activeProhibitedChildCanons: Set<String> = emptySet()
    )

    private fun mainUnionKey(unitId: String): String = "${unitId}__main"
    private fun singleParentUnionKey(unitId: String, parentId: String): String = "${unitId}__single__${canon(parentId)}"
    private fun formerUnionKey(unitId: String, formerId: String): String = "${unitId}__former__${canon(formerId)}"
    private fun unmarriedUnionKey(primaryUnitId: String, otherUnitId: String): String = "${primaryUnitId}__unmarried__${otherUnitId}"

    private fun partitionFormerSpouses(unit: InternalUnit): Pair<List<Person>, List<Person>> {
        val leftPartnerId = canon(unit.primary.id)
        val rightPartnerId = unit.spouse?.let { canon(it.id) }
        val formerLeft = mutableListOf<Person>()
        val formerRight = mutableListOf<Person>()
        unit.formerSpouses.forEach { f ->
            val attachedToRight = rightPartnerId != null &&
                (f.spouseId?.let { canon(it) } == rightPartnerId ||
                    unit.spouse?.formerSpouseIds?.any { canon(it) == canon(f.id) } == true ||
                    f.formerSpouseIds.any { canon(it) == rightPartnerId })
            if (attachedToRight && leftPartnerId != rightPartnerId) {
                formerRight.add(f)
            } else {
                formerLeft.add(f)
            }
        }
        return formerLeft to formerRight
    }

    private fun buildStructuralUnits(
        persons: List<Person>,
        focalPersonId: String? = null,
        activeCoParentIndexByHub: Map<String, Int> = emptyMap(),
        mergedBridgePersonIds: Set<String> = emptySet()
    ): StructuralGraph {
        val byCanonId = persons.associateBy { canon(it.id) }.filterKeys { it.isNotEmpty() }
        val fullPersonMapForConsang = persons.associateBy { it.id.trim() }
        val hasDualBioChild = persons.any {
            !it.effectiveBiologicalFatherId().isNullOrBlank() &&
                !it.effectiveBiologicalMotherId().isNullOrBlank()
        }
        val consangSnapshot = if (hasDualBioChild) {
            runCatching { BloodlineStateEngine.BloodlineGraphSnapshot.fromPersonMap(fullPersonMapForConsang) }.getOrNull()
        } else null
        val prohibitedPairCache = HashMap<String, Boolean>()
        val activeProhibitedChildCanons: Set<String> = persons
            .filter { p ->
                val fId = p.effectiveBiologicalFatherId()?.trim().orEmpty()
                val mId = p.effectiveBiologicalMotherId()?.trim().orEmpty()
                if (fId.isEmpty() || mId.isEmpty() || FamilyLinkValidator.isSameId(fId, mId)) {
                    false
                } else {
                    val fKey = fId.lowercase()
                    val mKey = mId.lowercase()
                    val pairKey = if (fKey <= mKey) "$fKey|$mKey" else "$mKey|$fKey"
                    prohibitedPairCache.getOrPut(pairKey) {
                        FamilyLinkValidator.isActivelyProhibitedBirth(p, fullPersonMapForConsang, consangSnapshot)
                    }
                }
            }
            .map { canon(it.id) }
            .toSet()

        fun isValidPair(a: Person, b: Person): Boolean {
            if (canon(a.id) == canon(b.id)) return false
            if (FamilyLinkValidator.isSameId(a.id, b.fatherId) ||
                FamilyLinkValidator.isSameId(a.id, b.motherId) ||
                FamilyLinkValidator.isSameId(b.id, a.fatherId) ||
                FamilyLinkValidator.isSameId(b.id, a.motherId)
            ) return false
            if (FamilyLinkValidator.isAncestorOf(a.id, b.id, byCanonId) ||
                FamilyLinkValidator.isAncestorOf(b.id, a.id, byCanonId)
            ) return false
            val sameFather = !a.fatherId.isNullOrBlank() && FamilyLinkValidator.isSameId(a.fatherId, b.fatherId)
            val sameMother = !a.motherId.isNullOrBlank() && FamilyLinkValidator.isSameId(a.motherId, b.motherId)
            return !sameFather && !sameMother
        }

        // 1. Resolve ONLY explicitly married active 1-to-1 couples (spouseId or Active/Married marriageRecords).
        // NEVER auto-infer marriage between unmarried biological co-parents sharing a child!
        val spouseMap = mutableMapOf<String, String>()
        persons.forEach { p ->
            val pC = canon(p.id)
            val sC = canon(p.spouseId)
            val sp = if (sC.isNotEmpty()) byCanonId[sC] else null
            if (sp != null && isValidPair(p, sp) &&
                p.formerSpouseIds.none { canon(it) == sC } &&
                sp.formerSpouseIds.none { canon(it) == pC } &&
                !spouseMap.containsKey(pC) && !spouseMap.containsKey(sC)
            ) {
                spouseMap[pC] = sp.id
                spouseMap[sC] = p.id
            }
        }
        persons.forEach { p ->
            val pC = canon(p.id)
            if (spouseMap.containsKey(pC)) return@forEach
            val activeRecordSpouse = p.marriageRecords.firstOrNull { rec ->
                val st = rec.status.trim()
                (st.equals("Active", ignoreCase = true) || st.equals("Married", ignoreCase = true)) &&
                    rec.spouseId.isNotBlank() &&
                    p.formerSpouseIds.none { canon(it) == canon(rec.spouseId) }
            }?.spouseId
            val sC = canon(activeRecordSpouse)
            val sp = if (sC.isNotEmpty()) byCanonId[sC] else null
            if (sp != null && isValidPair(p, sp) &&
                sp.formerSpouseIds.none { canon(it) == pC } &&
                !spouseMap.containsKey(pC) && !spouseMap.containsKey(sC)
            ) {
                spouseMap[pC] = sp.id
                spouseMap[sC] = p.id
            }
        }
        persons.forEach { p ->
            val pC = canon(p.id)
            val sC = canon(p.spouseId)
            val sp = if (sC.isNotEmpty()) byCanonId[sC] else null
            if (sp != null && isValidPair(p, sp) && !spouseMap.containsKey(pC) && !spouseMap.containsKey(sC)) {
                spouseMap[pC] = sp.id
                spouseMap[sC] = p.id
            }
        }

        val gen1Map = GenerationHierarchyEngine.computeGenerations1Based(persons, spouseMap)
        val gen0Map = gen1Map.mapValues { (_, g) -> maxOf(0, g - 1) }

        // Single-source-of-truth Adaptive Direction D cross-generation in-law marriages/partnerships
        val crossGenInLawMarriages = GenerationHierarchyEngine.findCrossGenAnchoredInLawMarriages(persons, gen1Map)
        val crossGenSplitPairKeys = mutableSetOf<String>()
        val crossGenLegallyMarriedPairKeys = mutableSetOf<String>()
        val liftedUpperCanons = mutableSetOf<String>()
        val liftedAnchorByUpperCanon = mutableMapOf<String, String>()
        crossGenInLawMarriages.forEach { cgm ->
            val uC = canon(cgm.upperSpouseId)
            val lC = canon(cgm.lowerSpouseId)
            val aC = canon(cgm.coParentAnchorId)
            val pKey = if (uC <= lC) "$uC|$lC" else "$lC|$uC"
            crossGenSplitPairKeys.add(pKey)
            liftedUpperCanons.add(uC)
            liftedAnchorByUpperCanon[uC] = aC
            val isExplicitSpouse = spouseMap[uC]?.let { canon(it) == lC } == true ||
                spouseMap[lC]?.let { canon(it) == uC } == true ||
                (byCanonId[uC]?.allSpouseIds()?.any { canon(it) == lC } == true) ||
                (byCanonId[lC]?.allSpouseIds()?.any { canon(it) == uC } == true)
            if (isExplicitSpouse) {
                crossGenLegallyMarriedPairKeys.add(pKey)
            }
        }

        // 2. Build immutable String-ID FamilyUnits (keeping cross-gen married spouses on their OWN gen rows!)
        val unitsById = linkedMapOf<String, InternalUnit>()
        val personToUnitId = mutableMapOf<String, String>()

        persons.forEach { p ->
            val pC = canon(p.id)
            if (personToUnitId.containsKey(pC)) return@forEach

            val rawSp = spouseMap[pC]?.let { byCanonId[canon(it)] }
            val pGen0 = gen0Map[pC] ?: gen0Map[p.id] ?: 0
            val rawSpGen0 = rawSp?.let { gen0Map[canon(it.id)] ?: gen0Map[it.id] ?: 0 }
            val rawPairKey = rawSp?.let { s ->
                val sC = canon(s.id)
                if (pC <= sC) "$pC|$sC" else "$sC|$pC"
            }
            val isCrossGenSplit = rawSp != null &&
                (rawPairKey in crossGenSplitPairKeys || (rawSpGen0 != null && rawSpGen0 != pGen0))
            val sp = if (isCrossGenSplit) null else rawSp

            val (primary, spouse) = if (
                p.gender.equals("Female", ignoreCase = true) &&
                sp != null && sp.gender.equals("Male", ignoreCase = true)
            ) {
                sp to p
            } else {
                p to sp
            }

            val g0 = maxOf(
                gen0Map[canon(primary.id)] ?: gen0Map[primary.id] ?: 0,
                spouse?.let { gen0Map[canon(it.id)] ?: gen0Map[it.id] ?: 0 } ?: 0
            )
            val unitId = canon(primary.id)
            val unit = InternalUnit(unitId = unitId, primary = primary, spouse = spouse, genRow = g0)
            unitsById[unitId] = unit
            personToUnitId[canon(primary.id)] = unitId
            if (spouse != null) {
                personToUnitId[canon(spouse.id)] = unitId
            }
        }

        // 3. Absorb single-person former/late spouses into remarried partner's triad cleanly
        val absorbedUnitIds = mutableSetOf<String>()
        unitsById.values.toList().forEach { unit ->
            if (unit.unitId in absorbedUnitIds) return@forEach
            val hubCandidates = listOfNotNull(unit.primary, unit.spouse)
            hubCandidates.forEach { member ->
                val mC = canon(member.id)
                val formerIds = (member.formerSpouseIds + member.marriageRecords
                    .filter { it.status.equals("Annulled", true) || it.status.equals("Divorced", true) || it.status.equals("Widowed", true) }
                    .map { it.spouseId })
                    .map { canon(it) }
                    .filter { it.isNotEmpty() }
                    .toMutableSet()

                persons.forEach { other ->
                    val oC = canon(other.id)
                    if (oC != mC && oC != canon(unit.primary.id) && oC != canon(unit.spouse?.id) &&
                        (canon(other.spouseId) == mC || other.formerSpouseIds.any { canon(it) == mC })
                    ) {
                        formerIds.add(oC)
                    }
                }

                formerIds.forEach { fCanon ->
                    val fPerson = byCanonId[fCanon] ?: return@forEach
                    val fUnitId = personToUnitId[fCanon] ?: return@forEach
                    val fUnit = unitsById[fUnitId] ?: return@forEach
                    val fmKey = if (mC <= fCanon) "$mC|$fCanon" else "$fCanon|$mC"
                    if (fUnitId != unit.unitId &&
                        fUnit.spouse == null &&
                        fUnit.formerSpouses.isEmpty() &&
                        fmKey !in crossGenSplitPairKeys &&
                        fUnit.genRow == unit.genRow &&
                        isValidPair(member, fPerson)
                    ) {
                        if (unit.formerSpouses.none { canon(it.id) == fCanon }) {
                            unit.formerSpouses.add(fPerson)
                        }
                        unit.genRow = maxOf(unit.genRow, fUnit.genRow)
                        absorbedUnitIds.add(fUnitId)
                        personToUnitId[fCanon] = unit.unitId
                    }
                }
            }
        }
        absorbedUnitIds.forEach { unitsById.remove(it) }

        // 4. Identify Primary Backbone Root first so primary clan claims bridged couples naturally!
        // Measure ancestral/descendant weight deterministically so largest/earliest founder clan leads.
        val allUnitIds = unitsById.keys.toList()
        val childrenOfPerson = mutableMapOf<String, MutableList<Person>>()
        fun effectivePlacementParents(p: Person): Pair<String, String> {
            val fBio = canon(p.fatherId)
            val mBio = canon(p.motherId)
            if (fBio.isNotEmpty() || mBio.isNotEmpty()) return fBio to mBio
            return canon(p.adoptiveFatherId) to canon(p.adoptiveMotherId)
        }
        persons.forEach { p ->
            val (fC, mC) = effectivePlacementParents(p)
            if (fC.isNotEmpty()) childrenOfPerson.getOrPut(fC) { mutableListOf() }.add(p)
            if (mC.isNotEmpty() && mC != fC) childrenOfPerson.getOrPut(mC) { mutableListOf() }.add(p)
        }

        fun hasParentsInTree(p: Person): Boolean {
            val (fC, mC) = effectivePlacementParents(p)
            return (fC.isNotEmpty() && byCanonId.containsKey(fC)) || (mC.isNotEmpty() && byCanonId.containsKey(mC))
        }

        val rootScoreMemo = mutableMapOf<String, Int>()
        fun countReachableDescendants(unitId: String, seen: MutableSet<String>): Int {
            rootScoreMemo[unitId]?.let { return it }
            val u = unitsById[unitId] ?: return 0
            if (!seen.add(unitId)) return 0
            val unitMembers = listOfNotNull(u.primary, u.spouse) + u.formerSpouses
            var count = unitMembers.size
            val nextUnits = mutableSetOf<String>()
            unitMembers.forEach { m ->
                childrenOfPerson[canon(m.id)]?.forEach { ch ->
                    personToUnitId[canon(ch.id)]?.let { if (it != unitId) nextUnits.add(it) }
                }
            }
            nextUnits.forEach { count += countReachableDescendants(it, seen) }
            seen.remove(unitId)
            rootScoreMemo[unitId] = count
            return count
        }

        val focalCanon = canon(focalPersonId)
        val rawFocalUnitId = if (focalCanon.isNotEmpty()) personToUnitId[focalCanon] else null
        fun rootReachesUnit(rootUid: String, targetUid: String): Boolean {
            if (rootUid == targetUid) return true
            val seen = mutableSetOf<String>()
            val q = ArrayDeque<String>()
            q.add(rootUid)
            while (q.isNotEmpty()) {
                val cur = q.removeFirst()
                if (!seen.add(cur)) continue
                if (cur == targetUid) return true
                val u = unitsById[cur] ?: continue
                val members = listOfNotNull(u.primary, u.spouse) + u.formerSpouses
                members.forEach { m ->
                    childrenOfPerson[canon(m.id)]?.forEach { ch ->
                        personToUnitId[canon(ch.id)]?.let { if (it !in seen) q.add(it) }
                    }
                }
            }
            return false
        }

        val liftedUpperUnitIds = liftedUpperCanons.mapNotNull { personToUnitId[it] }.toSet()
        val liftedAnchorUnitIds = liftedAnchorByUpperCanon.values.mapNotNull { personToUnitId[it] }.toSet()
        // Outside in-law ancestor roots (e.g. Reyes Sr. ♥ Reyes Sra. above Clara, or Roberto above Felvin):
        // prepend cleanly ABOVE the lifted mother/father instead of hijacking primaryAnchorRoot from the main clan!
        val liftedInLawAncestorRootIds = allUnitIds.filter { rid ->
            val u = unitsById[rid] ?: return@filter false
            val members = listOfNotNull(u.primary, u.spouse) + u.formerSpouses
            members.none { hasParentsInTree(it) } &&
                liftedUpperUnitIds.any { lUid -> rootReachesUnit(rid, lUid) } &&
                liftedAnchorUnitIds.none { aUid -> rootReachesUnit(rid, aUid) }
        }.toSet()

        // Never let a lifted cross-gen partner (e.g. Clara), an outside ancestor of a lifted partner (e.g. Reyes Sr.),
        // or a parentless single unmarried co-parent (e.g. Liza) hijack primaryAnchorRoot away from the main clan backbone
        // simply because the user searched/focused their name!
        val focalUnitId: String? = when {
            rawFocalUnitId == null -> null
            focalCanon in liftedUpperCanons ->
                liftedAnchorByUpperCanon[focalCanon]?.let { personToUnitId[it] } ?: rawFocalUnitId
            rawFocalUnitId in liftedInLawAncestorRootIds -> {
                val matchedUpper = liftedUpperCanons.firstOrNull { uc ->
                    val lUid = personToUnitId[uc]
                    lUid != null && rootReachesUnit(rawFocalUnitId, lUid)
                }
                matchedUpper?.let { liftedAnchorByUpperCanon[it] }?.let { personToUnitId[it] } ?: rawFocalUnitId
            }
            else -> {
                val focalUnit = unitsById[rawFocalUnitId]
                val isParentlessSoloPartner = focalUnit != null &&
                    focalUnit.spouse == null &&
                    focalUnit.formerSpouses.isEmpty() &&
                    !hasParentsInTree(focalUnit.primary)
                if (isParentlessSoloPartner) {
                    val distinctCoParentUids = childrenOfPerson[canon(focalUnit!!.primary.id)]
                        .orEmpty()
                        .mapNotNull { ch ->
                            val fC = canon(ch.effectiveBiologicalFatherId())
                            val mC = canon(ch.effectiveBiologicalMotherId())
                            val otherC = if (fC == canon(focalUnit.primary.id)) mC else fC
                            otherC.takeIf { it.isNotEmpty() }?.let { personToUnitId[it] }
                        }
                        .filter { it != rawFocalUnitId }
                        .distinct()
                    val singlePartnerUid = distinctCoParentUids.singleOrNull()
                    val singlePartnerUnit = singlePartnerUid?.let { unitsById[it] }
                    val partnerHasParents = singlePartnerUnit != null &&
                        (hasParentsInTree(singlePartnerUnit.primary) ||
                            (singlePartnerUnit.spouse != null && hasParentsInTree(singlePartnerUnit.spouse)))
                    val focalDescCount = countReachableDescendants(rawFocalUnitId, mutableSetOf())
                    val partnerHasLargerClan = singlePartnerUid != null && partnerHasParents &&
                        allUnitIds.any { rid ->
                            val ru = unitsById[rid] ?: return@any false
                            val rMembers = listOfNotNull(ru.primary, ru.spouse) + ru.formerSpouses
                            rMembers.none { hasParentsInTree(it) } &&
                                rootReachesUnit(rid, singlePartnerUid) &&
                                countReachableDescendants(rid, mutableSetOf()) > focalDescCount
                        }
                    if (partnerHasLargerClan) singlePartnerUid else rawFocalUnitId
                } else {
                    rawFocalUnitId
                }
            }
        }

        val naturalRoots = allUnitIds.filter { uid ->
            val u = unitsById[uid]!!
            val members = listOfNotNull(u.primary, u.spouse) + u.formerSpouses
            members.none { hasParentsInTree(it) }
        }.sortedWith(
            compareBy<String> { if (it in liftedUpperUnitIds || it in liftedInLawAncestorRootIds) 1 else 0 }
                .thenBy { if (focalUnitId != null && rootReachesUnit(it, focalUnitId)) 0 else 1 }
                .thenBy { unitsById[it]!!.genRow }
                .thenByDescending { countReachableDescendants(it, mutableSetOf()) }
                .thenBy { BirthOrderEngine.fullDateSortKey(unitsById[it]!!.primary.birthDate) }
                .thenBy { it }
        )

        // Claim children starting strictly from highest-priority backbone units outward, using IMMUTABLE unitIds!
        val claimedChildUnitIds = mutableSetOf<String>()
        val parentUnitOf = mutableMapOf<String, String>()
        val parentUnionOf = mutableMapOf<String, String>()
        val unionToUnitId = mutableMapOf<String, String>()

        fun wouldCreateCycle(parentUid: String, childUid: String): Boolean {
            if (parentUid == childUid) return true
            val visited = mutableSetOf<String>()
            val queue = ArrayDeque<String>()
            queue.add(childUid)
            while (queue.isNotEmpty()) {
                val cur = queue.removeFirst()
                if (cur == parentUid) return true
                if (visited.add(cur)) {
                    unitsById[cur]?.childUnitIdsByUnion?.values?.flatten()?.forEach { queue.add(it) }
                }
            }
            return false
        }

        // Complete each root component's downward BFS in priority order before visiting secondary/in-law roots,
        // so the primary backbone always claims shared marriage bridge units first!
        val traversalOrder = mutableListOf<String>()
        val visitedTraversal = mutableSetOf<String>()
        naturalRoots.forEach { rid ->
            if (!visitedTraversal.add(rid)) return@forEach
            val bfsQ = ArrayDeque<String>()
            bfsQ.add(rid)
            while (bfsQ.isNotEmpty()) {
                val uid = bfsQ.removeFirst()
                traversalOrder.add(uid)
                val u = unitsById[uid] ?: continue
                val members = listOfNotNull(u.primary, u.spouse) + u.formerSpouses
                members.forEach { m ->
                    childrenOfPerson[canon(m.id)]?.forEach { ch ->
                        val cid = personToUnitId[canon(ch.id)]
                        if (cid != null && visitedTraversal.add(cid)) bfsQ.add(cid)
                    }
                }
            }
        }
        allUnitIds.forEach { if (it !in visitedTraversal) traversalOrder.add(it) }

        fun wouldCreateRawParentCycle(parentUid: String, childUid: String): Boolean {
            if (parentUid == childUid) return true
            val visited = mutableSetOf<String>()
            val queue = ArrayDeque<String>()
            queue.add(childUid)
            while (queue.isNotEmpty()) {
                val cur = queue.removeFirst()
                if (cur == parentUid) return true
                if (visited.add(cur)) {
                    val cu = unitsById[cur] ?: continue
                    val members = listOfNotNull(cu.primary, cu.spouse) + cu.formerSpouses
                    members.forEach { m ->
                        childrenOfPerson[canon(m.id)]?.forEach { ch ->
                            personToUnitId[canon(ch.id)]?.let { if (it != cur) queue.add(it) }
                        }
                    }
                }
            }
            return false
        }

        // Cycle-safe downward row relaxation before claimPass: guarantees parents bumped downward by
        // deep merged marriages never leave their own children on <= parent row and orphaned.
        val maxSafetyGenRow = unitsById.size + 64
        for (pass in 0 until (unitsById.size + 2)) {
            var updated = false
            traversalOrder.forEach { uid ->
                val parentUnit = unitsById[uid] ?: return@forEach
                val members = listOfNotNull(parentUnit.primary, parentUnit.spouse) + parentUnit.formerSpouses
                members.forEach { m ->
                    childrenOfPerson[canon(m.id)]?.forEach { ch ->
                        val cUid = personToUnitId[canon(ch.id)] ?: return@forEach
                        if (cUid != uid) {
                            val childUnit = unitsById[cUid] ?: return@forEach
                            if (childUnit.genRow <= parentUnit.genRow &&
                                parentUnit.genRow + 1 <= maxSafetyGenRow &&
                                !wouldCreateRawParentCycle(uid, cUid)
                            ) {
                                childUnit.genRow = parentUnit.genRow + 1
                                updated = true
                            }
                        }
                    }
                }
            }
            if (!updated) break
        }

        fun claimPass(coupledOnly: Boolean, deferToCloserBioParent: Boolean = true) {
            traversalOrder.forEach { uid ->
                val unit = unitsById[uid] ?: return@forEach
                val isCoupled = unit.spouse != null || unit.formerSpouses.isNotEmpty()
                if (coupledOnly && !isCoupled) return@forEach

                val unitMembers = listOfNotNull(unit.primary, unit.spouse) + unit.formerSpouses
                val unitMemberCanons = unitMembers.map { canon(it.id) }.toSet()

                // Collect candidate child units
                val childUnitMap = linkedMapOf<String, MutableList<Person>>()
                unitMembers.forEach { m ->
                    childrenOfPerson[canon(m.id)]?.forEach { child ->
                        val cUid = personToUnitId[canon(child.id)] ?: return@forEach
                        if (cUid != uid) {
                            childUnitMap.getOrPut(cUid) { mutableListOf() }.add(child)
                        }
                    }
                }

                // Sort children deterministically left-to-right (oldest -> youngest) using PSA Form 102
                // Birth Order (5c), full birth date (Year->Month->Day), and multiple-birth sequence (5b),
                // while keeping former-spouse children grouped neatly on the former wing.
                val sortedChildEntries = childUnitMap.entries.sortedWith { a, b ->
                    val childA = a.value.first()
                    val childB = b.value.first()
                    val formerA = if (unit.formerSpouses.any { f ->
                            canon(f.id) == canon(childA.fatherId) || canon(f.id) == canon(childA.motherId)
                        }) 0 else 1
                    val formerB = if (unit.formerSpouses.any { f ->
                            canon(f.id) == canon(childB.fatherId) || canon(f.id) == canon(childB.motherId)
                        }) 0 else 1
                    if (formerA != formerB) formerA.compareTo(formerB)
                    else BirthOrderEngine.compareSiblings(childA, childB)
                }

                sortedChildEntries.forEach { (cUid, matchingKids) ->
                    if (cUid in claimedChildUnitIds) return@forEach
                    val cUnit = unitsById[cUid] ?: return@forEach
                    if (cUnit.genRow <= unit.genRow) return@forEach
                    if (wouldCreateCycle(uid, cUid)) return@forEach

                    // Determine exact biological OR legal-adoptive union key (former spouse, single-parent within married unit, or main union)
                    val matchedKid = matchingKids.first()
                    val (kF, kM) = effectivePlacementParents(matchedKid)

                    // Closest-Generation Biological Parent Anchor Rule:
                    // When a child has two biological parents on DIFFERENT generation rows (e.g., Grandfather G1 +
                    // Granddaughter G3 -> Select G4; Father G1 + Daughter G2 -> Child G3; Uncle G2 + Niece G3 -> Child G4),
                    // let the closer-generation biological parent claim the child as primary anchor so the child sits
                    // directly below their closer parent instead of dangling on a 3-row skyscraper shaft!
                    if (deferToCloserBioParent && kF.isNotEmpty() && kM.isNotEmpty() && kF != kM) {
                        val fUid = personToUnitId[kF]
                        val mUid = personToUnitId[kM]
                        val otherParentUid = when {
                            fUid == uid && mUid != null && mUid != uid -> mUid
                            mUid == uid && fUid != null && fUid != uid -> fUid
                            else -> null
                        }
                        val otherUnit = otherParentUid?.let { unitsById[it] }
                        if (otherUnit != null &&
                            otherUnit.genRow > unit.genRow &&
                            otherUnit.genRow < cUnit.genRow &&
                            !wouldCreateCycle(otherUnit.unitId, cUid)
                        ) {
                            return@forEach
                        }
                        // Adaptive Direction D: when a child's two same-row biological parents are
                        // (liftedInLaw, coParentAnchor) — e.g. (Clara, Juan -> Laon) — let the
                        // primary bloodline coParentAnchor claim the child so Clara bridges cleanly beside Juan!
                        if (otherUnit != null &&
                            otherUnit.genRow == unit.genRow &&
                            uid in liftedUpperUnitIds &&
                            otherUnit.unitId in liftedAnchorUnitIds &&
                            !wouldCreateCycle(otherUnit.unitId, cUid)
                        ) {
                            return@forEach
                        }
                    }

                    val matchedFormer = unit.formerSpouses.firstOrNull { f ->
                        val fC = canon(f.id)
                        fC == kF || fC == kM
                    }
                    val pCanon = canon(unit.primary.id)
                    val spCanon = unit.spouse?.let { canon(it.id) }
                    val hasP = pCanon == kF || pCanon == kM
                    val hasSp = spCanon != null && (spCanon == kF || spCanon == kM)

                    // In Pass 1 (coupledOnly), claim ONLY joint-couple / former-couple children so a coupled
                    // external unit (e.g. Mother married to someone else) NEVER steals a cross-tree unmarried
                    // shared child away from the focal/Home Tree biological parent!
                    val isJointCoupleChild = matchedFormer != null || (unit.spouse != null && hasP && hasSp)
                    if (coupledOnly && !isJointCoupleChild) return@forEach

                    val uKey = when {
                        matchedFormer != null -> formerUnionKey(uid, matchedFormer.id)
                        unit.spouse != null && hasP && !hasSp -> singleParentUnionKey(uid, unit.primary.id)
                        unit.spouse != null && hasSp && !hasP -> singleParentUnionKey(uid, unit.spouse.id)
                        else -> mainUnionKey(uid)
                    }

                    // Pick which child inside cUnit corresponds to this parent unit (supports both biological & adoptive-only children)
                    val bioKidInChildUnit = matchingKids.firstOrNull { k ->
                        val (ef, em) = effectivePlacementParents(k)
                        ef in unitMemberCanons || em in unitMemberCanons
                    } ?: matchingKids.first()

                    unit.childUnitIdsByUnion.getOrPut(uKey) { mutableListOf() }.add(cUid)
                    unit.directChildIdsByUnion.getOrPut(uKey) { mutableListOf() }.add(bioKidInChildUnit.id)
                    claimedChildUnitIds.add(cUid)
                    parentUnitOf[cUid] = uid
                    parentUnionOf[cUid] = uKey
                    unionToUnitId[uKey] = uid
                }
            }
        }

        claimPass(coupledOnly = true, deferToCloserBioParent = true)
        claimPass(coupledOnly = false, deferToCloserBioParent = true)
        // Safety fallback pass in case a deferred child's closer parent couldn't claim due to a cycle
        claimPass(coupledOnly = false, deferToCloserBioParent = false)

        // Ensure every unionKey is mapped back to unitId even if its children are hidden/unclaimed
        unitsById.values.forEach { u ->
            unionToUnitId[mainUnionKey(u.unitId)] = u.unitId
            unionToUnitId[singleParentUnionKey(u.unitId, u.primary.id)] = u.unitId
            u.spouse?.let { sp -> unionToUnitId[singleParentUnionKey(u.unitId, sp.id)] = u.unitId }
            u.formerSpouses.forEach { f ->
                unionToUnitId[formerUnionKey(u.unitId, f.id)] = u.unitId
            }
        }

        // Partition roots into: Primary Backbone Root(s), Merged In-Law / Unmarried Parent Clan Roots, and Disconnected Islands
        val allRoots = allUnitIds.filter { it !in claimedChildUnitIds }.sortedWith(
            compareBy<String> { if (it in liftedUpperUnitIds || it in liftedInLawAncestorRootIds) 1 else 0 }
                .thenBy { if (focalUnitId != null && rootReachesUnit(it, focalUnitId)) 0 else 1 }
                .thenBy { unitsById[it]!!.genRow }
                .thenByDescending { countReachableDescendants(it, mutableSetOf()) }
                .thenBy { it }
        )

        val primaryAnchorRoot = allRoots.firstOrNull()
        val primaryUnits = mutableSetOf<String>()
        if (primaryAnchorRoot != null) {
            fun collectPrimary(uid: String) {
                if (!primaryUnits.add(uid)) return
                unitsById[uid]?.childUnitIdsByUnion?.values?.flatten()?.forEach { collectPrimary(it) }
            }
            collectPrimary(primaryAnchorRoot)
        }

        // 4b. Detect Unmarried Co-Parent Child Bridges across ALL 5 real-world scenarios:
        //   1. Both parents unmarried/single: [Father] · Unmarried · [Mother]
        //   2. One single + one married to someone else (e.g., Rizaldy's live Ojeda–Javier):
        //      [Junnie] · Unmarried · [Angelica ♥ Mark James]  OR  [Wife ♥ Father] · Unmarried · [Mother]
        //   3. Both married to other people: [Husband B ♥ Mother] · Unmarried · [Father ♥ Wife A]
        //   4. Standalone / One-Night Stand partner (0 relatives -> clean Unmarried chip, no empty Open Tree button)
        //   5. Multiple unmarried partners (2+ external co-parents -> active partner side-by-side + collapsible switcher!)
        val unmarriedCoParentBridges = mutableListOf<UnmarriedCoParentBridgeInternal>()
        val promotedUnmarriedOtherUnits = mutableSetOf<String>()
        val originalParentUnitOfPromoted = mutableMapOf<String, String>()
        val claimedOtherUnitsForBridge = mutableSetOf<String>()
        val bridgedPrimaryUnits = mutableSetOf<String>()
        val extraCoParentGroups = mutableListOf<ExtraCoParentGroupInternal>()
        val suppressedExtraCoParentUnits = mutableSetOf<String>()
        val unitToExtraCoParentSlot = mutableMapOf<String, Pair<String, Int>>()

        data class CoParentPairKey(
            val primaryUnitId: String,
            val primaryParentCanon: String,
            val otherUnitId: String,
            val otherParentCanon: String
        )
        val coParentChildrenByPair = linkedMapOf<CoParentPairKey, MutableList<Person>>()

        primaryUnits.forEach { childUid ->
            val cUnit = unitsById[childUid] ?: return@forEach
            val childCandidates = listOfNotNull(cUnit.primary, cUnit.spouse)
            childCandidates.forEach { child ->
                val fRaw = child.effectiveBiologicalFatherId()
                val mRaw = child.effectiveBiologicalMotherId()
                if (fRaw.isNullOrBlank() || mRaw.isNullOrBlank()) return@forEach
                val fC = canon(fRaw)
                val mC = canon(mRaw)
                if (fC == mC) return@forEach
                val isDirectionDAnchoredChild =
                    (fC in liftedUpperCanons && liftedAnchorByUpperCanon[fC] == mC) ||
                        (mC in liftedUpperCanons && liftedAnchorByUpperCanon[mC] == fC)
                if (canon(child.id) in activeProhibitedChildCanons && !isDirectionDAnchoredChild) return@forEach
                val fObj = byCanonId[fC] ?: return@forEach
                val mObj = byCanonId[mC] ?: return@forEach
                val fUid = personToUnitId[fC] ?: return@forEach
                val mUid = personToUnitId[mC] ?: return@forEach
                if (fUid == mUid) return@forEach // Already in same married or former-spouse unit

                val fInPrimary = fUid in primaryUnits
                val mInPrimary = mUid in primaryUnits
                if (fInPrimary == mInPrimary) return@forEach // Only bridge cross-tree/external unmarried co-parent

                val primUid = if (fInPrimary) fUid else mUid
                val otherUid = if (fInPrimary) mUid else fUid
                val primBioParent = if (fInPrimary) fObj else mObj
                val otherBioParent = if (fInPrimary) mObj else fObj
                val primUnit = unitsById[primUid] ?: return@forEach
                val otherUnit = unitsById[otherUid] ?: return@forEach

                // Bio parents must be core members (primary or active spouse, NOT former-spouse wings)
                val primIsCore = canon(primBioParent.id) == canon(primUnit.primary.id) ||
                    (primUnit.spouse != null && canon(primBioParent.id) == canon(primUnit.spouse.id))
                val otherIsCore = canon(otherBioParent.id) == canon(otherUnit.primary.id) ||
                    (otherUnit.spouse != null && canon(otherBioParent.id) == canon(otherUnit.spouse.id))
                if (!primIsCore || !otherIsCore) return@forEach
                if (primUnit.genRow != otherUnit.genRow) return@forEach
                // Verify child was claimed by primUid (and not by some unrelated unit)
                if (parentUnitOf[childUid] != primUid) return@forEach

                val key = CoParentPairKey(primUid, canon(primBioParent.id), otherUid, canon(otherBioParent.id))
                val list = coParentChildrenByPair.getOrPut(key) { mutableListOf() }
                if (list.none { canon(it.id) == canon(child.id) }) {
                    list.add(child)
                }
            }
        }

        // Group candidate unmarried co-parent bridges per primary unit so Scenario 5 (2+ unmarried partners)
        // stays 100% clean and collision-free!
        val candidatesByPrimaryUnit = linkedMapOf<String, MutableList<UnmarriedCoParentBridgeInternal>>()
        coParentChildrenByPair.forEach { (pairKeyObj, sharedKidsRaw) ->
            val primUid = pairKeyObj.primaryUnitId
            val otherUid = pairKeyObj.otherUnitId
            val primUnit = unitsById[primUid] ?: return@forEach
            val otherUnit = unitsById[otherUid] ?: return@forEach
            val primBio = byCanonId[pairKeyObj.primaryParentCanon] ?: return@forEach
            val otherBio = byCanonId[pairKeyObj.otherParentCanon] ?: return@forEach

            val sortedKids = sharedKidsRaw.sortedWith { a, b -> BirthOrderEngine.compareSiblings(a, b) }
            val sharedChildUids = sortedKids.mapNotNull { personToUnitId[canon(it.id)] }.distinct()
            val sharedChildIds = sortedKids.map { it.id }

            // Place otherUnit on the outer edge of primBioParent so primBioParent & otherBioParent
            // ALWAYS sit immediately side-by-side across the "Unmarried" gap — NEVER split a married couple!
            val primHasSpouse = primUnit.spouse != null
            val primBioIsPrimary = canon(primBio.id) == canon(primUnit.primary.id)
            val otherSide = when {
                !primHasSpouse -> {
                    val otherIsMale = otherBio.gender.equals("Male", ignoreCase = true)
                    val primIsFemale = primBio.gender.equals("Female", ignoreCase = true)
                    if (otherIsMale || primIsFemale) AttachSide.LEFT else AttachSide.RIGHT
                }
                primBioIsPrimary -> AttachSide.LEFT
                else -> AttachSide.RIGHT
            }

            val isProhibitedBridge = sortedKids.any { canon(it.id) in activeProhibitedChildCanons }
            val isPedigreeCollapseBridge = isProhibitedBridge && sortedKids.any {
                FamilyLinkValidator.isPedigreeCollapseBirth(it, fullPersonMapForConsang, consangSnapshot)
            }

            candidatesByPrimaryUnit.getOrPut(primUid) { mutableListOf() }.add(
                UnmarriedCoParentBridgeInternal(
                    pairKey = "unmarried_${primUid}__${otherUid}",
                    primaryUnitId = primUid,
                    primaryParent = primBio,
                    otherUnitId = otherUid,
                    otherParent = otherBio,
                    otherSide = otherSide,
                    sharedChildUnitIds = sharedChildUids,
                    sharedChildIds = sharedChildIds,
                    isProhibitedConsanguineous = isProhibitedBridge,
                    isPedigreeCollapse = isPedigreeCollapseBridge
                )
            )
        }

        val inactiveOtherUnitsMap = mutableMapOf<String, Pair<String, Int>>() // otherUid -> (hubPersonId, partnerIndex)

        candidatesByPrimaryUnit.forEach { (primUid, rawList) ->
            if (primUid in bridgedPrimaryUnits) return@forEach
            val validList = rawList.filter { it.otherUnitId !in claimedOtherUnitsForBridge }
                .sortedWith(
                    compareBy<UnmarriedCoParentBridgeInternal> { br ->
                        val firstKid = br.sharedChildIds.firstOrNull()?.let { byCanonId[canon(it)] }
                        BirthOrderEngine.fullDateSortKey(firstKid?.birthDate.orEmpty())
                    }.thenBy { it.otherUnitId }
                )
            if (validList.isEmpty()) return@forEach

            val hubPerson = validList.first().primaryParent
            val reqIdx = activeCoParentIndexByHub[hubPerson.id]
                ?: activeCoParentIndexByHub[canon(hubPerson.id)]
                ?: 0
            val activeIdx = reqIdx.coerceIn(0, validList.lastIndex)
            val activeBridge = validList[activeIdx]

            // Detach promoted otherUnit from its parent in the other clan so it is NEVER laid out twice,
            // while preserving directChildIdsByUnion so its parents still connect straight down when unfolded!
            val prevParentOfOther = parentUnitOf[activeBridge.otherUnitId]
            if (prevParentOfOther != null) {
                originalParentUnitOfPromoted[activeBridge.otherUnitId] = prevParentOfOther
                unitsById[prevParentOfOther]?.childUnitIdsByUnion?.values?.forEach { kidList ->
                    kidList.remove(activeBridge.otherUnitId)
                }
            }

            // Migrate shared unmarried children out of primUnit's solo union (e.g. rica__main) into their OWN
            // dedicated union key (rica__unmarried__felvin) so solo children (+3) and shared children (+2 / −)
            // fold, unfold, and route cleanly without EVER tangling together!
            val primUnitObj = unitsById[primUid]
            val dedicatedUnmarriedKey = unmarriedUnionKey(primUid, activeBridge.otherUnitId)
            if (primUnitObj != null && activeBridge.sharedChildUnitIds.isNotEmpty()) {
                val sharedUidSet = activeBridge.sharedChildUnitIds.toSet()
                val sharedCanonSet = activeBridge.sharedChildIds.map { canon(it) }.toSet()
                primUnitObj.childUnitIdsByUnion.values.forEach { list -> list.removeAll(sharedUidSet) }
                primUnitObj.directChildIdsByUnion.values.forEach { list -> list.removeAll { canon(it) in sharedCanonSet } }
                primUnitObj.childUnitIdsByUnion[dedicatedUnmarriedKey] = activeBridge.sharedChildUnitIds.toMutableList()
                primUnitObj.directChildIdsByUnion[dedicatedUnmarriedKey] = activeBridge.sharedChildIds.toMutableList()
                activeBridge.sharedChildUnitIds.forEach { cUid ->
                    parentUnionOf[cUid] = dedicatedUnmarriedKey
                }
                unionToUnitId[dedicatedUnmarriedKey] = primUid
            }

            bridgedPrimaryUnits.add(primUid)
            claimedOtherUnitsForBridge.add(activeBridge.otherUnitId)
            promotedUnmarriedOtherUnits.add(activeBridge.otherUnitId)
            unmarriedCoParentBridges.add(activeBridge)

            if (validList.size >= 2) {
                extraCoParentGroups.add(
                    ExtraCoParentGroupInternal(
                        hubPerson = hubPerson,
                        primaryUnitId = primUid,
                        side = activeBridge.otherSide,
                        activeIndex = activeIdx,
                        bridges = validList
                    )
                )
                validList.forEachIndexed { idx, br ->
                    if (idx != activeIdx) {
                        inactiveOtherUnitsMap[br.otherUnitId] = hubPerson.id to idx
                        fun suppressTree(uId: String) {
                            if (!suppressedExtraCoParentUnits.add(uId)) return
                            unitToExtraCoParentSlot[uId] = hubPerson.id to idx
                            unitsById[uId]?.childUnitIdsByUnion?.values?.flatten()?.forEach { suppressTree(it) }
                        }
                        br.sharedChildUnitIds.forEach { suppressTree(it) }
                        suppressTree(br.otherUnitId)
                    }
                }
            }
        }

        val anchorUnits = primaryUnits + promotedUnmarriedOtherUnits
        val unmarriedBridgeByOtherUnit = unmarriedCoParentBridges.associateBy { it.otherUnitId }
        val unmarriedBridgeByPrimaryUnit = unmarriedCoParentBridges.associateBy { it.primaryUnitId }

        // Detect which other roots connect (via married spouse in primaryUnits OR promoted unmarried bio parent)
        // vs inactive extra co-parent clans vs truly disconnected islands!
        val primaryRoots = if (primaryAnchorRoot != null) listOf(primaryAnchorRoot) else emptyList()
        val unitClanKey = mutableMapOf<String, String>()
        val bridgePersonToClan = mutableMapOf<String, String>()
        val inLawClans = mutableListOf<InLawClanSpec>()
        val disconnectedIslandRoots = mutableListOf<String>()

        val otherRoots = allRoots.filter { it != primaryAnchorRoot }
        val visitedInLawUnits = mutableSetOf<String>()

        otherRoots.forEach { rid ->
            if (rid in visitedInLawUnits || rid in anchorUnits || rid in suppressedExtraCoParentUnits) return@forEach

            // Traverse downward from this root across unit links AND biological parent links to anchorUnits!
            val subUnitIds = linkedSetOf<String>()
            val bridgedLinks = mutableListOf<Pair<String, Person>>() // (bridgeTargetUnitId, bridgeChild)
            var matchedInactiveSlot: Pair<String, Int>? = null

            val q = ArrayDeque<String>()
            q.add(rid)
            while (q.isNotEmpty()) {
                val uid = q.removeFirst()
                if (uid in anchorUnits || uid in suppressedExtraCoParentUnits || !subUnitIds.add(uid)) continue
                val u = unitsById[uid] ?: continue
                u.childUnitIdsByUnion.values.flatten().forEach { cid -> q.add(cid) }

                // Check if any member of u has a child currently inside anchorUnits
                // (either a married spouse in primaryUnits OR a promoted unmarried bio parent like Angelica / Junnie!)
                val members = listOfNotNull(u.primary, u.spouse) + u.formerSpouses
                members.forEach { m ->
                    childrenOfPerson[canon(m.id)]?.forEach { ch ->
                        val chUid = personToUnitId[canon(ch.id)] ?: return@forEach
                        if (chUid in anchorUnits && bridgedLinks.none { canon(it.second.id) == canon(ch.id) }) {
                            bridgedLinks.add(chUid to ch)
                        } else if (chUid in inactiveOtherUnitsMap && matchedInactiveSlot == null) {
                            matchedInactiveSlot = inactiveOtherUnitsMap[chUid]
                        }
                    }
                }
            }

            if (bridgedLinks.isNotEmpty()) {
                // Prefer bridging onto the exact promoted unmarried biological co-parent (e.g. Angelica / Junnie)
                val preferredBridge = bridgedLinks.firstOrNull { (bUid, bPerson) ->
                    val br = unmarriedBridgeByOtherUnit[bUid]
                    br != null && canon(br.otherParent.id) == canon(bPerson.id)
                }
                    ?: bridgedLinks.firstOrNull { (bUid, _) -> bUid in promotedUnmarriedOtherUnits }
                    ?: bridgedLinks.first()
                val (bUid, bPerson) = preferredBridge
                val isUnmarriedParentClan = bUid in promotedUnmarriedOtherUnits
                val clanKey = "clan_${rid}"
                val rootUnit = unitsById[rid]!!
                val surname = bPerson.effectiveBirthSurname.ifBlank {
                    rootUnit.primary.lastName.ifBlank { "In-Law" }
                }
                val memberCount = subUnitIds.sumOf { uid ->
                    val u = unitsById[uid]!!
                    listOfNotNull(u.primary, u.spouse).size + u.formerSpouses.size
                }

                // Wire clan direct child links onto bridged person(s) so connectors draw cleanly when unfolded!
                val linksToWire = if (isUnmarriedParentClan) listOf(preferredBridge) else bridgedLinks
                subUnitIds.forEach { uid ->
                    unitClanKey[uid] = clanKey
                    visitedInLawUnits.add(uid)
                    val u = unitsById[uid] ?: return@forEach
                    val unitMembers = listOfNotNull(u.primary, u.spouse) + u.formerSpouses
                    linksToWire.forEach { (_, targetChild) ->
                        val isDirectParentOfBridge = unitMembers.any { m ->
                            val mc = canon(m.id)
                            mc == canon(targetChild.fatherId) ||
                                mc == canon(targetChild.motherId) ||
                                mc == canon(targetChild.effectiveAdoptiveFatherId()) ||
                                mc == canon(targetChild.effectiveAdoptiveMotherId())
                        }
                        if (isDirectParentOfBridge) {
                            val uKey = mainUnionKey(uid)
                            val existingKids = u.directChildIdsByUnion.getOrPut(uKey) { mutableListOf() }
                            if (existingKids.none { canon(it) == canon(targetChild.id) }) {
                                existingKids.add(targetChild.id)
                            }
                        }
                    }
                }
                linksToWire.forEach { (_, targetChild) ->
                    bridgePersonToClan[canon(targetChild.id)] = clanKey
                }

                // Attach side:
                // - For unmarried co-parent clan: strictly matches that co-parent's wing side!
                // - For married in-law clan: LEFT if bridged spouse sits on left side of couple, RIGHT if on right side.
                val attachSide = if (isUnmarriedParentClan) {
                    unmarriedBridgeByOtherUnit[bUid]?.otherSide ?: AttachSide.RIGHT
                } else {
                    val bUnit = unitsById[bUid]
                    val isLeftSide = bUnit != null && canon(bUnit.primary.id) == canon(bPerson.id) && bUnit.spouse != null
                    if (isLeftSide) AttachSide.LEFT else AttachSide.RIGHT
                }

                inLawClans.add(
                    InLawClanSpec(
                        clanKey = clanKey,
                        surname = surname,
                        bridgePersonId = bPerson.id,
                        bridgeUnitId = bUid,
                        rootUnitIds = listOf(rid),
                        memberUnitIds = subUnitIds,
                        memberCount = memberCount,
                        attachSide = attachSide,
                        isUnmarriedCoParentClan = isUnmarriedParentClan
                    )
                )
            } else if (matchedInactiveSlot != null) {
                // Keep inactive extra co-parent's extended clan neatly tucked away (never dump as disconnected island!)
                subUnitIds.forEach { uid ->
                    suppressedExtraCoParentUnits.add(uid)
                    unitToExtraCoParentSlot[uid] = matchedInactiveSlot!!
                }
            } else {
                disconnectedIslandRoots.add(rid)
            }
        }

        // Build foldable Home Clan spec whenever at least 1 connected family clan exists AND the Home family
        // has ancestors/siblings above the founding bridge person (so BOTH sides fold/open cleanly!)
        val bridgeCanons = mergedBridgePersonIds.map { canon(it) }.filter { it.isNotEmpty() }.toSet()
        val homeClanSpec: HomeClanSpec? = if (primaryAnchorRoot != null && inLawClans.isNotEmpty()) {
            val foundingUnmarriedBridge = if (bridgeCanons.isNotEmpty()) {
                unmarriedCoParentBridges.firstOrNull { br ->
                    (canon(br.primaryParent.id) in bridgeCanons || canon(br.otherParent.id) in bridgeCanons) &&
                        inLawClans.any { it.bridgeUnitId == br.otherUnitId }
                }
            } else null
            val foundingInLaw = if (bridgeCanons.isNotEmpty()) {
                inLawClans.firstOrNull { clan ->
                    val bUnit = unitsById[clan.bridgeUnitId]
                    canon(clan.bridgePersonId) in bridgeCanons ||
                        (bUnit != null && (canon(bUnit.primary.id) in bridgeCanons ||
                            bUnit.spouse?.let { canon(it.id) in bridgeCanons } == true))
                }
            } else null
            val legacyUnmarriedBridge = if (foundingInLaw == null) {
                unmarriedCoParentBridges.firstOrNull { br ->
                    inLawClans.any { it.bridgeUnitId == br.otherUnitId }
                } ?: unmarriedCoParentBridges.firstOrNull()
            } else null
            val activeUnmarriedBridge = foundingUnmarriedBridge ?: legacyUnmarriedBridge
            val (hBridgeUid, hBridgePerson, hAttachSide) = if (activeUnmarriedBridge != null) {
                val side = if (activeUnmarriedBridge.otherSide == AttachSide.RIGHT) WingSide.LEFT else WingSide.RIGHT
                Triple(activeUnmarriedBridge.primaryUnitId, activeUnmarriedBridge.primaryParent, side)
            } else {
                val targetInLaw = foundingInLaw ?: inLawClans.first()
                val bUnit = unitsById[targetInLaw.bridgeUnitId]
                val homePartner = if (bUnit != null) {
                    if (canon(bUnit.primary.id) == canon(targetInLaw.bridgePersonId)) bUnit.spouse ?: bUnit.primary else bUnit.primary
                } else {
                    unitsById[primaryAnchorRoot]!!.primary
                }
                val side = if (targetInLaw.attachSide == AttachSide.RIGHT) WingSide.LEFT else WingSide.RIGHT
                Triple(targetInLaw.bridgeUnitId, homePartner, side)
            }
            val bridgeDescUnits = mutableSetOf<String>()
            fun collectBridgeSub(uid: String) {
                if (!bridgeDescUnits.add(uid)) return
                unitsById[uid]?.childUnitIdsByUnion?.values?.flatten()?.forEach { collectBridgeSub(it) }
            }
            collectBridgeSub(hBridgeUid)
            val outerHomeUnits = primaryUnits.filter { it !in bridgeDescUnits && it !in suppressedExtraCoParentUnits }
            val outerCount = outerHomeUnits.sumOf { uid ->
                val u = unitsById[uid] ?: return@sumOf 0
                listOfNotNull(u.primary, u.spouse).size + u.formerSpouses.size
            }
            val totalHomeCount = primaryUnits.filter { it !in suppressedExtraCoParentUnits }.sumOf { uid ->
                val u = unitsById[uid] ?: return@sumOf 0
                listOfNotNull(u.primary, u.spouse).size + u.formerSpouses.size
            }
            if (outerCount > 0) {
                val rootPrimary = unitsById[primaryAnchorRoot]?.primary
                val homeSurname = hBridgePerson.effectiveBirthSurname.ifBlank {
                    rootPrimary?.lastName?.ifBlank { "Home" } ?: "Home"
                }
                HomeClanSpec(
                    clanKey = "home_${primaryAnchorRoot}",
                    surname = homeSurname,
                    bridgePersonId = hBridgePerson.id,
                    bridgeUnitId = hBridgeUid,
                    attachSide = hAttachSide,
                    totalMemberCount = totalHomeCount,
                    outerAncestorCount = outerCount,
                    outerUnitIds = outerHomeUnits.toSet()
                )
            } else null
        } else null

        // Promote unmarried co-parents INSIDE every In-Law Clan (e.g., Ferdinand · Imelda, Sharon · Agustine,
        // Gabriel · Ceryl, Juan Carlos · Claudie, Warren · Krisha Mae inside Cremen) so they sit directly
        // side-by-side with their clan partners INSIDE their clan's highlight box — ZERO floating Linked cards
        // and ZERO nodes ever leaking across the founding bridge!
        for (clanIdx in inLawClans.indices) {
            val clan = inLawClans[clanIdx]
            val clanMembersMutable = clan.memberUnitIds.toMutableSet()
            val islandRootSet = disconnectedIslandRoots.toSet()
            val inLawCoParentKids = linkedMapOf<CoParentPairKey, MutableList<Person>>()

            clan.memberUnitIds.forEach { childUid ->
                val cUnit = unitsById[childUid] ?: return@forEach
                listOfNotNull(cUnit.primary, cUnit.spouse).forEach { child ->
                    val fRaw = child.effectiveBiologicalFatherId() ?: child.effectiveAdoptiveFatherId()
                    val mRaw = child.effectiveBiologicalMotherId() ?: child.effectiveAdoptiveMotherId()
                    if (fRaw.isNullOrBlank() || mRaw.isNullOrBlank()) return@forEach
                    val fC = canon(fRaw)
                    val mC = canon(mRaw)
                    if (fC == mC) return@forEach
                    val isDirectionDAnchoredChild =
                        (fC in liftedUpperCanons && liftedAnchorByUpperCanon[fC] == mC) ||
                            (mC in liftedUpperCanons && liftedAnchorByUpperCanon[mC] == fC)
                    if (canon(child.id) in activeProhibitedChildCanons && !isDirectionDAnchoredChild) return@forEach
                    val fObj = byCanonId[fC] ?: return@forEach
                    val mObj = byCanonId[mC] ?: return@forEach
                    val fUid = personToUnitId[fC] ?: return@forEach
                    val mUid = personToUnitId[mC] ?: return@forEach
                    if (fUid == mUid) return@forEach

                    val fInClan = fUid in clan.memberUnitIds
                    val mInClan = mUid in clan.memberUnitIds
                    if (fInClan == mInClan) return@forEach

                    val inClanUid = if (fInClan) fUid else mUid
                    val otherUid = if (fInClan) mUid else fUid
                    if ((otherUid !in islandRootSet && !isDirectionDAnchoredChild) || otherUid in anchorUnits || otherUid in visitedInLawUnits) return@forEach

                    val inClanBio = if (fInClan) fObj else mObj
                    val otherBio = if (fInClan) mObj else fObj
                    val inClanUnit = unitsById[inClanUid] ?: return@forEach
                    val otherUnit = unitsById[otherUid] ?: return@forEach
                    val inClanCore = canon(inClanBio.id) == canon(inClanUnit.primary.id) ||
                        (inClanUnit.spouse != null && canon(inClanBio.id) == canon(inClanUnit.spouse.id))
                    val otherCore = canon(otherBio.id) == canon(otherUnit.primary.id) ||
                        (otherUnit.spouse != null && canon(otherBio.id) == canon(otherUnit.spouse.id))
                    if (!inClanCore || !otherCore) return@forEach
                    if (inClanUnit.genRow != otherUnit.genRow) return@forEach
                    if (parentUnitOf[childUid] != inClanUid) return@forEach

                    val key = CoParentPairKey(inClanUid, canon(inClanBio.id), otherUid, canon(otherBio.id))
                    val list = inLawCoParentKids.getOrPut(key) { mutableListOf() }
                    if (list.none { canon(it.id) == canon(child.id) }) {
                        list.add(child)
                    }
                }
            }

            if (inLawCoParentKids.isEmpty()) continue

            val bridgePersonCanon = canon(clan.bridgePersonId)
            fun unitReachesBridgeInClan(startUid: String): Boolean {
                val seen = mutableSetOf<String>()
                val q = ArrayDeque<String>()
                q.add(startUid)
                while (q.isNotEmpty()) {
                    val cur = q.removeFirst()
                    if (!seen.add(cur)) continue
                    if (cur == clan.bridgeUnitId) return true
                    val u = unitsById[cur] ?: continue
                    if (u.directChildIdsByUnion.values.any { list -> list.any { canon(it) == bridgePersonCanon } }) return true
                    u.childUnitIdsByUnion.values.flatten().forEach { q.add(it) }
                }
                return false
            }

            val inLawCandidates = linkedMapOf<String, MutableList<UnmarriedCoParentBridgeInternal>>()
            inLawCoParentKids.forEach { (pairKeyObj, sharedKidsRaw) ->
                val primUid = pairKeyObj.primaryUnitId
                val otherUid = pairKeyObj.otherUnitId
                val primUnit = unitsById[primUid] ?: return@forEach
                val primBio = byCanonId[pairKeyObj.primaryParentCanon] ?: return@forEach
                val otherBio = byCanonId[pairKeyObj.otherParentCanon] ?: return@forEach
                val sortedKids = sharedKidsRaw.sortedWith { a, b -> BirthOrderEngine.compareSiblings(a, b) }
                val sharedChildUids = sortedKids.mapNotNull { personToUnitId[canon(it.id)] }.distinct()
                val sharedChildIds = sortedKids.map { it.id }

                val primHasSpouse = primUnit.spouse != null
                val primBioIsPrimary = canon(primBio.id) == canon(primUnit.primary.id)
                // Free-Outer-Wing Placement: when a married couple inside an in-law clan is an ancestor of
                // the clan's bridge child (e.g., Juan ♥ Maria above Carmella bridging LEFT to Cremen), place
                // the co-parent & non-marital child on the clan's FREE outer side (away from the bridge!) so
                // the non-marital child NEVER gets trapped inside the couple's biological sibling bar!
                val otherSide = when {
                    primHasSpouse && unitReachesBridgeInClan(primUid) -> clan.attachSide
                    !primHasSpouse -> {
                        val otherIsMale = otherBio.gender.equals("Male", ignoreCase = true)
                        val primIsFemale = primBio.gender.equals("Female", ignoreCase = true)
                        if (otherIsMale || primIsFemale) AttachSide.LEFT else AttachSide.RIGHT
                    }
                    primBioIsPrimary -> AttachSide.LEFT
                    else -> AttachSide.RIGHT
                }
                val isProhibitedBridge = sortedKids.any { canon(it.id) in activeProhibitedChildCanons }
                val isPedigreeCollapseBridge = isProhibitedBridge && sortedKids.any {
                    FamilyLinkValidator.isPedigreeCollapseBirth(it, fullPersonMapForConsang, consangSnapshot)
                }
                inLawCandidates.getOrPut(primUid) { mutableListOf() }.add(
                    UnmarriedCoParentBridgeInternal(
                        pairKey = "unmarried_${primUid}__${otherUid}",
                        primaryUnitId = primUid,
                        primaryParent = primBio,
                        otherUnitId = otherUid,
                        otherParent = otherBio,
                        otherSide = otherSide,
                        sharedChildUnitIds = sharedChildUids,
                        sharedChildIds = sharedChildIds,
                        isProhibitedConsanguineous = isProhibitedBridge,
                        isPedigreeCollapse = isPedigreeCollapseBridge
                    )
                )
            }

            var clanChanged = false
            inLawCandidates.forEach { (primUid, rawList) ->
                if (primUid in bridgedPrimaryUnits) return@forEach
                val validList = rawList.filter { it.otherUnitId !in claimedOtherUnitsForBridge }
                    .sortedWith(
                        compareBy<UnmarriedCoParentBridgeInternal> { br ->
                            val firstKid = br.sharedChildIds.firstOrNull()?.let { byCanonId[canon(it)] }
                            BirthOrderEngine.fullDateSortKey(firstKid?.birthDate.orEmpty())
                        }.thenBy { it.otherUnitId }
                    )
                if (validList.isEmpty()) return@forEach

                val hubPerson = validList.first().primaryParent
                val reqIdx = activeCoParentIndexByHub[hubPerson.id]
                    ?: activeCoParentIndexByHub[canon(hubPerson.id)]
                    ?: 0
                val activeIdx = reqIdx.coerceIn(0, validList.lastIndex)
                val activeBridge = validList[activeIdx]

                val prevParentOfOther = parentUnitOf[activeBridge.otherUnitId]
                if (prevParentOfOther != null) {
                    originalParentUnitOfPromoted[activeBridge.otherUnitId] = prevParentOfOther
                    unitsById[prevParentOfOther]?.childUnitIdsByUnion?.values?.forEach { kidList ->
                        kidList.remove(activeBridge.otherUnitId)
                    }
                }

                val primUnitObj = unitsById[primUid]
                val dedicatedUnmarriedKey = unmarriedUnionKey(primUid, activeBridge.otherUnitId)
                if (primUnitObj != null && activeBridge.sharedChildUnitIds.isNotEmpty()) {
                    val sharedUidSet = activeBridge.sharedChildUnitIds.toSet()
                    val sharedCanonSet = activeBridge.sharedChildIds.map { canon(it) }.toSet()
                    primUnitObj.childUnitIdsByUnion.values.forEach { list -> list.removeAll(sharedUidSet) }
                    primUnitObj.directChildIdsByUnion.values.forEach { list -> list.removeAll { canon(it) in sharedCanonSet } }
                    primUnitObj.childUnitIdsByUnion[dedicatedUnmarriedKey] = activeBridge.sharedChildUnitIds.toMutableList()
                    primUnitObj.directChildIdsByUnion[dedicatedUnmarriedKey] = activeBridge.sharedChildIds.toMutableList()
                    activeBridge.sharedChildUnitIds.forEach { cUid ->
                        parentUnionOf[cUid] = dedicatedUnmarriedKey
                    }
                    unionToUnitId[dedicatedUnmarriedKey] = primUid
                }

                bridgedPrimaryUnits.add(primUid)
                claimedOtherUnitsForBridge.add(activeBridge.otherUnitId)
                promotedUnmarriedOtherUnits.add(activeBridge.otherUnitId)
                unmarriedCoParentBridges.add(activeBridge)
                disconnectedIslandRoots.remove(activeBridge.otherUnitId)

                // Fold promoted co-parent (and any solo subtree) directly into this clan's membership & count!
                fun absorbIntoClan(uId: String) {
                    if (!clanMembersMutable.add(uId)) return
                    unitClanKey[uId] = clan.clanKey
                    visitedInLawUnits.add(uId)
                    unitsById[uId]?.childUnitIdsByUnion?.values?.flatten()?.forEach { absorbIntoClan(it) }
                }
                absorbIntoClan(activeBridge.otherUnitId)

                if (validList.size >= 2) {
                    extraCoParentGroups.add(
                        ExtraCoParentGroupInternal(
                            hubPerson = hubPerson,
                            primaryUnitId = primUid,
                            side = activeBridge.otherSide,
                            activeIndex = activeIdx,
                            bridges = validList
                        )
                    )
                    validList.forEachIndexed { idx, br ->
                        if (idx != activeIdx) {
                            inactiveOtherUnitsMap[br.otherUnitId] = hubPerson.id to idx
                            disconnectedIslandRoots.remove(br.otherUnitId)
                            fun suppressTree(uId: String) {
                                if (!suppressedExtraCoParentUnits.add(uId)) return
                                unitToExtraCoParentSlot[uId] = hubPerson.id to idx
                                unitsById[uId]?.childUnitIdsByUnion?.values?.flatten()?.forEach { suppressTree(it) }
                            }
                            br.sharedChildUnitIds.forEach { suppressTree(it) }
                            suppressTree(br.otherUnitId)
                        }
                    }
                }
                clanChanged = true
            }

            if (clanChanged) {
                val updatedCount = clanMembersMutable.sumOf { uid ->
                    val u = unitsById[uid] ?: return@sumOf 0
                    listOfNotNull(u.primary, u.spouse).size + u.formerSpouses.size
                }
                inLawClans[clanIdx] = clan.copy(
                    memberUnitIds = clanMembersMutable,
                    memberCount = updatedCount
                )
            }
        }

        // Reorder each primary parent's children (across ALL ancestor generations up to the root!) so
        // LEFT-attached bridges & their ancestor chains sit first and RIGHT-attached bridges & their
        // ancestor chains sit last — mathematically preventing cross-sibling & cross-clan intersections!
        val clanByBridgeCanon = inLawClans.associateBy { canon(it.bridgePersonId) }
        val ancestorLeftBridgeUnits = mutableSetOf<String>()
        val ancestorRightBridgeUnits = mutableSetOf<String>()
        inLawClans.forEach { clan ->
            var walk: String? = clan.bridgeUnitId
            val seen = mutableSetOf<String>()
            while (walk != null && seen.add(walk)) {
                val isHomeUnit = walk in primaryUnits
                val pinRight = if (isHomeUnit) clan.attachSide == AttachSide.RIGHT else clan.attachSide == AttachSide.LEFT
                if (pinRight) ancestorRightBridgeUnits.add(walk) else ancestorLeftBridgeUnits.add(walk)
                walk = parentUnitOf[walk]
            }
        }
        unmarriedCoParentBridges.forEach { br ->
            if (br.primaryUnitId !in primaryUnits) return@forEach
            val targetSet = if (br.otherSide == AttachSide.LEFT) ancestorLeftBridgeUnits else ancestorRightBridgeUnits
            var walk: String? = br.primaryUnitId
            val seen = mutableSetOf<String>()
            while (walk != null && seen.add(walk)) {
                targetSet.add(walk)
                walk = parentUnitOf[walk]
            }
        }
        unitsById.values.forEach { u ->
            u.childUnitIdsByUnion.values.forEach { list ->
                if (list.size >= 2) {
                    val leftBridged = mutableListOf<String>()
                    val regular = mutableListOf<String>()
                    val rightBridged = mutableListOf<String>()
                    list.forEach { cid ->
                        val cu = unitsById[cid]!!
                        val directSide = unmarriedBridgeByPrimaryUnit[cid]?.otherSide
                            ?: listOfNotNull(cu.primary, cu.spouse)
                                .firstNotNullOfOrNull { clanByBridgeCanon[canon(it.id)] }?.attachSide
                        val bridgeSide = directSide ?: when {
                            cid in ancestorRightBridgeUnits && cid !in ancestorLeftBridgeUnits -> AttachSide.RIGHT
                            cid in ancestorLeftBridgeUnits && cid !in ancestorRightBridgeUnits -> AttachSide.LEFT
                            else -> null
                        }
                        when (bridgeSide) {
                            AttachSide.LEFT -> leftBridged.add(cid)
                            AttachSide.RIGHT -> rightBridged.add(cid)
                            null -> regular.add(cid)
                        }
                    }
                    if (leftBridged.isNotEmpty() || rightBridged.isNotEmpty()) {
                        list.clear()
                        list.addAll(leftBridged)
                        list.addAll(regular)
                        list.addAll(rightBridged)
                    }
                }
            }
        }

        return StructuralGraph(
            byCanonId = byCanonId,
            gen1Map = gen1Map,
            unitsById = unitsById,
            personToUnitId = personToUnitId,
            parentUnitOf = parentUnitOf,
            parentUnionOf = parentUnionOf,
            unionToUnitId = unionToUnitId,
            primaryRoots = primaryRoots,
            primaryUnits = primaryUnits,
            inLawClans = inLawClans,
            disconnectedIslandRoots = disconnectedIslandRoots,
            unitClanKey = unitClanKey,
            bridgePersonToClan = bridgePersonToClan,
            unmarriedCoParentBridges = unmarriedCoParentBridges,
            promotedUnmarriedOtherUnits = promotedUnmarriedOtherUnits,
            originalParentUnitOfPromoted = originalParentUnitOfPromoted,
            childrenOfPerson = childrenOfPerson,
            homeClanSpec = homeClanSpec,
            extraCoParentGroups = extraCoParentGroups,
            suppressedExtraCoParentUnits = suppressedExtraCoParentUnits,
            unitToExtraCoParentSlot = unitToExtraCoParentSlot,
            crossGenInLawMarriages = crossGenInLawMarriages,
            crossGenLegallyMarriedPairKeys = crossGenLegallyMarriedPairKeys,
            activeProhibitedChildCanons = activeProhibitedChildCanons
        )
    }

    private fun getVisibleChildrenGroupedByUnion(
        unit: InternalUnit,
        visibleUnitSet: Set<String>,
        foldedUnionIds: Set<String>
    ): List<Pair<String, List<String>>> {
        val result = mutableListOf<Pair<String, List<String>>>()
        val (formerLeft, formerRight) = partitionFormerSpouses(unit)
        val orderedKeys = linkedSetOf<String>().apply {
            formerLeft.forEach { add(formerUnionKey(unit.unitId, it.id)) }
            add(singleParentUnionKey(unit.unitId, unit.primary.id))
            add(mainUnionKey(unit.unitId))
            unit.spouse?.let { add(singleParentUnionKey(unit.unitId, it.id)) }
            formerRight.forEach { add(formerUnionKey(unit.unitId, it.id)) }
            addAll(unit.childUnitIdsByUnion.keys)
        }
        orderedKeys.forEach { uKey ->
            if (uKey !in foldedUnionIds) {
                val kids = unit.childUnitIdsByUnion[uKey].orEmpty().filter { it in visibleUnitSet }
                if (kids.isNotEmpty()) {
                    result.add(uKey to kids)
                }
            }
        }
        return result
    }

    private fun getVisibleChildrenOrdered(
        unit: InternalUnit,
        visibleUnitSet: Set<String>,
        foldedUnionIds: Set<String>
    ): List<String> {
        return getVisibleChildrenGroupedByUnion(unit, visibleUnitSet, foldedUnionIds).flatMap { it.second }
    }

    private fun countDescendantPeople(
        childUnitIds: List<String>,
        unitsById: Map<String, InternalUnit>,
        visited: MutableSet<String> = mutableSetOf()
    ): Int {
        var count = 0
        childUnitIds.forEach { uid ->
            if (!visited.add(uid)) return@forEach
            val u = unitsById[uid] ?: return@forEach
            count += listOfNotNull(u.primary, u.spouse).size + u.formerSpouses.size
            count += countDescendantPeople(u.childUnitIdsByUnion.values.flatten(), unitsById, visited)
        }
        return count
    }

    private fun findHubPartner(unit: InternalUnit, formerPerson: Person): Person {
        val sp = unit.spouse ?: return unit.primary
        val fC = canon(formerPerson.id)
        val pMatches = unit.primary.formerSpouseIds.any { canon(it) == fC } ||
            canon(formerPerson.spouseId) == canon(unit.primary.id)
        val sMatches = sp.formerSpouseIds.any { canon(it) == fC } ||
            canon(formerPerson.spouseId) == canon(sp.id)
        return if (sMatches && !pMatches) sp else unit.primary
    }

    private fun resolveMaritalStyle(p1: Person, p2: Person, isFormerSlot: Boolean): String {
        val mutuallyActiveMarried = !isFormerSlot &&
            FamilyLinkValidator.isSameId(p1.spouseId, p2.id) &&
            FamilyLinkValidator.isSameId(p2.spouseId, p1.id) &&
            p1.maritalStatus.equals("Married", ignoreCase = true) &&
            p2.maritalStatus.equals("Married", ignoreCase = true) &&
            p1.isLiving && p1.deathDate.isBlank() &&
            p2.isLiving && p2.deathDate.isBlank()
        if (mutuallyActiveMarried) return "ACTIVE"

        val rec = p1.marriageRecordFor(p2.id) ?: p2.marriageRecordFor(p1.id)
        if (rec != null && rec.status.isNotBlank()) {
            when (rec.status.trim().lowercase(Locale.ROOT)) {
                "annulled", "divorced" -> return "ENDED"
                "widowed", "late" -> return "WIDOWED"
                "active" -> if (!isFormerSlot) return "ACTIVE"
            }
        }
        val endedStatuses = setOf("annulled", "divorced")
        val p1Ended = p1.maritalStatus.trim().lowercase(Locale.ROOT) in endedStatuses
        val p2Ended = p2.maritalStatus.trim().lowercase(Locale.ROOT) in endedStatuses
        if (isFormerSlot) {
            // If the former spouse (`p2`) passed away, treat as Late Spouse (`WIDOWED`);
            // if living & marked Annulled/Divorced, treat as Former Spouse (`ENDED`) even if `p1` later passed away.
            if (!p2.isLiving || p2.deathDate.isNotBlank()) return "WIDOWED"
            if (p2Ended || p1Ended) return "ENDED"
            if (!p1.isLiving || p1.deathDate.isNotBlank()) return "WIDOWED"
            return "ENDED"
        }
        if (!p1.isLiving || !p2.isLiving || p1.deathDate.isNotBlank() || p2.deathDate.isNotBlank()) {
            return "WIDOWED"
        }
        if (p1Ended || p2Ended) {
            return "ENDED"
        }
        return "ACTIVE"
    }

    private fun isNonBiologicalLink(child: Person, parentId1: String?, parentId2: String?): Boolean {
        val fType = child.fatherRelationshipType.trim()
        val mType = child.motherRelationshipType.trim()
        val isFatherNonBio = fType.equals("Adoptive", ignoreCase = true) ||
            fType.equals("Adopted", ignoreCase = true) ||
            fType.equals("Step", ignoreCase = true)
        val isMotherNonBio = mType.equals("Adoptive", ignoreCase = true) ||
            mType.equals("Adopted", ignoreCase = true) ||
            mType.equals("Step", ignoreCase = true)

        if (parentId1 != null && FamilyLinkValidator.isSameId(parentId1, child.fatherId) && isFatherNonBio) return true
        if (parentId1 != null && FamilyLinkValidator.isSameId(parentId1, child.motherId) && isMotherNonBio) return true
        if (parentId1 != null && FamilyLinkValidator.isSameId(parentId1, child.adoptiveFatherId)) return true
        if (parentId1 != null && FamilyLinkValidator.isSameId(parentId1, child.adoptiveMotherId)) return true
        if (parentId2 != null && FamilyLinkValidator.isSameId(parentId2, child.fatherId) && isFatherNonBio) return true
        if (parentId2 != null && FamilyLinkValidator.isSameId(parentId2, child.motherId) && isMotherNonBio) return true
        if (parentId2 != null && FamilyLinkValidator.isSameId(parentId2, child.adoptiveFatherId)) return true
        if (parentId2 != null && FamilyLinkValidator.isSameId(parentId2, child.adoptiveMotherId)) return true
        return false
    }
}
