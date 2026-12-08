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
        val sourceTreeBId: String = ""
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
        val remappedTreeBIds: Map<String, String> = emptyMap()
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
                bridgeValidator.validateSharedAncestor(clonedAnchorA, clonedAnchorB, clonedMap)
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
                // Remap all children, spouses, and detailed marriageRecords pointing to clonedB -> clonedA
                for (i in clonedList.indices) {
                    var item = clonedList[i]
                    if (item.fatherId == clonedB.id) item = item.copy(fatherId = clonedA.id)
                    if (item.motherId == clonedB.id) item = item.copy(motherId = clonedA.id)
                    if (item.adoptiveFatherId == clonedB.id) item = item.copy(adoptiveFatherId = clonedA.id)
                    if (item.adoptiveMotherId == clonedB.id) item = item.copy(adoptiveMotherId = clonedA.id)
                    if (item.spouseId == clonedB.id) item = item.copy(spouseId = clonedA.id)
                    if (item.formerSpouseIds.contains(clonedB.id)) {
                        item = item.copy(
                            formerSpouseIds = item.formerSpouseIds.map { if (it == clonedB.id) clonedA.id else it }.distinct()
                        )
                    }
                    if (item.marriageRecords.any { it.spouseId == clonedB.id }) {
                        item = item.copy(
                            marriageRecords = item.marriageRecords.map { rec ->
                                if (rec.spouseId == clonedB.id) rec.copy(spouseId = clonedA.id) else rec
                            }.distinctBy { it.spouseId.trim().lowercase() }
                        )
                    }
                    clonedList[i] = item
                }

                // Intelligent Ancestral Lineage & Profile Field Preservation
                var mergedA = clonedList[idxA]
                if (mergedA.middleName.isBlank() && clonedB.middleName.isNotBlank()) mergedA = mergedA.copy(middleName = clonedB.middleName)
                if (mergedA.maidenName.isBlank() && clonedB.maidenName.isNotBlank()) mergedA = mergedA.copy(maidenName = clonedB.maidenName)
                if (mergedA.suffix.isBlank() && clonedB.suffix.isNotBlank()) mergedA = mergedA.copy(suffix = clonedB.suffix)
                if (mergedA.birthDate.isBlank() && clonedB.birthDate.isNotBlank()) mergedA = mergedA.copy(birthDate = clonedB.birthDate)
                if (mergedA.birthPlace.isBlank() && clonedB.birthPlace.isNotBlank()) mergedA = mergedA.copy(birthPlace = clonedB.birthPlace)
                if (mergedA.deathDate.isBlank() && clonedB.deathDate.isNotBlank()) mergedA = mergedA.copy(deathDate = clonedB.deathDate)
                if (mergedA.biography.isBlank() && clonedB.biography.isNotBlank()) mergedA = mergedA.copy(biography = clonedB.biography)
                if (mergedA.photoBase64.isBlank() && clonedB.photoBase64.isNotBlank()) {
                    mergedA = mergedA.copy(photoBase64 = clonedB.photoBase64, photoUri = mergedA.photoUri.ifBlank { clonedB.photoUri })
                }
                if (clonedB.documents.isNotEmpty()) {
                    val existingDocIds = mergedA.documents.map { it.id }.toSet()
                    mergedA = mergedA.copy(documents = mergedA.documents + clonedB.documents.filter { it.id !in existingDocIds })
                }
                if (clonedB.voiceCapsules.isNotEmpty()) {
                    val existingVcIds = mergedA.voiceCapsules.map { it.id }.toSet()
                    mergedA = mergedA.copy(voiceCapsules = mergedA.voiceCapsules + clonedB.voiceCapsules.filter { it.id !in existingVcIds })
                }
                if (mergedA.fatherId.isNullOrEmpty() && !clonedB.fatherId.isNullOrEmpty()) {
                    mergedA = mergedA.copy(fatherId = clonedB.fatherId, fatherRelationshipType = clonedB.fatherRelationshipType)
                }
                if (mergedA.motherId.isNullOrEmpty() && !clonedB.motherId.isNullOrEmpty()) {
                    mergedA = mergedA.copy(motherId = clonedB.motherId, motherRelationshipType = clonedB.motherRelationshipType)
                }
                if (mergedA.adoptiveFatherId.isNullOrEmpty() && !clonedB.adoptiveFatherId.isNullOrEmpty()) {
                    mergedA = mergedA.copy(adoptiveFatherId = clonedB.adoptiveFatherId)
                }
                if (mergedA.adoptiveMotherId.isNullOrEmpty() && !clonedB.adoptiveMotherId.isNullOrEmpty()) {
                    mergedA = mergedA.copy(adoptiveMotherId = clonedB.adoptiveMotherId)
                }

                // Merge marriageRecords cleanly
                clonedB.marriageRecords.forEach { rec ->
                    if (rec.spouseId != mergedA.id && mergedA.marriageRecordFor(rec.spouseId) == null) {
                        mergedA = mergedA.withUpdatedMarriageRecord(rec)
                    }
                }

                val combinedFormerSpouses = (mergedA.formerSpouseIds + clonedB.formerSpouseIds).distinct().toMutableList()
                if (mergedA.spouseId.isNullOrEmpty() && !clonedB.spouseId.isNullOrEmpty()) {
                    mergedA = mergedA.copy(spouseId = clonedB.spouseId, maritalStatus = clonedB.maritalStatus)
                } else if (!mergedA.spouseId.isNullOrEmpty() && !clonedB.spouseId.isNullOrEmpty() && mergedA.spouseId != clonedB.spouseId) {
                    val spouseAObj = clonedList.find { it.id == mergedA.spouseId }
                    val spouseBObj = clonedList.find { it.id == clonedB.spouseId }
                    val isSamePersonByName = spouseAObj != null && spouseBObj != null &&
                        spouseAObj.firstName.equals(spouseBObj.firstName, ignoreCase = true) &&
                        spouseAObj.lastName.equals(spouseBObj.lastName, ignoreCase = true)
                    if (!isSamePersonByName) {
                        if (spouseAObj != null && (!spouseAObj.isLiving || spouseAObj.deathDate.isNotBlank())) {
                            combinedFormerSpouses.add(mergedA.spouseId!!)
                            mergedA = mergedA.copy(spouseId = clonedB.spouseId, maritalStatus = clonedB.maritalStatus)
                        } else if (spouseBObj != null) {
                            combinedFormerSpouses.add(clonedB.spouseId!!)
                        }
                    }
                }
                mergedA = mergedA.copy(
                    formerSpouseIds = combinedFormerSpouses.filter { it.isNotBlank() && it != mergedA.spouseId }.distinct()
                )
                clonedList[idxA] = mergedA

                // Remove redundant duplicate node B
                clonedList.removeAt(idxB)
                bridgeDesc = "👥 Shared Ancestor: ${clonedA.firstName} ${clonedA.lastName}"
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
            remappedTreeBIds = finalMapB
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
