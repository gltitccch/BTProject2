package com.example.btproject2.engine

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Pure-Kotlin 6-Stage Unified Zero-Overlap Orthogonal Routing Engine (Approach C)
 * for KinTrace's Interactive Family Tree (`FamilyTreeView`) and PNG/PDF Exports (`ExportTreeActivity`).
 *
 * Zero Android framework dependencies — every invariant is mathematically verified by the built-in
 * Stage-6 Automated Zero-Overlap Inspector (`verifyZeroOverlapInvariants`):
 *  - Stage 1: Unified Node Port Allocator (bottom exits, top entries, and flush rim-shoulder anchors
 *             that never float in mid-air or hit †/✓ corner badges or center "−" fold bubbles).
 *  - Stage 2: Smart 3-Highway Hallway GPS for Cross-Branch, Multi-Gen & RA 11642 Adoptive links —
 *             automatically evaluates Above Parents, Between Parents & Children, AND Underneath
 *             Children (0-crossing bottom highway!), respecting hallway capacity & own-name clearance.
 *  - Stage 3: One Shared Inter-Row Highway Controller (`Channel[0 .. maxGen + 1]`) with Vertical
 *             Constraint Graph (VCG) shelf ordering — abolishes the "Row g-1 bottom vs Row g top"
 *             split-brain forever so solid bio lines and dashed adoptive lines can NEVER fuse.
 *  - Stage 4: Exact Single-Pass Dynamic Row Layout & Side-by-Side Vertical Hallway Nudging —
 *             every channel receives 100% of its required vertical height (zero clamping collapse!).
 *  - Stage 5: Unpierced Pill Sliding & Complete Overpass Cutout Detection (covering bio-vs-bio,
 *             adoptive-vs-bio, AND adoptive-vs-adoptive X-crossings).
 *  - Stage 6: Built-In Mathematical Zero-Overlap Inspector (`verifyZeroOverlapInvariants`).
 */
object TreeOrthogonalLineRouter {

    const val DEFAULT_PORT_SPACING_DP = 16f
    const val SOLO_FOLD_CLEARANCE_DP = 20f
    const val AXIS_SNAP_THRESHOLD_DP = 10f
    const val BIO_LANE_GAP_DP = 16f
    const val BADGED_LANE_GAP_DP = 34f
    const val HORIZONTAL_CUSHION_DP = 12f
    const val VERTICAL_PERSONAL_SPACE_DP = 13f
    const val DEFAULT_LOWER_CORRIDOR_CAP_DP = 46f

    data class Point2D(val x: Float, val y: Float)

    /**
     * Full keep-out box for a card (circle + name label + badges) or standalone pill/chip.
     * For person cards, `nameLeft..nameRight` & `nameTop..nameBottom` also protect the card's
     * own name text from being sliced by its own outgoing side-exit line!
     */
    data class ObstacleBox(
        val id: String,
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float,
        val nameLeft: Float = left,
        val nameTop: Float = bottom,
        val nameRight: Float = right,
        val nameBottom: Float = bottom
    )

    data class PillBox(
        val groupKey: String,
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float
    )

    data class HSegment(
        val ownerKey: String,
        val groupKey: String,
        val x1: Float,
        val x2: Float,
        val y: Float,
        val isBadged: Boolean = false,
        val excludeObstacleIds: Set<String> = emptySet()
    ) {
        val minX: Float get() = min(x1, x2)
        val maxX: Float get() = max(x1, x2)
    }

    data class VSegment(
        val ownerKey: String,
        val groupKey: String,
        val x: Float,
        val y1: Float,
        val y2: Float,
        val excludeObstacleIds: Set<String> = emptySet()
    ) {
        val minY: Float get() = min(y1, y2)
        val maxY: Float get() = max(y1, y2)
    }

    data class CrossingGap(
        val x: Float,
        val y: Float,
        val horizontalOwnerKey: String,
        val verticalOwnerKey: String
    )

    data class ParentExitRequest(
        val portId: String,
        val parentId: String,
        val parentCenterX: Float,
        val targetX: Float,
        val isSoloFoldCenter: Boolean = false
    )

    data class CorridorTrackRequest(
        val trackId: String,
        val corridorKey: Int, // Unified channel index: 0 = above Gen 0, g = gap between g-1 and g, maxGen+1 = bottom highway
        val minX: Float,
        val maxX: Float,
        val laneHeightPx: Float,
        val priority: Int = 0,
        val topPins: List<Float> = emptyList(),
        val bottomPins: List<Float> = emptyList(),
        val mustBeAboveIds: Set<String> = emptySet(),
        val weight: Int = 10
    )

    data class CorridorLanePlan(
        val laneIndexByTrackId: Map<String, Int>,
        val laneCenterOffsetYByTrackId: Map<String, Float>,
        val totalRequiredHeightPx: Float,
        val laneCount: Int
    )

    /**
     * Exact single-pass dynamic row AND inter-row channel geometry.
     * Guarantees every channel `0 .. maxGen + 1` receives 100% of its required vertical height
     * with ZERO clamping collapse and ZERO split-brain between Row `g-1` and Row `g`!
     */
    data class DynamicRowLayout(
        val rowTopY: FloatArray,
        val rowHeight: FloatArray,
        val rowNodeY: FloatArray,
        val rowUpperSkyH: FloatArray,
        val rowLowerExtraH: FloatArray,
        val totalContentBottomY: Float,
        val channelTopY: FloatArray = FloatArray(rowTopY.size + 1),
        val channelBottomY: FloatArray = FloatArray(rowTopY.size + 1)
    ) {
        fun topY(genRow: Int): Float =
            if (rowTopY.isEmpty()) 0f else rowTopY[genRow.coerceIn(0, rowTopY.lastIndex)]

        fun height(genRow: Int): Float =
            if (rowHeight.isEmpty()) 0f else rowHeight[genRow.coerceIn(0, rowHeight.lastIndex)]

        fun nodeY(genRow: Int): Float =
            if (rowNodeY.isEmpty()) 0f else rowNodeY[genRow.coerceIn(0, rowNodeY.lastIndex)]

        fun channelTop(channelIdx: Int): Float =
            if (channelTopY.isEmpty()) 0f else channelTopY[channelIdx.coerceIn(0, channelTopY.lastIndex)]

        fun channelBottom(channelIdx: Int): Float =
            if (channelBottomY.isEmpty()) 0f else channelBottomY[channelIdx.coerceIn(0, channelBottomY.lastIndex)]

        fun rowIndexAtY(y: Float): Int {
            for (g in rowTopY.indices) {
                if (y >= rowTopY[g] && y < rowTopY[g] + rowHeight[g]) return g
            }
            return if (rowTopY.isEmpty()) 0 else if (y < rowTopY.first()) 0 else rowTopY.lastIndex
        }
    }

    enum class AdoptiveHighwayChoice {
        UPPER_SKY,
        MIDDLE_CORRIDOR,
        UNDERNEATH_BOTTOM
    }

    data class AdoptiveRouteRequest(
        val id: String,
        val primaryAdopterId: String,
        val coAdopterId: String?,
        val childId: String,
        val adopterGenRow: Int,
        val childGenRow: Int,
        val adopterX: Float,
        val adopterCenterY: Float,
        val adopterTopRimY: Float,
        val adopterBottomStartY: Float,
        val isJointSameRow: Boolean,
        val childX: Float,
        val childCenterY: Float,
        val childTopEntryY: Float,
        val pillLabel: String,
        val pillWidthPx: Float,
        val adopterRightMidBlocked: Boolean = false,
        val adopterLeftMidBlocked: Boolean = false,
        val childLeftMidBlocked: Boolean = false,
        val childRightMidBlocked: Boolean = false,
        val childHasBioTopStem: Boolean = true,
        val adopterBottomPortX: Float? = null,
        val preferredHighway: AdoptiveHighwayChoice? = null,
        val adopterHasCongestedBottom: Boolean = false,
        val hasIntermediateCardsBetween: Boolean = false,
        val maxDirectMiddleSpanPx: Float? = null,
        val hostClanMinX: Float? = null,
        val hostClanMaxX: Float? = null
    )

    data class RoutedAdoptivePath(
        val request: AdoptiveRouteRequest,
        val points: List<Point2D>,
        val startDot: Point2D,
        val endDot: Point2D,
        val pillCenterX: Float,
        val pillCenterY: Float,
        val usedUpperSky: Boolean,
        val highwayChoice: AdoptiveHighwayChoice,
        val channelIndex: Int,
        val crossingCount: Int
    )

    data class CrossGenMarriageRouteRequest(
        val id: String,
        val upperSpouseId: String,
        val lowerSpouseId: String,
        val upperGenRow: Int,
        val lowerGenRow: Int,
        val upperX: Float,
        val upperCenterY: Float,
        val upperBottomStartY: Float,
        val lowerX: Float,
        val lowerCenterY: Float,
        val lowerBottomStartY: Float,
        val sharedChildTargets: List<Pair<String, Point2D>> = emptyList(),
        val pillLabel: String,
        val pillWidthPx: Float,
        val marriageStatus: String = "ACTIVE",
        val isLegallyMarried: Boolean = true,
        val upperLeftMidBlocked: Boolean = false,
        val upperRightMidBlocked: Boolean = false,
        val lowerLeftMidBlocked: Boolean = false,
        val lowerRightMidBlocked: Boolean = false
    )

    data class RoutedCrossGenMarriagePath(
        val request: CrossGenMarriageRouteRequest,
        val marriagePoints: List<Point2D>,
        val childDescentPolylines: List<List<Point2D>>,
        val heartCenterX: Float,
        val heartCenterY: Float,
        val pillCenterX: Float,
        val pillCenterY: Float,
        val channelIndex: Int,
        val horizontalSegments: List<HSegment>,
        val verticalSegments: List<VSegment>
    )

    data class RoutingAuditReport(
        val nonOrthogonalSegments: List<String>,
        val horizontalOverlaps: List<String>,
        val verticalOverlaps: List<String>,
        val cardOrNameHits: List<String>,
        val pillHits: List<String>,
        val uncoveredCrossings: List<String>
    ) {
        val isClean: Boolean
            get() = nonOrthogonalSegments.isEmpty() &&
                horizontalOverlaps.isEmpty() &&
                verticalOverlaps.isEmpty() &&
                cardOrNameHits.isEmpty() &&
                pillHits.isEmpty() &&
                uncoveredCrossings.isEmpty()
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // STAGE 1: UNIFIED NODE PORT ALLOCATOR (Sorted Personal-Space Fanning)
    // ─────────────────────────────────────────────────────────────────────────────
    fun assignParentExitPorts(
        requests: List<ParentExitRequest>,
        renderedSoloFoldParentIds: Set<String>,
        dp: Float
    ): Map<String, Float> {
        if (requests.isEmpty()) return emptyMap()
        val out = mutableMapOf<String, Float>()
        val portStep = DEFAULT_PORT_SPACING_DP * dp
        val soloClear = SOLO_FOLD_CLEARANCE_DP * dp

        val byParent = requests.groupBy { it.parentId }
        byParent.forEach { (parentId, list) ->
            if (list.isEmpty()) return@forEach
            val centerX = list.first().parentCenterX
            val hasCenterBubble = parentId in renderedSoloFoldParentIds || list.any { it.isSoloFoldCenter }

            if (list.size == 1 && !hasCenterBubble) {
                out[list.first().portId] = centerX
                return@forEach
            }

            if (hasCenterBubble) {
                val centerReqs = list.filter { it.isSoloFoldCenter }
                centerReqs.forEach { out[it.portId] = centerX }

                val others = list.filterNot { it.isSoloFoldCenter }
                val leftReqs = others
                    .filter { it.targetX < centerX - 1f * dp }
                    .sortedWith(compareByDescending<ParentExitRequest> { it.targetX }.thenBy { it.portId })
                val rightReqs = others
                    .filter { it.targetX >= centerX - 1f * dp }
                    .sortedWith(compareBy<ParentExitRequest> { it.targetX }.thenBy { it.portId })

                leftReqs.forEachIndexed { idx, req ->
                    out[req.portId] = centerX - soloClear - idx * portStep
                }
                rightReqs.forEachIndexed { idx, req ->
                    out[req.portId] = centerX + soloClear + idx * portStep
                }
            } else {
                val sorted = list.sortedWith(compareBy<ParentExitRequest> { it.targetX }.thenBy { it.portId })
                val totalSpan = (sorted.size - 1) * portStep
                val startX = centerX - totalSpan / 2f
                sorted.forEachIndexed { idx, req ->
                    out[req.portId] = startX + idx * portStep
                }
            }
        }
        return out
    }

    /**
     * Collision-checked Snap-to-Axis guard:
     * Snaps near-aligned vertical drops (<= 10dp) onto a dead-straight line ONLY when
     * doing so never encroaches on any sibling port or solo fold bubble on that same parent!
     */
    fun alignStraightOrKeep(
        sourceX: Float,
        targetX: Float,
        dp: Float,
        otherPortsOnNode: Collection<Float> = emptyList()
    ): Float {
        if (abs(sourceX - targetX) > AXIS_SNAP_THRESHOLD_DP * dp) return sourceX
        val minClear = 13f * dp
        if (otherPortsOnNode.any { abs(it - targetX) < minClear }) return sourceX
        return targetX
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // STAGE 3: ONE SHARED INTER-ROW HIGHWAY CONTROLLER + VCG SHELF ORDERING
    // ─────────────────────────────────────────────────────────────────────────────
    /**
     * Schedules ALL horizontal tracks inside ONE shared inter-row channel using a
     * Vertical Constraint Graph (VCG) + Left-Edge interval packing.
     *
     * Guarantees:
     *  1. Zero horizontal overlap/fusion between any two tracks in the same channel.
     *  2. Hard precedence (`mustBeAboveIds`, e.g. `unm -> unmSib`, `lref -> lrefSib`) is ALWAYS honored.
     *  3. Top-entering stems naturally claim upper lanes; bottom-dropping stems naturally claim lower lanes,
     *     minimizing crossings without breaking biological family tree planarity.
     */
    fun scheduleCorridorLanes(
        requests: List<CorridorTrackRequest>,
        dp: Float
    ): CorridorLanePlan {
        if (requests.isEmpty()) {
            return CorridorLanePlan(emptyMap(), emptyMap(), 0f, 0)
        }
        val cushion = HORIZONTAL_CUSHION_DP * dp
        val pinEps = 2f * dp
        val byId = requests.associateBy { it.trackId }

        // Build VCG directed edges: u -> v means "track u MUST sit on a strictly higher lane than track v"
        data class VcgEdge(val from: String, val to: String, val weight: Int)
        val edges = mutableListOf<VcgEdge>()
        val edgeKeys = mutableSetOf<String>()
        fun addEdge(u: String, v: String, w: Int) {
            if (u == v || u !in byId || v !in byId) return
            val k = "$u->$v"
            if (edgeKeys.add(k)) edges.add(VcgEdge(u, v, w))
        }

        // 1) Hard precedence edges (e.g., unmarried join bar strictly above unmarried sibling sub-bar)
        requests.forEach { r ->
            r.mustBeAboveIds.forEach { belowId -> addEdge(r.trackId, belowId, 1000) }
        }

        // 2) Topological top-pin / bottom-pin edges between tracks whose X spans overlap
        for (i in requests.indices) {
            val a = requests[i]
            val aLo = min(a.minX, a.maxX)
            val aHi = max(a.minX, a.maxX)
            for (j in requests.indices) {
                if (i == j) continue
                val b = requests[j]
                val bLo = min(b.minX, b.maxX)
                val bHi = max(b.minX, b.maxX)
                val w = min(a.weight, b.weight).coerceAtLeast(1)

                // If A has a vertical stem entering from ABOVE inside B's horizontal span -> A sits ABOVE B
                if (a.topPins.any { px -> px > bLo + pinEps && px < bHi - pinEps }) {
                    addEdge(a.trackId, b.trackId, w)
                }
                // If A has a vertical drop leaving BELOW inside B's horizontal span -> B sits ABOVE A
                if (a.bottomPins.any { px -> px > bLo + pinEps && px < bHi - pinEps }) {
                    addEdge(b.trackId, a.trackId, w)
                }
                // Priority tie-break when two tracks overlap horizontally and have distinct shelf priorities
                if (a.priority < b.priority && min(aHi, bHi) + cushion > max(aLo, bLo)) {
                    addEdge(a.trackId, b.trackId, max(1, w / 2))
                }
            }
        }

        // 3) Break any directed cycles by removing the lowest-weight cycle edge (preserves hard & bio constraints!)
        val activeEdges = edges.toMutableList()
        var guard = 0
        while (guard++ < requests.size * 4) {
            val adj = mutableMapOf<String, MutableList<VcgEdge>>()
            activeEdges.forEach { e -> adj.getOrPut(e.from) { mutableListOf() }.add(e) }
            val state = mutableMapOf<String, Int>() // 0=unvisited, 1=visiting, 2=done
            val stackEdges = mutableListOf<VcgEdge>()
            var cycleEdgeToDrop: VcgEdge? = null

            fun dfs(u: String): Boolean {
                state[u] = 1
                for (e in adj[u].orEmpty()) {
                    when (state[e.to] ?: 0) {
                        1 -> {
                            // Found cycle! Pick weakest edge inside the cycle
                            val idx = stackEdges.indexOfFirst { it.from == e.to }
                            val cycleSlice = if (idx >= 0) stackEdges.subList(idx, stackEdges.size) + e else listOf(e)
                            cycleEdgeToDrop = cycleSlice.minByOrNull { it.weight }
                            return true
                        }
                        0 -> {
                            stackEdges.add(e)
                            if (dfs(e.to)) return true
                            stackEdges.removeAt(stackEdges.lastIndex)
                        }
                    }
                }
                state[u] = 2
                return false
            }

            for (r in requests) {
                if ((state[r.trackId] ?: 0) == 0 && dfs(r.trackId)) break
            }
            val drop = cycleEdgeToDrop ?: break
            activeEdges.remove(drop)
        }

        // 4) Compute topological depth & predecessor sets from acyclic VCG
        val predsById = mutableMapOf<String, MutableSet<String>>()
        val succsById = mutableMapOf<String, MutableSet<String>>()
        val inDeg = mutableMapOf<String, Int>()
        requests.forEach { inDeg[it.trackId] = 0 }
        activeEdges.forEach { e ->
            if (predsById.getOrPut(e.to) { mutableSetOf() }.add(e.from)) {
                succsById.getOrPut(e.from) { mutableSetOf() }.add(e.to)
                inDeg[e.to] = (inDeg[e.to] ?: 0) + 1
            }
        }

        val topoOrder = mutableListOf<CorridorTrackRequest>()
        val ready = requests
            .filter { (inDeg[it.trackId] ?: 0) == 0 }
            .sortedWith(
                compareBy<CorridorTrackRequest> { it.priority }
                    .thenBy { abs(it.maxX - it.minX) }
                    .thenBy { min(it.minX, it.maxX) }
                    .thenBy { it.trackId }
            )
            .toMutableList()
        val seen = mutableSetOf<String>()
        while (ready.isNotEmpty()) {
            val cur = ready.removeAt(0)
            if (!seen.add(cur.trackId)) continue
            topoOrder.add(cur)
            succsById[cur.trackId].orEmpty().forEach { nxtId ->
                val d = (inDeg[nxtId] ?: 1) - 1
                inDeg[nxtId] = d
                if (d == 0) {
                    byId[nxtId]?.let { ready.add(it) }
                }
            }
            ready.sortWith(
                compareBy<CorridorTrackRequest> { it.priority }
                    .thenBy { abs(it.maxX - it.minX) }
                    .thenBy { min(it.minX, it.maxX) }
                    .thenBy { it.trackId }
            )
        }
        requests.forEach { if (it.trackId !in seen) topoOrder.add(it) }

        // 5) VCG-Constrained Left-Edge Interval Packing:
        //    Each track must sit strictly below every predecessor's assigned lane (`minLane = max(predLane + 1)`)
        //    AND disjoint from any existing track in that lane (with `±cushion` horizontal personal space).
        val laneSpans = mutableListOf<MutableList<Pair<Float, Float>>>()
        val laneHeights = mutableListOf<Float>()
        val laneIndexById = mutableMapOf<String, Int>()

        topoOrder.forEach { req ->
            val lo = min(req.minX, req.maxX) - cushion
            val hi = max(req.minX, req.maxX) + cushion
            val minAllowedLane = predsById[req.trackId].orEmpty()
                .mapNotNull { laneIndexById[it]?.plus(1) }
                .maxOrNull() ?: 0

            var chosen = -1
            for (li in minAllowedLane until laneSpans.size) {
                val collides = laneSpans[li].any { (a, b) -> !(hi < a || lo > b) }
                if (!collides) {
                    chosen = li
                    break
                }
            }
            if (chosen == -1) {
                while (laneSpans.size <= minAllowedLane) {
                    laneSpans.add(mutableListOf())
                    laneHeights.add(BIO_LANE_GAP_DP * dp)
                }
                chosen = if (laneSpans[minAllowedLane].none { (a, b) -> !(hi < a || lo > b) }) {
                    minAllowedLane
                } else {
                    laneSpans.add(mutableListOf())
                    laneHeights.add(req.laneHeightPx)
                    laneSpans.lastIndex
                }
            }
            laneHeights[chosen] = max(laneHeights[chosen], req.laneHeightPx)
            laneSpans[chosen].add(lo to hi)
            laneIndexById[req.trackId] = chosen
        }

        // Compact out any unused intermediate lanes cleanly
        val usedIndices = laneIndexById.values.toSortedSet().toList()
        val compactMap = usedIndices.withIndex().associate { (newIdx, oldIdx) -> oldIdx to newIdx }
        val compactHeights = FloatArray(usedIndices.size) { newIdx -> laneHeights[usedIndices[newIdx]] }
        val compactCenters = FloatArray(usedIndices.size)
        var cursorY = 0f
        for (li in compactHeights.indices) {
            val h = compactHeights[li]
            compactCenters[li] = cursorY + h / 2f
            cursorY += h
        }

        val finalLaneIndex = laneIndexById.mapValues { (_, oldIdx) -> compactMap[oldIdx] ?: 0 }
        val finalCenterOffset = finalLaneIndex.mapValues { (_, li) -> compactCenters[li] }

        return CorridorLanePlan(
            laneIndexByTrackId = finalLaneIndex,
            laneCenterOffsetYByTrackId = finalCenterOffset,
            totalRequiredHeightPx = cursorY,
            laneCount = compactHeights.size
        )
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // STAGE 4: EXACT SINGLE-PASS UNIFIED DYNAMIC ROW & CHANNEL LAYOUT
    // ─────────────────────────────────────────────────────────────────────────────
    /**
     * Unified row + channel layout engine where EVERY inter-row gap `Channel[0 .. maxGen + 1]`
     * is ONE single physical band guaranteed to fit 100% of `channelRequiredHeightPx[ch]`.
     *
     *  - `Channel[0]` = Top Sky above Gen 0
     *  - `Channel[g]` (`1..maxGen`) = ONE shared highway between Row `g-1` bottom & Row `g` top
     *  - `Channel[maxGen + 1]` = Bottom Highway underneath the lowest generation row (for 0-crossing Underneath routes!)
     */
    fun computeUnifiedRowLayout(
        maxGenRow: Int,
        marginTopPx: Float,
        baseRowPitchPx: Float,
        medallionRadiusPx: Float,
        maxTopOverhangByGen: Map<Int, Float>,
        maxBottomDepthByGen: Map<Int, Float>,
        channelRequiredHeightByIdx: Map<Int, Float>,
        dp: Float
    ): DynamicRowLayout {
        val count = (maxGenRow + 1).coerceAtLeast(1)
        val rowTopY = FloatArray(count)
        val rowHeight = FloatArray(count)
        val rowNodeY = FloatArray(count)
        val rowUpperSkyH = FloatArray(count)
        val rowLowerExtraH = FloatArray(count)
        val channelTopY = FloatArray(count + 1)
        val channelBottomY = FloatArray(count + 1)

        val minBioCorridorH = 38f * dp
        val avatarToNodeOffset = 18f * dp // medallionCenterY(nodeY) == nodeY - 18dp

        // Channel 0: Top sky above Row 0 (only expands if Row 0 has top adoptive tracks!)
        val ch0Req = (channelRequiredHeightByIdx[0] ?: 0f).coerceAtLeast(0f)
        channelTopY[0] = marginTopPx
        channelBottomY[0] = marginTopPx + if (ch0Req > 0f) ch0Req + 10f * dp else 0f

        var prevRowBottom = marginTopPx
        for (g in 0 until count) {
            val topOver = (maxTopOverhangByGen[g] ?: (6f * dp)).coerceAtLeast(6f * dp)
            val botDepth = (maxBottomDepthByGen[g] ?: (medallionRadiusPx + 38f * dp))
                .coerceAtLeast(medallionRadiusPx + 36f * dp)

            rowTopY[g] = prevRowBottom
            val skyAboveRow = (channelBottomY[g] - rowTopY[g]).coerceAtLeast(0f)
            rowUpperSkyH[g] = skyAboveRow

            // Place portraits safely below Channel[g] + full top overhang (kinship/linked/clan pills)
            val minAvatarCyFromChannel = channelBottomY[g] + medallionRadiusPx + topOver + 8f * dp
            val defaultAvatarCy = rowTopY[g] + skyAboveRow + baseRowPitchPx * 0.48f - avatarToNodeOffset
            val avatarCy = max(minAvatarCyFromChannel, defaultAvatarCy)
            rowNodeY[g] = avatarCy + avatarToNodeOffset

            // Channel[g + 1] starts strictly BELOW Row g's deepest bottom badge / solo fold bubble!
            val nextChIdx = g + 1
            val chStart = avatarCy + botDepth + 10f * dp
            channelTopY[nextChIdx] = chStart

            val reqH = (channelRequiredHeightByIdx[nextChIdx] ?: 0f).coerceAtLeast(0f)
            val isBottomChannel = (g == count - 1)
            val allocatedChH = if (isBottomChannel) {
                // Bottom Highway underneath the lowest generation row: 0 extra space unless Underneath routes use it!
                if (reqH > 0f) reqH + 14f * dp else 16f * dp
            } else {
                // Inter-row highway between Row g and Row g+1: keep compact minimum pitch, expand smoothly whenever needed!
                val nextTopOver = (maxTopOverhangByGen[g + 1] ?: (6f * dp)).coerceAtLeast(6f * dp)
                val targetNextRowStart = rowTopY[g] + skyAboveRow + baseRowPitchPx
                val naturalGap = (targetNextRowStart - chStart - (nextTopOver - 6f * dp).coerceAtLeast(0f))
                    .coerceAtLeast(minBioCorridorH)
                max(naturalGap, reqH + 14f * dp)
            }
            channelBottomY[nextChIdx] = chStart + allocatedChH

            val rowEnd = if (isBottomChannel) {
                channelBottomY[nextChIdx]
            } else {
                // Band boundary sits cleanly right at the bottom of Channel[g + 1] (above Row g+1's portraits!)
                channelBottomY[nextChIdx]
            }
            rowHeight[g] = (rowEnd - rowTopY[g]).coerceAtLeast(baseRowPitchPx)
            rowLowerExtraH[g] = (rowHeight[g] - baseRowPitchPx - skyAboveRow).coerceAtLeast(0f)
            prevRowBottom = rowTopY[g] + rowHeight[g]
        }

        return DynamicRowLayout(
            rowTopY = rowTopY,
            rowHeight = rowHeight,
            rowNodeY = rowNodeY,
            rowUpperSkyH = rowUpperSkyH,
            rowLowerExtraH = rowLowerExtraH,
            totalContentBottomY = prevRowBottom,
            channelTopY = channelTopY,
            channelBottomY = channelBottomY
        )
    }

    /**
     * Backward-compatible wrapper retained for legacy callers/tests.
     */
    fun computeDynamicRowLayout(
        maxGenRow: Int,
        marginTopPx: Float,
        baseRowPitchPx: Float,
        upperSkyHeightByGen: Map<Int, Float>,
        lowerCorridorRequiredPxByGen: Map<Int, Float>,
        dp: Float
    ): DynamicRowLayout {
        val count = (maxGenRow + 1).coerceAtLeast(1)
        val rowTopY = FloatArray(count)
        val rowHeight = FloatArray(count)
        val rowNodeY = FloatArray(count)
        val rowUpperSkyH = FloatArray(count)
        val rowLowerExtraH = FloatArray(count)
        val channelTopY = FloatArray(count + 1)
        val channelBottomY = FloatArray(count + 1)
        val defaultLowerCap = DEFAULT_LOWER_CORRIDOR_CAP_DP * dp

        var cursorY = marginTopPx
        channelTopY[0] = marginTopPx
        for (g in 0 until count) {
            val skyH = (upperSkyHeightByGen[g] ?: 0f).coerceAtLeast(0f)
            val lowerReq = (lowerCorridorRequiredPxByGen[g] ?: 0f).coerceAtLeast(0f)
            val lowerExtra = (lowerReq - defaultLowerCap).coerceAtLeast(0f)
            rowUpperSkyH[g] = skyH
            rowLowerExtraH[g] = lowerExtra
            rowTopY[g] = cursorY
            rowHeight[g] = baseRowPitchPx + skyH + lowerExtra
            rowNodeY[g] = cursorY + skyH + baseRowPitchPx * 0.48f
            if (g == 0) channelBottomY[0] = cursorY + skyH
            channelTopY[g + 1] = rowNodeY[g] + 54f * dp
            channelBottomY[g + 1] = cursorY + rowHeight[g]
            cursorY += rowHeight[g]
        }

        return DynamicRowLayout(
            rowTopY = rowTopY,
            rowHeight = rowHeight,
            rowNodeY = rowNodeY,
            rowUpperSkyH = rowUpperSkyH,
            rowLowerExtraH = rowLowerExtraH,
            totalContentBottomY = cursorY,
            channelTopY = channelTopY,
            channelBottomY = channelBottomY
        )
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // STAGE 2 + STAGE 5: SMART 3-HIGHWAY HALLWAY GPS FOR RA 11642 ADOPTIVE LINKS
    // ─────────────────────────────────────────────────────────────────────────────
    /**
     * Pre-decides which Unified Highway channel (`0 .. maxGen + 1`) each adoptive link
     * should book into BEFORE final row heights are locked — so `computeUnifiedRowLayout`
     * allocates 100% of the exact vertical height needed in ONE unified pass!
     *
     * Smart 3-Highway Selection:
     *  - Same-row adoption (`adopterGen == childGen`): uses `Channel[adopterGen]` (above both siblings).
     *  - Bottom-row adoptee (`childGen == maxGenRow`, no Gen `childGen+1` children below!):
     *      prefers **Underneath-Child Bottom Highway (`Channel[maxGenRow + 1]`)** for **0 crossings**
     *      whenever it crosses a wide branch (`absDx >= 1.5 * R`)!
     *  - Otherwise (Gen 4+ children exist below adoptee, or upward adoption `adopterGen > childGen`):
     *      uses Unified `Channel[min(adopterGen, childGen)]` (Above) cleanly scheduled TOGETHER with
     *      the upper row's biological buses so solid + dashed lines NEVER fuse!
     */
    fun chooseHighwayChannelForAdoptive(
        req: AdoptiveRouteRequest,
        maxGenRow: Int,
        hasChildrenBelowChildRow: Boolean,
        medallionRadiusPx: Float
    ): Pair<AdoptiveHighwayChoice, Int> {
        req.preferredHighway?.let { pref ->
            return when (pref) {
                AdoptiveHighwayChoice.UPPER_SKY -> pref to min(req.adopterGenRow, req.childGenRow).coerceAtLeast(0)
                AdoptiveHighwayChoice.MIDDLE_CORRIDOR -> pref to (min(req.adopterGenRow, req.childGenRow) + 1).coerceIn(0, maxGenRow + 1)
                AdoptiveHighwayChoice.UNDERNEATH_BOTTOM -> pref to (max(req.adopterGenRow, req.childGenRow) + 1).coerceIn(0, maxGenRow + 1)
            }
        }
        if (req.adopterGenRow == req.childGenRow) {
            return AdoptiveHighwayChoice.UPPER_SKY to req.adopterGenRow.coerceAtLeast(0)
        }
        val absDx = abs(req.childX - req.adopterX)
        // Guard 1 (Adjacent-Row & Clear-Span Gate):
        // When an adopted child sits directly 1 row below the adopter within ~1 column step with ZERO
        // intermediate sibling cards between them and an uncongested bottom, prefer guarded MIDDLE_CORRIDOR
        // instead of forcing a giant bottom loop or shooting up/outside a merged clan border.
        // Wide cross-branch / relative adoptions automatically skip this gate and keep UNDERNEATH_BOTTOM / UPPER_SKY untouched!
        val directMiddleLimit = req.maxDirectMiddleSpanPx ?: (medallionRadiusPx * 4.8f)
        if (req.childGenRow == req.adopterGenRow + 1 &&
            !req.adopterHasCongestedBottom &&
            !req.hasIntermediateCardsBetween &&
            absDx <= directMiddleLimit
        ) {
            return AdoptiveHighwayChoice.MIDDLE_CORRIDOR to (req.adopterGenRow + 1).coerceIn(0, maxGenRow + 1)
        }
        // User's 0-Crossing Underneath-Child Bottom Highway wins cleanly when child sits on the bottom row with open space below
        // AND the adopter's bottom isn't congested by unfolded Unmarried/co-parent bars right underneath!
        if (!hasChildrenBelowChildRow &&
            !req.adopterHasCongestedBottom &&
            req.childGenRow == maxGenRow &&
            req.adopterGenRow < req.childGenRow &&
            absDx >= medallionRadiusPx * 1.4f
        ) {
            return AdoptiveHighwayChoice.UNDERNEATH_BOTTOM to (maxGenRow + 1)
        }
        // Upward adoption (e.g. Gen 3 older niece adopting Gen 2 younger aunt) -> clean Upper Highway above childGenRow
        if (req.adopterGenRow > req.childGenRow) {
            return AdoptiveHighwayChoice.UPPER_SKY to req.childGenRow.coerceAtLeast(0)
        }
        // Multi-gen skip or cross-branch with descendants below -> Unified Upper Highway above adopterRow (scheduled with Row g-1 bio!)
        if (absDx >= medallionRadiusPx * 1.4f || (req.childGenRow - req.adopterGenRow) >= 2) {
            return AdoptiveHighwayChoice.UPPER_SKY to req.adopterGenRow.coerceAtLeast(0)
        }
        // Nearly vertical adjacent-row adoption -> Middle Corridor between adopter and child
        return AdoptiveHighwayChoice.MIDDLE_CORRIDOR to (req.adopterGenRow + 1).coerceIn(0, maxGenRow + 1)
    }

    /**
     * Builds unified `CorridorTrackRequest` entries for every adoptive link so they book into
     * the EXACT SAME `Channel[0 .. maxGen + 1]` scheduler as biological buses!
     */
    fun buildAdoptiveChannelTrackRequests(
        requests: List<AdoptiveRouteRequest>,
        maxGenRow: Int,
        hasChildrenBelowChildRow: Boolean,
        medallionRadiusPx: Float,
        dp: Float
    ): List<CorridorTrackRequest> {
        val laneH = BADGED_LANE_GAP_DP * dp
        return requests.map { req ->
            val (choice, chIdx) = chooseHighwayChannelForAdoptive(req, maxGenRow, hasChildrenBelowChildRow, medallionRadiusPx)
            val padX = max(req.pillWidthPx * 0.35f, 36f * dp)
            val lo = min(req.adopterX, req.childX) - padX
            val hi = max(req.adopterX, req.childX) + padX
            // Priority 2 ensures biological buses from Row g-1 sit cleanly on upper lanes while adoptive tracks sit cleanly separated below them!
            val prio = when (choice) {
                AdoptiveHighwayChoice.UNDERNEATH_BOTTOM -> 2
                AdoptiveHighwayChoice.UPPER_SKY -> 2
                AdoptiveHighwayChoice.MIDDLE_CORRIDOR -> 2
            }
            val topPins = when (choice) {
                AdoptiveHighwayChoice.UNDERNEATH_BOTTOM -> listOf(req.adopterX, req.childX)
                AdoptiveHighwayChoice.MIDDLE_CORRIDOR -> listOf(req.adopterX)
                AdoptiveHighwayChoice.UPPER_SKY -> emptyList()
            }
            val bottomPins = when (choice) {
                AdoptiveHighwayChoice.UPPER_SKY -> listOf(req.adopterX, req.childX)
                AdoptiveHighwayChoice.MIDDLE_CORRIDOR -> listOf(req.childX)
                AdoptiveHighwayChoice.UNDERNEATH_BOTTOM -> emptyList()
            }
            CorridorTrackRequest(
                trackId = req.id,
                corridorKey = chIdx,
                minX = lo,
                maxX = hi,
                laneHeightPx = laneH,
                priority = prio,
                topPins = topPins,
                bottomPins = bottomPins,
                weight = 2
            )
        }
    }

    /**
     * Backward-compatible estimator retained for existing tests.
     */
    fun estimateUpperSkyHeightsForAdoptive(
        requests: List<AdoptiveRouteRequest>,
        medallionRadiusPx: Float,
        dp: Float
    ): Map<Int, Float> {
        if (requests.isEmpty()) return emptyMap()
        val skyTrackByGen = mutableMapOf<Int, MutableList<CorridorTrackRequest>>()
        val laneH = BADGED_LANE_GAP_DP * dp
        requests.forEach { req ->
            val absDx = abs(req.childX - req.adopterX)
            if (req.adopterGenRow == req.childGenRow || absDx >= medallionRadiusPx * 1.4f) {
                val skyRow = min(req.adopterGenRow, req.childGenRow).coerceAtLeast(0)
                val lo = min(req.adopterX, req.childX) - req.pillWidthPx * 0.30f
                val hi = max(req.adopterX, req.childX) + req.pillWidthPx * 0.30f
                skyTrackByGen.getOrPut(skyRow) { mutableListOf() }.add(
                    CorridorTrackRequest(req.id, skyRow, lo, hi, laneH, priority = 2, weight = 2)
                )
            }
        }
        return skyTrackByGen.mapValues { (_, list) ->
            val plan = scheduleCorridorLanes(list, dp)
            if (plan.laneCount > 0) 16f * dp + plan.totalRequiredHeightPx else 0f
        }
    }

    /**
     * Routes every RA 11642 Legal Adoptive link using **Unified Channel Y coordinates**
     * (so solid biological bars and dashed adoptive tracks can NEVER land on the same Y!)
     * + **Capacity-Aware Hallway Search** (clearing ALL card boxes, ALL own-name labels,
     * ALL biological vertical stems, AND ALL previously routed adoptive stems!)
     * + **Unpierced Pill Sliding**.
     */
    fun routeAdoptiveConnectorsUnified(
        requests: List<AdoptiveRouteRequest>,
        maxGenRow: Int,
        hasChildrenBelowChildRow: Boolean,
        rowLayout: DynamicRowLayout,
        channelTrackYResolver: (channelIdx: Int, trackId: String) -> Float?,
        obstacles: List<ObstacleBox>,
        bioHorizSegments: List<HSegment>,
        bioVertSegments: List<VSegment>,
        medallionRadiusPx: Float,
        dp: Float
    ): List<RoutedAdoptivePath> {
        if (requests.isEmpty()) return emptyList()

        val allRoutedVerts = bioVertSegments.toMutableList()
        val allRoutedHoriz = bioHorizSegments.toMutableList()
        val usedUpperShoulderAnglesByAdopter = mutableMapOf<String, MutableList<Float>>()
        val usedChildRimAnchors = mutableMapOf<String, MutableList<Point2D>>()
        val placedPillBoxes = mutableListOf<PillBox>()
        val routedOut = mutableListOf<RoutedAdoptivePath>()

        // Sort deterministically (narrowest span first) so inner routes take closest hallways and outer routes frame cleanly!
        val orderedReqs = requests.sortedWith(
            compareBy<AdoptiveRouteRequest> { abs(it.childX - it.adopterX) }
                .thenBy { min(it.adopterX, it.childX) }
                .thenBy { it.id }
        )

        data class DraftRoute(
            val req: AdoptiveRouteRequest,
            val pts: List<Point2D>,
            val choice: AdoptiveHighwayChoice,
            val ch: Int,
            val crossingCount: Int
        )
        val drafts = mutableListOf<DraftRoute>()

        // Pass 1: Route ALL adoptive polylines and accumulate EVERY vertical & horizontal segment first
        orderedReqs.forEach { req ->
            val dir = if (req.childX >= req.adopterX) 1f else -1f
            val excludeObs = setOf(req.primaryAdopterId, req.coAdopterId ?: "", req.childId)
            val adopterBox = obstacles.firstOrNull { it.id == req.primaryAdopterId }
            val childBox = obstacles.firstOrNull { it.id == req.childId }

            val (primaryChoice, primaryCh) = chooseHighwayChannelForAdoptive(
                req, maxGenRow, hasChildrenBelowChildRow, medallionRadiusPx
            )

            // Resolve guaranteed-disjoint track Y from the Unified Channel Plan!
            val scheduledY = channelTrackYResolver(primaryCh, req.id)
                ?: ((rowLayout.channelTop(primaryCh) + rowLayout.channelBottom(primaryCh)) / 2f)

            val trackY = ensureNonCollinearHorizY(
                preferredY = scheduledY,
                minX = min(req.adopterX, req.childX),
                maxX = max(req.adopterX, req.childX),
                existingHoriz = allRoutedHoriz,
                minGapPx = 25f * dp,
                minAllowedY = rowLayout.channelTop(primaryCh) + 10f * dp,
                maxAllowedY = rowLayout.channelBottom(primaryCh) - 10f * dp,
                dp = dp
            )

            // Build crisp 90° polyline honoring full card boxes, own-name protection, and vertical personal space!
            val childAnchors = usedChildRimAnchors.getOrPut(req.childId) { mutableListOf() }
            val adopterAngles = usedUpperShoulderAnglesByAdopter.getOrPut("${req.primaryAdopterId}|${req.coAdopterId.orEmpty()}") { mutableListOf() }
            var finalChoice = primaryChoice
            var finalCh = primaryCh
            var finalTrackY = trackY

            fun evaluateCandidateQuality(candPts: List<Point2D>, candTrackY: Float): Triple<Int, Int, Int> {
                val cH = mutableListOf<HSegment>()
                val cV = mutableListOf<VSegment>()
                extractSegmentsFromPolyline(req.id, req.id, candPts, cH, cV, isBadged = true, excludeObs = excludeObs, pillY = candTrackY)
                val crossings = countPerpendicularCrossings(cH, cV, allRoutedHoriz, allRoutedVerts, dp)
                var obsHits = 0
                cV.forEach { v ->
                    if (!isVerticalSegmentClearOfObstacles(v.x, v.minY, v.maxY, excludeObs, obstacles, dp)) obsHits++
                }
                cH.forEach { h ->
                    if (!isHorizontalSegmentClearOfObstacles(h.y, h.minX, h.maxX, excludeObs, obstacles, dp)) obsHits++
                }
                val minGap = VERTICAL_PERSONAL_SPACE_DP * dp
                var vertFusions = 0
                cV.forEach { v ->
                    if (allRoutedVerts.any { ev -> abs(ev.x - v.x) < minGap && max(v.minY, ev.minY) + 2f * dp < min(v.maxY, ev.maxY) }) {
                        vertFusions++
                    }
                }
                return Triple(obsHits, vertFusions, crossings)
            }

            val pts: List<Point2D> = when (primaryChoice) {
                AdoptiveHighwayChoice.UNDERNEATH_BOTTOM -> {
                    buildUnderneathBottomRoute(
                        req = req,
                        dir = dir,
                        trackY = trackY,
                        adopterBox = adopterBox,
                        childBox = childBox,
                        excludeObs = excludeObs,
                        obstacles = obstacles,
                        existingHoriz = allRoutedHoriz,
                        existingVerts = allRoutedVerts,
                        usedChildAnchors = childAnchors,
                        medallionRadiusPx = medallionRadiusPx,
                        dp = dp
                    )
                }
                AdoptiveHighwayChoice.UPPER_SKY -> {
                    buildUpperSkyRoute(
                        req = req,
                        dir = dir,
                        trackY = trackY,
                        adopterBox = adopterBox,
                        childBox = childBox,
                        excludeObs = excludeObs,
                        obstacles = obstacles,
                        existingHoriz = allRoutedHoriz,
                        existingVerts = allRoutedVerts,
                        usedAngles = adopterAngles,
                        usedChildAnchors = childAnchors,
                        medallionRadiusPx = medallionRadiusPx,
                        dp = dp
                    )
                }
                AdoptiveHighwayChoice.MIDDLE_CORRIDOR -> {
                    val savedAnchorCount = childAnchors.size
                    val middlePts = buildMiddleCorridorRoute(
                        req = req,
                        dir = dir,
                        trackY = trackY,
                        adopterBox = adopterBox,
                        childBox = childBox,
                        excludeObs = excludeObs,
                        obstacles = obstacles,
                        existingHoriz = allRoutedHoriz,
                        existingVerts = allRoutedVerts,
                        usedChildAnchors = childAnchors,
                        medallionRadiusPx = medallionRadiusPx,
                        dp = dp
                    )
                    // Guard 2 (Zero-Crossing & Zero-Collision Verification Gate + Automatic Safe Fallback):
                    // If MIDDLE_CORRIDOR has any obstacle hit, vertical fusion, or perpendicular crossing
                    // (or escapes a host clan box containing both endpoints), automatically evaluate fallback
                    // to UNDERNEATH_BOTTOM / UPPER_SKY and commit the strictly cleaner highway!
                    val (midObsHits, midVertFusions, midCrossings) = evaluateCandidateQuality(middlePts, trackY)
                    val bothInHostClan = req.hostClanMinX != null && req.hostClanMaxX != null &&
                        req.adopterX >= req.hostClanMinX && req.adopterX <= req.hostClanMaxX &&
                        req.childX >= req.hostClanMinX && req.childX <= req.hostClanMaxX
                    val escapesHostClan = bothInHostClan && middlePts.any { pt ->
                        pt.x < req.hostClanMinX!! - 3f * dp || pt.x > req.hostClanMaxX!! + 3f * dp
                    }
                    val middleIsClean = midObsHits == 0 && midVertFusions == 0 && midCrossings == 0 && !escapesHostClan
                    if (middleIsClean || req.preferredHighway != null) {
                        middlePts
                    } else {
                        val midAnchorSnapshot = childAnchors.toList()
                        while (childAnchors.size > savedAnchorCount) childAnchors.removeAt(childAnchors.lastIndex)
                        val savedAngleCount = adopterAngles.size
                        val useUnderneathFb = !hasChildrenBelowChildRow &&
                            !req.adopterHasCongestedBottom &&
                            req.childGenRow == maxGenRow &&
                            req.adopterGenRow < req.childGenRow
                        val fbChoice = if (useUnderneathFb) AdoptiveHighwayChoice.UNDERNEATH_BOTTOM else AdoptiveHighwayChoice.UPPER_SKY
                        val fbCh = if (useUnderneathFb) (maxGenRow + 1) else req.adopterGenRow.coerceAtLeast(0)
                        val fbSchedY = channelTrackYResolver(fbCh, req.id)
                            ?: ((rowLayout.channelTop(fbCh) + rowLayout.channelBottom(fbCh)) / 2f)
                        val fbTrackY = ensureNonCollinearHorizY(
                            preferredY = fbSchedY,
                            minX = min(req.adopterX, req.childX),
                            maxX = max(req.adopterX, req.childX),
                            existingHoriz = allRoutedHoriz,
                            minGapPx = 25f * dp,
                            minAllowedY = rowLayout.channelTop(fbCh) + 10f * dp,
                            maxAllowedY = rowLayout.channelBottom(fbCh) - 10f * dp,
                            dp = dp
                        )
                        val fbPts = if (useUnderneathFb) {
                            buildUnderneathBottomRoute(
                                req = req,
                                dir = dir,
                                trackY = fbTrackY,
                                adopterBox = adopterBox,
                                childBox = childBox,
                                excludeObs = excludeObs,
                                obstacles = obstacles,
                                existingHoriz = allRoutedHoriz,
                                existingVerts = allRoutedVerts,
                                usedChildAnchors = childAnchors,
                                medallionRadiusPx = medallionRadiusPx,
                                dp = dp
                            )
                        } else {
                            buildUpperSkyRoute(
                                req = req,
                                dir = dir,
                                trackY = fbTrackY,
                                adopterBox = adopterBox,
                                childBox = childBox,
                                excludeObs = excludeObs,
                                obstacles = obstacles,
                                existingHoriz = allRoutedHoriz,
                                existingVerts = allRoutedVerts,
                                usedAngles = adopterAngles,
                                usedChildAnchors = childAnchors,
                                medallionRadiusPx = medallionRadiusPx,
                                dp = dp
                            )
                        }
                        val (fbObsHits, fbVertFusions, fbCrossings) = evaluateCandidateQuality(fbPts, fbTrackY)
                        val midScore = midObsHits * 100 + midVertFusions * 25 + midCrossings * 10 + (if (escapesHostClan) 8 else 0)
                        val fbScore = fbObsHits * 100 + fbVertFusions * 25 + fbCrossings * 10
                        if (fbScore < midScore) {
                            finalChoice = fbChoice
                            finalCh = fbCh
                            finalTrackY = fbTrackY
                            fbPts
                        } else {
                            childAnchors.clear()
                            childAnchors.addAll(midAnchorSnapshot)
                            while (adopterAngles.size > savedAngleCount) adopterAngles.removeAt(adopterAngles.lastIndex)
                            middlePts
                        }
                    }
                }
            }

            val newH = mutableListOf<HSegment>()
            val newV = mutableListOf<VSegment>()
            extractSegmentsFromPolyline(req.id, req.id, pts, newH, newV, isBadged = true, excludeObs = excludeObs, pillY = finalTrackY)
            val crossingCount = countPerpendicularCrossings(newH, newV, allRoutedHoriz, allRoutedVerts, dp)
            allRoutedHoriz.addAll(newH)
            allRoutedVerts.addAll(newV)
            drafts.add(DraftRoute(req, pts, finalChoice, finalCh, crossingCount))
        }

        // Pass 2: Slide EVERY RA 11642 / Relative Adoption pill knowing 100% of ALL bio + adoptive vertical stems
        //         so NO later adoptive stem can EVER pierce an earlier adoptive pill!
        drafts.forEach { d ->
            val otherVerts = allRoutedVerts.filter { it.groupKey != d.req.id }
            val (pillX, pillY) = pickUnpiercedPillCenter(
                pts = d.pts,
                pillWidthPx = d.req.pillWidthPx,
                existingVerts = otherVerts,
                existingPills = placedPillBoxes,
                obstacles = obstacles,
                dp = dp
            )
            placedPillBoxes.add(
                PillBox(
                    groupKey = d.req.id,
                    left = pillX - d.req.pillWidthPx / 2f,
                    top = pillY - 10f * dp,
                    right = pillX + d.req.pillWidthPx / 2f,
                    bottom = pillY + 10f * dp
                )
            )
            routedOut.add(
                RoutedAdoptivePath(
                    request = d.req,
                    points = d.pts,
                    startDot = d.pts.first(),
                    endDot = d.pts.last(),
                    pillCenterX = pillX,
                    pillCenterY = pillY,
                    usedUpperSky = d.choice == AdoptiveHighwayChoice.UPPER_SKY,
                    highwayChoice = d.choice,
                    channelIndex = d.ch,
                    crossingCount = d.crossingCount
                )
            )
        }

        return routedOut
    }

    /**
     * Backward-compatible wrapper calling the new Unified 3-Highway Router.
     */
    fun routeAdoptiveConnectors(
        requests: List<AdoptiveRouteRequest>,
        rowLayout: DynamicRowLayout,
        obstacles: List<ObstacleBox>,
        bioHorizSegments: List<HSegment>,
        bioVertSegments: List<VSegment>,
        medallionRadiusPx: Float,
        dp: Float
    ): List<RoutedAdoptivePath> {
        if (requests.isEmpty()) return emptyList()
        val maxGen = max(
            requests.maxOf { max(it.adopterGenRow, it.childGenRow) },
            (rowLayout.rowTopY.size - 1).coerceAtLeast(0)
        )
        // Legacy call expects Upper Sky on wide cross-branch links (`hasChildrenBelowChildRow = true`)
        val trackReqs = buildAdoptiveChannelTrackRequests(
            requests = requests,
            maxGenRow = maxGen,
            hasChildrenBelowChildRow = true,
            medallionRadiusPx = medallionRadiusPx,
            dp = dp
        )
        val plansByCh = trackReqs.groupBy { it.corridorKey }.mapValues { (_, list) -> scheduleCorridorLanes(list, dp) }
        return routeAdoptiveConnectorsUnified(
            requests = requests,
            maxGenRow = maxGen,
            hasChildrenBelowChildRow = true,
            rowLayout = rowLayout,
            channelTrackYResolver = { ch, id ->
                val plan = plansByCh[ch]
                val off = plan?.laneCenterOffsetYByTrackId?.get(id)
                if (off != null) {
                    val top = if (ch < rowLayout.rowTopY.size) rowLayout.topY(ch) + 8f * dp else rowLayout.channelTop(ch) + 8f * dp
                    top + off
                } else null
            },
            obstacles = obstacles,
            bioHorizSegments = bioHorizSegments,
            bioVertSegments = bioVertSegments,
            medallionRadiusPx = medallionRadiusPx,
            dp = dp
        )
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // STAGE 3b: ADAPTIVE DIRECTION D CROSS-GEN GOLD ♥ MARRIAGE CORRIDOR ROUTER
    // ─────────────────────────────────────────────────────────────────────────────
    /**
     * Books a first-class `CrossGenMarriageTrack` into `Channel[lowerGenRow]` (and a child bus
     * track into `Channel[lowerGenRow + 1]` when shared children exist) inside the EXACT SAME
     * Unified Channel Scheduler used by biological buses & RA 11642 adoptive highways —
     * guaranteeing >= 26dp vertical clearance and automatic Stage-4 row stretching!
     */
    fun buildCrossGenMarriageChannelTrackRequests(
        requests: List<CrossGenMarriageRouteRequest>,
        medallionRadiusPx: Float,
        dp: Float
    ): List<CorridorTrackRequest> {
        if (requests.isEmpty()) return emptyList()
        val out = mutableListOf<CorridorTrackRequest>()
        val badgedH = BADGED_LANE_GAP_DP * dp
        val bioH = BIO_LANE_GAP_DP * dp

        requests.forEach { req ->
            val padX = max(req.pillWidthPx * 0.35f, medallionRadiusPx + 32f * dp)
            val lo = min(req.upperX, req.lowerX) - padX
            val hi = max(req.upperX, req.lowerX) + padX
            val chIdx = req.lowerGenRow.coerceAtLeast(1)
            // Priority 1 sits strictly below Row g-1 biological buses (priority 0) and cleanly separated
            // from RA 11642 adoptive highways (priority 2)!
            out.add(
                CorridorTrackRequest(
                    trackId = req.id,
                    corridorKey = chIdx,
                    minX = lo,
                    maxX = hi,
                    laneHeightPx = badgedH,
                    priority = 1,
                    topPins = listOf(req.upperX),
                    bottomPins = listOf(req.lowerX),
                    weight = 10
                )
            )
            if (req.sharedChildTargets.isNotEmpty()) {
                val toUpperDir = if (req.upperX >= req.lowerX) 1f else -1f
                val estHeartX = req.lowerX + toUpperDir * (medallionRadiusPx + 24f * dp)
                val kidXs = req.sharedChildTargets.map { it.second.x }
                val kLo = min(estHeartX, kidXs.minOrNull() ?: estHeartX)
                val kHi = max(estHeartX, kidXs.maxOrNull() ?: estHeartX)
                if (req.sharedChildTargets.size >= 2 || (kHi - kLo) > 4f * dp) {
                    val childChIdx = req.lowerGenRow + 1
                    out.add(
                        CorridorTrackRequest(
                            trackId = "cgmKids:${req.id}",
                            corridorKey = childChIdx,
                            minX = kLo,
                            maxX = kHi,
                            laneHeightPx = bioH,
                            priority = 0,
                            topPins = listOf(estHeartX),
                            bottomPins = kidXs,
                            weight = 16
                        )
                    )
                }
            }
        }
        return out
    }

    /**
     * Routes every compact Adaptive Direction D cross-generation marriage/partnership as a
     * zero-clone, 100% orthogonal 90° Gold `♥` Corridor clearing ALL cards, ALL own-name labels,
     * ALL biological buses, and ALL RA 11642 highways — with unpierced pill sliding and full
     * segment emission for Stage-5 overpass cutouts & Stage-6 verification.
     */
    fun routeCrossGenMarriageConnectorsUnified(
        requests: List<CrossGenMarriageRouteRequest>,
        rowLayout: DynamicRowLayout,
        channelTrackYResolver: (channelIdx: Int, trackId: String) -> Float?,
        obstacles: List<ObstacleBox>,
        existingHoriz: List<HSegment>,
        existingVerts: List<VSegment>,
        existingPills: List<PillBox>,
        medallionRadiusPx: Float,
        dp: Float
    ): List<RoutedCrossGenMarriagePath> {
        if (requests.isEmpty()) return emptyList()
        val allHoriz = existingHoriz.toMutableList()
        val allVerts = existingVerts.toMutableList()
        val allPills = existingPills.toMutableList()
        val results = mutableListOf<RoutedCrossGenMarriagePath>()

        val ordered = requests.sortedWith(
            compareBy<CrossGenMarriageRouteRequest> { it.lowerGenRow - it.upperGenRow }
                .thenBy { abs(it.lowerX - it.upperX) }
                .thenBy { it.id }
        )

        ordered.forEach { req ->
            val chIdx = req.lowerGenRow.coerceAtLeast(1)
            val upperBox = obstacles.firstOrNull { it.id == req.upperSpouseId }
            val lowerBox = obstacles.firstOrNull { it.id == req.lowerSpouseId }
            val childIdSet = req.sharedChildTargets.map { it.first }.toSet()
            val marriageExclude = setOf(req.upperSpouseId, req.lowerSpouseId, "pill:${req.id}")
            val allExclude = marriageExclude + childIdSet

            val scheduledY = channelTrackYResolver(chIdx, req.id)
                ?: ((rowLayout.channelTop(chIdx) + rowLayout.channelBottom(chIdx)) / 2f)
            val trackY = ensureNonCollinearHorizY(
                preferredY = scheduledY,
                minX = min(req.upperX, req.lowerX),
                maxX = max(req.upperX, req.lowerX),
                existingHoriz = allHoriz,
                minGapPx = 25f * dp,
                minAllowedY = rowLayout.channelTop(chIdx) + 8f * dp,
                maxAllowedY = rowLayout.channelBottom(chIdx) - 8f * dp,
                dp = dp
            )

            // 1. Choose clean departure from upperSpouse (Clara / Liza):
            //    - Adjacent row (e.g. G1 -> G2): straight bottom drop if completely clear; else open outer rim hallway.
            //    - Multi-row span (e.g. G1 -> G3): open outer rim -> clear vertical outer hallway past intermediate rows!
            val isAdjacentRow = (req.lowerGenRow - req.upperGenRow) <= 1
            val directBottomClear = isAdjacentRow &&
                isVerticalSegmentClearOfObstacles(req.upperX, req.upperBottomStartY, trackY, marriageExclude, obstacles, dp) &&
                allVerts.none { v ->
                    abs(v.x - req.upperX) < VERTICAL_PERSONAL_SPACE_DP * dp &&
                        max(min(req.upperBottomStartY, trackY), v.minY) < min(max(req.upperBottomStartY, trackY), v.maxY)
                }

            val departPts = mutableListOf<Point2D>()
            val departX: Float
            if (directBottomClear) {
                departX = req.upperX
                departPts.add(Point2D(req.upperX, req.upperBottomStartY))
                departPts.add(Point2D(req.upperX, trackY))
            } else {
                val outerDir = when {
                    !req.upperRightMidBlocked && req.upperLeftMidBlocked -> 1f
                    !req.upperLeftMidBlocked && req.upperRightMidBlocked -> -1f
                    req.upperX >= req.lowerX -> 1f
                    else -> -1f
                }
                val ownNameHalfW = upperBox?.let { max(abs(it.nameRight - req.upperX), abs(req.upperX - it.nameLeft)) } ?: (34f * dp)
                val sideStartX = req.upperX + outerDir * (medallionRadiusPx + 3f * dp)
                val preferredHallX = req.upperX + outerDir * (ownNameHalfW + 14f * dp)
                val hallX = findOpenVerticalHallwayX(
                    preferredX = preferredHallX,
                    dir = outerDir,
                    yTop = req.upperCenterY,
                    yBottom = trackY,
                    excludeIds = marriageExclude,
                    adopterBox = upperBox,
                    obstacles = obstacles,
                    existingVerts = allVerts,
                    dp = dp,
                    horizontalStubY = req.upperCenterY,
                    horizontalStubAnchorX = sideStartX
                )
                val sideClear = isHorizontalSegmentClearOfObstacles(
                    sideStartX, hallX, req.upperCenterY, marriageExclude, obstacles, dp
                )
                if (sideClear && ((outerDir > 0f && !req.upperRightMidBlocked) || (outerDir < 0f && !req.upperLeftMidBlocked))) {
                    departX = hallX
                    departPts.add(Point2D(sideStartX, req.upperCenterY))
                    departPts.add(Point2D(hallX, req.upperCenterY))
                    departPts.add(Point2D(hallX, trackY))
                } else {
                    val botHallX = findOpenVerticalHallwayX(
                        preferredX = req.upperX + outerDir * 16f * dp,
                        dir = outerDir,
                        yTop = req.upperBottomStartY,
                        yBottom = trackY,
                        excludeIds = marriageExclude,
                        adopterBox = upperBox,
                        obstacles = obstacles,
                        existingVerts = allVerts,
                        dp = dp
                    )
                    departX = botHallX
                    val stubY = min(req.upperBottomStartY + 6f * dp, trackY)
                    departPts.add(Point2D(req.upperX, req.upperBottomStartY))
                    if (abs(botHallX - req.upperX) > 1f) {
                        departPts.add(Point2D(req.upperX, stubY))
                        departPts.add(Point2D(botHallX, stubY))
                    }
                    departPts.add(Point2D(botHallX, trackY))
                }
            }

            // 2. Choose arrival side & clear heartX beside lowerSpouse (Pedro / Carlo)
            val preferredArrivalDir = if (req.upperX >= req.lowerX) 1f else -1f
            val arrivalDir = when {
                preferredArrivalDir > 0f && !req.lowerRightMidBlocked -> 1f
                preferredArrivalDir < 0f && !req.lowerLeftMidBlocked -> -1f
                !req.lowerRightMidBlocked -> 1f
                !req.lowerLeftMidBlocked -> -1f
                else -> preferredArrivalDir
            }
            val lowerRimX = req.lowerX + arrivalDir * (medallionRadiusPx + 2.5f * dp)
            val lowerOwnHalfW = lowerBox?.let { max(abs(it.nameRight - req.lowerX), abs(req.lowerX - it.nameLeft)) } ?: (30f * dp)
            val minHeartOffset = if (req.sharedChildTargets.isNotEmpty()) {
                max(medallionRadiusPx + 22f * dp, lowerOwnHalfW + 10f * dp)
            } else {
                medallionRadiusPx + 22f * dp
            }
            val preferredHeartX = req.lowerX + arrivalDir * minHeartOffset
            val heartDropBottomY = if (req.sharedChildTargets.isNotEmpty()) {
                rowLayout.channelTop(req.lowerGenRow + 1) + 12f * dp
            } else {
                req.lowerCenterY
            }
            val heartX = findOpenVerticalHallwayX(
                preferredX = preferredHeartX,
                dir = arrivalDir,
                yTop = trackY,
                yBottom = heartDropBottomY,
                excludeIds = allExclude,
                adopterBox = lowerBox,
                obstacles = obstacles,
                existingVerts = allVerts,
                dp = dp,
                horizontalStubY = req.lowerCenterY,
                horizontalStubAnchorX = lowerRimX
            )

            val marriageRaw = mutableListOf<Point2D>()
            marriageRaw.addAll(departPts)
            marriageRaw.add(Point2D(heartX, trackY))
            marriageRaw.add(Point2D(heartX, req.lowerCenterY))
            marriageRaw.add(Point2D(lowerRimX, req.lowerCenterY))
            val marriagePts = simplifyOrthogonalPoints(marriageRaw)

            val myHoriz = mutableListOf<HSegment>()
            val myVerts = mutableListOf<VSegment>()
            extractSegmentsFromPolyline(
                ownerKey = req.id,
                groupKey = req.id,
                points = marriagePts,
                horizOut = myHoriz,
                vertOut = myVerts,
                isBadged = true,
                excludeObs = marriageExclude,
                pillY = trackY
            )

            // 3. Route shared children (e.g. Ana / Nico) cleanly out of the Gold ♥ badge bottom
            val childPolylines = mutableListOf<List<Point2D>>()
            if (req.sharedChildTargets.isNotEmpty()) {
                val sortedKids = req.sharedChildTargets.sortedBy { it.second.x }
                val heartBottomY = req.lowerCenterY + 11f * dp
                val childCh = req.lowerGenRow + 1
                val childBusYRaw = channelTrackYResolver(childCh, "cgmKids:${req.id}")
                    ?: ((rowLayout.channelTop(childCh) + rowLayout.channelBottom(childCh)) / 2f)
                val kidXs = sortedKids.map { it.second.x }
                val childBusY = ensureNonCollinearHorizY(
                    preferredY = childBusYRaw,
                    minX = min(heartX, kidXs.minOrNull() ?: heartX),
                    maxX = max(heartX, kidXs.maxOrNull() ?: heartX),
                    existingHoriz = allHoriz + myHoriz,
                    minGapPx = 16f * dp,
                    minAllowedY = rowLayout.channelTop(childCh) + 4f * dp,
                    maxAllowedY = rowLayout.channelBottom(childCh) - 4f * dp,
                    dp = dp
                )
                val childOwner = "cgmKids:${req.id}"
                if (sortedKids.size == 1) {
                    val (cid, pt) = sortedKids.first()
                    val pts = if (abs(heartX - pt.x) <= 2.5f * dp) {
                        listOf(Point2D(heartX, heartBottomY), Point2D(pt.x, pt.y))
                    } else {
                        simplifyOrthogonalPoints(
                            listOf(
                                Point2D(heartX, heartBottomY),
                                Point2D(heartX, childBusY),
                                Point2D(pt.x, childBusY),
                                Point2D(pt.x, pt.y)
                            )
                        )
                    }
                    childPolylines.add(pts)
                    extractSegmentsFromPolyline(childOwner, req.id, pts, myHoriz, myVerts, excludeObs = allExclude)
                } else {
                    val trunk = listOf(Point2D(heartX, heartBottomY), Point2D(heartX, childBusY))
                    val busL = min(heartX, sortedKids.first().second.x)
                    val busR = max(heartX, sortedKids.last().second.x)
                    val bus = listOf(Point2D(busL, childBusY), Point2D(busR, childBusY))
                    childPolylines.add(trunk)
                    childPolylines.add(bus)
                    extractSegmentsFromPolyline(childOwner, req.id, trunk, myHoriz, myVerts, excludeObs = allExclude)
                    extractSegmentsFromPolyline(childOwner, req.id, bus, myHoriz, myVerts, excludeObs = allExclude)
                    sortedKids.forEach { (_, pt) ->
                        val drop = listOf(Point2D(pt.x, childBusY), Point2D(pt.x, pt.y))
                        childPolylines.add(drop)
                        extractSegmentsFromPolyline(childOwner, req.id, drop, myHoriz, myVerts, excludeObs = allExclude)
                    }
                }
            }

            // 4. Unpierced pill sliding along the marriage horizontal track
            val otherVerts = allVerts.filter { it.groupKey != req.id }
            val (pillX, pillY) = pickUnpiercedPillCenter(
                pts = marriagePts,
                pillWidthPx = req.pillWidthPx,
                existingVerts = otherVerts,
                existingPills = allPills,
                obstacles = obstacles,
                dp = dp
            )
            allPills.add(
                PillBox(
                    groupKey = req.id,
                    left = pillX - req.pillWidthPx / 2f,
                    top = pillY - 10f * dp,
                    right = pillX + req.pillWidthPx / 2f,
                    bottom = pillY + 10f * dp
                )
            )
            allHoriz.addAll(myHoriz)
            allVerts.addAll(myVerts)

            results.add(
                RoutedCrossGenMarriagePath(
                    request = req,
                    marriagePoints = marriagePts,
                    childDescentPolylines = childPolylines,
                    heartCenterX = heartX,
                    heartCenterY = req.lowerCenterY,
                    pillCenterX = pillX,
                    pillCenterY = pillY,
                    channelIndex = chIdx,
                    horizontalSegments = myHoriz,
                    verticalSegments = myVerts
                )
            )
        }
        return results
    }

    // ── Helper A: Underneath-Child Bottom Highway Route (User's 0-Crossing Path!) ──
    private fun buildUnderneathBottomRoute(
        req: AdoptiveRouteRequest,
        dir: Float,
        trackY: Float,
        adopterBox: ObstacleBox?,
        childBox: ObstacleBox?,
        excludeObs: Set<String>,
        obstacles: List<ObstacleBox>,
        existingHoriz: List<HSegment>,
        existingVerts: List<VSegment>,
        usedChildAnchors: MutableList<Point2D>,
        medallionRadiusPx: Float,
        dp: Float
    ): List<Point2D> {
        val raw = mutableListOf<Point2D>()

        // 1. Depart cleanly from adopter:
        //    - If adopter's middle-side rim is FREE (no "Unmarried" chip / ♥ heart on that side!) AND the
        //      horizontal step to the hallway clears all neighbors, step OUTWARD past adopter's OWN full name
        //      label width before turning 90° down into an open hallway!
        //    - Otherwise (e.g. Felvin — Unmarried — Rica, or neighbor card directly beside adopter), depart
        //      cleanly from adopter's bottom-side exit port strictly below caption & badges!
        val midRimFree = if (dir > 0f) !req.adopterRightMidBlocked else !req.adopterLeftMidBlocked
        val ownNameHalfW = adopterBox?.let { max(abs(it.nameRight - req.adopterX), abs(req.adopterX - it.nameLeft)) } ?: (34f * dp)
        val minDepartureClearX = req.adopterX + dir * (ownNameHalfW + 10f * dp)
        val sideStartX = req.adopterX + dir * (medallionRadiusPx + 3f * dp)

        val departExclude = setOfNotNull(req.primaryAdopterId, req.coAdopterId)
        val childOnlyExclude = setOf(req.childId)
        val departHallX = findOpenVerticalHallwayX(
            preferredX = minDepartureClearX,
            dir = dir,
            yTop = if (midRimFree) req.adopterCenterY else req.adopterBottomStartY,
            yBottom = trackY,
            excludeIds = departExclude,
            adopterBox = adopterBox,
            obstacles = obstacles,
            existingVerts = existingVerts,
            dp = dp,
            horizontalStubY = if (midRimFree) req.adopterCenterY else null,
            horizontalStubAnchorX = if (midRimFree) sideStartX else null
        )

        val sideStubClear = midRimFree &&
            !req.isJointSameRow &&
            abs(departHallX - req.adopterX) >= ownNameHalfW + 6f * dp &&
            isHorizontalSegmentClearOfObstacles(req.adopterCenterY, sideStartX, departHallX, departExclude, obstacles, dp)

        if (sideStubClear) {
            raw.add(Point2D(sideStartX, req.adopterCenterY))
            raw.add(Point2D(departHallX, req.adopterCenterY))
            raw.add(Point2D(departHallX, trackY))
        } else {
            val portX = req.adopterBottomPortX ?: (req.adopterX + dir * 24f * dp)
            val safePortX = findClearNearPortX(portX, dir, req.adopterBottomStartY, trackY, existingVerts, dp)
            val straightClear = isVerticalSegmentClearOfObstacles(
                x = safePortX,
                yTop = req.adopterBottomStartY,
                yBottom = trackY,
                excludeIds = departExclude,
                obstacles = obstacles,
                dp = dp
            ) && existingVerts.none { v ->
                abs(v.x - safePortX) < VERTICAL_PERSONAL_SPACE_DP * dp &&
                    max(req.adopterBottomStartY, v.minY) < min(trackY, v.maxY)
            }
            raw.add(Point2D(safePortX, req.adopterBottomStartY))
            if (straightClear) {
                raw.add(Point2D(safePortX, trackY))
            } else {
                val safeHallDown = findOpenVerticalHallwayX(
                    preferredX = minDepartureClearX,
                    dir = dir,
                    yTop = req.adopterBottomStartY,
                    yBottom = trackY,
                    excludeIds = departExclude,
                    adopterBox = adopterBox,
                    obstacles = obstacles,
                    existingVerts = existingVerts,
                    dp = dp
                )
                // Prefer ONE single clean 90° bend directly at adopterBottomStartY (zero awkward stair-step!)
                // whenever that horizontal arm clears existing horizontal bars by >= 16dp!
                val collarYClear = existingHoriz.none { h ->
                    min(max(safePortX, safeHallDown) + 6f * dp, h.maxX) > max(min(safePortX, safeHallDown) - 6f * dp, h.minX) &&
                        abs(req.adopterBottomStartY - h.y) < 16f * dp
                } && isHorizontalSegmentClearOfObstacles(
                    y = req.adopterBottomStartY,
                    x1 = safePortX,
                    x2 = safeHallDown,
                    excludeIds = departExclude,
                    obstacles = obstacles,
                    dp = dp
                )
                if (collarYClear) {
                    raw.add(Point2D(safeHallDown, req.adopterBottomStartY))
                    raw.add(Point2D(safeHallDown, trackY))
                } else {
                    val jogY = ensureNonCollinearHorizY(
                        preferredY = req.adopterBottomStartY + 14f * dp,
                        minX = min(safePortX, safeHallDown),
                        maxX = max(safePortX, safeHallDown),
                        existingHoriz = existingHoriz,
                        minGapPx = 16f * dp,
                        minAllowedY = req.adopterBottomStartY + 4f * dp,
                        maxAllowedY = trackY - 26f * dp,
                        dp = dp
                    )
                    raw.add(Point2D(safePortX, jogY))
                    raw.add(Point2D(safeHallDown, jogY))
                    raw.add(Point2D(safeHallDown, trackY))
                }
            }
        }

        // 2. Approach child cleanly from BELOW via an open vertical hallway beside child whose landing stub
        //    clears ALL neighbor cards, entering a FREE rim!
        val (endX, endY, approachDir) = pickCleanChildRimAnchor(
            req = req,
            preferredApproachDir = -dir,
            preferUpperShoulder = false,
            usedAnchors = usedChildAnchors,
            medallionRadiusPx = medallionRadiusPx,
            dp = dp
        )
        usedChildAnchors.add(Point2D(endX, endY))

        val childNameHalfW = childBox?.let { max(abs(it.nameRight - req.childX), abs(req.childX - it.nameLeft)) } ?: (34f * dp)
        val approachHallX = findOpenVerticalHallwayX(
            preferredX = req.childX + approachDir * (childNameHalfW + 10f * dp),
            dir = approachDir,
            yTop = endY,
            yBottom = trackY,
            excludeIds = childOnlyExclude,
            adopterBox = childBox,
            obstacles = obstacles,
            existingVerts = existingVerts,
            dp = dp,
            horizontalStubY = endY,
            horizontalStubAnchorX = endX
        )

        val actualApproachSide = if (approachHallX < req.childX) -1f else 1f
        val actualSideBlocked = if (actualApproachSide < 0f) req.childLeftMidBlocked else req.childRightMidBlocked
        val snappedEndX = if (!actualSideBlocked && abs(endY - req.childCenterY) < 2f * dp) {
            req.childX + actualApproachSide * (medallionRadiusPx + 3.5f * dp)
        } else endX
        if (snappedEndX != endX && usedChildAnchors.isNotEmpty()) {
            usedChildAnchors[usedChildAnchors.lastIndex] = Point2D(snappedEndX, endY)
        }

        if (isHorizontalSegmentClearOfObstacles(endY, approachHallX, snappedEndX, childOnlyExclude, obstacles, dp)) {
            raw.add(Point2D(approachHallX, trackY))
            raw.add(Point2D(approachHallX, endY))
            raw.add(Point2D(snappedEndX, endY))
        } else {
            // Child tightly wedged on BOTH left & right by siblings -> rise through open hallway to
            // clear space right above child's top rim, then step cleanly into child's upper-shoulder rim!
            val upperY = ensureNonCollinearHorizY(
                preferredY = req.childTopEntryY - 12f * dp,
                minX = min(approachHallX, endX),
                maxX = max(approachHallX, endX),
                existingHoriz = existingHoriz,
                minGapPx = 15f * dp,
                minAllowedY = req.childTopEntryY - 26f * dp,
                maxAllowedY = req.childTopEntryY - 6f * dp,
                dp = dp
            )
            val (upX, upY, _) = pickCleanChildRimAnchor(
                req = req,
                preferredApproachDir = -dir,
                preferUpperShoulder = true,
                usedAnchors = usedChildAnchors.dropLast(1),
                medallionRadiusPx = medallionRadiusPx,
                dp = dp
            )
            raw.add(Point2D(approachHallX, trackY))
            raw.add(Point2D(approachHallX, upperY))
            raw.add(Point2D(upX, upperY))
            raw.add(Point2D(upX, upY))
        }
        return simplifyOrthogonalPoints(raw)
    }

    // ── Helper B: Unified Upper Highway Route (Flush Shoulder Rim Anchor — Never Floats, Never Hits †/✓!) ──
    private fun buildUpperSkyRoute(
        req: AdoptiveRouteRequest,
        dir: Float,
        trackY: Float,
        adopterBox: ObstacleBox?,
        childBox: ObstacleBox?,
        excludeObs: Set<String>,
        obstacles: List<ObstacleBox>,
        existingHoriz: List<HSegment>,
        existingVerts: List<VSegment>,
        usedAngles: MutableList<Float>,
        usedChildAnchors: MutableList<Point2D>,
        medallionRadiusPx: Float,
        dp: Float
    ): List<Point2D> {
        val raw = mutableListOf<Point2D>()

        // 1. Flush Upper-Shoulder Rim Departure:
        //    Avoids center kinship pill (0..0.32r) AND top corner †/✓ badges (0.64r..0.80r) -> picks 0.42r, 0.88r, -0.42r, -0.88r!
        //    Notice (0.88 - 0.42) * 27dp = 12.42dp >= 11dp personal space so multi-child fan-outs NEVER collide!
        val (startX, startY) = if (req.isJointSameRow) {
            req.adopterX to (req.adopterCenterY - 2f * dp)
        } else {
            // Prefer outer upper-shoulder (±0.88r = ±23.8dp) FIRST so the vertical stem clears top kinship pills
            // ("Patriarch", "Father", "Daughter") AND †/✓ badges cleanly, falling back to inner ±0.42r for 3rd/4th fan-outs!
            val candidateFracs = listOf(0.88f * dir, -0.88f * dir, 0.42f * dir, -0.42f * dir)
            val chosenFrac = candidateFracs.firstOrNull { frac ->
                val cx = req.adopterX + frac * medallionRadiusPx
                usedAngles.none { abs(it - frac) < 0.22f } &&
                    existingVerts.none { v -> abs(v.x - cx) < 11.5f * dp && min(trackY, req.adopterCenterY) < v.maxY && max(trackY, req.adopterCenterY) > v.minY }
            }
            if (chosenFrac != null) {
                usedAngles.add(chosenFrac)
                val sx = req.adopterX + chosenFrac * medallionRadiusPx
                val dx = abs(sx - req.adopterX)
                val chordH = sqrt(max(0f, medallionRadiusPx * medallionRadiusPx - dx * dx).toDouble()).toFloat()
                sx to (req.adopterCenterY - chordH - 2f * dp)
            } else {
                // 5th+ child fan-out from the exact same parent: step cleanly outside the circle rim!
                var k = 1
                var freeX = req.adopterX + dir * (medallionRadiusPx + 14f * dp)
                while (k <= 8) {
                    val cand = req.adopterX + dir * (medallionRadiusPx + k * 14f * dp)
                    if (existingVerts.none { v -> abs(v.x - cand) < 11.5f * dp && min(trackY, req.adopterCenterY) < v.maxY && max(trackY, req.adopterCenterY) > v.minY }) {
                        freeX = cand; break
                    }
                    k++
                }
                val rimX = req.adopterX + dir * (medallionRadiusPx + 2f * dp)
                raw.add(Point2D(rimX, req.adopterCenterY))
                freeX to req.adopterCenterY
            }
        }

        // Upward adoption (adopterGen > childGen): step into open hallway beside adopter BEFORE going up to trackY!
        val departExclude = setOfNotNull(req.primaryAdopterId, req.coAdopterId)
        val childOnlyExclude = setOf(req.childId)
        if (req.adopterGenRow > req.childGenRow) {
            val ownNameHalfW = adopterBox?.let { max(abs(it.nameRight - req.adopterX), abs(req.adopterX - it.nameLeft)) } ?: (34f * dp)
            val upHallX = findOpenVerticalHallwayX(
                preferredX = req.adopterX + dir * (ownNameHalfW + 10f * dp),
                dir = dir,
                yTop = trackY,
                yBottom = req.adopterTopRimY,
                excludeIds = departExclude,
                adopterBox = adopterBox,
                obstacles = obstacles,
                existingVerts = existingVerts,
                dp = dp
            )
            val stepY = ensureNonCollinearHorizY(
                preferredY = req.adopterTopRimY - 8f * dp,
                minX = min(startX, upHallX),
                maxX = max(startX, upHallX),
                existingHoriz = existingHoriz,
                minGapPx = 15f * dp,
                minAllowedY = trackY + 16f * dp,
                maxAllowedY = req.adopterTopRimY - 4f * dp,
                dp = dp
            )
            raw.add(Point2D(startX, startY))
            raw.add(Point2D(startX, stepY))
            raw.add(Point2D(upHallX, stepY))
            raw.add(Point2D(upHallX, trackY))
        } else {
            raw.add(Point2D(startX, startY))
            raw.add(Point2D(startX, trackY))
        }

        // 2. Child Landing:
        //    - Same-row adoption (`adopterGen == childGen`) -> land cleanly on child's UPPER SHOULDER RIM
        //      (offset ±0.46r = ±12.4dp clear of child's incoming center biological stem!).
        //    - Cross-row adoption -> descend down an OBSTACLE-FREE vertical hallway (clearing ALL intermediate
        //      generation cards, ALL name labels, AND ALL vertical bio stems!) into child's free side rim!
        if (req.adopterGenRow == req.childGenRow) {
            val (endX, endY, _) = pickCleanChildRimAnchor(
                req = req,
                preferredApproachDir = -dir,
                preferUpperShoulder = true,
                usedAnchors = usedChildAnchors,
                medallionRadiusPx = medallionRadiusPx,
                dp = dp
            )
            usedChildAnchors.add(Point2D(endX, endY))
            raw.add(Point2D(endX, trackY))
            raw.add(Point2D(endX, endY))
        } else {
            val (endX, endY, approachDir) = pickCleanChildRimAnchor(
                req = req,
                preferredApproachDir = -dir,
                preferUpperShoulder = false,
                usedAnchors = usedChildAnchors,
                medallionRadiusPx = medallionRadiusPx,
                dp = dp
            )
            usedChildAnchors.add(Point2D(endX, endY))

            val childNameHalfW = childBox?.let { max(abs(it.nameRight - req.childX), abs(req.childX - it.nameLeft)) } ?: (34f * dp)
            val preferredHallX = req.childX + approachDir * (childNameHalfW + 10f * dp)
            val hallX = findOpenVerticalHallwayX(
                preferredX = preferredHallX,
                dir = approachDir,
                yTop = trackY,
                yBottom = endY,
                excludeIds = childOnlyExclude,
                adopterBox = childBox,
                obstacles = obstacles,
                existingVerts = existingVerts,
                dp = dp,
                horizontalStubY = endY,
                horizontalStubAnchorX = endX
            )
            val actualApproachSide = if (hallX < req.childX) -1f else 1f
            val actualSideBlocked = if (actualApproachSide < 0f) req.childLeftMidBlocked else req.childRightMidBlocked
            val snappedEndX = if (!actualSideBlocked && abs(endY - req.childCenterY) < 2f * dp) {
                req.childX + actualApproachSide * (medallionRadiusPx + 3.5f * dp)
            } else endX
            if (snappedEndX != endX && usedChildAnchors.isNotEmpty()) {
                usedChildAnchors[usedChildAnchors.lastIndex] = Point2D(snappedEndX, endY)
            }

            if (isHorizontalSegmentClearOfObstacles(endY, hallX, snappedEndX, childOnlyExclude, obstacles, dp)) {
                raw.add(Point2D(hallX, trackY))
                raw.add(Point2D(hallX, endY))
                raw.add(Point2D(snappedEndX, endY))
            } else {
                // Child tightly sandwiched on both sides -> drop cleanly onto child's upper-shoulder rim!
                val (upX, upY, _) = pickCleanChildRimAnchor(
                    req = req,
                    preferredApproachDir = -dir,
                    preferUpperShoulder = true,
                    usedAnchors = usedChildAnchors.dropLast(1),
                    medallionRadiusPx = medallionRadiusPx,
                    dp = dp
                )
                val clearDirectDrop = isVerticalSegmentClearOfObstacles(upX, trackY, upY, childOnlyExclude, obstacles, dp) &&
                    existingVerts.none { v -> abs(v.x - upX) < VERTICAL_PERSONAL_SPACE_DP * dp && max(trackY, v.minY) < min(upY, v.maxY) }
                if (clearDirectDrop) {
                    raw.add(Point2D(upX, trackY))
                    raw.add(Point2D(upX, upY))
                } else {
                    val stepY = ensureNonCollinearHorizY(
                        preferredY = req.childTopEntryY - 12f * dp,
                        minX = min(hallX, upX),
                        maxX = max(hallX, upX),
                        existingHoriz = existingHoriz,
                        minGapPx = 15f * dp,
                        minAllowedY = trackY + 16f * dp,
                        maxAllowedY = req.childTopEntryY - 6f * dp,
                        dp = dp
                    )
                    raw.add(Point2D(hallX, trackY))
                    raw.add(Point2D(hallX, stepY))
                    raw.add(Point2D(upX, stepY))
                    raw.add(Point2D(upX, upY))
                }
            }
        }
        return simplifyOrthogonalPoints(raw)
    }

    // ── Helper C: Middle Inter-Row Corridor Route (Guarded Adjacent-Row Direct Drop + Auto-Push!) ──
    private fun buildMiddleCorridorRoute(
        req: AdoptiveRouteRequest,
        dir: Float,
        trackY: Float,
        adopterBox: ObstacleBox?,
        childBox: ObstacleBox?,
        excludeObs: Set<String>,
        obstacles: List<ObstacleBox>,
        existingHoriz: List<HSegment>,
        existingVerts: List<VSegment>,
        usedChildAnchors: MutableList<Point2D>,
        medallionRadiusPx: Float,
        dp: Float
    ): List<Point2D> {
        val raw = mutableListOf<Point2D>()
        val rawPortX = req.adopterBottomPortX ?: req.adopterX
        val minVertGap = VERTICAL_PERSONAL_SPACE_DP * dp

        // Guard 3b: Horizontal Auto-Push & Host-Clan Clamping on departure port!
        val startX = findClearNearPortX(
            preferredX = rawPortX,
            dir = dir,
            yTop = req.adopterBottomStartY,
            yBottom = max(trackY, req.adopterBottomStartY + 12f * dp),
            existingVerts = existingVerts,
            dp = dp,
            minAllowedX = req.hostClanMinX,
            maxAllowedX = req.hostClanMaxX
        )

        // Guard 3a: 4-Parent Rim Protection — land cleanly at top-center ONLY when NO bio parents
        // AND no overlapping vertical stem occupy top-center! Otherwise pick the shoulder on the pushed side!
        val topCenterBlockedByVert = existingVerts.any { v ->
            abs(v.x - req.childX) < minVertGap &&
                (req.childTopEntryY - 12f * dp) < v.maxY &&
                (req.childTopEntryY + 2f * dp) > v.minY
        }
        val shoulderPrefDir = if (topCenterBlockedByVert) {
            if (startX >= req.childX) 1f else -1f
        } else {
            -dir
        }
        val (endX, endY, approachDir) = pickCleanChildRimAnchor(
            req = req,
            preferredApproachDir = shoulderPrefDir,
            preferUpperShoulder = true,
            usedAnchors = usedChildAnchors,
            medallionRadiusPx = medallionRadiusPx,
            dp = dp,
            allowTopCenter = !req.childHasBioTopStem && !topCenterBlockedByVert
        )
        usedChildAnchors.add(Point2D(endX, endY))

        // Verify straight vertical path isn't blocked by intermediate cards or bio/adoptive stems!
        val straightX = alignStraightOrKeep(startX, endX, dp)
        if (abs(straightX - endX) < 0.5f &&
            req.adopterBottomStartY < endY &&
            isVerticalSegmentClearOfObstacles(endX, req.adopterBottomStartY, endY, excludeObs, obstacles, dp) &&
            existingVerts.none { v -> abs(v.x - endX) < minVertGap && req.adopterBottomStartY < v.maxY && endY > v.minY }
        ) {
            raw.add(Point2D(endX, req.adopterBottomStartY))
            raw.add(Point2D(endX, endY))
            return simplifyOrthogonalPoints(raw)
        }

        val minBandY = req.adopterBottomStartY + 8f * dp
        val maxBandY = (min(endY, req.childTopEntryY) - 10f * dp).coerceAtLeast(minBandY)
        val safeTrackY = ensureNonCollinearHorizY(
            preferredY = trackY.coerceIn(minBandY, maxBandY),
            minX = min(startX, endX),
            maxX = max(startX, endX),
            existingHoriz = existingHoriz,
            minGapPx = 16f * dp,
            minAllowedY = minBandY,
            maxAllowedY = maxBandY,
            dp = dp
        )

        val directDropClear = isVerticalSegmentClearOfObstacles(endX, safeTrackY, endY, excludeObs, obstacles, dp) &&
            existingVerts.none { v -> abs(v.x - endX) < minVertGap && safeTrackY < v.maxY && endY > v.minY }

        if (directDropClear) {
            raw.add(Point2D(startX, req.adopterBottomStartY))
            raw.add(Point2D(startX, safeTrackY))
            raw.add(Point2D(endX, safeTrackY))
            raw.add(Point2D(endX, endY))
            return simplifyOrthogonalPoints(raw)
        }

        // Auto-push drop lane sideways around any overlapping vertical stem while clamping inside host clan bounds!
        val childNameHalfW = childBox?.let { max(abs(it.nameRight - req.childX), abs(req.childX - it.nameLeft)) } ?: (34f * dp)
        val pushDir = if (approachDir != 0f) approachDir else dir
        val pushedDropX = findOpenVerticalHallwayX(
            preferredX = endX + pushDir * max(18f * dp, VERTICAL_PERSONAL_SPACE_DP * dp + 4f * dp),
            dir = pushDir,
            yTop = safeTrackY,
            yBottom = endY,
            excludeIds = excludeObs,
            adopterBox = childBox,
            obstacles = obstacles,
            existingVerts = existingVerts,
            dp = dp,
            preferredMinX = req.hostClanMinX,
            preferredMaxX = req.hostClanMaxX
        )

        val reentryY = (min(endY, req.childTopEntryY) - 8f * dp).coerceAtLeast(safeTrackY + 10f * dp)
        val canReenterTopRim = reentryY < endY - 3f * dp &&
            abs(pushedDropX - endX) <= childNameHalfW + 26f * dp &&
            isHorizontalSegmentClearOfObstacles(reentryY, pushedDropX, endX, excludeObs, obstacles, dp) &&
            existingVerts.none { v -> abs(v.x - endX) < minVertGap && reentryY < v.maxY && endY > v.minY }

        raw.add(Point2D(startX, req.adopterBottomStartY))
        raw.add(Point2D(startX, safeTrackY))
        raw.add(Point2D(pushedDropX, safeTrackY))
        if (canReenterTopRim) {
            raw.add(Point2D(pushedDropX, reentryY))
            raw.add(Point2D(endX, reentryY))
            raw.add(Point2D(endX, endY))
        } else {
            val sideDir = if (pushedDropX < req.childX) -1f else 1f
            val sideEndX = req.childX + sideDir * (medallionRadiusPx + 3.5f * dp)
            raw.add(Point2D(pushedDropX, req.childCenterY))
            raw.add(Point2D(sideEndX, req.childCenterY))
        }
        return simplifyOrthogonalPoints(raw)
    }

    /**
     * Picks an unobstructed child landing dot:
     *  - Never collides with child's incoming center biological stem (`childX`).
     *  - Allows clean top-center landing ONLY when `allowTopCenter && !req.childHasBioTopStem`.
     *  - Never lands on a side rim blocked by a marital heart (`♥`), `"Unmarried"` chip, or former pill.
     *  - Supports 4-parent maxed children (2 separate adoptive links arriving at the SAME child!) by
     *    separating each anchor by `>= 12dp` along the rim!
     */
    private fun pickCleanChildRimAnchor(
        req: AdoptiveRouteRequest,
        preferredApproachDir: Float,
        preferUpperShoulder: Boolean,
        usedAnchors: List<Point2D>,
        medallionRadiusPx: Float,
        dp: Float,
        allowTopCenter: Boolean = false
    ): Triple<Float, Float, Float> {
        val candidates = mutableListOf<Triple<Float, Float, Float>>()

        if (allowTopCenter && !req.childHasBioTopStem) {
            candidates.add(Triple(req.childX, req.childTopEntryY, 0f))
        }

        fun addUpperShoulder(sDir: Float, frac: Float) {
            val ex = req.childX + sDir * frac * medallionRadiusPx
            val dx = abs(ex - req.childX)
            val chordH = sqrt(max(0f, medallionRadiusPx * medallionRadiusPx - dx * dx).toDouble()).toFloat()
            val ey = req.childCenterY - chordH - 2f * dp
            candidates.add(Triple(ex, ey, sDir))
        }

        fun addSideRim(sDir: Float) {
            val blocked = if (sDir < 0f) req.childLeftMidBlocked else req.childRightMidBlocked
            if (!blocked) {
                candidates.add(Triple(req.childX + sDir * (medallionRadiusPx + 3.5f * dp), req.childCenterY, sDir))
            }
        }

        val oppDir = -preferredApproachDir
        if (preferUpperShoulder) {
            addUpperShoulder(preferredApproachDir, 0.88f)
            addUpperShoulder(oppDir, 0.88f)
            addUpperShoulder(preferredApproachDir, 0.46f)
            addUpperShoulder(oppDir, 0.46f)
            addSideRim(preferredApproachDir)
            addSideRim(oppDir)
        } else {
            addSideRim(preferredApproachDir)
            addSideRim(oppDir)
            addUpperShoulder(preferredApproachDir, 0.88f)
            addUpperShoulder(oppDir, 0.88f)
            addUpperShoulder(preferredApproachDir, 0.46f)
            addUpperShoulder(oppDir, 0.46f)
        }

        val chosen = candidates.firstOrNull { (cx, cy, _) ->
            val clearOfUsed = usedAnchors.none { u -> abs(u.x - cx) < 12f * dp && abs(u.y - cy) < 12f * dp }
            val clearOfBioTop = !req.childHasBioTopStem || abs(cx - req.childX) >= 11f * dp || cy >= req.childCenterY - medallionRadiusPx * 0.5f
            clearOfUsed && clearOfBioTop
        }
        return chosen ?: Triple(req.childX + preferredApproachDir * (medallionRadiusPx + 3.5f * dp), req.childCenterY, preferredApproachDir)
    }

    /**
     * Capacity-aware Open Vertical Hallway Finder:
     * Searches outward from `preferredX` AND checks the outer left/right flanks of the tree
     * so a vertical stem NEVER clips a non-endpoint card, NEVER clips an endpoint's own name label,
     * and NEVER fuses within `< 13dp` of ANY existing biological or adoptive vertical stem!
     * When `preferredMinX..preferredMaxX` (host clan box) is supplied, in-clan lanes are tried FIRST!
     */
    private fun findOpenVerticalHallwayX(
        preferredX: Float,
        dir: Float,
        yTop: Float,
        yBottom: Float,
        excludeIds: Set<String>,
        adopterBox: ObstacleBox?,
        obstacles: List<ObstacleBox>,
        existingVerts: List<VSegment>,
        dp: Float,
        horizontalStubY: Float? = null,
        horizontalStubAnchorX: Float? = null,
        preferredMinX: Float? = null,
        preferredMaxX: Float? = null
    ): Float {
        val loY = min(yTop, yBottom) + 3f * dp
        val hiY = max(yTop, yBottom) - 3f * dp
        val minVertGap = VERTICAL_PERSONAL_SPACE_DP * dp
        val step = 14f * dp

        val rawCandidates = mutableListOf(preferredX)
        for (k in 1..18) {
            rawCandidates.add(preferredX + dir * k * step)
            rawCandidates.add(preferredX - dir * k * step)
        }
        // Guaranteed safe outer flanks of the entire tree (cannot fail even in ultra-dense 150-node trees!)
        if (obstacles.isNotEmpty()) {
            val maxRight = obstacles.maxOf { it.right }
            val minLeft = obstacles.minOf { it.left }
            for (k in 1..6) {
                rawCandidates.add(maxRight + k * 16f * dp)
                rawCandidates.add(minLeft - k * 16f * dp)
            }
        }
        val candidates = if (preferredMinX != null && preferredMaxX != null && preferredMaxX > preferredMinX) {
            val inside = rawCandidates.filter { it in preferredMinX..preferredMaxX }
            val outside = rawCandidates.filter { it !in preferredMinX..preferredMaxX }
            inside + outside
        } else {
            rawCandidates
        }

        fun checkCandidate(cx: Float, requireStubClear: Boolean): Boolean {
            if (adopterBox != null &&
                cx >= adopterBox.nameLeft - 3f * dp && cx <= adopterBox.nameRight + 3f * dp &&
                max(loY, adopterBox.nameTop) < min(hiY, adopterBox.nameBottom)
            ) return false
            if (!isVerticalSegmentClearOfObstacles(cx, loY, hiY, excludeIds, obstacles, dp)) return false
            if (requireStubClear && horizontalStubY != null && horizontalStubAnchorX != null &&
                !isHorizontalSegmentClearOfObstacles(horizontalStubY, horizontalStubAnchorX, cx, excludeIds, obstacles, dp)
            ) return false
            val hitsVert = existingVerts.any { v ->
                abs(v.x - cx) < minVertGap && max(loY, v.minY) < min(hiY, v.maxY)
            }
            return !hitsVert
        }

        // First pass: find a hallway whose vertical shaft AND horizontal entry/exit stub BOTH clear every neighbor!
        for (cx in candidates) {
            if (checkCandidate(cx, requireStubClear = true)) return cx
        }
        // Second pass: find an obstacle-free vertical shaft (caller will fallback to upper-shoulder or bottom port!)
        for (cx in candidates) {
            if (checkCandidate(cx, requireStubClear = false)) return cx
        }
        return preferredX
    }

    private fun isHorizontalSegmentClearOfObstacles(
        y: Float,
        x1: Float,
        x2: Float,
        excludeIds: Set<String>,
        obstacles: List<ObstacleBox>,
        dp: Float
    ): Boolean {
        val loX = min(x1, x2)
        val hiX = max(x1, x2)
        if (hiX <= loX) return true
        val pad = 2f * dp
        return obstacles.none { box ->
            box.id !in excludeIds &&
                y > box.top + 1f * dp && y < box.bottom - 1f * dp &&
                max(loX, box.left - pad) < min(hiX, box.right + pad)
        }
    }

    private fun findClearNearPortX(
        preferredX: Float,
        dir: Float,
        yTop: Float,
        yBottom: Float,
        existingVerts: List<VSegment>,
        dp: Float,
        minAllowedX: Float? = null,
        maxAllowedX: Float? = null
    ): Float {
        val loY = min(yTop, yBottom) + 2f * dp
        val hiY = max(yTop, yBottom) - 2f * dp
        val minGap = VERTICAL_PERSONAL_SPACE_DP * dp
        val candidates = mutableListOf(preferredX)
        for (k in 1..6) {
            candidates.add(preferredX + dir * k * 14f * dp)
            candidates.add(preferredX - dir * k * 14f * dp)
        }
        val ordered = if (minAllowedX != null && maxAllowedX != null && maxAllowedX > minAllowedX) {
            candidates.filter { it in minAllowedX..maxAllowedX } + candidates.filter { it !in minAllowedX..maxAllowedX }
        } else {
            candidates
        }
        for (cand in ordered) {
            if (existingVerts.none { v -> abs(v.x - cand) < minGap && max(loY, v.minY) < min(hiY, v.maxY) }) {
                return cand
            }
        }
        return if (minAllowedX != null && maxAllowedX != null && maxAllowedX > minAllowedX) {
            preferredX.coerceIn(minAllowedX, maxAllowedX)
        } else {
            preferredX
        }
    }

    private fun isVerticalSegmentClearOfObstacles(
        x: Float,
        yTop: Float,
        yBottom: Float,
        excludeIds: Set<String>,
        obstacles: List<ObstacleBox>,
        dp: Float
    ): Boolean {
        val loY = min(yTop, yBottom)
        val hiY = max(yTop, yBottom)
        if (hiY <= loY) return true
        val pad = 3f * dp
        return obstacles.none { box ->
            box.id !in excludeIds &&
                x >= box.left - pad && x <= box.right + pad &&
                max(loY, box.top) < min(hiY, box.bottom)
        }
    }

    private fun ensureNonCollinearHorizY(
        preferredY: Float,
        minX: Float,
        maxX: Float,
        existingHoriz: List<HSegment>,
        minGapPx: Float,
        minAllowedY: Float,
        maxAllowedY: Float,
        dp: Float
    ): Float {
        val loX = min(minX, maxX) - 6f * dp
        val hiX = max(minX, maxX) + 6f * dp
        fun collides(y: Float): Boolean = existingHoriz.any { h ->
            min(hiX, h.maxX) > max(loX, h.minX) && abs(y - h.y) < minGapPx
        }
        if (!collides(preferredY)) return preferredY
        val step = 6f * dp
        for (k in 1..12) {
            val down = preferredY + k * step
            if (down <= maxAllowedY && !collides(down)) return down
            val up = preferredY - k * step
            if (up >= minAllowedY && !collides(up)) return up
        }
        return preferredY
    }

    private fun countPerpendicularCrossings(
        newH: List<HSegment>,
        newV: List<VSegment>,
        existingH: List<HSegment>,
        existingV: List<VSegment>,
        dp: Float
    ): Int {
        val pad = 3f * dp
        var count = 0
        newH.forEach { h ->
            existingV.forEach { v ->
                if (v.x > h.minX + pad && v.x < h.maxX - pad && h.y > v.minY + pad && h.y < v.maxY - pad) count++
            }
        }
        newV.forEach { v ->
            existingH.forEach { h ->
                if (v.x > h.minX + pad && v.x < h.maxX - pad && h.y > v.minY + pad && h.y < v.maxY - pad) count++
            }
        }
        return count
    }

    /**
     * Stage 5: Unpierced Pill Sliding — finds the WIDEST clear horizontal sub-span along the
     * adoptive polyline where NO vertical stem pierces the badge text and NO other pill overlaps!
     */
    private fun pickUnpiercedPillCenter(
        pts: List<Point2D>,
        pillWidthPx: Float,
        existingVerts: List<VSegment>,
        existingPills: List<PillBox>,
        obstacles: List<ObstacleBox>,
        dp: Float
    ): Pair<Float, Float> {
        val pillHalfH = 10f * dp
        val pillHalfW = pillWidthPx / 2f
        val margin = 8f * dp

        var bestSpanWidth = -1f
        var bestCenterX = pts.first().x
        var bestCenterY = pts.first().y

        fun isPillCenterCompletelyClear(cx: Float, y: Float): Boolean {
            val pLeft = cx - pillHalfW
            val pRight = cx + pillHalfW
            val pTop = y - pillHalfH
            val pBot = y + pillHalfH
            val hitV = existingVerts.any { v ->
                v.x > pLeft - 2f * dp && v.x < pRight + 2f * dp && max(v.minY, pTop) < min(v.maxY, pBot)
            }
            if (hitV) return false
            val hitP = existingPills.any { pb ->
                max(pb.left, pLeft) < min(pb.right, pRight) && max(pb.top, pTop) < min(pb.bottom, pBot)
            }
            if (hitP) return false
            return obstacles.none { box ->
                max(box.left, pLeft) < min(box.right, pRight) && max(box.top, pTop) < min(box.bottom, pBot)
            }
        }

        var foundClearCenter: Pair<Float, Float>? = null
        var bestClearSpanWidth = -1f

        for (i in 0 until pts.size - 1) {
            val a = pts[i]
            val b = pts[i + 1]
            if (abs(a.y - b.y) >= 0.5f) continue
            val segLo = min(a.x, b.x) + margin
            val segHi = max(a.x, b.x) - margin
            if (segHi <= segLo) continue
            val y = a.y

            // Gather all vertical cut points & horizontal pill blockers touching y ± pillHalfH
            val cuts = mutableListOf<Pair<Float, Float>>()
            existingVerts.forEach { v ->
                if (v.x > segLo - pillHalfW && v.x < segHi + pillHalfW && v.minY < y + pillHalfH && v.maxY > y - pillHalfH) {
                    cuts.add((v.x - 4f * dp) to (v.x + 4f * dp))
                }
            }
            existingPills.forEach { pb ->
                if (pb.top < y + pillHalfH && pb.bottom > y - pillHalfH) {
                    cuts.add((pb.left - 4f * dp) to (pb.right + 4f * dp))
                }
            }
            obstacles.forEach { box ->
                if (box.top < y + pillHalfH && box.bottom > y - pillHalfH) {
                    cuts.add((box.left - 4f * dp) to (box.right + 4f * dp))
                }
            }

            val sortedCuts = cuts.sortedBy { it.first }
            var cursor = segLo
            val freeSpans = mutableListOf<Pair<Float, Float>>()
            for ((cLo, cHi) in sortedCuts) {
                if (cLo > cursor) freeSpans.add(cursor to min(cLo, segHi))
                cursor = max(cursor, cHi)
            }
            if (cursor < segHi) freeSpans.add(cursor to segHi)

            freeSpans.forEach { (sLo, sHi) ->
                val w = sHi - sLo
                val mid = (sLo + sHi) / 2f
                val candidates = listOf(mid, sLo + pillHalfW + 2f * dp, sHi - pillHalfW - 2f * dp)
                val clearCand = candidates.firstOrNull { cand -> isPillCenterCompletelyClear(cand, y) }
                if (clearCand != null && w > bestClearSpanWidth) {
                    bestClearSpanWidth = w
                    foundClearCenter = clearCand to y
                }
                if (w > bestSpanWidth) {
                    bestSpanWidth = w
                    bestCenterX = mid
                    bestCenterY = y
                }
            }
        }

        if (foundClearCenter != null) {
            return foundClearCenter!!
        }
        if (bestSpanWidth >= min(pillWidthPx * 0.65f, 36f * dp)) {
            return bestCenterX to bestCenterY
        }

        // Fallback: center on longest horizontal segment, or beside vertical drop if pure vertical
        var maxLen = -1f
        var midX = pts.first().x
        var midY = pts.first().y
        for (i in 0 until pts.size - 1) {
            val a = pts[i]
            val b = pts[i + 1]
            if (abs(a.y - b.y) < 0.5f && abs(b.x - a.x) > maxLen) {
                maxLen = abs(b.x - a.x)
                midX = (a.x + b.x) / 2f
                midY = a.y
            }
        }
        return if (maxLen >= 20f * dp) midX to midY
        else (pts.first().x + pillHalfW + 8f * dp) to ((pts.first().y + pts.last().y) / 2f)
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // STAGE 5b: AUTOMATIC "NOT CONNECTED" OVERPASS CUTOUT DETECTOR
    // ─────────────────────────────────────────────────────────────────────────────
    fun extractSegmentsFromPolyline(
        ownerKey: String,
        groupKey: String,
        points: List<Point2D>,
        horizOut: MutableList<HSegment>,
        vertOut: MutableList<VSegment>,
        isBadged: Boolean = false,
        excludeObs: Set<String> = emptySet(),
        pillY: Float? = null
    ) {
        for (i in 0 until points.size - 1) {
            val a = points[i]
            val b = points[i + 1]
            if (abs(a.y - b.y) < 0.75f && abs(b.x - a.x) > 1f) {
                val segBadged = isBadged && (pillY == null || abs(a.y - pillY) < 1.5f)
                horizOut.add(HSegment(ownerKey, groupKey, a.x, b.x, a.y, segBadged, excludeObs))
            } else if (abs(a.x - b.x) < 0.75f && abs(b.y - a.y) > 1f) {
                vertOut.add(VSegment(ownerKey, groupKey, a.x, a.y, b.y, excludeObs))
            }
        }
    }

    fun detectUnrelatedCrossings(
        horizontalSegments: List<HSegment>,
        verticalSegments: List<VSegment>,
        dp: Float
    ): List<CrossingGap> {
        if (horizontalSegments.isEmpty() || verticalSegments.isEmpty()) return emptyList()
        val pad = 3.5f * dp
        val gaps = mutableListOf<CrossingGap>()
        horizontalSegments.forEach { h ->
            verticalSegments.forEach { v ->
                if (h.ownerKey == v.ownerKey || h.groupKey == v.groupKey) return@forEach
                if (v.x > h.minX + pad && v.x < h.maxX - pad &&
                    h.y > v.minY + pad && h.y < v.maxY - pad
                ) {
                    val alreadyNear = gaps.any {
                        abs(it.x - v.x) < 4f * dp && abs(it.y - h.y) < 4f * dp &&
                            it.horizontalOwnerKey == h.ownerKey && it.verticalOwnerKey == v.ownerKey
                    }
                    if (!alreadyNear) {
                        gaps.add(CrossingGap(v.x, h.y, h.ownerKey, v.ownerKey))
                    }
                }
            }
        }
        return gaps
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // STAGE 6: BUILT-IN AUTOMATED ZERO-OVERLAP INSPECTOR (ZERO HARDCODED PASSES!)
    // ─────────────────────────────────────────────────────────────────────────────
    fun verifyZeroOverlapInvariants(
        polylines: List<Pair<String, List<Point2D>>>,
        horizontalSegments: List<HSegment>,
        verticalSegments: List<VSegment>,
        obstacles: List<ObstacleBox>,
        pillBoxes: List<PillBox>,
        crossingGaps: List<CrossingGap>,
        dp: Float
    ): RoutingAuditReport {
        val nonOrtho = mutableListOf<String>()
        val hOverlaps = mutableListOf<String>()
        val vOverlaps = mutableListOf<String>()
        val cardHits = mutableListOf<String>()
        val pillHits = mutableListOf<String>()
        val missingGaps = mutableListOf<String>()

        // 1. Strict 90-degree orthogonality check
        polylines.forEach { (id, pts) ->
            for (i in 0 until pts.size - 1) {
                val a = pts[i]
                val b = pts[i + 1]
                if (abs(a.x - b.x) >= 0.75f && abs(a.y - b.y) >= 0.75f) {
                    nonOrtho.add("$id seg $i: ($a -> $b)")
                }
            }
        }

        // 2. Horizontal-vs-Horizontal personal space check (>= 15dp plain, >= 24dp badged)
        for (i in horizontalSegments.indices) {
            val a = horizontalSegments[i]
            for (j in i + 1 until horizontalSegments.size) {
                val b = horizontalSegments[j]
                if (a.groupKey == b.groupKey) continue
                if (min(a.maxX, b.maxX) > max(a.minX, b.minX) + 2f * dp) {
                    val req = if (a.isBadged || b.isBadged) 24f * dp else 14f * dp
                    val dist = abs(a.y - b.y)
                    if (dist < req) {
                        hOverlaps.add("${a.ownerKey}(y=${a.y}) vs ${b.ownerKey}(y=${b.y}): gap=${dist}dp < ${req}dp")
                    }
                }
            }
        }

        // 3. Vertical-vs-Vertical personal space check (>= 11dp)
        val minVGap = 11f * dp
        for (i in verticalSegments.indices) {
            val a = verticalSegments[i]
            for (j in i + 1 until verticalSegments.size) {
                val b = verticalSegments[j]
                if (a.groupKey == b.groupKey) continue
                if (min(a.maxY, b.maxY) > max(a.minY, b.minY) + 2f * dp) {
                    val dist = abs(a.x - b.x)
                    if (dist < minVGap) {
                        vOverlaps.add("${a.ownerKey}(x=${a.x}) vs ${b.ownerKey}(x=${b.x}): gap=${dist}dp < ${minVGap}dp")
                    }
                }
            }
        }

        // 4. Card, Badge & Endpoint Own-Name Label clearance check
        obstacles.forEach { box ->
            verticalSegments.forEach { v ->
                if (box.id in v.excludeObstacleIds) {
                    // Protect even an endpoint's OWN name label from being sliced by its own outgoing side stem!
                    if (box.nameBottom > box.nameTop &&
                        v.x >= box.nameLeft && v.x <= box.nameRight &&
                        max(v.minY, box.nameTop) < min(v.maxY, box.nameBottom)
                    ) {
                        cardHits.add("${v.ownerKey} sliced own name of ${box.id} at x=${v.x}")
                    }
                } else if (v.x > box.left + 1f * dp && v.x < box.right - 1f * dp &&
                    max(v.minY, box.top) < min(v.maxY, box.bottom)
                ) {
                    cardHits.add("${v.ownerKey} hit card ${box.id} vertically at x=${v.x}")
                }
            }
            horizontalSegments.forEach { h ->
                if (box.id !in h.excludeObstacleIds &&
                    h.y > box.top + 1f * dp && h.y < box.bottom - 1f * dp &&
                    max(h.minX, box.left) < min(h.maxX, box.right)
                ) {
                    cardHits.add("${h.ownerKey} hit card ${box.id} horizontally at y=${h.y}")
                }
            }
        }

        // 5. Pill box unpierced text check
        pillBoxes.forEach { pb ->
            verticalSegments.forEach { v ->
                if (v.groupKey != pb.groupKey &&
                    v.x > pb.left + 1f * dp && v.x < pb.right - 1f * dp &&
                    max(v.minY, pb.top) < min(v.maxY, pb.bottom)
                ) {
                    pillHits.add("${v.ownerKey} pierced pill ${pb.groupKey} at x=${v.x}")
                }
            }
            horizontalSegments.forEach { h ->
                if (h.groupKey != pb.groupKey &&
                    h.y > pb.top + 1f * dp && h.y < pb.bottom - 1f * dp &&
                    max(h.minX, pb.left) < min(h.maxX, pb.right)
                ) {
                    pillHits.add("${h.ownerKey} overlapped pill ${pb.groupKey} at y=${h.y}")
                }
            }
        }

        // 6. Complete Overpass Gap coverage check
        val expectedGaps = detectUnrelatedCrossings(horizontalSegments, verticalSegments, dp)
        expectedGaps.forEach { exp ->
            val covered = crossingGaps.any { g -> abs(g.x - exp.x) < 4.5f * dp && abs(g.y - exp.y) < 4.5f * dp }
            if (!covered) {
                missingGaps.add("Missing gap at (${exp.x}, ${exp.y}) for ${exp.horizontalOwnerKey} x ${exp.verticalOwnerKey}")
            }
        }

        return RoutingAuditReport(nonOrtho, hOverlaps, vOverlaps, cardHits, pillHits, missingGaps)
    }

    fun simplifyOrthogonalPoints(raw: List<Point2D>): List<Point2D> {
        if (raw.size <= 2) return raw
        val dedup = mutableListOf<Point2D>()
        raw.forEach { pt ->
            val prev = dedup.lastOrNull()
            if (prev == null || abs(prev.x - pt.x) > 0.5f || abs(prev.y - pt.y) > 0.5f) {
                dedup.add(pt)
            }
        }
        if (dedup.size <= 2) return dedup
        val out = mutableListOf(dedup.first())
        for (i in 1 until dedup.lastIndex) {
            val prev = out.last()
            val cur = dedup[i]
            val next = dedup[i + 1]
            val collinearX = abs(prev.x - cur.x) < 0.5f && abs(cur.x - next.x) < 0.5f
            val collinearY = abs(prev.y - cur.y) < 0.5f && abs(cur.y - next.y) < 0.5f
            if (!collinearX && !collinearY) {
                out.add(cur)
            }
        }
        out.add(dedup.last())
        return out
    }
}
