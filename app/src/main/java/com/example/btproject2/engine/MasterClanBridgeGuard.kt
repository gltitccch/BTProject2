package com.example.btproject2.engine

import com.example.btproject2.models.FamilyTree
import com.example.btproject2.models.MasterClanBridgeRecord
import com.example.btproject2.models.Person

/**
 * Single source of truth protecting ONLY the original founding union link(s) of a
 * Merged Master Clan Tree across Marriage Union, Parent + Child (Biological & Adoptive RA 11642),
 * Same Relative (Shared Ancestor), and Sibling Lineage.
 *
 * Regular non-bridge edits and deletions always pass silently with zero interruption.
 * Also supports backward-compatible bridge matching for legacy already-merged Master Clan Trees
 * whose [FamilyTree.originalBridges] list was not yet persisted.
 */
object MasterClanBridgeGuard {

    enum class BridgeBreakActionKind {
        UNLINK_OR_REPLACE,
        DELETE_MEMBER
    }

    data class BridgeBreakResult(
        val clanTree: FamilyTree,
        val bridge: MasterClanBridgeRecord,
        val actionKind: BridgeBreakActionKind,
        val bridgeTypeLabel: String,
        val bridgeSummary: String,
        val affectedPersonName: String,
        val explanation: String
    )

    data class KeystoneLinkInfo(
        val isSharedRelativeAnchor: Boolean = false,
        val bridgedSpouseIds: Set<String> = emptySet(),
        val bridgedFatherIds: Set<String> = emptySet(),
        val bridgedMotherIds: Set<String> = emptySet(),
        val bridgedAdoptiveFatherIds: Set<String> = emptySet(),
        val bridgedAdoptiveMotherIds: Set<String> = emptySet(),
        val bridgedChildIds: Set<String> = emptySet(),
        val summaryLabel: String = ""
    ) {
        fun hasAnyKeystone(): Boolean =
            isSharedRelativeAnchor ||
                bridgedSpouseIds.isNotEmpty() ||
                bridgedFatherIds.isNotEmpty() ||
                bridgedMotherIds.isNotEmpty() ||
                bridgedAdoptiveFatherIds.isNotEmpty() ||
                bridgedAdoptiveMotherIds.isNotEmpty() ||
                bridgedChildIds.isNotEmpty()
    }

    /**
     * Resolves all active original founding bridge records for [tree] against [members].
     * Uses structured [FamilyTree.originalBridges] when available, and automatically falls back
     * to parsing [FamilyTree.bridgeHistory] / [FamilyTree.bridgeDescription] for legacy clans.
     */
    fun resolveEffectiveBridges(
        tree: FamilyTree?,
        members: List<Person>
    ): List<MasterClanBridgeRecord> {
        if (tree == null || !tree.isMergedClan() || members.isEmpty()) return emptyList()

        val byId = members.associateBy { it.id.trim().lowercase() }
        val resolvedStored = tree.originalBridges.mapNotNull { rec ->
            val mode = rec.bridgeMode.trim().uppercase()
            if (mode.isEmpty()) return@mapNotNull null
            val aOk = rec.mergedPersonAId.trim().lowercase() in byId
            val bOk = mode == MergeBridgeValidator.BridgeMode.SHARED_ANCESTOR.name ||
                rec.mergedPersonBId.trim().lowercase() in byId
            if (aOk && bOk) {
                rec
            } else {
                // Attempt name-based re-resolution if IDs changed during an older resync
                rebindBridgeByName(rec, members)
            }
        }
        if (resolvedStored.isNotEmpty()) return resolvedStored

        // Legacy fallback: reconstruct exact founding bridge(s) from saved bridgeHistory / bridgeDescription
        val summaries = (tree.bridgeHistory + listOf(tree.bridgeDescription))
            .map { stripLeadingSymbols(it) }
            .filter { it.isNotBlank() }
            .distinct()

        val parsed = summaries.mapNotNull { desc ->
            parseLegacyBridgeFromDescription(desc, tree, members)
        }
        return parsed.distinctBy {
            "${it.bridgeMode}|${it.mergedPersonAId.lowercase()}|${it.mergedPersonBId.lowercase()}"
        }
    }

    /**
     * Returns Direction A keystone badge metadata for [personId] so Member Details and Edit Member
     * highlight ONLY the founding union link(s) — zero badges on regular members or regular links.
     */
    fun getKeystoneBadgeInfoForMember(
        tree: FamilyTree?,
        members: List<Person>,
        personId: String
    ): KeystoneLinkInfo {
        if (tree == null || !tree.isMergedClan() || personId.isBlank()) return KeystoneLinkInfo()
        val bridges = resolveEffectiveBridges(tree, members)
        if (bridges.isEmpty()) return KeystoneLinkInfo()

        val targetNorm = personId.trim().lowercase()
        val byId = members.associateBy { it.id.trim().lowercase() }
        val target = byId[targetNorm] ?: return KeystoneLinkInfo()

        var isSharedAnchor = false
        val spouses = mutableSetOf<String>()
        val fathers = mutableSetOf<String>()
        val mothers = mutableSetOf<String>()
        val adoptFathers = mutableSetOf<String>()
        val adoptMothers = mutableSetOf<String>()
        val children = mutableSetOf<String>()
        var firstSummary = ""

        for (br in bridges) {
            val aNorm = br.mergedPersonAId.trim().lowercase()
            val bNorm = br.mergedPersonBId.trim().lowercase()
            when (br.bridgeMode.trim().uppercase()) {
                MergeBridgeValidator.BridgeMode.SPOUSAL_UNION.name -> {
                    if (targetNorm == aNorm && bNorm.isNotEmpty()) {
                        spouses.add(br.mergedPersonBId)
                        if (firstSummary.isBlank()) firstSummary = formatBridgeSummary(br, byId)
                    } else if (targetNorm == bNorm && aNorm.isNotEmpty()) {
                        spouses.add(br.mergedPersonAId)
                        if (firstSummary.isBlank()) firstSummary = formatBridgeSummary(br, byId)
                    }
                }
                MergeBridgeValidator.BridgeMode.PARENT_CHILD.name -> {
                    val parentId = if (br.parentIsTreeB) br.mergedPersonBId else br.mergedPersonAId
                    val childId = if (br.parentIsTreeB) br.mergedPersonAId else br.mergedPersonBId
                    val pNorm = parentId.trim().lowercase()
                    val cNorm = childId.trim().lowercase()
                    if (targetNorm == cNorm && pNorm.isNotEmpty()) {
                        val parentObj = byId[pNorm]
                        val isFemale = parentObj?.gender?.equals("Female", ignoreCase = true) == true
                        if (br.isAdoptiveParent) {
                            if (isFemale || FamilyLinkValidator.isSameId(target.adoptiveMotherId, parentId)) {
                                adoptMothers.add(parentId)
                            } else {
                                adoptFathers.add(parentId)
                            }
                        } else {
                            if (isFemale || FamilyLinkValidator.isSameId(target.motherId, parentId)) {
                                mothers.add(parentId)
                            } else {
                                fathers.add(parentId)
                            }
                        }
                        if (firstSummary.isBlank()) firstSummary = formatBridgeSummary(br, byId)
                    } else if (targetNorm == pNorm && cNorm.isNotEmpty()) {
                        children.add(childId)
                        if (firstSummary.isBlank()) firstSummary = formatBridgeSummary(br, byId)
                    }
                }
                MergeBridgeValidator.BridgeMode.SHARED_ANCESTOR.name -> {
                    if (targetNorm == aNorm) {
                        isSharedAnchor = true
                        if (firstSummary.isBlank()) firstSummary = formatBridgeSummary(br, byId)
                    }
                }
                MergeBridgeValidator.BridgeMode.SIBLING_LINEAGE.name -> {
                    if (targetNorm == aNorm || targetNorm == bNorm) {
                        if (br.sharedFatherId.isNotBlank()) fathers.add(br.sharedFatherId)
                        if (br.sharedMotherId.isNotBlank()) mothers.add(br.sharedMotherId)
                        if (firstSummary.isBlank()) firstSummary = formatBridgeSummary(br, byId)
                    } else if (targetNorm == br.sharedFatherId.trim().lowercase() ||
                        targetNorm == br.sharedMotherId.trim().lowercase()
                    ) {
                        if (br.mergedPersonAId.isNotBlank()) children.add(br.mergedPersonAId)
                        if (br.mergedPersonBId.isNotBlank()) children.add(br.mergedPersonBId)
                        if (firstSummary.isBlank()) firstSummary = formatBridgeSummary(br, byId)
                    }
                }
            }
        }

        return KeystoneLinkInfo(
            isSharedRelativeAnchor = isSharedAnchor,
            bridgedSpouseIds = spouses,
            bridgedFatherIds = fathers,
            bridgedMotherIds = mothers,
            bridgedAdoptiveFatherIds = adoptFathers,
            bridgedAdoptiveMotherIds = adoptMothers,
            bridgedChildIds = children,
            summaryLabel = firstSummary
        )
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // CONVENIENCE ENTRY POINTS FOR ALL 5 MUTATION SCREENS
    // ─────────────────────────────────────────────────────────────────────────────

    fun checkDeleteMember(
        tree: FamilyTree?,
        currentMembers: List<Person>,
        targetPersonId: String
    ): BridgeBreakResult? {
        if (tree == null || !tree.isMergedClan() || targetPersonId.isBlank()) return null
        val target = currentMembers.firstOrNull { FamilyLinkValidator.isSameId(it.id, targetPersonId) } ?: return null
        val proposed = currentMembers
            .filterNot { FamilyLinkValidator.isSameId(it.id, targetPersonId) }
            .map { stripDeletedRefs(it, targetPersonId) }
        return checkProposedGraphMutation(
            tree = tree,
            currentMembers = currentMembers,
            proposedMembers = proposed,
            actionKind = BridgeBreakActionKind.DELETE_MEMBER,
            affectedPersonName = displayName(target)
        )
    }

    fun checkUnlinkSpouse(
        tree: FamilyTree?,
        currentMembers: List<Person>,
        personId: String
    ): BridgeBreakResult? {
        if (tree == null || !tree.isMergedClan() || personId.isBlank()) return null
        val person = currentMembers.firstOrNull { FamilyLinkValidator.isSameId(it.id, personId) } ?: return null
        val exSpouseId = person.spouseId?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val exSpouse = currentMembers.firstOrNull { FamilyLinkValidator.isSameId(it.id, exSpouseId) }
        val proposed = currentMembers.map { p ->
            when {
                FamilyLinkValidator.isSameId(p.id, person.id) -> p.copy(
                    spouseId = null,
                    formerSpouseIds = p.formerSpouseIds.filterNot { FamilyLinkValidator.isSameId(it, exSpouseId) },
                    marriageRecords = p.marriageRecords.filterNot { FamilyLinkValidator.isSameId(it.spouseId, exSpouseId) },
                    maritalStatus = "Single"
                )
                FamilyLinkValidator.isSameId(p.id, exSpouseId) -> p.copy(
                    spouseId = null,
                    formerSpouseIds = p.formerSpouseIds.filterNot { FamilyLinkValidator.isSameId(it, person.id) },
                    marriageRecords = p.marriageRecords.filterNot { FamilyLinkValidator.isSameId(it.spouseId, person.id) },
                    maritalStatus = "Single"
                )
                else -> p
            }
        }
        return checkProposedGraphMutation(
            tree = tree,
            currentMembers = currentMembers,
            proposedMembers = proposed,
            actionKind = BridgeBreakActionKind.UNLINK_OR_REPLACE,
            affectedPersonName = exSpouse?.let { displayName(it) } ?: displayName(person)
        )
    }

    fun checkChangeParentSlot(
        tree: FamilyTree?,
        currentMembers: List<Person>,
        childId: String,
        isMother: Boolean,
        isAdoptive: Boolean,
        newParentId: String?
    ): BridgeBreakResult? {
        if (tree == null || !tree.isMergedClan() || childId.isBlank()) return null
        val child = currentMembers.firstOrNull { FamilyLinkValidator.isSameId(it.id, childId) } ?: return null
        val oldParentId = when {
            isAdoptive && isMother -> child.adoptiveMotherId
            isAdoptive && !isMother -> child.adoptiveFatherId
            !isAdoptive && isMother -> child.motherId
            else -> child.fatherId
        }?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (newParentId != null && FamilyLinkValidator.isSameId(oldParentId, newParentId)) return null

        val oldParent = currentMembers.firstOrNull { FamilyLinkValidator.isSameId(it.id, oldParentId) }
        val proposed = currentMembers.map { p ->
            if (!FamilyLinkValidator.isSameId(p.id, childId)) p else {
                when {
                    isAdoptive && isMother -> p.copy(adoptiveMotherId = newParentId)
                    isAdoptive && !isMother -> p.copy(adoptiveFatherId = newParentId)
                    !isAdoptive && isMother -> p.copy(
                        motherId = newParentId,
                        motherRelationshipType = if (newParentId == null) "" else p.motherRelationshipType
                    )
                    else -> p.copy(
                        fatherId = newParentId,
                        fatherRelationshipType = if (newParentId == null) "" else p.fatherRelationshipType
                    )
                }
            }
        }
        return checkProposedGraphMutation(
            tree = tree,
            currentMembers = currentMembers,
            proposedMembers = proposed,
            actionKind = BridgeBreakActionKind.UNLINK_OR_REPLACE,
            affectedPersonName = oldParent?.let { displayName(it) } ?: displayName(child)
        )
    }

    fun checkClearAllAdoptiveParents(
        tree: FamilyTree?,
        currentMembers: List<Person>,
        childId: String
    ): BridgeBreakResult? {
        if (tree == null || !tree.isMergedClan() || childId.isBlank()) return null
        val child = currentMembers.firstOrNull { FamilyLinkValidator.isSameId(it.id, childId) } ?: return null
        if (child.adoptiveFatherId.isNullOrBlank() && child.adoptiveMotherId.isNullOrBlank()) return null
        val proposed = currentMembers.map { p ->
            if (!FamilyLinkValidator.isSameId(p.id, childId)) p else {
                p.copy(adoptiveFatherId = null, adoptiveMotherId = null)
            }
        }
        return checkProposedGraphMutation(
            tree = tree,
            currentMembers = currentMembers,
            proposedMembers = proposed,
            actionKind = BridgeBreakActionKind.UNLINK_OR_REPLACE,
            affectedPersonName = displayName(child)
        )
    }

    fun checkChildrenUnlink(
        tree: FamilyTree?,
        currentMembers: List<Person>,
        parentId: String,
        removedChildIds: Set<String>
    ): BridgeBreakResult? {
        if (tree == null || !tree.isMergedClan() || parentId.isBlank() || removedChildIds.isEmpty()) return null
        val parent = currentMembers.firstOrNull { FamilyLinkValidator.isSameId(it.id, parentId) } ?: return null
        val removedNorm = removedChildIds.map { it.trim().lowercase() }.toSet()
        val proposed = currentMembers.map { p ->
            if (p.id.trim().lowercase() !in removedNorm) p else stripParentRefFromChild(p, parentId)
        }
        val affectedName = currentMembers
            .firstOrNull { it.id.trim().lowercase() in removedNorm }
            ?.let { displayName(it) }
            ?: displayName(parent)
        return checkProposedGraphMutation(
            tree = tree,
            currentMembers = currentMembers,
            proposedMembers = proposed,
            actionKind = BridgeBreakActionKind.UNLINK_OR_REPLACE,
            affectedPersonName = affectedName
        )
    }

    /**
     * Full pre-save check for [com.example.btproject2.ui.activities.EditMemberActivity], simulating
     * simultaneously: edited father/mother/adoptive parents, edited/cleared/replaced spouse (while
     * respecting Widowed / Former Spouse preservation), AND unchecked children!
     */
    fun checkEditMemberSave(
        tree: FamilyTree?,
        currentMembers: List<Person>,
        originalPerson: Person,
        proposedPerson: Person,
        removedChildIds: Set<String> = emptySet(),
        preservesExSpouseAsFormer: Boolean = false
    ): BridgeBreakResult? {
        if (tree == null || !tree.isMergedClan()) return null
        val origSpouseId = originalPerson.spouseId?.trim()?.takeIf { it.isNotEmpty() }
        val newSpouseId = proposedPerson.spouseId?.trim()?.takeIf { it.isNotEmpty() }
        val spouseWasRemovedOrReplaced = origSpouseId != null &&
            (newSpouseId == null || !FamilyLinkValidator.isSameId(origSpouseId, newSpouseId))
        val removedChildrenNorm = removedChildIds.map { it.trim().lowercase() }.toSet()

        val proposedList = currentMembers.map { p ->
            when {
                FamilyLinkValidator.isSameId(p.id, proposedPerson.id) -> {
                    var updated = proposedPerson
                    if (spouseWasRemovedOrReplaced && !preservesExSpouseAsFormer) {
                        updated = updated.copy(
                            formerSpouseIds = updated.formerSpouseIds.filterNot { FamilyLinkValidator.isSameId(it, origSpouseId) },
                            marriageRecords = updated.marriageRecords.filterNot { FamilyLinkValidator.isSameId(it.spouseId, origSpouseId) }
                        )
                    } else if (spouseWasRemovedOrReplaced && preservesExSpouseAsFormer && origSpouseId != null) {
                        updated = updated.copy(
                            formerSpouseIds = (updated.formerSpouseIds + origSpouseId).distinct()
                        )
                    }
                    updated
                }
                origSpouseId != null && spouseWasRemovedOrReplaced && FamilyLinkValidator.isSameId(p.id, origSpouseId) -> {
                    if (preservesExSpouseAsFormer) {
                        p.copy(
                            spouseId = null,
                            formerSpouseIds = (p.formerSpouseIds + originalPerson.id).distinct()
                        )
                    } else {
                        p.copy(
                            spouseId = null,
                            formerSpouseIds = p.formerSpouseIds.filterNot { FamilyLinkValidator.isSameId(it, originalPerson.id) },
                            marriageRecords = p.marriageRecords.filterNot { FamilyLinkValidator.isSameId(it.spouseId, originalPerson.id) },
                            maritalStatus = "Single"
                        )
                    }
                }
                p.id.trim().lowercase() in removedChildrenNorm -> stripParentRefFromChild(p, originalPerson.id)
                else -> p
            }
        }

        val affectedName = when {
            spouseWasRemovedOrReplaced && origSpouseId != null ->
                currentMembers.firstOrNull { FamilyLinkValidator.isSameId(it.id, origSpouseId) }?.let { displayName(it) }
                    ?: displayName(originalPerson)
            else -> displayName(originalPerson)
        }

        return checkProposedGraphMutation(
            tree = tree,
            currentMembers = currentMembers,
            proposedMembers = proposedList,
            actionKind = BridgeBreakActionKind.UNLINK_OR_REPLACE,
            affectedPersonName = affectedName
        )
    }

    /**
     * Checks Guided Conflict Resolution Wizard actions (InteractiveTreeActivity & TreeAuditActivity)
     * before executing any UNLINK / BREAK_LOOP / SET_ADOPTIVE mutation on Firestore.
     */
    fun checkResolutionAction(
        tree: FamilyTree?,
        currentMembers: List<Person>,
        conflict: ConflictScanner.Conflict,
        option: ConflictScanner.ResolutionOption
    ): BridgeBreakResult? {
        if (tree == null || !tree.isMergedClan()) return null
        val targetId = conflict.personId.trim()
        if (targetId.isEmpty()) return null
        val field = option.targetField.trim().ifEmpty { conflict.field.trim() }
        return when (option.actionType) {
            ConflictScanner.ResolutionActionType.UNLINK,
            ConflictScanner.ResolutionActionType.BREAK_LOOP -> {
                when (field) {
                    "fatherId" -> checkChangeParentSlot(tree, currentMembers, targetId, isMother = false, isAdoptive = false, newParentId = null)
                    "motherId" -> checkChangeParentSlot(tree, currentMembers, targetId, isMother = true, isAdoptive = false, newParentId = null)
                    "adoptiveFatherId" -> checkChangeParentSlot(tree, currentMembers, targetId, isMother = false, isAdoptive = true, newParentId = null)
                    "adoptiveMotherId" -> checkChangeParentSlot(tree, currentMembers, targetId, isMother = true, isAdoptive = true, newParentId = null)
                    "spouseId" -> checkUnlinkSpouse(tree, currentMembers, targetId)
                    else -> null
                }
            }
            ConflictScanner.ResolutionActionType.SET_ADOPTIVE -> {
                if (field == "fatherId" || field == "motherId") {
                    val isMother = field == "motherId"
                    val child = currentMembers.firstOrNull { FamilyLinkValidator.isSameId(it.id, targetId) } ?: return null
                    val proposed = currentMembers.map { p ->
                        if (!FamilyLinkValidator.isSameId(p.id, targetId)) p else {
                            if (isMother) p.copy(motherRelationshipType = "Adoptive") else p.copy(fatherRelationshipType = "Adoptive")
                        }
                    }
                    checkProposedGraphMutation(
                        tree = tree,
                        currentMembers = currentMembers,
                        proposedMembers = proposed,
                        actionKind = BridgeBreakActionKind.UNLINK_OR_REPLACE,
                        affectedPersonName = displayName(child)
                    )
                } else null
            }
            else -> null
        }
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // CORE BEFORE-VS-AFTER ORIGINAL BRIDGE INTEGRITY CHECKER
    // ─────────────────────────────────────────────────────────────────────────────

    fun checkProposedGraphMutation(
        tree: FamilyTree?,
        currentMembers: List<Person>,
        proposedMembers: List<Person>,
        actionKind: BridgeBreakActionKind,
        affectedPersonName: String
    ): BridgeBreakResult? {
        if (tree == null || !tree.isMergedClan() || currentMembers.isEmpty()) return null
        val bridges = resolveEffectiveBridges(tree, currentMembers)
        if (bridges.isEmpty()) return null

        val curById = currentMembers.associateBy { it.id.trim().lowercase() }
        val propById = proposedMembers.associateBy { it.id.trim().lowercase() }

        for (bridge in bridges) {
            val broken = isBridgeBrokenByMutation(
                bridge = bridge,
                currentMembers = currentMembers,
                proposedMembers = proposedMembers,
                curById = curById,
                propById = propById
            )
            if (broken) {
                val typeLabel = friendlyBridgeTypeLabel(bridge)
                val summary = formatBridgeSummary(bridge, curById)
                val famList = tree.effectiveSourceNames()
                val familiesPhrase = if (famList.size >= 2) {
                    "${famList[0]} and ${famList[1]}"
                } else {
                    "the combined families"
                }
                val explanation = if (actionKind == BridgeBreakActionKind.DELETE_MEMBER) {
                    "Deleting $affectedPersonName cuts the original $typeLabel connecting $familiesPhrase. " +
                        "If you proceed, '${tree.name}' will be deleted and you will return to Clan Merge Space."
                } else {
                    "Removing this original $typeLabel separates $familiesPhrase with no founding connection left. " +
                        "If you proceed, '${tree.name}' will be deleted and you will return to Clan Merge Space."
                }
                return BridgeBreakResult(
                    clanTree = tree,
                    bridge = bridge,
                    actionKind = actionKind,
                    bridgeTypeLabel = "Original Connecting Link · $typeLabel",
                    bridgeSummary = summary,
                    affectedPersonName = affectedPersonName,
                    explanation = explanation
                )
            }
        }
        return null
    }

    private fun isBridgeBrokenByMutation(
        bridge: MasterClanBridgeRecord,
        currentMembers: List<Person>,
        proposedMembers: List<Person>,
        curById: Map<String, Person>,
        propById: Map<String, Person>
    ): Boolean {
        val aKey = bridge.mergedPersonAId.trim().lowercase()
        val bKey = bridge.mergedPersonBId.trim().lowercase()

        return when (bridge.bridgeMode.trim().uppercase()) {
            MergeBridgeValidator.BridgeMode.SPOUSAL_UNION.name -> {
                val curA = curById[aKey] ?: return false
                val curB = curById[bKey] ?: return false
                val propA = propById[aKey] ?: return true // Bridged spouse A deleted!
                val propB = propById[bKey] ?: return true // Bridged spouse B deleted!
                val wasLinked = areSpousesOrFormer(curA, curB)
                val stillLinked = areSpousesOrFormer(propA, propB)
                // Also protect against already-broken legacy states where user removes/edits the anchor pair
                wasLinked && !stillLinked
            }

            MergeBridgeValidator.BridgeMode.PARENT_CHILD.name -> {
                val parentKey = if (bridge.parentIsTreeB) bKey else aKey
                val childKey = if (bridge.parentIsTreeB) aKey else bKey
                val curParent = curById[parentKey] ?: return false
                val curChild = curById[childKey] ?: return false
                val propParent = propById[parentKey] ?: return true // Bridged parent deleted!
                val propChild = propById[childKey] ?: return true   // Bridged child deleted!

                val wasLinked = hasBridgeParentChildLink(curChild, curParent.id, bridge.isAdoptiveParent)
                val stillLinked = hasBridgeParentChildLink(propChild, propParent.id, bridge.isAdoptiveParent)
                wasLinked && !stillLinked
            }

            MergeBridgeValidator.BridgeMode.SHARED_ANCESTOR.name -> {
                val sharedKey = aKey.ifEmpty { bKey }
                if (sharedKey.isEmpty() || sharedKey !in curById) return false
                // 1. Deleting the single fused shared person ALWAYS breaks the Same-Relative union!
                if (sharedKey !in propById) return true

                // 2. Did an edit directly remove a link touching the shared person, severing one clan's side?
                val curNeighbors = directNeighborIds(currentMembers, sharedKey)
                val propNeighbors = directNeighborIds(proposedMembers, sharedKey)
                val removedNeighbors = curNeighbors - propNeighbors
                if (removedNeighbors.isEmpty()) return false

                // 2a. Precise origin-tree check (when cloned members carry mergedOriginTreeId)
                val srcA = bridge.sourceTreeAId.trim()
                val srcB = bridge.sourceTreeBId.trim()
                if (srcA.isNotBlank() && srcB.isNotBlank() && !srcA.equals(srcB, ignoreCase = true)) {
                    val curSideA = curNeighbors.any { curById[it]?.mergedOriginTreeId.equals(srcA, ignoreCase = true) }
                    val curSideB = curNeighbors.any { curById[it]?.mergedOriginTreeId.equals(srcB, ignoreCase = true) }
                    if (curSideA && curSideB) {
                        val propReachable = reachableNodeIds(proposedMembers, sharedKey)
                        val stillReachesA = propReachable.any { id ->
                            id != sharedKey && propById[id]?.mergedOriginTreeId.equals(srcA, ignoreCase = true)
                        }
                        val stillReachesB = propReachable.any { id ->
                            id != sharedKey && propById[id]?.mergedOriginTreeId.equals(srcB, ignoreCase = true)
                        }
                        if (!stillReachesA || !stillReachesB) return true
                    }
                }

                // 2b. Connectivity fallback (works even for legacy clans without mergedOriginTreeId):
                // If cutting a direct link on the shared anchor disconnects the removed neighbor completely
                // from the shared anchor's component (creating a floating family island!), the bridge broke!
                val propReachableFromShared = reachableNodeIds(proposedMembers, sharedKey)
                removedNeighbors.any { detachedId -> detachedId in propById && detachedId !in propReachableFromShared }
            }

            MergeBridgeValidator.BridgeMode.SIBLING_LINEAGE.name -> {
                val curA = curById[aKey] ?: return false
                val curB = curById[bKey] ?: return false
                val propA = propById[aKey] ?: return true
                val propB = propById[bKey] ?: return true
                val wasSiblings = shareAnyBiologicalParent(curA, curB)
                val stillSiblings = shareAnyBiologicalParent(propA, propB)
                wasSiblings && !stillSiblings
            }

            else -> false
        }
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // GRAPH & LINK HELPERS
    // ─────────────────────────────────────────────────────────────────────────────

    private fun areSpousesOrFormer(a: Person, b: Person): Boolean {
        val aHasB = FamilyLinkValidator.isSameId(a.spouseId, b.id) ||
            a.formerSpouseIds.any { FamilyLinkValidator.isSameId(it, b.id) }
        val bHasA = FamilyLinkValidator.isSameId(b.spouseId, a.id) ||
            b.formerSpouseIds.any { FamilyLinkValidator.isSameId(it, a.id) }
        return aHasB || bHasA
    }

    private fun hasBridgeParentChildLink(child: Person, parentId: String, isAdoptive: Boolean): Boolean {
        return if (isAdoptive) {
            FamilyLinkValidator.isSameId(child.adoptiveFatherId, parentId) ||
                FamilyLinkValidator.isSameId(child.adoptiveMotherId, parentId) ||
                (FamilyLinkValidator.isSameId(child.fatherId, parentId) &&
                    child.fatherRelationshipType.equals("Adoptive", ignoreCase = true)) ||
                (FamilyLinkValidator.isSameId(child.motherId, parentId) &&
                    child.motherRelationshipType.equals("Adoptive", ignoreCase = true))
        } else {
            (FamilyLinkValidator.isSameId(child.fatherId, parentId) &&
                BloodlineStateEngine.isBiologicalEdge(child.fatherRelationshipType)) ||
                (FamilyLinkValidator.isSameId(child.motherId, parentId) &&
                    BloodlineStateEngine.isBiologicalEdge(child.motherRelationshipType))
        }
    }

    private fun shareAnyBiologicalParent(a: Person, b: Person): Boolean {
        val af = a.effectiveBiologicalFatherId()
        val bf = b.effectiveBiologicalFatherId()
        val am = a.effectiveBiologicalMotherId()
        val bm = b.effectiveBiologicalMotherId()
        return (af != null && bf != null && FamilyLinkValidator.isSameId(af, bf)) ||
            (am != null && bm != null && FamilyLinkValidator.isSameId(am, bm))
    }

    private fun directNeighborIds(members: List<Person>, targetKey: String): Set<String> {
        val out = mutableSetOf<String>()
        val target = members.firstOrNull { it.id.trim().lowercase() == targetKey }
        if (target != null) {
            listOfNotNull(
                target.fatherId,
                target.motherId,
                target.adoptiveFatherId,
                target.adoptiveMotherId,
                target.spouseId
            ).forEach { id ->
                val norm = id.trim().lowercase()
                if (norm.isNotEmpty() && norm != targetKey) out.add(norm)
            }
            target.formerSpouseIds.forEach { id ->
                val norm = id.trim().lowercase()
                if (norm.isNotEmpty() && norm != targetKey) out.add(norm)
            }
        }
        members.forEach { p ->
            val pKey = p.id.trim().lowercase()
            if (pKey == targetKey) return@forEach
            val pointsToTarget = listOfNotNull(
                p.fatherId,
                p.motherId,
                p.adoptiveFatherId,
                p.adoptiveMotherId,
                p.spouseId
            ).any { it.trim().lowercase() == targetKey } ||
                p.formerSpouseIds.any { it.trim().lowercase() == targetKey }
            if (pointsToTarget) out.add(pKey)
        }
        return out
    }

    private fun reachableNodeIds(members: List<Person>, startKey: String): Set<String> {
        val adj = mutableMapOf<String, MutableSet<String>>()
        fun link(a: String, b: String?) {
            val nb = b?.trim()?.lowercase()?.takeIf { it.isNotEmpty() && it != a } ?: return
            adj.getOrPut(a) { mutableSetOf() }.add(nb)
            adj.getOrPut(nb) { mutableSetOf() }.add(a)
        }
        members.forEach { p ->
            val k = p.id.trim().lowercase()
            if (k.isEmpty()) return@forEach
            adj.getOrPut(k) { mutableSetOf() }
            link(k, p.fatherId)
            link(k, p.motherId)
            link(k, p.adoptiveFatherId)
            link(k, p.adoptiveMotherId)
            link(k, p.spouseId)
            p.formerSpouseIds.forEach { link(k, it) }
        }
        val visited = mutableSetOf<String>()
        val queue = ArrayDeque<String>()
        if (startKey in adj) {
            visited.add(startKey)
            queue.add(startKey)
        }
        while (queue.isNotEmpty()) {
            val cur = queue.removeFirst()
            for (nxt in adj[cur].orEmpty()) {
                if (visited.add(nxt)) queue.add(nxt)
            }
        }
        return visited
    }

    private fun stripDeletedRefs(p: Person, deletedId: String): Person {
        return p.copy(
            fatherId = if (FamilyLinkValidator.isSameId(p.fatherId, deletedId)) null else p.fatherId,
            motherId = if (FamilyLinkValidator.isSameId(p.motherId, deletedId)) null else p.motherId,
            adoptiveFatherId = if (FamilyLinkValidator.isSameId(p.adoptiveFatherId, deletedId)) null else p.adoptiveFatherId,
            adoptiveMotherId = if (FamilyLinkValidator.isSameId(p.adoptiveMotherId, deletedId)) null else p.adoptiveMotherId,
            spouseId = if (FamilyLinkValidator.isSameId(p.spouseId, deletedId)) null else p.spouseId,
            formerSpouseIds = p.formerSpouseIds.filterNot { FamilyLinkValidator.isSameId(it, deletedId) },
            marriageRecords = p.marriageRecords.filterNot { FamilyLinkValidator.isSameId(it.spouseId, deletedId) }
        )
    }

    private fun stripParentRefFromChild(child: Person, parentId: String): Person {
        return child.copy(
            fatherId = if (FamilyLinkValidator.isSameId(child.fatherId, parentId)) null else child.fatherId,
            motherId = if (FamilyLinkValidator.isSameId(child.motherId, parentId)) null else child.motherId,
            adoptiveFatherId = if (FamilyLinkValidator.isSameId(child.adoptiveFatherId, parentId)) null else child.adoptiveFatherId,
            adoptiveMotherId = if (FamilyLinkValidator.isSameId(child.adoptiveMotherId, parentId)) null else child.adoptiveMotherId
        )
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // LEGACY BRIDGE FALLBACK PARSING & FORMATTING
    // ─────────────────────────────────────────────────────────────────────────────

    private fun rebindBridgeByName(
        rec: MasterClanBridgeRecord,
        members: List<Person>
    ): MasterClanBridgeRecord? {
        val mode = rec.bridgeMode.trim().uppercase()
        if (mode == MergeBridgeValidator.BridgeMode.SHARED_ANCESTOR.name) {
            val shared = findBestPersonMatch(rec.mergedPersonAName, members) ?: return null
            return rec.copy(mergedPersonAId = shared.id, mergedPersonBId = shared.id)
        }
        val candA = findAllPersonMatches(rec.mergedPersonAName, members)
        val candB = findAllPersonMatches(rec.mergedPersonBName, members)
        if (candA.isEmpty() || candB.isEmpty()) return null
        val (pA, pB) = pickBestLinkedPair(candA, candB, mode, rec.parentIsTreeB, rec.isAdoptiveParent) ?: return null
        return rec.copy(mergedPersonAId = pA.id, mergedPersonBId = pB.id)
    }

    private fun parseLegacyBridgeFromDescription(
        cleanDesc: String,
        tree: FamilyTree,
        members: List<Person>
    ): MasterClanBridgeRecord? {
        // 1. Marriage Union: "<Name A> married to <Name B>"
        val marriedMatch = Regex("^(.+?)\\s+married\\s+to\\s+(.+)$", RegexOption.IGNORE_CASE).find(cleanDesc)
        if (marriedMatch != null) {
            val nameA = marriedMatch.groupValues[1].trim()
            val nameB = marriedMatch.groupValues[2].trim()
            val candA = findAllPersonMatches(nameA, members)
            val candB = findAllPersonMatches(nameB, members)
            val pair = pickBestLinkedPair(candA, candB, MergeBridgeValidator.BridgeMode.SPOUSAL_UNION.name, false, false)
                ?: return null
            return MasterClanBridgeRecord(
                bridgeMode = MergeBridgeValidator.BridgeMode.SPOUSAL_UNION.name,
                mergedPersonAId = pair.first.id,
                mergedPersonBId = pair.second.id,
                mergedPersonAName = displayName(pair.first),
                mergedPersonBName = displayName(pair.second),
                sourceTreeAId = tree.sourceTree1Id,
                sourceTreeBId = tree.sourceTree2Id,
                summary = "${displayName(pair.first)} ♥ ${displayName(pair.second)}"
            )
        }

        // 2. Parent + Child (Adoptive or Biological)
        val adoptiveMatch = Regex("^(.+?)\\s+is\\s+Adoptive\\s+(?:Father|Mother)\\s+of\\s+(.+?)(?:\\s*\\(.*\\))?$", RegexOption.IGNORE_CASE).find(cleanDesc)
        if (adoptiveMatch != null) {
            val parentName = adoptiveMatch.groupValues[1].trim()
            val childName = adoptiveMatch.groupValues[2].trim()
            val candP = findAllPersonMatches(parentName, members)
            val candC = findAllPersonMatches(childName, members)
            val pair = pickBestLinkedPair(candP, candC, MergeBridgeValidator.BridgeMode.PARENT_CHILD.name, false, true)
                ?: return null
            return MasterClanBridgeRecord(
                bridgeMode = MergeBridgeValidator.BridgeMode.PARENT_CHILD.name,
                mergedPersonAId = pair.first.id,
                mergedPersonBId = pair.second.id,
                mergedPersonAName = displayName(pair.first),
                mergedPersonBName = displayName(pair.second),
                parentIsTreeB = false,
                isAdoptiveParent = true,
                sourceTreeAId = tree.sourceTree1Id,
                sourceTreeBId = tree.sourceTree2Id,
                summary = "${displayName(pair.first)} (Adoptive Parent) → ${displayName(pair.second)}"
            )
        }

        val bioParentMatch = Regex("^(.+?)\\s+is\\s+(?:biological\\s+)?(?:Father|Mother)\\s+of\\s+(.+?)(?:\\s*\\(.*\\))?$", RegexOption.IGNORE_CASE).find(cleanDesc)
            ?: Regex("^(.+?)\\s+&\\s+.+?\\s+are\\s+biological\\s+parents\\s+of\\s+(.+?)(?:\\s*\\(.*\\))?$", RegexOption.IGNORE_CASE).find(cleanDesc)
        if (bioParentMatch != null) {
            val parentName = bioParentMatch.groupValues[1].trim()
            val childName = bioParentMatch.groupValues[2].trim()
            val candP = findAllPersonMatches(parentName, members)
            val candC = findAllPersonMatches(childName, members)
            val pair = pickBestLinkedPair(candP, candC, MergeBridgeValidator.BridgeMode.PARENT_CHILD.name, false, false)
                ?: return null
            return MasterClanBridgeRecord(
                bridgeMode = MergeBridgeValidator.BridgeMode.PARENT_CHILD.name,
                mergedPersonAId = pair.first.id,
                mergedPersonBId = pair.second.id,
                mergedPersonAName = displayName(pair.first),
                mergedPersonBName = displayName(pair.second),
                parentIsTreeB = false,
                isAdoptiveParent = false,
                sourceTreeAId = tree.sourceTree1Id,
                sourceTreeBId = tree.sourceTree2Id,
                summary = "${displayName(pair.first)} → ${displayName(pair.second)}"
            )
        }

        // 3. Same Relative (Shared Ancestor): "Shared Ancestor: <Full Name>"
        val sharedMatch = Regex("^Shared\\s+Ancestor:\\s*(.+)$", RegexOption.IGNORE_CASE).find(cleanDesc)
        if (sharedMatch != null) {
            val sharedName = sharedMatch.groupValues[1].trim()
            val shared = findBestPersonMatch(sharedName, members) ?: return null
            return MasterClanBridgeRecord(
                bridgeMode = MergeBridgeValidator.BridgeMode.SHARED_ANCESTOR.name,
                mergedPersonAId = shared.id,
                mergedPersonBId = shared.id,
                mergedPersonAName = displayName(shared),
                mergedPersonBName = displayName(shared),
                sourceTreeAId = tree.sourceTree1Id,
                sourceTreeBId = tree.sourceTree2Id,
                summary = "${displayName(shared)} (Same Relative)"
            )
        }

        // 4. Sibling Lineage: "Sibling Lineage: <FirstA> and <FirstB> connected as siblings"
        val sibMatch = Regex("^Sibling\\s+Lineage:\\s*(.+?)\\s+and\\s+(.+?)\\s+connected\\s+as\\s+siblings$", RegexOption.IGNORE_CASE).find(cleanDesc)
        if (sibMatch != null) {
            val nameA = sibMatch.groupValues[1].trim()
            val nameB = sibMatch.groupValues[2].trim()
            val candA = findAllPersonMatches(nameA, members)
            val candB = findAllPersonMatches(nameB, members)
            val pair = pickBestLinkedPair(candA, candB, MergeBridgeValidator.BridgeMode.SIBLING_LINEAGE.name, false, false)
                ?: return null
            return MasterClanBridgeRecord(
                bridgeMode = MergeBridgeValidator.BridgeMode.SIBLING_LINEAGE.name,
                mergedPersonAId = pair.first.id,
                mergedPersonBId = pair.second.id,
                mergedPersonAName = displayName(pair.first),
                mergedPersonBName = displayName(pair.second),
                sourceTreeAId = tree.sourceTree1Id,
                sourceTreeBId = tree.sourceTree2Id,
                summary = "${displayName(pair.first)} & ${displayName(pair.second)} (Siblings)",
                sharedFatherId = pair.first.effectiveBiologicalFatherId().orEmpty(),
                sharedMotherId = pair.first.effectiveBiologicalMotherId().orEmpty()
            )
        }
        return null
    }

    private fun findAllPersonMatches(queryName: String, members: List<Person>): List<Person> {
        val q = normalizeName(queryName)
        if (q.isEmpty()) return emptyList()
        val exact = members.filter { p ->
            val variants = listOf(
                normalizeName("${p.firstName} ${p.lastName}"),
                normalizeName("${p.firstName} ${p.lastName} ${p.suffix}"),
                normalizeName(p.formalFullName),
                normalizeName(p.standardDisplayName),
                normalizeName(p.firstName)
            ).filter { it.isNotEmpty() }
            q in variants
        }
        if (exact.isNotEmpty()) return exact
        return members.filter { p ->
            val full = normalizeName(p.formalFullName)
            full.contains(q) || q.contains(normalizeName("${p.firstName} ${p.lastName}"))
        }
    }

    private fun findBestPersonMatch(queryName: String, members: List<Person>): Person? {
        return findAllPersonMatches(queryName, members).firstOrNull()
    }

    private fun pickBestLinkedPair(
        candA: List<Person>,
        candB: List<Person>,
        mode: String,
        parentIsTreeB: Boolean,
        isAdoptive: Boolean
    ): Pair<Person, Person>? {
        if (candA.isEmpty() || candB.isEmpty()) return null
        // Strongly prefer the candidate pair that is ACTUALLY connected in the expected bridge role!
        for (a in candA) {
            for (b in candB) {
                if (FamilyLinkValidator.isSameId(a.id, b.id)) continue
                val linked = when (mode) {
                    MergeBridgeValidator.BridgeMode.SPOUSAL_UNION.name -> areSpousesOrFormer(a, b)
                    MergeBridgeValidator.BridgeMode.PARENT_CHILD.name -> {
                        val p = if (parentIsTreeB) b else a
                        val c = if (parentIsTreeB) a else b
                        hasBridgeParentChildLink(c, p.id, isAdoptive)
                    }
                    MergeBridgeValidator.BridgeMode.SIBLING_LINEAGE.name -> shareAnyBiologicalParent(a, b)
                    else -> false
                }
                if (linked) return a to b
            }
        }
        // Fallback: first distinct pair
        for (a in candA) {
            for (b in candB) {
                if (!FamilyLinkValidator.isSameId(a.id, b.id)) return a to b
            }
        }
        return null
    }

    private fun friendlyBridgeTypeLabel(bridge: MasterClanBridgeRecord): String {
        return when (bridge.bridgeMode.trim().uppercase()) {
            MergeBridgeValidator.BridgeMode.SPOUSAL_UNION.name -> "Marriage Union"
            MergeBridgeValidator.BridgeMode.PARENT_CHILD.name ->
                if (bridge.isAdoptiveParent) "Adoptive Parent + Child" else "Parent + Child"
            MergeBridgeValidator.BridgeMode.SHARED_ANCESTOR.name -> "Same Relative"
            MergeBridgeValidator.BridgeMode.SIBLING_LINEAGE.name -> "Sibling Lineage"
            else -> "Clan Union"
        }
    }

    private fun formatBridgeSummary(bridge: MasterClanBridgeRecord, byId: Map<String, Person>): String {
        val pA = byId[bridge.mergedPersonAId.trim().lowercase()]
        val pB = byId[bridge.mergedPersonBId.trim().lowercase()]
        val nameA = pA?.let { displayName(it) } ?: bridge.mergedPersonAName.ifBlank { "Member A" }
        val nameB = pB?.let { displayName(it) } ?: bridge.mergedPersonBName.ifBlank { "Member B" }
        return when (bridge.bridgeMode.trim().uppercase()) {
            MergeBridgeValidator.BridgeMode.SPOUSAL_UNION.name -> "$nameA ♥ $nameB"
            MergeBridgeValidator.BridgeMode.PARENT_CHILD.name -> {
                val pName = if (bridge.parentIsTreeB) nameB else nameA
                val cName = if (bridge.parentIsTreeB) nameA else nameB
                if (bridge.isAdoptiveParent) "$pName (Adoptive Parent) → $cName" else "$pName → $cName"
            }
            MergeBridgeValidator.BridgeMode.SHARED_ANCESTOR.name -> "$nameA (Shared Relative)"
            MergeBridgeValidator.BridgeMode.SIBLING_LINEAGE.name -> "$nameA & $nameB (Siblings)"
            else -> bridge.summary.ifBlank { "$nameA — $nameB" }
        }
    }

    private fun displayName(p: Person): String {
        return p.formalFullName.ifBlank { "${p.firstName} ${p.lastName}".trim() }.ifBlank { "Member" }
    }

    private fun normalizeName(raw: String): String {
        return raw.trim()
            .lowercase()
            .replace(".", "")
            .replace(Regex("\\s+"), " ")
    }

    private fun stripLeadingSymbols(raw: String): String {
        return raw.replace(Regex("^[^\\p{L}\\p{N}]+\\s*"), "").trim()
    }
}
