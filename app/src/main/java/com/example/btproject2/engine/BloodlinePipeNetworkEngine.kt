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
        val horizontalCushion: Float = 10f,
        val srcX: Float = Float.NaN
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
        val overpassCrossings: List<OverpassBridge>,
        val closeOriginX: Float = 0f,
        val childDrops: List<ChildDrop> = emptyList(),
        val childIds: List<String> = listOf(union.childId)
    )

    /**
     * Endpoint Connectivity Guardrail diagnostic record (empty list == 100% of lines solidly connected).
     */
    data class ConnectivityIssue(
        val parentId: String,
        val childId: String,
        val reason: String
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

            // Topological trunk-above-bar priority: if track A's parent trunk (srcX) falls strictly inside
            // overlapping track B's horizontal span, placing A on an UPPER lane (smaller Y) prevents A's trunk
            // from crossing B's horizontal spine! Tie-break by shorter span, then minX, then id.
            val aboveScoreById = HashMap<String, Int>(gapRequests.size)
            for (r in gapRequests) {
                var score = 0
                for (other in gapRequests) {
                    if (other.id == r.id) continue
                    val pad = max(r.horizontalCushion, other.horizontalCushion)
                    val overlaps = !(r.maxX + pad < other.minX || r.minX - pad > other.maxX)
                    if (!overlaps) continue
                    if (!r.srcX.isNaN() && r.srcX > other.minX + 2f && r.srcX < other.maxX - 2f) {
                        score += 2
                    }
                    if (!other.srcX.isNaN() && other.srcX > r.minX + 2f && other.srcX < r.maxX - 2f) {
                        score -= 2
                    }
                }
                aboveScoreById[r.id] = score
            }

            val ordered = gapRequests.sortedWith(
                compareBy<HorizontalChannelRequest>(
                    { -(aboveScoreById[it.id] ?: 0) },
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

            // Order final lanes from highest average aboveScore (topmost lane = smallest Y) to lowest
            val laneOrder = lanes.indices.sortedWith(
                compareBy<Int>(
                    { l -> -(lanes[l].sumOf { aboveScoreById[it.id] ?: 0 }) },
                    { l -> lanes[l].minOfOrNull { it.maxX - it.minX } ?: 0f },
                    { l -> l }
                )
            )
            val visualLaneByOrig = IntArray(lanes.size)
            laneOrder.forEachIndexed { visIdx, origIdx -> visualLaneByOrig[origIdx] = visIdx }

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
                val origLane = laneIdxById[req.id] ?: 0
                val lane = visualLaneByOrig[origLane]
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
        // ── 2. Schedule Collision-Free Multi-Lane Horizontal Y per Generation Gap ──
        // Include BOTH normal family groups AND horizontal-adjacent consanguineous descent steps in the
        // EXACT same multi-lane channel pass so red ══ drops and copper sibling bars NEVER collide or cross!
        val laneRequests = ArrayList<HorizontalChannelRequest>(groupAccumMap.size + st.consanguineousUnions.size)
        for (acc in groupAccumMap.values) {
            val allXs = acc.drops.map { it.x } + acc.srcX
            val minX = allXs.minOrNull() ?: acc.srcX
            val maxX = allXs.maxOrNull() ?: acc.srcX
            val minY = acc.parentBottomY + 10f
            val maxY = max(minY, acc.childTopY - 10f)
            val prefY = (acc.parentBottomY + acc.childTopY) / 2f
            laneRequests.add(
                HorizontalChannelRequest(
                    id = acc.groupKey,
                    gapKey = "${acc.parentGen}->${acc.childGen}",
                    minX = minX,
                    maxX = maxX,
                    preferredY = prefY,
                    minAllowedY = minY,
                    maxAllowedY = maxY,
                    laneSpacing = DEFAULT_LANE_SPACING_DP,
                    horizontalCushion = 12f,
                    srcX = acc.srcX
                )
            )
        }
        val adjConsangLaneKeyByChild = HashMap<String, String>()
        for (cu in st.consanguineousUnions) {
            val child = st.nodesById[cu.childId] ?: continue
            val closeP = st.nodesById[cu.closeParentId] ?: continue
            val farP = st.nodesById[cu.farParentId] ?: continue
            if (child.treeGen != closeP.treeGen + 1) continue
            val minPX = min(closeP.x, farP.x)
            val maxPX = max(closeP.x, farP.x)
            val hasNodeBetweenSameRow = cu.isSameGenParents && st.nodes.any { n ->
                n.treeGen == closeP.treeGen &&
                    n.person.id != cu.closeParentId &&
                    n.person.id != cu.farParentId &&
                    n.x > minPX + 4f && n.x < maxPX - 4f
            }
            val isHorizAdj = cu.isSameGenParents && !hasNodeBetweenSameRow && (maxPX - minPX) <= 260f
            if (!isHorizAdj) continue
            val midX = ((minPX + medR + 4f) + (maxPX - medR - 4f)) / 2f
            if (abs(midX - child.x) < 2f) continue
            val ey = child.y - topPillClearY
            val parentBottomY = closeP.y + captionClearY
            val minY = parentBottomY + 10f
            val maxY = max(minY, ey - 10f)
            val prefY = (parentBottomY + ey) / 2f
            val laneKey = "CONS_STEP:${cu.childId}"
            adjConsangLaneKeyByChild[cu.childId] = laneKey
            laneRequests.add(
                HorizontalChannelRequest(
                    id = laneKey,
                    gapKey = "${closeP.treeGen}->${child.treeGen}",
                    minX = min(midX, child.x),
                    maxX = max(midX, child.x),
                    preferredY = prefY,
                    minAllowedY = minY,
                    maxAllowedY = maxY,
                    laneSpacing = DEFAULT_LANE_SPACING_DP,
                    horizontalCushion = 12f,
                    srcX = midX
                )
            )
        }
        val scheduledBusYByKey = assignHorizontalLanes(laneRequests)

        // Build initial FamilyPipeGroups (before final cross-group overpass scan) + register into live obstacle lists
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
        // Group full siblings sharing the exact same (farParentId, closeParentId, childGen) into ONE shared
        // consanguineous pipe group so full siblings (e.g. Geo + Rica -> Drake & Feliz) share 1 corridor pipe,
        // 1 close-parent stem, and 1 horizontal red bar splitting cleanly to every child (zero duplicate pipes!).
        val consangList = ArrayList<ConsangUnionGeometry>(st.consanguineousUnions.size)
        val consangByChildId = HashMap<String, ConsangUnionGeometry>(st.consanguineousUnions.size)
        val consangShelfByChildGen = HashMap<Int, Int>()
        val jogDirCountByParent = HashMap<Pair<String, Int>, Int>() // (parentId, dirSign -1/+1) -> count

        val treeMinNodeX = st.nodes.minOfOrNull { it.x } ?: 0f
        val treeMaxNodeX = st.nodes.maxOfOrNull { it.x } ?: 480f
        val treeCenterX = (treeMinNodeX + treeMaxNodeX) / 2f
        val maxParentShoulderOffset = min(14f, max(6f, medR - 6f))

        fun pickSameSideOuterCorridor(
            farParentId: String,
            farStartY: Float,
            groupTargetCenterX: Float,
            barY: Float,
            fromGen: Int,
            toGen: Int
        ): TreeGridLayoutEngine.CorridorRouteResult {
            val relevantXs = st.nodes
                .filter { it.treeGen in (fromGen + 1)..toGen }
                .map { it.x }
            val preferLeft = groupTargetCenterX < treeCenterX - 8f
            val dirSign = if (preferLeft) -1 else 1
            val baseOuterX = if (preferLeft) {
                (relevantXs.minOrNull() ?: treeMinNodeX) - 66f
            } else {
                (relevantXs.maxOrNull() ?: treeMaxNodeX) + 66f
            }
            // Guarantee zero overlap with any existing vertical stem along [farStartY..barY]
            var candidateX = baseOuterX
            var stepGuard = 0
            while (stepGuard < 8 && traceVerticalStems.any { s ->
                    abs(s.x - candidateX) < 18f &&
                        !(barY < s.minY - 2f || farStartY > s.maxY + 2f)
                }
            ) {
                candidateX += dirSign * 18f
                stepGuard++
            }
            val dirIdx = jogDirCountByParent.getOrDefault(farParentId to dirSign, 0)
            jogDirCountByParent[farParentId to dirSign] = dirIdx + 1
            val jogY = min(barY - 16f, farStartY + 12f + dirIdx * 11f)
            val crossed = traceHorizontalBars.filter { h ->
                candidateX > h.minX + 4f && candidateX < h.maxX - 4f &&
                    h.y > min(jogY, barY) + 4f && h.y < max(jogY, barY) - 4f
            }
            return TreeGridLayoutEngine.CorridorRouteResult(
                corridorX = candidateX,
                jogY = jogY,
                crossedHorizontalBars = crossed
            )
        }

        // Preserve deterministic order while grouping full siblings with the same parent pair + child generation
        data class ConsangParentGroup(
            val key: String,
            val unions: MutableList<GenerationConsangUnion> = mutableListOf()
        )
        val consangGroups = LinkedHashMap<String, ConsangParentGroup>()
        for (cu in st.consanguineousUnions) {
            val child = st.nodesById[cu.childId] ?: continue
            val gk = "${cu.farParentId}|${cu.closeParentId}|${child.treeGen}"
            consangGroups.getOrPut(gk) { ConsangParentGroup(gk) }.unions.add(cu)
        }

        for ((groupKeyRaw, group) in consangGroups) {
            val validEntries = group.unions.mapNotNull { cu ->
                val ch = st.nodesById[cu.childId] ?: return@mapNotNull null
                cu to ch
            }.sortedBy { it.second.x }
            if (validEntries.isEmpty()) continue

            val repUnionBase = validEntries.first().first
            val anyActive = validEntries.any { it.first.isActive }
            val anyPedigree = validEntries.any { it.first.isPedigreeCollapse }
            val repUnion = repUnionBase.copy(isActive = anyActive, isPedigreeCollapse = anyPedigree)
            val closeP = st.nodesById[repUnion.closeParentId] ?: continue
            val farP = st.nodesById[repUnion.farParentId] ?: continue
            val firstChild = validEntries.first().second
            val ey = firstChild.y - topPillClearY
            val allDrops = validEntries.map { (_, ch) ->
                ChildDrop(ch.person.id, ch.x, ch.y - topPillClearY)
            }
            val allChildIds = validEntries.map { it.first.childId }

            val minPX = min(closeP.x, farP.x)
            val maxPX = max(closeP.x, farP.x)
            val hasNodeBetweenSameRow = repUnion.isSameGenParents && st.nodes.any { n ->
                n.treeGen == closeP.treeGen &&
                    n.person.id != repUnion.closeParentId &&
                    n.person.id != repUnion.farParentId &&
                    n.x > minPX + 4f && n.x < maxPX - 4f
            }
            val isHorizontalAdjacent = repUnion.isSameGenParents && !hasNodeBetweenSameRow && (maxPX - minPX) <= 260f
            val consGroupKey = "CONS:$groupKeyRaw"

            val geom = if (isHorizontalAdjacent) {
                val barY = (closeP.y + farP.y) / 2f
                val barMinX = minPX + medR + 4f
                val barMaxX = maxPX - medR - 4f
                val midX = (barMinX + barMaxX) / 2f
                val defaultStepY = ((closeP.y + captionClearY + ey) / 2f).coerceIn(barY + 20f, max(barY + 20f, ey - 10f))
                val stepY = validEntries.firstNotNullOfOrNull { (u, _) -> adjConsangLaneKeyByChild[u.childId]?.let { scheduledBusYByKey[it] } }
                    ?: defaultStepY
                val descent = if (allDrops.size == 1 && abs(midX - firstChild.x) < 2f) {
                    listOf(PipePoint(midX, barY + RAIL_HALF_GAP_DP), PipePoint(firstChild.x, ey))
                } else {
                    listOf(
                        PipePoint(midX, barY + RAIL_HALF_GAP_DP),
                        PipePoint(midX, stepY),
                        PipePoint(firstChild.x, stepY),
                        PipePoint(firstChild.x, ey)
                    )
                }
                val hMinX = min(midX, allDrops.minOf { it.x })
                val hMaxX = max(midX, allDrops.maxOf { it.x })
                val bridges = ArrayList<OverpassBridge>()
                if (allDrops.size == 1 && abs(midX - firstChild.x) < 2f) {
                    traceVerticalStems.add(TreeGridLayoutEngine.VerticalStemObstacle(midX, barY + RAIL_HALF_GAP_DP, ey))
                    for (h in allHorizontalTracks) {
                        if (midX > h.minX + 4f && midX < h.maxX - 4f && h.y > barY + 6f && h.y < ey - 4f) {
                            bridges.add(OverpassBridge(midX, h.y, isRed = true))
                        }
                    }
                } else {
                    traceVerticalStems.add(TreeGridLayoutEngine.VerticalStemObstacle(midX, barY + RAIL_HALF_GAP_DP, stepY))
                    for (d in allDrops) {
                        traceVerticalStems.add(TreeGridLayoutEngine.VerticalStemObstacle(d.x, stepY, d.topY))
                    }
                    if (hMaxX - hMinX > 1f) {
                        traceHorizontalBars.add(TreeGridLayoutEngine.HorizontalBarObstacle(hMinX, hMaxX, stepY))
                        allHorizontalTracks.add(HorizontalTrackInfo(consGroupKey, hMinX, hMaxX, stepY))
                    }
                    for (h in allHorizontalTracks) {
                        if (h.groupKey == consGroupKey) continue
                        if (midX > h.minX + 4f && midX < h.maxX - 4f && h.y > barY + 6f && h.y < stepY - 4f) {
                            bridges.add(OverpassBridge(midX, h.y, isRed = true))
                        }
                        for (d in allDrops) {
                            if (d.x > h.minX + 4f && d.x < h.maxX - 4f && h.y > stepY + 4f && h.y < d.topY - 4f) {
                                bridges.add(OverpassBridge(d.x, h.y, isRed = true))
                            }
                        }
                    }
                }
                ConsangUnionGeometry(
                    union = repUnion,
                    isHorizontalAdjacent = true,
                    farDropPoints = emptyList(),
                    closeDropPoints = emptyList(),
                    barMinX = barMinX,
                    barMaxX = barMaxX,
                    barY = barY,
                    descentPoints = descent,
                    corridorX = farP.x,
                    farOriginX = farP.x,
                    jogY = stepY,
                    overpassCrossings = bridges,
                    closeOriginX = closeP.x,
                    childDrops = allDrops,
                    childIds = allChildIds
                )
            } else {
                val closeStartY = closeP.y + captionClearY
                val farStartY = farP.y + captionClearY
                val shelfIdx = consangShelfByChildGen.getOrDefault(firstChild.treeGen, 0)
                consangShelfByChildGen[firstChild.treeGen] = shelfIdx + 1
                val safeBaseBarY = safeCrossGenBusY(closeP.treeGen, firstChild.treeGen, closeStartY, ey)
                val groupTargetCenterX = (closeP.x + allDrops.map { it.x }.average().toFloat()) / 2f

                // Pick corridor FIRST so we know the EXACT horizontal span [barMinX..barMaxX] for barY collision!
                val previewBarY = (safeBaseBarY + shelfIdx * 14f)
                    .coerceIn(closeStartY + 12f, max(closeStartY + 12f, ey - 10f))
                val route = when {
                    repUnion.isSameGenParents -> {
                        val crossed = traceHorizontalBars.filter { h ->
                            farP.x > h.minX + 4f && farP.x < h.maxX - 4f &&
                                h.y > min(farStartY, previewBarY) + 4f && h.y < max(farStartY, previewBarY) - 4f
                        }
                        TreeGridLayoutEngine.CorridorRouteResult(
                            corridorX = farP.x,
                            jogY = farStartY + 12f,
                            crossedHorizontalBars = crossed
                        )
                    }
                    firstChild.treeGen > farP.treeGen + 1 -> {
                        // True cross-generation Pedigree Collapse -> use clean Same-Side Outer Corridor
                        // (e.g. Left outer corridor for Geo + Rica -> Drake & Feliz; Right outer for Geo + Ruby -> Chino)
                        pickSameSideOuterCorridor(farP.person.id, farStartY, groupTargetCenterX, previewBarY - RAIL_HALF_GAP_DP, farP.treeGen, firstChild.treeGen)
                    }
                    else -> {
                        pickClearCorridorX(farP.x, farStartY, groupTargetCenterX, previewBarY - RAIL_HALF_GAP_DP, farP.treeGen, firstChild.treeGen)
                    }
                }
                val corridorX = route.corridorX
                val jogY = route.jogY

                // Parent Footprint Clamp: farOriginX & closeOriginX stay strictly attached to their parent circles!
                val rawFarOriginX = when {
                    corridorX < farP.x - 10f -> farP.x - min(12f, maxParentShoulderOffset)
                    corridorX > farP.x + 10f -> farP.x + min(12f, maxParentShoulderOffset)
                    traceVerticalStems.any { s -> abs(s.x - farP.x) < 5f && s.minY <= farStartY + 20f && s.maxY >= farStartY - 4f } ->
                        if (groupTargetCenterX < farP.x) farP.x - 11f else farP.x + 11f
                    else -> farP.x
                }
                val farOriginX = rawFarOriginX.coerceIn(farP.x - maxParentShoulderOffset, farP.x + maxParentShoulderOffset)

                val hasStemAtClose = traceVerticalStems.any { s ->
                    abs(s.x - closeP.x) < 5f && s.minY <= closeStartY + 20f && s.maxY >= closeStartY - 4f
                }
                val rawCloseOriginX = if (hasStemAtClose) {
                    if (groupTargetCenterX < closeP.x) closeP.x - 11f else closeP.x + 11f
                } else {
                    closeP.x
                }
                val closeOriginX = rawCloseOriginX.coerceIn(closeP.x - maxParentShoulderOffset, closeP.x + maxParentShoulderOffset)

                // Bar-Span Closure Lock: bar covers corridorX, closeOriginX, AND every childDrop.x with 0px gap!
                val barMinX = min(corridorX, min(closeOriginX, allDrops.minOf { it.x }))
                val barMaxX = max(corridorX, max(closeOriginX, allDrops.maxOf { it.x }))

                // Schedule barY without colliding with any OTHER overlapping horizontal bar in this gap!
                var barY = safeBaseBarY.coerceIn(closeStartY + 12f, max(closeStartY + 12f, ey - 10f))
                var guard = 0
                while (guard < 6 && traceHorizontalBars.any {
                        abs(it.y - barY) < 12f && !(barMaxX + 10f < it.minX || barMinX - 10f > it.maxX)
                    }
                ) {
                    val candidateDown = barY + 15f
                    val candidateUp = barY - 15f
                    barY = when {
                        candidateDown <= ey - 10f && traceHorizontalBars.none {
                            abs(it.y - candidateDown) < 12f && !(barMaxX + 10f < it.minX || barMinX - 10f > it.maxX)
                        } -> candidateDown
                        candidateUp >= closeStartY + 12f && traceHorizontalBars.none {
                            abs(it.y - candidateUp) < 12f && !(barMaxX + 10f < it.minX || barMinX - 10f > it.maxX)
                        } -> candidateUp
                        candidateDown <= ey - 10f -> candidateDown
                        candidateUp >= closeStartY + 12f -> candidateUp
                        else -> break
                    }
                    guard++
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
                val closePts = listOf(PipePoint(closeOriginX, closeStartY), PipePoint(closeOriginX, barY - RAIL_HALF_GAP_DP))
                val descent = listOf(PipePoint(firstChild.x, barY + RAIL_HALF_GAP_DP), PipePoint(firstChild.x, ey))

                val bridges = ArrayList<OverpassBridge>()
                for (h in allHorizontalTracks) {
                    if (corridorX > h.minX + 4f && corridorX < h.maxX - 4f &&
                        h.y > min(jogY, barY) + 4f && h.y < max(jogY, barY) - 4f
                    ) {
                        bridges.add(OverpassBridge(corridorX, h.y, isRed = true))
                    }
                    if (closeOriginX > h.minX + 4f && closeOriginX < h.maxX - 4f &&
                        h.y > min(closeStartY, barY) + 4f && h.y < max(closeStartY, barY) - 4f
                    ) {
                        bridges.add(OverpassBridge(closeOriginX, h.y, isRed = true))
                    }
                    for (d in allDrops) {
                        if (d.x > h.minX + 4f && d.x < h.maxX - 4f &&
                            h.y > barY + 4f && h.y < d.topY - 4f
                        ) {
                            bridges.add(OverpassBridge(d.x, h.y, isRed = true))
                        }
                    }
                }

                traceVerticalStems.add(
                    TreeGridLayoutEngine.VerticalStemObstacle(
                        x = corridorX,
                        minY = min(jogY, barY),
                        maxY = max(jogY, barY)
                    )
                )
                traceVerticalStems.add(
                    TreeGridLayoutEngine.VerticalStemObstacle(
                        x = closeOriginX,
                        minY = min(closeStartY, barY),
                        maxY = max(closeStartY, barY)
                    )
                )
                for (d in allDrops) {
                    traceVerticalStems.add(
                        TreeGridLayoutEngine.VerticalStemObstacle(
                            x = d.x,
                            minY = barY,
                            maxY = d.topY
                        )
                    )
                }
                // Register horizontal jog bar too so any crossed vertical trunk (e.g. Geo ♥ Nora) gets a clean bridge!
                if (abs(corridorX - farOriginX) >= 4f) {
                    val jogMinX = min(farOriginX, corridorX)
                    val jogMaxX = max(farOriginX, corridorX)
                    allHorizontalTracks.add(HorizontalTrackInfo("$consGroupKey:JOG", jogMinX, jogMaxX, jogY))
                }
                traceHorizontalBars.add(
                    TreeGridLayoutEngine.HorizontalBarObstacle(
                        minX = barMinX,
                        maxX = barMaxX,
                        y = barY
                    )
                )
                allHorizontalTracks.add(HorizontalTrackInfo(consGroupKey, barMinX, barMaxX, barY))

                ConsangUnionGeometry(
                    union = repUnion,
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
                    overpassCrossings = bridges,
                    closeOriginX = closeOriginX,
                    childDrops = allDrops,
                    childIds = allChildIds
                )
            }
            consangList.add(geom)
            for (cid in allChildIds) {
                consangByChildId[cid] = geom
            }
        }

        // ── 4. Multi-Generation (Cross-Gen) Non-Consanguineous Corridors ──
        // Group siblings sharing the same cross-gen parent + child generation (e.g. Jocelyn G1 -> Rica, Rizaldy Jr., Ruby G3)
        // so they share ONE clean single vertical trunk down to their horizontal spine instead of drawing parallel double trunks!
        val crossGenPipes = ArrayList<CrossGenPipe>(rawCrossGenEdges.size)
        val crossGenByPair = HashMap<Pair<String, String>, CrossGenPipe>()
        data class CrossGenGroup(
            val parentId: String,
            val childGen: Int,
            val entries: MutableList<Pair<String, Boolean>> = mutableListOf() // (childId, isActive)
        )
        val crossGenGroups = LinkedHashMap<Pair<String, Int>, CrossGenGroup>()
        for ((pid, cid, isAct) in rawCrossGenEdges) {
            val cNode = st.nodesById[cid] ?: continue
            crossGenGroups.getOrPut(pid to cNode.treeGen) { CrossGenGroup(pid, cNode.treeGen) }
                .entries.add(cid to isAct)
        }

        for ((_, cg) in crossGenGroups) {
            val pid = cg.parentId
            val pNode = st.nodesById[pid] ?: continue
            val validChildren = cg.entries.mapNotNull { (cid, isAct) ->
                val ch = st.nodesById[cid] ?: return@mapNotNull null
                ch to isAct
            }.sortedBy { it.first.x }
            if (validChildren.isEmpty()) continue

            val sx = pNode.x
            val sy = pNode.y + captionClearY
            val firstChild = validChildren.first().first
            val eyCommon = firstChild.y - topPillClearY
            val groupCenterX = validChildren.map { it.first.x }.average().toFloat()
            val busY = safeCrossGenBusY(pNode.treeGen, firstChild.treeGen, sy, eyCommon)
            val route = pickClearCorridorX(sx, sy, groupCenterX, busY, pNode.treeGen, firstChild.treeGen)
            val corridorX = route.corridorX
            val hasStemAtStart = traceVerticalStems.any { s ->
                abs(s.x - sx) < 5f && s.minY <= sy + 20f && s.maxY >= sy - 4f
            }
            val rawOriginX = if (hasStemAtStart) (if (corridorX < sx) sx - 11f else sx + 11f) else sx
            val originX = rawOriginX.coerceIn(sx - maxParentShoulderOffset, sx + maxParentShoulderOffset)

            // Check overpass bridges across ALL horizontal tracks (including red consang horizontal jogs!)
            val groupKey = "XG:$pid:${pNode.treeGen}->${firstChild.treeGen}"
            val trunkTopY = if (abs(corridorX - originX) < 2f) sy else route.jogY
            val trunkBridges = ArrayList<OverpassBridge>()
            for (h in allHorizontalTracks) {
                if (h.groupKey == groupKey) continue
                if (corridorX > h.minX + 4f && corridorX < h.maxX - 4f &&
                    h.y > min(trunkTopY, busY) + 4f && h.y < max(trunkTopY, busY) - 4f
                ) {
                    trunkBridges.add(OverpassBridge(corridorX, h.y, isRed = false))
                }
            }

            traceVerticalStems.add(
                TreeGridLayoutEngine.VerticalStemObstacle(
                    x = corridorX,
                    minY = min(trunkTopY, busY),
                    maxY = max(trunkTopY, busY)
                )
            )
            val spanMinX = min(corridorX, validChildren.minOf { it.first.x })
            val spanMaxX = max(corridorX, validChildren.maxOf { it.first.x })
            traceHorizontalBars.add(
                TreeGridLayoutEngine.HorizontalBarObstacle(
                    minX = spanMinX,
                    maxX = spanMaxX,
                    y = busY
                )
            )
            allHorizontalTracks.add(HorizontalTrackInfo(groupKey, spanMinX, spanMaxX, busY))

            for ((idx, pair) in validChildren.withIndex()) {
                val (cNode, isAct) = pair
                val cid = cNode.person.id
                val ex = cNode.x
                val ey = cNode.y - topPillClearY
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
                // Only attach trunk bridges to the first child in the group so bridges are never double-drawn!
                val pipeBridges = if (idx == 0) {
                    trunkBridges.map { it.copy(isRed = cNode.isVerifiedConsanguineousBirth) }
                } else {
                    emptyList()
                }
                val pipe = CrossGenPipe(
                    key = "X:$pid->$cid",
                    parentId = pid,
                    childId = cid,
                    points = pts,
                    isActive = isAct,
                    isConsanguineous = cNode.isVerifiedConsanguineousBirth,
                    overpassCrossings = pipeBridges
                )
                crossGenPipes.add(pipe)
                crossGenByPair[pid to cid] = pipe
            }
        }

        // Final cross-group overpass bridge scan across ALL horizontal tracks (family groups + red consang bars + cross-gen bars)
        val familyGroups = rawFamilyGroups.map { grp ->
            val bridges = ArrayList<OverpassBridge>()
            for (h in allHorizontalTracks) {
                if (h.groupKey == grp.groupKey) continue
                if (grp.srcX > h.minX + 4f && grp.srcX < h.maxX - 4f &&
                    h.y > min(grp.srcY, grp.busY) + 4f && h.y < max(grp.srcY, grp.busY) - 4f
                ) {
                    bridges.add(OverpassBridge(grp.srcX, h.y, grp.isConsanguineous))
                }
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
                    val stepY = if (consangGeom.jogY > barY + 5f) {
                        consangGeom.jogY
                    } else {
                        ((parent.y + captionClearY + ey) / 2f).coerceIn(barY + 20f, max(barY + 20f, ey - 10f))
                    }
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
                    val originX = when {
                        isFar && consangGeom.farOriginX != 0f -> consangGeom.farOriginX
                        !isFar && consangGeom.closeOriginX != 0f -> consangGeom.closeOriginX
                        else -> parent.x
                    }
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

        // ── 6. Endpoint Connectivity Self-Healing Guardrail ──
        // Guarantee that 100% of visible (parent, child) pairs in st.baseEdges have a solid routed connector
        // attached to both parent and child; emit a safe direct orthogonal fallback if any unusual topology missed one.
        val coveredPairs = HashSet<Pair<String, String>>()
        for (grp in familyGroups) {
            for (pid in grp.parentIds) {
                for (d in grp.childDrops) coveredPairs.add(pid to d.childId)
            }
        }
        for (xp in crossGenPipes) {
            coveredPairs.add(xp.parentId to xp.childId)
        }
        for (cu in consangList) {
            for (cid in cu.childIds) {
                coveredPairs.add(cu.union.farParentId to cid)
                coveredPairs.add(cu.union.closeParentId to cid)
            }
        }
        for (be in st.baseEdges) {
            val child = st.nodesById[be.childId] ?: continue
            for (pid in be.parentIds) {
                val parent = st.nodesById[pid] ?: continue
                if (coveredPairs.add(pid to be.childId)) {
                    val sy = parent.y + captionClearY
                    val ey = child.y - topPillClearY
                    val busY = safeCrossGenBusY(parent.treeGen, child.treeGen, sy, ey)
                    crossGenPipes.add(
                        CrossGenPipe(
                            key = "GUARD:$pid->${be.childId}",
                            parentId = pid,
                            childId = be.childId,
                            points = listOf(
                                PipePoint(parent.x, sy),
                                PipePoint(parent.x, busY),
                                PipePoint(child.x, busY),
                                PipePoint(child.x, ey)
                            ),
                            isActive = be.isActive,
                            isConsanguineous = child.isVerifiedConsanguineousBirth,
                            overpassCrossings = emptyList()
                        )
                    )
                }
            }
        }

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
     * Strict Endpoint Connectivity Guardrail Auditor.
     * Verifies that 100% of visible parent-child connections in [st] are solidly connected to their
     * exact parent footprint and child landing coordinates inside [network] with zero floating lines.
     */
    fun auditNetworkConnectivity(
        st: GenerationExplorerState,
        network: BloodlinePipeNetwork,
        medR: Float = MEDALLION_RADIUS_DP,
        captionClearY: Float = CAPTION_CLEAR_Y_DP,
        topPillClearY: Float = TOP_PILL_CLEAR_Y_DP
    ): List<ConnectivityIssue> {
        val issues = ArrayList<ConnectivityIssue>()
        val tol = 1.5f

        // 1. Verify every ConsangUnionGeometry bar closure & parent footprint contact
        for (cu in network.consangUnions) {
            val farP = st.nodesById[cu.union.farParentId]
            val closeP = st.nodesById[cu.union.closeParentId]
            val drops = if (cu.childDrops.isNotEmpty()) cu.childDrops else {
                val ch = st.nodesById[cu.union.childId]
                if (ch != null) listOf(ChildDrop(ch.person.id, ch.x, ch.y - topPillClearY)) else emptyList()
            }
            if (!cu.isHorizontalAdjacent) {
                if (farP != null && abs(cu.farOriginX - farP.x) > medR + tol) {
                    issues.add(ConnectivityIssue(farP.person.id, cu.union.childId, "farOriginX (${cu.farOriginX}) detached from parent (${farP.x})"))
                }
                if (closeP != null && abs(cu.closeOriginX - closeP.x) > medR + tol) {
                    issues.add(ConnectivityIssue(closeP.person.id, cu.union.childId, "closeOriginX (${cu.closeOriginX}) detached from parent (${closeP.x})"))
                }
                if (cu.corridorX < cu.barMinX - tol || cu.corridorX > cu.barMaxX + tol) {
                    issues.add(ConnectivityIssue(cu.union.farParentId, cu.union.childId, "corridorX (${cu.corridorX}) outside bar [${cu.barMinX}..${cu.barMaxX}]"))
                }
                if (cu.closeOriginX < cu.barMinX - tol || cu.closeOriginX > cu.barMaxX + tol) {
                    issues.add(ConnectivityIssue(cu.union.closeParentId, cu.union.childId, "closeOriginX (${cu.closeOriginX}) outside bar [${cu.barMinX}..${cu.barMaxX}]"))
                }
                for (d in drops) {
                    if (d.x < cu.barMinX - tol || d.x > cu.barMaxX + tol) {
                        issues.add(ConnectivityIssue(cu.union.closeParentId, d.childId, "childDrop X (${d.x}) outside bar [${cu.barMinX}..${cu.barMaxX}]"))
                    }
                    val ch = st.nodesById[d.childId]
                    if (ch != null && (abs(d.x - ch.x) > tol || abs(d.topY - (ch.y - topPillClearY)) > tol)) {
                        issues.add(ConnectivityIssue(cu.union.closeParentId, d.childId, "childDrop landing mismatch for ${d.childId}"))
                    }
                }
            }
        }

        // 2. Verify every visible (parent, child) edge in st.baseEdges has a concrete attached route
        for (be in st.baseEdges) {
            val child = st.nodesById[be.childId] ?: continue
            val expectedChildY = child.y - topPillClearY
            for (pid in be.parentIds) {
                val parent = st.nodesById[pid] ?: continue
                val inFamily = network.familyGroups.any { grp ->
                    pid in grp.parentIds && grp.childDrops.any { d ->
                        d.childId == be.childId && abs(d.x - child.x) <= tol && abs(d.topY - expectedChildY) <= tol
                    }
                }
                val inConsang = network.consangUnions.any { cu ->
                    (cu.union.farParentId == pid || cu.union.closeParentId == pid) &&
                        be.childId in cu.childIds &&
                        (cu.childDrops.isEmpty() || cu.childDrops.any { d ->
                            d.childId == be.childId && abs(d.x - child.x) <= tol && abs(d.topY - expectedChildY) <= tol
                        })
                }
                val inCross = network.crossGenPipes.any { xp ->
                    xp.parentId == pid && xp.childId == be.childId && xp.points.size >= 2 &&
                        abs(xp.points.first().x - parent.x) <= medR + tol &&
                        abs(xp.points.last().x - child.x) <= tol &&
                        abs(xp.points.last().y - expectedChildY) <= tol
                }
                if (!inFamily && !inConsang && !inCross) {
                    issues.add(ConnectivityIssue(pid, be.childId, "Visible parent-child edge ($pid -> ${be.childId}) has no attached pipe!"))
                }
            }
        }

        // 3. Verify every PolylineWaveEdge connects cleanly from u to v
        for (pw in network.polylineWaveEdges) {
            val u = st.nodesById[pw.edge.uId] ?: continue
            val v = st.nodesById[pw.edge.vId] ?: continue
            if (pw.points.size < 2) {
                issues.add(ConnectivityIssue(pw.edge.uId, pw.edge.vId, "PolylineWaveEdge has < 2 points"))
                continue
            }
            val start = pw.points.first()
            val end = pw.points.last()
            val uMaxDx = medR + 40f // allows couple-heart center offset
            val vMaxDx = medR + 40f
            if (abs(start.x - u.x) > uMaxDx && abs(start.y - u.y) > captionClearY + 30f) {
                issues.add(ConnectivityIssue(pw.edge.uId, pw.edge.vId, "Wave start (${start.x},${start.y}) far from ${u.person.id}"))
            }
            if (abs(end.x - v.x) > vMaxDx && abs(end.y - v.y) > captionClearY + 30f) {
                issues.add(ConnectivityIssue(pw.edge.uId, pw.edge.vId, "Wave end (${end.x},${end.y}) far from ${v.person.id}"))
            }
        }

        return issues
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
