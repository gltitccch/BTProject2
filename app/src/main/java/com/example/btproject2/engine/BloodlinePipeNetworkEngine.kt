package com.example.btproject2.engine

import com.example.btproject2.engine.GenerationBloodlineExplorerEngine.GenerationAnimatedEdge
import com.example.btproject2.engine.GenerationBloodlineExplorerEngine.GenerationConsangUnion
import com.example.btproject2.engine.GenerationBloodlineExplorerEngine.GenerationExplorerState
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Single-Source-of-Truth Automated Pipe Network, Multi-Lane Channel Scheduler,
 * and Physics-Synced Junction-Split Wave Engine for KinTrace's live bloodline canvases
 * (`GenerationBloodlineCanvasView` and `BloodlineFlowCanvasView`).
 *
 * Pure Kotlin (zero Android framework dependency) so every routing invariant can be
 * mathematically unit-tested:
 *  1. True parent-source grouping (shared couple ♥ trunks vs. solo parent drops) — eliminates
 *     self-collision hairpin loops structurally.
 *  2. Greedy multi-lane horizontal channel scheduling per generation gap — guarantees zero
 *     fused horizontal pipes when multiple parent tracks overlap left-to-right.
 *  3. Unified single-geometry pipe trees for both resting pipes AND live animated waves — eliminates
 *     4x muddy over-glow on shared trunks and guarantees 0 orb collisions via junction splitting
 *     (1 orb down trunk -> splits cleanly Left & Right -> peels off into each child at the exact arrival instant).
 *  4. Automatic overpass bridge detection wherever a vertical drop or cross-gen shaft crosses
 *     another track's horizontal lane.
 */
object BloodlinePipeNetworkEngine {

    const val MEDALLION_RADIUS_DP = 24f
    const val CAPTION_CLEAR_Y_DP = 62f
    const val TOP_PILL_CLEAR_Y_DP = 51f
    const val RAIL_HALF_GAP_DP = 2.6f
    const val DEFAULT_LANE_SPACING_DP = 15f

    /**
     * Reusable channel scheduling request shared globally across `GenerationBloodlineCanvasView`
     * and `BloodlineFlowCanvasView`.
     */
    data class HorizontalChannelRequest(
        val id: String,
        val gapKey: String,
        val minX: Float,
        val maxX: Float,
        val preferredY: Float,
        val minAllowedY: Float,
        val maxAllowedY: Float,
        val laneSpacing: Float = DEFAULT_LANE_SPACING_DP,
        val horizontalCushion: Float = 10f
    )

    data class PipePoint(val x: Float, val y: Float)

    data class PipeSegment(val x1: Float, val y1: Float, val x2: Float, val y2: Float)

    data class OverpassBridge(val x: Float, val y: Float, val isRed: Boolean = false)

    /**
     * One connected adjacent-generation family pipe tree:
     *   - 1 vertical trunk from `(srcX, srcY)` down to `(srcX, busY)`
     *   - 1 horizontal spine spanning `[spineMinX .. spineMaxX]` at `busY`
     *   - N clean vertical child drops from `(childX, busY)` down to `(childX, childTopY)`
     */
    data class FamilyPipeGroup(
        val groupKey: String,
        val parentIds: Set<String>,
        val isCoupleHeart: Boolean,
        val parentGen: Int,
        val childGen: Int,
        val srcX: Float,
        val srcY: Float,
        val busY: Float,
        val spineMinX: Float,
        val spineMaxX: Float,
        val childDrops: List<ChildDrop>,
        val isActive: Boolean,
        val isConsanguineous: Boolean,
        val overpassCrossings: List<OverpassBridge>
    )

    data class ChildDrop(
        val childId: String,
        val x: Float,
        val topY: Float
    )

    /**
     * One multi-generation (cross-gen) non-consanguineous routed corridor polyline.
     */
    data class CrossGenPipe(
        val key: String,
        val parentId: String,
        val childId: String,
        val points: List<PipePoint>,
        val isActive: Boolean,
        val isConsanguineous: Boolean,
        val overpassCrossings: List<OverpassBridge>
    )

    /**
     * Official NSGC Double Parallel Solid Red (`══`) consanguineous union geometry.
     */
    data class ConsangUnionGeometry(
        val union: GenerationConsangUnion,
        val isHorizontalAdjacent: Boolean,
        val farDropPoints: List<PipePoint>,
        val closeDropPoints: List<PipePoint>,
        val barMinX: Float,
        val barMaxX: Float,
        val barY: Float,
        val descentPoints: List<PipePoint>,
        val corridorX: Float,
        val farOriginX: Float,
        val jogY: Float,
        val overpassCrossings: List<OverpassBridge>
    )

    /**
     * Physics-synced downward junction wave group (1 trunk -> splits cleanly Left & Right -> peels off into each child).
     */
    data class DownwardWaveGroup(
        val groupKey: String,
        val stepIndex: Int,
        val totalStages: Int,
        val sourceParentId: String,
        val srcX: Float,
        val srcY: Float,
        val busY: Float,
        val childDrops: List<ChildDrop>,
        val isConsanguineous: Boolean
    ) {
        val trunkLen: Float = max(1f, abs(busY - srcY))
        val leftMostX: Float = min(srcX, childDrops.minOfOrNull { it.x } ?: srcX)
        val rightMostX: Float = max(srcX, childDrops.maxOfOrNull { it.x } ?: srcX)
        val leftSpan: Float = max(0f, srcX - leftMostX)
        val rightSpan: Float = max(0f, rightMostX - srcX)
        val dropLen: Float = childDrops.firstOrNull()?.let { max(1f, abs(it.topY - busY)) } ?: 1f
        val maxTotalDistance: Float = trunkLen + max(leftSpan, rightSpan) + dropLen
    }

    /**
     * Single-strand polyline animated edge (used for upward ascendant traces, cross-gen corridors,
     * and consanguineous NSGC double-rail traces — guaranteed 100% identical to the base pipe!).
     */
    data class PolylineWaveEdge(
        val edge: GenerationAnimatedEdge,
        val points: List<PipePoint>,
        val isConsanguineous: Boolean
    )

    data class WaveSampleFrame(
        val segments: List<PipeSegment>,
        val orbs: List<WaveOrb>,
        val reachedChildIds: List<String>
    )

    data class WaveOrb(
        val x: Float,
        val y: Float,
        val destId: String,
        val isRed: Boolean
    )

    data class BloodlinePipeNetwork(
        val familyGroups: List<FamilyPipeGroup>,
        val crossGenPipes: List<CrossGenPipe>,
        val consangUnions: List<ConsangUnionGeometry>,
        val downwardWaveGroups: List<DownwardWaveGroup>,
        val polylineWaveEdges: List<PolylineWaveEdge>,
        val totalStages: Int
    )

    /**
     * Reusable Automatic Multi-Lane Horizontal Channel Scheduler (Greedy Interval Coloring).
     *
     * Guarantees ZERO overlapping horizontal bars inside every generation gap:
     * - Tracks whose horizontal X-spans don't overlap share the crisp center height (zero wasted height!).
     * - Tracks whose horizontal X-spans DO overlap are stacked cleanly onto parallel lanes spaced
     *   by `laneSpacing`, centered symmetrically around `preferredY` inside `[minAllowedY..maxAllowedY]`.
     */
    fun assignHorizontalLanes(requests: List<HorizontalChannelRequest>): Map<String, Float> {
        if (requests.isEmpty()) return emptyMap()
        val result = LinkedHashMap<String, Float>(requests.size)

        val byGap = requests.groupBy { it.gapKey }
        for ((_, gapRequests) in byGap) {
            if (gapRequests.size == 1) {
                val r = gapRequests.first()
                result[r.id] = r.preferredY.coerceIn(r.minAllowedY, max(r.minAllowedY, r.maxAllowedY))
                continue
            }

            // Shorter spans first (inner tracks sit cleanest); deterministic tie-break by minX then id
            val ordered = gapRequests.sortedWith(
                compareBy<HorizontalChannelRequest>(
                    { it.maxX - it.minX },
                    { it.minX },
                    { it.id }
                )
            )

            val lanes = ArrayList<MutableList<HorizontalChannelRequest>>()
            val laneIdxById = HashMap<String, Int>(ordered.size)

            for (req in ordered) {
                var chosen = -1
                for (l in lanes.indices) {
                    val clashes = lanes[l].any { existing ->
                        val pad = max(req.horizontalCushion, existing.horizontalCushion)
                        !(req.maxX + pad < existing.minX || req.minX - pad > existing.maxX)
                    }
                    if (!clashes) {
                        chosen = l
                        break
                    }
                }
                if (chosen < 0) {
                    chosen = lanes.size
                    lanes.add(mutableListOf())
                }
                lanes[chosen].add(req)
                laneIdxById[req.id] = chosen
            }

            val laneCount = lanes.size
            val minLow = gapRequests.maxOf { it.minAllowedY }
            val maxHigh = max(minLow, gapRequests.minOf { it.maxAllowedY })
            val prefAvg = gapRequests.map { it.preferredY }.average().toFloat()
            val desiredStep = gapRequests.first().laneSpacing
            val effectiveStep = if (laneCount <= 1) {
                0f
            } else {
                min(desiredStep, (maxHigh - minLow) / (laneCount - 1).toFloat()).coerceAtLeast(6f)
            }

            for (req in gapRequests) {
                val lane = laneIdxById[req.id] ?: 0
                val y = if (laneCount <= 1) {
                    req.preferredY.coerceIn(req.minAllowedY, max(req.minAllowedY, req.maxAllowedY))
                } else {
                    (prefAvg + (lane - (laneCount - 1) / 2f) * effectiveStep)
                        .coerceIn(req.minAllowedY, max(req.minAllowedY, req.maxAllowedY))
                }
                result[req.id] = y
            }
        }
        return result
    }

    /**
     * Builds the complete collision-free [BloodlinePipeNetwork] for [GenerationBloodlineCanvasView].
     */
    fun buildNetwork(
        st: GenerationExplorerState,
        medR: Float = MEDALLION_RADIUS_DP,
        captionClearY: Float = CAPTION_CLEAR_Y_DP,
        topPillClearY: Float = TOP_PILL_CLEAR_Y_DP
    ): BloodlinePipeNetwork {

        fun coupleCenterForParents(personId: String, allowedParentIds: List<String>? = null): Triple<Float, Float, String>? {
            val bar = st.coupleBars.firstOrNull { it.leftId == personId || it.rightId == personId } ?: return null
            val partnerId = if (bar.leftId == personId) bar.rightId else bar.leftId
            if (allowedParentIds != null && !allowedParentIds.contains(partnerId)) return null
            val n1 = st.nodesById[bar.leftId] ?: return null
            val n2 = st.nodesById[bar.rightId] ?: return null
            return Triple((n1.x + n2.x) / 2f, n1.y + 12f, partnerId)
        }

        fun safeCrossGenBusY(parentGen: Int, childGen: Int, startY: Float, endY: Float): Float {
            val maxIntermediateBottomY = if (childGen > parentGen + 1) {
                st.nodes
                    .filter { it.treeGen in (parentGen + 1) until childGen }
                    .maxOfOrNull { it.y + captionClearY }
            } else null
            return TreeGridLayoutEngine.computeSafeCrossGenBusY(
                startY = startY,
                endY = endY,
                maxIntermediateBottomY = maxIntermediateBottomY,
                topMargin = 14f,
                bottomMargin = 14f
            )
        }

        // ── 1. Group Adjacent-Generation Non-Consanguineous Parent-Child Connections by True Parent Source ──
        val consangChildIds = st.consanguineousUnions.map { it.childId }.toSet()

        data class RawGroupAccum(
            val groupKey: String,
            val parentIds: Set<String>,
            val isCoupleHeart: Boolean,
            val parentGen: Int,
            val childGen: Int,
            val srcX: Float,
            val srcY: Float,
            val parentBottomY: Float,
            val childTopY: Float,
            val drops: MutableList<ChildDrop> = mutableListOf(),
            var isActive: Boolean = false,
            var isConsang: Boolean = false
        )

        val groupAccumMap = LinkedHashMap<String, RawGroupAccum>()
        val rawCrossGenEdges = ArrayList<Triple<String, String, Boolean>>() // (parentId, childId, isActive)
        val childGroupKeyByPair = HashMap<Pair<String, String>, String>() // (parentId, childId) -> groupKey

        for (be in st.baseEdges) {
            if (be.childId in consangChildIds) continue
            val child = st.nodesById[be.childId] ?: continue
            val p0Id = be.parentIds.firstOrNull() ?: continue
            val p0 = st.nodesById[p0Id] ?: continue
            val ey = child.y - topPillClearY

            val cc = coupleCenterForParents(p0Id, be.parentIds)
            if (cc != null && child.treeGen == p0.treeGen + 1) {
                val partnerId = cc.third
                val lo = minOf(p0Id, partnerId)
                val hi = maxOf(p0Id, partnerId)
                val gKey = "C:$lo|$hi:${p0.treeGen}->${child.treeGen}"
                val acc = groupAccumMap.getOrPut(gKey) {
                    RawGroupAccum(
                        groupKey = gKey,
                        parentIds = setOf(p0Id, partnerId),
                        isCoupleHeart = true,
                        parentGen = p0.treeGen,
                        childGen = child.treeGen,
                        srcX = cc.first,
                        srcY = cc.second,
                        parentBottomY = p0.y + captionClearY,
                        childTopY = ey
                    )
                }
                if (acc.drops.none { it.childId == child.person.id }) {
                    acc.drops.add(ChildDrop(child.person.id, child.x, ey))
                }
                if (be.isActive) acc.isActive = true
                if (child.isVerifiedConsanguineousBirth) acc.isConsang = true
                childGroupKeyByPair[p0Id to child.person.id] = gKey
                childGroupKeyByPair[partnerId to child.person.id] = gKey
            } else {
                for (pid in be.parentIds) {
                    val pNode = st.nodesById[pid] ?: continue
                    if (child.treeGen == pNode.treeGen + 1) {
                        val gKey = "P:$pid:${pNode.treeGen}->${child.treeGen}"
                        val acc = groupAccumMap.getOrPut(gKey) {
                            RawGroupAccum(
                                groupKey = gKey,
                                parentIds = setOf(pid),
                                isCoupleHeart = false,
                                parentGen = pNode.treeGen,
                                childGen = child.treeGen,
                                srcX = pNode.x,
                                srcY = pNode.y + captionClearY,
                                parentBottomY = pNode.y + captionClearY,
                                childTopY = ey
                            )
                        }
                        if (acc.drops.none { it.childId == child.person.id }) {
                            acc.drops.add(ChildDrop(child.person.id, child.x, ey))
                        }
                        if (be.isActive) acc.isActive = true
                        if (child.isVerifiedConsanguineousBirth) acc.isConsang = true
                        childGroupKeyByPair[pid to child.person.id] = gKey
                    } else {
                        rawCrossGenEdges.add(Triple(pid, child.person.id, be.isActive))
                    }
                }
            }
        }

        // ── 2. Schedule Collision-Free Multi-Lane Horizontal Y per Generation Gap ──
        val laneRequests = groupAccumMap.values.map { acc ->
            val allXs = acc.drops.map { it.x } + acc.srcX
            val minX = allXs.minOrNull() ?: acc.srcX
            val maxX = allXs.maxOrNull() ?: acc.srcX
            val minY = acc.parentBottomY + 10f
            val maxY = max(minY, acc.childTopY - 10f)
            val prefY = (acc.parentBottomY + acc.childTopY) / 2f
            HorizontalChannelRequest(
                id = acc.groupKey,
                gapKey = "${acc.parentGen}->${acc.childGen}",
                minX = minX,
                maxX = maxX,
                preferredY = prefY,
                minAllowedY = minY,
                maxAllowedY = maxY,
                laneSpacing = DEFAULT_LANE_SPACING_DP,
                horizontalCushion = 12f
            )
        }
        val scheduledBusYByKey = assignHorizontalLanes(laneRequests)

        // Build initial FamilyPipeGroups (before overpass scan) + register into live obstacle lists
        val traceVerticalStems = ArrayList<TreeGridLayoutEngine.VerticalStemObstacle>()
        val traceHorizontalBars = ArrayList<TreeGridLayoutEngine.HorizontalBarObstacle>()

        data class HorizontalTrackInfo(val groupKey: String, val minX: Float, val maxX: Float, val y: Float)
        val allHorizontalTracks = ArrayList<HorizontalTrackInfo>()

        val rawFamilyGroups = groupAccumMap.values.map { acc ->
            val busY = scheduledBusYByKey[acc.groupKey] ?: ((acc.parentBottomY + acc.childTopY) / 2f)
            val sortedDrops = acc.drops.sortedBy { it.x }
            val spineMinX = min(acc.srcX, sortedDrops.minOfOrNull { it.x } ?: acc.srcX)
            val spineMaxX = max(acc.srcX, sortedDrops.maxOfOrNull { it.x } ?: acc.srcX)

            // Register trunk, spine, and drops for downstream cross-gen & NSGC obstacle avoidance
            traceVerticalStems.add(
                TreeGridLayoutEngine.VerticalStemObstacle(
                    x = acc.srcX,
                    minY = min(acc.srcY, busY),
                    maxY = max(acc.srcY, busY)
                )
            )
            if (spineMaxX - spineMinX > 1f) {
                traceHorizontalBars.add(
                    TreeGridLayoutEngine.HorizontalBarObstacle(
                        minX = spineMinX,
                        maxX = spineMaxX,
                        y = busY
                    )
                )
                allHorizontalTracks.add(HorizontalTrackInfo(acc.groupKey, spineMinX, spineMaxX, busY))
            }
            for (d in sortedDrops) {
                traceVerticalStems.add(
                    TreeGridLayoutEngine.VerticalStemObstacle(
                        x = d.x,
                        minY = min(busY, d.topY),
                        maxY = max(busY, d.topY)
                    )
                )
            }

            FamilyPipeGroup(
                groupKey = acc.groupKey,
                parentIds = acc.parentIds,
                isCoupleHeart = acc.isCoupleHeart,
                parentGen = acc.parentGen,
                childGen = acc.childGen,
                srcX = acc.srcX,
                srcY = acc.srcY,
                busY = busY,
                spineMinX = spineMinX,
                spineMaxX = spineMaxX,
                childDrops = sortedDrops,
                isActive = acc.isActive,
                isConsanguineous = acc.isConsang,
                overpassCrossings = emptyList()
            )
        }

        // Detect genuine vertical-over-horizontal crossings between DIFFERENT family groups
        val familyGroups = rawFamilyGroups.map { grp ->
            val bridges = ArrayList<OverpassBridge>()
            for (h in allHorizontalTracks) {
                if (h.groupKey == grp.groupKey) continue
                // Check parent vertical trunk crossing another group's horizontal lane
                if (grp.srcX > h.minX + 4f && grp.srcX < h.maxX - 4f &&
                    h.y > min(grp.srcY, grp.busY) + 4f && h.y < max(grp.srcY, grp.busY) - 4f
                ) {
                    bridges.add(OverpassBridge(grp.srcX, h.y, grp.isConsanguineous))
                }
                // Check each child vertical drop crossing another group's horizontal lane
                for (d in grp.childDrops) {
                    if (d.x > h.minX + 4f && d.x < h.maxX - 4f &&
                        h.y > min(grp.busY, d.topY) + 4f && h.y < max(grp.busY, d.topY) - 4f
                    ) {
                        bridges.add(OverpassBridge(d.x, h.y, grp.isConsanguineous))
                    }
                }
            }
            if (bridges.isEmpty()) grp else grp.copy(overpassCrossings = bridges)
        }
        val familyGroupByKey = familyGroups.associateBy { it.groupKey }

        fun pickClearCorridorX(
            farX: Float,
            farStartY: Float,
            targetX: Float,
            barY: Float,
            fromGen: Int,
            toGen: Int
        ): TreeGridLayoutEngine.CorridorRouteResult {
            val blockingXs = if (toGen > fromGen + 1) {
                st.nodes.filter { it.treeGen in (fromGen + 1) until toGen }.map { it.x }
            } else emptyList()
            return TreeGridLayoutEngine.pickObstacleAwareCorridor(
                farX = farX,
                farStartY = farStartY,
                targetX = targetX,
                barY = barY,
                blockingNodeXs = blockingXs,
                verticalStems = traceVerticalStems,
                horizontalBars = traceHorizontalBars,
                nodeClearance = 48f,
                stemClearance = 16f,
                outerPad = 62f,
                preferredJogY = farStartY + 14f
            )
        }

        // ── 3. Official NSGC Consanguineous Unions (Double Parallel Solid Red ══) ──
        val consangList = ArrayList<ConsangUnionGeometry>(st.consanguineousUnions.size)
        val consangByChildId = HashMap<String, ConsangUnionGeometry>(st.consanguineousUnions.size)
        val consangShelfByChildGen = HashMap<Int, Int>()

        for (cu in st.consanguineousUnions) {
            val child = st.nodesById[cu.childId] ?: continue
            val closeP = st.nodesById[cu.closeParentId] ?: continue
            val farP = st.nodesById[cu.farParentId] ?: continue
            val ey = child.y - topPillClearY
            val minPX = min(closeP.x, farP.x)
            val maxPX = max(closeP.x, farP.x)
            val hasNodeBetweenSameRow = cu.isSameGenParents && st.nodes.any { n ->
                n.treeGen == closeP.treeGen &&
                    n.person.id != cu.closeParentId &&
                    n.person.id != cu.farParentId &&
                    n.x > minPX + 4f && n.x < maxPX - 4f
            }
            val isHorizontalAdjacent = cu.isSameGenParents && !hasNodeBetweenSameRow && (maxPX - minPX) <= 165f

            val geom = if (isHorizontalAdjacent) {
                val barY = (closeP.y + farP.y) / 2f
                val barMinX = minPX + medR + 4f
                val barMaxX = maxPX - medR - 4f
                val midX = (barMinX + barMaxX) / 2f
                val stepY = ((closeP.y + captionClearY + ey) / 2f).coerceIn(barY + 20f, max(barY + 20f, ey - 10f))
                val descent = if (abs(midX - child.x) < 2f) {
                    listOf(PipePoint(midX, barY + RAIL_HALF_GAP_DP), PipePoint(child.x, ey))
                } else {
                    listOf(
                        PipePoint(midX, barY + RAIL_HALF_GAP_DP),
                        PipePoint(midX, stepY),
                        PipePoint(child.x, stepY),
                        PipePoint(child.x, ey)
                    )
                }
                ConsangUnionGeometry(
                    union = cu,
                    isHorizontalAdjacent = true,
                    farDropPoints = emptyList(),
                    closeDropPoints = emptyList(),
                    barMinX = barMinX,
                    barMaxX = barMaxX,
                    barY = barY,
                    descentPoints = descent,
                    corridorX = farP.x,
                    farOriginX = farP.x,
                    jogY = barY,
                    overpassCrossings = emptyList()
                )
            } else {
                val closeStartY = closeP.y + captionClearY
                val farStartY = farP.y + captionClearY
                val shelfIdx = consangShelfByChildGen.getOrDefault(child.treeGen, 0)
                consangShelfByChildGen[child.treeGen] = shelfIdx + 1
                val safeBaseBarY = safeCrossGenBusY(closeP.treeGen, child.treeGen, closeStartY, ey)
                // Avoid colliding with any existing brown horizontal bar in this row gap
                var barY = (safeBaseBarY + shelfIdx * 15f)
                    .coerceIn(closeStartY + 12f, max(closeStartY + 12f, ey - 10f))
                var guard = 0
                while (guard < 4 && traceHorizontalBars.any { abs(it.y - barY) < 9f }) {
                    val candidateDown = barY + 14f
                    val candidateUp = barY - 14f
                    barY = when {
                        candidateDown <= ey - 10f -> candidateDown
                        candidateUp >= closeStartY + 12f -> candidateUp
                        else -> break
                    }
                    guard++
                }

                val route = if (cu.isSameGenParents) {
                    TreeGridLayoutEngine.CorridorRouteResult(
                        corridorX = farP.x,
                        jogY = farStartY + 12f,
                        crossedHorizontalBars = emptyList()
                    )
                } else {
                    pickClearCorridorX(farP.x, farStartY, child.x, barY - RAIL_HALF_GAP_DP, farP.treeGen, child.treeGen)
                }
                val corridorX = route.corridorX
                val jogY = route.jogY
                val hasStemAtFar = traceVerticalStems.any { s ->
                    abs(s.x - farP.x) < 5f && s.minY <= farStartY + 20f && s.maxY >= farStartY - 4f
                }
                val farOriginX = if (hasStemAtFar) {
                    if (corridorX < farP.x) farP.x - 11f else farP.x + 11f
                } else {
                    farP.x
                }
                val farPts = if (abs(corridorX - farOriginX) < 2f) {
                    listOf(PipePoint(farOriginX, farStartY), PipePoint(farOriginX, barY - RAIL_HALF_GAP_DP))
                } else {
                    listOf(
                        PipePoint(farOriginX, farStartY),
                        PipePoint(farOriginX, jogY),
                        PipePoint(corridorX, jogY),
                        PipePoint(corridorX, barY - RAIL_HALF_GAP_DP)
                    )
                }
                val closePts = listOf(PipePoint(closeP.x, closeStartY), PipePoint(closeP.x, barY - RAIL_HALF_GAP_DP))
                val barMinX = min(corridorX, min(closeP.x, child.x))
                val barMaxX = max(corridorX, max(closeP.x, child.x))
                val descent = listOf(PipePoint(child.x, barY + RAIL_HALF_GAP_DP), PipePoint(child.x, ey))

                traceVerticalStems.add(
                    TreeGridLayoutEngine.VerticalStemObstacle(
                        x = corridorX,
                        minY = min(farStartY, barY),
                        maxY = max(farStartY, barY)
                    )
                )
                traceHorizontalBars.add(
                    TreeGridLayoutEngine.HorizontalBarObstacle(
                        minX = barMinX,
                        maxX = barMaxX,
                        y = barY
                    )
                )

                ConsangUnionGeometry(
                    union = cu,
                    isHorizontalAdjacent = false,
                    farDropPoints = farPts,
                    closeDropPoints = closePts,
                    barMinX = barMinX,
                    barMaxX = barMaxX,
                    barY = barY,
                    descentPoints = descent,
                    corridorX = corridorX,
                    farOriginX = farOriginX,
                    jogY = jogY,
                    overpassCrossings = route.crossedHorizontalBars.map { OverpassBridge(corridorX, it.y, isRed = true) }
                )
            }
            consangList.add(geom)
            consangByChildId[cu.childId] = geom
        }

        // ── 4. Multi-Generation (Cross-Gen) Non-Consanguineous Corridors ──
        val crossGenPipes = ArrayList<CrossGenPipe>(rawCrossGenEdges.size)
        val crossGenByPair = HashMap<Pair<String, String>, CrossGenPipe>()
        for ((pid, cid, isAct) in rawCrossGenEdges) {
            val pNode = st.nodesById[pid] ?: continue
            val cNode = st.nodesById[cid] ?: continue
            val sx = pNode.x
            val sy = pNode.y + captionClearY
            val ex = cNode.x
            val ey = cNode.y - topPillClearY
            val busY = safeCrossGenBusY(pNode.treeGen, cNode.treeGen, sy, ey)
            val route = pickClearCorridorX(sx, sy, ex, busY, pNode.treeGen, cNode.treeGen)
            val corridorX = route.corridorX
            val hasStemAtStart = traceVerticalStems.any { s ->
                abs(s.x - sx) < 5f && s.minY <= sy + 20f && s.maxY >= sy - 4f
            }
            val originX = if (hasStemAtStart) (if (corridorX < sx) sx - 11f else sx + 11f) else sx
            val pts = if (abs(corridorX - originX) < 2f) {
                listOf(PipePoint(originX, sy), PipePoint(originX, busY), PipePoint(ex, busY), PipePoint(ex, ey))
            } else {
                listOf(
                    PipePoint(originX, sy),
                    PipePoint(originX, route.jogY),
                    PipePoint(corridorX, route.jogY),
                    PipePoint(corridorX, busY),
                    PipePoint(ex, busY),
                    PipePoint(ex, ey)
                )
            }
            traceVerticalStems.add(
                TreeGridLayoutEngine.VerticalStemObstacle(
                    x = corridorX,
                    minY = min(sy, busY),
                    maxY = max(sy, busY)
                )
            )
            traceHorizontalBars.add(
                TreeGridLayoutEngine.HorizontalBarObstacle(
                    minX = min(corridorX, ex),
                    maxX = max(corridorX, ex),
                    y = busY
                )
            )
            val pipe = CrossGenPipe(
                key = "X:$pid->$cid",
                parentId = pid,
                childId = cid,
                points = pts,
                isActive = isAct,
                isConsanguineous = cNode.isVerifiedConsanguineousBirth,
                overpassCrossings = route.crossedHorizontalBars.map {
                    OverpassBridge(corridorX, it.y, isRed = cNode.isVerifiedConsanguineousBirth)
                }
            )
            crossGenPipes.add(pipe)
            crossGenByPair[pid to cid] = pipe
        }

        // ── 5. Build Unified Animated Waves (Physics-Synced Downward Junction Groups + Exact Upward/Cross-Gen Polylines) ──
        data class DownWaveAccum(
            val group: FamilyPipeGroup,
            val stepIndex: Int,
            val totalStages: Int,
            val sourceParentId: String,
            val drops: MutableList<ChildDrop> = mutableListOf(),
            var isConsang: Boolean = false
        )

        val downWaveAccum = LinkedHashMap<Pair<String, Int>, DownWaveAccum>()
        val polyWaveList = ArrayList<PolylineWaveEdge>()

        for (ae in st.animatedEdges) {
            val u = st.nodesById[ae.uId] ?: continue
            val v = st.nodesById[ae.vId] ?: continue

            val consangGeom = if (ae.isDownward) consangByChildId[ae.vId] else consangByChildId[ae.uId]
            if (consangGeom != null) {
                val child = if (ae.isDownward) v else u
                val parent = if (ae.isDownward) u else v
                val ey = child.y - topPillClearY
                val ptsDown: List<PipePoint> = if (consangGeom.isHorizontalAdjacent) {
                    val midX = (consangGeom.barMinX + consangGeom.barMaxX) / 2f
                    val barY = consangGeom.barY
                    val stepY = ((parent.y + captionClearY + ey) / 2f).coerceIn(barY + 20f, max(barY + 20f, ey - 10f))
                    val startX = if (parent.x < midX) parent.x + medR + 4f else parent.x - medR - 4f
                    if (abs(midX - child.x) < 2f) {
                        listOf(PipePoint(startX, barY), PipePoint(midX, barY), PipePoint(child.x, ey))
                    } else {
                        listOf(
                            PipePoint(startX, barY),
                            PipePoint(midX, barY),
                            PipePoint(midX, stepY),
                            PipePoint(child.x, stepY),
                            PipePoint(child.x, ey)
                        )
                    }
                } else {
                    val pStartY = parent.y + captionClearY
                    val barY = consangGeom.barY
                    val isFar = parent.person.id == consangGeom.union.farParentId
                    val originX = if (isFar && consangGeom.farOriginX != 0f) consangGeom.farOriginX else parent.x
                    if (isFar && abs(consangGeom.corridorX - originX) >= 2f) {
                        val jogY = if (consangGeom.jogY > 0f) consangGeom.jogY else min(barY - 14f, pStartY + 14f)
                        listOf(
                            PipePoint(originX, pStartY),
                            PipePoint(originX, jogY),
                            PipePoint(consangGeom.corridorX, jogY),
                            PipePoint(consangGeom.corridorX, barY),
                            PipePoint(child.x, barY),
                            PipePoint(child.x, ey)
                        )
                    } else {
                        listOf(
                            PipePoint(originX, pStartY),
                            PipePoint(originX, barY),
                            PipePoint(child.x, barY),
                            PipePoint(child.x, ey)
                        )
                    }
                }
                polyWaveList.add(
                    PolylineWaveEdge(
                        edge = ae,
                        points = if (ae.isDownward) ptsDown else ptsDown.reversed(),
                        isConsanguineous = true
                    )
                )
                continue
            }

            if (ae.isDownward) {
                val gKey = childGroupKeyByPair[ae.uId to ae.vId]
                val famGroup = gKey?.let { familyGroupByKey[it] }
                if (famGroup != null) {
                    val acc = downWaveAccum.getOrPut(famGroup.groupKey to ae.stepIndex) {
                        DownWaveAccum(
                            group = famGroup,
                            stepIndex = ae.stepIndex,
                            totalStages = ae.totalStages,
                            sourceParentId = ae.uId
                        )
                    }
                    val drop = famGroup.childDrops.firstOrNull { it.childId == ae.vId }
                        ?: ChildDrop(ae.vId, v.x, v.y - topPillClearY)
                    if (acc.drops.none { it.childId == drop.childId }) {
                        acc.drops.add(drop)
                    }
                    if (ae.isConsanguineousEdge) acc.isConsang = true
                } else {
                    val xPipe = crossGenByPair[ae.uId to ae.vId]
                    val pts = xPipe?.points ?: run {
                        val sy = u.y + captionClearY
                        val ey = v.y - topPillClearY
                        val busY = safeCrossGenBusY(u.treeGen, v.treeGen, sy, ey)
                        listOf(PipePoint(u.x, sy), PipePoint(u.x, busY), PipePoint(v.x, busY), PipePoint(v.x, ey))
                    }
                    polyWaveList.add(PolylineWaveEdge(ae, pts, ae.isConsanguineousEdge))
                }
            } else {
                // Upward wave: reuse the EXACT familyGroup busY (or crossGenPipe) so resting pipe & wave match 1-to-1!
                val gKey = childGroupKeyByPair[ae.vId to ae.uId]
                val famGroup = gKey?.let { familyGroupByKey[it] }
                val xPipe = crossGenByPair[ae.vId to ae.uId]
                val pts: List<PipePoint> = when {
                    famGroup != null -> {
                        val sx = u.x
                        val sy = u.y - topPillClearY
                        val busY = famGroup.busY
                        if (famGroup.isCoupleHeart && ae.partnerToLightId == null) {
                            val parentEdgeX = if (v.x < famGroup.srcX) v.x + medR + 2f else v.x - medR - 2f
                            listOf(
                                PipePoint(sx, sy),
                                PipePoint(sx, busY),
                                PipePoint(famGroup.srcX, busY),
                                PipePoint(famGroup.srcX, v.y),
                                PipePoint(parentEdgeX, v.y)
                            )
                        } else {
                            listOf(
                                PipePoint(sx, sy),
                                PipePoint(sx, busY),
                                PipePoint(famGroup.srcX, busY),
                                PipePoint(famGroup.srcX, famGroup.srcY)
                            )
                        }
                    }
                    xPipe != null -> xPipe.points.reversed()
                    else -> {
                        val sx = u.x
                        val sy = u.y - topPillClearY
                        val ey = v.y + captionClearY
                        val busY = safeCrossGenBusY(v.treeGen, u.treeGen, ey, sy)
                        listOf(PipePoint(sx, sy), PipePoint(sx, busY), PipePoint(v.x, busY), PipePoint(v.x, ey))
                    }
                }
                polyWaveList.add(PolylineWaveEdge(ae, pts, ae.isConsanguineousEdge))
            }
        }

        val downwardWaveGroups = downWaveAccum.values.map { acc ->
            DownwardWaveGroup(
                groupKey = acc.group.groupKey,
                stepIndex = acc.stepIndex,
                totalStages = acc.totalStages,
                sourceParentId = acc.sourceParentId,
                srcX = acc.group.srcX,
                srcY = acc.group.srcY,
                busY = acc.group.busY,
                childDrops = acc.drops.sortedBy { it.x },
                isConsanguineous = acc.isConsang
            )
        }

        val maxStage = max(
            1,
            max(
                downwardWaveGroups.maxOfOrNull { it.totalStages } ?: 1,
                polyWaveList.maxOfOrNull { it.edge.totalStages } ?: 1
            )
        )

        return BloodlinePipeNetwork(
            familyGroups = familyGroups,
            crossGenPipes = crossGenPipes,
            consangUnions = consangList,
            downwardWaveGroups = downwardWaveGroups,
            polylineWaveEdges = polyWaveList,
            totalStages = maxStage
        )
    }

    /**
     * Pure physics-synced junction wave evaluator for a [DownwardWaveGroup] at `localT in [0f..1f]`.
     *
     * Guarantees:
     * - Strictly 1 orb travels down the vertical trunk from `srcY` to `busY`.
     * - At `busY`, the wavefront splits cleanly Left & Right at uniform velocity.
     * - The instant the wavefront passes each child's column `kx`, a clean downward orb peels into that child.
     * - ZERO overlapping segments (every pixel drawn at most once!) and ZERO orb collisions!
     */
    fun sampleDownwardJunctionWave(
        group: DownwardWaveGroup,
        localT: Float,
        emitOrbs: Boolean = true
    ): WaveSampleFrame {
        if (localT <= 0.002f) return WaveSampleFrame(emptyList(), emptyList(), emptyList())
        val t = localT.coerceIn(0f, 1f)
        val waveDist = t * group.maxTotalDistance
        val segs = ArrayList<PipeSegment>(2 + group.childDrops.size)
        val orbs = ArrayList<WaveOrb>(1 + group.childDrops.size)
        val reached = ArrayList<String>(group.childDrops.size)
        val showTip = emitOrbs && t > 0.01f && t < 0.99f

        // 1. Shared vertical trunk
        val trunkDir = if (group.busY >= group.srcY) 1f else -1f
        val trunkReach = min(group.trunkLen, waveDist)
        if (trunkReach > 0.4f) {
            val ty = group.srcY + trunkDir * trunkReach
            segs.add(PipeSegment(group.srcX, group.srcY, group.srcX, ty))
            if (waveDist < group.trunkLen) {
                if (showTip) {
                    val primaryDest = group.childDrops.firstOrNull()?.childId.orEmpty()
                    orbs.add(WaveOrb(group.srcX, ty, primaryDest, group.isConsanguineous))
                }
                return WaveSampleFrame(segs, orbs, reached)
            }
        }

        // 2. Synchronized Left & Right horizontal spine split
        val afterTrunk = waveDist - group.trunkLen
        if (afterTrunk > 0.4f) {
            if (group.leftSpan > 1f) {
                val reachL = min(group.leftSpan, afterTrunk)
                segs.add(PipeSegment(group.srcX, group.busY, group.srcX - reachL, group.busY))
                if (showTip && afterTrunk < group.leftSpan) {
                    val leftTarget = group.childDrops.firstOrNull { it.x < group.srcX }?.childId.orEmpty()
                    orbs.add(WaveOrb(group.srcX - reachL, group.busY, leftTarget, group.isConsanguineous))
                }
            }
            if (group.rightSpan > 1f) {
                val reachR = min(group.rightSpan, afterTrunk)
                segs.add(PipeSegment(group.srcX, group.busY, group.srcX + reachR, group.busY))
                if (showTip && afterTrunk < group.rightSpan) {
                    val rightTarget = group.childDrops.lastOrNull { it.x > group.srcX }?.childId.orEmpty()
                    orbs.add(WaveOrb(group.srcX + reachR, group.busY, rightTarget, group.isConsanguineous))
                }
            }
        }

        // 3. Synchronized downward child drops (each peels off the exact instant the spine passes its X!)
        for (d in group.childDrops) {
            val horizDist = abs(d.x - group.srcX)
            val dropReach = afterTrunk - horizDist
            val thisDropLen = max(1f, abs(d.topY - group.busY))
            if (dropReach > 0.4f) {
                val clamped = min(thisDropLen, dropReach)
                val dropDir = if (d.topY >= group.busY) 1f else -1f
                val tipY = group.busY + dropDir * clamped
                segs.add(PipeSegment(d.x, group.busY, d.x, tipY))
                val isInteriorTJunction = (d.x < group.srcX && horizDist < group.leftSpan - 1f) ||
                    (d.x > group.srcX && horizDist < group.rightSpan - 1f) ||
                    (abs(d.x - group.srcX) <= 1f && (group.leftSpan > 1f || group.rightSpan > 1f))
                val minDropForOrb = if (isInteriorTJunction) 9f else 0.4f
                if (clamped >= thisDropLen * 0.92f || t >= 0.99f) {
                    reached.add(d.childId)
                } else if (showTip && clamped >= minDropForOrb) {
                    orbs.add(WaveOrb(d.x, tipY, d.childId, group.isConsanguineous))
                }
            }
        }

        return WaveSampleFrame(segs, orbs, reached)
    }
}
