package com.example.btproject2.engine

import com.example.btproject2.models.BloodlineRoute
import com.example.btproject2.models.CustomTreeLayout
import com.example.btproject2.models.Person
import com.example.btproject2.models.TraceResult
import kotlin.math.abs

enum class FlowNodeRole {
    PERSON_A,
    PERSON_B,
    PEAK_ANCESTOR,
    INTERMEDIATE,
    MARRIAGE_BRIDGE,
    CONTEXT_NEIGHBOR,
    MISSING_PARENT_GHOST
}

enum class FlowEdgeKind {
    BIOLOGICAL_BLOOD,
    MARRIAGE_BRIDGE,
    POLICY_WARNING_BLOOD,
    LEGACY_NON_BLOOD,
    LEGAL_ADOPTION_OVERLAY,
    CONTEXT_TETHER
}

data class FlowCoupleUnion(
    val id: String,
    val leftNodeId: String,
    val rightNodeId: String,
    val unionX: Float,
    val unionY: Float,
    val isMarriageBridge: Boolean,
    val bridgeEdgeId: String? = null
)

data class FlowGenerationBand(
    val generationNumber: Int,
    val label: String,
    val subtitle: String,
    val centerY: Float
)

data class FlowNode(
    val id: String,
    val person: Person?,
    val generationNumber: Int,
    val initials: String,
    val fullName: String,
    val shortName: String,
    val roleLabel: String,
    val kinshipToA: String,
    val shareLabel: String,
    val popCallout: String,
    val lineageSide: String,
    val evidenceText: String,
    val role: FlowNodeRole,
    val isVerifiedConsanguineousBirth: Boolean = false,
    val isMissingParentGhost: Boolean = false,
    val anchorNodeId: String? = null,
    val missingSlotForPersonId: String? = null,
    val missingSlotRole: String? = null,
    val gender: String = "",
    val x: Float = 0f,
    val y: Float = 0f
)

data class FlowEdge(
    val id: String,
    val fromId: String,
    val toId: String,
    val stageIndex: Int,
    val kind: FlowEdgeKind,
    val busY: Float = 0f,
    val pillLabel: String = "",
    val labelX: Float = 0f,
    val labelY: Float = 0f
)

data class FlowStage(
    val index: Int,
    val shortLabel: String,
    val bloodPercentage: Double,
    val bloodBadgeText: String,
    val degreeBadgeText: String,
    val confidenceBadgeText: String,
    val badgeTone: String,
    val narrationText: String,
    val focusNodeIds: List<String>
)

data class FlowGraphModel(
    val traceResult: TraceResult,
    val pairTitle: String,
    val headlineTitle: String,
    val isBiologicalBloodRelated: Boolean,
    val isDisconnectedBranch: Boolean,
    val hasConsanguineousWarning: Boolean,
    val generationBands: List<FlowGenerationBand>,
    val primaryNodes: List<FlowNode>,
    val contextNodes: List<FlowNode>,
    val edges: List<FlowEdge>,
    val stages: List<FlowStage>,
    val worldWidth: Float,
    val worldHeight: Float,
    val signature: String,
    val coupleUnions: List<FlowCoupleUnion> = emptyList(),
    val rootStageIndex: Int = 0
)

/**
 * Pure Kotlin flow-graph and structured generation layout builder.
 * Transforms a [TraceResult] + family snapshot + optional saved [CustomTreeLayout] into
 * a structured, generation-banded water-flow model covering multi-path bloodlines,
 * marriage bridges, missing-parent ghosts, unmarried co-parents, legacy 0% links,
 * Policy 1 confirmed consanguineous births, and 10+ generations without overlapping cards.
 */
object BloodlineFlowGraphBuilder {

    const val LEFT_GUTTER = 88f
    const val RIGHT_PADDING = 56f
    const val MIN_COL_GAP = 106f
    const val GEN_ROW_HEIGHT = 152f
    const val FIRST_GEN_Y = 74f
    const val BOTTOM_MARGIN = 82f
    const val MAX_CONTEXT_NODES = 3

    private data class EdgeSpec(
        val fromId: String,
        val toId: String,
        val stageIndex: Int,
        val kind: FlowEdgeKind,
        val pillLabel: String
    )

    private data class MutableFlowNode(
        val id: String,
        val person: Person?,
        var generationNumber: Int,
        var laneBias: Int, // -2 = far left, -1 = ascent/A, 0 = peak/center, +1 = descent/B, +2 = far right
        val initials: String,
        val fullName: String,
        val shortName: String,
        val roleLabel: String,
        val kinshipToA: String,
        val shareLabel: String,
        val popCallout: String,
        val lineageSide: String,
        val evidenceText: String,
        val role: FlowNodeRole,
        val isVerifiedConsanguineousBirth: Boolean = false,
        val isMissingParentGhost: Boolean = false,
        val anchorNodeId: String? = null,
        val missingSlotForPersonId: String? = null,
        val missingSlotRole: String? = null,
        val gender: String = "",
        var x: Float = 0f,
        var y: Float = 0f
    )

    fun build(
        result: TraceResult,
        personMap: Map<String, Person>,
        customLayout: CustomTreeLayout? = null
    ): FlowGraphModel {
        val fullMap = HashMap<String, Person>(personMap.size + 8).apply {
            putAll(personMap)
            if (result.personA.id.isNotBlank()) putIfAbsent(result.personA.id, result.personA)
            if (result.personB.id.isNotBlank()) putIfAbsent(result.personB.id, result.personB)
            result.pathFromA.forEach { if (it.id.isNotBlank()) putIfAbsent(it.id, it) }
            result.pathFromB.forEach { if (it.id.isNotBlank()) putIfAbsent(it.id, it) }
            result.commonAncestors.forEach { if (it.id.isNotBlank()) putIfAbsent(it.id, it) }
            result.allBloodlineRoutes.forEach { r ->
                r.pathFromA.forEach { if (it.id.isNotBlank()) putIfAbsent(it.id, it) }
                r.pathFromB.forEach { if (it.id.isNotBlank()) putIfAbsent(it.id, it) }
            }
        }
        val genMapRaw = GenerationHierarchyEngine.computeGenerations1Based(fullMap.values.toList())
        val pairTitle = "${displayName(result.personA)} → ${displayName(result.personB)}"

        val snapshot = BloodlineStateEngine.BloodlineGraphSnapshot.fromPersonMap(fullMap)
        val hasPolicyWarning = FamilyLinkValidator.isActivelyProhibitedBirth(result.personA, fullMap, snapshot) ||
            FamilyLinkValidator.isActivelyProhibitedBirth(result.personB, fullMap, snapshot) ||
            result.inspectedNodes.any { FamilyLinkValidator.isActivelyProhibitedBirth(it.person, fullMap, snapshot) }

        if (!result.isRelated || result.isDisconnectedBranch) {
            return buildDisconnectedOrUnrelatedModel(result, genMapRaw, customLayout, pairTitle, hasPolicyWarning)
        }

        val isAffinity = isAffinityCategory(result)

        val rawNodeSpecs = LinkedHashMap<String, MutableFlowNode>()
        val rawEdges = LinkedHashMap<String, EdgeSpec>()
        val stages = ArrayList<FlowStage>()

        when {
            result.isBiologicalBloodRelated -> {
                populateBiologicalMultiPath(
                    result = result,
                    fullMap = fullMap,
                    genMapRaw = genMapRaw,
                    hasPolicyWarning = hasPolicyWarning,
                    nodeSpecs = rawNodeSpecs,
                    edgeSpecs = rawEdges,
                    stagesOut = stages
                )
            }
            isAffinity || result.relationshipCategory.contains("Adoptive", ignoreCase = true) -> {
                populateAffinityOrLegacyBridge(
                    result = result,
                    fullMap = fullMap,
                    snapshot = snapshot,
                    genMapRaw = genMapRaw,
                    hasPolicyWarning = hasPolicyWarning,
                    nodeSpecs = rawNodeSpecs,
                    edgeSpecs = rawEdges,
                    stagesOut = stages
                )
            }
            !result.isBiologicalBloodRelated && result.sharedDescendants.isNotEmpty() -> {
                populateUnmarriedCoParents(
                    result = result,
                    fullMap = fullMap,
                    genMapRaw = genMapRaw,
                    hasPolicyWarning = hasPolicyWarning,
                    nodeSpecs = rawNodeSpecs,
                    edgeSpecs = rawEdges,
                    stagesOut = stages
                )
            }
            else -> {
                return buildDisconnectedOrUnrelatedModel(result, genMapRaw, customLayout, pairTitle, hasPolicyWarning)
            }
        }

        // Attach up to MAX_CONTEXT_NODES helpful nearby family members (? missing parent, prohibited ring note, direct spouse/siblings)
        val contextSpecs = buildContextNodes(
            result = result,
            fullMap = fullMap,
            genMapRaw = genMapRaw,
            primaryNodes = rawNodeSpecs,
            hasPolicyWarning = hasPolicyWarning
        )

        // Normalize generations cleanly into GEN 1 .. GEN K and assign non-overlapping coordinates
        val layoutResult = assignStructuredGenerationCoordinates(
            primaryMap = rawNodeSpecs,
            contextList = contextSpecs,
            edgeSpecs = rawEdges.values.toList(),
            customLayout = customLayout
        )

        val primaryFinal = rawNodeSpecs.values.map { it.toImmutable() }
        val contextFinal = contextSpecs.map { it.toImmutable() }
        val sig = computeStructuralSignature(
            result = result,
            nodes = primaryFinal + contextFinal,
            edges = layoutResult.edges,
            customLayout = customLayout
        )

        return FlowGraphModel(
            traceResult = result,
            pairTitle = pairTitle,
            headlineTitle = result.relationshipType,
            isBiologicalBloodRelated = result.isBiologicalBloodRelated,
            isDisconnectedBranch = false,
            hasConsanguineousWarning = hasPolicyWarning,
            generationBands = layoutResult.bands,
            primaryNodes = primaryFinal,
            contextNodes = contextFinal,
            edges = layoutResult.edges,
            stages = stages,
            worldWidth = layoutResult.worldWidth,
            worldHeight = layoutResult.worldHeight,
            signature = sig,
            coupleUnions = layoutResult.coupleUnions,
            rootStageIndex = resolveRootStageIndex(result, stages, primaryFinal, layoutResult.edges)
        )
    }

    private fun buildDisconnectedOrUnrelatedModel(
        result: TraceResult,
        genMapRaw: Map<String, Int>,
        customLayout: CustomTreeLayout?,
        pairTitle: String,
        hasPolicyWarning: Boolean
    ): FlowGraphModel {
        val nodeSpecs = LinkedHashMap<String, MutableFlowNode>()
        val genA = genMapRaw[result.personA.id] ?: 1
        val genB = if (result.personB.id == result.personA.id) genA else (genMapRaw[result.personB.id] ?: genA)

        nodeSpecs[result.personA.id] = makePrimaryNode(
            p = result.personA,
            gen = genA,
            laneBias = -1,
            roleLabel = "Person A (Branch A)",
            kinship = "Starting Relative",
            share = "0% Blood",
            pop = "Unlinked",
            side = "Separate Branch",
            evidence = result.disconnectedBranchNote.ifBlank { result.explanation },
            role = FlowNodeRole.PERSON_A
        )
        if (result.personB.id != result.personA.id) {
            nodeSpecs[result.personB.id] = makePrimaryNode(
                p = result.personB,
                gen = genB,
                laneBias = 1,
                roleLabel = "Person B (Branch B)",
                kinship = "Separate Branch",
                share = "0% Blood",
                pop = "0% Blood",
                side = "Separate Branch",
                evidence = result.disconnectedBranchNote.ifBlank { result.explanation },
                role = FlowNodeRole.PERSON_B
            )
        }

        val layoutResult = assignStructuredGenerationCoordinates(nodeSpecs, emptyList(), emptyList(), customLayout)
        val nodes = nodeSpecs.values.map { it.toImmutable() }
        val note = result.disconnectedBranchNote.ifBlank {
            result.explanation.ifBlank { "No biological or marriage connection links these branches yet." }
        }
        val stages = listOf(
            FlowStage(
                index = 0,
                shortLabel = if (result.isDisconnectedBranch) "Unlinked" else "No Link",
                bloodPercentage = 0.0,
                bloodBadgeText = "0% Blood",
                degreeBadgeText = "0° · Separate",
                confidenceBadgeText = "${result.confidenceScore}% Conf.",
                badgeTone = "bridge",
                narrationText = note,
                focusNodeIds = nodes.map { it.id }
            )
        )
        return FlowGraphModel(
            traceResult = result,
            pairTitle = pairTitle,
            headlineTitle = result.relationshipType,
            isBiologicalBloodRelated = false,
            isDisconnectedBranch = true,
            hasConsanguineousWarning = hasPolicyWarning,
            generationBands = layoutResult.bands,
            primaryNodes = nodes,
            contextNodes = emptyList(),
            edges = emptyList(),
            stages = stages,
            worldWidth = layoutResult.worldWidth,
            worldHeight = layoutResult.worldHeight,
            signature = computeStructuralSignature(result, nodes, emptyList(), customLayout)
        )
    }

    private fun populateBiologicalMultiPath(
        result: TraceResult,
        fullMap: Map<String, Person>,
        genMapRaw: Map<String, Int>,
        hasPolicyWarning: Boolean,
        nodeSpecs: LinkedHashMap<String, MutableFlowNode>,
        edgeSpecs: LinkedHashMap<String, EdgeSpec>,
        stagesOut: MutableList<FlowStage>
    ) {
        val routes = result.allBloodlineRoutes.ifEmpty {
            val peak = result.commonAncestor ?: result.pathFromA.lastOrNull() ?: result.personA
            listOf(
                BloodlineRoute(
                    peakAncestor = peak,
                    pathFromA = result.pathFromA.ifEmpty { listOf(result.personA) },
                    pathFromB = result.pathFromB.ifEmpty { listOf(result.personB) },
                    distanceA = result.distanceA,
                    distanceB = result.distanceB,
                    degreeOfConsanguinity = result.degreeOfConsanguinity,
                    bloodContributionPercentage = result.sharedBloodPercentage,
                    lineageSide = result.lineageSide,
                    relationshipLabel = result.relationshipType,
                    isLineal = result.distanceA == 0 || result.distanceB == 0
                )
            )
        }

        val evidenceById = result.inspectedNodes.associateBy { it.person.id }
        val peakIds = (result.commonAncestors.map { it.id } + routes.map { it.peakAncestor.id }).toSet()
        val ascentIds = routes.flatMap { it.pathFromA.dropLast(1).map { p -> p.id } }.toSet()
        val descentIds = routes.flatMap { it.pathFromB.dropLast(1).map { p -> p.id } }.toSet()

        fun registerNode(p: Person, isPeak: Boolean) {
            if (nodeSpecs.containsKey(p.id)) return
            val gen = genMapRaw[p.id] ?: 1
            val isA = p.id == result.personA.id
            val isB = p.id == result.personB.id
            val ev = evidenceById[p.id]
            val role = when {
                isA -> FlowNodeRole.PERSON_A
                isB -> FlowNodeRole.PERSON_B
                isPeak -> FlowNodeRole.PEAK_ANCESTOR
                else -> FlowNodeRole.INTERMEDIATE
            }
            val laneBias = when {
                isA -> -1
                isB -> 1
                isPeak && !isA && !isB -> 0
                ascentIds.contains(p.id) && !descentIds.contains(p.id) -> -1
                descentIds.contains(p.id) && !ascentIds.contains(p.id) -> 1
                else -> 0
            }
            val roleLabel = when {
                isA -> "Person A (Start)"
                isB && FamilyLinkValidator.isActivelyProhibitedBirth(p, fullMap) -> {
                    val badge = FamilyLinkValidator.resolveProhibitedBirthBadgeLabel(p, fullMap) ?: "PEDIGREE COLLAPSE"
                    "⚠ $badge"
                }
                isB -> "${BloodlineStateEngine.formatPct(result.sharedBloodPercentage)}% Match"
                isPeak -> inferParentRoleLabel(p)
                else -> inferBranchRoleLabel(p, ev?.kinshipToPersonA)
            }
            val evidenceText = buildNodeEvidenceText(p, ev?.kinshipToPersonA, ev?.connectedPartnerNote, ev?.missingParentWarning, ev?.secondaryBridgeNote)
            val shareStr = ev?.bloodShareFromA?.let { "${BloodlineStateEngine.formatPct(it)}% Share" }
                ?: if (isA) "Start" else "${BloodlineStateEngine.formatPct(result.sharedBloodPercentage)}% Blood"
            val pop = when {
                isA -> "Start"
                isB && routes.size >= 2 -> "${BloodlineStateEngine.formatPct(result.sharedBloodPercentage)}% Total"
                isB -> "${BloodlineStateEngine.formatPct(result.sharedBloodPercentage)}% Blood"
                isPeak && routes.size >= 2 -> "${BloodlineStateEngine.formatPct(routes.first().bloodContributionPercentage)}%+"
                else -> "${BloodlineStateEngine.formatPct(ev?.bloodShareFromA ?: 50.0)}%"
            }

            nodeSpecs[p.id] = makePrimaryNode(
                p = p,
                gen = gen,
                laneBias = laneBias,
                roleLabel = roleLabel,
                kinship = ev?.kinshipToPersonA ?: roleLabel,
                share = shareStr,
                pop = pop,
                side = ev?.lineageSide ?: result.lineageSide,
                evidence = evidenceText,
                role = role
            )
        }

        val sortedRoutes = routes.sortedWith(compareBy<BloodlineRoute> { it.distanceA + it.distanceB }.thenByDescending { it.bloodContributionPercentage })
        val isCompoundLinealStagger = sortedRoutes.size >= 2 && sortedRoutes.all { it.isLineal }
        val maxDistA = sortedRoutes.maxOfOrNull { it.pathFromA.size - 1 } ?: 0

        // Track cumulative stage timing
        for ((rIdx, route) in sortedRoutes.withIndex()) {
            route.pathFromA.forEachIndexed { idx, p -> registerNode(p, p.id == route.peakAncestor.id && (peakIds.contains(p.id) || route.pathFromA.size > 1 && idx == route.pathFromA.lastIndex)) }
            route.pathFromB.forEachIndexed { idx, p -> registerNode(p, p.id == route.peakAncestor.id && peakIds.contains(p.id)) }

            val routePctStr = BloodlineStateEngine.formatPct(route.bloodContributionPercentage)
            val staggerOffset = if (isCompoundLinealStagger && rIdx > 0) {
                sortedRoutes.take(rIdx).sumOf { maxOf(1, (it.pathFromA.size - 1) + (it.pathFromB.size - 1)) }
            } else 0

            // Upward hops from Person A -> Peak Ancestor
            for (i in 0 until route.pathFromA.lastIndex) {
                val u = route.pathFromA[i]
                val v = route.pathFromA[i + 1]
                val kind = resolveDirectEdgeKind(u, v, fullMap, isWarningContext = hasPolicyWarning && (rIdx > 0 || isConsanguineousParentChild(u, v, fullMap)))
                val stepStage = (i + 1) + staggerOffset
                val hopPct = BloodlineStateEngine.formatPct(Math.pow(0.5, (i + 1).toDouble()) * 100.0)
                val pill = if (kind == FlowEdgeKind.LEGACY_NON_BLOOD) "0% Legacy" else "$hopPct%"
                upsertEdge(edgeSpecs, u.id, v.id, stepStage, kind, pill)
            }

            // Downward hops from Peak Ancestor -> Person B
            val downPath = route.pathFromB.reversed()
            val baseDescentStage = if (isCompoundLinealStagger) ((route.pathFromA.size - 1) + staggerOffset) else maxDistA
            for (j in 0 until downPath.lastIndex) {
                val u = downPath[j]
                val v = downPath[j + 1]
                val isLastEdge = j == downPath.lastIndex - 1
                val kind = resolveDirectEdgeKind(u, v, fullMap, isWarningContext = hasPolicyWarning && (rIdx > 0 || isConsanguineousParentChild(u, v, fullMap)))
                val stepStage = baseDescentStage + j + 1
                val pill = when {
                    kind == FlowEdgeKind.LEGACY_NON_BLOOD -> "0% Legacy"
                    rIdx > 0 && isLastEdge -> "+$routePctStr%"
                    isLastEdge && sortedRoutes.size == 1 -> "${BloodlineStateEngine.formatPct(result.sharedBloodPercentage)}%"
                    else -> "$routePctStr%"
                }
                upsertEdge(edgeSpecs, u.id, v.id, stepStage, kind, pill)
            }
        }

        // Build narrative stages aligned with stage indices 0 .. maxStage
        val maxStage = edgeSpecs.values.maxOfOrNull { it.stageIndex } ?: 0
        val totalPctStr = BloodlineStateEngine.formatPct(result.sharedBloodPercentage)
        val toneFinal = when {
            hasPolicyWarning -> "warn"
            result.confidenceScore < 100 -> "bridge"
            else -> "blood"
        }

        stagesOut.add(
            FlowStage(
                index = 0,
                shortLabel = "Start (${shortGenLabel(nodeSpecs[result.personA.id]?.generationNumber)})",
                bloodPercentage = 100.0,
                bloodBadgeText = "Start",
                degreeBadgeText = "0 Steps",
                confidenceBadgeText = "${result.confidenceScore}% Conf.",
                badgeTone = "blood",
                narrationText = "Starts at ${displayName(result.personA)} and prepares to trace every biological branch.",
                focusNodeIds = listOf(result.personA.id)
            )
        )

        for (st in 1..maxStage) {
            val stEdges = edgeSpecs.values.filter { it.stageIndex == st }
            val targets = stEdges.mapNotNull { nodeSpecs[it.toId] }
            val isFinal = st == maxStage
            val targetNames = targets.joinToString(" & ") { it.fullName }.ifBlank { displayName(result.personB) }
            val anyAscent = stEdges.any { e ->
                val gFrom = nodeSpecs[e.fromId]?.generationNumber ?: 1
                val gTo = nodeSpecs[e.toId]?.generationNumber ?: 1
                gTo < gFrom
            }
            val anyWarnEdge = stEdges.any { it.kind == FlowEdgeKind.POLICY_WARNING_BLOOD }
            val stepPct = if (isFinal) {
                result.sharedBloodPercentage
            } else {
                val evidenceShare = stEdges.firstNotNullOfOrNull { edge ->
                    evidenceById[edge.toId]?.bloodShareFromA?.takeIf { it > 0.0 && it < 100.0 }
                }
                evidenceShare ?: BloodlineStateEngine.roundBloodPct((Math.pow(0.5, st.toDouble()) * 100.0).coerceAtLeast(result.sharedBloodPercentage))
            }

            val stageNarration = when {
                isFinal -> {
                    val missingSuffix = if (result.confidenceScore < 100) " (${result.confidenceScore}% certainty due to missing parent link)." else "."
                    val routeSuffix = if (sortedRoutes.size >= 2) " across ${sortedRoutes.size} bloodline routes" else ""
                    val legalSuffix = if (result.secondaryRelationships.isNotEmpty()) {
                        val labels = result.secondaryRelationships.joinToString(", ") { it.relationshipLabel }
                        " Secondary Legal Link: $labels (Article 38 Family Code applies)."
                    } else ""
                    "Arrives at ${displayName(result.personB)}: ${result.relationshipType} — $totalPctStr% Shared Blood$routeSuffix$missingSuffix$legalSuffix"
                }
                anyAscent -> "Blood traces upward into ${targetNames} along verified biological parent links."
                anyWarnEdge -> "Secondary blood route flows through $targetNames with no spouse link allowed (marriage stays blocked)."
                else -> "Blood streams descend cleanly into $targetNames."
            }

            stagesOut.add(
                FlowStage(
                    index = st,
                    shortLabel = if (isFinal) "$totalPctStr% Match" else (targets.firstOrNull()?.shortName ?: "Step $st"),
                    bloodPercentage = stepPct,
                    bloodBadgeText = if (isFinal) "$totalPctStr% Blood" else "${BloodlineStateEngine.formatPct(stepPct)}% Active",
                    degreeBadgeText = if (isFinal) "${result.degreeOfConsanguinity}° · ${sortedRoutes.size} Route${if (sortedRoutes.size == 1) "" else "s"}" else "${stEdges.size} Stream${if (stEdges.size == 1) "" else "s"}",
                    confidenceBadgeText = "${result.confidenceScore}% Conf.",
                    badgeTone = if (isFinal) toneFinal else if (anyWarnEdge) "warn" else "blood",
                    narrationText = stageNarration,
                    focusNodeIds = (stEdges.map { it.fromId } + stEdges.map { it.toId }).distinct()
                )
            )
        }

        // Overlay Legal Adoption dotted arc alongside the biological line if dual parent+child adoption exists
        val hasAdoptiveSecondary = result.secondaryRelationships.any {
            it.relationshipLabel.contains("Adopt", ignoreCase = true)
        }
        if (hasAdoptiveSecondary && nodeSpecs.containsKey(result.personA.id) && nodeSpecs.containsKey(result.personB.id)) {
            val adopteeIsA = result.personA.adoptiveFatherId == result.personB.id ||
                result.personA.adoptiveMotherId == result.personB.id
            val adoptParent = if (adopteeIsA) result.personB else result.personA
            val adoptee = if (adopteeIsA) result.personA else result.personB
            val adoptStageIdx = maxStage + 1
            upsertEdge(
                edgeSpecs,
                adoptParent.id,
                adoptee.id,
                adoptStageIdx,
                FlowEdgeKind.LEGAL_ADOPTION_OVERLAY,
                "Legal Adoptive"
            )
            stagesOut.add(
                FlowStage(
                    index = adoptStageIdx,
                    shortLabel = "Legal Adoption",
                    bloodPercentage = result.sharedBloodPercentage,
                    bloodBadgeText = "$totalPctStr% Blood",
                    degreeBadgeText = "Legal Adoption",
                    confidenceBadgeText = "${result.confidenceScore}% Conf.",
                    badgeTone = "bridge",
                    narrationText = "${adoptParent.firstName} is also recorded as ${adoptee.firstName}'s legal adoptive parent beside the biological family line.",
                    focusNodeIds = listOf(adoptParent.id, adoptee.id)
                )
            )
        }
    }

    private fun populateAffinityOrLegacyBridge(
        result: TraceResult,
        fullMap: Map<String, Person>,
        snapshot: BloodlineStateEngine.BloodlineGraphSnapshot,
        genMapRaw: Map<String, Int>,
        hasPolicyWarning: Boolean,
        nodeSpecs: LinkedHashMap<String, MutableFlowNode>,
        edgeSpecs: LinkedHashMap<String, EdgeSpec>,
        stagesOut: MutableList<FlowStage>
    ) {
        val rawChain = buildCombinedOrderedChain(result)
        if (rawChain.size < 2) {
            nodeSpecs[result.personA.id] = makePrimaryNode(result.personA, genMapRaw[result.personA.id] ?: 1, -1, "Person A", "Starting Relative", "0% Blood", "Start", "Non-Bloodline", result.explanation, FlowNodeRole.PERSON_A)
            nodeSpecs[result.personB.id] = makePrimaryNode(result.personB, genMapRaw[result.personB.id] ?: 1, 1, "Person B", result.relationshipType, "0% Blood", "0% Blood", "Non-Bloodline", result.explanation, FlowNodeRole.PERSON_B)
            stagesOut.add(FlowStage(0, result.relationshipType, 0.0, "0% Blood", "0°", "${result.confidenceScore}% Conf.", "bridge", result.explanation, listOf(result.personA.id, result.personB.id)))
            return
        }

        // Split chain across spouse bridge edge(s) so any adjacent biological segment uses multi-path tracing!
        val bridgeIndices = ArrayList<Int>()
        for (i in 0 until rawChain.lastIndex) {
            val u = rawChain[i]
            val v = rawChain[i + 1]
            if (u.hasSpouseId(v.id) || v.hasSpouseId(u.id)) {
                bridgeIndices.add(i)
            }
        }

        var nextStage = 1
        val stageNarrations = ArrayList<FlowStage>()
        stageNarrations.add(
            FlowStage(
                index = 0,
                shortLabel = "Start",
                bloodPercentage = 100.0,
                bloodBadgeText = "Start",
                degreeBadgeText = "0 Steps",
                confidenceBadgeText = "${result.confidenceScore}% Conf.",
                badgeTone = "blood",
                narrationText = "Starts at ${displayName(result.personA)} to trace how they connect to ${displayName(result.personB)}.",
                focusNodeIds = listOf(result.personA.id)
            )
        )

        fun ensureAffinityNode(p: Person, role: FlowNodeRole, bias: Int, customRoleLabel: String? = null) {
            if (nodeSpecs.containsKey(p.id)) return
            val isA = p.id == result.personA.id
            val isB = p.id == result.personB.id
            val evText = when {
                isA -> "Starting individual (Person A)."
                isB -> "Target individual (0% biological bloodline with ${result.personA.firstName} — connected via ${result.relationshipType})."
                role == FlowNodeRole.MARRIAGE_BRIDGE -> "Marriage Bridge connecting the bloodline branch to its spouse."
                else -> "Intermediate blood relative inside this family branch."
            }
            nodeSpecs[p.id] = makePrimaryNode(
                p = p,
                gen = genMapRaw[p.id] ?: 1,
                laneBias = bias,
                roleLabel = customRoleLabel ?: when {
                    isA -> "Person A"
                    isB -> when {
                        result.relationshipType.equals("Spouse (Legally Married)", ignoreCase = true) -> "Legally Married"
                        else -> result.relationshipType
                    }
                    role == FlowNodeRole.MARRIAGE_BRIDGE -> when {
                        p.gender.equals("Female", ignoreCase = true) -> "Wife"
                        p.gender.equals("Male", ignoreCase = true) -> "Husband"
                        else -> "Spouse"
                    }
                    role == FlowNodeRole.PEAK_ANCESTOR -> inferParentRoleLabel(p)
                    else -> inferBranchRoleLabel(p, null)
                },
                kinship = if (isB) result.relationshipType else (customRoleLabel ?: "Family Link"),
                share = if (isB) "0% Blood" else "Branch Link",
                pop = if (isB) "0% Blood" else if (role == FlowNodeRole.MARRIAGE_BRIDGE) "Married" else "Connected",
                side = result.relationshipCategory,
                evidence = evText,
                role = role
            )
        }

        // Decompose rawChain into segments split cleanly by marriage bridge hops
        var segStart = 0
        val segments = ArrayList<List<Person>>()
        for (bIdx in bridgeIndices) {
            segments.add(rawChain.subList(segStart, bIdx + 1))
            segStart = bIdx + 1
        }
        segments.add(rawChain.subList(segStart, rawChain.size))

        for ((sIdx, seg) in segments.withIndex()) {
            val isBeforeFirstBridge = bridgeIndices.isNotEmpty() && sIdx == 0
            val segStartNode = seg.first()
            val segEndNode = seg.last()

            if (seg.size >= 2) {
                val canTraceSub = snapshot.getPerson(segStartNode.id) != null && snapshot.getPerson(segEndNode.id) != null
                val subPair = if (canTraceSub) BloodlineStateEngine.tracePair(segStartNode.id, segEndNode.id, snapshot) else null
                if (subPair != null && subPair.isBiologicalBloodRelated && subPair.allBloodlineRoutes.isNotEmpty()) {
                    // Populate true MULTI-PATH biological leg!
                    val subMaxDistA = subPair.allBloodlineRoutes.maxOfOrNull { it.pathFromA.size - 1 } ?: 0
                    val subPeakIds = subPair.coEqualPeakAncestors.map { it.id }.toSet()
                    val subEvById = subPair.inspectedNodes.associateBy { it.person.id }
                    val subStartStage = nextStage
                    var maxSubEdgeStage = subStartStage

                    for ((rIdx, route) in subPair.allBloodlineRoutes.withIndex()) {
                        route.pathFromA.forEach { p ->
                            val r = when {
                                p.id == result.personA.id -> FlowNodeRole.PERSON_A
                                p.id == result.personB.id -> FlowNodeRole.PERSON_B
                                sIdx < segments.lastIndex && p.id == segEndNode.id -> FlowNodeRole.MARRIAGE_BRIDGE
                                subPeakIds.contains(p.id) -> FlowNodeRole.PEAK_ANCESTOR
                                else -> FlowNodeRole.INTERMEDIATE
                            }
                            val interRole = if (r == FlowNodeRole.INTERMEDIATE) inferBranchRoleLabel(p, subEvById[p.id]?.kinshipToPersonA) else null
                            ensureAffinityNode(p, r, if (p.id == result.personA.id || !subPeakIds.contains(p.id) && sIdx == 0 && p.id != segEndNode.id) -1 else 0, interRole)
                        }
                        route.pathFromB.forEach { p ->
                            val r = when {
                                p.id == result.personA.id -> FlowNodeRole.PERSON_A
                                p.id == result.personB.id -> FlowNodeRole.PERSON_B
                                sIdx < segments.lastIndex && p.id == segEndNode.id -> FlowNodeRole.MARRIAGE_BRIDGE
                                subPeakIds.contains(p.id) -> FlowNodeRole.PEAK_ANCESTOR
                                else -> FlowNodeRole.INTERMEDIATE
                            }
                            val interRole = if (r == FlowNodeRole.INTERMEDIATE) inferBranchRoleLabel(p, subEvById[p.id]?.kinshipToPersonA) else null
                            ensureAffinityNode(p, r, if (p.id == result.personB.id || !isBeforeFirstBridge) 1 else 0, interRole)
                        }

                        for (i in 0 until route.pathFromA.lastIndex) {
                            val u = route.pathFromA[i]
                            val v = route.pathFromA[i + 1]
                            val st = subStartStage + i
                            maxSubEdgeStage = maxOf(maxSubEdgeStage, st)
                            upsertEdge(edgeSpecs, u.id, v.id, st, FlowEdgeKind.BIOLOGICAL_BLOOD, "50%")
                        }
                        val down = route.pathFromB.reversed()
                        for (j in 0 until down.lastIndex) {
                            val u = down[j]
                            val v = down[j + 1]
                            val st = subStartStage + subMaxDistA + j
                            maxSubEdgeStage = maxOf(maxSubEdgeStage, st)
                            val lbl = if (j == down.lastIndex - 1 && rIdx > 0) "+${BloodlineStateEngine.formatPct(route.bloodContributionPercentage)}%" else "${BloodlineStateEngine.formatPct(subPair.sharedBloodPercentage)}%"
                            upsertEdge(edgeSpecs, u.id, v.id, st, FlowEdgeKind.BIOLOGICAL_BLOOD, lbl)
                        }
                    }

                    for (st in subStartStage..maxSubEdgeStage) {
                        val stEdges = edgeSpecs.values.filter { it.stageIndex == st }
                        val toNames = stEdges.mapNotNull { nodeSpecs[it.toId]?.fullName }.distinct().joinToString(" & ")
                        val isEndSub = st == maxSubEdgeStage
                        val segPct = if (isEndSub) subPair.sharedBloodPercentage else 50.0
                        val msg = if (isBeforeFirstBridge && isEndSub) {
                            "Blood flows through $toNames (${BloodlineStateEngine.formatPct(segPct)}% blood in ${result.personA.firstName}'s branch) right up to the wedding ring bridge."
                        } else {
                            "Traces along biological blood link to $toNames."
                        }
                        stageNarrations.add(
                            FlowStage(
                                index = st,
                                shortLabel = stEdges.firstOrNull()?.toId?.let { nodeSpecs[it]?.shortName } ?: "Step $st",
                                bloodPercentage = segPct,
                                bloodBadgeText = "${BloodlineStateEngine.formatPct(segPct)}% Branch",
                                degreeBadgeText = "${subPair.allBloodlineRoutes.size} Route${if (subPair.allBloodlineRoutes.size == 1) "" else "s"}",
                                confidenceBadgeText = "${result.confidenceScore}% Conf.",
                                badgeTone = "blood",
                                narrationText = msg,
                                focusNodeIds = (stEdges.map { it.fromId } + stEdges.map { it.toId }).distinct()
                            )
                        )
                    }
                    nextStage = maxSubEdgeStage + 1
                } else {
                    // Linear non-biological / adoptive / step leg
                    for (i in 0 until seg.lastIndex) {
                        val u = seg[i]
                        val v = seg[i + 1]
                        ensureAffinityNode(u, if (u.id == result.personA.id) FlowNodeRole.PERSON_A else FlowNodeRole.INTERMEDIATE, -1)
                        ensureAffinityNode(v, if (v.id == result.personB.id) FlowNodeRole.PERSON_B else FlowNodeRole.MARRIAGE_BRIDGE, 1)
                        val kind = resolveDirectEdgeKind(u, v, fullMap, isWarningContext = false, isNonBloodContext = true)
                        val st = nextStage++
                        val pillText = when (kind) {
                            FlowEdgeKind.MARRIAGE_BRIDGE -> "Married"
                            FlowEdgeKind.LEGACY_NON_BLOOD -> "0% Legacy"
                            else -> "50%"
                        }
                        upsertEdge(edgeSpecs, u.id, v.id, st, kind, pillText)
                        val stepNarration = if (kind == FlowEdgeKind.BIOLOGICAL_BLOOD) {
                            "${u.firstName} and ${v.firstName} are biological parent and child (0% shared blood with ${result.personA.firstName} due to the non-blood link)."
                        } else {
                            "${u.firstName} and ${v.firstName} are connected by a non-blood legal/step link (0% biological blood)."
                        }
                        stageNarrations.add(
                            FlowStage(
                                index = st,
                                shortLabel = displayName(v),
                                bloodPercentage = 0.0,
                                bloodBadgeText = "0% Blood",
                                degreeBadgeText = "0° · Non-Blood",
                                confidenceBadgeText = "${result.confidenceScore}% Conf.",
                                badgeTone = "bridge",
                                narrationText = stepNarration,
                                focusNodeIds = listOf(u.id, v.id)
                            )
                        )
                    }
                }
            } else {
                val single = seg.first()
                ensureAffinityNode(
                    single,
                    when {
                        single.id == result.personA.id -> FlowNodeRole.PERSON_A
                        single.id == result.personB.id -> FlowNodeRole.PERSON_B
                        else -> FlowNodeRole.MARRIAGE_BRIDGE
                    },
                    if (single.id == result.personA.id) -1 else 1
                )
            }

            // Connect across Marriage Bridge edge to next segment!
            if (sIdx < segments.lastIndex) {
                val left = seg.last()
                val right = segments[sIdx + 1].first()
                ensureAffinityNode(left, if (left.id == result.personA.id) FlowNodeRole.PERSON_A else FlowNodeRole.MARRIAGE_BRIDGE, if (left.id == result.personA.id) -1 else 0)
                ensureAffinityNode(right, if (right.id == result.personB.id) FlowNodeRole.PERSON_B else FlowNodeRole.MARRIAGE_BRIDGE, 1)
                val st = nextStage++
                upsertEdge(edgeSpecs, left.id, right.id, st, FlowEdgeKind.MARRIAGE_BRIDGE, "Married")
                val isLastStageOverall = sIdx == segments.lastIndex - 1 && segments[sIdx + 1].size == 1
                stageNarrations.add(
                    FlowStage(
                        index = st,
                        shortLabel = "Marriage (0%)",
                        bloodPercentage = 0.0,
                        bloodBadgeText = "0% Blood",
                        degreeBadgeText = "0° · ${result.relationshipCategory}",
                        confidenceBadgeText = "${result.confidenceScore}% Conf.",
                        badgeTone = "bridge",
                        narrationText = if (isLastStageOverall) {
                            if (result.relationshipType.contains("Spouse", ignoreCase = true) &&
                                left.id == result.personA.id && right.id == result.personB.id
                            ) {
                                "Marriage connects ${left.firstName} and ${right.firstName} as legally married spouses with 0% biological blood."
                            } else {
                                "Marriage connects ${left.firstName} and ${right.firstName} — linking ${result.personA.firstName} and ${result.personB.firstName} as ${result.relationshipType} with 0% biological blood."
                            }
                        } else {
                            "Crosses the marriage link between ${left.firstName} and ${right.firstName} (0% blood across marriage)."
                        },
                        focusNodeIds = listOf(left.id, right.id)
                    )
                )
            }
        }

        // Normalize stage ordering cleanly
        stagesOut.addAll(stageNarrations)
    }

    private fun populateUnmarriedCoParents(
        result: TraceResult,
        fullMap: Map<String, Person>,
        genMapRaw: Map<String, Int>,
        hasPolicyWarning: Boolean,
        nodeSpecs: LinkedHashMap<String, MutableFlowNode>,
        edgeSpecs: LinkedHashMap<String, EdgeSpec>,
        stagesOut: MutableList<FlowStage>
    ) {
        val child = result.sharedDescendants.first()
        val genA = genMapRaw[result.personA.id] ?: 1
        val genB = genMapRaw[result.personB.id] ?: 1
        val genC = genMapRaw[child.id] ?: (maxOf(genA, genB) + 1)

        nodeSpecs[result.personA.id] = makePrimaryNode(result.personA, genA, -1, "Parent A", "Biological Parent", "50% to Child", "Parent A", "Unmarried Co-Parents", "Biological parent of ${child.firstName}. No marriage link exists with ${result.personB.firstName}.", FlowNodeRole.PERSON_A)
        nodeSpecs[result.personB.id] = makePrimaryNode(result.personB, genB, 1, "Parent B", "Co-Parent (0% Blood)", "0% Between Partners", "Parent B", "Unmarried Co-Parents", "Biological parent of ${child.firstName}. Shares 0% blood with ${result.personA.firstName}.", FlowNodeRole.PERSON_B)
        val isChildProhibited = FamilyLinkValidator.isActivelyProhibitedBirth(child, fullMap)
        nodeSpecs[child.id] = makePrimaryNode(
            child,
            genC,
            0,
            if (isChildProhibited) {
                FamilyLinkValidator.resolveProhibitedBirthBadgeLabel(child, fullMap) ?: "PEDIGREE COLLAPSE"
            } else "Shared Child",
            "Shared Biological Child",
            "50% + 50%",
            "Shared Child",
            "Biological Descendant",
            "Shared biological descendant of both ${result.personA.firstName} and ${result.personB.firstName} without a marriage link.",
            FlowNodeRole.INTERMEDIATE
        )

        val edgeKind = if (hasPolicyWarning || isChildProhibited) FlowEdgeKind.POLICY_WARNING_BLOOD else FlowEdgeKind.BIOLOGICAL_BLOOD
        upsertEdge(edgeSpecs, result.personA.id, child.id, 1, edgeKind, "50%")
        upsertEdge(edgeSpecs, result.personB.id, child.id, 1, edgeKind, "50%")

        stagesOut.add(FlowStage(0, "Unmarried Co-Parents", 0.0, "0% Between", "0° · Co-Parents", "${result.confidenceScore}% Conf.", "bridge", "${result.personA.firstName} and ${result.personB.firstName} are not married and share 0% blood with each other.", listOf(result.personA.id, result.personB.id)))
        stagesOut.add(FlowStage(1, "Shared Child", 0.0, "0% Partners", "Shared Child", "${result.confidenceScore}% Conf.", if (hasPolicyWarning) "warn" else "blood", "Both biological parents connect downward to ${child.firstName} without a marriage link.", listOf(child.id)))
    }

    private fun buildContextNodes(
        result: TraceResult,
        fullMap: Map<String, Person>,
        genMapRaw: Map<String, Int>,
        primaryNodes: LinkedHashMap<String, MutableFlowNode>,
        hasPolicyWarning: Boolean
    ): List<MutableFlowNode> {
        val out = ArrayList<MutableFlowNode>()
        val usedIds = HashSet<String>(primaryNodes.keys)

        // 1. Policy 1 legal rule notice when verified consanguineous birth is involved
        if (hasPolicyWarning) {
            val anchor = primaryNodes.values.firstOrNull { it.role == FlowNodeRole.INTERMEDIATE } ?: primaryNodes.values.first()
            out.add(
                MutableFlowNode(
                    id = "ctx_no_marriage_${anchor.id}",
                    person = null,
                    generationNumber = anchor.generationNumber,
                    laneBias = 2,
                    initials = "BAR",
                    fullName = "Marriage Prohibited",
                    shortName = "No Marriage",
                    roleLabel = "Blocked by Law",
                    kinshipToA = "No Spouse Link Allowed",
                    shareLabel = "Public Policy Bar",
                    popCallout = "Blocked",
                    lineageSide = "Philippine Family Code",
                    evidenceText = "Close biological relatives cannot marry. This record preserves verified biological parentage only, with zero spouse connection.",
                    role = FlowNodeRole.CONTEXT_NEIGHBOR,
                    anchorNodeId = anchor.id
                )
            )
        }

        // 2. Missing-Parent ghost slot(s) from Vital-Neighbor Harvester
        for (ev in result.inspectedNodes) {
            if (out.size >= MAX_CONTEXT_NODES) break
            val p = ev.person
            val pNode = primaryNodes[p.id] ?: continue
            val warn = ev.missingParentWarning
            if (!warn.isNullOrBlank()) {
                val hasValidMom = !p.motherId.isNullOrBlank() && fullMap.containsKey(p.motherId.trim()) && p.motherId.trim() != p.id
                val missingMom = !hasValidMom
                val slotRole = if (missingMom) "mother" else "father"
                val roleTitle = if (missingMom) "Missing Mother" else "Missing Father"
                out.add(
                    MutableFlowNode(
                        id = "ctx_missing_${slotRole}_${p.id}",
                        person = null,
                        generationNumber = (genMapRaw[p.id] ?: 2) - 1,
                        laneBias = if (pNode.laneBias >= 0) 2 else -2,
                        initials = "?",
                        fullName = "$roleTitle (${p.firstName})",
                        shortName = "? Unknown ${if (missingMom) "Mom" else "Dad"}",
                        roleLabel = "Tap to Add",
                        kinshipToA = "Unrecorded Parent Slot",
                        shareLabel = "Confidence Notice",
                        popCallout = "Missing Slot",
                        lineageSide = "Incomplete Record",
                        evidenceText = "$warn Tap below to assign ${p.firstName}'s $slotRole and increase certainty.",
                        role = FlowNodeRole.MISSING_PARENT_GHOST,
                        isMissingParentGhost = true,
                        anchorNodeId = p.id,
                        missingSlotForPersonId = p.id,
                        missingSlotRole = slotRole
                    )
                )
            }
        }
        // Fallback hint check if confidence < 100 even if inspectedNodes lacked explicit warning text
        if (result.confidenceScore < 100 && out.none { it.isMissingParentGhost } && out.size < MAX_CONTEXT_NODES) {
            val missingTarget = primaryNodes.values.firstOrNull { n ->
                val person = n.person ?: return@firstOrNull false
                val hasValidDad = !person.fatherId.isNullOrBlank() && fullMap.containsKey(person.fatherId.trim()) && person.fatherId.trim() != person.id
                val hasValidMom = !person.motherId.isNullOrBlank() && fullMap.containsKey(person.motherId.trim()) && person.motherId.trim() != person.id
                (!hasValidDad || !hasValidMom) && n.role != FlowNodeRole.PEAK_ANCESTOR
            }
            if (missingTarget?.person != null) {
                val mp = missingTarget.person
                val hasValidMom = !mp.motherId.isNullOrBlank() && fullMap.containsKey(mp.motherId.trim()) && mp.motherId.trim() != mp.id
                val missingMom = !hasValidMom
                val slotRole = if (missingMom) "mother" else "father"
                out.add(
                    MutableFlowNode(
                        id = "ctx_missing_${slotRole}_${missingTarget.id}",
                        person = null,
                        generationNumber = (genMapRaw[missingTarget.id] ?: 2) - 1,
                        laneBias = if (missingTarget.laneBias >= 0) 2 else -2,
                        initials = "?",
                        fullName = "Missing ${if (missingMom) "Mother" else "Father"} (${missingTarget.person.firstName})",
                        shortName = "? Unknown ${if (missingMom) "Mom" else "Dad"}",
                        roleLabel = "Drops Certainty",
                        kinshipToA = "Confidence ${result.confidenceScore}%",
                        shareLabel = "Missing Link",
                        popCallout = "${result.confidenceScore}% Conf.",
                        lineageSide = "Confidence Audit",
                        evidenceText = result.missingParentHints.firstOrNull() ?: result.confidenceSummary,
                        role = FlowNodeRole.MISSING_PARENT_GHOST,
                        isMissingParentGhost = true,
                        anchorNodeId = missingTarget.id,
                        missingSlotForPersonId = missingTarget.id,
                        missingSlotRole = slotRole
                    )
                )
            }
        }

        // 3. Direct spouses & full siblings connected to primary nodes (not already on path)
        for (pNode in primaryNodes.values) {
            if (out.size >= MAX_CONTEXT_NODES) break
            val p = pNode.person ?: continue
            // Spouse
            for (spId in p.allSpouseIds()) {
                if (out.size >= MAX_CONTEXT_NODES) break
                if (usedIds.contains(spId)) continue
                val sp = fullMap[spId] ?: continue
                usedIds.add(spId)
                out.add(
                    MutableFlowNode(
                        id = sp.id,
                        person = sp,
                        generationNumber = genMapRaw[sp.id] ?: pNode.generationNumber,
                        laneBias = if (pNode.laneBias < 0) -2 else 2,
                        initials = initialsFor(sp),
                        fullName = displayName(sp),
                        shortName = sp.firstName.ifBlank { sp.lastName }.take(12),
                        roleLabel = "${p.firstName}'s Spouse",
                        kinshipToA = "Spouse Anchor",
                        shareLabel = "Connected Spouse",
                        popCallout = "Spouse",
                        lineageSide = "By Marriage",
                        evidenceText = "Recorded spouse of ${displayName(p)}. Checked while walking surrounding family links.",
                        role = FlowNodeRole.CONTEXT_NEIGHBOR,
                        anchorNodeId = p.id,
                        gender = sp.gender.trim()
                    )
                )
            }
            // Shared children as calm context when directly tracing married spouses
            if (result.sharedDescendants.isNotEmpty() && primaryNodes.size == 2 &&
                (result.personA.hasSpouseId(result.personB.id) || result.personB.hasSpouseId(result.personA.id))
            ) {
                result.sharedDescendants.forEachIndexed { cIdx, ch ->
                    if (out.size >= MAX_CONTEXT_NODES || usedIds.contains(ch.id)) return@forEachIndexed
                    usedIds.add(ch.id)
                    out.add(
                        MutableFlowNode(
                            id = ch.id,
                            person = ch,
                            generationNumber = genMapRaw[ch.id] ?: (pNode.generationNumber + 1),
                            laneBias = cIdx - 1,
                            initials = initialsFor(ch),
                            fullName = displayName(ch),
                            shortName = ch.firstName.ifBlank { ch.lastName }.take(12),
                            roleLabel = "Shared Child",
                            kinshipToA = "Child",
                            shareLabel = "Shared Child",
                            popCallout = "Child",
                            lineageSide = "Both Parents",
                            evidenceText = "Child of ${displayName(result.personA)} and ${displayName(result.personB)}.",
                            role = FlowNodeRole.CONTEXT_NEIGHBOR,
                            anchorNodeId = result.personA.id,
                            gender = ch.gender.trim()
                        )
                    )
                }
            }
            // Siblings (for Person B or intermediate relatives)
            if (p.id == result.personB.id || pNode.role == FlowNodeRole.MARRIAGE_BRIDGE || pNode.role == FlowNodeRole.INTERMEDIATE) {
                val siblings = fullMap.values.filter { cand ->
                    !usedIds.contains(cand.id) &&
                        ((!p.fatherId.isNullOrBlank() && cand.fatherId == p.fatherId) ||
                            (!p.motherId.isNullOrBlank() && cand.motherId == p.motherId))
                }
                for (sib in siblings) {
                    if (out.size >= MAX_CONTEXT_NODES) break
                    usedIds.add(sib.id)
                    out.add(
                        MutableFlowNode(
                            id = sib.id,
                            person = sib,
                            generationNumber = genMapRaw[sib.id] ?: pNode.generationNumber,
                            laneBias = if (pNode.laneBias <= 0) -2 else 2,
                            initials = initialsFor(sib),
                            fullName = displayName(sib),
                            shortName = sib.firstName.ifBlank { sib.lastName }.take(12),
                            roleLabel = "Sibling",
                            kinshipToA = "Nearby Sibling",
                            shareLabel = "Same Parents",
                            popCallout = "Sibling",
                            lineageSide = "Nearby Branch",
                            evidenceText = "Sibling of ${displayName(p)} sharing recorded parent link(s).",
                            role = FlowNodeRole.CONTEXT_NEIGHBOR,
                            anchorNodeId = p.id,
                            gender = sib.gender.trim()
                        )
                    )
                }
            }
        }

        return out
    }

    private data class LayoutOutput(
        val bands: List<FlowGenerationBand>,
        val edges: List<FlowEdge>,
        val coupleUnions: List<FlowCoupleUnion>,
        val worldWidth: Float,
        val worldHeight: Float
    )

    private fun assignStructuredGenerationCoordinates(
        primaryMap: LinkedHashMap<String, MutableFlowNode>,
        contextList: List<MutableFlowNode>,
        edgeSpecs: List<EdgeSpec>,
        customLayout: CustomTreeLayout?
    ): LayoutOutput {
        val allNodes = primaryMap.values.toList() + contextList
        if (allNodes.isEmpty()) {
            return LayoutOutput(emptyList(), emptyList(), emptyList(), 360f, 360f)
        }

        // Normalize generation numbers cleanly so topmost displayed ancestor is GEN 1
        val occupiedGens = allNodes.map { it.generationNumber }.distinct().sorted()
        val minGen = occupiedGens.first()
        val maxGen = occupiedGens.last()
        val bands = ArrayList<FlowGenerationBand>()
        val yByGen = HashMap<Int, Float>()

        val span = (maxGen - minGen).coerceAtLeast(0)
        if (span > 12) {
            val totalCompressed = occupiedGens.size
            occupiedGens.forEachIndexed { idx, rawG ->
                val displayGen = idx + 1
                val cy = FIRST_GEN_Y + idx * GEN_ROW_HEIGHT
                yByGen[rawG] = cy
                val sub = when {
                    totalCompressed <= 1 -> "Same Gen"
                    displayGen == 1 -> "Roots"
                    displayGen == totalCompressed -> "Descend."
                    else -> "Gen $displayGen"
                }
                bands.add(FlowGenerationBand(displayGen, "GEN $displayGen", sub, cy))
            }
            allNodes.forEach { n ->
                val idx = occupiedGens.indexOf(n.generationNumber).coerceAtLeast(0)
                n.y = yByGen[n.generationNumber] ?: FIRST_GEN_Y
                n.generationNumber = idx + 1
            }
        } else {
            for (offset in 0..span) {
                val rawG = minGen + offset
                val displayGen = offset + 1
                val cy = FIRST_GEN_Y + offset * GEN_ROW_HEIGHT
                yByGen[rawG] = cy
                val sub = when {
                    span == 0 -> "Same Gen"
                    displayGen == 1 -> "Roots"
                    displayGen == span + 1 -> "Descend."
                    else -> "Gen $displayGen"
                }
                bands.add(FlowGenerationBand(displayGen, "GEN $displayGen", sub, cy))
            }

            allNodes.forEach { n ->
                val rawG = n.generationNumber
                n.generationNumber = (rawG - minGen) + 1
                n.y = yByGen[rawG] ?: FIRST_GEN_Y
            }
        }

        // Group each generation band, keep same-generation couples adjacent, and space horizontally without overlap
        val byGen = allNodes.groupBy { it.generationNumber }
        val maxRowWidthCount = byGen.values.maxOfOrNull { it.size } ?: 1
        val worldWidth = maxOf(420f, LEFT_GUTTER + (maxRowWidthCount - 1) * MIN_COL_GAP + RIGHT_PADDING + 96f)
        val contentCenterX = LEFT_GUTTER + (worldWidth - LEFT_GUTTER - RIGHT_PADDING) * 0.5f

        val marriageEdgePairs = edgeSpecs
            .filter { it.kind == FlowEdgeKind.MARRIAGE_BRIDGE }
            .map { setOf(it.fromId, it.toId) }
            .toSet()

        fun areSpousesOnSameGen(a: MutableFlowNode, b: MutableFlowNode): Boolean {
            if (a.id == b.id || a.generationNumber != b.generationNumber) return false
            val pa = a.person ?: return false
            val pb = b.person ?: return false
            return pa.hasSpouseId(pb.id) || pb.hasSpouseId(pa.id) || marriageEdgePairs.contains(setOf(a.id, b.id))
        }

        val coupleUnions = ArrayList<FlowCoupleUnion>()

        for ((_, rowNodes) in byGen) {
            val baseSorted = rowNodes.sortedWith(
                compareBy<MutableFlowNode> { it.laneBias }
                    .thenBy { customLayout?.nodePositions?.get(it.id)?.x ?: Float.MAX_VALUE }
                    .thenBy { if (it.isMissingParentGhost) 1 else 0 }
                    .thenBy { it.shortName }
            )
            // Keep married partners side-by-side so couple unions render cleanly like Father ♥ Mother
            val orderedRow = ArrayList<MutableFlowNode>(baseSorted.size)
            val placedIds = HashSet<String>(baseSorted.size)
            val rowCouplePairs = ArrayList<Pair<MutableFlowNode, MutableFlowNode>>()

            for (node in baseSorted) {
                if (!placedIds.add(node.id)) continue
                val partner = baseSorted.firstOrNull { !placedIds.contains(it.id) && areSpousesOnSameGen(node, it) }
                if (partner != null) {
                    placedIds.add(partner.id)
                    val leftRight = if (node.role == FlowNodeRole.CONTEXT_NEIGHBOR && partner.role != FlowNodeRole.CONTEXT_NEIGHBOR && node.laneBias >= 0) {
                        partner to node
                    } else if (partner.laneBias < node.laneBias) {
                        partner to node
                    } else {
                        node to partner
                    }
                    orderedRow.add(leftRight.first)
                    orderedRow.add(leftRight.second)
                    rowCouplePairs.add(leftRight)
                } else {
                    orderedRow.add(node)
                }
            }

            val totalRowSpan = (orderedRow.size - 1) * MIN_COL_GAP
            val startX = maxOf(LEFT_GUTTER + 32f, contentCenterX - totalRowSpan * 0.5f)
            orderedRow.forEachIndexed { idx, node ->
                node.x = startX + idx * MIN_COL_GAP
            }

            rowCouplePairs.forEachIndexed { cIdx, (left, right) ->
                val isBridge = marriageEdgePairs.contains(setOf(left.id, right.id))
                coupleUnions.add(
                    FlowCoupleUnion(
                        id = "couple_${left.id}_${right.id}_$cIdx",
                        leftNodeId = left.id,
                        rightNodeId = right.id,
                        unionX = (left.x + right.x) * 0.5f,
                        unionY = left.y,
                        isMarriageBridge = isBridge
                    )
                )
            }
        }

        // Resolve edge busY channels cleanly between generation rows so edges + labels never collide
        val nodeLookup = allNodes.associateBy { it.id }
        val usedPillPositions = ArrayList<Pair<Float, Float>>()
        val resolvedEdges = edgeSpecs.mapIndexed { idx, spec ->
            val n1 = nodeLookup[spec.fromId]
            val n2 = nodeLookup[spec.toId]
            if (n1 == null || n2 == null) {
                FlowEdge(
                    id = "e_$idx",
                    fromId = spec.fromId,
                    toId = spec.toId,
                    stageIndex = spec.stageIndex,
                    kind = spec.kind,
                    pillLabel = spec.pillLabel
                )
            } else {
                val minY = minOf(n1.y, n2.y)
                val maxY = maxOf(n1.y, n2.y)
                val sameGen = abs(n2.y - n1.y) < 12f
                val isAdoptOverlay = spec.kind == FlowEdgeKind.LEGAL_ADOPTION_OVERLAY
                val isAscent = n2.y < n1.y
                val busY = when {
                    sameGen -> n1.y - 34f
                    else -> {
                        val gapMid = (minY + maxY) * 0.5f
                        if (isAscent) gapMid + 3f else gapMid + 27f
                    }
                }
                var lx = if (isAdoptOverlay) maxOf(n1.x, n2.x) + 68f else (n1.x + n2.x) * 0.5f
                var ly = if (isAdoptOverlay) (n1.y + n2.y) * 0.5f else if (sameGen) n1.y - 34f else busY
                if (!isAdoptOverlay && abs(n2.x - n1.x) < 10f && !sameGen) {
                    lx = n1.x + 28f
                    ly = gapMidSafe(minY, maxY)
                }
                // Deterministic non-overlapping placement across horizontal/vertical pill candidates
                val minSpanX = minOf(n1.x, n2.x) + 22f
                val maxSpanX = maxOf(n1.x, n2.x) - 22f
                val canSlideHoriz = abs(n2.x - n1.x) >= 90f && !sameGen
                val candidates = buildList {
                    add(lx to ly)
                    if (canSlideHoriz) {
                        if (lx + 52f <= maxSpanX) add((lx + 52f) to ly)
                        if (lx - 52f >= minSpanX) add((lx - 52f) to ly)
                        if (lx + 104f <= maxSpanX) add((lx + 104f) to ly)
                        if (lx - 104f >= minSpanX) add((lx - 104f) to ly)
                    }
                    add(lx to (ly + 22f))
                    add(lx to (ly - 22f))
                    add((lx + 52f) to ly)
                    add((lx - 52f) to ly)
                    add((lx + 52f) to (ly + 22f))
                    add((lx - 52f) to (ly + 22f))
                    add((lx + 104f) to ly)
                    add((lx - 104f) to ly)
                }
                val chosen = candidates.firstOrNull { (cx, cy) ->
                    usedPillPositions.none { (px, py) -> abs(cx - px) < 48f && abs(cy - py) < 21f }
                } ?: (lx to ly)
                lx = chosen.first
                ly = chosen.second
                if (spec.pillLabel.isNotBlank()) {
                    usedPillPositions.add(lx to ly)
                }
                FlowEdge(
                    id = "e_${spec.fromId}_${spec.toId}_$idx",
                    fromId = spec.fromId,
                    toId = spec.toId,
                    stageIndex = spec.stageIndex,
                    kind = spec.kind,
                    busY = busY,
                    pillLabel = spec.pillLabel,
                    labelX = lx,
                    labelY = ly
                )
            }
        }

        val maxBandY = bands.maxOfOrNull { it.centerY } ?: FIRST_GEN_Y
        val worldHeight = maxBandY + BOTTOM_MARGIN
        return LayoutOutput(bands, resolvedEdges, coupleUnions, worldWidth, worldHeight)
    }

    private fun resolveRootStageIndex(
        result: TraceResult,
        stages: List<FlowStage>,
        primaryNodes: List<FlowNode>,
        edges: List<FlowEdge>
    ): Int {
        if (stages.size <= 1) return 0
        val peakIds = buildSet {
            result.commonAncestor?.id?.takeIf { it.isNotBlank() }?.let { add(it) }
            result.commonAncestors.forEach { if (it.id.isNotBlank()) add(it.id) }
            primaryNodes.filter { it.role == FlowNodeRole.PEAK_ANCESTOR }.forEach { add(it.id) }
        }
        val peakEdgeStage = edges.filter { peakIds.contains(it.toId) }.minOfOrNull { it.stageIndex }
        if (peakEdgeStage != null) return peakEdgeStage.coerceIn(0, stages.lastIndex)
        val topGen = primaryNodes.minOfOrNull { it.generationNumber } ?: 1
        val topIds = primaryNodes.filter { it.generationNumber == topGen }.map { it.id }.toSet()
        val topEdgeStage = edges.filter { topIds.contains(it.toId) || topIds.contains(it.fromId) }.minOfOrNull { it.stageIndex }
        return (topEdgeStage ?: (stages.size / 2)).coerceIn(0, stages.lastIndex)
    }

    private fun gapMidSafe(minY: Float, maxY: Float): Float = (minY + maxY) * 0.5f + 6f

    private fun buildCombinedOrderedChain(result: TraceResult): List<Person> {
        val up = result.pathFromA
        val down = result.pathFromB.reversed()
        if (up.isEmpty()) return down
        if (down.isEmpty()) return up
        val out = ArrayList<Person>(up.size + down.size)
        out.addAll(up)
        val firstDown = if (up.last().id == down.first().id) 1 else 0
        for (i in firstDown until down.size) {
            out.add(down[i])
        }
        return out.distinctBy { it.id }
    }

    private fun resolveDirectEdgeKind(
        u: Person,
        v: Person,
        fullMap: Map<String, Person>,
        isWarningContext: Boolean,
        isNonBloodContext: Boolean = false
    ): FlowEdgeKind {
        val uFatherV = u.fatherId?.trim()?.equals(v.id, ignoreCase = true) == true
        val uMotherV = u.motherId?.trim()?.equals(v.id, ignoreCase = true) == true
        val vFatherU = v.fatherId?.trim()?.equals(u.id, ignoreCase = true) == true
        val vMotherU = v.motherId?.trim()?.equals(u.id, ignoreCase = true) == true
        val hasDirectParentChild = uFatherV || uMotherV || vFatherU || vMotherU

        if (hasDirectParentChild) {
            val isParentRelBio = when {
                uFatherV -> BloodlineStateEngine.isBiologicalEdge(u.fatherRelationshipType)
                uMotherV -> BloodlineStateEngine.isBiologicalEdge(u.motherRelationshipType)
                vFatherU -> BloodlineStateEngine.isBiologicalEdge(v.fatherRelationshipType)
                else -> BloodlineStateEngine.isBiologicalEdge(v.motherRelationshipType)
            }
            if (!isParentRelBio) return FlowEdgeKind.LEGACY_NON_BLOOD
            if (isWarningContext) return FlowEdgeKind.POLICY_WARNING_BLOOD
            return FlowEdgeKind.BIOLOGICAL_BLOOD
        }

        if (u.hasSpouseId(v.id) || v.hasSpouseId(u.id)) return FlowEdgeKind.MARRIAGE_BRIDGE
        if (isNonBloodContext) return FlowEdgeKind.LEGACY_NON_BLOOD
        if (isWarningContext) return FlowEdgeKind.POLICY_WARNING_BLOOD
        return FlowEdgeKind.BIOLOGICAL_BLOOD
    }

    private fun isConsanguineousParentChild(u: Person, v: Person, fullMap: Map<String, Person>): Boolean {
        val child = when {
            v.fatherId == u.id || v.motherId == u.id -> v
            u.fatherId == v.id || u.motherId == v.id -> u
            else -> null
        }
        return child != null && FamilyLinkValidator.isActivelyProhibitedBirth(child, fullMap)
    }

    private fun upsertEdge(
        map: LinkedHashMap<String, EdgeSpec>,
        fromId: String,
        toId: String,
        stage: Int,
        kind: FlowEdgeKind,
        pill: String
    ) {
        val key = "$fromId->$toId"
        val existing = map[key]
        if (existing == null || stage < existing.stageIndex) {
            map[key] = EdgeSpec(fromId, toId, stage, kind, pill)
        }
    }

    private fun makePrimaryNode(
        p: Person,
        gen: Int,
        laneBias: Int,
        roleLabel: String,
        kinship: String,
        share: String,
        pop: String,
        side: String,
        evidence: String,
        role: FlowNodeRole
    ): MutableFlowNode {
        return MutableFlowNode(
            id = p.id,
            person = p,
            generationNumber = gen,
            laneBias = laneBias,
            initials = initialsFor(p),
            fullName = displayName(p),
            shortName = p.firstName.ifBlank { p.lastName }.take(13),
            roleLabel = roleLabel,
            kinshipToA = kinship,
            shareLabel = share,
            popCallout = pop,
            lineageSide = side,
            evidenceText = evidence,
            role = role,
            isVerifiedConsanguineousBirth = p.isVerifiedConsanguineousBirth,
            gender = p.gender.trim()
        )
    }

    private fun buildNodeEvidenceText(
        p: Person,
        kinship: String?,
        partnerNote: String?,
        missingWarn: String?,
        secondaryNote: String?
    ): String {
        val parts = ArrayList<String>()
        if (!kinship.isNullOrBlank()) parts.add(kinship)
        if (!partnerNote.isNullOrBlank()) parts.add(partnerNote)
        if (!missingWarn.isNullOrBlank()) parts.add(missingWarn)
        if (!secondaryNote.isNullOrBlank()) parts.add(secondaryNote)
        if (p.isVerifiedConsanguineousBirth && parts.none { it.contains("Pedigree Collapse", ignoreCase = true) || it.contains("Legally Unacceptable", ignoreCase = true) }) {
            parts.add("Legally Unacceptable · Pedigree Collapse (${p.consanguineousParentageNote.ifBlank { "recorded without marriage" }})")
        }
        return parts.joinToString("\n").ifBlank { "${displayName(p)} is a verified member on this trace route." }
    }

    private fun isAffinityCategory(result: TraceResult): Boolean {
        val cat = result.relationshipCategory
        return cat.contains("Affinity", ignoreCase = true) ||
            cat.contains("Spousal", ignoreCase = true) ||
            cat.contains("In-Law", ignoreCase = true) ||
            cat.contains("Step", ignoreCase = true)
    }

    private fun inferParentRoleLabel(p: Person): String = when {
        p.gender.equals("Male", ignoreCase = true) -> "Shared Father"
        p.gender.equals("Female", ignoreCase = true) -> "Shared Mother"
        else -> "Shared Ancestor"
    }

    private fun inferBranchRoleLabel(p: Person, kinship: String?): String {
        val raw = kinship.orEmpty().replace(Regex("^\\d+°\\s*"), "").trim()
        val isF = p.gender.equals("Female", ignoreCase = true)
        val isM = p.gender.equals("Male", ignoreCase = true)
        if (raw.contains("Great-Grand", ignoreCase = true) ||
            raw.contains("Grandfather", ignoreCase = true) ||
            raw.contains("Grandmother", ignoreCase = true) ||
            raw.contains("Grandson", ignoreCase = true) ||
            raw.contains("Granddaughter", ignoreCase = true) ||
            raw.contains("Grandchild", ignoreCase = true) ||
            raw.contains("Great-Uncle", ignoreCase = true) ||
            raw.contains("Great-Aunt", ignoreCase = true) ||
            raw.contains("Uncle", ignoreCase = true) ||
            raw.contains("Aunt", ignoreCase = true) ||
            raw.contains("Cousin", ignoreCase = true) ||
            raw.contains("Great-Niece", ignoreCase = true) ||
            raw.contains("Great-Nephew", ignoreCase = true)
        ) {
            return raw.replace("Biological ", "").take(22)
        }
        return when {
            raw.contains("Half", ignoreCase = true) && isF -> "Half-Sister"
            raw.contains("Half", ignoreCase = true) && isM -> "Half-Brother"
            raw.contains("Half", ignoreCase = true) -> "Half-Sibling"
            raw.contains("Step", ignoreCase = true) && isF -> "Step-Sister"
            raw.contains("Step", ignoreCase = true) && isM -> "Step-Brother"
            raw.contains("Step", ignoreCase = true) -> "Step-Sibling"
            raw.contains("Adopt", ignoreCase = true) && isF -> "Adoptive Sister"
            raw.contains("Adopt", ignoreCase = true) && isM -> "Adoptive Brother"
            raw.contains("Full", ignoreCase = true) && raw.contains("Sister", ignoreCase = true) -> "Full Sister"
            raw.contains("Full", ignoreCase = true) && raw.contains("Brother", ignoreCase = true) -> "Full Brother"
            raw.contains("Sister", ignoreCase = true) -> "Sister"
            raw.contains("Brother", ignoreCase = true) -> "Brother"
            raw.contains("Sibling", ignoreCase = true) && isF -> "Sister"
            raw.contains("Sibling", ignoreCase = true) && isM -> "Brother"
            raw.contains("Niece", ignoreCase = true) -> "Niece"
            raw.contains("Nephew", ignoreCase = true) -> "Nephew"
            raw.contains("Mother", ignoreCase = true) -> "Mother"
            raw.contains("Father", ignoreCase = true) -> "Father"
            raw.contains("Son", ignoreCase = true) -> "Son"
            raw.contains("Daughter", ignoreCase = true) -> "Daughter"
            raw.contains("Child", ignoreCase = true) -> "Child"
            isF -> "Mother-Side"
            isM -> "Father-Side"
            else -> "Family Member"
        }
    }

    private fun shortGenLabel(gen: Int?): String = if (gen != null && gen > 0) "Gen $gen" else "Start"

    private fun displayName(p: Person): String = p.standardDisplayName.ifBlank { p.id }

    private fun initialsFor(p: Person): String {
        val f = p.firstName.trim().firstOrNull()?.uppercaseChar()
        val l = p.lastName.trim().firstOrNull()?.uppercaseChar()
        return when {
            f != null && l != null -> "$f$l"
            f != null -> "$f"
            l != null -> "$l"
            else -> "?"
        }
    }

    private fun computeStructuralSignature(
        result: TraceResult,
        nodes: List<FlowNode>,
        edges: List<FlowEdge>,
        customLayout: CustomTreeLayout?
    ): String {
        val nSig = nodes.sortedBy { it.id }.joinToString(",") {
            "${it.id}:${it.fullName}:${it.generationNumber}:${it.isVerifiedConsanguineousBirth}"
        }
        val eSig = edges.sortedBy { it.id }.joinToString(",") { "${it.fromId}->${it.toId}:${it.kind.name}" }
        val lSig = customLayout?.updatedAt ?: 0L
        return "${result.personA.id}|${result.personB.id}|${result.relationshipType}|${result.sharedBloodPercentage}|${result.confidenceScore}|$nSig|$eSig|$lSig"
    }

    private fun MutableFlowNode.toImmutable() = FlowNode(
        id = id,
        person = person,
        generationNumber = generationNumber,
        initials = initials,
        fullName = fullName,
        shortName = shortName,
        roleLabel = roleLabel,
        kinshipToA = kinshipToA,
        shareLabel = shareLabel,
        popCallout = popCallout,
        lineageSide = lineageSide,
        evidenceText = evidenceText,
        role = role,
        isVerifiedConsanguineousBirth = isVerifiedConsanguineousBirth,
        isMissingParentGhost = isMissingParentGhost,
        anchorNodeId = anchorNodeId,
        missingSlotForPersonId = missingSlotForPersonId,
        missingSlotRole = missingSlotRole,
        gender = gender,
        x = x,
        y = y
    )
}
