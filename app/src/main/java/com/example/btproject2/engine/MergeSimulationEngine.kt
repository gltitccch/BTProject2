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

        // 3. Apply the requested Bridge in memory
        when (config.mode) {
            MergeBridgeValidator.BridgeMode.SPOUSAL_UNION -> {
                var linkedA = clonedA.withLinkedSpouse(clonedB.id, "Married")
                if (linkedA.marriageRecordFor(clonedB.id) == null) {
                    linkedA = linkedA.withUpdatedMarriageRecord(MarriageRecord(spouseId = clonedB.id, status = "Married"))
                }
                var linkedB = clonedB.withLinkedSpouse(clonedA.id, "Married")
                if (linkedB.marriageRecordFor(clonedA.id) == null) {
                    linkedB = linkedB.withUpdatedMarriageRecord(MarriageRecord(spouseId = clonedA.id, status = "Married"))
                }
                clonedList[idxA] = linkedA
                clonedList[idxB] = linkedB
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
        val finalMapA = mapA.mapValues { (_, v) -> resolvePostDedup(v) }
        val finalMapB = mapB.mapValues { (_, v) ->
            val afterMerge = if (config.mode == MergeBridgeValidator.BridgeMode.SHARED_ANCESTOR && v == clonedB.id) clonedA.id else v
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
}
