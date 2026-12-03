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
        val collapsedLabel: String
    )

    data class RevealStateResult(
        val unfoldedClans: Set<String>,
        val foldedUnions: Set<String>,
        val expandedFormerWingHubIds: Set<String>,
        val activeFormerIndexByHub: Map<String, Int>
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
        val isUnfolded: Boolean
    )

    data class ClanHighlightBox(
        val clanKey: String,
        val label: String,
        val minGenRow: Int,
        val maxGenRow: Int,
        val minColSlot: Float,
        val maxColSlot: Float
    )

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
        val formerSpouseWings: List<FormerSpouseWingSpec> = emptyList()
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
        focalPersonId: String? = null
    ): Set<String> {
        if (persons.size <= 24) return emptySet()
        val graph = buildStructuralUnits(persons)
        val focalCanon = canon(focalPersonId).takeIf { it.isNotEmpty() }
            ?: canon(GenerationHierarchyEngine.findBestPedigreeFocalMember(persons)?.id)
            ?: canon(persons.firstOrNull()?.id)

        // Protect focal lineage + top founder backbone so user always sees anchor spine cleanly
        val protectedUnits = mutableSetOf<String>()
        if (focalCanon.isNotEmpty()) {
            var curUnit = graph.personToUnitId[focalCanon]
            val seen = mutableSetOf<String>()
            while (curUnit != null && seen.add(curUnit)) {
                protectedUnits.add(curUnit)
                curUnit = graph.parentUnitOf[curUnit]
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
     * When Focus Fold (Accordion) is active and user unfolds [targetUnionKey], folds sibling unions
     * on the same generation row so the screen never explodes sideways.
     */
    fun applyFocusFoldToggle(
        persons: List<Person>,
        targetUnionKey: String,
        currentFoldedUnions: Set<String>
    ): Set<String> {
        val next = currentFoldedUnions.toMutableSet()
        if (targetUnionKey in next) {
            next.remove(targetUnionKey)
            val graph = buildStructuralUnits(persons)
            val targetUnitId = graph.unionToUnitId[targetUnionKey] ?: return next
            val targetGen = graph.unitsById[targetUnitId]?.genRow ?: return next
            graph.unitsById.values.forEach { u ->
                if (u.genRow == targetGen) {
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

    /**
     * Computes complete reveal state (unfolded in-law clans, unfolded downward unions, AND
     * any collapsed Direction-1 former-spouse outer wing + active index) for [targetPersonId].
     */
    fun computeFullRevealStateForPerson(
        persons: List<Person>,
        targetPersonId: String,
        currentUnfoldedClans: Set<String>,
        currentFoldedUnions: Set<String>,
        currentExpandedFormerWingHubIds: Set<String> = emptySet(),
        currentActiveFormerIndexByHub: Map<String, Int> = emptyMap()
    ): RevealStateResult {
        val graph = buildStructuralUnits(persons)
        val nextClans = currentUnfoldedClans.toMutableSet()
        val nextFolded = currentFoldedUnions.toMutableSet()
        val nextExpandedWings = currentExpandedFormerWingHubIds.toMutableSet()
        val nextActiveFormerIdx = currentActiveFormerIndexByHub.toMutableMap()

        val targetCanon = canon(targetPersonId)
        val targetUnitId = graph.personToUnitId[targetCanon]
            ?: return RevealStateResult(nextClans, nextFolded, nextExpandedWings, nextActiveFormerIdx)

        // If target belongs to an in-law clan, unfold that clan automatically
        graph.unitClanKey[targetUnitId]?.let { clanKey ->
            nextClans.add(clanKey)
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
        return RevealStateResult(nextClans, nextFolded, nextExpandedWings, nextActiveFormerIdx)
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
        activeFormerIndexByHub: Map<String, Int> = emptyMap()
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

        val graph = buildStructuralUnits(persons)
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
                    collapsedLabel = collapsedLabel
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

        val effectiveFoldedUnions = foldedUnionIds + hiddenFormerUnionKeys

        // Determine which units are hidden by downward folded unions OR collapsed former-spouse wings
        val hiddenUnitIds = mutableSetOf<String>()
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

        // Determine visible roots & visible units (filtering folded in-law clans unless unfolded or autoCollapse disabled)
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
        graph.primaryRoots.forEach { rid -> collectVisibleSubtree(rid) }

        val activeClanBoxesRaw = mutableListOf<Triple<String, String, Set<String>>>()
        val attachedInLawSideByPrimaryChild = mutableMapOf<String, Pair<MutableList<String>, MutableList<String>>>()
        graph.inLawClans.forEach { clan ->
            val shouldShow = !autoCollapseUnclaimedInLaws || clan.clanKey in unfoldedClanKeys
            if (shouldShow) {
                clan.rootUnitIds.forEach { rid -> collectVisibleSubtree(rid) }
                val clanMemberUnits = clan.memberUnitIds.filter { it in visibleUnitSet }.toMutableSet()
                clan.bridgeUnitId.takeIf { it in visibleUnitSet }?.let { clanMemberUnits.add(it) }
                activeClanBoxesRaw.add(Triple(clan.clanKey, "${clan.surname} Clan", clanMemberUnits))

                // Attach this in-law root beside its bridged child subtree so it aligns RIGHT above the bridged spouse!
                val listPair = attachedInLawSideByPrimaryChild.getOrPut(clan.bridgeUnitId) {
                    mutableListOf<String>() to mutableListOf()
                }
                if (clan.attachSide == AttachSide.RIGHT) {
                    listPair.second.addAll(clan.rootUnitIds)
                } else {
                    listPair.first.addAll(clan.rootUnitIds)
                }
            }
        }

        // Include any floating/orphan components not in primary or in-law clans
        val visibleRootsOrdered = mutableListOf<String>()
        graph.primaryRoots.forEach { rid ->
            if (rid in visibleUnitSet) visibleRootsOrdered.add(rid)
        }
        val alreadyAttachedInLawRoots = attachedInLawSideByPrimaryChild.values.flatMap { it.first + it.second }.toSet()
        graph.disconnectedIslandRoots.forEach { rid ->
            collectVisibleSubtree(rid)
            if (rid in visibleUnitSet) visibleRootsOrdered.add(rid)
        }
        // Fallback: if an in-law root's bridge wasn't reached via primary (e.g. folded away), render at top level if unfolded
        graph.inLawClans.forEach { clan ->
            if ((!autoCollapseUnclaimedInLaws || clan.clanKey in unfoldedClanKeys)) {
                clan.rootUnitIds.forEach { rid ->
                    if (rid in visibleUnitSet && rid !in alreadyAttachedInLawRoots && rid !in visibleRootsOrdered) {
                        visibleRootsOrdered.add(rid)
                    }
                }
            }
        }

        // Order persons horizontally inside every visible unit cleanly:
        // [Visible former spouses left of hub] + [Left partner] + [Right partner] + [Visible former spouses right of spouse]
        visibleUnitSet.forEach { uid ->
            val u = graph.unitsById[uid] ?: return@forEach
            val ordered = mutableListOf<String>()
            val leftPartnerId = canon(u.primary.id)
            val rightPartnerId = u.spouse?.let { canon(it.id) }
            val (formerLeft, formerRight) = partitionFormerSpouses(u)
            val (visLeft, visRight) = visibleFormerIdsByUnit[uid]
                ?: (formerLeft.map { canon(it.id) }.toSet() to formerRight.map { canon(it.id) }.toSet())

            formerLeft.filter { canon(it.id) in visLeft }.forEach { ordered.add(canon(it.id)) }
            ordered.add(leftPartnerId)
            if (rightPartnerId != null) ordered.add(rightPartnerId)
            formerRight.filter { canon(it.id) in visRight }.forEach { ordered.add(canon(it.id)) }

            u.orderedPersonIds.clear()
            u.orderedPersonIds.addAll(ordered.distinct())
        }

        // ── Measure logical Grid Column spans cleanly (zero Tier-2 sibling drop!) ──
        val unitSpanMemo = mutableMapOf<String, Float>()
        fun measureSubtreeCols(unitId: String, visiting: MutableSet<String>): Float {
            unitSpanMemo[unitId]?.let { return it }
            if (unitId !in visibleUnitSet || !visiting.add(unitId)) return 0f
            val u = graph.unitsById[unitId] ?: return 0f
            val ownCols = u.orderedPersonIds.size.coerceAtLeast(1).toFloat()

            val visibleChildren = getVisibleChildrenOrdered(u, visibleUnitSet, effectiveFoldedUnions)
            var childSpanSum = 0f
            if (visibleChildren.isNotEmpty()) {
                visibleChildren.forEachIndexed { idx, cid ->
                    if (idx > 0) childSpanSum += 0.35f
                    childSpanSum += measureSubtreeCols(cid, visiting)
                }
            }

            // Include width of any inline-unfolded in-law clans attached left/right of this unit!
            val attached = attachedInLawSideByPrimaryChild[unitId]
            val extraLeft = attached?.first?.sumOf { measureSubtreeCols(it, visiting).toDouble() + 0.45 }?.toFloat() ?: 0f
            val extraRight = attached?.second?.sumOf { measureSubtreeCols(it, visiting).toDouble() + 0.45 }?.toFloat() ?: 0f

            val core = maxOf(ownCols, childSpanSum)
            val total = core + extraLeft + extraRight
            visiting.remove(unitId)
            u.spanCols = total
            unitSpanMemo[unitId] = total
            return total
        }

        // ── Recursively Assign Logical Grid Columns (GenRow locked strictly, ColSlot centered!) ──
        val unitLeftCol = mutableMapOf<String, Float>()
        val unitOwnStartCol = mutableMapOf<String, Float>()
        val assignedUnits = mutableSetOf<String>()

        fun assignUnitCols(unitId: String, startCol: Float) {
            if (unitId !in visibleUnitSet || !assignedUnits.add(unitId)) return
            val u = graph.unitsById[unitId] ?: return
            val attached = attachedInLawSideByPrimaryChild[unitId]

            var curCol = startCol
            attached?.first?.forEach { leftClanRoot ->
                val w = measureSubtreeCols(leftClanRoot, mutableSetOf())
                assignUnitCols(leftClanRoot, curCol)
                curCol += w + 0.45f
            }

            val visibleChildren = getVisibleChildrenOrdered(u, visibleUnitSet, effectiveFoldedUnions)
            val ownCols = u.orderedPersonIds.size.coerceAtLeast(1).toFloat()
            var childSpanSum = 0f
            visibleChildren.forEachIndexed { idx, cid ->
                if (idx > 0) childSpanSum += 0.35f
                childSpanSum += measureSubtreeCols(cid, mutableSetOf())
            }
            val coreWidth = maxOf(ownCols, childSpanSum)
            val coreStart = curCol
            val ownStart = coreStart + (coreWidth - ownCols) / 2f

            unitLeftCol[unitId] = coreStart
            unitOwnStartCol[unitId] = ownStart

            var childCursor = coreStart + (coreWidth - childSpanSum) / 2f
            visibleChildren.forEachIndexed { idx, cid ->
                if (idx > 0) childCursor += 0.35f
                val cw = measureSubtreeCols(cid, mutableSetOf())
                assignUnitCols(cid, childCursor)
                childCursor += cw
            }

            curCol = coreStart + coreWidth
            attached?.second?.forEach { rightClanRoot ->
                curCol += 0.45f
                val w = measureSubtreeCols(rightClanRoot, mutableSetOf())
                assignUnitCols(rightClanRoot, curCol)
                curCol += w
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

        // Protect active couples from letting a custom-dragged third relative sit physically between them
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
                val oCol = personColSlot[otherCanon] ?: return@forEach
                if (oCol > minPairCol - 0.1f && oCol < maxPairCol + 0.1f) {
                    personColSlot[otherCanon] = if (oCol <= midPairCol) minPairCol - 1.0f else maxPairCol + 1.0f
                }
            }
        }

        // Enforce strict collision-free spacing per Generation Row (`minGap >= 1.0f` + collapsed wing pill pad)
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
                    (if (curId in collapsedLeftPillHubCanons) 0.65f else 0f)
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

        // Shift everything left so minimum colSlot across the whole canvas leaves room for any outer pill
        val leftmostCanon = personColSlot.minByOrNull { it.value }?.key
        val targetMinCol = if (leftmostCanon != null && leftmostCanon in collapsedLeftPillHubCanons) 1.15f else 0.5f
        val minCol = personColSlot.values.minOrNull() ?: 0f
        if (minCol < targetMinCol || minCol > targetMinCol) {
            val shift = targetMinCol - minCol
            personColSlot.keys.forEach { k ->
                personColSlot[k] = (personColSlot[k] ?: 0f) + shift
            }
        }

        // Build final Clan Pills & Bridge maps
        val clanPillByPersonCanon = mutableMapOf<String, ClanUnfoldPill>()
        val clanKeysByBridgePerson = mutableMapOf<String, String>()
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
                    isUnfolded = clan.clanKey in unfoldedClanKeys
                )
            }
        }

        // Build semantic color role per visible node
        val mergedCoupleChildUnitIds = graph.unitsById.values.filter { u ->
            u.spouse != null && graph.unitClanKey[u.unitId] == null &&
                listOfNotNull(canon(u.primary.id), canon(u.spouse.id)).any { graph.bridgePersonToClan.containsKey(it) }
        }.flatMap { it.childUnitIdsByUnion.values.flatten() }.toHashSet()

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
                uid in mergedCoupleChildUnitIds -> NodeColorRole.MERGED_DESCENDANT
                clanKey != null || graph.bridgePersonToClan.containsKey(pCanon) -> NodeColorRole.IN_LAW_CLAN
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

        // Precompute exact Union placements (Main union + Former Spouse unions inside each visible FamilyUnit)
        val unionPlacements = mutableListOf<UnionPlacement>()
        val busLaneCounterByGen = mutableMapOf<Int, Int>()

        visibleUnitSet.forEach { uid ->
            val u = graph.unitsById[uid] ?: return@forEach
            val unitRow = (u.genRow - minRowGen)

            fun buildUnionPlacement(unionKey: String, p1: Person, p2: Person?, isFormerSlot: Boolean) {
                val p1Pos = nodeByPersonId[p1.id]
                val p2Pos = p2?.let { nodeByPersonId[it.id] }
                if (p1Pos == null) return

                val directChildUids = u.childUnitIdsByUnion[unionKey].orEmpty()
                val directChildPersonIds = u.directChildIdsByUnion[unionKey].orEmpty()
                val isFolded = unionKey in foldedUnionIds
                val hiddenCount = if (isFolded) countDescendantPeople(directChildUids, graph.unitsById) else 0

                val visibleKidIds = if (isFolded) emptyList() else directChildPersonIds.filter { cid ->
                    nodeByPersonId.containsKey(cid)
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

                // Emit if couple exists OR single parent has children (single parent without children needs no union heart)
                if (p2 != null || directChildUids.isNotEmpty()) {
                    unionPlacements.add(
                        UnionPlacement(
                            unionKey = unionKey,
                            unitId = uid,
                            genRow = unitRow,
                            leftPersonId = leftId,
                            rightPersonId = rightId,
                            kind = unionKind,
                            midColSlot = midCol,
                            hasChildren = directChildUids.isNotEmpty(),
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

        // Assign collision-free bus lane offsets ONLY when two parent buses on the same row overlap horizontally
        val busesWithChildrenByGen = unionPlacements.indices
            .filter { unionPlacements[it].childIds.isNotEmpty() }
            .groupBy { unionPlacements[it].genRow }
        busesWithChildrenByGen.forEach { (_, indices) ->
            val occupiedIntervals = mutableListOf<Triple<Float, Float, Int>>() // minC, maxC, laneIdx
            indices.forEach { idx ->
                val up = unionPlacements[idx]
                val kidCols = up.childIds.mapNotNull { nodeByPersonId[it]?.colSlot }
                if (kidCols.isEmpty()) return@forEach
                val minC = minOf(up.midColSlot, kidCols.minOrNull()!!) - 0.1f
                val maxC = maxOf(up.midColSlot, kidCols.maxOrNull()!!) + 0.1f
                var lane = 0
                while (occupiedIntervals.any { (a, b, l) -> l == lane && !(maxC < a || minC > b) }) {
                    lane++
                }
                occupiedIntervals.add(Triple(minC, maxC, lane))
                unionPlacements[idx] = up.copy(busLaneOffsetIndex = lane)
            }
        }

        // Build clean bounding highlight boxes around unfolded merged clans
        val clanBoxes = mutableListOf<ClanHighlightBox>()
        activeClanBoxesRaw.forEach { (clanKey, label, memberUnits) ->
            val clanNodes = nodePlacements.filter { it.unitId in memberUnits }
            if (clanNodes.size >= 2) {
                clanBoxes.add(
                    ClanHighlightBox(
                        clanKey = clanKey,
                        label = label,
                        minGenRow = clanNodes.minOf { it.genRow },
                        maxGenRow = clanNodes.maxOf { it.genRow },
                        minColSlot = clanNodes.minOf { it.colSlot },
                        maxColSlot = clanNodes.maxOf { it.colSlot }
                    )
                )
            }
        }

        val visibleWings = pendingWings.mapNotNull { w ->
            val hubNode = nodeByPersonId[w.hubPersonId] ?: nodeByPersonId[canon(w.hubPersonId)] ?: return@mapNotNull null
            w.copy(genRow = hubNode.genRow)
        }

        val maxGen = nodePlacements.maxOfOrNull { it.genRow } ?: 0
        val maxCol = maxOf(
            nodePlacements.maxOfOrNull { node ->
                val pad = if (canon(node.person.id) in collapsedRightPillHubCanons) 1.1f else 0.6f
                node.colSlot + pad
            } ?: 1f,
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
            formerSpouseWings = visibleWings
        )
    }

    private enum class AttachSide { LEFT, RIGHT }

    private data class InLawClanSpec(
        val clanKey: String,
        val surname: String,
        val bridgePersonId: String,
        val bridgeUnitId: String,
        val rootUnitIds: List<String>,
        val memberUnitIds: Set<String>,
        val memberCount: Int,
        val attachSide: AttachSide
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
        val inLawClans: List<InLawClanSpec>,
        val disconnectedIslandRoots: List<String>,
        val unitClanKey: Map<String, String>,
        val bridgePersonToClan: Map<String, String>
    )

    private fun mainUnionKey(unitId: String): String = "${unitId}__main"
    private fun singleParentUnionKey(unitId: String, parentId: String): String = "${unitId}__single__${canon(parentId)}"
    private fun formerUnionKey(unitId: String, formerId: String): String = "${unitId}__former__${canon(formerId)}"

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

    private fun buildStructuralUnits(persons: List<Person>): StructuralGraph {
        val byCanonId = persons.associateBy { canon(it.id) }.filterKeys { it.isNotEmpty() }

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

        // 1. Resolve active 1-to-1 couples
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
            val sC = canon(p.spouseId)
            val sp = if (sC.isNotEmpty()) byCanonId[sC] else null
            if (sp != null && isValidPair(p, sp) && !spouseMap.containsKey(pC) && !spouseMap.containsKey(sC)) {
                spouseMap[pC] = sp.id
                spouseMap[sC] = p.id
            }
        }
        persons.forEach { p ->
            val fC = canon(p.fatherId)
            val mC = canon(p.motherId)
            val fObj = if (fC.isNotEmpty()) byCanonId[fC] else null
            val mObj = if (mC.isNotEmpty()) byCanonId[mC] else null
            if (fObj != null && mObj != null && !spouseMap.containsKey(fC) && !spouseMap.containsKey(mC) && isValidPair(fObj, mObj)) {
                spouseMap[fC] = mObj.id
                spouseMap[mC] = fObj.id
            }
        }

        val gen1Map = GenerationHierarchyEngine.computeGenerations1Based(persons, spouseMap)
        val gen0Map = gen1Map.mapValues { (_, g) -> maxOf(0, g - 1) }

        // 2. Build immutable String-ID FamilyUnits
        val unitsById = linkedMapOf<String, InternalUnit>()
        val personToUnitId = mutableMapOf<String, String>()

        persons.forEach { p ->
            val pC = canon(p.id)
            if (personToUnitId.containsKey(pC)) return@forEach

            val sp = spouseMap[pC]?.let { byCanonId[canon(it)] }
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
                    if (fUnitId != unit.unitId &&
                        fUnit.spouse == null &&
                        fUnit.formerSpouses.isEmpty() &&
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

        val naturalRoots = allUnitIds.filter { uid ->
            val u = unitsById[uid]!!
            val members = listOfNotNull(u.primary, u.spouse) + u.formerSpouses
            members.none { hasParentsInTree(it) }
        }.sortedWith(
            compareBy<String> { unitsById[it]!!.genRow }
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

        fun claimPass(coupledOnly: Boolean) {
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

                    // Determine exact biological union key (former spouse, single-parent within married unit, or main union)
                    val matchedKid = matchingKids.first()
                    val kF = canon(matchedKid.fatherId)
                    val kM = canon(matchedKid.motherId)
                    val matchedFormer = unit.formerSpouses.firstOrNull { f ->
                        val fC = canon(f.id)
                        fC == kF || fC == kM
                    }
                    val pCanon = canon(unit.primary.id)
                    val spCanon = unit.spouse?.let { canon(it.id) }
                    val hasP = pCanon == kF || pCanon == kM
                    val hasSp = spCanon != null && (spCanon == kF || spCanon == kM)

                    val uKey = when {
                        matchedFormer != null -> formerUnionKey(uid, matchedFormer.id)
                        unit.spouse != null && hasP && !hasSp -> singleParentUnionKey(uid, unit.primary.id)
                        unit.spouse != null && hasSp && !hasP -> singleParentUnionKey(uid, unit.spouse.id)
                        else -> mainUnionKey(uid)
                    }

                    // Pick which biological child inside cUnit corresponds to this parent unit
                    val bioKidInChildUnit = matchingKids.firstOrNull { k ->
                        canon(k.fatherId) in unitMemberCanons || canon(k.motherId) in unitMemberCanons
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

        claimPass(coupledOnly = true)
        claimPass(coupledOnly = false)

        // Ensure every unionKey is mapped back to unitId even if its children are hidden/unclaimed
        unitsById.values.forEach { u ->
            unionToUnitId[mainUnionKey(u.unitId)] = u.unitId
            unionToUnitId[singleParentUnionKey(u.unitId, u.primary.id)] = u.unitId
            u.spouse?.let { sp -> unionToUnitId[singleParentUnionKey(u.unitId, sp.id)] = u.unitId }
            u.formerSpouses.forEach { f ->
                unionToUnitId[formerUnionKey(u.unitId, f.id)] = u.unitId
            }
        }

        // Partition roots into: Primary Backbone Root(s), Merged In-Law Clan Roots, and Disconnected Islands
        val allRoots = allUnitIds.filter { it !in claimedChildUnitIds }.sortedWith(
            compareBy<String> { unitsById[it]!!.genRow }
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

        // Detect which other roots connect (via an unclaimed parent-child link to a spouse in primaryUnits)
        // vs truly disconnected islands!
        val primaryRoots = if (primaryAnchorRoot != null) listOf(primaryAnchorRoot) else emptyList()
        val unitClanKey = mutableMapOf<String, String>()
        val bridgePersonToClan = mutableMapOf<String, String>()
        val inLawClans = mutableListOf<InLawClanSpec>()
        val disconnectedIslandRoots = mutableListOf<String>()

        val otherRoots = allRoots.filter { it != primaryAnchorRoot }
        val visitedInLawUnits = mutableSetOf<String>()

        otherRoots.forEach { rid ->
            if (rid in visitedInLawUnits || rid in primaryUnits) return@forEach

            // Traverse downward from this root across unit links AND biological parent links to primary spouses!
            val subUnitIds = linkedSetOf<String>()
            val bridgedLinks = mutableListOf<Pair<String, Person>>() // (bridgeTargetUnitId, bridgeChild)

            val q = ArrayDeque<String>()
            q.add(rid)
            while (q.isNotEmpty()) {
                val uid = q.removeFirst()
                if (uid in primaryUnits || !subUnitIds.add(uid)) continue
                val u = unitsById[uid] ?: continue
                u.childUnitIdsByUnion.values.flatten().forEach { cid -> q.add(cid) }

                // Check if any member of u has a child currently inside primaryUnits (the marriage bridge!)
                val members = listOfNotNull(u.primary, u.spouse) + u.formerSpouses
                members.forEach { m ->
                    childrenOfPerson[canon(m.id)]?.forEach { ch ->
                        val chUid = personToUnitId[canon(ch.id)] ?: return@forEach
                        if (chUid in primaryUnits && bridgedLinks.none { canon(it.second.id) == canon(ch.id) }) {
                            bridgedLinks.add(chUid to ch)
                        }
                    }
                }
            }

            if (bridgedLinks.isNotEmpty()) {
                val (bUid, bPerson) = bridgedLinks.first()
                val clanKey = "clan_${rid}"
                val rootUnit = unitsById[rid]!!
                val surname = bPerson.effectiveBirthSurname.ifBlank {
                    rootUnit.primary.lastName.ifBlank { "In-Law" }
                }
                val memberCount = subUnitIds.sumOf { uid ->
                    val u = unitsById[uid]!!
                    listOfNotNull(u.primary, u.spouse).size + u.formerSpouses.size
                }

                // Wire in-law direct child links onto every bridged spouse inside primaryUnits so connectors draw cleanly when unfolded!
                subUnitIds.forEach { uid ->
                    unitClanKey[uid] = clanKey
                    visitedInLawUnits.add(uid)
                    val u = unitsById[uid] ?: return@forEach
                    val unitMembers = listOfNotNull(u.primary, u.spouse) + u.formerSpouses
                    bridgedLinks.forEach { (_, targetChild) ->
                        val isDirectParentOfBridge = unitMembers.any { m ->
                            canon(m.id) == canon(targetChild.fatherId) || canon(m.id) == canon(targetChild.motherId)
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
                bridgedLinks.forEach { (_, targetChild) ->
                    bridgePersonToClan[canon(targetChild.id)] = clanKey
                }

                // Attach left if bridged person sits on left side of unit (e.g. husband), right if on right side (wife)
                val bUnit = unitsById[bUid]
                val isLeftSide = bUnit != null && canon(bUnit.primary.id) == canon(bPerson.id) && bUnit.spouse != null
                val attachSide = if (isLeftSide) AttachSide.LEFT else AttachSide.RIGHT

                inLawClans.add(
                    InLawClanSpec(
                        clanKey = clanKey,
                        surname = surname,
                        bridgePersonId = bPerson.id,
                        bridgeUnitId = bUid,
                        rootUnitIds = listOf(rid),
                        memberUnitIds = subUnitIds,
                        memberCount = memberCount,
                        attachSide = attachSide
                    )
                )
            } else {
                disconnectedIslandRoots.add(rid)
            }
        }

        // Reorder each primary parent's children so LEFT-attached in-law bridges sit first and
        // RIGHT-attached in-law bridges sit last — eliminating cross-sibling intersections when unfolded!
        val clanByBridgeCanon = inLawClans.associateBy { canon(it.bridgePersonId) }
        unitsById.values.forEach { u ->
            u.childUnitIdsByUnion.values.forEach { list ->
                if (list.size >= 2) {
                    val leftBridged = mutableListOf<String>()
                    val regular = mutableListOf<String>()
                    val rightBridged = mutableListOf<String>()
                    list.forEach { cid ->
                        val cu = unitsById[cid]!!
                        val bridgeClan = listOfNotNull(cu.primary, cu.spouse)
                            .firstNotNullOfOrNull { clanByBridgeCanon[canon(it.id)] }
                        when (bridgeClan?.attachSide) {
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
            inLawClans = inLawClans,
            disconnectedIslandRoots = disconnectedIslandRoots,
            unitClanKey = unitClanKey,
            bridgePersonToClan = bridgePersonToClan
        )
    }

    private fun getVisibleChildrenOrdered(
        unit: InternalUnit,
        visibleUnitSet: Set<String>,
        foldedUnionIds: Set<String>
    ): List<String> {
        val result = mutableListOf<String>()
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
                unit.childUnitIdsByUnion[uKey]?.forEach { cid ->
                    if (cid in visibleUnitSet) result.add(cid)
                }
            }
        }
        return result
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
