package com.example.btproject2.engine

import com.example.btproject2.models.MarriageRecord
import com.example.btproject2.models.MasterClanBridgeRecord
import com.example.btproject2.models.Person
import java.util.UUID

/**
 * MergeSimulationEngine
 *
 * Simulates cross-tree synthesis completely in-memory prior to committing changes to Firestore.
 * Performs deep cloning, ID remapping, anchor bridge creation, ancestral parentage migration,
 * and pre-flight conflict scanning through ConflictScanner.
 */
class MergeSimulationEngine(
    private val bridgeValidator: MergeBridgeValidator = MergeBridgeValidator(),
    private val conflictScanner: ConflictScanner = ConflictScanner()
) {

    data class BridgeConfig(
        val mode: MergeBridgeValidator.BridgeMode,
        val personAId: String,
        val personBId: String,
        val masterTreeId: String = UUID.randomUUID().toString(),
        val currentUserId: String = "",
        val parentIsTreeB: Boolean = false,
        val isAdoptiveParent: Boolean = false,
        val allowPedigreeCollapseConfirmed: Boolean = false,
        val sourceTreeAId: String = "",
        val sourceTreeBId: String = "",
        val preferTreeBPrimary: Boolean = false,
        val allowSharedRelativeReviewConfirmed: Boolean = false
    )

    data class FoldedRelativeRecord(
        val roleLabel: String,
        val nameA: String,
        val nameB: String,
        val resultName: String,
        val keeperId: String
    )

    data class SimulationResult(
        val isSafe: Boolean,
        val bridgeDescription: String,
        val simulatedMembers: List<Person>,
        val validationResult: MergeBridgeValidator.ValidationResult,
        val criticalConflicts: List<ConflictScanner.Conflict>,
        val warningConflicts: List<ConflictScanner.Conflict>,
        val createdBridgeRecord: MasterClanBridgeRecord? = null,
        val remappedTreeAIds: Map<String, String> = emptyMap(),
        val remappedTreeBIds: Map<String, String> = emptyMap(),
        val foldedRelatives: List<FoldedRelativeRecord> = emptyList()
    ) {
        val totalConflictsCount: Int get() = criticalConflicts.size + warningConflicts.size

        val blockReason: String?
            get() = when {
                !validationResult.isAllowed -> validationResult.reason
                criticalConflicts.isNotEmpty() -> criticalConflicts.first().description
                else -> null
            }
    }

    /**
     * Executes an in-memory pre-flight simulation of combining [tree1Members] and [tree2Members]
     * using the specified [config].
     */
    fun simulate(
        tree1Members: List<Person>,
        tree2Members: List<Person>,
        config: BridgeConfig
    ): SimulationResult {
        val personA = tree1Members.find { FamilyLinkValidator.isSameId(it.id, config.personAId) }
        val personB = tree2Members.find { FamilyLinkValidator.isSameId(it.id, config.personBId) }

        if (personA == null || personB == null) {
            val failure = MergeBridgeValidator.ValidationResult.prohibited(
                "Selected anchor members could not be found in the source trees."
            )
            return SimulationResult(
                isSafe = false,
                bridgeDescription = "",
                simulatedMembers = emptyList(),
                validationResult = failure,
                criticalConflicts = emptyList(),
                warningConflicts = emptyList()
            )
        }

        // 1. Per-tree isolated UUID translation dictionaries so identical IDs across Tree A & Tree B never collide
        val mapA = mutableMapOf<String, String>()
        val canonMapA = mutableMapOf<String, String>()
        for (p in tree1Members) {
            val newId = UUID.randomUUID().toString()
            mapA[p.id] = newId
            canonMapA[p.id.trim().lowercase()] = newId
        }
        val mapB = mutableMapOf<String, String>()
        val canonMapB = mutableMapOf<String, String>()
        for (p in tree2Members) {
            val newId = UUID.randomUUID().toString()
            mapB[p.id] = newId
            canonMapB[p.id.trim().lowercase()] = newId
        }

        fun resolveRemappedId(oldId: String?, directMap: Map<String, String>, lowerMap: Map<String, String>): String? {
            val trimmed = oldId?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            return directMap[trimmed] ?: lowerMap[trimmed.lowercase()]
        }

        fun clonePerson(
            p: Person,
            directMap: Map<String, String>,
            lowerMap: Map<String, String>,
            fallbackOriginTreeId: String
        ): Person {
            val selfId = resolveRemappedId(p.id, directMap, lowerMap) ?: UUID.randomUUID().toString()
            val originId = p.mergedOriginTreeId.trim()
                .ifEmpty { fallbackOriginTreeId.trim() }
                .ifEmpty { p.treeId.trim() }
            return p.copy(
                id = selfId,
                treeId = config.masterTreeId,
                fatherId = resolveRemappedId(p.fatherId, directMap, lowerMap),
                motherId = resolveRemappedId(p.motherId, directMap, lowerMap),
                adoptiveFatherId = resolveRemappedId(p.adoptiveFatherId, directMap, lowerMap),
                adoptiveMotherId = resolveRemappedId(p.adoptiveMotherId, directMap, lowerMap),
                spouseId = resolveRemappedId(p.spouseId, directMap, lowerMap),
                formerSpouseIds = p.formerSpouseIds
                    .mapNotNull { resolveRemappedId(it, directMap, lowerMap) }
                    .filter { it != selfId }
                    .distinct(),
                marriageRecords = p.marriageRecords.mapNotNull { rec ->
                    val mappedSpouse = resolveRemappedId(rec.spouseId, directMap, lowerMap) ?: return@mapNotNull null
                    if (mappedSpouse == selfId) null else rec.copy(spouseId = mappedSpouse)
                }.distinctBy { it.spouseId.trim().lowercase() },
                createdBy = config.currentUserId,
                createdAt = System.currentTimeMillis(),
                mergedOriginTreeId = originId
            )
        }

        val resolvedSourceTreeAId = config.sourceTreeAId.trim().ifEmpty { personA.mergedOriginTreeId.trim().ifEmpty { personA.treeId.trim() } }
        val resolvedSourceTreeBId = config.sourceTreeBId.trim().ifEmpty { personB.mergedOriginTreeId.trim().ifEmpty { personB.treeId.trim() } }

        val clonedList = mutableListOf<Person>()
        for (p in tree1Members) clonedList.add(clonePerson(p, mapA, canonMapA, resolvedSourceTreeAId))
        for (p in tree2Members) clonedList.add(clonePerson(p, mapB, canonMapB, resolvedSourceTreeBId))

        val idA = resolveRemappedId(personA.id, mapA, canonMapA)
        val idB = resolveRemappedId(personB.id, mapB, canonMapB)
        val idxA = clonedList.indexOfFirst { it.id == idA }
        val idxB = clonedList.indexOfFirst { it.id == idB }
        if (idxA == -1 || idxB == -1) {
            return SimulationResult(
                isSafe = false,
                bridgeDescription = "",
                simulatedMembers = emptyList(),
                validationResult = MergeBridgeValidator.ValidationResult.prohibited(
                    "Selected anchor members could not be mapped in the cloned simulation."
                ),
                criticalConflicts = emptyList(),
                warningConflicts = emptyList()
            )
        }

        val clonedAnchorA = clonedList[idxA]
        val clonedAnchorB = clonedList[idxB]
        val clonedMap = clonedList.associateBy { it.id.trim() }

        // 2. Run domain validation on collision-free cloned graphs
        val valResult = when (config.mode) {
            MergeBridgeValidator.BridgeMode.SPOUSAL_UNION ->
                bridgeValidator.validateSpousalUnion(clonedAnchorA, clonedAnchorB, clonedMap)
            MergeBridgeValidator.BridgeMode.PARENT_CHILD -> {
                val proposedParent = if (config.parentIsTreeB) clonedAnchorB else clonedAnchorA
                val proposedChild = if (config.parentIsTreeB) clonedAnchorA else clonedAnchorB
                bridgeValidator.validateParentChildLink(
                    proposedParent = proposedParent,
                    proposedChild = proposedChild,
                    combinedMap = clonedMap,
                    isAdoptiveParent = config.isAdoptiveParent,
                    allowPedigreeCollapseConfirmed = config.allowPedigreeCollapseConfirmed
                )
            }
            MergeBridgeValidator.BridgeMode.SHARED_ANCESTOR ->
                bridgeValidator.validateSharedAncestor(
                    personA = clonedAnchorA,
                    personB = clonedAnchorB,
                    combinedMap = clonedMap,
                    allowProfileReviewConfirmed = config.allowSharedRelativeReviewConfirmed,
                    preferTreeBPrimary = config.preferTreeBPrimary
                )
            MergeBridgeValidator.BridgeMode.SIBLING_LINEAGE ->
                bridgeValidator.validateSiblingBridge(clonedAnchorA, clonedAnchorB, clonedMap)
        }

        if (!valResult.isAllowed) {
            return SimulationResult(
                isSafe = false,
                bridgeDescription = "",
                simulatedMembers = emptyList(),
                validationResult = valResult,
                criticalConflicts = emptyList(),
                warningConflicts = emptyList()
            )
        }

        var bridgeDesc = ""
        val clonedA = clonedAnchorA
        val clonedB = clonedAnchorB
        var siblingSharedFatherId = ""
        var siblingSharedMotherId = ""
        val foldedSpouseCopyRemap = mutableMapOf<String, String>()
        val foldedRelativesLog = mutableListOf<FoldedRelativeRecord>()

        fun foldRecordedSpouseCopyIntoRealAnchor(
            copyId: String,
            realAnchorId: String,
            partnerAnchorId: String
        ) {
            if (copyId.isBlank() || realAnchorId.isBlank() || FamilyLinkValidator.isSameId(copyId, realAnchorId)) return
            val copyIdx = clonedList.indexOfFirst { FamilyLinkValidator.isSameId(it.id, copyId) }
            val realIdx = clonedList.indexOfFirst { FamilyLinkValidator.isSameId(it.id, realAnchorId) }
            if (copyIdx == -1 || realIdx == -1) return

            val copyP = clonedList[copyIdx]
            val realP = clonedList[realIdx]
            val copyMarriageToPartner = copyP.marriageRecordFor(partnerAnchorId)
            val existingRealMarriage = realP.marriageRecordFor(partnerAnchorId)
            val mergedPartnerMarriage = when {
                existingRealMarriage != null && copyMarriageToPartner != null -> existingRealMarriage.copy(
                    status = "Married",
                    startDate = existingRealMarriage.startDate.ifBlank { copyMarriageToPartner.startDate }
                )
                existingRealMarriage != null -> existingRealMarriage.copy(status = "Married")
                copyMarriageToPartner != null -> copyMarriageToPartner.copy(spouseId = partnerAnchorId, status = "Married")
                else -> MarriageRecord(spouseId = partnerAnchorId, status = "Married")
            }

            val mergedDocs = (realP.documents + copyP.documents)
                .distinctBy { it.id.ifBlank { it.fileUri.ifBlank { it.name } } }
            val mergedVoice = (realP.voiceCapsules + copyP.voiceCapsules)
                .distinctBy { it.id }
            val mergedFormer = (realP.formerSpouseIds + copyP.formerSpouseIds)
                .filter {
                    it.isNotBlank() &&
                        !FamilyLinkValidator.isSameId(it, realP.id) &&
                        !FamilyLinkValidator.isSameId(it, copyP.id) &&
                        !FamilyLinkValidator.isSameId(it, partnerAnchorId)
                }
                .distinct()

            var updatedReal = realP.copy(
                middleName = realP.middleName.ifBlank { copyP.middleName },
                maidenName = realP.maidenName.ifBlank { copyP.maidenName },
                birthDate = realP.birthDate.ifBlank { copyP.birthDate },
                birthPlace = realP.birthPlace.ifBlank { copyP.birthPlace },
                biography = realP.biography.ifBlank { copyP.biography },
                marriageDate = realP.marriageDate.ifBlank { copyP.marriageDate },
                photoUri = realP.photoUri.ifBlank { copyP.photoUri },
                photoBase64 = realP.photoBase64.ifBlank { copyP.photoBase64 },
                deathDate = realP.deathDate.ifBlank { copyP.deathDate },
                fatherId = realP.fatherId?.takeIf { it.isNotBlank() } ?: copyP.fatherId,
                motherId = realP.motherId?.takeIf { it.isNotBlank() } ?: copyP.motherId,
                adoptiveFatherId = realP.adoptiveFatherId?.takeIf { it.isNotBlank() } ?: copyP.adoptiveFatherId,
                adoptiveMotherId = realP.adoptiveMotherId?.takeIf { it.isNotBlank() } ?: copyP.adoptiveMotherId,
                formerSpouseIds = mergedFormer,
                documents = mergedDocs,
                voiceCapsules = mergedVoice
            ).withUpdatedMarriageRecord(mergedPartnerMarriage)

            // Carry over any additional non-partner marriage records from copyP
            for (extraRec in copyP.marriageRecords) {
                if (FamilyLinkValidator.isSameId(extraRec.spouseId, partnerAnchorId)) continue
                if (FamilyLinkValidator.isSameId(extraRec.spouseId, realP.id)) continue
                if (updatedReal.marriageRecordFor(extraRec.spouseId) == null) {
                    updatedReal = updatedReal.withUpdatedMarriageRecord(extraRec)
                }
            }
            clonedList[realIdx] = updatedReal

            // Re-point every reference across the cloned graph from copyP.id -> realP.id
            for (i in clonedList.indices) {
                if (i == copyIdx) continue
                val m = clonedList[i]
                val newFather = if (FamilyLinkValidator.isSameId(m.fatherId, copyP.id)) realP.id else m.fatherId
                val newMother = if (FamilyLinkValidator.isSameId(m.motherId, copyP.id)) realP.id else m.motherId
                val newAdoptFather = if (FamilyLinkValidator.isSameId(m.adoptiveFatherId, copyP.id)) realP.id else m.adoptiveFatherId
                val newAdoptMother = if (FamilyLinkValidator.isSameId(m.adoptiveMotherId, copyP.id)) realP.id else m.adoptiveMotherId
                val newSpouse = if (FamilyLinkValidator.isSameId(m.spouseId, copyP.id)) {
                    if (FamilyLinkValidator.isSameId(m.id, realP.id)) m.spouseId else realP.id
                } else {
                    m.spouseId
                }
                val newFormer = m.formerSpouseIds
                    .map { fid -> if (FamilyLinkValidator.isSameId(fid, copyP.id)) realP.id else fid }
                    .filter { fid -> !FamilyLinkValidator.isSameId(fid, m.id) && !FamilyLinkValidator.isSameId(fid, newSpouse) }
                    .distinct()
                val newRecords = m.marriageRecords
                    .map { rec ->
                        if (FamilyLinkValidator.isSameId(rec.spouseId, copyP.id)) rec.copy(spouseId = realP.id) else rec
                    }
                    .filter { rec -> !FamilyLinkValidator.isSameId(rec.spouseId, m.id) }
                    .distinctBy { it.spouseId.trim().lowercase() }

                if (newFather != m.fatherId || newMother != m.motherId ||
                    newAdoptFather != m.adoptiveFatherId || newAdoptMother != m.adoptiveMotherId ||
                    newSpouse != m.spouseId || newFormer != m.formerSpouseIds || newRecords != m.marriageRecords
                ) {
                    clonedList[i] = m.copy(
                        fatherId = newFather,
                        motherId = newMother,
                        adoptiveFatherId = newAdoptFather,
                        adoptiveMotherId = newAdoptMother,
                        spouseId = newSpouse,
                        formerSpouseIds = newFormer,
                        marriageRecords = newRecords
                    )
                }
            }

            clonedList.removeAt(copyIdx)
            foldedSpouseCopyRemap[copyP.id] = realP.id
        }

        // 3. Apply the requested Bridge in memory
        when (config.mode) {
            MergeBridgeValidator.BridgeMode.SPOUSAL_UNION -> {
                // Fold recorded cross-tree spouse copies into their real counterparts so 0 duplicate spouse cards remain
                val copyOfBInTreeA = bridgeValidator.resolveActiveSpouseFromMap(clonedA, clonedMap)
                    ?.takeIf { candidate ->
                        !FamilyLinkValidator.isSameId(candidate.id, clonedB.id) &&
                            bridgeValidator.isSameRecordedCrossTreeSpouseCopy(candidate, clonedB)
                    }
                val copyOfAInTreeB = bridgeValidator.resolveActiveSpouseFromMap(clonedB, clonedMap)
                    ?.takeIf { candidate ->
                        !FamilyLinkValidator.isSameId(candidate.id, clonedA.id) &&
                            bridgeValidator.isSameRecordedCrossTreeSpouseCopy(candidate, clonedA)
                    }

                if (copyOfBInTreeA != null) {
                    foldRecordedSpouseCopyIntoRealAnchor(
                        copyId = copyOfBInTreeA.id,
                        realAnchorId = clonedB.id,
                        partnerAnchorId = clonedA.id
                    )
                }
                if (copyOfAInTreeB != null) {
                    foldRecordedSpouseCopyIntoRealAnchor(
                        copyId = copyOfAInTreeB.id,
                        realAnchorId = clonedA.id,
                        partnerAnchorId = clonedB.id
                    )
                }

                val curIdxA = clonedList.indexOfFirst { FamilyLinkValidator.isSameId(it.id, clonedA.id) }
                val curIdxB = clonedList.indexOfFirst { FamilyLinkValidator.isSameId(it.id, clonedB.id) }
                if (curIdxA != -1 && curIdxB != -1) {
                    val curA = clonedList[curIdxA]
                    val curB = clonedList[curIdxB]
                    var linkedA = curA.withLinkedSpouse(curB.id, "Married")
                    if (linkedA.marriageRecordFor(curB.id) == null) {
                        linkedA = linkedA.withUpdatedMarriageRecord(MarriageRecord(spouseId = curB.id, status = "Married"))
                    }
                    var linkedB = curB.withLinkedSpouse(curA.id, "Married")
                    if (linkedB.marriageRecordFor(curA.id) == null) {
                        linkedB = linkedB.withUpdatedMarriageRecord(MarriageRecord(spouseId = curA.id, status = "Married"))
                    }
                    clonedList[curIdxA] = linkedA
                    clonedList[curIdxB] = linkedB
                }
                bridgeDesc = "💍 ${clonedA.firstName} ${clonedA.lastName} married to ${clonedB.firstName} ${clonedB.lastName}"
            }

            MergeBridgeValidator.BridgeMode.PARENT_CHILD -> {
                val parent = if (config.parentIsTreeB) clonedB else clonedA
                val child = if (config.parentIsTreeB) clonedA else clonedB
                val childIdx = if (config.parentIsTreeB) idxA else idxB
                val isFemale = parent.gender.equals("Female", ignoreCase = true)
                val role = if (isFemale) "Mother" else "Father"

                if (config.isAdoptiveParent) {
                    // Legal Adoptive Bridge (RA 11642): save into dedicated adoptive slot, preserving birth parents 100%
                    clonedList[childIdx] = if (isFemale) {
                        child.copy(adoptiveMotherId = parent.id)
                    } else {
                        child.copy(adoptiveFatherId = parent.id)
                    }
                    bridgeDesc = "${parent.firstName} ${parent.lastName} is Adoptive $role of ${child.firstName} ${child.lastName} (Dashed adoptive line)"
                } else {
                    val updatedChild = if (isFemale) {
                        child.copy(
                            motherId = parent.id,
                            motherRelationshipType = "Biological",
                            isVerifiedConsanguineousBirth = child.isVerifiedConsanguineousBirth || config.allowPedigreeCollapseConfirmed
                        )
                    } else {
                        child.copy(
                            fatherId = parent.id,
                            fatherRelationshipType = "Biological",
                            isVerifiedConsanguineousBirth = child.isVerifiedConsanguineousBirth || config.allowPedigreeCollapseConfirmed
                        )
                    }
                    clonedList[childIdx] = updatedChild
                    val existingOtherParentId = if (isFemale) child.effectiveBiologicalFatherId() else child.effectiveBiologicalMotherId()
                    val existingOtherParent = existingOtherParentId?.let { otherId ->
                        clonedList.firstOrNull { FamilyLinkValidator.isSameId(it.id, otherId) }
                    }
                    val isUnmarriedCoParentBridge = existingOtherParent != null &&
                        !FamilyLinkValidator.isSameId(parent.spouseId, existingOtherParent.id) &&
                        !FamilyLinkValidator.isSameId(existingOtherParent.spouseId, parent.id)
                    bridgeDesc = when {
                        config.allowPedigreeCollapseConfirmed && existingOtherParent != null ->
                            "${parent.firstName} ${parent.lastName} & ${existingOtherParent.firstName} ${existingOtherParent.lastName} are biological parents of ${child.firstName} ${child.lastName} (Policy 1 confirmed close-family birth — no marriage link)"
                        isUnmarriedCoParentBridge ->
                            "${parent.firstName} ${parent.lastName} is biological $role of ${child.firstName} ${child.lastName} " +
                                "(Unmarried co-parent bridge with ${existingOtherParent!!.firstName} ${existingOtherParent.lastName} — no marriage link)"
                        else ->
                            "${parent.firstName} ${parent.lastName} is $role of ${child.firstName} ${child.lastName}"
                    }
                }
            }

            MergeBridgeValidator.BridgeMode.SHARED_ANCESTOR -> {
                fun pickFullerDate(primaryDate: String, secondaryDate: String, strictPrimaryOnYearDiff: Boolean): String {
                    val p = primaryDate.trim()
                    val s = secondaryDate.trim()
                    if (p.isEmpty()) return s
                    if (s.isEmpty()) return p
                    val yp = FamilyLinkValidator.extractYear(p)
                    val ys = FamilyLinkValidator.extractYear(s)
                    if (strictPrimaryOnYearDiff && yp != null && ys != null && yp != ys) return p
                    return if (s.length > p.length) s else p
                }

                fun shortLabel(p: Person): String = "${p.firstName} ${p.lastName}".trim()
                fun fullLabel(p: Person): String = listOf(p.firstName, p.middleName, p.lastName, p.suffix)
                    .map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" ")

                fun foldDuplicatePairIntoKeeper(
                    keepId: String,
                    dropId: String,
                    roleLabel: String,
                    isMainAnchor: Boolean
                ) {
                    if (keepId.isBlank() || dropId.isBlank() || FamilyLinkValidator.isSameId(keepId, dropId)) return
                    val keepIdx = clonedList.indexOfFirst { FamilyLinkValidator.isSameId(it.id, keepId) }
                    val dropIdx = clonedList.indexOfFirst { FamilyLinkValidator.isSameId(it.id, dropId) }
                    if (keepIdx == -1 || dropIdx == -1) return

                    val keepP = clonedList[keepIdx]
                    val dropP = clonedList[dropIdx]
                    val useDropAsPrimary = isMainAnchor && config.preferTreeBPrimary
                    val primary = if (useDropAsPrimary) dropP else keepP
                    val secondary = if (useDropAsPrimary) keepP else dropP

                    // Rewire every link across the combined clan from dropP.id -> keepP.id
                    for (i in clonedList.indices) {
                        if (i == dropIdx) continue
                        var item = clonedList[i]
                        val newFather = if (FamilyLinkValidator.isSameId(item.fatherId, dropP.id) && !FamilyLinkValidator.isSameId(item.id, keepP.id)) keepP.id else item.fatherId
                        val newMother = if (FamilyLinkValidator.isSameId(item.motherId, dropP.id) && !FamilyLinkValidator.isSameId(item.id, keepP.id)) keepP.id else item.motherId
                        val newAdoptFather = if (FamilyLinkValidator.isSameId(item.adoptiveFatherId, dropP.id) && !FamilyLinkValidator.isSameId(item.id, keepP.id)) keepP.id else item.adoptiveFatherId
                        val newAdoptMother = if (FamilyLinkValidator.isSameId(item.adoptiveMotherId, dropP.id) && !FamilyLinkValidator.isSameId(item.id, keepP.id)) keepP.id else item.adoptiveMotherId
                        val newSpouse = if (FamilyLinkValidator.isSameId(item.spouseId, dropP.id)) {
                            if (FamilyLinkValidator.isSameId(item.id, keepP.id)) item.spouseId else keepP.id
                        } else {
                            item.spouseId
                        }
                        val newFormer = item.formerSpouseIds
                            .map { fid -> if (FamilyLinkValidator.isSameId(fid, dropP.id)) keepP.id else fid }
                            .filter { fid -> fid.isNotBlank() && !FamilyLinkValidator.isSameId(fid, item.id) }
                            .distinct()
                        val newRecords = item.marriageRecords
                            .map { rec ->
                                if (FamilyLinkValidator.isSameId(rec.spouseId, dropP.id)) rec.copy(spouseId = keepP.id) else rec
                            }
                            .filter { rec -> !FamilyLinkValidator.isSameId(rec.spouseId, item.id) }
                            .distinctBy { it.spouseId.trim().lowercase() }

                        if (newFather != item.fatherId || newMother != item.motherId ||
                            newAdoptFather != item.adoptiveFatherId || newAdoptMother != item.adoptiveMotherId ||
                            newSpouse != item.spouseId || newFormer != item.formerSpouseIds || newRecords != item.marriageRecords
                        ) {
                            item = item.copy(
                                fatherId = newFather,
                                motherId = newMother,
                                adoptiveFatherId = newAdoptFather,
                                adoptiveMotherId = newAdoptMother,
                                spouseId = newSpouse,
                                formerSpouseIds = newFormer,
                                marriageRecords = newRecords
                            )
                            clonedList[i] = item
                        }
                    }

                    val liveKeep = clonedList[keepIdx]
                    val mergedDocs = (liveKeep.documents + dropP.documents)
                        .distinctBy { it.id.ifBlank { it.fileUri.ifBlank { it.name } } }
                    val mergedVoice = (liveKeep.voiceCapsules + dropP.voiceCapsules)
                        .distinctBy { it.id }

                    val resolvedLiving = primary.isLiving
                    val resolvedDeathDate = if (resolvedLiving) "" else primary.deathDate.ifBlank { secondary.deathDate }
                    val resolvedDeathPlace = if (resolvedLiving) "" else primary.deathPlace.ifBlank { secondary.deathPlace }

                    var merged = liveKeep.copy(
                        firstName = primary.firstName.ifBlank { secondary.firstName },
                        middleName = primary.middleName.ifBlank { secondary.middleName },
                        lastName = primary.lastName.ifBlank { secondary.lastName },
                        maidenName = primary.maidenName.ifBlank { secondary.maidenName },
                        suffix = primary.suffix.ifBlank { secondary.suffix },
                        birthDate = pickFullerDate(primary.birthDate, secondary.birthDate, strictPrimaryOnYearDiff = isMainAnchor),
                        birthPlace = primary.birthPlace.ifBlank { secondary.birthPlace },
                        isLiving = resolvedLiving,
                        deathDate = resolvedDeathDate,
                        deathPlace = resolvedDeathPlace,
                        biography = primary.biography.ifBlank { secondary.biography },
                        photoBase64 = primary.photoBase64.ifBlank { secondary.photoBase64 },
                        photoUri = primary.photoUri.ifBlank { secondary.photoUri },
                        marriageDate = primary.marriageDate.ifBlank { secondary.marriageDate },
                        documents = mergedDocs,
                        voiceCapsules = mergedVoice,
                        fatherId = liveKeep.fatherId?.takeIf { it.isNotBlank() && !FamilyLinkValidator.isSameId(it, liveKeep.id) }
                            ?: dropP.fatherId?.takeIf { it.isNotBlank() && !FamilyLinkValidator.isSameId(it, liveKeep.id) },
                        fatherRelationshipType = if (!liveKeep.fatherId.isNullOrBlank()) liveKeep.fatherRelationshipType else dropP.fatherRelationshipType,
                        motherId = liveKeep.motherId?.takeIf { it.isNotBlank() && !FamilyLinkValidator.isSameId(it, liveKeep.id) }
                            ?: dropP.motherId?.takeIf { it.isNotBlank() && !FamilyLinkValidator.isSameId(it, liveKeep.id) },
                        motherRelationshipType = if (!liveKeep.motherId.isNullOrBlank()) liveKeep.motherRelationshipType else dropP.motherRelationshipType,
                        adoptiveFatherId = liveKeep.adoptiveFatherId?.takeIf { it.isNotBlank() && !FamilyLinkValidator.isSameId(it, liveKeep.id) }
                            ?: dropP.adoptiveFatherId?.takeIf { it.isNotBlank() && !FamilyLinkValidator.isSameId(it, liveKeep.id) },
                        adoptiveMotherId = liveKeep.adoptiveMotherId?.takeIf { it.isNotBlank() && !FamilyLinkValidator.isSameId(it, liveKeep.id) }
                            ?: dropP.adoptiveMotherId?.takeIf { it.isNotBlank() && !FamilyLinkValidator.isSameId(it, liveKeep.id) }
                    )

                    // Merge marriageRecords cleanly (never pointing to self)
                    dropP.marriageRecords.forEach { rec ->
                        val cleanSpouseId = if (FamilyLinkValidator.isSameId(rec.spouseId, dropP.id)) merged.id else rec.spouseId
                        if (!FamilyLinkValidator.isSameId(cleanSpouseId, merged.id) && merged.marriageRecordFor(cleanSpouseId) == null) {
                            merged = merged.withUpdatedMarriageRecord(rec.copy(spouseId = cleanSpouseId))
                        }
                    }

                    val combinedFormer = (merged.formerSpouseIds + dropP.formerSpouseIds)
                        .filter { it.isNotBlank() && !FamilyLinkValidator.isSameId(it, merged.id) && !FamilyLinkValidator.isSameId(it, dropP.id) }
                        .distinct()
                        .toMutableList()

                    val keepSp = merged.spouseId?.takeIf { it.isNotBlank() && !FamilyLinkValidator.isSameId(it, merged.id) }
                    val dropSp = dropP.spouseId?.takeIf { it.isNotBlank() && !FamilyLinkValidator.isSameId(it, merged.id) && !FamilyLinkValidator.isSameId(it, dropP.id) }
                    if (keepSp == null && dropSp != null) {
                        merged = merged.copy(spouseId = dropSp, maritalStatus = dropP.maritalStatus.ifBlank { "Married" })
                    } else if (keepSp != null && dropSp != null && !FamilyLinkValidator.isSameId(keepSp, dropSp)) {
                        val spAObj = clonedList.find { FamilyLinkValidator.isSameId(it.id, keepSp) }
                        val spBObj = clonedList.find { FamilyLinkValidator.isSameId(it.id, dropSp) }
                        val currentMap = clonedList.associateBy { it.id.trim() }
                        val areSameSpouse = spAObj != null && spBObj != null &&
                            bridgeValidator.areSamePersonForFamilyFolding(spAObj, spBObj, currentMap)
                        if (!areSameSpouse) {
                            if (spAObj != null && (!spAObj.isLiving || spAObj.deathDate.isNotBlank())) {
                                combinedFormer.add(keepSp)
                                merged = merged.copy(spouseId = dropSp, maritalStatus = dropP.maritalStatus.ifBlank { "Married" })
                            } else if (spBObj != null) {
                                combinedFormer.add(dropSp)
                            }
                        }
                    }

                    merged = merged.copy(
                        formerSpouseIds = combinedFormer.filter {
                            it.isNotBlank() && !FamilyLinkValidator.isSameId(it, merged.id) && !FamilyLinkValidator.isSameId(it, merged.spouseId)
                        }.distinct()
                    )
                    clonedList[keepIdx] = merged
                    clonedList.removeAt(dropIdx)
                    foldedSpouseCopyRemap[dropP.id] = merged.id
                    foldedRelativesLog.add(
                        FoldedRelativeRecord(
                            roleLabel = roleLabel,
                            nameA = shortLabel(keepP),
                            nameB = shortLabel(dropP),
                            resultName = fullLabel(merged),
                            keeperId = merged.id
                        )
                    )
                }

                // 1. Discover ALL overlapping relatives around clonedA & clonedB BEFORE rewiring pointers!
                val spA = clonedA.spouseId?.takeIf { it.isNotBlank() }?.let { clonedMap[it] }
                val spB = clonedB.spouseId?.takeIf { it.isNotBlank() }?.let { clonedMap[it] }
                val matchingSpousePair = if (spA != null && spB != null && !FamilyLinkValidator.isSameId(spA.id, spB.id) &&
                    bridgeValidator.areSamePersonForFamilyFolding(spA, spB, clonedMap)
                ) spA.id to spB.id else null

                val faA = clonedA.effectiveBiologicalFatherId()?.let { clonedMap[it] }
                val faB = clonedB.effectiveBiologicalFatherId()?.let { clonedMap[it] }
                val matchingFatherPair = if (faA != null && faB != null && !FamilyLinkValidator.isSameId(faA.id, faB.id) &&
                    bridgeValidator.areSamePersonForFamilyFolding(faA, faB, clonedMap)
                ) faA.id to faB.id else null

                val moA = clonedA.effectiveBiologicalMotherId()?.let { clonedMap[it] }
                val moB = clonedB.effectiveBiologicalMotherId()?.let { clonedMap[it] }
                val matchingMotherPair = if (moA != null && moB != null && !FamilyLinkValidator.isSameId(moA.id, moB.id) &&
                    bridgeValidator.areSamePersonForFamilyFolding(moA, moB, clonedMap)
                ) moA.id to moB.id else null

                val afA = clonedA.adoptiveFatherId?.takeIf { it.isNotBlank() }?.let { clonedMap[it] }
                val afB = clonedB.adoptiveFatherId?.takeIf { it.isNotBlank() }?.let { clonedMap[it] }
                val matchingAdoptFatherPair = if (afA != null && afB != null && !FamilyLinkValidator.isSameId(afA.id, afB.id) &&
                    bridgeValidator.areSamePersonForFamilyFolding(afA, afB, clonedMap)
                ) afA.id to afB.id else null

                val amA = clonedA.adoptiveMotherId?.takeIf { it.isNotBlank() }?.let { clonedMap[it] }
                val amB = clonedB.adoptiveMotherId?.takeIf { it.isNotBlank() }?.let { clonedMap[it] }
                val matchingAdoptMotherPair = if (amA != null && amB != null && !FamilyLinkValidator.isSameId(amA.id, amB.id) &&
                    bridgeValidator.areSamePersonForFamilyFolding(amA, amB, clonedMap)
                ) amA.id to amB.id else null

                val childrenA = clonedList.filter {
                    FamilyLinkValidator.isSameId(it.fatherId, clonedA.id) ||
                        FamilyLinkValidator.isSameId(it.motherId, clonedA.id) ||
                        FamilyLinkValidator.isSameId(it.adoptiveFatherId, clonedA.id) ||
                        FamilyLinkValidator.isSameId(it.adoptiveMotherId, clonedA.id)
                }
                val childrenB = clonedList.filter {
                    FamilyLinkValidator.isSameId(it.fatherId, clonedB.id) ||
                        FamilyLinkValidator.isSameId(it.motherId, clonedB.id) ||
                        FamilyLinkValidator.isSameId(it.adoptiveFatherId, clonedB.id) ||
                        FamilyLinkValidator.isSameId(it.adoptiveMotherId, clonedB.id)
                }
                val claimedChildB = mutableSetOf<String>()
                val matchingChildPairs = mutableListOf<Pair<String, String>>()
                for (ca in childrenA) {
                    val matchCb = childrenB.firstOrNull { cb ->
                        cb.id !in claimedChildB &&
                            !FamilyLinkValidator.isSameId(ca.id, cb.id) &&
                            bridgeValidator.areSamePersonForFamilyFolding(ca, cb, clonedMap)
                    }
                    if (matchCb != null) {
                        claimedChildB.add(matchCb.id)
                        matchingChildPairs.add(ca.id to matchCb.id)
                    }
                }

                // 2. Execute ghost-free family folding in clean topological order:
                //    Main Anchor -> Matching Spouse -> Matching Parents -> Shared Children
                foldDuplicatePairIntoKeeper(clonedA.id, clonedB.id, "Same Relative (Main)", isMainAnchor = true)
                matchingSpousePair?.let { (k, d) -> foldDuplicatePairIntoKeeper(k, d, "Matching Spouse", isMainAnchor = false) }
                matchingFatherPair?.let { (k, d) -> foldDuplicatePairIntoKeeper(k, d, "Matching Father", isMainAnchor = false) }
                matchingMotherPair?.let { (k, d) -> foldDuplicatePairIntoKeeper(k, d, "Matching Mother", isMainAnchor = false) }
                matchingAdoptFatherPair?.let { (k, d) -> foldDuplicatePairIntoKeeper(k, d, "Matching Adoptive Father", isMainAnchor = false) }
                matchingAdoptMotherPair?.let { (k, d) -> foldDuplicatePairIntoKeeper(k, d, "Matching Adoptive Mother", isMainAnchor = false) }
                matchingChildPairs.forEach { (k, d) -> foldDuplicatePairIntoKeeper(k, d, "Shared Child", isMainAnchor = false) }

                val survivingAnchor = clonedList.firstOrNull { FamilyLinkValidator.isSameId(it.id, clonedA.id) } ?: clonedA
                bridgeDesc = "👥 Shared Ancestor: ${survivingAnchor.firstName} ${survivingAnchor.lastName}".trim()
            }

            MergeBridgeValidator.BridgeMode.SIBLING_LINEAGE -> {
                var updatedA = clonedList[idxA]
                var updatedB = clonedList[idxB]

                val aHasFather = !updatedA.fatherId.isNullOrEmpty()
                val aHasMother = !updatedA.motherId.isNullOrEmpty()
                val bHasFather = !updatedB.fatherId.isNullOrEmpty()
                val bHasMother = !updatedB.motherId.isNullOrEmpty()

                if (!aHasFather && !aHasMother && !bHasFather && !bHasMother) {
                    val sharedSurname = if (updatedA.lastName.isNotBlank()) updatedA.lastName else updatedB.lastName
                    val sharedFatherId = UUID.randomUUID().toString()
                    val sharedMotherId = UUID.randomUUID().toString()

                    val sharedFather = Person(
                        id = sharedFatherId,
                        treeId = config.masterTreeId,
                        firstName = "Shared Patriarch",
                        lastName = sharedSurname,
                        gender = "Male",
                        spouseId = sharedMotherId,
                        maritalStatus = "Married",
                        biography = "Shared Patriarch linking family lines as siblings."
                    )
                    val sharedMother = Person(
                        id = sharedMotherId,
                        treeId = config.masterTreeId,
                        firstName = "Shared Matriarch",
                        lastName = sharedSurname,
                        gender = "Female",
                        spouseId = sharedFatherId,
                        maritalStatus = "Married",
                        biography = "Shared Matriarch linking family lines as siblings."
                    )
                    clonedList.add(sharedFather)
                    clonedList.add(sharedMother)

                    updatedA = updatedA.copy(
                        fatherId = sharedFatherId,
                        motherId = sharedMotherId,
                        fatherRelationshipType = "Biological",
                        motherRelationshipType = "Biological"
                    )
                    updatedB = updatedB.copy(
                        fatherId = sharedFatherId,
                        motherId = sharedMotherId,
                        fatherRelationshipType = "Biological",
                        motherRelationshipType = "Biological"
                    )
                    clonedList[idxA] = updatedA
                    clonedList[idxB] = updatedB
                    siblingSharedFatherId = sharedFatherId
                    siblingSharedMotherId = sharedMotherId
                } else {
                    val sharedFatherId = updatedA.fatherId?.takeIf { it.isNotEmpty() } ?: updatedB.fatherId?.takeIf { it.isNotEmpty() }
                    val sharedMotherId = updatedA.motherId?.takeIf { it.isNotEmpty() } ?: updatedB.motherId?.takeIf { it.isNotEmpty() }

                    // Fill only blank parental slots cleanly — never overwrite existing biological parents
                    if (updatedA.fatherId.isNullOrEmpty() && sharedFatherId != null) {
                        updatedA = updatedA.copy(fatherId = sharedFatherId, fatherRelationshipType = "Biological")
                    }
                    if (updatedA.motherId.isNullOrEmpty() && sharedMotherId != null) {
                        updatedA = updatedA.copy(motherId = sharedMotherId, motherRelationshipType = "Biological")
                    }
                    if (updatedB.fatherId.isNullOrEmpty() && sharedFatherId != null) {
                        updatedB = updatedB.copy(fatherId = sharedFatherId, fatherRelationshipType = "Biological")
                    }
                    if (updatedB.motherId.isNullOrEmpty() && sharedMotherId != null) {
                        updatedB = updatedB.copy(motherId = sharedMotherId, motherRelationshipType = "Biological")
                    }

                    clonedList[idxA] = updatedA
                    clonedList[idxB] = updatedB
                    siblingSharedFatherId = sharedFatherId.orEmpty()
                    siblingSharedMotherId = sharedMotherId.orEmpty()
                }
                bridgeDesc = "👥 Sibling Lineage: ${updatedA.firstName} and ${updatedB.firstName} connected as siblings"
            }
        }

        // 3b. Auto-deduplicate any overlapping identical relatives across both source trees
        val dedupPlan = com.example.btproject2.firebase.FirestoreHelper
            .planTreeDeduplication(clonedList)
        val deduplicatedList = dedupPlan.cleanedMembers.toMutableList()
        fun resolvePostDedup(rawId: String): String {
            if (rawId.isBlank()) return ""
            var cur = rawId
            var guard = 0
            while (guard++ < 8) {
                val next = dedupPlan.idRemap[cur] ?: break
                if (next == cur) break
                cur = next
            }
            return cur
        }
        val finalMapA = mapA.mapValues { (_, v) ->
            val afterFold = foldedSpouseCopyRemap[v] ?: v
            resolvePostDedup(afterFold)
        }
        val finalMapB = mapB.mapValues { (_, v) ->
            val afterFold = foldedSpouseCopyRemap[v] ?: v
            val afterMerge = if (config.mode == MergeBridgeValidator.BridgeMode.SHARED_ANCESTOR && afterFold == clonedB.id) clonedA.id else afterFold
            resolvePostDedup(afterMerge)
        }
        val finalAnchorAId = resolvePostDedup(clonedA.id)
        val finalAnchorBId = if (config.mode == MergeBridgeValidator.BridgeMode.SHARED_ANCESTOR) {
            finalAnchorAId
        } else {
            resolvePostDedup(clonedB.id)
        }
        val finalPersonA = deduplicatedList.firstOrNull { it.id == finalAnchorAId } ?: clonedA
        val finalPersonB = deduplicatedList.firstOrNull { it.id == finalAnchorBId } ?: clonedB
        val createdBridgeRecord = MasterClanBridgeRecord(
            bridgeMode = config.mode.name,
            mergedPersonAId = finalAnchorAId,
            mergedPersonBId = finalAnchorBId,
            mergedPersonAName = finalPersonA.formalFullName.ifBlank { "${finalPersonA.firstName} ${finalPersonA.lastName}".trim() },
            mergedPersonBName = finalPersonB.formalFullName.ifBlank { "${finalPersonB.firstName} ${finalPersonB.lastName}".trim() },
            parentIsTreeB = config.parentIsTreeB,
            isAdoptiveParent = config.isAdoptiveParent,
            sourceTreeAId = resolvedSourceTreeAId,
            sourceTreeBId = resolvedSourceTreeBId,
            summary = bridgeDesc.replace(Regex("^[^\\p{L}\\p{N}]+\\s*"), "").trim(),
            sharedFatherId = resolvePostDedup(siblingSharedFatherId),
            sharedMotherId = resolvePostDedup(siblingSharedMotherId)
        )

        // 4. Pre-Flight Graph Conflict Scan
        val allConflicts = conflictScanner.scanAll(deduplicatedList)
        val critical = allConflicts.filter { it.severity.equals("error", ignoreCase = true) }
        val warnings = allConflicts.filter { !it.severity.equals("error", ignoreCase = true) }

        val isSafe = valResult.isAllowed && critical.isEmpty()

        return SimulationResult(
            isSafe = isSafe,
            bridgeDescription = bridgeDesc,
            simulatedMembers = deduplicatedList,
            validationResult = valResult,
            criticalConflicts = critical,
            warningConflicts = warnings,
            createdBridgeRecord = createdBridgeRecord,
            remappedTreeAIds = finalMapA,
            remappedTreeBIds = finalMapB,
            foldedRelatives = foldedRelativesLog.map { it.copy(keeperId = resolvePostDedup(it.keeperId)) }
        )
    }

    data class ResyncPreservationResult(
        val mergedMembers: List<Person>,
        val updatedBridgeRecord: MasterClanBridgeRecord?,
        val preservedClanNativeCount: Int,
        val stableIdReuseCount: Int
    )

    /**
     * Reconciles a freshly re-simulated 2-family merge ([simulatedMembers]) against the existing
     * Merged Clan snapshot ([existingClanMembers]) so that:
     * 1. Existing member IDs stay stable across auto-syncs (no random UUID churn).
     * 2. Rich attachments added inside the Merged Clan (photos, proof documents, voice capsules,
     *    biographies, PSA verification fields) are never lost when a source tree syncs.
     * 3. EVERY clan-native member created directly inside the Merged Clan (such as children born
     *    to the bridge couple, e.g. Leon ♥ Carmella → Louiss, or spouses/grandchildren added
     *    inside the Merged Clan Space) is 100% preserved with valid remapped parent/spouse links.
     * 4. Members intentionally deleted from a source tree (carrying that source tree's
     *    `mergedOriginTreeId`) are still cleanly removed as expected.
     */
    fun reconcileResyncPreservingClanNativeMembers(
        simulatedMembers: List<Person>,
        existingClanMembers: List<Person>,
        createdBridgeRecord: MasterClanBridgeRecord?,
        masterTreeId: String,
        sourceTreeIds: Set<String>
    ): ResyncPreservationResult {
        if (existingClanMembers.isEmpty()) {
            return ResyncPreservationResult(
                mergedMembers = simulatedMembers,
                updatedBridgeRecord = createdBridgeRecord,
                preservedClanNativeCount = 0,
                stableIdReuseCount = 0
            )
        }

        fun norm(s: String?): String = s?.trim()?.lowercase().orEmpty()
        val normalizedSourceIds = sourceTreeIds.map { norm(it) }.filter { it.isNotEmpty() }.toSet()
        val normMasterId = norm(masterTreeId)

        // 1. Match each freshly simulated member to its existing Merged Clan member to preserve stable IDs!
        val claimedExistingIds = mutableSetOf<String>()
        val simToExisting = linkedMapOf<String, Person>()
        val simIdToFinalId = mutableMapOf<String, String>()
        val simIdToFinalIdLower = mutableMapOf<String, String>()

        fun claimMatch(sim: Person, candidate: Person) {
            claimedExistingIds.add(candidate.id)
            simToExisting[sim.id] = candidate
            simIdToFinalId[sim.id] = candidate.id
            simIdToFinalIdLower[norm(sim.id)] = candidate.id
        }

        val unclaimedSim = simulatedMembers.toMutableList()

        // Pass 1: Exact origin + full name (first, middle, last) + birthDate
        unclaimedSim.toList().forEach { sim ->
            val origin = norm(sim.mergedOriginTreeId)
            val match = existingClanMembers.firstOrNull { ex ->
                ex.id !in claimedExistingIds &&
                    origin.isNotEmpty() && norm(ex.mergedOriginTreeId) == origin &&
                    norm(ex.firstName) == norm(sim.firstName) &&
                    norm(ex.middleName) == norm(sim.middleName) &&
                    norm(ex.lastName) == norm(sim.lastName) &&
                    norm(ex.birthDate) == norm(sim.birthDate)
            }
            if (match != null) {
                claimMatch(sim, match)
                unclaimedSim.remove(sim)
            }
        }

        // Pass 2: Same origin + firstName + lastName + birthDate
        unclaimedSim.toList().forEach { sim ->
            val origin = norm(sim.mergedOriginTreeId)
            val match = existingClanMembers.firstOrNull { ex ->
                ex.id !in claimedExistingIds &&
                    origin.isNotEmpty() && norm(ex.mergedOriginTreeId) == origin &&
                    norm(ex.firstName) == norm(sim.firstName) &&
                    norm(ex.lastName) == norm(sim.lastName) &&
                    norm(ex.birthDate) == norm(sim.birthDate)
            }
            if (match != null) {
                claimMatch(sim, match)
                unclaimedSim.remove(sim)
            }
        }

        // Pass 3: Any origin (supports legacy clans without mergedOriginTreeId) + firstName + lastName + birthDate + gender
        unclaimedSim.toList().forEach { sim ->
            val match = existingClanMembers.firstOrNull { ex ->
                ex.id !in claimedExistingIds &&
                    norm(ex.firstName) == norm(sim.firstName) &&
                    norm(ex.lastName) == norm(sim.lastName) &&
                    norm(ex.birthDate) == norm(sim.birthDate) &&
                    (norm(ex.gender).isEmpty() || norm(sim.gender).isEmpty() || norm(ex.gender) == norm(sim.gender))
            }
            if (match != null) {
                claimMatch(sim, match)
                unclaimedSim.remove(sim)
            }
        }

        // Pass 4: Unique match inside same origin by firstName + lastName + gender (handles birthDate edits in source tree)
        unclaimedSim.toList().forEach { sim ->
            val origin = norm(sim.mergedOriginTreeId)
            val candidates = existingClanMembers.filter { ex ->
                ex.id !in claimedExistingIds &&
                    (origin.isEmpty() || norm(ex.mergedOriginTreeId).isEmpty() || norm(ex.mergedOriginTreeId) == origin) &&
                    norm(ex.firstName) == norm(sim.firstName) &&
                    norm(ex.lastName) == norm(sim.lastName) &&
                    (norm(ex.gender).isEmpty() || norm(sim.gender).isEmpty() || norm(ex.gender) == norm(sim.gender))
            }
            if (candidates.size == 1) {
                claimMatch(sim, candidates.first())
                unclaimedSim.remove(sim)
            }
        }

        // Any remaining newly added source-tree members keep their fresh simulated IDs
        unclaimedSim.forEach { sim ->
            simIdToFinalId[sim.id] = sim.id
            simIdToFinalIdLower[norm(sim.id)] = sim.id
        }

        fun remapSimRef(rawId: String?): String? {
            if (rawId.isNullOrBlank()) return null
            return simIdToFinalId[rawId] ?: simIdToFinalIdLower[norm(rawId)] ?: rawId
        }

        // 2. Rebuild simulated members with stable IDs + preserved Merged-Clan-only rich attachments!
        val finalMembers = mutableListOf<Person>()
        simulatedMembers.forEach { sim ->
            val finalId = simIdToFinalId[sim.id] ?: sim.id
            val existing = simToExisting[sim.id]
            val mergedDocs = if (existing != null && existing.documents.isNotEmpty()) {
                val seen = linkedMapOf<String, com.example.btproject2.models.AttachedDocument>()
                sim.documents.forEach { seen[it.id.ifBlank { "${it.name}|${it.uploadedAt}" }] = it }
                existing.documents.forEach { seen.putIfAbsent(it.id.ifBlank { "${it.name}|${it.uploadedAt}" }, it) }
                seen.values.toList()
            } else sim.documents

            val mergedVoices = if (existing != null && existing.voiceCapsules.isNotEmpty()) {
                val seen = linkedMapOf<String, com.example.btproject2.models.VoiceCapsule>()
                sim.voiceCapsules.forEach { seen[it.id.ifBlank { "${it.title}|${it.recordedAt}" }] = it }
                existing.voiceCapsules.forEach { seen.putIfAbsent(it.id.ifBlank { "${it.title}|${it.recordedAt}" }, it) }
                seen.values.toList()
            } else sim.voiceCapsules

            val remappedFormer = sim.formerSpouseIds.mapNotNull { remapSimRef(it) }.distinct()
            val remappedMarriages = sim.marriageRecords.mapNotNull { rec ->
                val newSpouse = remapSimRef(rec.spouseId) ?: return@mapNotNull null
                rec.copy(spouseId = newSpouse)
            }

            finalMembers.add(
                sim.copy(
                    id = finalId,
                    treeId = masterTreeId,
                    fatherId = remapSimRef(sim.fatherId),
                    motherId = remapSimRef(sim.motherId),
                    spouseId = remapSimRef(sim.spouseId),
                    formerSpouseIds = remappedFormer,
                    marriageRecords = remappedMarriages,
                    adoptiveFatherId = remapSimRef(sim.adoptiveFatherId),
                    adoptiveMotherId = remapSimRef(sim.adoptiveMotherId),
                    photoUri = sim.photoUri.ifBlank { existing?.photoUri.orEmpty() },
                    photoBase64 = sim.photoBase64.ifBlank { existing?.photoBase64.orEmpty() },
                    biography = sim.biography.ifBlank { existing?.biography.orEmpty() },
                    documents = mergedDocs,
                    voiceCapsules = mergedVoices,
                    birthCertVerificationStatus = if (sim.birthCertVerificationStatus != "NONE") {
                        sim.birthCertVerificationStatus
                    } else existing?.birthCertVerificationStatus ?: "NONE",
                    birthCertRegistryNo = sim.birthCertRegistryNo.ifBlank { existing?.birthCertRegistryNo.orEmpty() },
                    birthCertSpellingNote = sim.birthCertSpellingNote.ifBlank { existing?.birthCertSpellingNote.orEmpty() },
                    birthCertPhotoStored = sim.birthCertPhotoStored || (existing?.birthCertPhotoStored == true),
                    birthCertCheckedAt = maxOf(sim.birthCertCheckedAt, existing?.birthCertCheckedAt ?: 0L),
                    createdAt = existing?.createdAt?.takeIf { it > 0L } ?: sim.createdAt
                )
            )
        }

        // 3. Preserve EVERY clan-native member added directly inside the Merged Clan!
        val preservedNative = mutableListOf<Person>()
        existingClanMembers.forEach { ex ->
            if (ex.id in claimedExistingIds) return@forEach
            val origin = norm(ex.mergedOriginTreeId)
            val isFromActiveSource = origin.isNotEmpty() && origin != normMasterId && origin in normalizedSourceIds
            if (!isFromActiveSource) {
                preservedNative.add(ex.copy(treeId = masterTreeId))
            }
        }

        val allFinalIds = (finalMembers.map { it.id } + preservedNative.map { it.id }).toSet()
        val allFinalIdsLower = allFinalIds.associateBy { norm(it) }
        fun keepValidRef(rawId: String?): String? {
            if (rawId.isNullOrBlank()) return null
            if (rawId in allFinalIds) return rawId
            return allFinalIdsLower[norm(rawId)]
        }

        val finalIndexById = mutableMapOf<String, Int>()
        finalMembers.forEachIndexed { idx, p -> finalIndexById[p.id] = idx }

        preservedNative.forEach { native ->
            val cleanedFormer = native.formerSpouseIds.mapNotNull { keepValidRef(it) }.distinct()
            val cleanedMarriages = native.marriageRecords.mapNotNull { rec ->
                val validSpouse = keepValidRef(rec.spouseId) ?: return@mapNotNull null
                rec.copy(spouseId = validSpouse)
            }
            val cleanedSpouse = keepValidRef(native.spouseId)
            val sanitizedNative = native.copy(
                treeId = masterTreeId,
                fatherId = keepValidRef(native.fatherId),
                motherId = keepValidRef(native.motherId),
                spouseId = cleanedSpouse,
                formerSpouseIds = cleanedFormer,
                marriageRecords = cleanedMarriages,
                adoptiveFatherId = keepValidRef(native.adoptiveFatherId),
                adoptiveMotherId = keepValidRef(native.adoptiveMotherId)
            )
            finalMembers.add(sanitizedNative)
            finalIndexById[sanitizedNative.id] = finalMembers.lastIndex

            // If a clan-native spouse was married inside the Merged Clan to a source-tree member whose
            // standalone tree has no spouse yet, restore the reciprocal marriage link cleanly!
            if (cleanedSpouse != null) {
                val spIdx = finalIndexById[cleanedSpouse]
                if (spIdx != null) {
                    val partner = finalMembers[spIdx]
                    if (!partner.hasSpouseId(sanitizedNative.id)) {
                        val updatedPartner = if (partner.spouseId.isNullOrBlank()) {
                            partner.withLinkedSpouse(sanitizedNative.id, sanitizedNative.maritalStatus.ifBlank { "Married" })
                        } else {
                            partner.withAddedFormerSpouse(sanitizedNative.id)
                        }
                        finalMembers[spIdx] = updatedPartner
                    }
                }
            }
        }

        // 4. Remap createdBridgeRecord to the stable reused IDs so originalBridges never drifts!
        val updatedBridge = createdBridgeRecord?.let { br ->
            br.copy(
                mergedPersonAId = remapSimRef(br.mergedPersonAId) ?: br.mergedPersonAId,
                mergedPersonBId = remapSimRef(br.mergedPersonBId) ?: br.mergedPersonBId,
                sharedFatherId = remapSimRef(br.sharedFatherId) ?: br.sharedFatherId,
                sharedMotherId = remapSimRef(br.sharedMotherId) ?: br.sharedMotherId
            )
        }

        return ResyncPreservationResult(
            mergedMembers = finalMembers,
            updatedBridgeRecord = updatedBridge,
            preservedClanNativeCount = preservedNative.size,
            stableIdReuseCount = simToExisting.size
        )
    }
}
