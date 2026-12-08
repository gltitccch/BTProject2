package com.example.btproject2.engine

import com.example.btproject2.models.Person
import kotlin.math.min

/**
 * Pure-Kotlin proportional geometry engine for the KinTrace Fan Chart ("Living Lineage Atlas").
 *
 * Works globally for any family tree and surname:
 * - [FanMode.ALL_CLAN]: Proportional sunburst hierarchy where every parent's angular span equals
 *   the sum of their descendants' leaf weights so children align cleanly outside their own parents.
 * - [FanMode.BRANCH_DESCENDANTS]: Centers the fan on a chosen ancestor/branch head and radiates
 *   their descendants proportionally outward.
 * - [FanMode.ANCESTOR_WHEEL]: Binary Ahnentafel ancestor fan supporting up to 6 ancestor rings
 *   with paternal-left / maternal-right symmetry and biological/adoptive lineage flags.
 */
object FanChartLayoutEngine {

    enum class FanMode {
        ALL_CLAN,
        BRANCH_DESCENDANTS,
        ANCESTOR_WHEEL
    }

    enum class FanShape(val degrees: Float, val label: String) {
        HALF_180(180f, "180°"),
        HORSESHOE_250(250f, "250°"),
        FULL_WHEEL_360(360f, "360° Wheel")
    }

    enum class FanColorLens(val label: String) {
        GENERATION("Gen"),
        FAMILY_BRANCH("Branch"),
        VITAL_STATUS("Living"),
        BLOODLINE("Bloodline")
    }

    data class FanSlice(
        val person: Person?,
        val ringIndex: Int,
        val generationNumber: Int,
        val branchIndex: Int,
        val branchLabel: String,
        val roleLabel: String,
        val yearsLabel: String,
        val isAdoptiveEdge: Boolean,
        val startAngleDeg: Float,
        val endAngleDeg: Float,
        val innerRadius: Float,
        val outerRadius: Float,
        val isGhost: Boolean = false
    ) {
        val midAngleDeg: Float get() = (startAngleDeg + endAngleDeg) * 0.5f
        val sweepDeg: Float get() = (endAngleDeg - startAngleDeg).coerceAtLeast(0f)
    }

    data class FanCenterSpec(
        val title: String,
        val subtitle: String,
        val meta: String,
        val centerPersonId: String?,
        val radius: Float,
        val centerMemberIds: List<String> = listOfNotNull(centerPersonId)
    )

    data class FanLayoutResult(
        val mode: FanMode,
        val sweepDegrees: Float,
        val worldSize: Float,
        val center: FanCenterSpec,
        val slices: List<FanSlice>,
        val ringCount: Int,
        val totalDisplayed: Int,
        val branchNames: List<String>,
        val ringLabels: List<String>,
        val isGrownPlant: Boolean
    )

    private data class SpanningUnit(
        val primary: Person,
        val companionSpouses: MutableList<Person> = mutableListOf(),
        val children: MutableList<SpanningUnit> = mutableListOf(),
        val isAdoptiveEdge: Boolean = false,
        var leafWeight: Float = 1f,
        var branchIndex: Int = 0,
        var branchLabel: String = ""
    )

    private val YEAR_REGEX = Regex("""\b(\d{4})\b""")

    fun computeLayout(
        persons: List<Person>,
        genMap: Map<String, Int> = GenerationHierarchyEngine.computeGenerations1Based(persons),
        mode: FanMode = FanMode.ALL_CLAN,
        focalPersonId: String? = null,
        sweepDegrees: Float = 250f,
        maxAncestorGenerations: Int = 6,
        focalForKinship: Person? = null
    ): FanLayoutResult {
        val clampedSweep = sweepDegrees.coerceIn(60f, 360f)
        if (persons.isEmpty()) {
            return FanLayoutResult(
                mode = mode,
                sweepDegrees = clampedSweep,
                worldSize = 860f,
                center = FanCenterSpec(
                    title = "Empty Tree",
                    subtitle = "",
                    meta = "0 Members",
                    centerPersonId = null,
                    radius = 86f
                ),
                slices = emptyList(),
                ringCount = 0,
                totalDisplayed = 0,
                branchNames = emptyList(),
                ringLabels = emptyList(),
                isGrownPlant = false
            )
        }

        val byId = persons.associateBy { it.id }
        val kinshipRef = focalForKinship
            ?: focalPersonId?.let { byId[it] }
            ?: GenerationHierarchyEngine.findBestPedigreeFocalMember(persons)
            ?: persons.first()

        return when (mode) {
            FanMode.ANCESTOR_WHEEL -> buildAncestorWheelLayout(
                persons = persons,
                byId = byId,
                genMap = genMap,
                focal = focalPersonId?.let { byId[it] }
                    ?: GenerationHierarchyEngine.findBestPedigreeFocalMember(persons)
                    ?: persons.first(),
                sweepDegrees = clampedSweep,
                maxDepth = maxAncestorGenerations.coerceIn(1, 6),
                kinshipRef = kinshipRef
            )
            FanMode.BRANCH_DESCENDANTS -> buildDescendantBranchLayout(
                persons = persons,
                byId = byId,
                genMap = genMap,
                rootPerson = focalPersonId?.let { byId[it] }
                    ?: pickPrimaryFounder(persons, genMap),
                sweepDegrees = clampedSweep,
                kinshipRef = kinshipRef
            )
            FanMode.ALL_CLAN -> buildAllClanProportionalLayout(
                persons = persons,
                byId = byId,
                genMap = genMap,
                sweepDegrees = clampedSweep,
                kinshipRef = kinshipRef
            )
        }
    }

    private fun buildAllClanProportionalLayout(
        persons: List<Person>,
        byId: Map<String, Person>,
        genMap: Map<String, Int>,
        sweepDegrees: Float,
        kinshipRef: Person
    ): FanLayoutResult {
        val upwardDepthCache = mutableMapOf<String, Int>()
        fun upwardDepth(id: String): Int {
            upwardDepthCache[id]?.let { return it }
            val visited = HashSet<String>()
            var d = 0
            val queue = ArrayDeque<Pair<String, Int>>()
            queue.add(id to 0)
            while (queue.isNotEmpty()) {
                val (currId, dist) = queue.removeFirst()
                if (!visited.add(currId)) continue
                if (dist > d) d = dist
                val p = byId[currId] ?: continue
                p.fatherId?.takeIf { byId.containsKey(it) }?.let { queue.add(it to dist + 1) }
                p.motherId?.takeIf { byId.containsKey(it) }?.let { queue.add(it to dist + 1) }
            }
            upwardDepthCache[id] = d
            return d
        }

        // 1. Canonical parent assignment (cycle-safe) for spanning tree
        val canonicalParentByChild = mutableMapOf<String, String>()
        val isAdoptiveByChild = mutableMapOf<String, Boolean>()

        val sortedByGen = persons.sortedWith(
            compareBy<Person> { genMap[it.id] ?: 1 }
                .thenBy { it.birthDate.ifBlank { "9999" } }
                .thenBy { it.firstName }
                .thenBy { it.id }
        )

        val liftedCrossGenByUpperId = GenerationHierarchyEngine
            .findCrossGenAnchoredInLawMarriages(persons, genMap)
            .associate { it.upperSpouseId to it.coParentAnchorId }

        sortedByGen.forEach { p ->
            val f = p.fatherId?.takeIf { it != p.id && byId.containsKey(it) }
            val m = p.motherId?.takeIf { it != p.id && byId.containsKey(it) }
            val chosenParent = when {
                f != null && m != null -> {
                    val fDepth = upwardDepth(f)
                    val mDepth = upwardDepth(m)
                    val fGen = genMap[f] ?: 1
                    val mGen = genMap[m] ?: 1
                    when {
                        // Adaptive Direction D: if one co-parent is a lifted in-law and the other is their
                        // bloodline co-parent anchor (e.g. Juan + Clara -> Laon), keep Laon on Juan's branch
                        // alongside half-siblings Pedro/Marco even if Clara has outside parents (Reyes Sr. & Sra.)!
                        fGen == mGen && liftedCrossGenByUpperId[m] == f -> f
                        fGen == mGen && liftedCrossGenByUpperId[f] == m -> m
                        // Pedigree collapse / cross-gen bloodline descendant (e.g. Juan Gen 1 + Ana Gen 3 -> Miguel Gen 4):
                        // ALWAYS anchor Miguel under his deeper/closer parent Ana (Gen 3) instead of collapsing into Ring 0!
                        fGen != mGen -> if (fGen > mGen) f else m
                        fDepth > mDepth -> f
                        mDepth > fDepth -> m
                        else -> f
                    }
                }
                f != null -> f
                m != null -> m
                else -> null
            }

            if (chosenParent != null && !wouldCreateSpanningCycle(p.id, chosenParent, canonicalParentByChild)) {
                canonicalParentByChild[p.id] = chosenParent
                val relType = if (chosenParent == f) p.fatherRelationshipType else p.motherRelationshipType
                isAdoptiveByChild[p.id] = !BloodlineStateEngine.isBiologicalEdge(relType)
            } else if (chosenParent != null) {
                val fallback = if (chosenParent == f) m else f
                if (fallback != null && !wouldCreateSpanningCycle(p.id, fallback, canonicalParentByChild)) {
                    canonicalParentByChild[p.id] = fallback
                    val relType = if (fallback == f) p.fatherRelationshipType else p.motherRelationshipType
                    isAdoptiveByChild[p.id] = !BloodlineStateEngine.isBiologicalEdge(relType)
                }
            }
        }

        // Build direct canonical children map
        val directChildrenByParent = mutableMapOf<String, MutableList<Person>>()
        sortedByGen.forEach { p ->
            val parentId = canonicalParentByChild[p.id] ?: return@forEach
            directChildrenByParent.getOrPut(parentId) { mutableListOf() }.add(p)
        }

        // 2. Attach married-in companion spouses (no canonical parents of their own, and no exclusive
        // children under a different partner) next to their linked partner so couples share a branch block.
        val attachedPartnerByCompanion = mutableMapOf<String, String>()
        val companionsByAnchor = mutableMapOf<String, MutableList<Person>>()

        sortedByGen.forEach { candidate ->
            if (canonicalParentByChild.containsKey(candidate.id)) return@forEach
            val partnerIds = linkedSetOf<String>()
            candidate.spouseId?.takeIf { byId.containsKey(it) && it != candidate.id }?.let { partnerIds.add(it) }
            candidate.formerSpouseIds.forEach { fid ->
                if (byId.containsKey(fid) && fid != candidate.id) partnerIds.add(fid)
            }
            persons.forEach { other ->
                if (other.id != candidate.id && other.hasSpouseId(candidate.id)) {
                    partnerIds.add(other.id)
                }
            }
            if (partnerIds.isEmpty()) return@forEach

            // Prefer anchor who has parents in tree or more children or deterministic sort key
            val anchorId = partnerIds
                .filter { pid -> !attachedPartnerByCompanion.containsKey(pid) }
                .maxWithOrNull(
                    compareBy<String> { if (canonicalParentByChild.containsKey(it)) 1 else 0 }
                        .thenBy { directChildrenByParent[it]?.size ?: 0 }
                        .thenBy { if (byId[it]?.spouseId == candidate.id) 1 else 0 }
                        .thenByDescending { genMap[it] ?: 1 }
                        .thenBy { byId[it]?.birthDate?.ifBlank { "9999" } ?: "9999" }
                        .thenByDescending { it }
                ) ?: return@forEach

            val candChildren = directChildrenByParent[candidate.id].orEmpty()
            val allCandChildrenAlsoUnderAnchor = candChildren.all { ch ->
                ch.fatherId == anchorId || ch.motherId == anchorId
            }
            if (!allCandChildrenAlsoUnderAnchor) return@forEach

            // Avoid making both mutually attach to each other if neither has parents
            if (!canonicalParentByChild.containsKey(anchorId)) {
                val anchorHasFewerKids = (directChildrenByParent[anchorId]?.size ?: 0) < candChildren.size
                if (anchorHasFewerKids) return@forEach
                if ((directChildrenByParent[anchorId]?.size ?: 0) == candChildren.size && candidate.id < anchorId) {
                    return@forEach
                }
            }

            attachedPartnerByCompanion[candidate.id] = anchorId
            companionsByAnchor.getOrPut(anchorId) { mutableListOf() }.add(candidate)

            // Re-assign candidate's direct canonical children onto anchor so they align under the couple block
            candChildren.forEach { ch ->
                canonicalParentByChild[ch.id] = anchorId
                directChildrenByParent.getOrPut(anchorId) { mutableListOf() }.apply {
                    if (none { it.id == ch.id }) add(ch)
                }
            }
            directChildrenByParent.remove(candidate.id)
        }

        // 3. Construct SpanningUnits for top-level roots
        val topRoots = sortedByGen.filter {
            !canonicalParentByChild.containsKey(it.id) && !attachedPartnerByCompanion.containsKey(it.id)
        }

        val createdUnitIds = HashSet<String>()
        fun buildUnit(person: Person): SpanningUnit {
            createdUnitIds.add(person.id)
            val companions = companionsByAnchor[person.id].orEmpty()
                .filter { createdUnitIds.add(it.id) }
                .toMutableList()
            val childUnits = directChildrenByParent[person.id].orEmpty()
                .filter { !createdUnitIds.contains(it.id) }
                .sortedWith(
                    compareBy<Person> { childOrderGroup(it, person, companions) }
                        .thenBy { it.birthDate.ifBlank { "9999" } }
                        .thenBy { it.firstName }
                        .thenBy { it.id }
                )
                .map { buildUnit(it) }
                .toMutableList()
            return SpanningUnit(
                primary = person,
                companionSpouses = companions,
                children = childUnits,
                isAdoptiveEdge = isAdoptiveByChild[person.id] == true
            )
        }

        val rootUnits = topRoots.map { buildUnit(it) }.toMutableList()

        // Safety fallback: ensure 100% of persons exist in the hierarchy even in malformed parent cycles
        persons.forEach { p ->
            if (!createdUnitIds.contains(p.id)) {
                rootUnits.add(buildUnit(p))
            }
        }

        // Decide whether center medallion holds the single founder (or founder couple) or clan roots summary
        val singleRootMedallion = rootUnits.size == 1 &&
            rootUnits[0].children.isNotEmpty() &&
            rootUnits[0].companionSpouses.size <= 1
        val ringUnitsByDepth = mutableListOf<MutableList<SpanningUnit>>()
        val branchNames = mutableListOf<String>()

        fun computeWeight(unit: SpanningUnit): Float {
            val baseSelf = 1f + unit.companionSpouses.size * 0.72f
            if (unit.children.isEmpty()) {
                unit.leafWeight = baseSelf
                return baseSelf
            }
            var sum = 0f
            unit.children.forEach { ch -> sum += computeWeight(ch) }
            unit.leafWeight = maxOf(baseSelf, sum)
            return unit.leafWeight
        }

        fun assignBranchesAndCollectRings(unit: SpanningUnit, ringDepth: Int, branchIdx: Int, branchLbl: String) {
            unit.branchIndex = branchIdx
            unit.branchLabel = branchLbl
            while (ringUnitsByDepth.size <= ringDepth) ringUnitsByDepth.add(mutableListOf())
            ringUnitsByDepth[ringDepth].add(unit)
            unit.children.forEach { ch ->
                assignBranchesAndCollectRings(ch, ringDepth + 1, branchIdx, branchLbl)
            }
        }

        if (singleRootMedallion) {
            val rootUnit = rootUnits[0]
            rootUnit.children.forEachIndexed { idx, branchHead ->
                computeWeight(branchHead)
                val label = branchHead.primary.lastName.ifBlank { branchHead.primary.firstName }.ifBlank { "Branch ${idx + 1}" }
                if (idx >= branchNames.size) branchNames.add(label)
                assignBranchesAndCollectRings(branchHead, 0, idx, label)
            }
        } else {
            rootUnits.forEachIndexed { idx, rootUnit ->
                computeWeight(rootUnit)
                val label = rootUnit.primary.lastName.ifBlank { rootUnit.primary.firstName }.ifBlank { "Branch ${idx + 1}" }
                branchNames.add(label)
                assignBranchesAndCollectRings(rootUnit, 0, idx, label)
            }
        }

        val maxRingCount = ringUnitsByDepth.maxOfOrNull { list ->
            list.sumOf { 1 + it.companionSpouses.size }
        } ?: 1
        val totalDisplayed = ringUnitsByDepth.sumOf { list ->
            list.sumOf { 1 + it.companionSpouses.size }
        }
        val numRings = maxOf(1, ringUnitsByDepth.size)
        val isGrownPlant = totalDisplayed >= 80 || maxRingCount >= 28 || numRings >= 5
        val worldSize = if (isGrownPlant) 1520f else 860f
        val rCenter = if (isGrownPlant) 128f else 86f
        val maxRadius = if (isGrownPlant) 710f else 394f
        val ringGap = if (isGrownPlant) 8f else 6f
        val ringThick = ((maxRadius - rCenter - numRings * ringGap) / numRings).coerceAtLeast(36f)

        val startDeg = -90f - sweepDegrees * 0.5f
        val endDeg = startDeg + sweepDegrees

        val slices = mutableListOf<FanSlice>()

        fun emitUnit(unit: SpanningUnit, ringDepth: Int, aStart: Float, aEnd: Float) {
            val span = (aEnd - aStart).coerceAtLeast(0.05f)
            val r1 = rCenter + ringDepth * (ringThick + ringGap) + ringGap
            val r2 = r1 + ringThick
            val midR = (r1 + r2) * 0.5f

            val allPeopleInUnit = listOf(unit.primary) + unit.companionSpouses
            val unitCount = allPeopleInUnit.size
            val gapDeg = computeAngularGapDeg(span, midR, unitCount > 1 || (ringUnitsByDepth.getOrNull(ringDepth)?.size ?: 0) > 1, isGrownPlant)

            if (unitCount == 1) {
                val sA = aStart + gapDeg * 0.5f
                val eA = (aEnd - gapDeg * 0.5f).coerceAtLeast(sA + 0.05f)
                val safeEnd = min(eA, sA + 359.6f)
                slices.add(
                    makeSlice(
                        person = unit.primary,
                        ringIndex = ringDepth,
                        genNumber = genMap[unit.primary.id] ?: (ringDepth + 1),
                        branchIndex = unit.branchIndex,
                        branchLabel = unit.branchLabel,
                        isAdoptiveEdge = unit.isAdoptiveEdge,
                        startDeg = sA,
                        endDeg = safeEnd,
                        r1 = r1,
                        r2 = r2,
                        kinshipRef = kinshipRef,
                        allPersons = persons
                    )
                )
            } else {
                // Proportional sub-slices inside unit's own [aStart, aEnd] so primary & spouse sit side-by-side
                // and their children sit cleanly outside the exact same parent arc.
                val primaryWeight = if (unit.children.isEmpty()) 1f else 1.25f
                val compWeights = unit.companionSpouses.map { 0.78f }
                val totalSlotWeight = primaryWeight + compWeights.sum()
                var subCursor = aStart

                allPeopleInUnit.forEachIndexed { idx, member ->
                    val w = if (idx == 0) primaryWeight else compWeights[idx - 1]
                    val memberSpan = span * (w / totalSlotWeight)
                    val sA = subCursor + gapDeg * 0.5f
                    val eA = (subCursor + memberSpan - gapDeg * 0.5f).coerceAtLeast(sA + 0.05f)
                    val roleNote = if (idx == 0) null else if (!member.isLiving) "Late Spouse" else "Spouse"
                    slices.add(
                        makeSlice(
                            person = member,
                            ringIndex = ringDepth,
                            genNumber = genMap[member.id] ?: (ringDepth + 1),
                            branchIndex = unit.branchIndex,
                            branchLabel = unit.branchLabel,
                            isAdoptiveEdge = if (idx == 0) unit.isAdoptiveEdge else false,
                            startDeg = sA,
                            endDeg = min(eA, sA + 359.6f),
                            r1 = r1,
                            r2 = r2,
                            kinshipRef = kinshipRef,
                            allPersons = persons,
                            customRolePrefix = roleNote
                        )
                    )
                    subCursor += memberSpan
                }
            }

            if (unit.children.isNotEmpty()) {
                val totalChildWeight = unit.children.sumOf { it.leafWeight.toDouble() }.toFloat().coerceAtLeast(1f)
                var cursor = aStart
                unit.children.forEach { child ->
                    val childSpan = span * (child.leafWeight / totalChildWeight)
                    emitUnit(child, ringDepth + 1, cursor, cursor + childSpan)
                    cursor += childSpan
                }
            }
        }

        if (singleRootMedallion) {
            val branches = rootUnits[0].children
            val totalWeight = branches.sumOf { it.leafWeight.toDouble() }.toFloat().coerceAtLeast(1f)
            var cursor = startDeg
            branches.forEach { branchHead ->
                val span = sweepDegrees * (branchHead.leafWeight / totalWeight)
                emitUnit(branchHead, 0, cursor, cursor + span)
                cursor += span
            }
        } else {
            val totalWeight = rootUnits.sumOf { it.leafWeight.toDouble() }.toFloat().coerceAtLeast(1f)
            var cursor = startDeg
            rootUnits.forEach { rUnit ->
                val span = sweepDegrees * (rUnit.leafWeight / totalWeight)
                emitUnit(rUnit, 0, cursor, cursor + span)
                cursor += span
            }
        }

        val sortedGens = genMap.values.distinct().sorted()
        val ringLabels = (0 until numRings).map { rIdx ->
            val gNum = ringUnitsByDepth.getOrNull(rIdx)?.firstOrNull()?.primary?.let { genMap[it.id] }
                ?: (rIdx + (if (singleRootMedallion) 2 else 1))
            "Gen $gNum"
        }

        val centerSpec = if (singleRootMedallion) {
            val founder = rootUnits[0].primary
            val partner = rootUnits[0].companionSpouses.firstOrNull()
            val titleText = if (partner != null) "${founder.firstName} & ${partner.firstName}" else founder.firstName
            val surnameText = founder.lastName.uppercase().ifBlank { "FAMILY ROOT" }
            val ids = listOf(founder.id) + rootUnits[0].companionSpouses.map { it.id }
            FanCenterSpec(
                title = titleText,
                subtitle = surnameText,
                meta = "${persons.size} Members · ${sortedGens.size.coerceAtLeast(1)} Gens",
                centerPersonId = founder.id,
                radius = rCenter,
                centerMemberIds = ids
            )
        } else {
            val surnames = rootUnits.mapNotNull { it.primary.lastName.trim().takeIf { s -> s.isNotEmpty() } }.distinct()
            val titleText = if (surnames.isNotEmpty()) surnames.take(2).joinToString(" – ") else "Family Clan"
            FanCenterSpec(
                title = titleText,
                subtitle = "CLAN ROOTS",
                meta = "${persons.size} Members · ${sortedGens.size.coerceAtLeast(1)} Gens",
                centerPersonId = rootUnits.firstOrNull()?.primary?.id,
                radius = rCenter,
                centerMemberIds = emptyList()
            )
        }

        return FanLayoutResult(
            mode = FanMode.ALL_CLAN,
            sweepDegrees = sweepDegrees,
            worldSize = worldSize,
            center = centerSpec,
            slices = slices,
            ringCount = numRings,
            totalDisplayed = totalDisplayed,
            branchNames = branchNames.distinct(),
            ringLabels = ringLabels,
            isGrownPlant = isGrownPlant
        )
    }

    private fun buildDescendantBranchLayout(
        persons: List<Person>,
        byId: Map<String, Person>,
        genMap: Map<String, Int>,
        rootPerson: Person,
        sweepDegrees: Float,
        kinshipRef: Person
    ): FanLayoutResult {
        val visited = HashSet<String>().apply { add(rootPerson.id) }

        // Precompute all biological descendants reachable from rootPerson so cross-gen pedigree-collapse
        // children (e.g. Juan Gen 1 + Ana Gen 3 -> Miguel Gen 4) wait to attach under their deeper parent Ana!
        val reachableFromRoot = HashSet<String>()
        run {
            val rq = ArrayDeque<String>()
            rq.add(rootPerson.id)
            reachableFromRoot.add(rootPerson.id)
            while (rq.isNotEmpty()) {
                val cur = rq.removeFirst()
                persons.forEach { ch ->
                    if ((ch.fatherId == cur || ch.motherId == cur) && reachableFromRoot.add(ch.id)) {
                        rq.add(ch.id)
                    }
                }
            }
        }

        fun buildDescUnit(person: Person, isAdoptive: Boolean): SpanningUnit {
            val myGen = genMap[person.id] ?: 1
            val rawChildren = persons.filter { ch ->
                if (ch.id == person.id || visited.contains(ch.id)) return@filter false
                if (ch.fatherId != person.id && ch.motherId != person.id) return@filter false
                val otherParentId = if (ch.fatherId == person.id) ch.motherId else ch.fatherId
                val otherGen = otherParentId?.let { genMap[it] }
                val deferToDeeperReachableParent = otherParentId != null &&
                    otherParentId in reachableFromRoot &&
                    otherGen != null &&
                    otherGen > myGen
                !deferToDeeperReachableParent
            }.sortedWith(
                compareBy<Person> { it.birthDate.ifBlank { "9999" } }
                    .thenBy { it.firstName }
                    .thenBy { it.id }
            )

            // Reserve IDs first for breadth consistency
            val childrenToBuild = rawChildren.filter { visited.add(it.id) }
            val subUnits = childrenToBuild.map { child ->
                val relType = if (child.fatherId == person.id) child.fatherRelationshipType else child.motherRelationshipType
                buildDescUnit(child, !BloodlineStateEngine.isBiologicalEdge(relType))
            }.toMutableList()

            // Attach companion spouse next to descendant when that spouse isn't already placed elsewhere
            val companion = person.spouseId?.let { byId[it] }?.takeIf { sp ->
                sp.id != person.id && !visited.contains(sp.id) &&
                    !byId.containsKey(sp.fatherId) && !byId.containsKey(sp.motherId)
            }
            val companions = mutableListOf<Person>()
            if (companion != null && visited.add(companion.id)) {
                companions.add(companion)
            }

            return SpanningUnit(
                primary = person,
                companionSpouses = companions,
                children = subUnits,
                isAdoptiveEdge = isAdoptive
            )
        }

        val rootUnit = buildDescUnit(rootPerson, isAdoptive = false)
        val ringUnitsByDepth = mutableListOf<MutableList<SpanningUnit>>()
        val branchNames = mutableListOf<String>()

        fun computeWeight(unit: SpanningUnit): Float {
            val selfW = 1f + unit.companionSpouses.size * 0.72f
            if (unit.children.isEmpty()) {
                unit.leafWeight = selfW
                return selfW
            }
            val sum = unit.children.sumOf { computeWeight(it).toDouble() }.toFloat()
            unit.leafWeight = maxOf(selfW, sum)
            return unit.leafWeight
        }

        fun assignBranch(unit: SpanningUnit, depth: Int, branchIdx: Int, branchLabel: String) {
            unit.branchIndex = branchIdx
            unit.branchLabel = branchLabel
            while (ringUnitsByDepth.size <= depth) ringUnitsByDepth.add(mutableListOf())
            ringUnitsByDepth[depth].add(unit)
            unit.children.forEach { assignBranch(it, depth + 1, branchIdx, branchLabel) }
        }

        rootUnit.children.forEachIndexed { idx, childBranch ->
            computeWeight(childBranch)
            val label = childBranch.primary.firstName.ifBlank { "Branch ${idx + 1}" }
            branchNames.add(label)
            assignBranch(childBranch, 0, idx, label)
        }

        val maxRingCount = ringUnitsByDepth.maxOfOrNull { list -> list.sumOf { 1 + it.companionSpouses.size } } ?: 1
        val totalDisplayed = ringUnitsByDepth.sumOf { list -> list.sumOf { 1 + it.companionSpouses.size } }
        val numRings = maxOf(1, ringUnitsByDepth.size)
        val isGrownPlant = totalDisplayed >= 80 || maxRingCount >= 28 || numRings >= 5
        val worldSize = if (isGrownPlant) 1520f else 860f
        val rCenter = if (isGrownPlant) 128f else 86f
        val maxRadius = if (isGrownPlant) 710f else 394f
        val ringGap = if (isGrownPlant) 8f else 6f
        val ringThick = ((maxRadius - rCenter - numRings * ringGap) / numRings).coerceAtLeast(36f)

        val startDeg = -90f - sweepDegrees * 0.5f
        val slices = mutableListOf<FanSlice>()

        fun emitDescUnit(unit: SpanningUnit, ringDepth: Int, aStart: Float, aEnd: Float) {
            val span = (aEnd - aStart).coerceAtLeast(0.05f)
            val r1 = rCenter + ringDepth * (ringThick + ringGap) + ringGap
            val r2 = r1 + ringThick
            val midR = (r1 + r2) * 0.5f
            val allInUnit = listOf(unit.primary) + unit.companionSpouses
            val gapDeg = computeAngularGapDeg(span, midR, allInUnit.size > 1 || (ringUnitsByDepth.getOrNull(ringDepth)?.size ?: 0) > 1, isGrownPlant)

            if (allInUnit.size == 1) {
                val sA = aStart + gapDeg * 0.5f
                val eA = (aEnd - gapDeg * 0.5f).coerceAtLeast(sA + 0.05f)
                slices.add(
                    makeSlice(
                        person = unit.primary,
                        ringIndex = ringDepth,
                        genNumber = genMap[unit.primary.id] ?: (ringDepth + 1),
                        branchIndex = unit.branchIndex,
                        branchLabel = unit.branchLabel,
                        isAdoptiveEdge = unit.isAdoptiveEdge,
                        startDeg = sA,
                        endDeg = min(eA, sA + 359.6f),
                        r1 = r1,
                        r2 = r2,
                        kinshipRef = rootPerson,
                        allPersons = persons
                    )
                )
            } else {
                val wPrimary = 1.25f
                val totalW = wPrimary + unit.companionSpouses.size * 0.78f
                var subCursor = aStart
                allInUnit.forEachIndexed { idx, m ->
                    val mSpan = span * ((if (idx == 0) wPrimary else 0.78f) / totalW)
                    val sA = subCursor + gapDeg * 0.5f
                    val eA = (subCursor + mSpan - gapDeg * 0.5f).coerceAtLeast(sA + 0.05f)
                    slices.add(
                        makeSlice(
                            person = m,
                            ringIndex = ringDepth,
                            genNumber = genMap[m.id] ?: (ringDepth + 1),
                            branchIndex = unit.branchIndex,
                            branchLabel = unit.branchLabel,
                            isAdoptiveEdge = if (idx == 0) unit.isAdoptiveEdge else false,
                            startDeg = sA,
                            endDeg = min(eA, sA + 359.6f),
                            r1 = r1,
                            r2 = r2,
                            kinshipRef = rootPerson,
                            allPersons = persons,
                            customRolePrefix = if (idx == 0) null else if (!m.isLiving) "Late Spouse" else "Spouse"
                        )
                    )
                    subCursor += mSpan
                }
            }

            if (unit.children.isNotEmpty()) {
                val totalCW = unit.children.sumOf { it.leafWeight.toDouble() }.toFloat().coerceAtLeast(1f)
                var cursor = aStart
                unit.children.forEach { child ->
                    val cSpan = span * (child.leafWeight / totalCW)
                    emitDescUnit(child, ringDepth + 1, cursor, cursor + cSpan)
                    cursor += cSpan
                }
            }
        }

        val totalTopW = rootUnit.children.sumOf { it.leafWeight.toDouble() }.toFloat().coerceAtLeast(1f)
        var cursor = startDeg
        rootUnit.children.forEach { branch ->
            val span = sweepDegrees * (branch.leafWeight / totalTopW)
            emitDescUnit(branch, 0, cursor, cursor + span)
            cursor += span
        }

        val ringLabels = (0 until numRings).map { rIdx ->
            val g = ringUnitsByDepth.getOrNull(rIdx)?.firstOrNull()?.primary?.let { genMap[it.id] } ?: (rIdx + 1)
            "Gen $g"
        }

        val countDescendants = slices.size
        return FanLayoutResult(
            mode = FanMode.BRANCH_DESCENDANTS,
            sweepDegrees = sweepDegrees,
            worldSize = worldSize,
            center = FanCenterSpec(
                title = rootPerson.firstName.ifBlank { "Branch" },
                subtitle = rootPerson.lastName.uppercase(),
                meta = "${countDescendants + 1} Members · ${ringUnitsByDepth.size + 1} Gens",
                centerPersonId = rootPerson.id,
                radius = rCenter,
                centerMemberIds = listOf(rootPerson.id)
            ),
            slices = slices,
            ringCount = ringUnitsByDepth.size,
            totalDisplayed = countDescendants,
            branchNames = branchNames.distinct(),
            ringLabels = ringLabels,
            isGrownPlant = isGrownPlant
        )
    }

    private fun buildAncestorWheelLayout(
        persons: List<Person>,
        byId: Map<String, Person>,
        genMap: Map<String, Int>,
        focal: Person,
        sweepDegrees: Float,
        maxDepth: Int,
        kinshipRef: Person
    ): FanLayoutResult {
        data class AncestorSlot(val person: Person?, val isAdoptive: Boolean)
        data class AncestorBranchNode(val person: Person?, val pathIds: Set<String>)

        val rings = mutableListOf<List<AncestorSlot>>()
        var currentLevel = listOf(AncestorBranchNode(focal, setOf(focal.id.trim().lowercase())))

        for (depth in 1..maxDepth) {
            val nextSlots = mutableListOf<AncestorSlot>()
            val nextLevel = mutableListOf<AncestorBranchNode>()
            var anyFound = false

            currentLevel.forEach { node ->
                val child = node.person
                val f = child?.fatherId?.trim()?.takeIf {
                    it.isNotEmpty() && byId.containsKey(it) && it.lowercase() !in node.pathIds
                }?.let { byId[it] }
                val m = child?.motherId?.trim()?.takeIf {
                    it.isNotEmpty() && byId.containsKey(it) && it.lowercase() !in node.pathIds
                }?.let { byId[it] }
                val fAdopt = child != null && f != null && !BloodlineStateEngine.isBiologicalEdge(child.fatherRelationshipType)
                val mAdopt = child != null && m != null && !BloodlineStateEngine.isBiologicalEdge(child.motherRelationshipType)
                if (f != null || m != null) anyFound = true
                nextSlots.add(AncestorSlot(f, fAdopt))
                nextSlots.add(AncestorSlot(m, mAdopt))
                nextLevel.add(
                    AncestorBranchNode(
                        person = f,
                        pathIds = if (f != null) node.pathIds + f.id.trim().lowercase() else node.pathIds
                    )
                )
                nextLevel.add(
                    AncestorBranchNode(
                        person = m,
                        pathIds = if (m != null) node.pathIds + m.id.trim().lowercase() else node.pathIds
                    )
                )
            }

            if (!anyFound) break
            rings.add(nextSlots)
            currentLevel = nextLevel
        }

        val numRings = maxOf(1, rings.size)
        val maxRingSlots = rings.maxOfOrNull { it.size } ?: 2
        val totalFound = rings.sumOf { r -> r.count { it.person != null } }
        val isGrownPlant = totalFound >= 48 || maxRingSlots >= 28 || numRings >= 5
        val worldSize = if (isGrownPlant) 1520f else 860f
        val rCenter = if (isGrownPlant) 128f else 86f
        val maxRadius = if (isGrownPlant) 710f else 394f
        val ringGap = if (isGrownPlant) 8f else 6f
        val ringThick = ((maxRadius - rCenter - numRings * ringGap) / numRings).coerceAtLeast(36f)

        val startDeg = -90f - sweepDegrees * 0.5f
        val slices = mutableListOf<FanSlice>()

        rings.forEachIndexed { ri, ringSlots ->
            val r1 = rCenter + ri * (ringThick + ringGap) + ringGap
            val r2 = r1 + ringThick
            val midR = (r1 + r2) * 0.5f
            val count = ringSlots.size
            val slotSpan = sweepDegrees / count.toFloat()
            val gapDeg = computeAngularGapDeg(slotSpan, midR, count > 1, isGrownPlant)

            ringSlots.forEachIndexed { wi, slot ->
                val a1 = startDeg + wi * slotSpan + gapDeg * 0.5f
                val a2 = (startDeg + (wi + 1) * slotSpan - gapDeg * 0.5f).coerceAtLeast(a1 + 0.05f)
                val safeEnd = min(a2, a1 + 359.6f)
                val isPaternal = wi < count / 2
                val roleLabel = when (ri) {
                    0 -> if (wi == 0) "Father" else "Mother"
                    1 -> when (wi) {
                        0 -> "Paternal Grandfather"
                        1 -> "Paternal Grandmother"
                        2 -> "Maternal Grandfather"
                        else -> "Maternal Grandmother"
                    }
                    else -> "${if (isPaternal) "Paternal" else "Maternal"} Gen ${ri + 1}"
                }

                if (slot.person == null) {
                    slices.add(
                        FanSlice(
                            person = null,
                            ringIndex = ri,
                            generationNumber = (genMap[focal.id] ?: (ri + 2)) - (ri + 1),
                            branchIndex = if (isPaternal) 0 else 1,
                            branchLabel = if (isPaternal) "Paternal Line" else "Maternal Line",
                            roleLabel = roleLabel,
                            yearsLabel = "",
                            isAdoptiveEdge = false,
                            startAngleDeg = a1,
                            endAngleDeg = safeEnd,
                            innerRadius = r1,
                            outerRadius = r2,
                            isGhost = true
                        )
                    )
                } else {
                    slices.add(
                        makeSlice(
                            person = slot.person,
                            ringIndex = ri,
                            genNumber = genMap[slot.person.id] ?: 1,
                            branchIndex = if (isPaternal) 0 else 1,
                            branchLabel = if (isPaternal) "Paternal Line" else "Maternal Line",
                            isAdoptiveEdge = slot.isAdoptive,
                            startDeg = a1,
                            endDeg = safeEnd,
                            r1 = r1,
                            r2 = r2,
                            kinshipRef = kinshipRef,
                            allPersons = persons,
                            customRolePrefix = roleLabel
                        )
                    )
                }
            }
        }

        val ringLabels = (0 until rings.size).map { idx ->
            when (idx) {
                0 -> "Parents"
                1 -> "Grandparents"
                2 -> "Great-Grandparents"
                else -> "Ring ${idx + 1}"
            }
        }

        return FanLayoutResult(
            mode = FanMode.ANCESTOR_WHEEL,
            sweepDegrees = sweepDegrees,
            worldSize = worldSize,
            center = FanCenterSpec(
                title = focal.firstName.ifBlank { "Root" },
                subtitle = focal.lastName.uppercase(),
                meta = formatYearsLabel(focal).ifBlank { "Gen ${genMap[focal.id] ?: 1}" },
                centerPersonId = focal.id,
                radius = rCenter,
                centerMemberIds = listOf(focal.id)
            ),
            slices = slices,
            ringCount = rings.size,
            totalDisplayed = totalFound,
            branchNames = listOf("Paternal Line", "Maternal Line"),
            ringLabels = ringLabels,
            isGrownPlant = isGrownPlant
        )
    }

    private fun makeSlice(
        person: Person,
        ringIndex: Int,
        genNumber: Int,
        branchIndex: Int,
        branchLabel: String,
        isAdoptiveEdge: Boolean,
        startDeg: Float,
        endDeg: Float,
        r1: Float,
        r2: Float,
        kinshipRef: Person,
        allPersons: List<Person>,
        customRolePrefix: String? = null
    ): FanSlice {
        val years = formatYearsLabel(person)
        val kinship = if (customRolePrefix != null) {
            customRolePrefix
        } else if (person.id != kinshipRef.id) {
            runCatching { KinshipTitleHelper.resolveTitle(person, kinshipRef, allPersons) }
                .getOrNull()
                .orEmpty()
        } else {
            "Focal Member"
        }

        val role = when {
            kinship.isNotBlank() && isAdoptiveEdge -> "$kinship · Adoptive"
            kinship.isNotBlank() -> kinship
            isAdoptiveEdge -> "Gen $genNumber · Adoptive"
            else -> "Gen $genNumber"
        }

        return FanSlice(
            person = person,
            ringIndex = ringIndex,
            generationNumber = genNumber,
            branchIndex = branchIndex,
            branchLabel = branchLabel,
            roleLabel = role,
            yearsLabel = years,
            isAdoptiveEdge = isAdoptiveEdge,
            startAngleDeg = startDeg,
            endAngleDeg = endDeg,
            innerRadius = r1,
            outerRadius = r2,
            isGhost = false
        )
    }

    private fun computeAngularGapDeg(
        spanDeg: Float,
        midR: Float,
        needsGap: Boolean,
        isGrownPlant: Boolean
    ): Float {
        if (!needsGap || spanDeg <= 0.35f) return 0f
        val worldGapPx = if (isGrownPlant) 3.0f else 4.5f
        val radGap = worldGapPx / midR.coerceAtLeast(40f)
        val degGap = (radGap * 180f / Math.PI.toFloat())
        return min(spanDeg * 0.12f, degGap)
    }

    private fun wouldCreateSpanningCycle(
        childId: String,
        candidateParentId: String,
        parentMap: Map<String, String>
    ): Boolean {
        if (childId == candidateParentId) return true
        var curr: String? = candidateParentId
        val seen = HashSet<String>()
        while (curr != null) {
            if (curr == childId) return true
            if (!seen.add(curr)) return true
            curr = parentMap[curr]
        }
        return false
    }

    private fun childOrderGroup(child: Person, anchor: Person, companions: List<Person>): Int {
        val otherParentId = when {
            child.fatherId == anchor.id -> child.motherId
            child.motherId == anchor.id -> child.fatherId
            else -> null
        } ?: return 1
        if (otherParentId == anchor.spouseId) return 1
        val compIdx = companions.indexOfFirst { it.id == otherParentId }
        return if (compIdx >= 0) compIdx + 2 else 0
    }

    private fun pickPrimaryFounder(persons: List<Person>, genMap: Map<String, Int>): Person {
        return persons.minWithOrNull(
            compareBy<Person> { genMap[it.id] ?: 1 }
                .thenBy { if (it.fatherId == null && it.motherId == null) 0 else 1 }
                .thenBy { it.birthDate.ifBlank { "9999" } }
                .thenBy { it.firstName }
                .thenBy { it.id }
        ) ?: persons.first()
    }

    /**
     * Collects everyone directly connected in [selectedPersonId]'s bloodline & marital circle:
     * upward ancestors, downward descendants, active spouse, and recorded former spouses.
     */
    fun computeBloodlineSpotlight(selectedPersonId: String, persons: List<Person>): Set<String> {
        if (selectedPersonId.isBlank() || persons.isEmpty()) return emptySet()
        val byId = persons.associateBy { it.id }
        if (!byId.containsKey(selectedPersonId)) return emptySet()

        val result = linkedSetOf(selectedPersonId)

        // Upward ancestors
        val upQueue = ArrayDeque<String>()
        upQueue.add(selectedPersonId)
        val upVisited = HashSet<String>()
        while (upQueue.isNotEmpty()) {
            val cid = upQueue.removeFirst()
            if (!upVisited.add(cid)) continue
            result.add(cid)
            val p = byId[cid] ?: continue
            p.fatherId?.takeIf { byId.containsKey(it) }?.let { upQueue.add(it) }
            p.motherId?.takeIf { byId.containsKey(it) }?.let { upQueue.add(it) }
        }

        // Downward descendants
        val childrenMap = mutableMapOf<String, MutableList<String>>()
        persons.forEach { ch ->
            ch.fatherId?.takeIf { byId.containsKey(it) }?.let { childrenMap.getOrPut(it) { mutableListOf() }.add(ch.id) }
            ch.motherId?.takeIf { byId.containsKey(it) }?.let { childrenMap.getOrPut(it) { mutableListOf() }.add(ch.id) }
        }
        val dnQueue = ArrayDeque<String>()
        dnQueue.add(selectedPersonId)
        val dnVisited = HashSet<String>()
        while (dnQueue.isNotEmpty()) {
            val pid = dnQueue.removeFirst()
            if (!dnVisited.add(pid)) continue
            result.add(pid)
            childrenMap[pid].orEmpty().forEach { chId -> dnQueue.add(chId) }
        }

        // Direct spouse(s) of the selected person
        byId[selectedPersonId]?.allSpouseIds()?.forEach { sid ->
            if (byId.containsKey(sid)) result.add(sid)
        }
        persons.forEach { p ->
            if (p.hasSpouseId(selectedPersonId)) result.add(p.id)
        }

        return result
    }

    /**
     * Case-insensitive substring search across names and birth years for the live Fan Chart search box.
     */
    fun findSearchMatches(
        query: String,
        persons: List<Person>,
        genMap: Map<String, Int> = emptyMap(),
        limit: Int = 12,
        privacy: com.example.btproject2.models.PrivacySettings? = null,
        role: com.example.btproject2.utils.TreePrivacyPolicyEngine.EffectiveTreeRole =
            com.example.btproject2.utils.TreePrivacyPolicyEngine.EffectiveTreeRole.OWNER
    ): List<Person> {
        val clean = query.trim().lowercase()
        if (clean.isEmpty() || persons.isEmpty()) return emptyList()
        return persons
            .filter { p ->
                com.example.btproject2.utils.TreePrivacyPolicyEngine.matchesSafeSearchQuery(p, clean, privacy, role)
            }
            .sortedWith(
                compareBy<Person> {
                    if ("${it.firstName} ${it.lastName}".trim().lowercase().startsWith(clean)) 0 else 1
                }.thenBy { genMap[it.id] ?: 1 }
                    .thenBy { it.firstName }
                    .thenBy { it.lastName }
            )
            .take(limit)
    }

    fun formatYearsLabel(person: Person): String {
        val birthYear = YEAR_REGEX.find(person.birthDate)?.value.orEmpty()
        val deathYear = YEAR_REGEX.find(person.deathDate)?.value.orEmpty()
        return when {
            birthYear.isNotEmpty() && !person.isLiving && deathYear.isNotEmpty() -> "($birthYear – $deathYear)"
            birthYear.isNotEmpty() && !person.isLiving -> "($birthYear – †)"
            birthYear.isNotEmpty() -> "($birthYear – )"
            !person.isLiving && deathYear.isNotEmpty() -> "(– $deathYear)"
            !person.isLiving -> "(†)"
            else -> ""
        }
    }
}
