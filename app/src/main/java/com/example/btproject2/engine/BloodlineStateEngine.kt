package com.example.btproject2.engine

import com.example.btproject2.models.BloodlineRoute
import com.example.btproject2.models.InspectedNodeEvidence
import com.example.btproject2.models.Person
import java.util.ArrayDeque
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.pow

/**
 * Context-Aware State-Carrying Multi-Path Bloodline Engine & Vital-Neighbor Harvester.
 *
 * Replaces blind single-path BFS with an independent-path biological bloodline solver:
 * 1. Projects heavy Person records into lightweight GraphNodes (stripping Base64 photos/audio/docs).
 * 2. Traverses strictly Biological parent-child edges (permanently quarantining "Adoptive"/"Step" at 0%).
 * 3. Uses per-path loop protection rather than global node lockouts so converging bloodlines
 *    (double cousins, maternal+paternal overlap, compound consanguineous births) are never dropped.
 * 4. Applies the Minimal Independent-Path Filter so shared ancestors above a closer shared ancestor
 *    are NEVER double-counted, ensuring mathematically exact Wright Shared Blood percentages.
 * 5. Runs the Vital-Neighbor Harvester on every node along discovered paths to verify Full vs. Half
 *    vs. Missing Parent completeness, unmarried shared biological descendants, and disconnected islands.
 */
object BloodlineStateEngine {

    const val MAX_GENERATION_DEPTH = 20
    const val MAX_STATES_EXPLORED = 2400
    const val MAX_PATHS_PER_PERSON = 16
    const val MAX_INDEPENDENT_ROUTES = 16
    const val BATCH_SIZE = 250

    enum class LineageSide(val displayLabel: String) {
        DIRECT_LINEAL("Direct Lineal"),
        PATERNAL("Paternal Line"),
        MATERNAL("Maternal Line"),
        BOTH_SIDES("Both Sides (Paternal & Maternal)"),
        NONE("Non-Bloodline")
    }

    enum class EdgeDirection {
        START,
        UP_FATHER,
        UP_MOTHER,
        DOWN_CHILD
    }

    /**
     * Ultra-lightweight graph representation stripping Base64 photos, documents, audio capsules, and prose
     * so even 10,000+ node snapshots fit comfortably within a few megabytes of RAM.
     */
    data class GraphNode(
        val id: String,
        val fullName: String,
        val firstName: String,
        val lastName: String,
        val gender: String,
        val fatherId: String?,
        val motherId: String?,
        val isFatherBiological: Boolean,
        val isMotherBiological: Boolean,
        val spouseIds: List<String>,
        val isLiving: Boolean,
        val isVerifiedConsanguineousBirth: Boolean,
        val birthDate: String,
        val deathDate: String,
        val adoptiveFatherId: String? = null,
        val adoptiveMotherId: String? = null
    ) {
        val hasBioFather: Boolean get() = !fatherId.isNullOrBlank() && isFatherBiological
        val hasBioMother: Boolean get() = !motherId.isNullOrBlank() && isMotherBiological
        val hasAnyFatherSlot: Boolean get() = !fatherId.isNullOrBlank()
        val hasAnyMotherSlot: Boolean get() = !motherId.isNullOrBlank()
    }

    /**
     * Immutable, thread-safe snapshot of a family tree indexed once in O(N).
     */
    class BloodlineGraphSnapshot private constructor(
        val nodeById: Map<String, GraphNode>,
        val personById: Map<String, Person>,
        val canonicalIdMap: Map<String, String>,
        val bioChildrenByParentId: Map<String, List<String>>,
        val allChildrenByParentId: Map<String, List<String>>,
        val spousesById: Map<String, Set<String>>,
        val islandComponentById: Map<String, Int>,
        val islandSizes: Map<Int, Int>,
        val brokenLinksByNodeId: Map<String, List<String>> = emptyMap()
    ) {
        fun resolveId(rawId: String?): String? {
            if (rawId.isNullOrBlank()) return null
            val trimmed = rawId.trim()
            if (nodeById.containsKey(trimmed)) return trimmed
            return canonicalIdMap[trimmed.lowercase(Locale.ROOT)]
        }

        fun getPerson(id: String): Person? = personById[id]

        companion object {
            fun fromPersonMap(personMap: Map<String, Person>): BloodlineGraphSnapshot {
                val canonicalIdMap = HashMap<String, String>(personMap.size)
                val cleanPersonById = HashMap<String, Person>(personMap.size)
                for ((rawKey, p) in personMap) {
                    val effectiveId = p.id.trim().takeIf { it.isNotEmpty() } ?: rawKey.trim()
                    if (effectiveId.isNotEmpty()) {
                        val normalizedPerson = if (p.id == effectiveId) p else p.copy(id = effectiveId)
                        cleanPersonById[effectiveId] = normalizedPerson
                        canonicalIdMap[effectiveId.lowercase(Locale.ROOT)] = effectiveId
                    }
                }

                val nodeById = HashMap<String, GraphNode>(cleanPersonById.size)
                val bioChildren = HashMap<String, MutableList<String>>()
                val allChildren = HashMap<String, MutableList<String>>()
                val spousesById = HashMap<String, MutableSet<String>>()
                val undirectedAdj = HashMap<String, MutableSet<String>>()
                val brokenLinksByNodeId = HashMap<String, MutableList<String>>()

                fun recordBrokenLink(nodeId: String, message: String) {
                    val list = brokenLinksByNodeId.getOrPut(nodeId) { mutableListOf() }
                    if (!list.contains(message)) list.add(message)
                }

                fun linkUndirected(u: String, v: String) {
                    if (u == v) return
                    undirectedAdj.getOrPut(u) { mutableSetOf() }.add(v)
                    undirectedAdj.getOrPut(v) { mutableSetOf() }.add(u)
                }

                for ((id, p) in cleanPersonById) {
                    val personDisplay = "${p.firstName} ${p.lastName}".trim().ifBlank { id }

                    val rawF = p.fatherId?.trim()?.takeIf { it.isNotEmpty() }
                    val resolvedF = rawF?.let { canonicalIdMap[it.lowercase(Locale.ROOT)] }
                    val fId: String? = when {
                        rawF == null -> null
                        resolvedF == id -> {
                            recordBrokenLink(id, "$personDisplay is linked as their own father. Clear this self-link in Tree Health.")
                            null
                        }
                        resolvedF == null -> {
                            recordBrokenLink(id, "$personDisplay has a broken father link pointing to a deleted or missing relative. Fix it in Tree Health.")
                            null
                        }
                        else -> resolvedF
                    }

                    val rawM = p.motherId?.trim()?.takeIf { it.isNotEmpty() }
                    val resolvedM = rawM?.let { canonicalIdMap[it.lowercase(Locale.ROOT)] }
                    val mId: String? = when {
                        rawM == null -> null
                        resolvedM == id -> {
                            recordBrokenLink(id, "$personDisplay is linked as their own mother. Clear this self-link in Tree Health.")
                            null
                        }
                        resolvedM == null -> {
                            recordBrokenLink(id, "$personDisplay has a broken mother link pointing to a deleted or missing relative. Fix it in Tree Health.")
                            null
                        }
                        else -> resolvedM
                    }

                    if (fId != null && mId != null && fId == mId) {
                        recordBrokenLink(id, "$personDisplay has the exact same relative saved in both Father and Mother slots. Fix it in Tree Health.")
                    }

                    val isFBio = isBiologicalEdge(p.fatherRelationshipType)
                    val isMBio = isBiologicalEdge(p.motherRelationshipType)

                    val rawAdoptF = p.adoptiveFatherId?.trim()?.takeIf { it.isNotEmpty() }
                    val resolvedAdoptF = rawAdoptF?.let { canonicalIdMap[it.lowercase(Locale.ROOT)] }
                    val adoptFId: String? = when {
                        rawAdoptF == null -> null
                        resolvedAdoptF == id -> {
                            recordBrokenLink(id, "$personDisplay is linked as their own adoptive father. Clear this self-link in Tree Health.")
                            null
                        }
                        resolvedAdoptF == null -> {
                            recordBrokenLink(id, "$personDisplay has a broken adoptive father link pointing to a missing relative. Fix it in Tree Health.")
                            null
                        }
                        else -> resolvedAdoptF
                    }

                    val rawAdoptM = p.adoptiveMotherId?.trim()?.takeIf { it.isNotEmpty() }
                    val resolvedAdoptM = rawAdoptM?.let { canonicalIdMap[it.lowercase(Locale.ROOT)] }
                    val adoptMId: String? = when {
                        rawAdoptM == null -> null
                        resolvedAdoptM == id -> {
                            recordBrokenLink(id, "$personDisplay is linked as their own adoptive mother. Clear this self-link in Tree Health.")
                            null
                        }
                        resolvedAdoptM == null -> {
                            recordBrokenLink(id, "$personDisplay has a broken adoptive mother link pointing to a missing relative. Fix it in Tree Health.")
                            null
                        }
                        else -> resolvedAdoptM
                    }

                    if (adoptFId != null && adoptMId != null && adoptFId == adoptMId) {
                        recordBrokenLink(id, "$personDisplay has the exact same relative saved in both Adoptive Father and Adoptive Mother slots.")
                    }
                    if ((adoptFId != null && (adoptFId == fId || adoptFId == mId)) ||
                        (adoptMId != null && (adoptMId == fId || adoptMId == mId))
                    ) {
                        recordBrokenLink(id, "$personDisplay lists the same relative in both Birth Parent and Adoptive Parent slots.")
                    }

                    val validSpouseIds = mutableListOf<String>()
                    for (rawSp in p.allSpouseIds()) {
                        val trimmedSp = rawSp.trim()
                        if (trimmedSp.isEmpty()) continue
                        val resolvedSp = canonicalIdMap[trimmedSp.lowercase(Locale.ROOT)]
                        when {
                            resolvedSp == id -> {
                                recordBrokenLink(id, "$personDisplay is linked as their own spouse. Clear this self-link in Tree Health.")
                            }
                            resolvedSp == null -> {
                                recordBrokenLink(id, "$personDisplay has a broken spouse link pointing to a deleted or missing relative. Fix it in Tree Health.")
                            }
                            else -> {
                                if (!validSpouseIds.contains(resolvedSp)) validSpouseIds.add(resolvedSp)
                            }
                        }
                    }

                    val node = GraphNode(
                        id = id,
                        fullName = personDisplay,
                        firstName = p.firstName.trim(),
                        lastName = p.lastName.trim(),
                        gender = p.gender.trim(),
                        fatherId = fId,
                        motherId = mId,
                        isFatherBiological = isFBio,
                        isMotherBiological = isMBio,
                        spouseIds = validSpouseIds,
                        isLiving = p.isLiving,
                        isVerifiedConsanguineousBirth = p.isVerifiedConsanguineousBirth,
                        birthDate = p.birthDate,
                        deathDate = p.deathDate,
                        adoptiveFatherId = adoptFId,
                        adoptiveMotherId = adoptMId
                    )
                    nodeById[id] = node

                    if (fId != null && cleanPersonById.containsKey(fId)) {
                        val allList = allChildren.getOrPut(fId) { mutableListOf() }
                        if (!allList.contains(id)) allList.add(id)
                        if (isFBio) {
                            val bioList = bioChildren.getOrPut(fId) { mutableListOf() }
                            if (!bioList.contains(id)) bioList.add(id)
                        }
                        linkUndirected(id, fId)
                    }
                    if (mId != null && cleanPersonById.containsKey(mId)) {
                        val allList = allChildren.getOrPut(mId) { mutableListOf() }
                        if (!allList.contains(id)) allList.add(id)
                        if (isMBio) {
                            val bioList = bioChildren.getOrPut(mId) { mutableListOf() }
                            if (!bioList.contains(id)) bioList.add(id)
                        }
                        linkUndirected(id, mId)
                    }
                    if (adoptFId != null && cleanPersonById.containsKey(adoptFId)) {
                        val allList = allChildren.getOrPut(adoptFId) { mutableListOf() }
                        if (!allList.contains(id)) allList.add(id)
                        linkUndirected(id, adoptFId)
                    }
                    if (adoptMId != null && cleanPersonById.containsKey(adoptMId)) {
                        val allList = allChildren.getOrPut(adoptMId) { mutableListOf() }
                        if (!allList.contains(id)) allList.add(id)
                        linkUndirected(id, adoptMId)
                    }
                    for (spId in validSpouseIds) {
                        if (cleanPersonById.containsKey(spId)) {
                            spousesById.getOrPut(id) { mutableSetOf() }.add(spId)
                            spousesById.getOrPut(spId) { mutableSetOf() }.add(id)
                            linkUndirected(id, spId)
                        }
                    }
                }

                // Symmetrize GraphNode.spouseIds so reciprocal spouse checks stay consistent in O(1)
                for ((id, spSet) in spousesById) {
                    val existing = nodeById[id] ?: continue
                    val mergedSp = spSet.toList()
                    if (existing.spouseIds.size != mergedSp.size) {
                        nodeById[id] = existing.copy(spouseIds = mergedSp)
                    }
                }

                // Connected components (family islands across any blood, marriage, or legal link)
                val islandComponentById = HashMap<String, Int>(nodeById.size)
                val islandSizes = HashMap<Int, Int>()
                var nextIslandId = 1
                val queue = ArrayDeque<String>()
                for (id in nodeById.keys) {
                    if (islandComponentById.containsKey(id)) continue
                    val compId = nextIslandId++
                    var count = 0
                    islandComponentById[id] = compId
                    queue.add(id)
                    while (queue.isNotEmpty()) {
                        val cur = queue.removeFirst()
                        count++
                        undirectedAdj[cur]?.forEach { nbr ->
                            if (!islandComponentById.containsKey(nbr)) {
                                islandComponentById[nbr] = compId
                                queue.add(nbr)
                            }
                        }
                    }
                    islandSizes[compId] = count
                }

                return BloodlineGraphSnapshot(
                    nodeById = nodeById,
                    personById = cleanPersonById,
                    canonicalIdMap = canonicalIdMap,
                    bioChildrenByParentId = bioChildren,
                    allChildrenByParentId = allChildren,
                    spousesById = spousesById,
                    islandComponentById = islandComponentById,
                    islandSizes = islandSizes,
                    brokenLinksByNodeId = brokenLinksByNodeId
                )
            }

            fun fromPersons(persons: Collection<Person>): BloodlineGraphSnapshot {
                val map = LinkedHashMap<String, Person>(persons.size)
                for (p in persons) {
                    if (p.id.isNotBlank()) map[p.id] = p
                }
                return fromPersonMap(map)
            }
        }
    }

    /**
     * Live state carried along each upward/downward biological hop.
     */
    data class TraversalState(
        val currentNodeId: String,
        val pathNodeIds: List<String>,
        val edgeDirections: List<EdgeDirection>,
        val distance: Int,
        val bloodFactor: Double,
        val lineageSide: LineageSide
    )

    data class PairTraceAnalysis(
        val isBiologicalBloodRelated: Boolean,
        val sharedBloodPercentage: Double,
        val minimalDistanceA: Int,
        val minimalDistanceB: Int,
        val primaryIsLineal: Boolean,
        val primaryPeakAncestor: Person?,
        val coEqualPeakAncestors: List<Person>,
        val primaryPathFromA: List<Person>,
        val primaryPathFromB: List<Person>,
        val lineageSide: String,
        val confidenceScore: Int,
        val confidenceSummary: String,
        val missingParentHints: List<String>,
        val allBloodlineRoutes: List<BloodlineRoute>,
        val inspectedNodes: List<InspectedNodeEvidence>,
        val sharedDescendants: List<Person>,
        val compoundRoles: List<String>,
        val isDisconnectedBranch: Boolean,
        val disconnectedBranchNote: String,
        val hasConfirmedDifferentOtherParents: Boolean,
        val brokenLinkWarnings: List<String> = emptyList()
    )

    data class ScannedRelativeEntry(
        val person: Person,
        val isBloodRelated: Boolean,
        val relationshipLabel: String,
        val category: String,
        val civilDegree: Int,
        val sharedBloodPercentage: Double,
        val lineageSide: String,
        val confidenceScore: Int,
        val sharedAncestorId: String? = null,
        val stepsUp: Int = 0,
        val stepsDown: Int = 0,
        val stepNodeIds: List<String> = emptyList()
    )

    data class WholeBloodlineScan(
        val focalPerson: Person,
        val directAscendants: List<ScannedRelativeEntry>,
        val directDescendants: List<ScannedRelativeEntry>,
        val collateralWithin4thDegree: List<ScannedRelativeEntry>,
        val collateralBeyond4thDegree: List<ScannedRelativeEntry>,
        val nonBloodlineMembers: List<ScannedRelativeEntry>,
        val totalScanned: Int,
        val batchesCompleted: Int,
        val wasCanceled: Boolean
    ) {
        val allBloodRelatives: List<ScannedRelativeEntry>
            get() = directAscendants + directDescendants + collateralWithin4thDegree + collateralBeyond4thDegree
        val bloodlineMapById: Map<String, ScannedRelativeEntry>
            get() = (allBloodRelatives + nonBloodlineMembers).associateBy { it.person.id }
    }

    /**
     * Permanent hard biological gate: returns true ONLY when a parent-child edge is biological.
     * Legacy "Adoptive" and "Step" links always return false (0% biological blood transfer).
     */
    fun isBiologicalEdge(relType: String?): Boolean {
        return relType.isNullOrBlank() || relType.trim().equals("Biological", ignoreCase = true)
    }

    /**
     * Collects ALL upward simple biological paths from [startId] (including distance-0 self path [startId])
     * using per-path cycle detection rather than global node locking, so overlapping/converging
     * bloodlines (double cousins, cousin-marriage pedigree collapse, compound lineal diamonds)
     * are preserved up to [maxDepth].
     */
    fun findAllBiologicalAncestorStates(
        startId: String,
        snapshot: BloodlineGraphSnapshot,
        maxDepth: Int = MAX_GENERATION_DEPTH,
        cancelToken: AtomicBoolean = AtomicBoolean(false)
    ): Map<String, List<TraversalState>> {
        val resolvedStart = snapshot.resolveId(startId) ?: return emptyMap()
        if (!snapshot.nodeById.containsKey(resolvedStart)) return emptyMap()

        val result = HashMap<String, MutableList<TraversalState>>()
        val queue = ArrayDeque<TraversalState>()

        val selfState = TraversalState(
            currentNodeId = resolvedStart,
            pathNodeIds = listOf(resolvedStart),
            edgeDirections = listOf(EdgeDirection.START),
            distance = 0,
            bloodFactor = 1.0,
            lineageSide = LineageSide.DIRECT_LINEAL
        )
        result.getOrPut(resolvedStart) { mutableListOf() }.add(selfState)
        queue.add(selfState)

        var explored = 0
        while (queue.isNotEmpty() && !cancelToken.get() && explored < MAX_STATES_EXPLORED) {
            val cur = queue.removeFirst()
            explored++
            if (cur.distance >= maxDepth) continue

            val node = snapshot.nodeById[cur.currentNodeId] ?: continue

            val nextSteps = ArrayList<Triple<String, EdgeDirection, LineageSide>>(2)
            val addedFatherBio = node.hasBioFather && snapshot.nodeById.containsKey(node.fatherId)
            if (addedFatherBio) {
                val fId = node.fatherId!!
                val side = if (cur.distance == 0) LineageSide.PATERNAL else cur.lineageSide
                nextSteps.add(Triple(fId, EdgeDirection.UP_FATHER, side))
            }
            if (node.hasBioMother) {
                val mId = node.motherId!!
                if (snapshot.nodeById.containsKey(mId) && (!addedFatherBio || mId != node.fatherId)) {
                    val side = if (cur.distance == 0) LineageSide.MATERNAL else cur.lineageSide
                    nextSteps.add(Triple(mId, EdgeDirection.UP_MOTHER, side))
                }
            }

            for ((parentId, dir, side) in nextSteps) {
                // Per-path cycle guard (never corrupts sibling/parallel routes!)
                if (cur.pathNodeIds.contains(parentId)) continue
                val existingCount = result[parentId]?.size ?: 0
                if (existingCount >= MAX_PATHS_PER_PERSON) continue

                val nextState = TraversalState(
                    currentNodeId = parentId,
                    pathNodeIds = cur.pathNodeIds + parentId,
                    edgeDirections = cur.edgeDirections + dir,
                    distance = cur.distance + 1,
                    bloodFactor = cur.bloodFactor * 0.5,
                    lineageSide = side
                )
                result.getOrPut(parentId) { mutableListOf() }.add(nextState)
                queue.add(nextState)
            }
        }
        return result
    }

    /**
     * Backward-compatible single-shortest-path ancestor map preserving AncestorFinder contract.
     */
    fun findNearestBiologicalAncestors(
        personId: String,
        personMap: Map<String, Person>,
        maxDepth: Int = MAX_GENERATION_DEPTH
    ): Map<String, Pair<Int, List<Person>>> {
        val snapshot = BloodlineGraphSnapshot.fromPersonMap(personMap)
        val allStates = findAllBiologicalAncestorStates(personId, snapshot, maxDepth)
        val out = LinkedHashMap<String, Pair<Int, List<Person>>>()
        val resolvedSelf = snapshot.resolveId(personId)
        for ((ancId, states) in allStates) {
            if (ancId == resolvedSelf) continue
            val best = states.minByOrNull { it.distance } ?: continue
            val personList = best.pathNodeIds.mapNotNull { snapshot.getPerson(it) }
            if (personList.isNotEmpty()) {
                out[ancId] = best.distance to personList
            }
        }
        return out
    }

    /**
     * Performs complete State-Carrying Multi-Path Tracing & Vital-Neighbor Harvesting between [personAId] and [personBId].
     */
    fun tracePair(
        personAId: String,
        personBId: String,
        snapshot: BloodlineGraphSnapshot,
        cancelToken: AtomicBoolean = AtomicBoolean(false),
        classifier: RelationshipClassifier = RelationshipClassifier()
    ): PairTraceAnalysis {
        val idA = snapshot.resolveId(personAId) ?: personAId
        val idB = snapshot.resolveId(personBId) ?: personBId
        val personA = snapshot.getPerson(idA) ?: throw IllegalArgumentException("Person A ($personAId) not found.")
        val personB = snapshot.getPerson(idB) ?: throw IllegalArgumentException("Person B ($personBId) not found.")

        if (idA == idB) {
            return emptyNonBloodAnalysis(
                snapshot = snapshot,
                idA = idA,
                idB = idB,
                sharedDescendants = emptyList(),
                confidenceSummary = "Same individual selected.",
                extraBrokenWarnings = snapshot.brokenLinksByNodeId[idA].orEmpty()
            )
        }

        val ancStatesA = findAllBiologicalAncestorStates(idA, snapshot, MAX_GENERATION_DEPTH, cancelToken)
        val ancStatesB = findAllBiologicalAncestorStates(idB, snapshot, MAX_GENERATION_DEPTH, cancelToken)

        // Detect any circular parent-child loops along either upward branch so cycles cannot double-count blood %
        val reachableAncNodes = ancStatesA.keys + ancStatesB.keys
        val cycleNodeIds = findCycleNodesInSubgraph(reachableAncNodes, snapshot)
        val isDirectReciprocalCycle = ancStatesA.containsKey(idB) && ancStatesB.containsKey(idA)
        val runtimeBrokenWarnings = mutableListOf<String>()
        if (isDirectReciprocalCycle) {
            runtimeBrokenWarnings.add(
                "Circular parent-child loop detected between ${personA.firstName} ${personA.lastName} and ${personB.firstName} ${personB.lastName}. Fix this loop in Tree Health."
            )
        } else if (cycleNodeIds.isNotEmpty()) {
            val sampleNames = cycleNodeIds.take(2).mapNotNull { snapshot.getPerson(it)?.firstName }.joinToString(" & ")
            val suffix = if (sampleNames.isNotBlank()) " involving $sampleNames" else ""
            runtimeBrokenWarnings.add("Circular parent-child loop detected along this branch$suffix. Fix this loop in Tree Health.")
        }

        val sharedAncestorIds = ancStatesA.keys.intersect(ancStatesB.keys)

        // Collect all Minimal Independent Biological Routes (Trap #1: never double-count above an already-shared ancestor!)
        data class CandidateRoute(
            val peakId: String,
            val stateA: TraversalState,
            val stateB: TraversalState,
            val totalDistance: Int,
            val isLineal: Boolean
        )

        val candidates = ArrayList<CandidateRoute>()
        for (peakId in sharedAncestorIds) {
            val pathsA = ancStatesA[peakId].orEmpty()
            val pathsB = ancStatesB[peakId].orEmpty()
            for (sA in pathsA) {
                for (sB in pathsB) {
                    if (sA.distance == 0 && sB.distance == 0) continue
                    // Minimal Independent-Path Check:
                    // PathA and PathB must intersect ONLY at peakId!
                    val intermediatesA = sA.pathNodeIds.dropLast(1).toHashSet()
                    val intersectsBelowPeak = sB.pathNodeIds.dropLast(1).any { intermediatesA.contains(it) }
                    if (!intersectsBelowPeak) {
                        // Also check whether sB enters sA's trail or sA enters sB's trail prior to peakId
                        val sASetExceptPeak = sA.pathNodeIds.dropLast(1).toHashSet()
                        val sBSetExceptPeak = sB.pathNodeIds.dropLast(1).toHashSet()
                        if (!sASetExceptPeak.contains(idB) || sB.distance == 0) {
                            if (!sBSetExceptPeak.contains(idA) || sA.distance == 0) {
                                candidates.add(
                                    CandidateRoute(
                                        peakId = peakId,
                                        stateA = sA,
                                        stateB = sB,
                                        totalDistance = sA.distance + sB.distance,
                                        isLineal = (sA.distance == 0 || sB.distance == 0)
                                    )
                                )
                            }
                        }
                    }
                }
            }
        }

        val filteredCandidates = if (isDirectReciprocalCycle) {
            val minDistAB = ancStatesA[idB]?.minOfOrNull { it.distance } ?: Int.MAX_VALUE
            val minDistBA = ancStatesB[idA]?.minOfOrNull { it.distance } ?: Int.MAX_VALUE
            val preferredPeak = when {
                minDistAB < minDistBA -> idB
                minDistBA < minDistAB -> idA
                else -> minOf(idA, idB)
            }
            candidates.filter { it.peakId == preferredPeak }.ifEmpty { candidates }
        } else {
            candidates
        }

        // Deduplicate identical node-pair trails (and identical unordered vertex sets caused by higher-up cycles)
        val sortedCandidates = filteredCandidates
            .sortedWith(compareBy<CandidateRoute> { it.totalDistance }.thenByDescending { it.isLineal }.thenBy { it.peakId })
        val cycleSafeCandidates = if (cycleNodeIds.isNotEmpty()) {
            val seenCycleVertexSets = HashSet<Set<String>>()
            sortedCandidates.filter { c ->
                val touchesCycle = c.stateA.pathNodeIds.any { it in cycleNodeIds } || c.stateB.pathNodeIds.any { it in cycleNodeIds }
                if (!touchesCycle) true
                else seenCycleVertexSets.add((c.stateA.pathNodeIds + c.stateB.pathNodeIds).toSet())
            }
        } else {
            sortedCandidates
        }

        val distinctRoutes = cycleSafeCandidates
            .distinctBy { c -> c.stateA.pathNodeIds.joinToString(">") + "|" + c.stateB.pathNodeIds.joinToString(">") }
            .take(MAX_INDEPENDENT_ROUTES)

        if (distinctRoutes.isEmpty()) {
            // Check downward shared biological descendants (Unmarried / Unlinked Co-Parents & Co-Grandparents!)
            val sharedDescendants = findSharedBiologicalDescendants(idA, idB, snapshot)
            val touchedIds = (listOf(idA, idB) + reachableAncNodes + sharedDescendants.map { it.id }).distinct()
            val aggregatedBroken = (runtimeBrokenWarnings + touchedIds.flatMap { snapshot.brokenLinksByNodeId[it].orEmpty() }).distinct()
            return emptyNonBloodAnalysis(
                snapshot = snapshot,
                idA = idA,
                idB = idB,
                sharedDescendants = sharedDescendants,
                confidenceSummary = if (sharedDescendants.isNotEmpty()) {
                    "0% Biological Bloodline between partners, connected through ${sharedDescendants.size} shared biological descendant(s)."
                } else {
                    "No biological ancestor paths exist between ${personA.firstName} and ${personB.firstName}."
                },
                extraBrokenWarnings = aggregatedBroken
            )
        }

        // Convert to rich BloodlineRoute models + compute exact Wright Shared Blood %
        val bloodRoutes = distinctRoutes.map { r ->
            val peakPerson = snapshot.getPerson(r.peakId)!!
            val pListA = r.stateA.pathNodeIds.mapNotNull { snapshot.getPerson(it) }
            val pListB = r.stateB.pathNodeIds.mapNotNull { snapshot.getPerson(it) }
            val cls = classifier.classify(r.stateA.distance, r.stateB.distance, r.isLineal)
            val routeBloodPct = (0.5.pow(r.totalDistance) * 100.0)
            val routeSide = resolveRouteLineageSide(r.stateA, r.stateB, personA, personB, snapshot)
            val directedGender = personB.gender
            BloodlineRoute(
                peakAncestor = peakPerson,
                pathFromA = pListA,
                pathFromB = pListB,
                distanceA = r.stateA.distance,
                distanceB = r.stateB.distance,
                degreeOfConsanguinity = cls.degree,
                bloodContributionPercentage = roundBloodPct(routeBloodPct),
                lineageSide = routeSide,
                relationshipLabel = formatDirectedRouteLabel(r.stateA.distance, r.stateB.distance, r.isLineal, cls.label, directedGender),
                isLineal = r.isLineal
            )
        }

        val totalBloodPct = roundBloodPct((bloodRoutes.sumOf { 0.5.pow(it.distanceA + it.distanceB) } * 100.0).coerceAtMost(100.0))

        // Identify primary closest route + co-equal peak ancestors
        val primaryRoute = bloodRoutes.first()
        val bestDA = primaryRoute.distanceA
        val bestDB = primaryRoute.distanceB
        val bestIsLineal = primaryRoute.isLineal

        val coEqualPeaks = if (bestIsLineal) {
            listOf(primaryRoute.peakAncestor)
        } else {
            bloodRoutes
                .filter { !it.isLineal && it.distanceA == bestDA && it.distanceB == bestDB }
                .map { it.peakAncestor }
                .distinctBy { it.id }
                .sortedWith(
                    compareBy<Person> { p ->
                        when {
                            p.gender.equals("Male", ignoreCase = true) -> 0
                            p.gender.equals("Female", ignoreCase = true) -> 1
                            else -> 2
                        }
                    }.thenBy { it.firstName }
                )
                .ifEmpty { listOf(primaryRoute.peakAncestor) }
        }

        val primaryPeak = coEqualPeaks.first()
        val chosenPrimaryRoute = bloodRoutes.firstOrNull { it.peakAncestor.id == primaryPeak.id && it.distanceA == bestDA && it.distanceB == bestDB }
            ?: primaryRoute

        // Aggregate overall lineage side across all discovered independent routes
        val sideSet = bloodRoutes.map { it.lineageSide }.toSet()
        val aggregatedLineageSide = when {
            bestDA == 0 && bloodRoutes.size == 1 -> LineageSide.DIRECT_LINEAL.displayLabel
            sideSet.contains(LineageSide.BOTH_SIDES.displayLabel) -> LineageSide.BOTH_SIDES.displayLabel
            sideSet.any { it.contains("Paternal", ignoreCase = true) } &&
                sideSet.any { it.contains("Maternal", ignoreCase = true) } -> LineageSide.BOTH_SIDES.displayLabel
            else -> chosenPrimaryRoute.lineageSide
        }

        // Compound overlapping role labels (e.g., Father 1° 50% + Grandfather 2° 25%, or 3/4 Siblings: Siblings 2° 25% + First Cousins 4° 12.5%)
        val groupedDegreePatterns = bloodRoutes
            .groupBy { "${it.isLineal}:${it.distanceA}:${it.distanceB}" }
        val compoundRoles = if (groupedDegreePatterns.size >= 2) {
            groupedDegreePatterns.values.map { group ->
                val rep = group.first()
                val combinedPct = roundBloodPct(group.sumOf { it.bloodContributionPercentage })
                "${rep.relationshipLabel} (${rep.degreeOfConsanguinity}° · ${formatPct(combinedPct)}%)"
            }
        } else {
            emptyList()
        }

        // Run Vital-Neighbor Harvester (3-Way Full/Half/Missing-Parent Check + Node Context Logs)
        val harvestResult = harvestVitalNeighborEvidence(
            primaryRoute = chosenPrimaryRoute,
            allRoutes = bloodRoutes,
            coEqualPeaks = coEqualPeaks,
            totalBloodPct = totalBloodPct,
            snapshot = snapshot
        )

        val tracedNodeIds = (
            listOf(idA, idB) +
                bloodRoutes.flatMap { r -> r.pathFromA.map { it.id } + r.pathFromB.map { it.id } } +
                reachableAncNodes
            ).distinct()
        val aggregatedBrokenWarnings = (
            runtimeBrokenWarnings +
                tracedNodeIds.flatMap { snapshot.brokenLinksByNodeId[it].orEmpty() }
            ).distinct()

        return PairTraceAnalysis(
            isBiologicalBloodRelated = true,
            sharedBloodPercentage = totalBloodPct,
            minimalDistanceA = bestDA,
            minimalDistanceB = bestDB,
            primaryIsLineal = bestIsLineal,
            primaryPeakAncestor = primaryPeak,
            coEqualPeakAncestors = coEqualPeaks,
            primaryPathFromA = chosenPrimaryRoute.pathFromA,
            primaryPathFromB = chosenPrimaryRoute.pathFromB,
            lineageSide = aggregatedLineageSide,
            confidenceScore = harvestResult.confidenceScore,
            confidenceSummary = harvestResult.confidenceSummary,
            missingParentHints = harvestResult.missingParentHints,
            allBloodlineRoutes = bloodRoutes,
            inspectedNodes = harvestResult.inspectedNodes,
            sharedDescendants = emptyList(),
            compoundRoles = compoundRoles,
            isDisconnectedBranch = false,
            disconnectedBranchNote = "",
            hasConfirmedDifferentOtherParents = harvestResult.hasConfirmedDifferentOtherParents,
            brokenLinkWarnings = aggregatedBrokenWarnings
        )
    }

    /**
     * Chunked 1-to-All Whole-Tree Bloodline Scanner processing in safe 250-node batches.
     * Pre-discovers biological blood candidates in a single downward wave from the focal subject's
     * biological ancestors so non-bloodline branches evaluate in O(1) with zero Main-Thread stalls.
     */
    fun scanWholeBloodlineBatched(
        focalPersonId: String,
        snapshot: BloodlineGraphSnapshot,
        cancelToken: AtomicBoolean = AtomicBoolean(false),
        onProgress: ((batchesDone: Int, totalBatches: Int, nodesScanned: Int) -> Unit)? = null
    ): WholeBloodlineScan {
        val idFocal = snapshot.resolveId(focalPersonId) ?: focalPersonId
        val focalPerson = snapshot.getPerson(idFocal)
            ?: throw IllegalArgumentException("Focal person ($focalPersonId) not found.")

        // 1. Discover ALL biological ancestors of focal subject ONCE
        val ancStatesFocal = findAllBiologicalAncestorStates(idFocal, snapshot, MAX_GENERATION_DEPTH, cancelToken)

        // 2. Single downward wave from those biological ancestors -> exact set of blood candidates + downward paths
        // Map: candidateId -> Map<peakId, List<List<String> (path from candidate up to peakId)>>
        val downTrailsByCandidate = HashMap<String, HashMap<String, MutableList<List<String>>>>()
        data class DownStep(
            val currentId: String,
            val peakId: String,
            val depth: Int,
            val pathFromTarget: List<String> // ordered [target, ..., peak]
        )

        val downQueue = ArrayDeque<DownStep>()
        for (ancId in ancStatesFocal.keys) {
            if (cancelToken.get()) break
            downTrailsByCandidate
                .getOrPut(ancId) { HashMap() }
                .getOrPut(ancId) { mutableListOf() }
                .add(listOf(ancId))
            downQueue.add(DownStep(currentId = ancId, peakId = ancId, depth = 0, pathFromTarget = listOf(ancId)))
        }

        val maxDownStates = maxOf(MAX_STATES_EXPLORED * 4, snapshot.nodeById.size * 2)
        var downExplored = 0
        while (downQueue.isNotEmpty() && !cancelToken.get() && downExplored < maxDownStates) {
            val cur = downQueue.removeFirst()
            downExplored++
            if (cur.depth >= MAX_GENERATION_DEPTH) continue

            val bioChildren = snapshot.bioChildrenByParentId[cur.currentId] ?: continue
            for (childId in bioChildren) {
                if (cur.pathFromTarget.contains(childId)) continue
                val childBucket = downTrailsByCandidate
                    .getOrPut(childId) { HashMap() }
                    .getOrPut(cur.peakId) { mutableListOf() }
                if (childBucket.size >= MAX_PATHS_PER_PERSON) continue

                val nextPath = listOf(childId) + cur.pathFromTarget
                childBucket.add(nextPath)
                downQueue.add(DownStep(currentId = childId, peakId = cur.peakId, depth = cur.depth + 1, pathFromTarget = nextPath))
            }
        }

        // Precompute direct co-parent IDs in O(1) for non-bloodline labeling
        val focalCoParentIds = HashSet<String>()
        val focalNode = snapshot.nodeById[idFocal]
        for (childId in snapshot.bioChildrenByParentId[idFocal].orEmpty()) {
            val cNode = snapshot.nodeById[childId] ?: continue
            cNode.fatherId?.takeIf { it != idFocal && cNode.isFatherBiological }?.let { focalCoParentIds.add(it) }
            cNode.motherId?.takeIf { it != idFocal && cNode.isMotherBiological }?.let { focalCoParentIds.add(it) }
        }
        val focalSpouses = snapshot.spousesById[idFocal].orEmpty()

        val focalPersonObj = focalNode?.let { snapshot.getPerson(it.id) }
        val candidates = snapshot.nodeById.keys.filter { it != idFocal }
        val totalNodes = candidates.size
        val totalBatches = if (totalNodes == 0) 1 else ((totalNodes + BATCH_SIZE - 1) / BATCH_SIZE)

        val ascendants = mutableListOf<ScannedRelativeEntry>()
        val descendants = mutableListOf<ScannedRelativeEntry>()
        val collatWithin4 = mutableListOf<ScannedRelativeEntry>()
        val collatBeyond4 = mutableListOf<ScannedRelativeEntry>()
        val nonBlood = mutableListOf<ScannedRelativeEntry>()

        val classifier = RelationshipClassifier()
        var scannedCount = 0
        var batchesCompleted = 0

        for (startIdx in candidates.indices step BATCH_SIZE) {
            if (cancelToken.get()) {
                return WholeBloodlineScan(
                    focalPerson = focalPerson,
                    directAscendants = ascendants,
                    directDescendants = descendants,
                    collateralWithin4thDegree = collatWithin4,
                    collateralBeyond4thDegree = collatBeyond4,
                    nonBloodlineMembers = nonBlood,
                    totalScanned = scannedCount,
                    batchesCompleted = batchesCompleted,
                    wasCanceled = true
                )
            }

            val endIdx = minOf(startIdx + BATCH_SIZE, totalNodes)
            for (i in startIdx until endIdx) {
                if (cancelToken.get()) break
                val otherId = candidates[i]
                val otherPerson = snapshot.getPerson(otherId) ?: continue
                scannedCount++

                val peakMapForOther = downTrailsByCandidate[otherId]
                val entry = if (peakMapForOther.isNullOrEmpty()) {
                    ScannedRelativeEntry(
                        person = otherPerson,
                        isBloodRelated = false,
                        relationshipLabel = resolveNonBloodShortLabelFast(
                            focalNode = focalNode,
                            otherId = otherId,
                            otherNode = snapshot.nodeById[otherId],
                            focalSpouses = focalSpouses,
                            focalCoParentIds = focalCoParentIds,
                            focalPerson = focalPersonObj,
                            otherPerson = snapshot.getPerson(otherId)
                        ),
                        category = "Non-Bloodline",
                        civilDegree = 0,
                        sharedBloodPercentage = 0.0,
                        lineageSide = LineageSide.NONE.displayLabel,
                        confidenceScore = 100
                    )
                } else {
                    evaluateCandidateFromDownTrails(
                        idFocal = idFocal,
                        focalPerson = focalPerson,
                        ancStatesFocal = ancStatesFocal,
                        otherId = otherId,
                        otherPerson = otherPerson,
                        peakMapForOther = peakMapForOther,
                        snapshot = snapshot,
                        classifier = classifier,
                        focalNode = focalNode,
                        focalSpouses = focalSpouses,
                        focalCoParentIds = focalCoParentIds
                    )
                }

                when {
                    !entry.isBloodRelated -> nonBlood.add(entry)
                    entry.category == "Lineal_Asc" -> ascendants.add(entry)
                    entry.category == "Lineal_Desc" -> descendants.add(entry)
                    entry.civilDegree in 1..4 -> collatWithin4.add(entry)
                    else -> collatBeyond4.add(entry)
                }
            }
            batchesCompleted++
            onProgress?.invoke(batchesCompleted, totalBatches, scannedCount)
        }

        val comparator = compareBy<ScannedRelativeEntry> { it.civilDegree }
            .thenByDescending { it.sharedBloodPercentage }
            .thenBy { it.person.firstName }

        return WholeBloodlineScan(
            focalPerson = focalPerson,
            directAscendants = ascendants.map { it.copy(category = "Lineal") }.sortedWith(comparator),
            directDescendants = descendants.map { it.copy(category = "Lineal") }.sortedWith(comparator),
            collateralWithin4thDegree = collatWithin4.sortedWith(comparator),
            collateralBeyond4thDegree = collatBeyond4.sortedWith(comparator),
            nonBloodlineMembers = nonBlood.sortedBy { it.person.firstName },
            totalScanned = scannedCount,
            batchesCompleted = batchesCompleted,
            wasCanceled = cancelToken.get()
        )
    }

    // -------------------------------------------------------------------------
    // INTERNAL HARVESTER & CLASSIFICATION HELPERS
    // -------------------------------------------------------------------------

    private data class HarvestOutput(
        val confidenceScore: Int,
        val confidenceSummary: String,
        val missingParentHints: List<String>,
        val inspectedNodes: List<InspectedNodeEvidence>,
        val hasConfirmedDifferentOtherParents: Boolean
    )

    private fun harvestVitalNeighborEvidence(
        primaryRoute: BloodlineRoute,
        allRoutes: List<BloodlineRoute>,
        coEqualPeaks: List<Person>,
        totalBloodPct: Double,
        snapshot: BloodlineGraphSnapshot
    ): HarvestOutput {
        val hints = mutableListOf<String>()
        var penalty = 0
        var hasConfirmedDifferentOther = false

        val personA = primaryRoute.pathFromA.first()
        val personB = primaryRoute.pathFromB.first()
        val secondaryRoutesCount = (allRoutes.size - 1).coerceAtLeast(0)

        // Trap #2: 3-Way Verifier at the primary branching junction (when Collateral with only 1 shared peak)
        if (!primaryRoute.isLineal && coEqualPeaks.size == 1 &&
            primaryRoute.distanceA >= 1 && primaryRoute.distanceB >= 1
        ) {
            val peakId = coEqualPeaks.first().id
            val branchChildA = primaryRoute.pathFromA.getOrNull(primaryRoute.distanceA - 1)
            val branchChildB = primaryRoute.pathFromB.getOrNull(primaryRoute.distanceB - 1)
            if (branchChildA != null && branchChildB != null) {
                val nodeA = snapshot.nodeById[branchChildA.id]
                val nodeB = snapshot.nodeById[branchChildB.id]
                if (nodeA != null && nodeB != null) {
                    val peakIsFatherOfA = nodeA.fatherId == peakId
                    val otherParentAId = if (peakIsFatherOfA) nodeA.motherId else nodeA.fatherId
                    val otherParentABio = if (peakIsFatherOfA) nodeA.isMotherBiological else nodeA.isFatherBiological
                    val otherSlotLabelA = if (peakIsFatherOfA) "mother" else "father"

                    val peakIsFatherOfB = nodeB.fatherId == peakId
                    val otherParentBId = if (peakIsFatherOfB) nodeB.motherId else nodeB.fatherId
                    val otherParentBBio = if (peakIsFatherOfB) nodeB.isMotherBiological else nodeB.isFatherBiological
                    val otherSlotLabelB = if (peakIsFatherOfB) "mother" else "father"

                    when {
                        otherParentAId == null || otherParentBId == null -> {
                            penalty += 25
                            if (otherParentAId == null) {
                                hints.add("Missing $otherSlotLabelA record on ${branchChildA.firstName} ${branchChildA.lastName}: add their $otherSlotLabelA to verify Full vs. Half Blood.")
                            }
                            if (otherParentBId == null) {
                                hints.add("Missing $otherSlotLabelB record on ${branchChildB.firstName} ${branchChildB.lastName}: add their $otherSlotLabelB to verify Full vs. Half Blood.")
                            }
                        }
                        otherParentAId != otherParentBId || !otherParentABio || !otherParentBBio -> {
                            hasConfirmedDifferentOther = true
                        }
                    }
                }
            }
        }

        // Inspect EVERY node along primaryRoute in order from Person A -> Peak -> Person B
        val orderedPathWithDirections = ArrayList<Pair<Person, Int>>() // Person to hopDistanceFromA
        primaryRoute.pathFromA.forEachIndexed { idx, p ->
            orderedPathWithDirections.add(p to idx)
        }
        val downFromPeak = primaryRoute.pathFromB.reversed().drop(1)
        downFromPeak.forEachIndexed { idx, p ->
            orderedPathWithDirections.add(p to (primaryRoute.distanceA + idx + 1))
        }

        val secondaryPathTargets = allRoutes
            .drop(1)
            .flatMap { r -> r.pathFromA.map { it.id } + r.pathFromB.map { it.id } }
            .toSet()

        val inspectedNodes = ArrayList<InspectedNodeEvidence>(orderedPathWithDirections.size)
        val peakIds = coEqualPeaks.map { it.id }.toSet()

        for (i in orderedPathWithDirections.indices) {
            val (p, totalHops) = orderedPathWithDirections[i]
            val node = snapshot.nodeById[p.id]
            val isPeak = peakIds.contains(p.id)
            val isStart = (p.id == personA.id && i == 0)
            val isTarget = (p.id == personB.id && i == orderedPathWithDirections.lastIndex)

            val kinshipLabel = when {
                isStart -> "Starting Individual (Person A)"
                i <= primaryRoute.distanceA -> {
                    val degUp = i
                    describeUpwardKinship(degUp, p.gender)
                }
                else -> {
                    val degDown = i - primaryRoute.distanceA
                    if (isTarget) {
                        if (primaryRoute.distanceA == 1 && degDown == 1 && hasConfirmedDifferentOther) {
                            val m = p.gender.equals("Male", ignoreCase = true)
                            val f = p.gender.equals("Female", ignoreCase = true)
                            val halfLabel = when {
                                m -> "Half-Brother"
                                f -> "Half-Sister"
                                else -> "Half-Sibling"
                            }
                            "${primaryRoute.degreeOfConsanguinity}° $halfLabel"
                        } else {
                            "${primaryRoute.degreeOfConsanguinity}° ${primaryRoute.relationshipLabel}"
                        }
                    } else {
                        describeCollateralStepFromA(
                            upFromA = primaryRoute.distanceA,
                            downFromPeak = degDown,
                            gender = p.gender,
                            isHalfBranch = hasConfirmedDifferentOther
                        )
                    }
                }
            }

            // Partner / spouse check on this node
            val partnerNotes = mutableListOf<String>()
            if (isPeak && coEqualPeaks.size >= 2) {
                val otherPartner = coEqualPeaks.firstOrNull { it.id != p.id }
                if (otherPartner != null) {
                    partnerNotes.add("Verified Dual Ancestor Couple with ${otherPartner.firstName} ${otherPartner.lastName} (confirms Full-Blood link).")
                }
            } else if (isPeak && hasConfirmedDifferentOther) {
                partnerNotes.add("Different co-parents confirmed under this ancestor — confirmed Half-Blood branch.")
            } else if (node != null && node.spouseIds.isNotEmpty()) {
                val spouseNames = node.spouseIds.mapNotNull { snapshot.nodeById[it]?.fullName }
                if (spouseNames.isNotEmpty()) {
                    partnerNotes.add("Spouse(s): ${spouseNames.joinToString(", ")} (0% Blood In-Law Anchor).")
                }
            }

            // Missing-parent and broken-link check along the path
            val brokenForNode = snapshot.brokenLinksByNodeId[p.id].orEmpty()
            var missingWarning: String? = brokenForNode.firstOrNull()
            if (brokenForNode.isNotEmpty()) {
                if (penalty == 0) penalty += 25
                hints.addAll(brokenForNode)
            }
            if (node != null && !isPeak) {
                val isAOrOnALeg = i < primaryRoute.distanceA
                val isBOrOnBLeg = i > primaryRoute.distanceA
                if (isAOrOnALeg || isBOrOnBLeg) {
                    if (!node.hasAnyFatherSlot && !node.hasAnyMotherSlot) {
                        // Top root of an unlinked branch—normal unless inside sibling check
                    } else if (!node.hasAnyFatherSlot || !node.hasAnyMotherSlot) {
                        val missingSide = if (!node.hasAnyFatherSlot) "father" else "mother"
                        if (missingWarning == null) {
                            missingWarning = "${p.firstName}'s $missingSide is not recorded yet."
                        }
                    }
                }
            }

            val secondaryNote = when {
                isStart && secondaryRoutesCount > 0 ->
                    "Connected to $secondaryRoutesCount additional biological path(s) contributing to ${formatPct(totalBloodPct)}% total shared blood."
                isTarget && p.isVerifiedConsanguineousBirth ->
                    "Legally Unacceptable · Pedigree Collapse: Close-family biological parents recorded without marriage (${p.consanguineousParentageNote})."
                secondaryPathTargets.contains(p.id) && secondaryRoutesCount > 0 ->
                    "Also participates in multi-path bloodline routes between ${personA.firstName} and ${personB.firstName}."
                else -> null
            }

            val hopBlood = if (isStart) 100.0 else if (isTarget) totalBloodPct else roundBloodPct(0.5.pow(totalHops) * 100.0)

            inspectedNodes.add(
                InspectedNodeEvidence(
                    person = p,
                    kinshipToPersonA = kinshipLabel,
                    bloodShareFromA = hopBlood,
                    lineageSide = primaryRoute.lineageSide,
                    connectedPartnerNote = partnerNotes.joinToString(" ").takeIf { it.isNotBlank() },
                    missingParentWarning = missingWarning,
                    secondaryBridgeNote = secondaryNote,
                    isPeakAncestor = isPeak
                )
            )
        }

        val finalScore = (100 - penalty).coerceIn(25, 100)
        val summary = when {
            finalScore == 100 && allRoutes.size >= 2 ->
                "100% Verified Multi-Path Trace (${allRoutes.size} independent biological paths inspected)."
            finalScore == 100 ->
                "100% Verified Bloodline (all connecting parent links complete)."
            else ->
                "$finalScore% Confidence — missing parent link(s) detected along a branching node."
        }

        return HarvestOutput(
            confidenceScore = finalScore,
            confidenceSummary = summary,
            missingParentHints = hints.distinct(),
            inspectedNodes = inspectedNodes,
            hasConfirmedDifferentOtherParents = hasConfirmedDifferentOther
        )
    }

    private fun evaluateCandidateFromDownTrails(
        idFocal: String,
        focalPerson: Person,
        ancStatesFocal: Map<String, List<TraversalState>>,
        otherId: String,
        otherPerson: Person,
        peakMapForOther: Map<String, List<List<String>>>,
        snapshot: BloodlineGraphSnapshot,
        classifier: RelationshipClassifier,
        focalNode: GraphNode?,
        focalSpouses: Set<String>,
        focalCoParentIds: Set<String>
    ): ScannedRelativeEntry {
        data class QuickRoute(
            val dA: Int,
            val dB: Int,
            val peakId: String,
            val sA: TraversalState,
            val pathB: List<String>,
            val isLineal: Boolean
        )

        val validRoutes = ArrayList<QuickRoute>()
        for ((peakId, pathsB) in peakMapForOther) {
            val pathsA = ancStatesFocal[peakId] ?: continue
            for (sA in pathsA) {
                for (pathB in pathsB) {
                    val dB = pathB.size - 1
                    if (sA.distance == 0 && dB == 0) continue
                    val interA = sA.pathNodeIds.dropLast(1).toHashSet()
                    if (pathB.dropLast(1).any { interA.contains(it) }) continue
                    if (sA.pathNodeIds.dropLast(1).contains(otherId) && dB > 0) continue
                    if (pathB.dropLast(1).contains(idFocal) && sA.distance > 0) continue
                    validRoutes.add(
                        QuickRoute(sA.distance, dB, peakId, sA, pathB, (sA.distance == 0 || dB == 0))
                    )
                }
            }
        }

        val uniqueRoutes = validRoutes
            .sortedWith(compareBy<QuickRoute> { it.dA + it.dB }.thenByDescending { it.isLineal })
            .distinctBy { "${it.sA.pathNodeIds.joinToString(">")}|${it.pathB.joinToString(">")}" }
            .take(MAX_INDEPENDENT_ROUTES)

        if (uniqueRoutes.isEmpty()) {
            return ScannedRelativeEntry(
                person = otherPerson,
                isBloodRelated = false,
                relationshipLabel = resolveNonBloodShortLabelFast(
                    focalNode = focalNode,
                    otherId = otherId,
                    otherNode = snapshot.nodeById[otherId],
                    focalSpouses = focalSpouses,
                    focalCoParentIds = focalCoParentIds,
                    focalPerson = focalPerson,
                    otherPerson = otherPerson
                ),
                category = "Non-Bloodline",
                civilDegree = 0,
                sharedBloodPercentage = 0.0,
                lineageSide = LineageSide.NONE.displayLabel,
                confidenceScore = 100
            )
        }

        val totalBloodPct = roundBloodPct((uniqueRoutes.sumOf { 0.5.pow(it.dA + it.dB) } * 100.0).coerceAtMost(100.0))
        val primary = uniqueRoutes.first()
        val cls = classifier.classify(primary.dA, primary.dB, primary.isLineal)
        val label = formatDirectedRouteLabel(primary.dA, primary.dB, primary.isLineal, cls.label, otherPerson.gender)

        var hasPaternal = false
        var hasMaternal = false
        for (r in uniqueRoutes) {
            if (r.sA.distance > 0) {
                when (r.sA.edgeDirections.getOrNull(1)) {
                    EdgeDirection.UP_FATHER -> hasPaternal = true
                    EdgeDirection.UP_MOTHER -> hasMaternal = true
                    else -> Unit
                }
            }
        }
        val side = when {
            hasPaternal && hasMaternal -> LineageSide.BOTH_SIDES.displayLabel
            hasPaternal -> LineageSide.PATERNAL.displayLabel
            hasMaternal -> LineageSide.MATERNAL.displayLabel
            else -> LineageSide.DIRECT_LINEAL.displayLabel
        }
        val cat = when {
            primary.isLineal && primary.dA > 0 -> "Lineal_Asc"
            primary.isLineal -> "Lineal_Desc"
            else -> "Collateral"
        }

        val orderedStepIds = primary.sA.pathNodeIds + primary.pathB.reversed().drop(1)

        return ScannedRelativeEntry(
            person = otherPerson,
            isBloodRelated = true,
            relationshipLabel = label,
            category = cat,
            civilDegree = cls.degree,
            sharedBloodPercentage = totalBloodPct,
            lineageSide = side,
            confidenceScore = 100,
            sharedAncestorId = primary.peakId,
            stepsUp = primary.dA,
            stepsDown = primary.dB,
            stepNodeIds = orderedStepIds
        )
    }

    private fun resolveNonBloodShortLabelFast(
        focalNode: GraphNode?,
        otherId: String,
        otherNode: GraphNode?,
        focalSpouses: Set<String>,
        focalCoParentIds: Set<String>,
        focalPerson: Person? = null,
        otherPerson: Person? = null
    ): String {
        if (focalSpouses.contains(otherId)) return "Spouse / Partner (0% Blood)"
        if (focalNode != null && (focalNode.fatherId == otherId || focalNode.motherId == otherId ||
                focalNode.adoptiveFatherId == otherId || focalNode.adoptiveMotherId == otherId)) {
            val isAdoptiveParent = focalPerson?.hasAdoptiveParent(otherId) == true ||
                focalNode.adoptiveFatherId == otherId || focalNode.adoptiveMotherId == otherId
            return if (isAdoptiveParent) "Adoptive Parent (0% Blood)" else "Step-Parent (0% Blood)"
        }
        if (otherNode != null && focalNode != null && (otherNode.fatherId == focalNode.id || otherNode.motherId == focalNode.id ||
                otherNode.adoptiveFatherId == focalNode.id || otherNode.adoptiveMotherId == focalNode.id)) {
            val isAdoptiveChild = otherPerson?.hasAdoptiveParent(focalNode.id) == true ||
                otherNode.adoptiveFatherId == focalNode.id || otherNode.adoptiveMotherId == focalNode.id
            return if (isAdoptiveChild) "Adopted Child (0% Blood)" else "Step-Child (0% Blood)"
        }
        if (focalCoParentIds.contains(otherId)) {
            return "Biological Co-Parent (0% Blood)"
        }
        return "In-Law / Non-Bloodline (0% Blood)"
    }

    /**
     * Discovers any shared biological children / grandchildren below two individuals who may have
     * no upward common ancestors or spouse record.
     */
    fun findSharedBiologicalDescendants(
        idA: String,
        idB: String,
        snapshot: BloodlineGraphSnapshot,
        maxDownDepth: Int = 3
    ): List<Person> {
        fun collectDescendants(startId: String): Set<String> {
            val desc = LinkedHashSet<String>()
            val queue = ArrayDeque<Pair<String, Int>>()
            queue.add(startId to 0)
            while (queue.isNotEmpty()) {
                val (cur, d) = queue.removeFirst()
                if (d >= maxDownDepth) continue
                snapshot.bioChildrenByParentId[cur]?.forEach { childId ->
                    if (childId != startId && desc.add(childId)) {
                        queue.add(childId to (d + 1))
                    }
                }
            }
            return desc
        }

        val descA = collectDescendants(idA)
        val descB = collectDescendants(idB)
        return descA.intersect(descB).mapNotNull { snapshot.getPerson(it) }
    }

    private fun resolveRouteLineageSide(
        stateA: TraversalState,
        stateB: TraversalState,
        personA: Person,
        personB: Person,
        snapshot: BloodlineGraphSnapshot
    ): String {
        if (stateA.distance == 0 || stateB.distance == 0) {
            if (stateA.distance > 0) {
                return when (stateA.edgeDirections.getOrNull(1)) {
                    EdgeDirection.UP_FATHER -> LineageSide.PATERNAL.displayLabel
                    EdgeDirection.UP_MOTHER -> LineageSide.MATERNAL.displayLabel
                    else -> LineageSide.DIRECT_LINEAL.displayLabel
                }
            }
            return LineageSide.DIRECT_LINEAL.displayLabel
        }
        return when (stateA.edgeDirections.getOrNull(1)) {
            EdgeDirection.UP_FATHER -> LineageSide.PATERNAL.displayLabel
            EdgeDirection.UP_MOTHER -> LineageSide.MATERNAL.displayLabel
            else -> LineageSide.DIRECT_LINEAL.displayLabel
        }
    }

    private fun findCycleNodesInSubgraph(
        nodeIds: Set<String>,
        snapshot: BloodlineGraphSnapshot
    ): Set<String> {
        if (nodeIds.isEmpty()) return emptySet()
        val color = HashMap<String, Int>(nodeIds.size) // 0=unvisited, 1=visiting, 2=done
        val stack = ArrayList<String>()
        val inCycle = HashSet<String>()

        fun dfs(u: String) {
            color[u] = 1
            stack.add(u)
            val node = snapshot.nodeById[u]
            if (node != null) {
                val parents = buildList {
                    if (node.hasBioFather && node.fatherId != null && node.fatherId in nodeIds) add(node.fatherId)
                    if (node.hasBioMother && node.motherId != null && node.motherId != node.fatherId && node.motherId in nodeIds) add(node.motherId)
                }
                for (pId in parents) {
                    when (color[pId] ?: 0) {
                        1 -> {
                            val idx = stack.lastIndexOf(pId)
                            if (idx >= 0) {
                                for (k in idx until stack.size) {
                                    inCycle.add(stack[k])
                                }
                            }
                        }
                        0 -> dfs(pId)
                    }
                }
            }
            stack.removeAt(stack.lastIndex)
            color[u] = 2
        }

        for (id in nodeIds) {
            if ((color[id] ?: 0) == 0) dfs(id)
        }
        return inCycle
    }

    private fun emptyNonBloodAnalysis(
        snapshot: BloodlineGraphSnapshot,
        idA: String,
        idB: String,
        sharedDescendants: List<Person>,
        confidenceSummary: String,
        extraBrokenWarnings: List<String> = emptyList()
    ): PairTraceAnalysis {
        val compA = snapshot.islandComponentById[idA]
        val compB = snapshot.islandComponentById[idB]
        val disconnected = compA != null && compB != null && compA != compB
        val note = if (disconnected) {
            val sizeA = snapshot.islandSizes[compA] ?: 1
            val sizeB = snapshot.islandSizes[compB] ?: 1
            val pA = snapshot.getPerson(idA)
            val pB = snapshot.getPerson(idB)
            "${pA?.firstName ?: "Person A"} belongs to an unlinked branch ($sizeA member${if (sizeA == 1) "" else "s"}) and ${pB?.firstName ?: "Person B"} belongs to a separate unlinked branch ($sizeB member${if (sizeB == 1) "" else "s"}). Connect a parent or spouse link between these branches to trace them."
        } else {
            ""
        }

        val combinedWarnings = (
            extraBrokenWarnings +
                snapshot.brokenLinksByNodeId[idA].orEmpty() +
                snapshot.brokenLinksByNodeId[idB].orEmpty()
            ).distinct()
        val hasBrokenSlot = combinedWarnings.isNotEmpty()
        val adjustedConfidence = if (hasBrokenSlot) 75 else 100
        val adjustedSummary = if (hasBrokenSlot && confidenceSummary == "100% Verified") {
            "75% Confidence — broken parent link detected."
        } else {
            confidenceSummary
        }

        return PairTraceAnalysis(
            isBiologicalBloodRelated = false,
            sharedBloodPercentage = 0.0,
            minimalDistanceA = 0,
            minimalDistanceB = 0,
            primaryIsLineal = false,
            primaryPeakAncestor = null,
            coEqualPeakAncestors = emptyList(),
            primaryPathFromA = emptyList(),
            primaryPathFromB = emptyList(),
            lineageSide = LineageSide.NONE.displayLabel,
            confidenceScore = adjustedConfidence,
            confidenceSummary = adjustedSummary,
            missingParentHints = emptyList(),
            allBloodlineRoutes = emptyList(),
            inspectedNodes = emptyList(),
            sharedDescendants = sharedDescendants,
            compoundRoles = emptyList(),
            isDisconnectedBranch = disconnected,
            disconnectedBranchNote = note,
            hasConfirmedDifferentOtherParents = false,
            brokenLinkWarnings = combinedWarnings
        )
    }

    private fun formatOrdinalNumber(n: Int): String {
        val rem100 = n % 100
        if (rem100 in 11..13) return "${n}th"
        return when (n % 10) {
            1 -> "${n}st"
            2 -> "${n}nd"
            3 -> "${n}rd"
            else -> "${n}th"
        }
    }

    private fun formatDirectedRouteLabel(
        dA: Int,
        dB: Int,
        isLineal: Boolean,
        fallbackLabel: String,
        otherGender: String = ""
    ): String {
        if (isLineal) {
            val isOtherAscendant = dA > 0
            val steps = maxOf(dA, dB)
            val male = otherGender.equals("Male", ignoreCase = true)
            val female = otherGender.equals("Female", ignoreCase = true)
            return if (isOtherAscendant) {
                when (steps) {
                    1 -> if (male) "Biological Father" else if (female) "Biological Mother" else "Biological Parent"
                    2 -> if (male) "Grandfather" else if (female) "Grandmother" else "Grandparent"
                    3 -> if (male) "Great-Grandfather" else if (female) "Great-Grandmother" else "Great-Grandparent"
                    else -> {
                        val prefix = formatOrdinalNumber(steps - 2)
                        if (male) "$prefix Great-Grandfather" else if (female) "$prefix Great-Grandmother" else "$prefix Great-Grandparent"
                    }
                }
            } else {
                when (steps) {
                    1 -> if (male) "Biological Son" else if (female) "Biological Daughter" else "Biological Child"
                    2 -> if (male) "Grandson" else if (female) "Granddaughter" else "Grandchild"
                    3 -> if (male) "Great-Grandson" else if (female) "Great-Granddaughter" else "Great-Grandchild"
                    else -> {
                        val prefix = formatOrdinalNumber(steps - 2)
                        if (male) "$prefix Great-Grandson" else if (female) "$prefix Great-Granddaughter" else "$prefix Great-Grandchild"
                    }
                }
            }
        }
        return fallbackLabel
    }

    private fun describeUpwardKinship(stepsUp: Int, gender: String): String {
        val m = gender.equals("Male", ignoreCase = true)
        val f = gender.equals("Female", ignoreCase = true)
        return when (stepsUp) {
            1 -> "1° " + when { m -> "Biological Father"; f -> "Biological Mother"; else -> "Biological Parent" }
            2 -> "2° " + when { m -> "Biological Grandfather"; f -> "Biological Grandmother"; else -> "Biological Grandparent" }
            3 -> "3° " + when { m -> "Great-Grandfather"; f -> "Great-Grandmother"; else -> "Great-Grandparent" }
            else -> {
                val ord = formatOrdinalNumber(stepsUp - 2)
                val base = when {
                    m -> "$ord Great-Grandfather"
                    f -> "$ord Great-Grandmother"
                    else -> "$ord Great-Grandparent"
                }
                "${stepsUp}° $base"
            }
        }
    }

    private fun describeCollateralStepFromA(
        upFromA: Int,
        downFromPeak: Int,
        gender: String,
        isHalfBranch: Boolean = false
    ): String {
        val deg = upFromA + downFromPeak
        val m = gender.equals("Male", ignoreCase = true)
        val f = gender.equals("Female", ignoreCase = true)
        val halfPrefix = if (isHalfBranch) "Half-" else ""
        return when {
            upFromA == 0 -> when (downFromPeak) {
                1 -> "1° " + when { m -> "Biological Son"; f -> "Biological Daughter"; else -> "Biological Child" }
                2 -> "2° " + when { m -> "Grandson"; f -> "Granddaughter"; else -> "Grandchild" }
                3 -> "3° " + when { m -> "Great-Grandson"; f -> "Great-Granddaughter"; else -> "Great-Grandchild" }
                else -> {
                    val ord = formatOrdinalNumber((downFromPeak - 2).coerceAtLeast(1))
                    val base = when {
                        m -> "$ord Great-Grandson"
                        f -> "$ord Great-Granddaughter"
                        else -> "$ord Great-Grandchild"
                    }
                    "${downFromPeak}° $base"
                }
            }
            upFromA == 1 && downFromPeak == 1 -> "2° " + when {
                isHalfBranch && m -> "Half-Brother"
                isHalfBranch && f -> "Half-Sister"
                isHalfBranch -> "Half-Sibling"
                m -> "Brother"
                f -> "Sister"
                else -> "Sibling"
            }
            downFromPeak == 1 && upFromA == 2 -> "3° " + halfPrefix + if (m) "Uncle" else if (f) "Aunt" else "Uncle/Aunt"
            downFromPeak == 1 && upFromA == 3 -> "4° " + halfPrefix + if (m) "Great-Uncle" else if (f) "Great-Aunt" else "Great-Uncle/Aunt"
            downFromPeak == 1 && upFromA >= 4 -> {
                val ord = formatOrdinalNumber(upFromA - 2)
                val base = if (m) "$ord Great-Uncle" else if (f) "$ord Great-Aunt" else "$ord Great-Uncle/Aunt"
                "${deg}° $halfPrefix$base"
            }
            upFromA == 1 && downFromPeak == 2 -> "3° " + halfPrefix + if (m) "Nephew" else if (f) "Niece" else "Niece/Nephew"
            upFromA == 1 && downFromPeak == 3 -> "4° " + halfPrefix + if (m) "Great-Nephew" else if (f) "Great-Niece" else "Great-Niece/Nephew"
            upFromA == 1 && downFromPeak >= 4 -> {
                val ord = formatOrdinalNumber(downFromPeak - 2)
                val base = if (m) "$ord Great-Nephew" else if (f) "$ord Great-Niece" else "$ord Great-Niece/Nephew"
                "${deg}° $halfPrefix$base"
            }
            upFromA == 2 && downFromPeak == 2 -> "4° First Cousin"
            else -> {
                val cousinOrder = (minOf(upFromA, downFromPeak) - 1).coerceAtLeast(1)
                val removed = kotlin.math.abs(upFromA - downFromPeak)
                val cousinBase = "${formatOrdinalNumber(cousinOrder)} Cousin"
                val remText = when (removed) {
                    0 -> ""
                    1 -> " Once Removed"
                    2 -> " Twice Removed"
                    else -> " ${removed}× Removed"
                }
                "${deg}° $cousinBase$remText"
            }
        }
    }

    fun matchesBloodlineLens(
        lens: String,
        isFocalMember: Boolean,
        entry: ScannedRelativeEntry?
    ): Boolean {
        return when (lens) {
            "PURE_BLOOD" -> isFocalMember || (entry != null && entry.isBloodRelated)
            "PATERNAL" -> isFocalMember || (
                entry != null &&
                    entry.isBloodRelated &&
                    (entry.lineageSide.contains("Paternal", ignoreCase = true) ||
                        entry.lineageSide.contains("Both", ignoreCase = true))
                )
            "MATERNAL" -> isFocalMember || (
                entry != null &&
                    entry.isBloodRelated &&
                    (entry.lineageSide.contains("Maternal", ignoreCase = true) ||
                        entry.lineageSide.contains("Both", ignoreCase = true))
                )
            "FOURTH_DEGREE" -> isFocalMember || (entry != null && entry.isBloodRelated && entry.civilDegree in 1..4)
            else -> true
        }
    }

    fun roundBloodPct(raw: Double): Double = kotlin.math.round(raw * 100.0) / 100.0

    fun formatPct(pct: Double): String {
        return if (pct == pct.toLong().toDouble()) "${pct.toLong()}" else String.format(Locale.US, "%.2f", pct).trimEnd('0').trimEnd('.')
    }
}
