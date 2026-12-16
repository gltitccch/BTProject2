package com.example.btproject2.firebase

import com.example.btproject2.models.ActivityRecord
import com.example.btproject2.models.AdminAuditLog
import com.example.btproject2.models.ArchivedMemberRecord
import com.example.btproject2.models.ClanMergeRequest
import com.example.btproject2.models.CustomTreeLayout
import com.example.btproject2.models.FamilyMoment
import com.example.btproject2.models.FamilyTree
import com.example.btproject2.models.MomentComment
import com.example.btproject2.models.MomentPhoto
import com.example.btproject2.models.InviteCodeRecord
import com.example.btproject2.models.MergeCollisionRecord
import com.example.btproject2.models.MergeRollbackSnapshot
import com.example.btproject2.models.NotificationRecord
import com.example.btproject2.models.OwnershipRecoveryTicket
import com.example.btproject2.models.SystemAnnouncement
import com.example.btproject2.models.Person
import com.example.btproject2.models.PrivacySettings
import com.example.btproject2.models.TreeMember
import com.example.btproject2.models.TreeSecurityLogEntry
import com.example.btproject2.models.UserProfile
import com.example.btproject2.models.UserOnboardingState
import com.example.btproject2.service.FamilyRelationshipService
import com.example.btproject2.service.FamilyRelationshipService.ParentRole
import com.example.btproject2.service.FamilyRelationshipService.ProposedRelationshipType
import com.example.btproject2.sync.CentralTreeSynchronizer
import com.example.btproject2.utils.PhilippineNameRules
import com.example.btproject2.utils.TreePreferences
import android.content.Context
import com.google.android.gms.tasks.Tasks
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.Source

class FirestoreHelper {

    class ConcurrentLinkConflictException(message: String) : IllegalStateException(message)

    private val db = FirebaseFirestore.getInstance()
    private val centralFamilyService = FamilyRelationshipService()

    private fun isSameTreeOrUnscoped(treeA: String?, treeB: String?): Boolean {
        val a = treeA.orEmpty().trim()
        val b = treeB.orEmpty().trim()
        return a.isEmpty() || b.isEmpty() || a == b
    }

    private fun commitBatchedWrites(
        writeActions: List<(com.google.firebase.firestore.WriteBatch) -> Unit>,
        chunkSize: Int = 400,
        onSuccess: () -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        if (writeActions.isEmpty()) {
            onSuccess()
            return
        }
        val commitTasks = writeActions.chunked(chunkSize).map { chunk ->
            val batch = db.batch()
            chunk.forEach { apply -> apply(batch) }
            batch.commit()
        }
        Tasks.whenAll(commitTasks)
            .addOnSuccessListener { onSuccess() }
            .addOnFailureListener { onFailure(it) }
    }

    private fun prunePersonFromCustomLayout(treeId: String, personId: String) {
        if (treeId.isBlank() || personId.isBlank()) return
        val matchesRemovedId: (String) -> Boolean = { key ->
            com.example.btproject2.engine.FamilyLinkValidator.isSameId(key, personId) ||
                key.split("_", "|", ":").any { part -> com.example.btproject2.engine.FamilyLinkValidator.isSameId(part, personId) }
        }
        val cached = inMemoryLayoutCache[treeId]
        if (cached != null) {
            val prunedNodes = cached.nodePositions.filterKeys { !matchesRemovedId(it) }
            val prunedBuses = cached.busOffsets.filterKeys { !matchesRemovedId(it) }
            if (prunedNodes.size != cached.nodePositions.size || prunedBuses.size != cached.busOffsets.size) {
                val updatedLayout = CustomTreeLayout.sanitize(
                    cached.copy(
                        nodePositions = prunedNodes,
                        busOffsets = prunedBuses,
                        updatedAt = System.currentTimeMillis()
                    )
                )
                inMemoryLayoutCache[treeId] = updatedLayout
                db.collection("trees").document(treeId)
                    .collection("layout_metadata").document("custom_layout")
                    .set(updatedLayout.toFirestoreMap())
            }
        } else {
            db.collection("trees").document(treeId)
                .collection("layout_metadata").document("custom_layout")
                .get()
                .addOnSuccessListener { doc ->
                    if (doc.exists()) {
                        val remote = CustomTreeLayout.fromFirestoreMap(treeId, doc.data)
                            ?: doc.toObject(CustomTreeLayout::class.java)?.let { CustomTreeLayout.sanitize(it) }
                            ?: return@addOnSuccessListener
                        val prunedNodes = remote.nodePositions.filterKeys { !matchesRemovedId(it) }
                        val prunedBuses = remote.busOffsets.filterKeys { !matchesRemovedId(it) }
                        if (prunedNodes.size != remote.nodePositions.size || prunedBuses.size != remote.busOffsets.size) {
                            val updatedLayout = CustomTreeLayout.sanitize(
                                remote.copy(
                                    nodePositions = prunedNodes,
                                    busOffsets = prunedBuses,
                                    updatedAt = System.currentTimeMillis()
                                )
                            )
                            inMemoryLayoutCache[treeId] = updatedLayout
                            doc.reference.set(updatedLayout.toFirestoreMap())
                        }
                    }
                }
        }
    }

    companion object {
        @Volatile
        private var inMemoryPersonsCache: List<Person>? = null

        private val inMemoryLayoutCache = mutableMapOf<String, CustomTreeLayout>()

        fun getCachedCustomLayout(treeId: String): CustomTreeLayout? {
            if (treeId.isBlank()) return null
            return inMemoryLayoutCache[treeId]
        }

        @Volatile
        var lastActiveMergeSnapshot: MergeRollbackSnapshot? = null

        fun getCachedPersons(treeId: String? = null): List<Person>? {
            val list = inMemoryPersonsCache ?: return null
            if (treeId == null) return list
            if (treeId.isEmpty()) return emptyList()
            return if (treeId == "default_tree") {
                list.filter { it.treeId.isEmpty() || it.treeId == "default_tree" }
            } else {
                list.filter { it.treeId == treeId }
            }
        }

        fun documentToPerson(doc: com.google.firebase.firestore.DocumentSnapshot): Person? {
            val p = doc.toObject(Person::class.java) ?: return null
            val data = doc.data ?: return p.copy(id = doc.id)

            // Robust parsing for vital status across all historical and current schema variations
            val isLivingVal: Boolean = when {
                data.containsKey("isLiving") -> {
                    val v = data["isLiving"]
                    if (v is Boolean) v else v?.toString()?.toBooleanStrictOrNull() ?: p.isLiving
                }
                data.containsKey("living") -> {
                    val v = data["living"]
                    if (v is Boolean) v else v?.toString()?.toBooleanStrictOrNull() ?: p.isLiving
                }
                data.containsKey("isDeceased") -> {
                    val v = data["isDeceased"]
                    val b = if (v is Boolean) v else v?.toString()?.toBooleanStrictOrNull() ?: false
                    !b
                }
                data.containsKey("living_status") -> {
                    val s = data["living_status"]?.toString()?.trim()?.lowercase()
                    s != "deceased"
                }
                else -> p.isLiving
            }

            val dDate = (data["deathDate"] as? String)?.takeIf { it.isNotBlank() }
                ?: (data["dateOfDeath"] as? String)?.takeIf { it.isNotBlank() }
                ?: p.deathDate

            val dPlace = (data["deathPlace"] as? String)?.takeIf { it.isNotBlank() }
                ?: (data["placeOfDeath"] as? String)?.takeIf { it.isNotBlank() }
                ?: p.deathPlace

            val conflict = (data["hasTimelineConflict"] as? Boolean) ?: p.hasTimelineConflict
            val verifiedConsangBirth = (data["isVerifiedConsanguineousBirth"] as? Boolean)
                ?: (data["verifiedConsanguineousBirth"] as? Boolean)
                ?: p.isVerifiedConsanguineousBirth
            val consangNote = (data["consanguineousParentageNote"] as? String) ?: p.consanguineousParentageNote
            val parsedBirthOrder = (data["birthOrder"] as? Number)?.toInt()?.takeIf { it > 0 }
                ?: p.birthOrder?.takeIf { it > 0 }
            val parsedBirthType = (data["birthType"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
                ?: p.birthType.trim().ifEmpty { "Single" }
            val parsedMultiBirthOrder = (data["multipleBirthOrder"] as? Number)?.toInt()?.takeIf { it > 0 }
                ?: p.multipleBirthOrder?.takeIf { it > 0 }
            val parsedTwinGroupId = (data["twinGroupId"] as? String)?.trim() ?: p.twinGroupId.trim()
            val parsedIdenticalTwin = (data["isIdenticalTwin"] as? Boolean)
                ?: (data["identicalTwin"] as? Boolean)
                ?: p.isIdenticalTwin
            val parsedBirthCertStatus = (data["birthCertVerificationStatus"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
                ?: p.birthCertVerificationStatus.trim().ifEmpty { "NONE" }
            val parsedBirthCertRegistryNo = (data["birthCertRegistryNo"] as? String)?.trim() ?: p.birthCertRegistryNo.trim()
            val parsedBirthCertSpellingNote = (data["birthCertSpellingNote"] as? String)?.trim() ?: p.birthCertSpellingNote.trim()
            val parsedBirthCertPhotoStored = (data["birthCertPhotoStored"] as? Boolean) ?: p.birthCertPhotoStored
            val parsedBirthCertCheckedAt = (data["birthCertCheckedAt"] as? Number)?.toLong() ?: p.birthCertCheckedAt
            val parsedMergedOriginTreeId = (data["mergedOriginTreeId"] as? String)?.trim() ?: p.mergedOriginTreeId.trim()
            val createdAtVal = (data["createdAt"] as? Number)?.toLong() ?: 0L
            val parsedFormerSpouses = ((data["formerSpouseIds"] as? List<*>)
                ?.mapNotNull { it?.toString()?.trim()?.takeIf { s -> s.isNotEmpty() } }
                ?: p.formerSpouseIds.mapNotNull { it.trim().takeIf { s -> s.isNotEmpty() } })
                .distinct()
            val parsedMaidenName = (data["maidenName"] as? String)?.trim() ?: p.maidenName.trim()
            val parsedMarriageRecords = (data["marriageRecords"] as? List<*>)
                ?.mapNotNull { raw ->
                    val map = raw as? Map<*, *> ?: return@mapNotNull null
                    val sId = map["spouseId"]?.toString()?.trim().orEmpty()
                    if (sId.isEmpty()) return@mapNotNull null
                    com.example.btproject2.models.MarriageRecord(
                        spouseId = sId,
                        startDate = map["startDate"]?.toString()?.trim().orEmpty(),
                        endDate = map["endDate"]?.toString()?.trim().orEmpty(),
                        status = map["status"]?.toString()?.trim()?.ifEmpty { "Active" } ?: "Active"
                    )
                }
                ?: p.marriageRecords

            val rawPerson = p.copy(
                id = doc.id.trim(),
                treeId = p.treeId.trim(),
                maidenName = parsedMaidenName,
                fatherId = p.fatherId?.trim()?.takeIf { it.isNotEmpty() },
                motherId = p.motherId?.trim()?.takeIf { it.isNotEmpty() },
                adoptiveFatherId = p.adoptiveFatherId?.trim()?.takeIf { it.isNotEmpty() },
                adoptiveMotherId = p.adoptiveMotherId?.trim()?.takeIf { it.isNotEmpty() },
                spouseId = p.spouseId?.trim()?.takeIf { it.isNotEmpty() },
                fatherRelationshipType = p.fatherRelationshipType.trim(),
                motherRelationshipType = p.motherRelationshipType.trim(),
                createdAt = createdAtVal,
                isLiving = isLivingVal,
                deathDate = if (isLivingVal) "" else dDate,
                deathPlace = if (isLivingVal) "" else dPlace,
                hasTimelineConflict = conflict,
                isVerifiedConsanguineousBirth = verifiedConsangBirth,
                consanguineousParentageNote = consangNote,
                formerSpouseIds = parsedFormerSpouses,
                marriageRecords = parsedMarriageRecords,
                birthOrder = parsedBirthOrder,
                birthType = parsedBirthType,
                multipleBirthOrder = parsedMultiBirthOrder,
                twinGroupId = parsedTwinGroupId,
                isIdenticalTwin = parsedIdenticalTwin,
                birthCertVerificationStatus = parsedBirthCertStatus,
                birthCertRegistryNo = parsedBirthCertRegistryNo,
                birthCertSpellingNote = parsedBirthCertSpellingNote,
                birthCertPhotoStored = parsedBirthCertPhotoStored,
                birthCertCheckedAt = parsedBirthCertCheckedAt,
                mergedOriginTreeId = parsedMergedOriginTreeId
            )
            return com.example.btproject2.utils.KinTraceCryptoEngine.decryptPersonFromCloud(rawPerson)
        }

        fun setCachedPersons(
            persons: List<Person>,
            authoritativeTreeId: String? = null,
            isAuthoritativeServerSnapshot: Boolean = false
        ) {
            val currentMap = inMemoryPersonsCache.orEmpty().associateBy { it.id.trim().lowercase() }
            val serverIds = persons.map { it.id.trim().lowercase() }.toSet()
            val nowMs = System.currentTimeMillis()
            val mergedServer = persons.map { serverPerson ->
                val cached = currentMap[serverPerson.id.trim().lowercase()]
                if (cached != null) {
                    // Strict Newest-Wins Cache Guard:
                    // If local cache holds a strictly newer committed mutation (higher updatedAt) than an
                    // older in-flight server snapshot, NEVER let the stale server reply overwrite newer links,
                    // restore unlinked nulls, or rewind updatedAt.
                    val cachedIsStrictlyNewer = cached.updatedAt > 0L && (
                        (serverPerson.updatedAt > 0L && cached.updatedAt > serverPerson.updatedAt) ||
                        (serverPerson.updatedAt == 0L && (nowMs - cached.updatedAt) in 0L..15_000L)
                    )
                    if (cachedIsStrictlyNewer) {
                        return@map cached
                    }

                    val serverIsAuthoritative = isAuthoritativeServerSnapshot &&
                        (serverPerson.updatedAt >= cached.updatedAt || cached.updatedAt == 0L)
                    val isLivingEffective = if (cached.updatedAt > serverPerson.updatedAt && cached.updatedAt > 0) cached.isLiving else serverPerson.isLiving
                    val dDateEffective = if (!isLivingEffective) {
                        if (serverPerson.deathDate.isNotEmpty() && cached.updatedAt <= serverPerson.updatedAt) serverPerson.deathDate else cached.deathDate.ifEmpty { serverPerson.deathDate }
                    } else ""
                    val dPlaceEffective = if (!isLivingEffective) {
                        if (serverPerson.deathPlace.isNotEmpty() && cached.updatedAt <= serverPerson.updatedAt) serverPerson.deathPlace else cached.deathPlace.ifEmpty { serverPerson.deathPlace }
                    } else ""

                    serverPerson.copy(
                        isLiving = isLivingEffective,
                        deathDate = dDateEffective,
                        deathPlace = dPlaceEffective,
                        maidenName = if (!serverIsAuthoritative && cached.maidenName.isNotEmpty() && serverPerson.maidenName.isEmpty()) cached.maidenName else serverPerson.maidenName,
                        spouseId = if (!serverIsAuthoritative && !cached.spouseId.isNullOrEmpty() && serverPerson.spouseId.isNullOrEmpty()) cached.spouseId else serverPerson.spouseId,
                        formerSpouseIds = if (!serverIsAuthoritative && cached.formerSpouseIds.isNotEmpty() && serverPerson.formerSpouseIds.isEmpty()) cached.formerSpouseIds else serverPerson.formerSpouseIds,
                        marriageRecords = if (!serverIsAuthoritative && cached.marriageRecords.isNotEmpty() && serverPerson.marriageRecords.isEmpty()) cached.marriageRecords else serverPerson.marriageRecords,
                        maritalStatus = if (!serverIsAuthoritative && (cached.maritalStatus == "Married" || !cached.spouseId.isNullOrEmpty()) && (serverPerson.maritalStatus.isEmpty() || serverPerson.maritalStatus == "Single")) "Married" else serverPerson.maritalStatus,
                        marriageDate = if (!serverIsAuthoritative && cached.marriageDate.isNotEmpty() && serverPerson.marriageDate.isEmpty()) cached.marriageDate else serverPerson.marriageDate,
                        fatherId = if (!serverIsAuthoritative && !cached.fatherId.isNullOrEmpty() && serverPerson.fatherId.isNullOrEmpty()) cached.fatherId else serverPerson.fatherId,
                        motherId = if (!serverIsAuthoritative && !cached.motherId.isNullOrEmpty() && serverPerson.motherId.isNullOrEmpty()) cached.motherId else serverPerson.motherId,
                        adoptiveFatherId = if (!serverIsAuthoritative && !cached.adoptiveFatherId.isNullOrEmpty() && serverPerson.adoptiveFatherId.isNullOrEmpty()) cached.adoptiveFatherId else serverPerson.adoptiveFatherId,
                        adoptiveMotherId = if (!serverIsAuthoritative && !cached.adoptiveMotherId.isNullOrEmpty() && serverPerson.adoptiveMotherId.isNullOrEmpty()) cached.adoptiveMotherId else serverPerson.adoptiveMotherId,
                        updatedAt = maxOf(serverPerson.updatedAt, cached.updatedAt)
                    )
                } else {
                    serverPerson
                }
            }
            val pendingLocal = inMemoryPersonsCache.orEmpty().filter { local ->
                val idKey = local.id.trim().lowercase()
                if (idKey in serverIds) return@filter false
                if (!isAuthoritativeServerSnapshot) return@filter true
                // When snapshot is authoritative for a specific tree, evict missing records from that tree (zombie deletion fix),
                // while preserving cached records from other trees.
                when {
                    authoritativeTreeId == null -> false
                    authoritativeTreeId == "default_tree" -> !(local.treeId.isEmpty() || local.treeId == "default_tree")
                    authoritativeTreeId.isNotBlank() -> local.treeId != authoritativeTreeId
                    else -> true
                }
            }
            val combined = (mergedServer + pendingLocal).distinctBy { it.id.trim().lowercase() }

            // Reciprocal spouse normalization across all persons (tree-scoped, preserving formerSpouseIds)
            val byId = combined.associateBy { it.id.trim().lowercase() }.toMutableMap()
            combined.forEach { p ->
                val sId = p.spouseId?.trim()?.lowercase()
                if (!sId.isNullOrEmpty()) {
                    val partner = byId[sId]
                    if (partner != null && (partner.treeId.isEmpty() || p.treeId.isEmpty() || partner.treeId == p.treeId)) {
                        var updatedPartner = partner
                        var partnerChanged = false
                        val pIsDeceased = !p.isLiving || p.deathDate.isNotBlank()
                        // Only update partner if partner does NOT already list p in spouseId OR formerSpouseIds
                        if (!partner.hasSpouseId(p.id)) {
                            if (pIsDeceased && !updatedPartner.spouseId.isNullOrBlank()) {
                                updatedPartner = updatedPartner.withAddedFormerSpouse(p.id)
                            } else {
                                val targetStatus = if (pIsDeceased && updatedPartner.isLiving) "Widowed" else updatedPartner.maritalStatus.ifEmpty { "Married" }
                                updatedPartner = updatedPartner.withLinkedSpouse(p.id, targetStatus)
                            }
                            partnerChanged = true
                        }
                        val preservedStatuses = setOf("married", "widowed", "separated", "annulled", "divorced")
                        if (com.example.btproject2.engine.FamilyLinkValidator.isSameId(updatedPartner.spouseId, p.id) &&
                            updatedPartner.maritalStatus.trim().lowercase() !in preservedStatuses &&
                            !pIsDeceased
                        ) {
                            updatedPartner = updatedPartner.copy(maritalStatus = "Married")
                            partnerChanged = true
                        }
                        if (p.marriageDate.isNotEmpty() && updatedPartner.marriageDate.isEmpty() &&
                            com.example.btproject2.engine.FamilyLinkValidator.isSameId(updatedPartner.spouseId, p.id)
                        ) {
                            updatedPartner = updatedPartner.copy(marriageDate = p.marriageDate)
                            partnerChanged = true
                        }
                        if (partnerChanged) {
                            byId[sId] = updatedPartner
                        }
                    }
                }
            }

            combined.forEach { p ->
                val pId = p.id.trim().lowercase()
                val partnerPointingToMe = byId.values.find {
                    (it.treeId.isEmpty() || p.treeId.isEmpty() || it.treeId == p.treeId) &&
                    com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.spouseId, p.id)
                }
                if (partnerPointingToMe != null) {
                    val current = byId[pId] ?: p
                    val partnerDeceased = !partnerPointingToMe.isLiving || partnerPointingToMe.deathDate.isNotBlank()
                    val preservedStatuses = setOf("married", "widowed", "separated", "annulled", "divorced")
                    if (!current.hasSpouseId(partnerPointingToMe.id)) {
                        val mDate = if (current.marriageDate.isNotEmpty()) current.marriageDate else partnerPointingToMe.marriageDate
                        if (partnerDeceased && !current.spouseId.isNullOrBlank()) {
                            byId[pId] = current.withAddedFormerSpouse(partnerPointingToMe.id)
                        } else {
                            val targetStatus = if (partnerDeceased && current.isLiving) "Widowed" else if (current.maritalStatus.trim().lowercase() in preservedStatuses) current.maritalStatus else "Married"
                            byId[pId] = current.withLinkedSpouse(partnerPointingToMe.id, targetStatus).copy(marriageDate = mDate)
                        }
                    } else if (com.example.btproject2.engine.FamilyLinkValidator.isSameId(current.spouseId, partnerPointingToMe.id) &&
                        current.maritalStatus.trim().lowercase() !in preservedStatuses &&
                        !partnerDeceased
                    ) {
                        val mDate = if (current.marriageDate.isNotEmpty()) current.marriageDate else partnerPointingToMe.marriageDate
                        byId[pId] = current.copy(maritalStatus = "Married", marriageDate = mDate)
                    }
                }
            }

            inMemoryPersonsCache = sanitizeTreeRecords(byId.values.toList())
        }

        fun sanitizeTreeRecords(persons: List<Person>): List<Person> {
            if (persons.isEmpty()) return persons
            val byId = persons.associateBy { it.id.trim().lowercase() }.toMutableMap()
            val dirtyIds = mutableSetOf<String>()

            // Universal Kinship & Structural Integrity Rule Enforcement across all persons in tree:
            // Disconnect any prohibited co-parenting or direct grandparent-as-parent links
            byId.values.toList().forEach { p ->
                val fId = p.fatherId?.trim()
                val mId = p.motherId?.trim()
                var fixedP = p
                var changed = false

                // Restore historical passing dates for seeded Malone/Vance clan elders if wiped by a prior quick vital-status toggle
                if (!fixedP.isLiving && fixedP.deathDate.isBlank()) {
                    val fullName = "${fixedP.firstName.trim()} ${fixedP.lastName.trim()}".lowercase()
                    val restoredDeathDateAndPlace = when {
                        fullName == "arthur malone" && fixedP.birthDate.startsWith("1935") ->
                            "2015-08-19" to fixedP.birthPlace.ifBlank { "Chicago, Illinois" }
                        fullName == "grace vance" && fixedP.birthDate.startsWith("1963") ->
                            "2021-05-14" to fixedP.birthPlace
                        fullName == "mark gallagher" && fixedP.birthDate.startsWith("1961") ->
                            "2018-11-03" to fixedP.birthPlace
                        else -> null
                    }
                    if (restoredDeathDateAndPlace != null) {
                        fixedP = fixedP.copy(
                            deathDate = restoredDeathDateAndPlace.first,
                            deathPlace = fixedP.deathPlace.ifBlank { restoredDeathDateAndPlace.second }
                        )
                        changed = true
                    }
                }

                val father = if (!fId.isNullOrBlank()) byId[fId.lowercase()]?.takeIf { it.treeId.isEmpty() || p.treeId.isEmpty() || it.treeId == p.treeId } else null
                val mother = if (!mId.isNullOrBlank()) byId[mId.lowercase()]?.takeIf { it.treeId.isEmpty() || p.treeId.isEmpty() || it.treeId == p.treeId } else null

                // Check biological co-parents validity (never strip valid relative adoptions where either parent link is Adoptive/Step)
                val bothParentsBiological = com.example.btproject2.engine.BloodlineStateEngine.isBiologicalEdge(fixedP.fatherRelationshipType) &&
                    com.example.btproject2.engine.BloodlineStateEngine.isBiologicalEdge(fixedP.motherRelationshipType)
                if (father != null && mother != null) {
                    val isSameParent = com.example.btproject2.engine.FamilyLinkValidator.isSameId(father.id, mother.id)
                    val isParentChild = com.example.btproject2.engine.FamilyLinkValidator.isSameId(father.id, mother.fatherId) ||
                            com.example.btproject2.engine.FamilyLinkValidator.isSameId(father.id, mother.motherId) ||
                            com.example.btproject2.engine.FamilyLinkValidator.isSameId(mother.id, father.fatherId) ||
                            com.example.btproject2.engine.FamilyLinkValidator.isSameId(mother.id, father.motherId)
                    val isMotherAncestorOfFather = com.example.btproject2.engine.FamilyLinkValidator.isAncestorOf(mother.id, father.id, byId) ||
                            com.example.btproject2.engine.FamilyLinkValidator.isSameId(mother.id, father.motherId)
                    val isFatherAncestorOfMother = com.example.btproject2.engine.FamilyLinkValidator.isAncestorOf(father.id, mother.id, byId) ||
                            com.example.btproject2.engine.FamilyLinkValidator.isSameId(father.id, mother.fatherId)

                    if (isSameParent || (bothParentsBiological && !fixedP.isVerifiedConsanguineousBirth && (isParentChild || isMotherAncestorOfFather || isFatherAncestorOfMother))) {
                        if (isMotherAncestorOfFather) {
                            fixedP = fixedP.copy(motherId = null, motherRelationshipType = "")
                            changed = true
                        } else if (isFatherAncestorOfMother) {
                            fixedP = fixedP.copy(fatherId = null, fatherRelationshipType = "")
                            changed = true
                        } else {
                            fixedP = fixedP.copy(fatherId = null, fatherRelationshipType = "")
                            changed = true
                        }
                    }
                }

                // Sanitize dual adoptive slots: clear self-links, cross-slot duplicates, and combined cycles (never wipe valid relative adoptions)
                val afId = fixedP.adoptiveFatherId?.trim()?.takeIf { it.isNotEmpty() }
                if (afId != null) {
                    val af = byId[afId.lowercase()]?.takeIf { it.treeId.isEmpty() || fixedP.treeId.isEmpty() || it.treeId == fixedP.treeId }
                    if (af != null) {
                        val isSelf = com.example.btproject2.engine.FamilyLinkValidator.isSameId(af.id, fixedP.id)
                        val isDupBirth = com.example.btproject2.engine.FamilyLinkValidator.isSameId(af.id, fixedP.fatherId) ||
                            com.example.btproject2.engine.FamilyLinkValidator.isSameId(af.id, fixedP.motherId)
                        val isCycle = com.example.btproject2.engine.FamilyLinkValidator.isAncestorInCombinedGraph(fixedP.id, af.id, byId)
                        if (isSelf || isDupBirth || isCycle) {
                            fixedP = fixedP.copy(adoptiveFatherId = null)
                            changed = true
                        }
                    }
                }
                val amId = fixedP.adoptiveMotherId?.trim()?.takeIf { it.isNotEmpty() }
                if (amId != null) {
                    val am = byId[amId.lowercase()]?.takeIf { it.treeId.isEmpty() || fixedP.treeId.isEmpty() || it.treeId == fixedP.treeId }
                    if (am != null) {
                        val isSelf = com.example.btproject2.engine.FamilyLinkValidator.isSameId(am.id, fixedP.id)
                        val isDupSlot = com.example.btproject2.engine.FamilyLinkValidator.isSameId(am.id, fixedP.fatherId) ||
                            com.example.btproject2.engine.FamilyLinkValidator.isSameId(am.id, fixedP.motherId) ||
                            com.example.btproject2.engine.FamilyLinkValidator.isSameId(am.id, fixedP.adoptiveFatherId)
                        val isCycle = com.example.btproject2.engine.FamilyLinkValidator.isAncestorInCombinedGraph(fixedP.id, am.id, byId)
                        if (isSelf || isDupSlot || isCycle) {
                            fixedP = fixedP.copy(adoptiveMotherId = null)
                            changed = true
                        }
                    }
                }

                // Check grandparent-as-parent / circular ancestor violation
                if (fixedP.motherId != null) {
                    val m = byId[fixedP.motherId!!.trim().lowercase()]?.takeIf { it.treeId.isEmpty() || fixedP.treeId.isEmpty() || it.treeId == fixedP.treeId }
                    if (m != null) {
                        val isSelf = com.example.btproject2.engine.FamilyLinkValidator.isSameId(m.id, fixedP.id)
                        val isCycle = com.example.btproject2.engine.FamilyLinkValidator.isAncestorOf(fixedP.id, m.id, byId)
                        if (isSelf || isCycle) {
                            fixedP = fixedP.copy(motherId = null, motherRelationshipType = "")
                            changed = true
                        }
                    }
                }
                if (fixedP.fatherId != null) {
                    val f = byId[fixedP.fatherId!!.trim().lowercase()]?.takeIf { it.treeId.isEmpty() || fixedP.treeId.isEmpty() || it.treeId == fixedP.treeId }
                    if (f != null) {
                        val isSelf = com.example.btproject2.engine.FamilyLinkValidator.isSameId(f.id, fixedP.id)
                        val isCycle = com.example.btproject2.engine.FamilyLinkValidator.isAncestorOf(fixedP.id, f.id, byId)
                        if (isSelf || isCycle) {
                            fixedP = fixedP.copy(fatherId = null, fatherRelationshipType = "")
                            changed = true
                        }
                    }
                }

                if (changed) {
                    byId[p.id.trim().lowercase()] = fixedP
                }
            }

                // Read-path sanitizer is strictly in-memory; persistent repairs belong in TreeAudit / explicit repair actions.
                return byId.values.toList()
            }

            private val sanitizedRecordSignatures = java.util.Collections.synchronizedSet(mutableSetOf<String>())
            private val rememberedPassingDetails = java.util.concurrent.ConcurrentHashMap<String, Pair<String, String>>()

            fun rememberPassingDetails(personId: String, deathDate: String, deathPlace: String) {
                if (personId.isNotBlank() && (deathDate.isNotBlank() || deathPlace.isNotBlank())) {
                    rememberedPassingDetails[personId.trim().lowercase()] = deathDate.trim() to deathPlace.trim()
                }
            }

            fun getRememberedPassingDetails(personId: String): Pair<String, String>? {
                return rememberedPassingDetails[personId.trim().lowercase()]
            }

            private val linkMutationLock = Any()
            private val linkMutationQueue = ArrayDeque<(done: () -> Unit) -> Unit>()
            private var isLinkMutationRunning = false

            /**
             * Runs relationship link/unlink mutations strictly one-by-one in FIFO tap order so rapid
             * repeated linking & unlinking never races concurrent Firestore transactions out of order.
             */
            fun enqueueLinkMutation(task: (done: () -> Unit) -> Unit) {
                val shouldStart = synchronized(linkMutationLock) {
                    linkMutationQueue.addLast(task)
                    if (!isLinkMutationRunning) {
                        isLinkMutationRunning = true
                        true
                    } else {
                        false
                    }
                }
                if (shouldStart) {
                    drainNextLinkMutation()
                }
            }

            private fun drainNextLinkMutation() {
                val next = synchronized(linkMutationLock) {
                    if (linkMutationQueue.isEmpty()) {
                        isLinkMutationRunning = false
                        null
                    } else {
                        linkMutationQueue.removeFirst()
                    }
                } ?: return

                val completed = java.util.concurrent.atomic.AtomicBoolean(false)
                val finish: () -> Unit = {
                    if (completed.compareAndSet(false, true)) {
                        drainNextLinkMutation()
                    }
                }
                try {
                    next(finish)
                } catch (_: Throwable) {
                    finish()
                }
            }

            fun invalidateCache() {
                inMemoryPersonsCache = null
            }

        fun updatePersonInCache(updated: Person, allowBlankOverwrite: Boolean = false) {
            val current = inMemoryPersonsCache.orEmpty()
            var found = false
            val isFullProfileUpdate = allowBlankOverwrite ||
                updated.updatedAt > 0L ||
                (updated.firstName.isNotEmpty() && updated.lastName.isNotEmpty())
            inMemoryPersonsCache = current.map { existing ->
                if (com.example.btproject2.engine.FamilyLinkValidator.isSameId(existing.id, updated.id)) {
                    found = true
                    existing.copy(
                        firstName = if (updated.firstName.isNotEmpty()) updated.firstName else existing.firstName,
                        middleName = if (isFullProfileUpdate || updated.middleName.isNotEmpty()) updated.middleName else existing.middleName,
                        lastName = if (updated.lastName.isNotEmpty()) updated.lastName else existing.lastName,
                        maidenName = if (isFullProfileUpdate || updated.maidenName.isNotEmpty()) updated.maidenName else existing.maidenName,
                        suffix = if (isFullProfileUpdate || updated.suffix.isNotEmpty()) updated.suffix else existing.suffix,
                        gender = if (updated.gender.isNotEmpty()) updated.gender else existing.gender,
                        birthDate = if (isFullProfileUpdate || updated.birthDate.isNotEmpty()) updated.birthDate else existing.birthDate,
                        birthPlace = if (isFullProfileUpdate || updated.birthPlace.isNotEmpty()) updated.birthPlace else existing.birthPlace,
                        deathDate = if (updated.isLiving) "" else if (isFullProfileUpdate || updated.deathDate.isNotEmpty()) updated.deathDate else existing.deathDate,
                        deathPlace = if (updated.isLiving) "" else if (isFullProfileUpdate || updated.deathPlace.isNotEmpty()) updated.deathPlace else existing.deathPlace,
                        isLiving = updated.isLiving,
                        isPrivate = if (isFullProfileUpdate) updated.isPrivate else existing.isPrivate,
                        spouseId = if (updated.spouseId != null || updated.firstName.isNotEmpty() || updated.maritalStatus == "Single") updated.spouseId else existing.spouseId,
                        formerSpouseIds = if (isFullProfileUpdate || updated.formerSpouseIds.isNotEmpty() || (updated.spouseId == null && updated.maritalStatus.equals("Single", ignoreCase = true))) updated.formerSpouseIds else existing.formerSpouseIds,
                        marriageRecords = if (isFullProfileUpdate || updated.marriageRecords.isNotEmpty() || (updated.spouseId == null && updated.maritalStatus.equals("Single", ignoreCase = true))) updated.marriageRecords else existing.marriageRecords,
                        maritalStatus = if (updated.maritalStatus.isNotEmpty()) updated.maritalStatus else existing.maritalStatus,
                        marriageDate = if (isFullProfileUpdate || updated.marriageDate.isNotEmpty() || (updated.spouseId == null && updated.maritalStatus.equals("Single", ignoreCase = true))) updated.marriageDate else existing.marriageDate,
                        fatherId = if (updated.fatherId != null || updated.firstName.isNotEmpty()) updated.fatherId else existing.fatherId,
                        fatherRelationshipType = if (updated.fatherRelationshipType.isNotEmpty()) updated.fatherRelationshipType else existing.fatherRelationshipType,
                        motherId = if (updated.motherId != null || updated.firstName.isNotEmpty()) updated.motherId else existing.motherId,
                        motherRelationshipType = if (updated.motherRelationshipType.isNotEmpty()) updated.motherRelationshipType else existing.motherRelationshipType,
                        adoptiveFatherId = if (isFullProfileUpdate || updated.adoptiveFatherId != null) updated.adoptiveFatherId else existing.adoptiveFatherId,
                        adoptiveMotherId = if (isFullProfileUpdate || updated.adoptiveMotherId != null) updated.adoptiveMotherId else existing.adoptiveMotherId,
                        photoUri = if (isFullProfileUpdate || updated.photoUri.isNotEmpty()) updated.photoUri else existing.photoUri,
                        photoBase64 = if (isFullProfileUpdate || updated.photoBase64.isNotEmpty()) updated.photoBase64 else existing.photoBase64,
                        biography = if (isFullProfileUpdate || updated.biography.isNotEmpty()) updated.biography else existing.biography,
                        treeId = if (updated.treeId.isNotEmpty()) updated.treeId else existing.treeId,
                        documents = if (isFullProfileUpdate || updated.documents.isNotEmpty()) updated.documents else existing.documents,
                        updatedAt = if (updated.updatedAt > 0L) updated.updatedAt else existing.updatedAt,
                        hasTimelineConflict = updated.hasTimelineConflict,
                        lineageRole = if (isFullProfileUpdate || updated.lineageRole.isNotEmpty()) updated.lineageRole else existing.lineageRole,
                        voiceCapsules = if (isFullProfileUpdate || updated.voiceCapsules.isNotEmpty()) updated.voiceCapsules else existing.voiceCapsules,
                        isVerifiedConsanguineousBirth = if (isFullProfileUpdate) updated.isVerifiedConsanguineousBirth else (updated.isVerifiedConsanguineousBirth || existing.isVerifiedConsanguineousBirth),
                        consanguineousParentageNote = if (isFullProfileUpdate || updated.consanguineousParentageNote.isNotEmpty()) updated.consanguineousParentageNote else existing.consanguineousParentageNote,
                        birthOrder = if (isFullProfileUpdate || updated.birthOrder != null) updated.birthOrder else existing.birthOrder,
                        birthType = if (isFullProfileUpdate || (updated.birthType.isNotBlank() && !updated.birthType.equals("Single", ignoreCase = true))) updated.birthType.ifBlank { "Single" } else existing.birthType.ifBlank { "Single" },
                        multipleBirthOrder = if (isFullProfileUpdate || updated.multipleBirthOrder != null) updated.multipleBirthOrder else existing.multipleBirthOrder,
                        twinGroupId = if (isFullProfileUpdate || updated.twinGroupId.isNotEmpty()) updated.twinGroupId else existing.twinGroupId,
                        isIdenticalTwin = if (isFullProfileUpdate) updated.isIdenticalTwin else (updated.isIdenticalTwin || existing.isIdenticalTwin),
                        birthCertVerificationStatus = if (isFullProfileUpdate || !updated.birthCertVerificationStatus.equals("NONE", ignoreCase = true)) updated.birthCertVerificationStatus.ifBlank { "NONE" } else existing.birthCertVerificationStatus.ifBlank { "NONE" },
                        birthCertRegistryNo = if (isFullProfileUpdate || updated.birthCertRegistryNo.isNotEmpty()) updated.birthCertRegistryNo else existing.birthCertRegistryNo,
                        birthCertSpellingNote = if (isFullProfileUpdate || updated.birthCertSpellingNote.isNotEmpty()) updated.birthCertSpellingNote else existing.birthCertSpellingNote,
                        birthCertPhotoStored = if (isFullProfileUpdate) updated.birthCertPhotoStored else (updated.birthCertPhotoStored || existing.birthCertPhotoStored),
                        birthCertCheckedAt = if (updated.birthCertCheckedAt > 0L) updated.birthCertCheckedAt else existing.birthCertCheckedAt,
                        mergedOriginTreeId = updated.mergedOriginTreeId.ifBlank { existing.mergedOriginTreeId }
                    )
                } else existing
            }
            if (!found) {
                inMemoryPersonsCache = (inMemoryPersonsCache.orEmpty() + updated)
            }
        }

        fun removePersonFromCache(personId: String) {
            inMemoryPersonsCache = inMemoryPersonsCache?.filter { 
                !com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.id, personId) 
            }
        }

        fun addPersonToCache(person: Person) {
            val current = inMemoryPersonsCache.orEmpty()
            inMemoryPersonsCache = (current.filter { 
                !com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.id, person.id) 
            } + person)
        }

        fun clearCache() {
            inMemoryPersonsCache = null
            inMemoryLayoutCache.clear()
            lastActiveMergeSnapshot = null
            sanitizedRecordSignatures.clear()
            rememberedPassingDetails.clear()
        }

        /**
         * Updates [inMemoryPersonsCache] after [mergePersons] succeeds:
         * evicts [deletedPersonId], updates [mergedPerson], reparents [affectedChildren],
         * re-links spouse, and broadcasts synchronizer events.
         */
        fun applyMergePersonsToCache(
            mergedPerson: Person,
            deletedPersonId: String,
            affectedChildren: List<Person>
        ) {
            removePersonFromCache(deletedPersonId)
            updatePersonInCache(mergedPerson, allowBlankOverwrite = true)

            inMemoryPersonsCache = inMemoryPersonsCache?.map { existing ->
                var updated = existing
                if (com.example.btproject2.engine.FamilyLinkValidator.isSameId(existing.fatherId, deletedPersonId)) {
                    updated = updated.copy(fatherId = mergedPerson.id)
                }
                if (com.example.btproject2.engine.FamilyLinkValidator.isSameId(existing.motherId, deletedPersonId)) {
                    updated = updated.copy(motherId = mergedPerson.id)
                }
                if (com.example.btproject2.engine.FamilyLinkValidator.isSameId(existing.adoptiveFatherId, deletedPersonId)) {
                    updated = updated.copy(adoptiveFatherId = mergedPerson.id)
                }
                if (com.example.btproject2.engine.FamilyLinkValidator.isSameId(existing.adoptiveMotherId, deletedPersonId)) {
                    updated = updated.copy(adoptiveMotherId = mergedPerson.id)
                }
                if (com.example.btproject2.engine.FamilyLinkValidator.isSameId(existing.spouseId, deletedPersonId) ||
                    (!mergedPerson.spouseId.isNullOrBlank() && com.example.btproject2.engine.FamilyLinkValidator.isSameId(existing.id, mergedPerson.spouseId))
                ) {
                    updated = updated.copy(spouseId = mergedPerson.id, maritalStatus = "Married")
                }
                updated
            }

            affectedChildren.forEach { child ->
                val newFather = if (com.example.btproject2.engine.FamilyLinkValidator.isSameId(child.fatherId, deletedPersonId)) mergedPerson.id else child.fatherId
                val newMother = if (com.example.btproject2.engine.FamilyLinkValidator.isSameId(child.motherId, deletedPersonId)) mergedPerson.id else child.motherId
                val newAdoptFather = if (com.example.btproject2.engine.FamilyLinkValidator.isSameId(child.adoptiveFatherId, deletedPersonId)) mergedPerson.id else child.adoptiveFatherId
                val newAdoptMother = if (com.example.btproject2.engine.FamilyLinkValidator.isSameId(child.adoptiveMotherId, deletedPersonId)) mergedPerson.id else child.adoptiveMotherId
                updatePersonInCache(child.copy(fatherId = newFather, motherId = newMother, adoptiveFatherId = newAdoptFather, adoptiveMotherId = newAdoptMother))
            }

            CentralTreeSynchronizer.getInstance().notifyMemberDeleted(
                deletedPersonId = deletedPersonId,
                treeId = mergedPerson.treeId,
                affectedRelatives = affectedChildren.map { it.id }.toSet(),
                sourceScreen = "mergePersons"
            )
            CentralTreeSynchronizer.getInstance().notifyProfileEdited(
                updatedPerson = mergedPerson,
                sourceScreen = "mergePersons"
            )
        }

        /**
         * Captures a complete [ArchivedMemberRecord] snapshot including all children that had
         * [person] as father or mother and any reciprocal spouse link BEFORE references are cleared.
         */
        fun buildArchivedMemberSnapshot(
            person: Person,
            treeMembers: List<Person>,
            treeName: String = "Family Tree",
            deletedBy: String = "user",
            deletedByName: String = "Editor"
        ): ArchivedMemberRecord {
            val fatherChildIds = treeMembers
                .filter { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.fatherId, person.id) }
                .map { it.id }
            val motherChildIds = treeMembers
                .filter { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.motherId, person.id) }
                .map { it.id }
            val adoptFatherChildIds = treeMembers
                .filter { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.adoptiveFatherId, person.id) }
                .map { it.id }
            val adoptMotherChildIds = treeMembers
                .filter { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.adoptiveMotherId, person.id) }
                .map { it.id }
            val reciprocalSpouseId = person.spouseId?.takeIf { it.isNotBlank() }
                ?: treeMembers.firstOrNull { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.spouseId, person.id) }?.id

            return ArchivedMemberRecord(
                id = person.id,
                treeId = person.treeId,
                treeName = treeName,
                person = person,
                deletedBy = deletedBy,
                deletedByName = deletedByName,
                deletedAt = System.currentTimeMillis(),
                originalFatherId = person.fatherId,
                originalMotherId = person.motherId,
                originalSpouseId = reciprocalSpouseId,
                originalFormerSpouseIds = person.formerSpouseIds,
                formerFatherChildIds = fatherChildIds,
                formerMotherChildIds = motherChildIds,
                isRestored = false,
                originalAdoptiveFatherId = person.adoptiveFatherId,
                originalAdoptiveMotherId = person.adoptiveMotherId,
                formerAdoptiveFatherChildIds = adoptFatherChildIds,
                formerAdoptiveMotherChildIds = adoptMotherChildIds
            )
        }

        /**
         * Restores [archive] into [inMemoryPersonsCache] and re-links its former children
         * (`fatherId`/`motherId`) and former spouse (`spouseId`/`formerSpouseIds`/`maritalStatus`).
         */
        fun applyRestoreArchivedMemberToCache(archive: ArchivedMemberRecord): Person {
            val restoredFormerSpouses = archive.originalFormerSpouseIds.ifEmpty { archive.person.formerSpouseIds }
            val personToRestore = archive.person.copy(
                id = archive.id.ifBlank { archive.person.id },
                treeId = archive.treeId.ifBlank { archive.person.treeId },
                fatherId = archive.originalFatherId,
                motherId = archive.originalMotherId,
                adoptiveFatherId = archive.originalAdoptiveFatherId ?: archive.person.adoptiveFatherId,
                adoptiveMotherId = archive.originalAdoptiveMotherId ?: archive.person.adoptiveMotherId,
                spouseId = archive.originalSpouseId,
                formerSpouseIds = restoredFormerSpouses,
                maritalStatus = if (!archive.originalSpouseId.isNullOrBlank()) "Married" else archive.person.maritalStatus,
                updatedAt = System.currentTimeMillis()
            )
            val fatherSet = archive.formerFatherChildIds.map { it.trim().lowercase() }.toSet()
            val motherSet = archive.formerMotherChildIds.map { it.trim().lowercase() }.toSet()
            val adoptFatherSet = archive.formerAdoptiveFatherChildIds.map { it.trim().lowercase() }.toSet()
            val adoptMotherSet = archive.formerAdoptiveMotherChildIds.map { it.trim().lowercase() }.toSet()
            val spouseKey = archive.originalSpouseId?.trim()?.lowercase()
            val formerSpouseKeys = restoredFormerSpouses.map { it.trim().lowercase() }.toSet()

            val updatedCache = (inMemoryPersonsCache ?: emptyList())
                .filterNot { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.id, personToRestore.id) }
                .map { member ->
                    val key = member.id.trim().lowercase()
                    var m = member
                    if (key in fatherSet) {
                        m = m.copy(fatherId = personToRestore.id)
                    }
                    if (key in motherSet) {
                        m = m.copy(motherId = personToRestore.id)
                    }
                    if (key in adoptFatherSet) {
                        m = m.copy(adoptiveFatherId = personToRestore.id)
                    }
                    if (key in adoptMotherSet) {
                        m = m.copy(adoptiveMotherId = personToRestore.id)
                    }
                    if (!spouseKey.isNullOrEmpty() && key == spouseKey) {
                        if (!m.spouseId.isNullOrBlank() && !com.example.btproject2.engine.FamilyLinkValidator.isSameId(m.spouseId, personToRestore.id)) {
                            // Surviving spouse already remarried: restore into their formerSpouseIds
                            val updatedFormer = (m.formerSpouseIds + personToRestore.id).distinct()
                            m = m.copy(formerSpouseIds = updatedFormer)
                        } else {
                            m = m.copy(
                                spouseId = personToRestore.id,
                                maritalStatus = if (!personToRestore.isLiving && m.isLiving) "Widowed" else "Married"
                            )
                        }
                    } else if (key in formerSpouseKeys && !m.hasSpouseId(personToRestore.id)) {
                        if (m.spouseId.isNullOrBlank()) {
                            m = m.copy(spouseId = personToRestore.id, maritalStatus = "Married")
                        } else {
                            m = m.copy(formerSpouseIds = (m.formerSpouseIds + personToRestore.id).distinct())
                        }
                    }
                    m
                } + personToRestore

            inMemoryPersonsCache = sanitizeTreeRecords(updatedCache)
            return personToRestore
        }

        fun hasPersonDiverged(op: Person, np: Person): Boolean {
            return op.firstName != np.firstName ||
                op.middleName != np.middleName ||
                op.lastName != np.lastName ||
                op.maidenName != np.maidenName ||
                op.suffix != np.suffix ||
                op.gender != np.gender ||
                op.birthDate != np.birthDate ||
                op.birthPlace != np.birthPlace ||
                op.motherId != np.motherId ||
                op.fatherId != np.fatherId ||
                op.spouseId != np.spouseId ||
                op.formerSpouseIds != np.formerSpouseIds ||
                op.marriageRecords != np.marriageRecords ||
                op.treeId != np.treeId ||
                op.createdBy != np.createdBy ||
                op.maritalStatus != np.maritalStatus ||
                op.isLiving != np.isLiving ||
                op.deathDate != np.deathDate ||
                op.deathPlace != np.deathPlace ||
                op.biography != np.biography ||
                op.isPrivate != np.isPrivate ||
                op.marriageDate != np.marriageDate ||
                op.fatherRelationshipType != np.fatherRelationshipType ||
                op.motherRelationshipType != np.motherRelationshipType ||
                op.photoUri != np.photoUri ||
                op.photoBase64 != np.photoBase64 ||
                op.documents != np.documents ||
                op.hasTimelineConflict != np.hasTimelineConflict ||
                op.lineageRole != np.lineageRole ||
                op.isVerifiedConsanguineousBirth != np.isVerifiedConsanguineousBirth ||
                op.consanguineousParentageNote != np.consanguineousParentageNote ||
                op.birthOrder != np.birthOrder ||
                op.birthType != np.birthType ||
                op.multipleBirthOrder != np.multipleBirthOrder ||
                op.twinGroupId != np.twinGroupId ||
                op.isIdenticalTwin != np.isIdenticalTwin ||
                op.birthCertVerificationStatus != np.birthCertVerificationStatus ||
                op.birthCertRegistryNo != np.birthCertRegistryNo ||
                op.birthCertSpellingNote != np.birthCertSpellingNote ||
                op.birthCertPhotoStored != np.birthCertPhotoStored ||
                op.birthCertCheckedAt != np.birthCertCheckedAt
        }

        fun hasListDiverged(oldList: List<Person>?, newList: List<Person>): Boolean {
            if (oldList == null) return true
            if (oldList.size != newList.size) return true
            val oldMap = oldList.associateBy { it.id.trim().lowercase() }
            for (np in newList) {
                val op = oldMap[np.id.trim().lowercase()] ?: return true
                if (hasPersonDiverged(op, np)) {
                    return true
                }
            }
            return false
        }

        /** Phase 1: everything [updatePerson] will write, computed up front (pure, no Firebase). */
        data class PersonUpdatePlan(
            val personToSave: Person,
            val vitalUpdates: Map<String, Any>,
            /** Living partner whose maritalStatus must change (Widowed/Married), or null. */
            val partnerStatusUpdate: Pair<Person, String>?,
            /** True when no spouseId is set but someone in the tree still points to this person as spouse. */
            val hasExSpouse: Boolean
        )

        fun planPersonUpdate(person: Person, cache: List<Person>): PersonUpdatePlan {
            val effectiveMaritalStatus = if (!person.spouseId.isNullOrBlank()) {
                if (person.maritalStatus.isBlank() || person.maritalStatus.equals("Single", ignoreCase = true)) "Married" else person.maritalStatus
            } else person.maritalStatus
            val p = person.copy(maritalStatus = effectiveMaritalStatus)

            val vitalUpdates = mapOf<String, Any>(
                "isLiving" to p.isLiving,
                "living" to p.isLiving,
                "isDeceased" to !p.isLiving,
                "living_status" to if (p.isLiving) "Living" else "Deceased",
                "deathDate" to if (p.isLiving) "" else p.deathDate,
                "deathPlace" to if (p.isLiving) "" else p.deathPlace,
                "dateOfDeath" to if (p.isLiving) "" else p.deathDate,
                "placeOfDeath" to if (p.isLiving) "" else p.deathPlace
            )

            fun sameTree(o: Person) = o.treeId == p.treeId || (o.treeId.isEmpty() && p.treeId.isEmpty())
            val pointsToMe = cache.find { sameTree(it) && com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.spouseId, p.id) }

            val partnerId = p.spouseId ?: pointsToMe?.id
            val partnerUpdate = if (!partnerId.isNullOrBlank()) {
                val partner = cache.find { sameTree(it) && com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.id, partnerId) }
                val isCurrentPartner = partner != null &&
                    (partner.spouseId.isNullOrBlank() || com.example.btproject2.engine.FamilyLinkValidator.isSameId(partner.spouseId, p.id)) &&
                    !partner.formerSpouseIds.any { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it, p.id) }
                val target = if (!p.isLiving) "Widowed" else "Married"
                if (isCurrentPartner && partner != null && partner.isLiving && !partner.maritalStatus.equals(target, ignoreCase = true)) {
                    partner to target
                } else null
            } else null

            val hasActiveExSpouse = p.spouseId.isNullOrBlank() && pointsToMe != null &&
                !p.formerSpouseIds.any { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it, pointsToMe.id) }
            return PersonUpdatePlan(p, vitalUpdates, partnerUpdate, hasActiveExSpouse)
        }

        /**
         * Pure, unit-testable plan for deduplicating member records in a single family tree.
         * Safely merges duplicate person copies (matching normalized firstName + lastName + birthDate + gender)
         * and strips synthetic balancing padding nodes (`_bal_`), preserving all valid parent, spouse, and child links.
         */
        data class TreeDeduplicationPlan(
            val cleanedMembers: List<Person>,
            val duplicateIdsToDelete: List<String>,
            val updatedPrimaryMembers: List<Person>,
            val originalCount: Int,
            val uniqueCount: Int,
            val idRemap: Map<String, String> = emptyMap()
        ) {
            val duplicatesRemovedCount: Int get() = duplicateIdsToDelete.size
            val hasDuplicates: Boolean get() = duplicateIdsToDelete.isNotEmpty()
        }

        private fun planSingleDeduplicationPass(members: List<Person>): TreeDeduplicationPlan {
            if (members.size <= 1) {
                return TreeDeduplicationPlan(
                    cleanedMembers = members,
                    duplicateIdsToDelete = emptyList(),
                    updatedPrimaryMembers = emptyList(),
                    originalCount = members.size,
                    uniqueCount = members.size
                )
            }

            val idsToDelete = mutableSetOf<String>()
            val idRemap = mutableMapOf<String, String>()

            val nonBalMembers = members.filter { !it.id.contains("_bal_", ignoreCase = true) }
            val balMembers = members.filter { it.id.contains("_bal_", ignoreCase = true) }
            val workingMembers = if (nonBalMembers.isNotEmpty() && balMembers.isNotEmpty()) {
                balMembers.forEach { idsToDelete.add(it.id) }
                nonBalMembers
            } else {
                members
            }

            fun connectionScore(p: Person): Int {
                var score = 0
                if (!p.fatherId.isNullOrBlank()) score += 3
                if (!p.motherId.isNullOrBlank()) score += 3
                if (!p.adoptiveFatherId.isNullOrBlank()) score += 2
                if (!p.adoptiveMotherId.isNullOrBlank()) score += 2
                if (!p.spouseId.isNullOrBlank()) score += 2
                if (p.birthDate.isNotBlank()) score += 2
                if (p.biography.isNotBlank()) score += 1
                val childRefs = workingMembers.count { it.hasAnyParent(p.id) }
                score += childRefs * 4
                return score
            }

            val groups = workingMembers.groupBy { p ->
                val fn = p.firstName.trim().lowercase()
                val mn = p.middleName.trim().lowercase()
                val ln = p.lastName.trim().lowercase()
                val suf = com.example.btproject2.utils.PhilippineNameRules.normalizeSuffix(p.suffix).lowercase()
                val bd = p.birthDate.trim().lowercase()
                val gd = p.gender.trim().lowercase()
                if (bd.isNotEmpty()) {
                    "dated|$fn|$mn|$ln|$suf|$bd|$gd"
                } else {
                    val fId = p.fatherId?.trim()?.lowercase().orEmpty()
                    val mId = p.motherId?.trim()?.lowercase().orEmpty()
                    if (fId.isNotEmpty() || mId.isNotEmpty()) {
                        "parented|$fn|$mn|$ln|$suf|$gd|$fId|$mId"
                    } else {
                        "unique_undated|${p.id}"
                    }
                }
            }

            val mergedPrimaries = mutableListOf<Person>()
            for ((_, group) in groups) {
                if (group.size == 1) {
                    mergedPrimaries.add(group.first())
                } else {
                    val sorted = group.sortedWith(
                        compareByDescending<Person> { connectionScore(it) }
                            .thenBy { it.createdAt.takeIf { ts -> ts > 0L } ?: Long.MAX_VALUE }
                            .thenBy { it.id }
                    )
                    var primary = sorted.first()
                    val duplicates = sorted.drop(1)
                    for (dup in duplicates) {
                        idsToDelete.add(dup.id)
                        idRemap[dup.id] = primary.id
                        if (primary.middleName.isBlank() && dup.middleName.isNotBlank()) {
                            primary = primary.copy(middleName = dup.middleName)
                        }
                        if (primary.maidenName.isBlank() && dup.maidenName.isNotBlank()) {
                            primary = primary.copy(maidenName = dup.maidenName)
                        }
                        if (primary.suffix.isBlank() && dup.suffix.isNotBlank()) {
                            primary = primary.copy(suffix = dup.suffix)
                        }
                        if (primary.fatherId.isNullOrBlank() && !dup.fatherId.isNullOrBlank() && dup.fatherId != primary.id) {
                            primary = primary.copy(fatherId = dup.fatherId, fatherRelationshipType = dup.fatherRelationshipType)
                        }
                        if (primary.motherId.isNullOrBlank() && !dup.motherId.isNullOrBlank() && dup.motherId != primary.id) {
                            primary = primary.copy(motherId = dup.motherId, motherRelationshipType = dup.motherRelationshipType)
                        }
                        if (primary.adoptiveFatherId.isNullOrBlank() && !dup.adoptiveFatherId.isNullOrBlank() && dup.adoptiveFatherId != primary.id) {
                            primary = primary.copy(adoptiveFatherId = dup.adoptiveFatherId)
                        }
                        if (primary.adoptiveMotherId.isNullOrBlank() && !dup.adoptiveMotherId.isNullOrBlank() && dup.adoptiveMotherId != primary.id) {
                            primary = primary.copy(adoptiveMotherId = dup.adoptiveMotherId)
                        }
                        if (primary.spouseId.isNullOrBlank() && !dup.spouseId.isNullOrBlank() && dup.spouseId != primary.id) {
                            primary = primary.copy(spouseId = dup.spouseId, maritalStatus = dup.maritalStatus, marriageDate = dup.marriageDate.ifBlank { primary.marriageDate })
                        }
                        if (dup.formerSpouseIds.isNotEmpty()) {
                            primary = primary.copy(formerSpouseIds = (primary.formerSpouseIds + dup.formerSpouseIds).distinct())
                        }
                        if (dup.marriageRecords.isNotEmpty()) {
                            var mergedP = primary
                            dup.marriageRecords.forEach { rec ->
                                if (mergedP.marriageRecordFor(rec.spouseId) == null) {
                                    mergedP = mergedP.withUpdatedMarriageRecord(rec)
                                }
                            }
                            primary = mergedP
                        }
                        if (primary.birthDate.isBlank() && dup.birthDate.isNotBlank()) {
                            primary = primary.copy(birthDate = dup.birthDate, birthPlace = dup.birthPlace.ifBlank { primary.birthPlace })
                        }
                        if (primary.deathDate.isBlank() && dup.deathDate.isNotBlank()) {
                            primary = primary.copy(deathDate = dup.deathDate, deathPlace = dup.deathPlace.ifBlank { primary.deathPlace })
                        }
                        if (primary.biography.isBlank() && dup.biography.isNotBlank()) {
                            primary = primary.copy(biography = dup.biography)
                        }
                    }
                    mergedPrimaries.add(primary)
                }
            }

            val survivingIds = mergedPrimaries.map { it.id }.toSet()
            val workingById = workingMembers.associateBy { it.id }

            fun resolveId(rawId: String?, selfId: String): String? {
                if (rawId.isNullOrBlank()) return null
                val mapped = idRemap[rawId] ?: rawId
                if (mapped == selfId) return null
                if (mapped in idsToDelete && mapped !in survivingIds) return null
                return mapped
            }

            // Bigamy protection guard: never force a third spouse whose spouseId would create asymmetry with an existing partner
            val primaryById = mergedPrimaries.associateBy { it.id }
            val originalById = members.associateBy { it.id }
            val updatedList = mutableListOf<Person>()
            val cleanedList = mergedPrimaries.map { p ->
                val newFatherId = resolveId(p.fatherId, p.id)
                val newMotherId = resolveId(p.motherId, p.id)
                val newAdoptFatherId = resolveId(p.adoptiveFatherId, p.id)?.takeIf { it != newFatherId && it != newMotherId }
                val newAdoptMotherId = resolveId(p.adoptiveMotherId, p.id)?.takeIf { it != newFatherId && it != newMotherId && it != newAdoptFatherId }
                var newSpouseId = resolveId(p.spouseId, p.id)
                val newFormerSpouses = p.formerSpouseIds
                    .mapNotNull { resolveId(it, p.id) }
                    .filter { it != newSpouseId }
                    .distinct()
                val newMarriageRecords = p.marriageRecords.mapNotNull { rec ->
                    val resolvedPartner = resolveId(rec.spouseId, p.id) ?: return@mapNotNull null
                    rec.copy(spouseId = resolvedPartner)
                }.distinctBy { it.spouseId.trim().lowercase() }

                // If p's remapped spouse already has a DIFFERENT active living spouse, avoid creating a bigamous asymmetrical triangle
                if (newSpouseId != null) {
                    val partner = primaryById[newSpouseId] ?: workingById[newSpouseId]
                    val partnerSpouse = partner?.spouseId?.let { resolveId(it, partner.id) }
                    if (partner != null && partnerSpouse != null && partnerSpouse != p.id && partner.isLiving) {
                        newSpouseId = null
                    }
                }

                val newMaritalStatus = if (newSpouseId == null && p.spouseId != null && p.maritalStatus.equals("Married", ignoreCase = true)) {
                    "Single"
                } else {
                    p.maritalStatus
                }
                val newMarriageDate = if (newSpouseId == null && newFormerSpouses.isEmpty() && newMaritalStatus.equals("Single", ignoreCase = true)) {
                    ""
                } else {
                    p.marriageDate
                }
                val rewound = p.copy(
                    fatherId = newFatherId,
                    motherId = newMotherId,
                    adoptiveFatherId = newAdoptFatherId,
                    adoptiveMotherId = newAdoptMotherId,
                    spouseId = newSpouseId,
                    maritalStatus = newMaritalStatus,
                    marriageDate = newMarriageDate,
                    formerSpouseIds = newFormerSpouses,
                    marriageRecords = newMarriageRecords
                )
                val orig = originalById[p.id]
                if (orig == null || hasPersonDiverged(orig, rewound)) {
                    updatedList.add(rewound)
                }
                rewound
            }

            return TreeDeduplicationPlan(
                cleanedMembers = cleanedList,
                duplicateIdsToDelete = idsToDelete.toList(),
                updatedPrimaryMembers = updatedList,
                originalCount = members.size,
                uniqueCount = cleanedList.size,
                idRemap = idRemap.toMap()
            )
        }

        fun planTreeDeduplication(members: List<Person>): TreeDeduplicationPlan {
            val pass1 = planSingleDeduplicationPass(members)
            if (pass1.cleanedMembers.size <= 1) return pass1
            val pass2 = planSingleDeduplicationPass(pass1.cleanedMembers)
            if (!pass2.hasDuplicates && pass2.updatedPrimaryMembers.isEmpty()) return pass1

            val combinedRemap = mutableMapOf<String, String>()
            pass1.idRemap.forEach { (k, v) -> combinedRemap[k] = pass2.idRemap[v] ?: v }
            pass2.idRemap.forEach { (k, v) -> combinedRemap[k] = v }

            val combinedDeletes = (pass1.duplicateIdsToDelete + pass2.duplicateIdsToDelete).distinct()
            val originalById = members.associateBy { it.id }
            val changedPrimaries = pass2.cleanedMembers.filter { cur ->
                val orig = originalById[cur.id]
                orig == null || hasPersonDiverged(orig, cur)
            }
            return TreeDeduplicationPlan(
                cleanedMembers = pass2.cleanedMembers,
                duplicateIdsToDelete = combinedDeletes,
                updatedPrimaryMembers = changedPrimaries,
                originalCount = members.size,
                uniqueCount = pass2.cleanedMembers.size,
                idRemap = combinedRemap
            )
        }

        fun generateInviteCode(): String {
            val chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
            return (1..6).map { chars.random() }.joinToString("")
        }

        fun generateMergeInviteCode(): String {
            val chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
            return "M" + (1..5).map { chars.random() }.joinToString("")
        }

        fun filterActiveTrees(trees: List<FamilyTree>): List<FamilyTree> {
            return trees.filter { !it.isSoftDeleted }
        }

        fun validateTreeRename(rawName: String): String? {
            val clean = rawName.replace(Regex("\\s+"), " ").trim()
            return if (clean.length in 2..60) clean else null
        }

        fun normalizeInviteCode(raw: String): String {
            return raw.replace(Regex("[^A-Za-z0-9]"), "").uppercase().take(6)
        }

        fun resolveRoleLabel(
            tree: FamilyTree,
            userId: String,
            membershipRole: String? = null
        ): String {
            return when {
                userId.isNotBlank() && tree.ownerId == userId -> "Owner"
                userId.isNotBlank() && tree.coOwnerIds.contains(userId) -> "Co-Owner"
                tree.isMergedClan() && userId.isNotBlank() && tree.isOwnedBy(userId) -> "Co-Owner"
                membershipRole.equals("Owner", ignoreCase = true) -> "Owner"
                membershipRole.equals("Co-Owner", ignoreCase = true) -> "Co-Owner"
                membershipRole.equals("Editor", ignoreCase = true) -> "Editor"
                membershipRole.equals("Viewer", ignoreCase = true) -> "Viewer"
                userId.isNotBlank() && tree.isOwnedBy(userId) -> "Co-Owner"
                else -> "Viewer"
            }
        }

        fun documentToFamilyTree(doc: com.google.firebase.firestore.DocumentSnapshot): FamilyTree? {
            if (!doc.exists()) return null
            val data = doc.data ?: return doc.toObject(FamilyTree::class.java)?.copy(id = doc.id)

            val name = (data["name"] as? String)?.takeIf { it.isNotBlank() }
                ?: (data["treeName"] as? String)?.takeIf { it.isNotBlank() }
                ?: "Family Tree"
            val ownerId = (data["ownerId"] as? String)?.takeIf { it.isNotBlank() }
                ?: (data["createdBy"] as? String)?.takeIf { it.isNotBlank() }
                ?: (data["userId"] as? String)?.takeIf { it.isNotBlank() }
                ?: ""
            val ownerName = (data["ownerName"] as? String)?.takeIf { it.isNotBlank() }
                ?: (data["creatorName"] as? String)?.takeIf { it.isNotBlank() }
                ?: "Owner"
            val ownerEmail = (data["ownerEmail"] as? String)?.takeIf { it.isNotBlank() }
                ?: (data["email"] as? String)?.takeIf { it.isNotBlank() }
                ?: ""
            val inviteCode = (data["inviteCode"] as? String)?.takeIf { it.isNotBlank() }
                ?: (data["code"] as? String)?.takeIf { it.isNotBlank() }
                ?: ""
            val isPrivate = data["isPrivate"] as? Boolean
                ?: data["private"] as? Boolean
                ?: false
            val memberCount = (data["memberCount"] as? Number)?.toInt() ?: 1
            val memberQuota = ((data["memberQuota"] as? Number)?.toInt() ?: FamilyTree.DEFAULT_FREEMIUM_QUOTA)
                .takeIf { it > 0 } ?: FamilyTree.DEFAULT_FREEMIUM_QUOTA
            val previousMemberQuota = ((data["previousMemberQuota"] as? Number)?.toInt() ?: FamilyTree.DEFAULT_FREEMIUM_QUOTA)
                .takeIf { it > 0 } ?: FamilyTree.DEFAULT_FREEMIUM_QUOTA
            val quotaExpansionRequested = data["quotaExpansionRequested"] as? Boolean ?: false
            val quotaRequestedAt = (data["quotaRequestedAt"] as? Number)?.toLong() ?: 0L
            val quotaApprovedAt = (data["quotaApprovedAt"] as? Number)?.toLong() ?: 0L
            val quotaApprovedBy = (data["quotaApprovedBy"] as? String)?.takeIf { it.isNotBlank() } ?: ""
            val createdAt = (data["createdAt"] as? Number)?.toLong() ?: System.currentTimeMillis()
            val treeType = (data["treeType"] as? String)?.takeIf { it.isNotBlank() } ?: FamilyTree.TREE_TYPE_PERSONAL
            val bridgeDescription = (data["bridgeDescription"] as? String)?.takeIf { it.isNotBlank() } ?: ""
            val mergeInviteCode = (data["mergeInviteCode"] as? String)?.takeIf { it.isNotBlank() }
                ?: (data["mergeCode"] as? String)?.takeIf { it.isNotBlank() }
                ?: ""
            val sourceTree1Id = (data["sourceTree1Id"] as? String)?.takeIf { it.isNotBlank() } ?: ""
            val sourceTree2Id = (data["sourceTree2Id"] as? String)?.takeIf { it.isNotBlank() } ?: ""
            val coOwnerIds = (data["coOwnerIds"] as? List<*>)?.filterIsInstance<String>() ?: emptyList()
            val founderRole = (data["founderRole"] as? String)?.takeIf { it.isNotBlank() } ?: ""
            val founderPersonId = (data["founderPersonId"] as? String)?.takeIf { it.isNotBlank() } ?: ""
            val isPremium = data["isPremium"] as? Boolean ?: false
            val connectedSourceTreeIds = (data["connectedSourceTreeIds"] as? List<*>)?.filterIsInstance<String>() ?: emptyList()
            val connectedSourceNames = (data["connectedSourceNames"] as? List<*>)?.filterIsInstance<String>() ?: emptyList()
            val bridgeMode = (data["bridgeMode"] as? String)?.takeIf { it.isNotBlank() } ?: ""
            val bridgePersonAId = (data["bridgePersonAId"] as? String)?.takeIf { it.isNotBlank() } ?: ""
            val bridgePersonBId = (data["bridgePersonBId"] as? String)?.takeIf { it.isNotBlank() } ?: ""
            val bridgeParentIsTreeB = data["bridgeParentIsTreeB"] as? Boolean ?: false
            val bridgeParentIsAdoptive = data["bridgeParentIsAdoptive"] as? Boolean ?: false
            val bridgeAllowPedigreeCollapse = data["bridgeAllowPedigreeCollapse"] as? Boolean ?: false
            val bridgePreferTreeBPrimary = data["bridgePreferTreeBPrimary"] as? Boolean ?: false
            val bridgeAllowSharedRelativeReview = data["bridgeAllowSharedRelativeReview"] as? Boolean ?: false
            val bridgeHistory = (data["bridgeHistory"] as? List<*>)?.filterIsInstance<String>() ?: emptyList()
            val originalBridges = (data["originalBridges"] as? List<*>)?.mapNotNull { raw ->
                val map = raw as? Map<*, *> ?: return@mapNotNull null
                val mode = map["bridgeMode"]?.toString()?.trim().orEmpty()
                if (mode.isEmpty()) return@mapNotNull null
                com.example.btproject2.models.MasterClanBridgeRecord(
                    bridgeMode = mode,
                    mergedPersonAId = map["mergedPersonAId"]?.toString()?.trim().orEmpty(),
                    mergedPersonBId = map["mergedPersonBId"]?.toString()?.trim().orEmpty(),
                    mergedPersonAName = map["mergedPersonAName"]?.toString()?.trim().orEmpty(),
                    mergedPersonBName = map["mergedPersonBName"]?.toString()?.trim().orEmpty(),
                    parentIsTreeB = map["parentIsTreeB"] as? Boolean ?: false,
                    isAdoptiveParent = map["isAdoptiveParent"] as? Boolean ?: false,
                    sourceTreeAId = map["sourceTreeAId"]?.toString()?.trim().orEmpty(),
                    sourceTreeBId = map["sourceTreeBId"]?.toString()?.trim().orEmpty(),
                    summary = map["summary"]?.toString()?.trim().orEmpty(),
                    sharedFatherId = map["sharedFatherId"]?.toString()?.trim().orEmpty(),
                    sharedMotherId = map["sharedMotherId"]?.toString()?.trim().orEmpty()
                )
            } ?: emptyList()
            val updatedAt = (data["updatedAt"] as? Number)?.toLong() ?: 0L
            val lastSyncedAt = (data["lastSyncedAt"] as? Number)?.toLong() ?: 0L
            val isSoftDeleted = data["isSoftDeleted"] as? Boolean ?: false
            val deletedAt = (data["deletedAt"] as? Number)?.toLong() ?: 0L
            val purgeAfter = (data["purgeAfter"] as? Number)?.toLong() ?: 0L
            val deletedByUserId = (data["deletedByUserId"] as? String)?.takeIf { it.isNotBlank() } ?: ""
            val deletedByName = (data["deletedByName"] as? String)?.takeIf { it.isNotBlank() } ?: ""
            val momentQuota = (data["momentQuota"] as? Number)?.toInt()
                ?: if (isPremium) FamilyTree.HERITAGE_PASS_MOMENTS_CAP else FamilyTree.FREE_MOMENTS_CAP

            return FamilyTree(
                id = doc.id,
                name = name,
                ownerId = ownerId,
                ownerName = ownerName,
                ownerEmail = ownerEmail,
                inviteCode = inviteCode.replace(" ", "").trim().uppercase(),
                isPrivate = isPrivate,
                memberCount = memberCount,
                memberQuota = memberQuota,
                previousMemberQuota = previousMemberQuota,
                quotaExpansionRequested = quotaExpansionRequested,
                quotaRequestedAt = quotaRequestedAt,
                quotaApprovedAt = quotaApprovedAt,
                quotaApprovedBy = quotaApprovedBy,
                createdAt = createdAt,
                treeType = treeType,
                bridgeDescription = bridgeDescription,
                mergeInviteCode = mergeInviteCode.replace(" ", "").trim().uppercase(),
                sourceTree1Id = sourceTree1Id,
                sourceTree2Id = sourceTree2Id,
                coOwnerIds = coOwnerIds,
                founderRole = founderRole,
                founderPersonId = founderPersonId,
                isPremium = isPremium,
                connectedSourceTreeIds = connectedSourceTreeIds,
                connectedSourceNames = connectedSourceNames,
                bridgeMode = bridgeMode,
                bridgePersonAId = bridgePersonAId,
                bridgePersonBId = bridgePersonBId,
                bridgeParentIsTreeB = bridgeParentIsTreeB,
                bridgeParentIsAdoptive = bridgeParentIsAdoptive,
                bridgeAllowPedigreeCollapse = bridgeAllowPedigreeCollapse,
                bridgePreferTreeBPrimary = bridgePreferTreeBPrimary,
                bridgeAllowSharedRelativeReview = bridgeAllowSharedRelativeReview,
                bridgeHistory = bridgeHistory,
                originalBridges = originalBridges,
                updatedAt = updatedAt,
                lastSyncedAt = lastSyncedAt,
                isSoftDeleted = isSoftDeleted,
                deletedAt = deletedAt,
                purgeAfter = purgeAfter,
                deletedByUserId = deletedByUserId,
                deletedByName = deletedByName,
                momentQuota = momentQuota
            )
        }

        fun documentToClanMergeRequest(doc: com.google.firebase.firestore.DocumentSnapshot): ClanMergeRequest? {
            if (!doc.exists()) return null
            val data = doc.data ?: return doc.toObject(ClanMergeRequest::class.java)?.copy(id = doc.id)

            val id = doc.id
            val code = (data["code"] as? String)?.trim()?.uppercase() ?: ""
            val requesterTreeId = (data["requesterTreeId"] as? String) ?: ""
            val requesterTreeName = (data["requesterTreeName"] as? String) ?: "Requesting Tree"
            val requesterOwnerId = (data["requesterOwnerId"] as? String) ?: ""
            val requesterOwnerName = (data["requesterOwnerName"] as? String) ?: "Requester"
            val targetTreeId = (data["targetTreeId"] as? String) ?: ""
            val targetTreeName = (data["targetTreeName"] as? String) ?: "Target Tree"
            val targetOwnerId = (data["targetOwnerId"] as? String) ?: ""
            val targetOwnerName = (data["targetOwnerName"] as? String) ?: "Owner"
            val status = (data["status"] as? String) ?: ClanMergeRequest.STATUS_PENDING
            val createdAt = (data["createdAt"] as? Number)?.toLong() ?: System.currentTimeMillis()
            val expiresAt = (data["expiresAt"] as? Number)?.toLong() ?: ClanMergeRequest.NO_EXPIRY
            val updatedAt = (data["updatedAt"] as? Number)?.toLong() ?: createdAt
            val createdMasterTreeId = (data["createdMasterTreeId"] as? String) ?: ""

            return ClanMergeRequest(
                id = id,
                code = code,
                requesterTreeId = requesterTreeId,
                requesterTreeName = requesterTreeName,
                requesterOwnerId = requesterOwnerId,
                requesterOwnerName = requesterOwnerName,
                targetTreeId = targetTreeId,
                targetTreeName = targetTreeName,
                targetOwnerId = targetOwnerId,
                targetOwnerName = targetOwnerName,
                status = status,
                createdAt = createdAt,
                expiresAt = expiresAt,
                updatedAt = updatedAt,
                createdMasterTreeId = createdMasterTreeId
            )
        }
    }

    fun addPerson(
        person: Person,
        onSuccess: (String) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        val normalizedPerson = person.copy(
            treeId = person.treeId.trim(),
            fatherId = person.fatherId?.trim()?.ifEmpty { null },
            motherId = person.motherId?.trim()?.ifEmpty { null },
            adoptiveFatherId = person.adoptiveFatherId?.trim()?.ifEmpty { null },
            adoptiveMotherId = person.adoptiveMotherId?.trim()?.ifEmpty { null },
            spouseId = person.spouseId?.trim()?.ifEmpty { null },
            fatherRelationshipType = person.fatherRelationshipType.trim(),
            motherRelationshipType = person.motherRelationshipType.trim(),
            formerSpouseIds = person.formerSpouseIds.mapNotNull { it.trim().ifEmpty { null } }.distinct(),
            updatedAt = System.currentTimeMillis()
        )
        val all = getCachedPersons(normalizedPerson.treeId.ifBlank { null }).orEmpty()
        val globalAll = inMemoryPersonsCache.orEmpty()
        val tempMap = all.associateBy { it.id }.toMutableMap()
        tempMap[normalizedPerson.id] = normalizedPerson

        // Cross-tree link rejection before persisting
        val candidateFatherGlobal = normalizedPerson.fatherId?.let { fid ->
            globalAll.find { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.id, fid) }
        }
        val candidateMotherGlobal = normalizedPerson.motherId?.let { mid ->
            globalAll.find { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.id, mid) }
        }
        val candidateAdoptFatherGlobal = normalizedPerson.adoptiveFatherId?.let { afid ->
            globalAll.find { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.id, afid) }
        }
        val candidateAdoptMotherGlobal = normalizedPerson.adoptiveMotherId?.let { amid ->
            globalAll.find { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.id, amid) }
        }
        val candidateSpouseGlobal = normalizedPerson.spouseId?.let { sid ->
            globalAll.find { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.id, sid) }
        }
        if ((candidateFatherGlobal != null && !isSameTreeOrUnscoped(normalizedPerson.treeId, candidateFatherGlobal.treeId)) ||
            (candidateMotherGlobal != null && !isSameTreeOrUnscoped(normalizedPerson.treeId, candidateMotherGlobal.treeId)) ||
            (candidateAdoptFatherGlobal != null && !isSameTreeOrUnscoped(normalizedPerson.treeId, candidateAdoptFatherGlobal.treeId)) ||
            (candidateAdoptMotherGlobal != null && !isSameTreeOrUnscoped(normalizedPerson.treeId, candidateAdoptMotherGlobal.treeId)) ||
            (candidateSpouseGlobal != null && !isSameTreeOrUnscoped(normalizedPerson.treeId, candidateSpouseGlobal.treeId))
        ) {
            onFailure(IllegalArgumentException("Cannot link family members from two different trees."))
            return
        }

        // Dual-Parentage Adoptive Slot Validation before persisting
        if (candidateAdoptFatherGlobal != null) {
            val afCheck = com.example.btproject2.engine.FamilyLinkValidator.validateAdoptiveParentSlot(
                candidateAdoptFatherGlobal, normalizedPerson, "adoptive father", all
            )
            if (!afCheck.isValid) {
                onFailure(IllegalArgumentException(afCheck.errors.first().message))
                return
            }
        }
        if (candidateAdoptMotherGlobal != null) {
            val amCheck = com.example.btproject2.engine.FamilyLinkValidator.validateAdoptiveParentSlot(
                candidateAdoptMotherGlobal, normalizedPerson, "adoptive mother", all
            )
            if (!amCheck.isValid) {
                onFailure(IllegalArgumentException(amCheck.errors.first().message))
                return
            }
        }

        // 1. Authoritative Central Service Validation for Father
        val hasBothCoParents = !normalizedPerson.fatherId.isNullOrBlank() && !normalizedPerson.motherId.isNullOrBlank()
        if (!normalizedPerson.fatherId.isNullOrBlank()) {
            val fType = if (normalizedPerson.fatherRelationshipType.equals("Adoptive", ignoreCase = true))
                ProposedRelationshipType.ADOPTIVE_PARENT
            else
                ProposedRelationshipType.BIOLOGICAL_PARENT
            val fValidation = centralFamilyService.checkProposedRelationship(
                type = fType,
                primaryPersonId = normalizedPerson.id,
                secondaryPersonId = normalizedPerson.fatherId,
                tree = tempMap,
                role = ParentRole.FATHER,
                allowSpouseCoParent = hasBothCoParents
            )
            if (!fValidation.isAllowed) {
                onFailure(IllegalArgumentException(fValidation.reason))
                return
            }
        }

        // 2. Authoritative Central Service Validation for Mother
        if (!normalizedPerson.motherId.isNullOrBlank()) {
            val mType = if (normalizedPerson.motherRelationshipType.equals("Adoptive", ignoreCase = true))
                ProposedRelationshipType.ADOPTIVE_PARENT
            else
                ProposedRelationshipType.BIOLOGICAL_PARENT
            val mValidation = centralFamilyService.checkProposedRelationship(
                type = mType,
                primaryPersonId = normalizedPerson.id,
                secondaryPersonId = normalizedPerson.motherId,
                tree = tempMap,
                role = ParentRole.MOTHER,
                allowSpouseCoParent = hasBothCoParents
            )
            if (!mValidation.isAllowed) {
                onFailure(IllegalArgumentException(mValidation.reason))
                return
            }
        }

        // 3. Authoritative Central Service Validation for Spouse
        if (!normalizedPerson.spouseId.isNullOrBlank()) {
            val spouseCandidate = all.find { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.id, normalizedPerson.spouseId) } ?: Person(id = normalizedPerson.spouseId)
            val effMDate = com.example.btproject2.engine.FamilyLinkValidator.resolveEffectiveMarriageDateForSpouseProposal(
                subject = normalizedPerson,
                candidate = spouseCandidate,
                explicitMarriageDate = normalizedPerson.marriageDate.takeIf { it.isNotBlank() }
            )
            val spouseCheckMap = tempMap.toMutableMap().apply {
                put(normalizedPerson.id, com.example.btproject2.engine.FamilyLinkValidator.sanitizePersonForFreshSpouseProposal(normalizedPerson, spouseCandidate.id, effMDate))
                put(spouseCandidate.id, com.example.btproject2.engine.FamilyLinkValidator.sanitizePersonForFreshSpouseProposal(spouseCandidate, normalizedPerson.id, effMDate))
            }
            val sValidation = centralFamilyService.checkProposedRelationship(
                type = ProposedRelationshipType.SPOUSE,
                primaryPersonId = normalizedPerson.id,
                secondaryPersonId = normalizedPerson.spouseId,
                tree = spouseCheckMap
            )
            if (!sValidation.isAllowed) {
                val msg = com.example.btproject2.utils.SpouseValidationMessageHelper.formatErrorMessage(normalizedPerson, spouseCandidate, sValidation)
                onFailure(IllegalArgumentException(msg))
                return
            }
        }

        val father = if (!normalizedPerson.fatherId.isNullOrBlank()) all.find { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.id, normalizedPerson.fatherId) } else null
        val mother = if (!normalizedPerson.motherId.isNullOrBlank()) all.find { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.id, normalizedPerson.motherId) } else null

        if (father != null && mother != null && !normalizedPerson.isVerifiedConsanguineousBirth) {
            val coCheck = com.example.btproject2.engine.FamilyLinkValidator.validateCoParents(father, mother, all)
            if (!coCheck.isValid) {
                onFailure(IllegalArgumentException(coCheck.errors.first().message))
                return
            }
        }
        if (father != null) {
            val fCheck = com.example.btproject2.engine.FamilyLinkValidator.validateParentChild(father, normalizedPerson, "father", all)
            if (!fCheck.isValid) {
                onFailure(IllegalArgumentException(fCheck.errors.first().message))
                return
            }
        }
        if (mother != null) {
            val mCheck = com.example.btproject2.engine.FamilyLinkValidator.validateParentChild(mother, normalizedPerson, "mother", all)
            if (!mCheck.isValid) {
                onFailure(IllegalArgumentException(mCheck.errors.first().message))
                return
            }
        }

        val docRef = db.collection("persons").document()
        val personWithId = normalizedPerson.copy(id = docRef.id, updatedAt = System.currentTimeMillis())
        val encryptedForCloud = com.example.btproject2.utils.KinTraceCryptoEngine.encryptPersonForCloud(personWithId)
        val vitalUpdates = mapOf<String, Any>(
            "isLiving" to personWithId.isLiving,
            "living" to personWithId.isLiving,
            "isDeceased" to !personWithId.isLiving,
            "living_status" to if (personWithId.isLiving) "Living" else "Deceased",
            "deathDate" to if (personWithId.isLiving) "" else personWithId.deathDate,
            "deathPlace" to if (personWithId.isLiving) "" else encryptedForCloud.deathPlace,
            "dateOfDeath" to if (personWithId.isLiving) "" else personWithId.deathDate,
            "placeOfDeath" to if (personWithId.isLiving) "" else encryptedForCloud.deathPlace,
            "updatedAt" to personWithId.updatedAt
        )
        docRef.set(encryptedForCloud)
            .addOnSuccessListener {
                docRef.update(vitalUpdates)
                addPersonToCache(personWithId)
                val scopedCount = getCachedPersons(personWithId.treeId)?.size
                if (!personWithId.treeId.isNullOrBlank() && scopedCount != null && scopedCount > 0) {
                    reconcileTreeMemberCount(personWithId.treeId, scopedCount)
                }
                touchTreeUpdatedAt(personWithId.treeId)
                CentralTreeSynchronizer.getInstance().notifyMemberAdded(personWithId, sourceScreen = "AddMember")
                logUserPlatformTrail(
                    actionType = "MEMBER_ADDED",
                    category = "MEMBERS",
                    details = "User {user} added 1 member record to a family tree."
                )
                reconcileTreeConsanguineousBirthFlags(personWithId.treeId, sourceScreen = "AddMember")
                if (!personWithId.spouseId.isNullOrBlank()) {
                    updateSpouse(
                        personWithId.id,
                        personWithId.spouseId,
                        personWithId.maritalStatus,
                        marriageDate = personWithId.marriageDate,
                        onSuccess = { onSuccess(docRef.id) },
                        onFailure = { spouseErr ->
                            // Clear half-written active spouse link on the newly added person so no one-sided marriage persists
                            val fallbackStatus = if (personWithId.maritalStatus.equals("Married", ignoreCase = true)) "Single" else personWithId.maritalStatus
                            val reverted = personWithId.copy(
                                spouseId = null,
                                maritalStatus = fallbackStatus,
                                marriageDate = "",
                                updatedAt = System.currentTimeMillis()
                            )
                            updatePersonInCache(reverted, allowBlankOverwrite = true)
                            docRef.set(
                                mapOf(
                                    "spouseId" to null,
                                    "maritalStatus" to fallbackStatus,
                                    "marriageDate" to "",
                                    "updatedAt" to reverted.updatedAt
                                ),
                                SetOptions.merge()
                            ).addOnCompleteListener {
                                onFailure(spouseErr)
                            }
                        }
                    )
                } else {
                    onSuccess(docRef.id)
                }
            }
            .addOnFailureListener { onFailure(it) }
    }

    /**
     * Synchronizes the cached `memberCount` field on `trees/{treeId}` with the authoritative live
     * count of `persons` documents in that tree so all screens (Home, Clan Profile, Admin Portal,
     * and Merge Branches) always report the exact same member count.
     */
    fun reconcileTreeMemberCount(treeId: String, liveCount: Int) {
        if (treeId.isBlank() || treeId == "default_tree" || liveCount < 0) return
        db.collection("trees").document(treeId)
            .update("memberCount", liveCount)
            .addOnFailureListener { /* Ignore if tree doc is virtual or user lacks write access */ }
    }

    /**
     * Real-Time Pedigree Collapse & Prohibited Co-Parent Auto-Updater:
     * Recomputes `isVerifiedConsanguineousBirth` across all members in [treeId] whenever an ancestor,
     * parent, spouse, adoptive link, deletion, or Fix Wizard repair changes blood or legal co-parent
     * status — turning stale flags OFF (e.g., unlinking Lorna from Carmella) and turning newly
     * prohibited flags ON (e.g., linking Lorna under Carmella or Grace under Juan) in real time.
     */
    fun reconcileTreeConsanguineousBirthFlags(
        treeId: String?,
        sourceScreen: String = "consanguinityAutoUpdater"
    ) {
        val cleanTreeId = treeId?.trim()?.ifBlank { null }
        val members = getCachedPersons(cleanTreeId).orEmpty()
        if (members.isEmpty()) return
        val changes = com.example.btproject2.engine.FamilyLinkValidator
            .computeConsanguineousBirthReconciliations(members)
        if (changes.isEmpty()) return

        val baseNow = System.currentTimeMillis()
        val updatedPairs = changes.map { rec ->
            val ts = maxOf(baseNow, rec.child.updatedAt + 1L)
            val nextChild = rec.child.copy(
                isVerifiedConsanguineousBirth = rec.shouldBeVerifiedConsanguineous,
                consanguineousParentageNote = rec.note,
                updatedAt = ts
            )
            updatePersonInCache(nextChild, allowBlankOverwrite = true)
            rec.child to nextChild
        }

        val writeOps = updatedPairs.map { (_, nextChild) ->
            val ref = db.collection("persons").document(nextChild.id)
            val fields = mapOf(
                "isVerifiedConsanguineousBirth" to nextChild.isVerifiedConsanguineousBirth,
                "consanguineousParentageNote" to nextChild.consanguineousParentageNote,
                "updatedAt" to nextChild.updatedAt
            )
            val op: (com.google.firebase.firestore.WriteBatch) -> Unit = { batch ->
                batch.set(ref, fields, SetOptions.merge())
            }
            op
        }

        updatedPairs.forEach { (prevChild, nextChild) ->
            CentralTreeSynchronizer.getInstance().notifyProfileEdited(
                updatedPerson = nextChild,
                previousPerson = prevChild,
                sourceScreen = sourceScreen
            )
        }

        commitBatchedWrites(
            writeActions = writeOps,
            chunkSize = 400,
            onSuccess = {
                if (!cleanTreeId.isNullOrBlank()) touchTreeUpdatedAt(cleanTreeId, baseNow)
            },
            onFailure = { /* Live validator fallback keeps UI accurate until next write */ }
        )
    }

    /**
     * Executes safe deduplication on a family tree in Firestore using [planTreeDeduplication],
     * removing duplicate clones/padding nodes, rewiring family pointers to the primary record,
     * and syncing `trees/{treeId}.memberCount`.
     */
    fun deduplicateTreeMembers(
        treeId: String,
        onSuccess: (TreeDeduplicationPlan) -> Unit = {},
        onFailure: (Exception) -> Unit = {}
    ) {
        if (treeId.isBlank()) {
            onFailure(IllegalArgumentException("Tree ID cannot be blank"))
            return
        }
        getPersonsByTree(treeId,
            onSuccess = { currentMembers ->
                val plan = planTreeDeduplication(currentMembers)
                if (!plan.hasDuplicates && plan.updatedPrimaryMembers.isEmpty()) {
                    reconcileTreeMemberCount(treeId, plan.uniqueCount)
                    onSuccess(plan)
                    return@getPersonsByTree
                }

                val operations = mutableListOf<(com.google.firebase.firestore.WriteBatch) -> Unit>()
                for (delId in plan.duplicateIdsToDelete) {
                    operations.add { batch ->
                        batch.delete(db.collection("persons").document(delId))
                    }
                }
                for (updated in plan.updatedPrimaryMembers) {
                    val encrypted = com.example.btproject2.utils.KinTraceCryptoEngine.encryptPersonForCloud(updated)
                    operations.add { batch ->
                        batch.set(db.collection("persons").document(updated.id), encrypted, SetOptions.merge())
                    }
                }

                val chunks = operations.chunked(400)
                fun commitChunk(index: Int) {
                    if (index >= chunks.size) {
                        setCachedPersons(
                            plan.cleanedMembers,
                            authoritativeTreeId = treeId,
                            isAuthoritativeServerSnapshot = true
                        )
                        reconcileTreeMemberCount(treeId, plan.uniqueCount)
                        onSuccess(plan)
                        return
                    }
                    val batch = db.batch()
                    chunks[index].forEach { op -> op(batch) }
                    batch.commit()
                        .addOnSuccessListener { commitChunk(index + 1) }
                        .addOnFailureListener { onFailure(it) }
                }
                commitChunk(0)
            },
            onFailure = onFailure
        )
    }

    fun getPerson(
        personId: String,
        onSuccess: (Person?) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        if (personId.isBlank()) {
            onSuccess(null)
            return
        }
        // Check in-memory cache first (0ms)
        inMemoryPersonsCache?.let { cached ->
            val sanitized = sanitizeTreeRecords(cached)
            sanitized.find { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.id, personId) }?.let {
                onSuccess(it)
                return
            }
        }
        db.collection("persons").document(personId).get()
            .addOnSuccessListener { doc ->
                val p = documentToPerson(doc)
                if (p != null) {
                    val partner = inMemoryPersonsCache?.find {
                        (it.treeId == p.treeId || (it.treeId.isEmpty() && p.treeId.isEmpty())) &&
                        com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.spouseId, p.id) &&
                        !p.formerSpouseIds.any { fId -> com.example.btproject2.engine.FamilyLinkValidator.isSameId(fId, it.id) }
                    }
                    val effective = if (partner != null && p.spouseId.isNullOrEmpty()) {
                        val partnerDeceased = !partner.isLiving || partner.deathDate.isNotBlank()
                        val targetStatus = if (partnerDeceased && p.isLiving) "Widowed" else "Married"
                        p.copy(
                            spouseId = partner.id,
                            maritalStatus = targetStatus,
                            marriageDate = if (p.marriageDate.isNotEmpty()) p.marriageDate else partner.marriageDate
                        )
                    } else p
                    val allSanitized = sanitizeTreeRecords(inMemoryPersonsCache.orEmpty() + effective)
                    val sanitizedPerson = allSanitized.find { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.id, p.id) } ?: effective
                    updatePersonInCache(sanitizedPerson)
                    onSuccess(sanitizedPerson)
                } else {
                    onSuccess(null)
                }
            }
            .addOnFailureListener { onFailure(it) }
    }

    private fun hasListDiverged(oldList: List<Person>?, newList: List<Person>): Boolean =
        Companion.hasListDiverged(oldList, newList)

    fun getPersonsByTree(
        treeId: String,
        onSuccess: (List<Person>) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        fun resolveFiltered(all: List<Person>): List<Person> {
            if (treeId.isEmpty()) {
                return emptyList()
            }
            return if (treeId == "default_tree") {
                all.filter { it.treeId.isEmpty() || it.treeId == "default_tree" }
            } else {
                all.filter { it.treeId == treeId }
            }
        }

        var dispatched = false

        // 1. Instant in-memory cache dispatch (0ms)
        inMemoryPersonsCache?.let { cached ->
            val scopedCached = resolveFiltered(cached)
            if (scopedCached.isNotEmpty()) {
                dispatched = true
                onSuccess(scopedCached)
            }
        }

        val query: com.google.firebase.firestore.Query = if (treeId.isNotBlank() && treeId != "default_tree") {
            db.collection("persons").whereEqualTo("treeId", treeId)
        } else {
            db.collection("persons")
        }

        // 2. Fast local disk cache dispatch (< 10ms)
        if (!dispatched) {
            query.get(Source.CACHE)
                .addOnSuccessListener { cacheResult ->
                    if (!cacheResult.isEmpty) {
                        val diskCached = cacheResult.mapNotNull { doc ->
                            documentToPerson(doc)
                        }
                        if (diskCached.isNotEmpty()) {
                            setCachedPersons(diskCached)
                            dispatched = true
                            onSuccess(resolveFiltered(inMemoryPersonsCache ?: diskCached))
                        }
                    }
                }
                .addOnFailureListener { /* Disk cache miss is handled by server query */ }
        }

        // 3. Server sync in background (scoped by treeId + authoritative zombie cleanup)
        query.get()
            .addOnSuccessListener { result ->
                val serverPersons = result.mapNotNull { doc ->
                    documentToPerson(doc)
                }
                val previousScoped = getCachedPersons(treeId)
                val filteredServer = resolveFiltered(serverPersons)
                val diverged = hasListDiverged(previousScoped, filteredServer)
                setCachedPersons(
                    filteredServer,
                    authoritativeTreeId = treeId,
                    isAuthoritativeServerSnapshot = true
                )
                if (treeId.isNotBlank() && treeId != "default_tree") {
                    reconcileTreeMemberCount(treeId, filteredServer.size)
                }
                if (!dispatched || diverged) {
                    onSuccess(resolveFiltered(inMemoryPersonsCache ?: filteredServer))
                }
            }
            .addOnFailureListener {
                if (inMemoryPersonsCache != null) {
                    if (!dispatched) onSuccess(resolveFiltered(inMemoryPersonsCache!!))
                } else {
                    onFailure(it)
                }
            }
    }

    /**
     * FIX: Load ALL persons regardless of treeId.
     * Used for Privacy Controls and Family Records to ensure all members are shown.
     */
    fun getAllPersons(
        onSuccess: (List<Person>) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        var dispatched = false

        // 1. Instant in-memory cache dispatch (0ms)
        inMemoryPersonsCache?.let { cached ->
            if (cached.isNotEmpty()) {
                dispatched = true
                onSuccess(cached)
            }
        }

        // 2. Fast local disk cache dispatch (< 10ms)
        if (!dispatched) {
            db.collection("persons")
                .get(Source.CACHE)
                .addOnSuccessListener { cacheResult ->
                    if (!cacheResult.isEmpty) {
                        val diskCached = cacheResult.mapNotNull { doc ->
                            documentToPerson(doc)
                        }
                        if (diskCached.isNotEmpty()) {
                            setCachedPersons(diskCached)
                            dispatched = true
                            onSuccess(inMemoryPersonsCache ?: diskCached)
                        }
                    }
                }
                .addOnFailureListener { /* Disk cache miss handled by server query */ }
        }

        // 3. Server sync in background
        db.collection("persons")
            .get()
            .addOnSuccessListener { result ->
                val persons = result.mapNotNull { doc ->
                    documentToPerson(doc)
                }
                val diverged = hasListDiverged(inMemoryPersonsCache, persons)
                setCachedPersons(
                    persons,
                    authoritativeTreeId = null,
                    isAuthoritativeServerSnapshot = true
                )
                if (!dispatched || diverged) {
                    onSuccess(inMemoryPersonsCache ?: persons)
                }
            }
            .addOnFailureListener {
                if (inMemoryPersonsCache != null) {
                    if (!dispatched) onSuccess(inMemoryPersonsCache!!)
                } else {
                    onFailure(it)
                }
            }
    }

    /**
     * Attaches an active real-time Firestore collection snapshot listener to observe
     * member records continuously and broadcast updates.
     */
    fun listenToTreePersons(
        treeId: String? = null,
        onUpdate: (List<Person>) -> Unit,
        onError: (Exception) -> Unit = {}
    ): com.google.firebase.firestore.ListenerRegistration {
        val query: com.google.firebase.firestore.Query = if (!treeId.isNullOrBlank() && treeId != "default_tree") {
            db.collection("persons").whereEqualTo("treeId", treeId)
        } else {
            db.collection("persons")
        }
        return query
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    onError(error)
                    return@addSnapshotListener
                }
                if (snapshot != null) {
                    if (snapshot.metadata.isFromCache && snapshot.documents.isEmpty()) {
                        return@addSnapshotListener
                    }
                    val persons = snapshot.documents.mapNotNull { doc ->
                        documentToPerson(doc)
                    }
                    val filtered = when {
                        treeId.isNullOrBlank() -> emptyList()
                        treeId == "default_tree" -> persons.filter { it.treeId.isNullOrBlank() || it.treeId == "default_tree" }
                        else -> persons.filter { it.treeId == treeId }
                    }
                    val sanitized = sanitizeTreeRecords(filtered)
                    // Notify listener FIRST so CentralTreeSynchronizer can read oldList before cache is overwritten
                    onUpdate(sanitized)
                    setCachedPersons(
                        sanitized,
                        authoritativeTreeId = treeId,
                        isAuthoritativeServerSnapshot = !snapshot.metadata.isFromCache
                    )
                }
            }
    }

    fun updateParents(
        personId: String,
        motherId: String?,
        fatherId: String?,
        onSuccess: () -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        val trimmedPid = personId.trim()
        if (trimmedPid.isBlank()) {
            onFailure(IllegalArgumentException("Member ID cannot be empty"))
            return
        }
        val trimmedMid = motherId?.trim()?.ifEmpty { null }
        val trimmedFid = fatherId?.trim()?.ifEmpty { null }
        if (trimmedFid != null && trimmedMid != null && com.example.btproject2.engine.FamilyLinkValidator.isSameId(trimmedFid, trimmedMid)) {
            onFailure(IllegalArgumentException("The same person cannot be assigned as both Mother and Father."))
            return
        }
        val previousInCache = inMemoryPersonsCache?.find { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.id, trimmedPid) }
        val targetPerson = previousInCache ?: Person(id = trimmedPid)
        val all = getCachedPersons(targetPerson.treeId.ifBlank { null }).orEmpty()

        val treeMap = all.associateBy { it.id }.toMutableMap()
        treeMap[targetPerson.id] = targetPerson

        if (trimmedFid != null) {
            val fCheck = centralFamilyService.checkProposedRelationship(
                type = ProposedRelationshipType.BIOLOGICAL_PARENT,
                primaryPersonId = targetPerson.id,
                secondaryPersonId = trimmedFid,
                tree = treeMap,
                role = ParentRole.FATHER
            )
            if (!fCheck.isAllowed) {
                onFailure(IllegalArgumentException(fCheck.reason))
                return
            }
        }

        if (trimmedMid != null) {
            val mCheck = centralFamilyService.checkProposedRelationship(
                type = ProposedRelationshipType.BIOLOGICAL_PARENT,
                primaryPersonId = targetPerson.id,
                secondaryPersonId = trimmedMid,
                tree = treeMap,
                role = ParentRole.MOTHER
            )
            if (!mCheck.isAllowed) {
                onFailure(IllegalArgumentException(mCheck.reason))
                return
            }
        }

        val father = if (trimmedFid != null) all.find { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.id, trimmedFid) } else null
        val mother = if (trimmedMid != null) all.find { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.id, trimmedMid) } else null

        if (father != null && !isSameTreeOrUnscoped(targetPerson.treeId, father.treeId)) {
            onFailure(IllegalArgumentException("Cannot link family members from two different trees."))
            return
        }
        if (mother != null && !isSameTreeOrUnscoped(targetPerson.treeId, mother.treeId)) {
            onFailure(IllegalArgumentException("Cannot link family members from two different trees."))
            return
        }
        if (father != null && mother != null && !targetPerson.isVerifiedConsanguineousBirth) {
            val coCheck = com.example.btproject2.engine.FamilyLinkValidator.validateCoParents(father, mother, all)
            if (!coCheck.isValid) {
                onFailure(IllegalArgumentException(coCheck.errors.first().message))
                return
            }
        }
        if (father != null) {
            val fCheck = com.example.btproject2.engine.FamilyLinkValidator.validateParentChild(father, targetPerson, "father", all)
            if (!fCheck.isValid) {
                onFailure(IllegalArgumentException(fCheck.errors.first().message))
                return
            }
        }
        if (mother != null) {
            val mCheck = com.example.btproject2.engine.FamilyLinkValidator.validateParentChild(mother, targetPerson, "mother", all)
            if (!mCheck.isValid) {
                onFailure(IllegalArgumentException(mCheck.errors.first().message))
                return
            }
        }

        val optimisticUpdated = targetPerson.copy(motherId = trimmedMid, fatherId = trimmedFid)
        updatePersonInCache(optimisticUpdated)

        val targetRef = db.collection("persons").document(trimmedPid)
        val fatherRef = trimmedFid?.let { db.collection("persons").document(it) }
        val motherRef = trimmedMid?.let { db.collection("persons").document(it) }

        db.runTransaction { tx ->
            val targetSnap = tx.get(targetRef)
            val fatherSnap = fatherRef?.let { tx.get(it) }
            val motherSnap = motherRef?.let { tx.get(it) }

            val liveTarget = if (targetSnap.exists()) documentToPerson(targetSnap) else null
            if (liveTarget == null) {
                throw ConcurrentLinkConflictException("Someone else just removed this family member. Refresh your tree and try again.")
            }
            val liveFather = if (fatherSnap != null) {
                val parsed = if (fatherSnap.exists()) documentToPerson(fatherSnap) else null
                if (parsed == null) {
                    throw ConcurrentLinkConflictException("Someone else just removed the selected father. Refresh your tree and try again.")
                }
                if (!isSameTreeOrUnscoped(liveTarget.treeId, parsed.treeId)) {
                    throw IllegalArgumentException("Cannot link family members from two different trees.")
                }
                parsed
            } else null
            val liveMother = if (motherSnap != null) {
                val parsed = if (motherSnap.exists()) documentToPerson(motherSnap) else null
                if (parsed == null) {
                    throw ConcurrentLinkConflictException("Someone else just removed the selected mother. Refresh your tree and try again.")
                }
                if (!isSameTreeOrUnscoped(liveTarget.treeId, parsed.treeId)) {
                    throw IllegalArgumentException("Cannot link family members from two different trees.")
                }
                parsed
            } else null

            val now = System.currentTimeMillis()
            tx.set(
                targetRef,
                mapOf("motherId" to trimmedMid, "fatherId" to trimmedFid, "updatedAt" to now),
                SetOptions.merge()
            )
            Triple(
                liveTarget.copy(motherId = trimmedMid, fatherId = trimmedFid, updatedAt = now),
                liveFather,
                liveMother
            )
        }.addOnSuccessListener { (updated, liveFather, liveMother) ->
            updatePersonInCache(updated)
            if (liveFather != null) {
                CentralTreeSynchronizer.getInstance().notifyParentChildChanged(
                    child = updated,
                    parent = liveFather,
                    role = "father",
                    sourceScreen = "updateParents"
                )
            }
            if (liveMother != null) {
                CentralTreeSynchronizer.getInstance().notifyParentChildChanged(
                    child = updated,
                    parent = liveMother,
                    role = "mother",
                    sourceScreen = "updateParents"
                )
            }
            reconcileTreeConsanguineousBirthFlags(updated.treeId, sourceScreen = "updateParents")
            onSuccess()
        }.addOnFailureListener {
            if (previousInCache != null) {
                updatePersonInCache(previousInCache, allowBlankOverwrite = true)
            } else {
                removePersonFromCache(trimmedPid)
            }
            onFailure(it)
        }
    }

    private fun updateParentSlot(
        personId: String,
        parentId: String?,
        role: ParentRole,
        relationshipType: String,
        sourceScreen: String,
        emitAdoptiveDirectly: Boolean = true,
        allowSpouseCoParent: Boolean = false,
        optFillMiddleName: String? = null,
        isVerifiedConsanguineousBirth: Boolean = false,
        consanguineousParentageNote: String = "",
        onSuccess: () -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        enqueueLinkMutation { done ->
            updateParentSlotInternal(
                personId = personId,
                parentId = parentId,
                role = role,
                relationshipType = relationshipType,
                sourceScreen = sourceScreen,
                emitAdoptiveDirectly = emitAdoptiveDirectly,
                allowSpouseCoParent = allowSpouseCoParent,
                optFillMiddleName = optFillMiddleName,
                isVerifiedConsanguineousBirth = isVerifiedConsanguineousBirth,
                consanguineousParentageNote = consanguineousParentageNote,
                onSuccess = {
                    done()
                    onSuccess()
                },
                onFailure = { err ->
                    done()
                    onFailure(err)
                }
            )
        }
    }

    private fun updateParentSlotInternal(
        personId: String,
        parentId: String?,
        role: ParentRole,
        relationshipType: String,
        sourceScreen: String,
        emitAdoptiveDirectly: Boolean = true,
        allowSpouseCoParent: Boolean = false,
        optFillMiddleName: String? = null,
        isVerifiedConsanguineousBirth: Boolean = false,
        consanguineousParentageNote: String = "",
        onSuccess: () -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        val trimmedPid = personId.trim()
        if (trimmedPid.isBlank()) {
            onFailure(IllegalArgumentException("Member ID cannot be empty"))
            return
        }
        val trimmedParentId = parentId?.trim()?.ifEmpty { null }
        val normalizedRelType = when {
            trimmedParentId == null -> ""
            relationshipType.equals("Adoptive", ignoreCase = true) ||
                relationshipType.equals("Adopted", ignoreCase = true) -> "Adoptive"
            relationshipType.isBlank() -> "Biological"
            else -> relationshipType.trim()
        }
        val isFather = role == ParentRole.FATHER
        val roleStr = if (isFather) "father" else "mother"
        val existing = inMemoryPersonsCache?.find { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.id, trimmedPid) }
        val all = getCachedPersons(existing?.treeId?.ifBlank { null }).orEmpty()

        if (trimmedParentId != null && existing != null) {
            val effectiveVerifiedConsang = existing.isVerifiedConsanguineousBirth || isVerifiedConsanguineousBirth
            val existingWithRel = if (isFather) {
                existing.copy(
                    fatherRelationshipType = normalizedRelType,
                    isVerifiedConsanguineousBirth = effectiveVerifiedConsang,
                    consanguineousParentageNote = consanguineousParentageNote.ifBlank { existing.consanguineousParentageNote }
                )
            } else {
                existing.copy(
                    motherRelationshipType = normalizedRelType,
                    isVerifiedConsanguineousBirth = effectiveVerifiedConsang,
                    consanguineousParentageNote = consanguineousParentageNote.ifBlank { existing.consanguineousParentageNote }
                )
            }
            val treeMap = all.associateBy { it.id }.toMutableMap()
            treeMap[existingWithRel.id] = existingWithRel
            val type = if (normalizedRelType.equals("Adoptive", ignoreCase = true)) {
                ProposedRelationshipType.ADOPTIVE_PARENT
            } else {
                ProposedRelationshipType.BIOLOGICAL_PARENT
            }
            val serviceCheck = centralFamilyService.checkProposedRelationship(
                type = type,
                primaryPersonId = existingWithRel.id,
                secondaryPersonId = trimmedParentId,
                tree = treeMap,
                role = role,
                allowSpouseCoParent = allowSpouseCoParent
            )
            if (!serviceCheck.isAllowed) {
                onFailure(IllegalArgumentException(serviceCheck.reason))
                return
            }

            val proposedParent = all.find { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.id, trimmedParentId) }
            if (proposedParent != null && !isSameTreeOrUnscoped(existing.treeId, proposedParent.treeId)) {
                onFailure(IllegalArgumentException("Cannot link family members from two different trees."))
                return
            }
            val otherParentId = if (isFather) existing.motherId else existing.fatherId
            val otherParent = all.find { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.id, otherParentId) }
            if (proposedParent != null && otherParent != null && !effectiveVerifiedConsang) {
                val f = if (isFather) proposedParent else otherParent
                val m = if (isFather) otherParent else proposedParent
                val coCheck = com.example.btproject2.engine.FamilyLinkValidator.validateCoParents(f, m, all)
                if (!coCheck.isValid) {
                    onFailure(IllegalArgumentException(coCheck.errors.first().message))
                    return
                }
            }
            if (proposedParent != null) {
                val pCheck = com.example.btproject2.engine.FamilyLinkValidator.validateParentChild(
                    parent = proposedParent,
                    child = existingWithRel,
                    role = roleStr,
                    allPersons = all,
                    checkCoParents = !effectiveVerifiedConsang,
                    incomingRelationshipType = normalizedRelType,
                    allowConsanguineousParentageReview = effectiveVerifiedConsang
                )
                if (!pCheck.isValid) {
                    onFailure(IllegalArgumentException(pCheck.errors.first().message))
                    return
                }
            }
        }

        val optimisticMiddle = if (
            trimmedParentId != null &&
            !optFillMiddleName.isNullOrBlank() &&
            existing?.middleName.isNullOrBlank()
        ) {
            PhilippineNameRules.toTitleCaseName(optFillMiddleName)
        } else {
            null
        }
        val optimisticNow = maxOf(System.currentTimeMillis(), (existing?.updatedAt ?: 0L) + 1L)
        val optimistic = (existing ?: Person(id = trimmedPid)).let { base ->
            val midVal = optimisticMiddle ?: base.middleName
            val clearConsang = trimmedParentId == null && base.isVerifiedConsanguineousBirth
            val finalConsangFlag = when {
                clearConsang -> false
                isVerifiedConsanguineousBirth && trimmedParentId != null -> true
                else -> base.isVerifiedConsanguineousBirth
            }
            val finalConsangNote = when {
                clearConsang -> ""
                isVerifiedConsanguineousBirth && trimmedParentId != null ->
                    consanguineousParentageNote.ifBlank { base.consanguineousParentageNote }
                else -> base.consanguineousParentageNote
            }
            if (isFather) {
                base.copy(
                    fatherId = trimmedParentId,
                    fatherRelationshipType = normalizedRelType,
                    middleName = midVal,
                    isVerifiedConsanguineousBirth = finalConsangFlag,
                    consanguineousParentageNote = finalConsangNote,
                    updatedAt = optimisticNow
                )
            } else {
                base.copy(
                    motherId = trimmedParentId,
                    motherRelationshipType = normalizedRelType,
                    middleName = midVal,
                    isVerifiedConsanguineousBirth = finalConsangFlag,
                    consanguineousParentageNote = finalConsangNote,
                    updatedAt = optimisticNow
                )
            }
        }
        updatePersonInCache(optimistic, allowBlankOverwrite = true)

        val childRef = db.collection("persons").document(trimmedPid)
        val parentRef = trimmedParentId?.let { db.collection("persons").document(it) }

        db.runTransaction { tx ->
            val childSnap = tx.get(childRef)
            val parentSnap = parentRef?.let { tx.get(it) }

            val liveChild = if (childSnap.exists()) documentToPerson(childSnap) else null
            if (liveChild == null) {
                throw ConcurrentLinkConflictException("Someone else just removed this family member. Refresh your tree and try again.")
            }
            val liveParent = if (parentSnap != null) {
                val parsed = if (parentSnap.exists()) documentToPerson(parentSnap) else null
                if (parsed == null) {
                    throw ConcurrentLinkConflictException("Someone else just removed the selected parent. Refresh your tree and try again.")
                }
                if (!isSameTreeOrUnscoped(liveChild.treeId, parsed.treeId)) {
                    throw IllegalArgumentException("Cannot link family members from two different trees.")
                }
                parsed
            } else null

            if (sourceScreen == "setChildParent" && trimmedParentId != null) {
                val liveSlot = if (isFather) liveChild.fatherId else liveChild.motherId
                if (!liveSlot.isNullOrBlank() && !com.example.btproject2.engine.FamilyLinkValidator.isSameId(liveSlot, trimmedParentId)) {
                    throw ConcurrentLinkConflictException(
                        "Someone else just assigned a $roleStr to ${liveChild.standardDisplayName}. Refresh your tree and try again."
                    )
                }
            }

            val now = maxOf(System.currentTimeMillis(), maxOf(liveChild.updatedAt, optimisticNow) + 1L)
            val idField = if (isFather) "fatherId" else "motherId"
            val relField = if (isFather) "fatherRelationshipType" else "motherRelationshipType"
            val clearConsang = trimmedParentId == null && liveChild.isVerifiedConsanguineousBirth
            val setConsang = trimmedParentId != null && isVerifiedConsanguineousBirth
            val resolvedConsangFlag = when {
                clearConsang -> false
                setConsang -> true
                else -> liveChild.isVerifiedConsanguineousBirth
            }
            val resolvedConsangNote = when {
                clearConsang -> ""
                setConsang -> consanguineousParentageNote.ifBlank { liveChild.consanguineousParentageNote }
                else -> liveChild.consanguineousParentageNote
            }
            val updates = mutableMapOf<String, Any?>(
                idField to trimmedParentId,
                relField to normalizedRelType,
                "updatedAt" to now
            )
            if (clearConsang || setConsang) {
                updates["isVerifiedConsanguineousBirth"] = resolvedConsangFlag
                updates["consanguineousParentageNote"] = resolvedConsangNote
            }
            val formattedOptMid = if (
                trimmedParentId != null &&
                !optFillMiddleName.isNullOrBlank() &&
                liveChild.middleName.isBlank()
            ) {
                PhilippineNameRules.toTitleCaseName(optFillMiddleName).takeIf { it.isNotBlank() }
            } else null
            if (formattedOptMid != null) {
                updates["middleName"] = formattedOptMid
            }

            tx.set(
                childRef,
                updates,
                SetOptions.merge()
            )
            val finalMiddle = formattedOptMid ?: liveChild.middleName
            val updatedChild = if (isFather) {
                liveChild.copy(
                    fatherId = trimmedParentId,
                    fatherRelationshipType = normalizedRelType,
                    middleName = finalMiddle,
                    isVerifiedConsanguineousBirth = resolvedConsangFlag,
                    consanguineousParentageNote = resolvedConsangNote,
                    updatedAt = now
                )
            } else {
                liveChild.copy(
                    motherId = trimmedParentId,
                    motherRelationshipType = normalizedRelType,
                    middleName = finalMiddle,
                    isVerifiedConsanguineousBirth = resolvedConsangFlag,
                    consanguineousParentageNote = resolvedConsangNote,
                    updatedAt = now
                )
            }
            Pair(updatedChild, liveParent)
        }.addOnSuccessListener { (updated, parentObj) ->
            updatePersonInCache(updated, allowBlankOverwrite = true)
            if (normalizedRelType.equals("Adoptive", ignoreCase = true)) {
                if (!emitAdoptiveDirectly) {
                    CentralTreeSynchronizer.getInstance().notifyParentChildChanged(
                        child = updated,
                        parent = parentObj,
                        role = roleStr,
                        isRemoval = (trimmedParentId == null),
                        sourceScreen = sourceScreen
                    )
                }
                CentralTreeSynchronizer.getInstance().notifyAdoptiveChanged(
                    child = updated,
                    parent = parentObj,
                    role = roleStr,
                    isRemoval = (trimmedParentId == null),
                    sourceScreen = sourceScreen
                )
            } else {
                CentralTreeSynchronizer.getInstance().notifyParentChildChanged(
                    child = updated,
                    parent = parentObj,
                    role = roleStr,
                    isRemoval = (trimmedParentId == null),
                    sourceScreen = sourceScreen
                )
            }
            reconcileTreeConsanguineousBirthFlags(updated.treeId, sourceScreen = sourceScreen)
            onSuccess()
        }.addOnFailureListener {
            if (existing != null) {
                updatePersonInCache(existing, allowBlankOverwrite = true)
            } else {
                removePersonFromCache(trimmedPid)
            }
            onFailure(it)
        }
    }

    fun updateFather(
        personId: String,
        fatherId: String?,
        relationshipType: String = "Biological",
        onSuccess: () -> Unit,
        onFailure: (Exception) -> Unit,
        isVerifiedConsanguineousBirth: Boolean = false,
        consanguineousParentageNote: String = ""
    ) {
        updateParentSlot(
            personId = personId,
            parentId = fatherId,
            role = ParentRole.FATHER,
            relationshipType = relationshipType,
            sourceScreen = "updateFather",
            isVerifiedConsanguineousBirth = isVerifiedConsanguineousBirth,
            consanguineousParentageNote = consanguineousParentageNote,
            onSuccess = onSuccess,
            onFailure = onFailure
        )
    }

    fun updateMother(
        personId: String,
        motherId: String?,
        relationshipType: String = "Biological",
        onSuccess: () -> Unit,
        onFailure: (Exception) -> Unit,
        isVerifiedConsanguineousBirth: Boolean = false,
        consanguineousParentageNote: String = ""
    ) {
        updateParentSlot(
            personId = personId,
            parentId = motherId,
            role = ParentRole.MOTHER,
            relationshipType = relationshipType,
            sourceScreen = "updateMother",
            isVerifiedConsanguineousBirth = isVerifiedConsanguineousBirth,
            consanguineousParentageNote = consanguineousParentageNote,
            onSuccess = onSuccess,
            onFailure = onFailure
        )
    }

    fun loadEntireTree(
        treeId: String,
        onSuccess: (Map<String, Person>) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        // 1. Instant in-memory cache dispatch (0ms)
        inMemoryPersonsCache?.let { cached ->
            if (cached.isNotEmpty()) {
                val filtered = if (treeId.isEmpty()) {
                    emptyList()
                } else if (treeId == "default_tree") {
                    cached.filter { it.treeId.isEmpty() || it.treeId == "default_tree" }
                } else {
                    cached.filter { it.treeId == treeId }
                }
                onSuccess(filtered.associateBy { it.id })
                return
            }
        }

        db.collection("persons")
            .whereEqualTo("treeId", treeId)
            .get()
            .addOnSuccessListener { result ->
                val personMap = mutableMapOf<String, Person>()
                for (doc in result) {
                    val person = documentToPerson(doc)
                    if (person != null) {
                        personMap[doc.id] = person
                    }
                }
                onSuccess(personMap)
            }
            .addOnFailureListener {
                val fallbackCached = getCachedPersons(treeId).orEmpty()
                if (fallbackCached.isNotEmpty()) {
                    onSuccess(fallbackCached.associateBy { it.id })
                    return@addOnFailureListener
                }
                onFailure(it)
            }
    }

    fun updatePerson(
        person: Person,
        onSuccess: () -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        if (person.id.isBlank()) {
            onFailure(IllegalArgumentException("Member ID cannot be empty"))
            return
        }
        val cleanInput = person.copy(
            id = person.id.trim(),
            treeId = person.treeId.trim(),
            fatherId = person.fatherId?.trim()?.ifEmpty { null },
            motherId = person.motherId?.trim()?.ifEmpty { null },
            adoptiveFatherId = person.adoptiveFatherId?.trim()?.ifEmpty { null },
            adoptiveMotherId = person.adoptiveMotherId?.trim()?.ifEmpty { null },
            spouseId = person.spouseId?.trim()?.ifEmpty { null },
            fatherRelationshipType = person.fatherRelationshipType.trim(),
            motherRelationshipType = person.motherRelationshipType.trim(),
            formerSpouseIds = person.formerSpouseIds.mapNotNull { it.trim().ifEmpty { null } }.distinct()
        )
        val plan = planPersonUpdate(cleanInput, inMemoryPersonsCache.orEmpty())
        val now = System.currentTimeMillis()
        val personToSave = plan.personToSave.copy(updatedAt = now)
        val effectiveMaritalStatus = personToSave.maritalStatus

        val all = getCachedPersons(personToSave.treeId.ifBlank { null }).orEmpty()
        val globalAll = inMemoryPersonsCache.orEmpty()

        // Cross-tree & Parent/Co-Parent Validation
        if (!personToSave.fatherId.isNullOrBlank() && !personToSave.motherId.isNullOrBlank() &&
            com.example.btproject2.engine.FamilyLinkValidator.isSameId(personToSave.fatherId, personToSave.motherId)
        ) {
            onFailure(IllegalArgumentException("The same person cannot be assigned as both Mother and Father."))
            return
        }
        val father = personToSave.fatherId?.let { fid ->
            all.find { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.id, fid) }
                ?: globalAll.find { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.id, fid) }
        }
        val mother = personToSave.motherId?.let { mid ->
            all.find { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.id, mid) }
                ?: globalAll.find { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.id, mid) }
        }
        val adoptiveFather = personToSave.adoptiveFatherId?.let { afid ->
            all.find { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.id, afid) }
                ?: globalAll.find { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.id, afid) }
        }
        val adoptiveMother = personToSave.adoptiveMotherId?.let { amid ->
            all.find { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.id, amid) }
                ?: globalAll.find { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.id, amid) }
        }
        val spouseGlobal = personToSave.spouseId?.let { sid ->
            globalAll.find { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.id, sid) }
        }
        if ((father != null && !isSameTreeOrUnscoped(personToSave.treeId, father.treeId)) ||
            (mother != null && !isSameTreeOrUnscoped(personToSave.treeId, mother.treeId)) ||
            (adoptiveFather != null && !isSameTreeOrUnscoped(personToSave.treeId, adoptiveFather.treeId)) ||
            (adoptiveMother != null && !isSameTreeOrUnscoped(personToSave.treeId, adoptiveMother.treeId)) ||
            (spouseGlobal != null && !isSameTreeOrUnscoped(personToSave.treeId, spouseGlobal.treeId))
        ) {
            onFailure(IllegalArgumentException("Cannot link family members from two different trees."))
            return
        }
        if (father != null) {
            val fCheck = com.example.btproject2.engine.FamilyLinkValidator.validateParentChild(father, personToSave, "father", all)
            if (!fCheck.isValid) {
                onFailure(IllegalArgumentException(fCheck.errors.first().message))
                return
            }
        }
        if (mother != null) {
            val mCheck = com.example.btproject2.engine.FamilyLinkValidator.validateParentChild(mother, personToSave, "mother", all)
            if (!mCheck.isValid) {
                onFailure(IllegalArgumentException(mCheck.errors.first().message))
                return
            }
        }
        if (adoptiveFather != null) {
            val afCheck = com.example.btproject2.engine.FamilyLinkValidator.validateAdoptiveParentSlot(
                adoptiveFather, personToSave, "adoptive father", all
            )
            if (!afCheck.isValid) {
                onFailure(IllegalArgumentException(afCheck.errors.first().message))
                return
            }
        }
        if (adoptiveMother != null) {
            val amCheck = com.example.btproject2.engine.FamilyLinkValidator.validateAdoptiveParentSlot(
                adoptiveMother, personToSave, "adoptive mother", all
            )
            if (!amCheck.isValid) {
                onFailure(IllegalArgumentException(amCheck.errors.first().message))
                return
            }
        }
        val bothBioCoParents = !personToSave.fatherRelationshipType.equals("Adoptive", ignoreCase = true) &&
            !personToSave.fatherRelationshipType.equals("Step", ignoreCase = true) &&
            !personToSave.motherRelationshipType.equals("Adoptive", ignoreCase = true) &&
            !personToSave.motherRelationshipType.equals("Step", ignoreCase = true)
        if (father != null && mother != null && bothBioCoParents && !personToSave.isVerifiedConsanguineousBirth) {
            val coCheck = com.example.btproject2.engine.FamilyLinkValidator.validateCoParents(father, mother, all)
            if (!coCheck.isValid) {
                onFailure(IllegalArgumentException(coCheck.errors.first().message))
                return
            }
        }

        // Downward Validation Gate: ensure editing birthDate/deathDate/gender never breaks any existing child's
        // 12-year biological minimum gap, multi-generation 12*N gap, or RA 11642 adoptive rule.
        val downwardCheck = com.example.btproject2.engine.FamilyLinkValidator
            .validateDownwardChildrenForPersonUpdate(personToSave, all)
        if (!downwardCheck.isValid) {
            onFailure(IllegalArgumentException(downwardCheck.errors.first().message))
            return
        }

        // Pre-flight Central Validation Service Check for Spouse
        if (!personToSave.spouseId.isNullOrBlank()) {
            val spouseCandidate = all.find { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.id, personToSave.spouseId) } ?: Person(id = personToSave.spouseId)
            val effMDate = com.example.btproject2.engine.FamilyLinkValidator.resolveEffectiveMarriageDateForSpouseProposal(
                subject = personToSave,
                candidate = spouseCandidate,
                explicitMarriageDate = personToSave.marriageDate.takeIf { it.isNotBlank() }
            )
            val treeMap = all.associateBy { it.id }.toMutableMap()
            treeMap[personToSave.id] = com.example.btproject2.engine.FamilyLinkValidator.sanitizePersonForFreshSpouseProposal(personToSave, spouseCandidate.id, effMDate)
            treeMap[spouseCandidate.id] = com.example.btproject2.engine.FamilyLinkValidator.sanitizePersonForFreshSpouseProposal(spouseCandidate, personToSave.id, effMDate)
            val sValidation = centralFamilyService.checkProposedRelationship(
                type = ProposedRelationshipType.SPOUSE,
                primaryPersonId = personToSave.id,
                secondaryPersonId = personToSave.spouseId,
                tree = treeMap
            )
            if (!sValidation.isAllowed) {
                val msg = com.example.btproject2.utils.SpouseValidationMessageHelper.formatErrorMessage(personToSave, spouseCandidate, sValidation)
                onFailure(IllegalArgumentException(msg))
                return
            }
        }

        // Phase 1: single atomic batch (profile + legacy vital fields + surviving spouse status).
        val personRef = db.collection("persons").document(personToSave.id)
        val encryptedForCloud = com.example.btproject2.utils.KinTraceCryptoEngine.encryptPersonForCloud(personToSave)
        val cloudVitalUpdates = plan.vitalUpdates.toMutableMap().apply {
            put("updatedAt", now)
            if (!personToSave.isLiving) {
                put("deathPlace", encryptedForCloud.deathPlace)
                put("placeOfDeath", encryptedForCloud.deathPlace)
            }
        }
        val batch = db.batch()
        batch.set(personRef, encryptedForCloud)
        batch.update(personRef, cloudVitalUpdates)
        plan.partnerStatusUpdate?.let { (partner, status) ->
            batch.update(
                db.collection("persons").document(partner.id),
                mapOf("maritalStatus" to status, "updatedAt" to now)
            )
        }

        batch.commit()
            .addOnSuccessListener {
                updatePersonInCache(personToSave, allowBlankOverwrite = true)
                touchTreeUpdatedAt(personToSave.treeId, now)
                CentralTreeSynchronizer.getInstance().notifyProfileEdited(personToSave, sourceScreen = "updatePerson")
                reconcileTreeConsanguineousBirthFlags(personToSave.treeId, sourceScreen = "updatePerson")

                plan.partnerStatusUpdate?.let { (partner, status) ->
                    val updatedPartner = partner.copy(maritalStatus = status, updatedAt = now)
                    updatePersonInCache(updatedPartner)
                    CentralTreeSynchronizer.getInstance().notifyRelationshipMetadataChanged(
                        personA = updatedPartner,
                        personB = personToSave,
                        metadataFields = setOf("maritalStatus"),
                        sourceScreen = "updatePerson"
                    )
                }

                if (!personToSave.spouseId.isNullOrBlank()) {
                    updateSpouse(
                        personToSave.id,
                        personToSave.spouseId,
                        effectiveMaritalStatus,
                        marriageDate = personToSave.marriageDate,
                        onSuccess = onSuccess,
                        onFailure = onFailure
                    )
                } else if (plan.hasExSpouse) {
                    updateSpouse(personToSave.id, null, "Single", marriageDate = "", onSuccess = onSuccess, onFailure = onFailure)
                } else {
                    onSuccess()
                }
            }
            .addOnFailureListener { onFailure(it) }
    }

    /**
     * Atomically updates Birth Order / Multiple-Birth metadata for one or more siblings in a single
     * Firestore WriteBatch, refreshes the local cache, and broadcasts a live refresh via [CentralTreeSynchronizer].
     */
    fun updateSiblingBirthOrders(
        treeId: String,
        updatesByPersonId: Map<String, Person>,
        onSuccess: () -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        if (updatesByPersonId.isEmpty()) {
            onSuccess()
            return
        }
        val now = System.currentTimeMillis()
        val batch = db.batch()
        val updatedList = mutableListOf<Person>()
        for ((pid, p) in updatesByPersonId) {
            val cleanId = pid.trim()
            if (cleanId.isEmpty()) continue
            val cleanType = p.birthType.trim().ifEmpty { "Single" }
            val isMulti = !cleanType.equals("Single", ignoreCase = true)
            val cleanMultiOrder = if (isMulti) p.multipleBirthOrder?.takeIf { it > 0 } else null
            val cleanIdentical = isMulti && p.isIdenticalTwin
            val cleanTwinGroup = if (isMulti) p.twinGroupId.trim() else ""
            val cleanBirthOrder = p.birthOrder?.takeIf { it > 0 }

            val fields = hashMapOf<String, Any?>(
                "birthOrder" to cleanBirthOrder,
                "birthType" to cleanType,
                "multipleBirthOrder" to cleanMultiOrder,
                "twinGroupId" to cleanTwinGroup,
                "isIdenticalTwin" to cleanIdentical,
                "updatedAt" to now
            )
            batch.set(
                db.collection("persons").document(cleanId),
                fields,
                com.google.firebase.firestore.SetOptions.merge()
            )
            updatedList.add(
                p.copy(
                    birthOrder = cleanBirthOrder,
                    birthType = cleanType,
                    multipleBirthOrder = cleanMultiOrder,
                    twinGroupId = cleanTwinGroup,
                    isIdenticalTwin = cleanIdentical,
                    updatedAt = now
                )
            )
        }

        batch.commit()
            .addOnSuccessListener {
                updatedList.forEach { updatePersonInCache(it, allowBlankOverwrite = true) }
                if (treeId.isNotBlank()) touchTreeUpdatedAt(treeId, now)
                updatedList.firstOrNull()?.let { first ->
                    CentralTreeSynchronizer.getInstance().notifyProfileEdited(
                        first,
                        sourceScreen = "updateSiblingBirthOrders"
                    )
                }
                onSuccess()
            }
            .addOnFailureListener { onFailure(it) }
    }

    /**
     * Atomically updates a person's vital status (isLiving, deathDate, deathPlace),
     * auto-updates surviving spouse marital status, persists to Cloud Firestore,
     * refreshes local cache, and notifies CentralTreeSynchronizer.
     */
    fun updateVitalStatus(
        personId: String,
        isLiving: Boolean,
        deathDate: String = "",
        deathPlace: String = "",
        hasTimelineConflict: Boolean = false,
        onSuccess: (Person) -> Unit = {},
        onFailure: (Exception) -> Unit = {}
    ) {
        val trimmedId = personId.trim()
        val existing = inMemoryPersonsCache?.find { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.id, trimmedId) }
        if (existing != null && (existing.deathDate.isNotBlank() || existing.deathPlace.isNotBlank())) {
            rememberPassingDetails(existing.id, existing.deathDate, existing.deathPlace)
        }
        val all = getCachedPersons(existing?.treeId?.ifBlank { null }).orEmpty()
        val effectiveDeathDate = if (isLiving) "" else deathDate.trim()
        val effectiveDeathPlace = if (isLiving) "" else deathPlace.trim()
        if (!isLiving && (effectiveDeathDate.isNotBlank() || effectiveDeathPlace.isNotBlank())) {
            rememberPassingDetails(trimmedId, effectiveDeathDate, effectiveDeathPlace)
        }

        val batch = db.batch()
        val personRef = db.collection("persons").document(trimmedId)
        val personUpdates = mutableMapOf<String, Any>(
            "isLiving" to isLiving,
            "living" to isLiving,
            "isDeceased" to !isLiving,
            "living_status" to if (isLiving) "Living" else "Deceased",
            "deathDate" to effectiveDeathDate,
            "deathPlace" to effectiveDeathPlace,
            "dateOfDeath" to effectiveDeathDate,
            "placeOfDeath" to effectiveDeathPlace,
            "hasTimelineConflict" to hasTimelineConflict,
            "updatedAt" to System.currentTimeMillis()
        )
        batch.set(personRef, personUpdates, com.google.firebase.firestore.SetOptions.merge())

        val updatedPerson = (existing ?: Person(id = trimmedId)).copy(
            isLiving = isLiving,
            deathDate = effectiveDeathDate,
            deathPlace = effectiveDeathPlace,
            hasTimelineConflict = hasTimelineConflict,
            updatedAt = System.currentTimeMillis()
        )

        val cacheUpdates = mutableListOf(updatedPerson)
        var spouseToNotify: Pair<Person, Person>? = null

        // Surviving spouse automatic status handling
        val spouseId = updatedPerson.spouseId ?: all.find {
            com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.spouseId, trimmedId)
        }?.id

        if (!spouseId.isNullOrBlank()) {
            val spouse = all.find { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.id, spouseId) }
            val isCurrentActiveSpouse = spouse != null &&
                (spouse.spouseId.isNullOrBlank() || com.example.btproject2.engine.FamilyLinkValidator.isSameId(spouse.spouseId, trimmedId)) &&
                !spouse.formerSpouseIds.any { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it, trimmedId) }
            if (isCurrentActiveSpouse && spouse != null && spouse.isLiving) {
                val targetMaritalStatus = if (!isLiving) "Widowed" else "Married"
                if (!spouse.maritalStatus.equals(targetMaritalStatus, ignoreCase = true)) {
                    val spouseRef = db.collection("persons").document(spouse.id)
                    batch.set(spouseRef, mapOf(
                        "maritalStatus" to targetMaritalStatus,
                        "updatedAt" to System.currentTimeMillis()
                    ), com.google.firebase.firestore.SetOptions.merge())

                    val updatedSpouse = spouse.copy(maritalStatus = targetMaritalStatus, updatedAt = System.currentTimeMillis())
                    cacheUpdates.add(updatedSpouse)
                    spouseToNotify = Pair(updatedSpouse, updatedPerson)
                }
            }
        }

        batch.commit()
            .addOnSuccessListener {
                for (p in cacheUpdates) {
                    updatePersonInCache(p)
                }
                spouseToNotify?.let { (sp, pri) ->
                    CentralTreeSynchronizer.getInstance().notifyRelationshipMetadataChanged(
                        personA = sp,
                        personB = pri,
                        metadataFields = setOf("maritalStatus"),
                        sourceScreen = "updateVitalStatus"
                    )
                }
                CentralTreeSynchronizer.getInstance().notifyProfileEdited(
                    updatedPerson,
                    previousPerson = existing,
                    sourceScreen = "updateVitalStatus"
                )
                onSuccess(updatedPerson)
            }
            .addOnFailureListener { onFailure(it) }
    }

    fun updatePersonPhoto(
        personId: String,
        photoBase64: String,
        photoUri: String,
        onSuccess: () -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        val updates = mapOf(
            "photoBase64" to photoBase64,
            "photoUri" to photoUri
        )
        db.collection("persons").document(personId)
            .update(updates)
            .addOnSuccessListener {
                inMemoryPersonsCache = inMemoryPersonsCache?.map {
                    if (it.id == personId) it.copy(photoBase64 = photoBase64, photoUri = photoUri) else it
                }
                val p = inMemoryPersonsCache?.find { it.id == personId } ?: Person(id = personId, photoBase64 = photoBase64, photoUri = photoUri)
                CentralTreeSynchronizer.getInstance().notifyProfileEdited(p, sourceScreen = "updatePersonPhoto")
                onSuccess()
            }
            .addOnFailureListener { onFailure(it) }
    }

    fun attachDocument(
        personId: String,
        document: com.example.btproject2.models.AttachedDocument,
        onSuccess: () -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        getPerson(personId,
            onSuccess = { p ->
                if (p == null) {
                    onFailure(Exception("Person not found"))
                    return@getPerson
                }
                val existingBase64Len = p.documents.sumOf { it.fileBase64.length }
                val safeDoc = if (document.fileBase64.isNotEmpty() &&
                    (document.fileBase64.length > 260_000 || existingBase64Len + document.fileBase64.length > 450_000)
                ) {
                    document.copy(fileBase64 = "")
                } else {
                    document
                }
                val updatedDocs = p.documents + safeDoc
                val now = System.currentTimeMillis()
                db.collection("persons").document(personId)
                    .update(mapOf("documents" to updatedDocs, "updatedAt" to now))
                    .addOnSuccessListener {
                        val updatedPerson = p.copy(documents = updatedDocs, updatedAt = now)
                        inMemoryPersonsCache = inMemoryPersonsCache?.map {
                            if (com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.id, personId)) updatedPerson else it
                        }
                        CentralTreeSynchronizer.getInstance().notifyProfileEdited(
                            updatedPerson = updatedPerson,
                            previousPerson = p,
                            sourceScreen = "attachDocument"
                        )
                        onSuccess()
                    }
                    .addOnFailureListener { onFailure(it) }
            },
            onFailure = { onFailure(it) }
        )
    }

    fun removeDocument(
        personId: String,
        documentId: String,
        onSuccess: () -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        getPerson(personId,
            onSuccess = { p ->
                if (p == null) {
                    onFailure(Exception("Person not found"))
                    return@getPerson
                }
                val updatedDocs = p.documents.filter { it.id != documentId }
                val now = System.currentTimeMillis()
                db.collection("persons").document(personId)
                    .update(mapOf("documents" to updatedDocs, "updatedAt" to now))
                    .addOnSuccessListener {
                        val updatedPerson = p.copy(documents = updatedDocs, updatedAt = now)
                        inMemoryPersonsCache = inMemoryPersonsCache?.map {
                            if (com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.id, personId)) updatedPerson else it
                        }
                        CentralTreeSynchronizer.getInstance().notifyProfileEdited(
                            updatedPerson = updatedPerson,
                            previousPerson = p,
                            sourceScreen = "removeDocument"
                        )
                        onSuccess()
                    }
                    .addOnFailureListener { onFailure(it) }
            },
            onFailure = { onFailure(it) }
        )
    }

    /**
     * Persists offline PSA Municipal Form No. 102 reference validation results atomically to
     * Cloud Firestore (encrypting sensitive registry number and RA 9048 clerical spelling notes
     * via AES-256-GCM), optionally updating an adopted name spelling or attaching an optional
     * archival document copy, and notifies [CentralTreeSynchronizer] across all open screens.
     */
    fun updateBirthCertVerification(
        personId: String,
        verificationStatus: String,
        registryNo: String = "",
        spellingNote: String = "",
        photoStored: Boolean = false,
        adoptedFirstName: String? = null,
        adoptedLastName: String? = null,
        optionalDocument: com.example.btproject2.models.AttachedDocument? = null,
        onSuccess: (Person) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        getPerson(
            personId = personId,
            onSuccess = { p ->
                if (p == null) {
                    onFailure(Exception("Member record not found"))
                    return@getPerson
                }
                val now = System.currentTimeMillis()
                val nextFirst = adoptedFirstName?.trim()?.takeIf { it.isNotEmpty() } ?: p.firstName
                val nextLast = adoptedLastName?.trim()?.takeIf { it.isNotEmpty() } ?: p.lastName
                val nextDocs = if (optionalDocument != null) {
                    val existingBase64Len = p.documents.sumOf { it.fileBase64.length }
                    val safeDoc = if (optionalDocument.fileBase64.isNotEmpty() &&
                        (optionalDocument.fileBase64.length > 260_000 || existingBase64Len + optionalDocument.fileBase64.length > 450_000)
                    ) {
                        optionalDocument.copy(fileBase64 = "")
                    } else {
                        optionalDocument
                    }
                    p.documents + safeDoc
                } else {
                    p.documents
                }

                val encRegistry = com.example.btproject2.utils.KinTraceCryptoEngine.encryptField(registryNo.trim(), p.treeId)
                val encNote = com.example.btproject2.utils.KinTraceCryptoEngine.encryptField(spellingNote.trim(), p.treeId)

                val updates = hashMapOf<String, Any>(
                    "firstName" to nextFirst,
                    "lastName" to nextLast,
                    "birthCertVerificationStatus" to verificationStatus.trim().ifEmpty { "NONE" },
                    "birthCertRegistryNo" to encRegistry,
                    "birthCertSpellingNote" to encNote,
                    "birthCertPhotoStored" to photoStored,
                    "birthCertCheckedAt" to now,
                    "documents" to nextDocs,
                    "updatedAt" to now
                )

                db.collection("persons").document(personId)
                    .update(updates)
                    .addOnSuccessListener {
                        val updatedPerson = p.copy(
                            firstName = nextFirst,
                            lastName = nextLast,
                            birthCertVerificationStatus = verificationStatus.trim().ifEmpty { "NONE" },
                            birthCertRegistryNo = registryNo.trim(),
                            birthCertSpellingNote = spellingNote.trim(),
                            birthCertPhotoStored = photoStored,
                            birthCertCheckedAt = now,
                            documents = nextDocs,
                            updatedAt = now
                        )
                        updatePersonInCache(updatedPerson, allowBlankOverwrite = true)
                        CentralTreeSynchronizer.getInstance().notifyProfileEdited(
                            updatedPerson = updatedPerson,
                            previousPerson = p,
                            sourceScreen = "updateBirthCertVerification"
                        )
                        onSuccess(updatedPerson)
                    }
                    .addOnFailureListener { onFailure(it) }
            },
            onFailure = { onFailure(it) }
        )
    }

    fun saveBiography(
        personId: String,
        biography: String,
        onSuccess: () -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        db.collection("persons").document(personId)
            .update("biography", biography)
            .addOnSuccessListener {
                inMemoryPersonsCache = inMemoryPersonsCache?.map {
                    if (it.id == personId) it.copy(biography = biography) else it
                }
                val p = inMemoryPersonsCache?.find { it.id == personId } ?: Person(id = personId, biography = biography)
                CentralTreeSynchronizer.getInstance().notifyProfileEdited(p, sourceScreen = "saveBiography")
                onSuccess()
            }
            .addOnFailureListener { onFailure(it) }
    }

    /**
     * NEW: Set or clear the spouse for a person.
     * Also updates the other person's spouseId reciprocally.
     */
    /**
     * Set or clear the spouse for a person atomically.
     * Updates both spouses reciprocally, clears any ex-spouses, and synchronizes
     * in-memory cache and Firestore simultaneously.
     */
    fun updateSpouse(
        personId: String,
        spouseId: String?,
        maritalStatus: String = "Married",
        marriageDate: String? = null,
        onSuccess: () -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        enqueueLinkMutation { done ->
            updateSpouseInternal(
                personId = personId,
                spouseId = spouseId,
                maritalStatus = maritalStatus,
                marriageDate = marriageDate,
                onSuccess = {
                    done()
                    onSuccess()
                },
                onFailure = { err ->
                    done()
                    onFailure(err)
                }
            )
        }
    }

    private fun updateSpouseInternal(
        personId: String,
        spouseId: String?,
        maritalStatus: String = "Married",
        marriageDate: String? = null,
        onSuccess: () -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        val trimmedPersonId = personId.trim()
        if (trimmedPersonId.isBlank()) {
            onFailure(IllegalArgumentException("Member ID cannot be empty"))
            return
        }
        val trimmedSpouseId = spouseId?.trim()?.ifEmpty { null }
        if (trimmedSpouseId != null && com.example.btproject2.engine.FamilyLinkValidator.isSameId(trimmedPersonId, trimmedSpouseId)) {
            onFailure(IllegalArgumentException("A person cannot be linked as their own spouse."))
            return
        }

        val personA = inMemoryPersonsCache?.find { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.id, trimmedPersonId) }
        val personB = if (trimmedSpouseId != null) {
            inMemoryPersonsCache?.find { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.id, trimmedSpouseId) }
        } else null
        if (personA != null && personB != null && !isSameTreeOrUnscoped(personA.treeId, personB.treeId)) {
            onFailure(IllegalArgumentException("Cannot link family members from two different trees."))
            return
        }

        val treeScope = personA?.treeId?.ifBlank { personB?.treeId }?.ifBlank { null }
        val allPersons = getCachedPersons(treeScope).orEmpty()

        if (trimmedSpouseId != null) {
            val treeMap = allPersons.associateBy { it.id }.toMutableMap()
            val pA = personA ?: Person(id = trimmedPersonId)
            val pB = personB ?: Person(id = trimmedSpouseId)
            val effMDate = com.example.btproject2.engine.FamilyLinkValidator.resolveEffectiveMarriageDateForSpouseProposal(
                subject = pA,
                candidate = pB,
                explicitMarriageDate = marriageDate?.takeIf { it.isNotBlank() }
            )
            if (personA != null) {
                treeMap[personA.id] = com.example.btproject2.engine.FamilyLinkValidator.sanitizePersonForFreshSpouseProposal(personA, trimmedSpouseId, effMDate)
            }
            if (personB != null) {
                treeMap[personB.id] = com.example.btproject2.engine.FamilyLinkValidator.sanitizePersonForFreshSpouseProposal(personB, trimmedPersonId, effMDate)
            }
            val sCheck = centralFamilyService.checkProposedRelationship(
                type = ProposedRelationshipType.SPOUSE,
                primaryPersonId = trimmedPersonId,
                secondaryPersonId = trimmedSpouseId,
                tree = treeMap
            )
            if (!sCheck.isAllowed) {
                val msg = com.example.btproject2.utils.SpouseValidationMessageHelper.formatErrorMessage(pA, pB, sCheck)
                onFailure(IllegalArgumentException(msg))
                return
            }
        }

        val dissolvedStatuses = setOf("widowed", "divorced", "annulled")
        val preMutationCacheSnapshot = inMemoryPersonsCache
        val refA = db.collection("persons").document(trimmedPersonId)

        if (trimmedSpouseId != null) {
            // Validate explicit marriageDate if supplied (RA 11596 18+ & chronology)
            val providedMDate = marriageDate?.trim().orEmpty()
            if (providedMDate.isNotEmpty() && personA != null && personB != null) {
                val mEngine = com.example.btproject2.engine.MarriageValidationEngine()
                val mCheckMap = allPersons.associateBy { it.id }.toMutableMap().apply {
                    put(personA.id, personA.withUpdatedMarriageRecord(com.example.btproject2.models.MarriageRecord(spouseId = personB.id, startDate = providedMDate)).copy(marriageDate = providedMDate))
                    put(personB.id, personB.withUpdatedMarriageRecord(com.example.btproject2.models.MarriageRecord(spouseId = personA.id, startDate = providedMDate)).copy(marriageDate = providedMDate))
                }
                val mRes = mEngine.validateSpouseConnection(personA.id, personB.id, mCheckMap)
                if (!mRes.isAllowed) {
                    val msg = com.example.btproject2.utils.SpouseValidationMessageHelper.formatErrorMessage(personA, personB, mRes)
                    onFailure(IllegalArgumentException(msg))
                    return
                }
            }

            val refB = db.collection("persons").document(trimmedSpouseId)
            val cachedCandidateExIds = allPersons.filter {
                !com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.id, trimmedPersonId) &&
                !com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.id, trimmedSpouseId) &&
                (com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.spouseId, trimmedPersonId) ||
                 com.example.btproject2.engine.FamilyLinkValidator.isSameId(personA?.spouseId, it.id) ||
                 com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.spouseId, trimmedSpouseId) ||
                 com.example.btproject2.engine.FamilyLinkValidator.isSameId(personB?.spouseId, it.id))
            }.map { it.id }.distinct()

            db.runTransaction { tx ->
                // 1. All reads MUST happen before any writes in Firestore transactions
                val snapA = tx.get(refA)
                val snapB = tx.get(refB)

                val liveA = if (snapA.exists()) documentToPerson(snapA) else null
                if (liveA == null) {
                    throw ConcurrentLinkConflictException("Someone else just removed this family member. Refresh your tree and try again.")
                }
                val liveB = if (snapB.exists()) documentToPerson(snapB) else null
                if (liveB == null) {
                    throw ConcurrentLinkConflictException("Someone else just removed the selected spouse. Refresh your tree and try again.")
                }
                if (!isSameTreeOrUnscoped(liveA.treeId, liveB.treeId)) {
                    throw IllegalArgumentException("Cannot link family members from two different trees.")
                }

                val exIdsToFetch = linkedSetOf<String>()
                exIdsToFetch.addAll(cachedCandidateExIds)
                liveA.spouseId?.trim()?.takeIf {
                    it.isNotEmpty() &&
                    !com.example.btproject2.engine.FamilyLinkValidator.isSameId(it, trimmedPersonId) &&
                    !com.example.btproject2.engine.FamilyLinkValidator.isSameId(it, trimmedSpouseId)
                }?.let { exIdsToFetch.add(it) }
                liveB.spouseId?.trim()?.takeIf {
                    it.isNotEmpty() &&
                    !com.example.btproject2.engine.FamilyLinkValidator.isSameId(it, trimmedPersonId) &&
                    !com.example.btproject2.engine.FamilyLinkValidator.isSameId(it, trimmedSpouseId)
                }?.let { exIdsToFetch.add(it) }

                val liveExMap = mutableMapOf<String, Person>()
                for (exId in exIdsToFetch) {
                    val exSnap = tx.get(db.collection("persons").document(exId))
                    if (exSnap.exists()) {
                        documentToPerson(exSnap)?.let { liveExMap[it.id] = it }
                    }
                }

                fun findLiveOrCached(id: String?): Person? {
                    val clean = id?.trim()?.takeIf { it.isNotEmpty() } ?: return null
                    return liveExMap.values.find { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.id, clean) }
                        ?: allPersons.find { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.id, clean) }
                }

                fun hasConcurrentLivingMarriageConflict(
                    livePerson: Person,
                    cachedPerson: Person?,
                    proposedPartnerId: String
                ): Boolean {
                    val liveOtherId = livePerson.spouseId?.trim()?.takeIf { it.isNotEmpty() } ?: return false
                    if (com.example.btproject2.engine.FamilyLinkValidator.isSameId(liveOtherId, proposedPartnerId)) return false
                    val personDissolved = !livePerson.isLiving ||
                        livePerson.deathDate.isNotBlank() ||
                        livePerson.maritalStatus.trim().lowercase() in dissolvedStatuses
                    if (personDissolved) return false
                    val liveOther = findLiveOrCached(liveOtherId)
                    val otherIsLiving = liveOther?.let { it.isLiving && it.deathDate.isBlank() } ?: true
                    if (!otherIsLiving) return false
                    val matchesCachedView = cachedPerson != null &&
                        com.example.btproject2.engine.FamilyLinkValidator.isSameId(cachedPerson.spouseId, liveOtherId)
                    return !matchesCachedView
                }

                val liveAIsDeceased = !liveA.isLiving || liveA.deathDate.isNotBlank()
                val liveBIsDeceased = !liveB.isLiving || liveB.deathDate.isNotBlank()
                if (hasConcurrentLivingMarriageConflict(liveA, personA, trimmedSpouseId) ||
                    hasConcurrentLivingMarriageConflict(liveB, personB, trimmedPersonId)
                ) {
                    throw ConcurrentLinkConflictException("Another family member just updated a marriage link here. Refresh your tree to see the latest version.")
                }

                val bHasOtherLivingSpouse = !liveB.spouseId.isNullOrBlank() &&
                    !com.example.btproject2.engine.FamilyLinkValidator.isSameId(liveB.spouseId, trimmedPersonId) &&
                    findLiveOrCached(liveB.spouseId)?.let { it.isLiving && it.deathDate.isBlank() } == true
                val aHasOtherLivingSpouse = !liveA.spouseId.isNullOrBlank() &&
                    !com.example.btproject2.engine.FamilyLinkValidator.isSameId(liveA.spouseId, trimmedSpouseId) &&
                    findLiveOrCached(liveA.spouseId)?.let { it.isLiving && it.deathDate.isBlank() } == true

                val prevSpouseOfA = findLiveOrCached(liveA.spouseId)
                val shouldPreservePrevOfA = prevSpouseOfA != null && (
                    !prevSpouseOfA.isLiving || prevSpouseOfA.deathDate.isNotBlank() ||
                    liveA.maritalStatus.trim().lowercase() in dissolvedStatuses ||
                    prevSpouseOfA.maritalStatus.trim().lowercase() in dissolvedStatuses ||
                    liveA.formerSpouseIds.any { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it, prevSpouseOfA.id) }
                )
                val prevSpouseOfB = findLiveOrCached(liveB.spouseId)
                val shouldPreservePrevOfB = prevSpouseOfB != null && (
                    !prevSpouseOfB.isLiving || prevSpouseOfB.deathDate.isNotBlank() ||
                    liveB.maritalStatus.trim().lowercase() in dissolvedStatuses ||
                    prevSpouseOfB.maritalStatus.trim().lowercase() in dissolvedStatuses ||
                    liveB.formerSpouseIds.any { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it, prevSpouseOfB.id) }
                )

                val status = if (maritalStatus.isBlank() || maritalStatus.equals("Single", ignoreCase = true)) "Married" else maritalStatus
                val alreadyLinkedPair = liveA.hasSpouseId(trimmedSpouseId) || liveB.hasSpouseId(trimmedPersonId)
                val aIsOrphanSingle = com.example.btproject2.engine.FamilyLinkValidator.isOrphanSinglePerson(liveA)
                val bIsOrphanSingle = com.example.btproject2.engine.FamilyLinkValidator.isOrphanSinglePerson(liveB)
                val existingPairRecordA = if (alreadyLinkedPair) liveA.marriageRecordFor(trimmedSpouseId) else null
                val existingPairRecordB = if (alreadyLinkedPair) liveB.marriageRecordFor(trimmedPersonId) else null
                val effectiveMarriageDate = marriageDate?.takeIf { it.isNotBlank() }
                    ?: existingPairRecordA?.startDate?.takeIf { it.isNotBlank() }
                    ?: existingPairRecordB?.startDate?.takeIf { it.isNotBlank() }
                    ?: liveA.marriageDate.takeIf { it.isNotBlank() && !aIsOrphanSingle && (!shouldPreservePrevOfA || com.example.btproject2.engine.FamilyLinkValidator.isSameId(liveA.spouseId, trimmedSpouseId)) }
                    ?: liveB.marriageDate.takeIf { it.isNotBlank() && !bIsOrphanSingle && (!shouldPreservePrevOfB || com.example.btproject2.engine.FamilyLinkValidator.isSameId(liveB.spouseId, trimmedPersonId)) }
                    ?: ""
                val resolvedMarriageDate = marriageDate ?: effectiveMarriageDate
                val now = maxOf(System.currentTimeMillis(), maxOf(liveA.updatedAt, liveB.updatedAt) + 1L)

                fun preservePriorRecord(person: Person, prior: Person?): Person {
                    if (prior == null || com.example.btproject2.engine.FamilyLinkValidator.isSameId(prior.id, trimmedSpouseId) ||
                        com.example.btproject2.engine.FamilyLinkValidator.isSameId(prior.id, trimmedPersonId)
                    ) return person
                    if (person.marriageRecordFor(prior.id) != null) return person
                    val priorStatus = when {
                        !prior.isLiving || prior.deathDate.isNotBlank() -> "Widowed"
                        person.maritalStatus.equals("Annulled", ignoreCase = true) || prior.maritalStatus.equals("Annulled", ignoreCase = true) -> "Annulled"
                        person.maritalStatus.equals("Divorced", ignoreCase = true) || prior.maritalStatus.equals("Divorced", ignoreCase = true) -> "Divorced"
                        else -> "Widowed"
                    }
                    val priorStart = prior.marriageDate.ifBlank {
                        if (person.marriageDate.isNotBlank() && person.marriageDate != resolvedMarriageDate) person.marriageDate else ""
                    }
                    return person.withUpdatedMarriageRecord(
                        com.example.btproject2.models.MarriageRecord(
                            spouseId = prior.id,
                            startDate = priorStart,
                            endDate = prior.deathDate,
                            status = priorStatus
                        )
                    )
                }

                val aObj: Person
                val bObj: Person
                if (liveAIsDeceased && bHasOtherLivingSpouse) {
                    val histDate = liveA.marriageDate.ifBlank { marriageDate.orEmpty() }
                    val histRecord = com.example.btproject2.models.MarriageRecord(
                        spouseId = trimmedSpouseId,
                        startDate = histDate,
                        endDate = liveA.deathDate,
                        status = "Widowed"
                    )
                    val histRecordForB = histRecord.copy(spouseId = trimmedPersonId)
                    aObj = liveA.copy(
                        spouseId = trimmedSpouseId,
                        maritalStatus = "Married",
                        marriageDate = histDate,
                        updatedAt = now
                    ).withUpdatedMarriageRecord(histRecord)
                    // Scenario C: preserve B's active living spouse and active marriageDate untouched!
                    bObj = liveB.withAddedFormerSpouse(trimmedPersonId)
                        .withUpdatedMarriageRecord(histRecordForB)
                        .copy(updatedAt = now)
                } else if (liveBIsDeceased && aHasOtherLivingSpouse) {
                    val histDate = liveB.marriageDate.ifBlank { marriageDate.orEmpty() }
                    val histRecordForA = com.example.btproject2.models.MarriageRecord(
                        spouseId = trimmedSpouseId,
                        startDate = histDate,
                        endDate = liveB.deathDate,
                        status = "Widowed"
                    )
                    val histRecordForB = histRecordForA.copy(spouseId = trimmedPersonId)
                    // Scenario C: preserve A's active living spouse and active marriageDate untouched!
                    aObj = liveA.withAddedFormerSpouse(trimmedSpouseId)
                        .withUpdatedMarriageRecord(histRecordForA)
                        .copy(updatedAt = now)
                    bObj = liveB.copy(
                        spouseId = trimmedPersonId,
                        maritalStatus = "Married",
                        marriageDate = histDate,
                        updatedAt = now
                    ).withUpdatedMarriageRecord(histRecordForB)
                } else {
                    val statusA = if (liveBIsDeceased && !liveAIsDeceased) "Widowed" else status
                    val statusB = if (liveAIsDeceased && !liveBIsDeceased) "Widowed" else status
                    val cleanedFormerA = liveA.formerSpouseIds.filterNot { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it, trimmedSpouseId) }
                    val cleanedFormerB = liveB.formerSpouseIds.filterNot { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it, trimmedPersonId) }
                    val baseA = if (shouldPreservePrevOfA) preservePriorRecord(liveA, prevSpouseOfA).withLinkedSpouse(trimmedSpouseId, statusA)
                        else liveA.copy(
                            spouseId = trimmedSpouseId,
                            formerSpouseIds = cleanedFormerA,
                            marriageRecords = if (aIsOrphanSingle) emptyList() else liveA.marriageRecords,
                            maritalStatus = statusA
                        )
                    val baseB = if (shouldPreservePrevOfB) preservePriorRecord(liveB, prevSpouseOfB).withLinkedSpouse(trimmedPersonId, statusB)
                        else liveB.copy(
                            spouseId = trimmedPersonId,
                            formerSpouseIds = cleanedFormerB,
                            marriageRecords = if (bIsOrphanSingle) emptyList() else liveB.marriageRecords,
                            maritalStatus = statusB
                        )
                    val recStatusA = if (statusA in listOf("Widowed", "Annulled", "Divorced")) statusA else "Active"
                    val recStatusB = if (statusB in listOf("Widowed", "Annulled", "Divorced")) statusB else "Active"
                    aObj = baseA.withUpdatedMarriageRecord(
                        com.example.btproject2.models.MarriageRecord(
                            spouseId = trimmedSpouseId,
                            startDate = resolvedMarriageDate,
                            endDate = if (liveBIsDeceased) liveB.deathDate else "",
                            status = recStatusA
                        )
                    ).copy(marriageDate = resolvedMarriageDate, updatedAt = now)
                    bObj = baseB.withUpdatedMarriageRecord(
                        com.example.btproject2.models.MarriageRecord(
                            spouseId = trimmedPersonId,
                            startDate = resolvedMarriageDate,
                            endDate = if (liveAIsDeceased) liveA.deathDate else "",
                            status = recStatusB
                        )
                    ).copy(marriageDate = resolvedMarriageDate, updatedAt = now)
                }

                val mapA = mutableMapOf<String, Any?>(
                    "spouseId" to aObj.spouseId,
                    "formerSpouseIds" to aObj.formerSpouseIds,
                    "marriageRecords" to aObj.marriageRecords,
                    "maritalStatus" to aObj.maritalStatus,
                    "updatedAt" to now
                )
                val mapB = mutableMapOf<String, Any?>(
                    "spouseId" to bObj.spouseId,
                    "formerSpouseIds" to bObj.formerSpouseIds,
                    "marriageRecords" to bObj.marriageRecords,
                    "maritalStatus" to bObj.maritalStatus,
                    "updatedAt" to now
                )
                if (marriageDate != null || effectiveMarriageDate.isNotBlank() || liveA.marriageDate != aObj.marriageDate) {
                    mapA["marriageDate"] = aObj.marriageDate
                }
                if (marriageDate != null || effectiveMarriageDate.isNotBlank() || liveB.marriageDate != bObj.marriageDate) {
                    mapB["marriageDate"] = bObj.marriageDate
                }

                // 2. Writes after all reads
                tx.set(refA, mapA, SetOptions.merge())
                tx.set(refB, mapB, SetOptions.merge())

                val txCacheUpdates = mutableListOf(aObj, bObj)
                for (ex in liveExMap.values) {
                    val pointsToA = com.example.btproject2.engine.FamilyLinkValidator.isSameId(ex.spouseId, trimmedPersonId) ||
                        com.example.btproject2.engine.FamilyLinkValidator.isSameId(liveA.spouseId, ex.id)
                    val pointsToB = com.example.btproject2.engine.FamilyLinkValidator.isSameId(ex.spouseId, trimmedSpouseId) ||
                        com.example.btproject2.engine.FamilyLinkValidator.isSameId(liveB.spouseId, ex.id)
                    if (!pointsToA && !pointsToB) continue

                    val exIsDeceased = !ex.isLiving || ex.deathDate.isNotBlank()
                    val isPreservedFormerSpouse = exIsDeceased ||
                        (pointsToA && aObj.formerSpouseIds.any { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it, ex.id) }) ||
                        (pointsToB && bObj.formerSpouseIds.any { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it, ex.id) })
                    val exRef = db.collection("persons").document(ex.id)
                    if (!isPreservedFormerSpouse) {
                        val cleanedExRecords = ex.marriageRecords.filterNot { rec ->
                            (pointsToA && com.example.btproject2.engine.FamilyLinkValidator.isSameId(rec.spouseId, trimmedPersonId)) ||
                                (pointsToB && com.example.btproject2.engine.FamilyLinkValidator.isSameId(rec.spouseId, trimmedSpouseId))
                        }
                        tx.set(
                            exRef,
                            mapOf(
                                "spouseId" to null,
                                "maritalStatus" to "Single",
                                "marriageDate" to "",
                                "marriageRecords" to cleanedExRecords,
                                "updatedAt" to now
                            ),
                            SetOptions.merge()
                        )
                        txCacheUpdates.add(ex.copy(spouseId = null, maritalStatus = "Single", marriageDate = "", marriageRecords = cleanedExRecords, updatedAt = now))
                    } else if (!exIsDeceased && (
                            (pointsToA && com.example.btproject2.engine.FamilyLinkValidator.isSameId(ex.spouseId, trimmedPersonId)) ||
                            (pointsToB && com.example.btproject2.engine.FamilyLinkValidator.isSameId(ex.spouseId, trimmedSpouseId))
                        )
                    ) {
                        // Living Annulled/Divorced former spouse: move A/B cleanly from ex.spouseId into ex.formerSpouseIds
                        // so ex stays free to remarry and never bounces back as an active spouse with "×".
                        val targetFormerId = if (pointsToA && com.example.btproject2.engine.FamilyLinkValidator.isSameId(ex.spouseId, trimmedPersonId)) trimmedPersonId else trimmedSpouseId
                        val updatedEx = ex.withAddedFormerSpouse(targetFormerId).copy(
                            spouseId = null,
                            marriageDate = "",
                            updatedAt = now
                        )
                        tx.set(
                            exRef,
                            mapOf(
                                "spouseId" to null,
                                "formerSpouseIds" to updatedEx.formerSpouseIds,
                                "marriageDate" to "",
                                "updatedAt" to now
                            ),
                            SetOptions.merge()
                        )
                        txCacheUpdates.add(updatedEx)
                    }
                }
                Triple(aObj, bObj, txCacheUpdates)
            }.addOnSuccessListener { (pA, pB, liveCacheUpdates) ->
                liveCacheUpdates.forEach { updatePersonInCache(it, allowBlankOverwrite = true) }
                touchTreeUpdatedAt(pA.treeId)
                val exRelatives = liveCacheUpdates
                    .filter { it.id != trimmedPersonId && it.id != trimmedSpouseId }
                    .map { it.id }
                    .toSet()
                CentralTreeSynchronizer.getInstance().notifySpouseChanged(
                    personA = pA,
                    personB = pB,
                    isRemoval = false,
                    extraAffectedRelatives = exRelatives,
                    sourceScreen = "updateSpouse"
                )
                reconcileTreeConsanguineousBirthFlags(pA.treeId, sourceScreen = "updateSpouse")
                onSuccess()
            }.addOnFailureListener { err ->
                onFailure(err)
            }
        } else {
            // Removing active spouse link cleanly while preserving OTHER real historical formerSpouseIds.
            // Query Firestore directly for any reverse-pointing spouseId so asymmetric links or cold caches
            // can NEVER leave a dangling spouse pointer that snaps the removed spouse back on reload.
            val cachedCandidateExIds = allPersons.filter {
                !com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.id, trimmedPersonId) &&
                (com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.spouseId, trimmedPersonId) ||
                 com.example.btproject2.engine.FamilyLinkValidator.isSameId(personA?.spouseId, it.id))
            }.map { it.id }.distinct()

            db.collection("persons")
                .whereEqualTo("spouseId", trimmedPersonId)
                .get()
                .addOnCompleteListener { reverseTask ->
                    val serverReverseIds = if (reverseTask.isSuccessful) {
                        reverseTask.result?.documents.orEmpty()
                            .map { it.id }
                            .filterNot { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it, trimmedPersonId) }
                    } else emptyList()
                    val allCandidateExIds = (cachedCandidateExIds + serverReverseIds).distinct()

                    db.runTransaction { tx ->
                        val snapA = tx.get(refA)
                        val liveA = if (snapA.exists()) documentToPerson(snapA) else null
                        if (liveA == null) {
                            throw ConcurrentLinkConflictException("Someone else just removed this family member. Refresh your tree and try again.")
                        }

                        val activeSpouseIdOfA = liveA.spouseId?.trim()?.takeIf {
                            it.isNotEmpty() && !com.example.btproject2.engine.FamilyLinkValidator.isSameId(it, trimmedPersonId)
                        }
                        val exIdsToFetch = linkedSetOf<String>()
                        exIdsToFetch.addAll(allCandidateExIds)
                        activeSpouseIdOfA?.let { exIdsToFetch.add(it) }
                        liveA.marriageRecords
                            .filter { it.status.equals("Active", ignoreCase = true) && it.spouseId.isNotBlank() }
                            .forEach { exIdsToFetch.add(it.spouseId.trim()) }

                        val liveExList = mutableListOf<Person>()
                        for (exId in exIdsToFetch) {
                            val exSnap = tx.get(db.collection("persons").document(exId))
                            if (exSnap.exists()) {
                                documentToPerson(exSnap)?.let { liveExList.add(it) }
                            }
                        }

                        val maxExistingTs = maxOf(liveA.updatedAt, liveExList.maxOfOrNull { it.updatedAt } ?: 0L)
                        val now = maxOf(System.currentTimeMillis(), maxExistingTs + 1L)

                        val unlinkedSpouseIds = linkedSetOf<String>().apply {
                            activeSpouseIdOfA?.let { add(it) }
                            liveExList.filter { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.spouseId, trimmedPersonId) }
                                .forEach { add(it.id) }
                        }

                        // Clean unlinked active spouse(s) AND any dangling "Active" marriageRecords from A,
                        // keeping any OTHER real historical late/former spouses 100% intact.
                        val cleanedFormerA = liveA.formerSpouseIds.filterNot { fid ->
                            unlinkedSpouseIds.any { com.example.btproject2.engine.FamilyLinkValidator.isSameId(fid, it) }
                        }
                        val cleanedRecordsA = liveA.marriageRecords.filterNot { rec ->
                            rec.status.equals("Active", ignoreCase = true) ||
                                unlinkedSpouseIds.any { com.example.btproject2.engine.FamilyLinkValidator.isSameId(rec.spouseId, it) }
                        }
                        val hasRemainingDeceasedFormerA = cleanedFormerA.any { fid ->
                            allPersons.find { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.id, fid) }
                                ?.let { !it.isLiving || it.deathDate.isNotBlank() } == true
                        }
                        val newStatusA = if (hasRemainingDeceasedFormerA) "Widowed" else "Single"

                        tx.set(
                            refA,
                            mapOf(
                                "spouseId" to null,
                                "formerSpouseIds" to cleanedFormerA,
                                "marriageRecords" to cleanedRecordsA,
                                "maritalStatus" to newStatusA,
                                "marriageDate" to "",
                                "updatedAt" to now
                            ),
                            SetOptions.merge()
                        )
                        val updatedA = liveA.copy(
                            spouseId = null,
                            formerSpouseIds = cleanedFormerA,
                            marriageRecords = cleanedRecordsA,
                            maritalStatus = newStatusA,
                            marriageDate = "",
                            updatedAt = now
                        )
                        val txCacheUpdates = mutableListOf(updatedA)

                        for (ex in liveExList) {
                            val isTargetActiveSpouse = unlinkedSpouseIds.any {
                                com.example.btproject2.engine.FamilyLinkValidator.isSameId(ex.id, it)
                            }
                            val exIsDeceased = !ex.isLiving || ex.deathDate.isNotBlank()
                            val isOtherHistoricalFormer = !isTargetActiveSpouse && (
                                exIsDeceased ||
                                cleanedFormerA.any { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it, ex.id) }
                            )
                            val pointsToA = com.example.btproject2.engine.FamilyLinkValidator.isSameId(ex.spouseId, trimmedPersonId) ||
                                ex.marriageRecords.any {
                                    it.status.equals("Active", ignoreCase = true) &&
                                        com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.spouseId, trimmedPersonId)
                                }
                            if (isTargetActiveSpouse || (!isOtherHistoricalFormer && pointsToA)) {
                                val cleanedFormerEx = ex.formerSpouseIds.filterNot { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it, trimmedPersonId) }
                                val cleanedRecordsEx = ex.marriageRecords.filterNot { rec ->
                                    com.example.btproject2.engine.FamilyLinkValidator.isSameId(rec.spouseId, trimmedPersonId) &&
                                        (rec.status.equals("Active", ignoreCase = true) || isTargetActiveSpouse)
                                }
                                val hasRemainingDeceasedFormerEx = cleanedFormerEx.any { fid ->
                                    allPersons.find { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.id, fid) }
                                        ?.let { !it.isLiving || it.deathDate.isNotBlank() } == true
                                }
                                val newStatusEx = if (hasRemainingDeceasedFormerEx) "Widowed" else "Single"
                                val exRef = db.collection("persons").document(ex.id)
                                tx.set(
                                    exRef,
                                    mapOf(
                                        "spouseId" to null,
                                        "formerSpouseIds" to cleanedFormerEx,
                                        "marriageRecords" to cleanedRecordsEx,
                                        "maritalStatus" to newStatusEx,
                                        "marriageDate" to "",
                                        "updatedAt" to now
                                    ),
                                    SetOptions.merge()
                                )
                                txCacheUpdates.add(
                                    ex.copy(
                                        spouseId = null,
                                        formerSpouseIds = cleanedFormerEx,
                                        marriageRecords = cleanedRecordsEx,
                                        maritalStatus = newStatusEx,
                                        marriageDate = "",
                                        updatedAt = now
                                    )
                                )
                            }
                        }
                        Pair(updatedA, txCacheUpdates)
                    }.addOnSuccessListener { (pA, liveCacheUpdates) ->
                        liveCacheUpdates.forEach { updatePersonInCache(it, allowBlankOverwrite = true) }
                        val exRelatives = liveCacheUpdates.filter { it.id != trimmedPersonId }.map { it.id }.toSet()
                        CentralTreeSynchronizer.getInstance().notifySpouseChanged(
                            personA = pA,
                            personB = null,
                            isRemoval = true,
                            extraAffectedRelatives = exRelatives,
                            sourceScreen = "updateSpouse"
                        )
                        reconcileTreeConsanguineousBirthFlags(pA.treeId, sourceScreen = "updateSpouse")
                        onSuccess()
                    }.addOnFailureListener { err ->
                        onFailure(err)
                    }
                }
        }
    }

    /**
     * Update marriage date for both spouses atomically inside a transaction.
     */
    fun updateMarriageDate(
        personId: String,
        marriageDate: String,
        onSuccess: () -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        val trimmedId = personId.trim()
        if (trimmedId.isBlank()) {
            onFailure(IllegalArgumentException("Member ID cannot be empty"))
            return
        }
        val personRef = db.collection("persons").document(trimmedId)

        db.runTransaction { tx ->
            val personSnap = tx.get(personRef)
            val livePerson = if (personSnap.exists()) documentToPerson(personSnap) else null
            if (livePerson == null) {
                throw ConcurrentLinkConflictException("Someone else just removed this family member. Refresh your tree and try again.")
            }
            val liveSpouseId = livePerson.spouseId?.trim()?.takeIf { it.isNotEmpty() }
            val spouseRef = liveSpouseId?.let { db.collection("persons").document(it) }
            val spouseSnap = spouseRef?.let { tx.get(it) }
            val liveSpouse = if (spouseSnap != null) {
                val parsed = if (spouseSnap.exists()) documentToPerson(spouseSnap) else null
                if (parsed == null) {
                    throw ConcurrentLinkConflictException("Someone else just removed this spouse. Refresh your tree and try again.")
                }
                if (!isSameTreeOrUnscoped(livePerson.treeId, parsed.treeId)) {
                    throw IllegalArgumentException("Cannot link family members from two different trees.")
                }
                parsed
            } else null

            if (liveSpouse != null && marriageDate.isNotBlank()) {
                val mEngine = com.example.btproject2.engine.MarriageValidationEngine()
                val testA = livePerson.withUpdatedMarriageRecord(com.example.btproject2.models.MarriageRecord(spouseId = liveSpouse.id, startDate = marriageDate)).copy(marriageDate = marriageDate)
                val testB = liveSpouse.withUpdatedMarriageRecord(com.example.btproject2.models.MarriageRecord(spouseId = livePerson.id, startDate = marriageDate)).copy(marriageDate = marriageDate)
                val mCheck = mEngine.validateSpouseConnection(livePerson.id, liveSpouse.id, mapOf(livePerson.id to testA, liveSpouse.id to testB))
                if (!mCheck.isAllowed) {
                    throw IllegalArgumentException(com.example.btproject2.utils.SpouseValidationMessageHelper.formatErrorMessage(testA, testB, mCheck))
                }
            }

            val now = System.currentTimeMillis()
            val updatedPersonRecs = if (liveSpouseId != null) {
                val existingRec = livePerson.marriageRecordFor(liveSpouseId) ?: com.example.btproject2.models.MarriageRecord(spouseId = liveSpouseId)
                livePerson.withUpdatedMarriageRecord(existingRec.copy(startDate = marriageDate)).marriageRecords
            } else livePerson.marriageRecords
            tx.set(personRef, mapOf("marriageDate" to marriageDate, "marriageRecords" to updatedPersonRecs, "updatedAt" to now), SetOptions.merge())
            val updatedSpouseRecs = if (liveSpouse != null) {
                val existingSRec = liveSpouse.marriageRecordFor(livePerson.id) ?: com.example.btproject2.models.MarriageRecord(spouseId = livePerson.id)
                liveSpouse.withUpdatedMarriageRecord(existingSRec.copy(startDate = marriageDate)).marriageRecords
            } else emptyList()
            if (spouseRef != null) {
                tx.set(spouseRef, mapOf("marriageDate" to marriageDate, "marriageRecords" to updatedSpouseRecs, "updatedAt" to now), SetOptions.merge())
            }
            Pair(
                livePerson.copy(marriageDate = marriageDate, marriageRecords = updatedPersonRecs, updatedAt = now),
                liveSpouse?.copy(marriageDate = marriageDate, marriageRecords = updatedSpouseRecs, updatedAt = now)
            )
        }.addOnSuccessListener { (pA, pB) ->
            updatePersonInCache(pA)
            if (pB != null) updatePersonInCache(pB)
            CentralTreeSynchronizer.getInstance().notifyRelationshipMetadataChanged(
                personA = pA,
                personB = pB,
                metadataFields = setOf("marriageDate"),
                sourceScreen = "updateMarriageDate"
            )
            onSuccess()
        }.addOnFailureListener { onFailure(it) }
    }

    /**
     * Transactionally updates a member's dual legal adoptive parent slot (`adoptiveFatherId` or
     * `adoptiveMotherId`) without touching their biological `fatherId`/`motherId`.
     */
    fun updateAdoptiveParent(
        personId: String,
        adoptiveParentId: String?,
        isFemaleParent: Boolean,
        sourceScreen: String = "updateAdoptiveParent",
        onSuccess: () -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        enqueueLinkMutation { done ->
            updateAdoptiveParentInternal(
                personId = personId,
                adoptiveParentId = adoptiveParentId,
                isFemaleParent = isFemaleParent,
                sourceScreen = sourceScreen,
                onSuccess = {
                    done()
                    onSuccess()
                },
                onFailure = { err ->
                    done()
                    onFailure(err)
                }
            )
        }
    }

    private fun updateAdoptiveParentInternal(
        personId: String,
        adoptiveParentId: String?,
        isFemaleParent: Boolean,
        sourceScreen: String = "updateAdoptiveParent",
        onSuccess: () -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        val trimmedPid = personId.trim()
        if (trimmedPid.isBlank()) {
            onFailure(IllegalArgumentException("Member ID cannot be empty"))
            return
        }
        val trimmedAdoptId = adoptiveParentId?.trim()?.ifEmpty { null }
        val fieldName = if (isFemaleParent) "adoptiveMotherId" else "adoptiveFatherId"
        val roleStr = if (isFemaleParent) "adoptive_mother" else "adoptive_father"
        val existing = inMemoryPersonsCache?.find { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.id, trimmedPid) }
        val all = getCachedPersons(existing?.treeId?.ifBlank { null }).orEmpty()

        if (trimmedAdoptId != null && existing != null) {
            val adopter = all.find { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.id, trimmedAdoptId) }
            if (adopter != null) {
                if (!isSameTreeOrUnscoped(existing.treeId, adopter.treeId)) {
                    onFailure(IllegalArgumentException("Cannot link family members from two different trees."))
                    return
                }
                val slotRes = com.example.btproject2.engine.FamilyLinkValidator.validateAdoptiveParentSlot(
                    adopter = adopter,
                    child = existing,
                    role = if (isFemaleParent) "adoptive mother" else "adoptive father",
                    allPersons = all
                )
                if (!slotRes.isValid) {
                    onFailure(IllegalArgumentException(slotRes.errors.first().message))
                    return
                }
            }
        }

        val childRef = db.collection("persons").document(trimmedPid)
        val parentRef = trimmedAdoptId?.let { db.collection("persons").document(it) }
        db.runTransaction { tx ->
            val childSnap = tx.get(childRef)
            val parentSnap = parentRef?.let { tx.get(it) }
            val liveChild = if (childSnap.exists()) documentToPerson(childSnap) else null
            if (liveChild == null) {
                throw ConcurrentLinkConflictException("Someone else just removed this family member. Refresh your tree and try again.")
            }
            val liveParent = if (parentSnap != null) {
                val parsed = if (parentSnap.exists()) documentToPerson(parentSnap) else null
                if (parsed == null) {
                    throw ConcurrentLinkConflictException("Someone else just removed the selected adoptive parent. Refresh your tree and try again.")
                }
                if (!isSameTreeOrUnscoped(liveChild.treeId, parsed.treeId)) {
                    throw IllegalArgumentException("Cannot link family members from two different trees.")
                }
                parsed
            } else null

            val now = maxOf(System.currentTimeMillis(), liveChild.updatedAt + 1L)
            tx.set(
                childRef,
                mapOf(
                    fieldName to trimmedAdoptId,
                    "updatedAt" to now
                ),
                SetOptions.merge()
            )
            val updatedChild = if (isFemaleParent) {
                liveChild.copy(adoptiveMotherId = trimmedAdoptId, updatedAt = now)
            } else {
                liveChild.copy(adoptiveFatherId = trimmedAdoptId, updatedAt = now)
            }
            Pair(updatedChild, liveParent)
        }.addOnSuccessListener { (updated, parentObj) ->
            updatePersonInCache(updated, allowBlankOverwrite = true)
            CentralTreeSynchronizer.getInstance().notifyAdoptiveChanged(
                child = updated,
                parent = parentObj,
                role = roleStr,
                isRemoval = (trimmedAdoptId == null),
                sourceScreen = sourceScreen
            )
            reconcileTreeConsanguineousBirthFlags(updated.treeId, sourceScreen = sourceScreen)
            onSuccess()
        }.addOnFailureListener {
            onFailure(it)
        }
    }

    /**
     * Atomically links or clears one or both dedicated RA 11642 legal adoptive parent slots
     * (`adoptiveFatherId` / `adoptiveMotherId`) in a single Firestore transaction without ever
     * overwriting biological `fatherId` / `motherId` slots.
     */
    fun linkLegalAdoptiveParents(
        childId: String,
        adoptiveFatherId: String? = null,
        adoptiveMotherId: String? = null,
        clearAdoptiveFather: Boolean = false,
        clearAdoptiveMother: Boolean = false,
        sourceScreen: String = "linkLegalAdoptiveParents",
        onSuccess: (Person) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        enqueueLinkMutation { done ->
            linkLegalAdoptiveParentsInternal(
                childId = childId,
                adoptiveFatherId = adoptiveFatherId,
                adoptiveMotherId = adoptiveMotherId,
                clearAdoptiveFather = clearAdoptiveFather,
                clearAdoptiveMother = clearAdoptiveMother,
                sourceScreen = sourceScreen,
                onSuccess = { updated ->
                    done()
                    onSuccess(updated)
                },
                onFailure = { err ->
                    done()
                    onFailure(err)
                }
            )
        }
    }

    private fun linkLegalAdoptiveParentsInternal(
        childId: String,
        adoptiveFatherId: String?,
        adoptiveMotherId: String?,
        clearAdoptiveFather: Boolean,
        clearAdoptiveMother: Boolean,
        sourceScreen: String,
        onSuccess: (Person) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        val trimmedCid = childId.trim()
        if (trimmedCid.isBlank()) {
            onFailure(IllegalArgumentException("Member ID cannot be empty"))
            return
        }
        val trimmedAfId = if (clearAdoptiveFather) null else adoptiveFatherId?.trim()?.ifEmpty { null }
        val trimmedAmId = if (clearAdoptiveMother) null else adoptiveMotherId?.trim()?.ifEmpty { null }
        val touchFather = clearAdoptiveFather || trimmedAfId != null
        val touchMother = clearAdoptiveMother || trimmedAmId != null
        if (!touchFather && !touchMother) {
            val cached = inMemoryPersonsCache?.find { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.id, trimmedCid) }
            if (cached != null) onSuccess(cached) else onFailure(IllegalArgumentException("No adoptive parent changes specified."))
            return
        }

        val existing = inMemoryPersonsCache?.find { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.id, trimmedCid) }
        val all = getCachedPersons(existing?.treeId?.ifBlank { null }).orEmpty()

        if (existing != null) {
            val proposedChild = existing.copy(
                adoptiveFatherId = if (touchFather) trimmedAfId else existing.adoptiveFatherId,
                adoptiveMotherId = if (touchMother) trimmedAmId else existing.adoptiveMotherId
            )
            if (trimmedAfId != null) {
                val af = all.find { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.id, trimmedAfId) }
                if (af != null) {
                    if (!isSameTreeOrUnscoped(existing.treeId, af.treeId)) {
                        onFailure(IllegalArgumentException("Cannot link family members from two different trees."))
                        return
                    }
                    val issues = com.example.btproject2.engine.RelativeAdoptionRuleEngine.evaluateSingleAdopterSlot(
                        adopter = af,
                        child = existing,
                        role = "adoptive father",
                        allPersons = all,
                        checkSlotOccupancy = false
                    )
                    if (issues.isNotEmpty()) {
                        onFailure(IllegalArgumentException(issues.first().message))
                        return
                    }
                    val mandatorySpouse = com.example.btproject2.engine.RelativeAdoptionRuleEngine.findMandatoryJointSpouse(af, existing, all)
                    if (mandatorySpouse != null && !com.example.btproject2.engine.FamilyLinkValidator.isSameId(mandatorySpouse.id, proposedChild.adoptiveMotherId)) {
                        val spIssues = com.example.btproject2.engine.RelativeAdoptionRuleEngine.evaluateSingleAdopterSlot(
                            adopter = mandatorySpouse,
                            child = existing,
                            role = if (mandatorySpouse.gender.equals("Female", ignoreCase = true)) "adoptive mother" else "adoptive father",
                            allPersons = all,
                            checkSlotOccupancy = false,
                            prefix = "Joint spouse ${mandatorySpouse.firstName} (required by RA 11642 Sec. 21): "
                        )
                        if (spIssues.isNotEmpty()) {
                            onFailure(IllegalArgumentException(spIssues.first().message))
                            return
                        }
                    }
                }
            }
            if (trimmedAmId != null) {
                val am = all.find { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.id, trimmedAmId) }
                if (am != null) {
                    if (!isSameTreeOrUnscoped(existing.treeId, am.treeId)) {
                        onFailure(IllegalArgumentException("Cannot link family members from two different trees."))
                        return
                    }
                    val issues = com.example.btproject2.engine.RelativeAdoptionRuleEngine.evaluateSingleAdopterSlot(
                        adopter = am,
                        child = existing,
                        role = "adoptive mother",
                        allPersons = all,
                        checkSlotOccupancy = false
                    )
                    if (issues.isNotEmpty()) {
                        onFailure(IllegalArgumentException(issues.first().message))
                        return
                    }
                    val mandatorySpouse = com.example.btproject2.engine.RelativeAdoptionRuleEngine.findMandatoryJointSpouse(am, existing, all)
                    if (mandatorySpouse != null && !com.example.btproject2.engine.FamilyLinkValidator.isSameId(mandatorySpouse.id, proposedChild.adoptiveFatherId)) {
                        val spIssues = com.example.btproject2.engine.RelativeAdoptionRuleEngine.evaluateSingleAdopterSlot(
                            adopter = mandatorySpouse,
                            child = existing,
                            role = if (mandatorySpouse.gender.equals("Female", ignoreCase = true)) "adoptive mother" else "adoptive father",
                            allPersons = all,
                            checkSlotOccupancy = false,
                            prefix = "Joint spouse ${mandatorySpouse.firstName} (required by RA 11642 Sec. 21): "
                        )
                        if (spIssues.isNotEmpty()) {
                            onFailure(IllegalArgumentException(spIssues.first().message))
                            return
                        }
                    }
                }
            }
        }

        val childRef = db.collection("persons").document(trimmedCid)
        val fatherRef = trimmedAfId?.let { db.collection("persons").document(it) }
        val motherRef = trimmedAmId?.let { db.collection("persons").document(it) }

        db.runTransaction { tx ->
            val childSnap = tx.get(childRef)
            val fatherSnap = fatherRef?.let { tx.get(it) }
            val motherSnap = motherRef?.let { tx.get(it) }

            val liveChild = (if (childSnap.exists()) documentToPerson(childSnap) else null)
                ?: throw ConcurrentLinkConflictException("Someone else just removed this family member. Refresh your tree and try again.")

            val liveFather = if (fatherSnap != null) {
                val parsed = (if (fatherSnap.exists()) documentToPerson(fatherSnap) else null)
                    ?: throw ConcurrentLinkConflictException("Someone else just removed the selected adoptive father. Refresh your tree and try again.")
                if (!isSameTreeOrUnscoped(liveChild.treeId, parsed.treeId)) {
                    throw IllegalArgumentException("Cannot link family members from two different trees.")
                }
                parsed
            } else null

            val liveMother = if (motherSnap != null) {
                val parsed = (if (motherSnap.exists()) documentToPerson(motherSnap) else null)
                    ?: throw ConcurrentLinkConflictException("Someone else just removed the selected adoptive mother. Refresh your tree and try again.")
                if (!isSameTreeOrUnscoped(liveChild.treeId, parsed.treeId)) {
                    throw IllegalArgumentException("Cannot link family members from two different trees.")
                }
                parsed
            } else null

            val now = maxOf(System.currentTimeMillis(), liveChild.updatedAt + 1L)
            val updates = mutableMapOf<String, Any?>("updatedAt" to now)
            val nextAfId = if (touchFather) trimmedAfId else liveChild.adoptiveFatherId
            val nextAmId = if (touchMother) trimmedAmId else liveChild.adoptiveMotherId
            if (touchFather) updates["adoptiveFatherId"] = nextAfId
            if (touchMother) updates["adoptiveMotherId"] = nextAmId

            tx.set(childRef, updates, SetOptions.merge())

            val updatedChild = liveChild.copy(
                adoptiveFatherId = nextAfId,
                adoptiveMotherId = nextAmId,
                updatedAt = now
            )
            Triple(updatedChild, liveFather, liveMother)
        }.addOnSuccessListener { (updatedChild, liveFather, liveMother) ->
            updatePersonInCache(updatedChild, allowBlankOverwrite = true)
            if (touchFather) {
                CentralTreeSynchronizer.getInstance().notifyAdoptiveChanged(
                    child = updatedChild,
                    parent = liveFather,
                    role = "adoptive_father",
                    isRemoval = (trimmedAfId == null),
                    sourceScreen = sourceScreen
                )
            }
            if (touchMother) {
                CentralTreeSynchronizer.getInstance().notifyAdoptiveChanged(
                    child = updatedChild,
                    parent = liveMother,
                    role = "adoptive_mother",
                    isRemoval = (trimmedAmId == null),
                    sourceScreen = sourceScreen
                )
            }
            reconcileTreeConsanguineousBirthFlags(updatedChild.treeId, sourceScreen = sourceScreen)
            onSuccess(updatedChild)
        }.addOnFailureListener { err ->
            onFailure(err)
        }
    }

    /**
     * NEW: Set a child's parent (add child relationship) transactionally.
     * Sets the appropriate parent field on the child document.
     * ALL legal adoptive links ALWAYS route to the dedicated `adoptiveFatherId` / `adoptiveMotherId` slots
     * (never overwriting `fatherId` / `motherId` even when a birth parent slot is blank), and atomically
     * include an optional [jointSpouseId] under RA 11642 Sec. 21.
     */
    fun setChildParent(
        childId: String,
        parentId: String,
        parentGender: String,
        onSuccess: () -> Unit,
        onFailure: (Exception) -> Unit,
        relationshipType: String = "Biological",
        allowSpouseCoParent: Boolean = false,
        optFillMiddleName: String? = null,
        isVerifiedConsanguineousBirth: Boolean = false,
        consanguineousParentageNote: String = "",
        jointSpouseId: String? = null
    ) {
        val trimmedCid = childId.trim()
        val trimmedPid = parentId.trim()
        if (trimmedCid.isBlank() || trimmedPid.isBlank()) {
            onFailure(IllegalArgumentException("Member ID cannot be empty"))
            return
        }
        val isFemaleParent = parentGender.equals("female", ignoreCase = true)
        val role = if (isFemaleParent) ParentRole.MOTHER else ParentRole.FATHER
        val normalizedRelType = if (relationshipType.equals("Adoptive", ignoreCase = true) ||
            relationshipType.equals("Adopted", ignoreCase = true)
        ) "Adoptive" else "Biological"

        if (normalizedRelType == "Adoptive") {
            val trimmedSpouseId = jointSpouseId?.trim()?.ifEmpty { null }
            if (trimmedSpouseId != null) {
                linkLegalAdoptiveParents(
                    childId = trimmedCid,
                    adoptiveFatherId = if (isFemaleParent) trimmedSpouseId else trimmedPid,
                    adoptiveMotherId = if (isFemaleParent) trimmedPid else trimmedSpouseId,
                    sourceScreen = "setChildParent",
                    onSuccess = { onSuccess() },
                    onFailure = onFailure
                )
            } else {
                updateAdoptiveParent(
                    personId = trimmedCid,
                    adoptiveParentId = trimmedPid,
                    isFemaleParent = isFemaleParent,
                    sourceScreen = "setChildParent",
                    onSuccess = onSuccess,
                    onFailure = onFailure
                )
            }
            return
        }

        updateParentSlot(
            personId = trimmedCid,
            parentId = trimmedPid,
            role = role,
            relationshipType = normalizedRelType,
            sourceScreen = "setChildParent",
            emitAdoptiveDirectly = false,
            allowSpouseCoParent = allowSpouseCoParent,
            optFillMiddleName = optFillMiddleName,
            isVerifiedConsanguineousBirth = isVerifiedConsanguineousBirth,
            consanguineousParentageNote = consanguineousParentageNote,
            onSuccess = onSuccess,
            onFailure = onFailure
        )
    }

    fun getChildren(
        personId: String,
        treeId: String,
        onSuccess: (List<Person>) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        val trimmedPid = personId.trim()
        val cached = inMemoryPersonsCache
        if (!cached.isNullOrEmpty()) {
            val sanitized = sanitizeTreeRecords(cached)
            val cachedChildren = sanitized.filter {
                it.hasAnyParent(trimmedPid) &&
                (if (treeId.isEmpty()) true else if (treeId == "default_tree") (it.treeId.isEmpty() || it.treeId == "default_tree") else it.treeId == treeId)
            }.sortedBy { it.birthDate }
            onSuccess(cachedChildren)
        }

        val fTask = db.collection("persons").whereEqualTo("fatherId", trimmedPid).get()
        val mTask = db.collection("persons").whereEqualTo("motherId", trimmedPid).get()
        val afTask = db.collection("persons").whereEqualTo("adoptiveFatherId", trimmedPid).get()
        val amTask = db.collection("persons").whereEqualTo("adoptiveMotherId", trimmedPid).get()

        Tasks.whenAllComplete(fTask, mTask, afTask, amTask)
            .addOnSuccessListener {
                val collected = mutableListOf<Person>()
                listOf(fTask, mTask, afTask, amTask).forEach { t ->
                    if (t.isSuccessful) {
                        collected.addAll(t.result?.mapNotNull { documentToPerson(it) }.orEmpty())
                    }
                }
                if (!fTask.isSuccessful && !mTask.isSuccessful && !afTask.isSuccessful && !amTask.isSuccessful) {
                    if (cached.isNullOrEmpty()) {
                        onFailure(fTask.exception ?: IllegalStateException("Unable to load children"))
                    }
                    return@addOnSuccessListener
                }
                val treeFilter: (Person) -> Boolean = { p ->
                    if (treeId.isEmpty()) {
                        true
                    } else if (treeId == "default_tree") {
                        p.treeId.isEmpty() || p.treeId == "default_tree"
                    } else {
                        p.treeId == treeId
                    }
                }
                val serverChildren = collected
                    .distinctBy { it.id }
                    .filter(treeFilter)

                val currentCached = inMemoryPersonsCache.orEmpty().filter {
                    it.hasAnyParent(trimmedPid) && treeFilter(it)
                }
                val combined = (serverChildren + currentCached).distinctBy { it.id.trim().lowercase() }.sortedBy { it.birthDate }
                val sanitizedTree = sanitizeTreeRecords(getCachedPersons(treeId).orEmpty() + combined)
                val finalChildren = sanitizedTree.filter {
                    it.hasAnyParent(trimmedPid) && treeFilter(it)
                }.sortedBy { it.birthDate }
                onSuccess(finalChildren)
            }
            .addOnFailureListener {
                if (cached.isNullOrEmpty()) {
                    onFailure(it)
                }
            }
    }

    fun updateMemberPrivacy(
        personId: String,
        isPrivate: Boolean,
        onSuccess: () -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        db.collection("persons").document(personId)
            .update("isPrivate", isPrivate)
            .addOnSuccessListener { onSuccess() }
            .addOnFailureListener { onFailure(it) }
    }

    fun savePrivacySettings(
        settings: PrivacySettings,
        onSuccess: () -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        if (settings.treeId.isBlank()) {
            onFailure(IllegalArgumentException("Tree ID cannot be blank"))
            return
        }
        val privacyMap = mapOf(
            "treeId" to settings.treeId,
            "isPrivateTree" to settings.isPrivateTree,
            "privateTree" to settings.isPrivateTree,
            "hideBirthDates" to settings.hideBirthDates,
            "hideNotes" to settings.hideNotes,
            "hideDeceasedStatus" to settings.hideDeceasedStatus,
            "protectLivingRelatives" to settings.protectLivingRelatives,
            "isTreeLocked" to settings.isTreeLocked,
            "allowEditorDelete" to settings.allowEditorDelete,
            "allowViewerExport" to settings.allowViewerExport,
            "backupStewardUserId" to settings.backupStewardUserId,
            "backupStewardName" to settings.backupStewardName,
            "backupStewardEmail" to settings.backupStewardEmail,
            "recoveryRequestedByUid" to settings.recoveryRequestedByUid,
            "recoveryRequestedByName" to settings.recoveryRequestedByName,
            "recoveryRequestedAt" to settings.recoveryRequestedAt,
            "recoveryExpiresAt" to settings.recoveryExpiresAt,
            "publicTree" to settings.publicTree,
            "hideLivingMembers" to settings.hideLivingMembers,
            "requireLogin" to settings.requireLogin,
            "viewerApproval" to settings.viewerApproval
        )
        db.collection("privacy").document(settings.treeId)
            .set(privacyMap, SetOptions.merge())
            .addOnSuccessListener {
                db.collection("trees").document(settings.treeId)
                    .set(
                        mapOf(
                            "isPrivate" to settings.isPrivateTree,
                            "private" to settings.isPrivateTree,
                            "isTreeLocked" to settings.isTreeLocked
                        ),
                        SetOptions.merge()
                    )
                CentralTreeSynchronizer.getInstance().notifyPrivacySettingsChanged(settings.treeId)
                onSuccess()
            }
            .addOnFailureListener { onFailure(it) }
    }

    private fun snapshotToPrivacySettings(
        doc: com.google.firebase.firestore.DocumentSnapshot?,
        treeId: String
    ): PrivacySettings {
        val raw = doc?.toObject(PrivacySettings::class.java)
        val isPriv = doc?.getBoolean("isPrivateTree")
            ?: doc?.getBoolean("privateTree")
            ?: raw?.isPrivateTree
            ?: true
        val protectLiving = doc?.getBoolean("protectLivingRelatives")
            ?: raw?.protectLivingRelatives
            ?: true
        val locked = doc?.getBoolean("isTreeLocked")
            ?: raw?.isTreeLocked
            ?: false
        return (raw ?: PrivacySettings(treeId = treeId, requireLogin = true)).copy(
            treeId = treeId,
            isPrivateTree = isPriv,
            protectLivingRelatives = protectLiving,
            isTreeLocked = locked
        )
    }

    fun getPrivacySettings(
        treeId: String,
        onSuccess: (PrivacySettings) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        if (treeId.isBlank()) {
            onSuccess(PrivacySettings(treeId = "", isPrivateTree = true, protectLivingRelatives = true))
            return
        }
        db.collection("privacy").document(treeId).get()
            .addOnSuccessListener { doc ->
                onSuccess(snapshotToPrivacySettings(doc, treeId))
            }
            .addOnFailureListener { onFailure(it) }
    }

    fun listenToPrivacySettings(
        treeId: String,
        onUpdate: (PrivacySettings) -> Unit,
        onError: (Exception) -> Unit = {}
    ): com.google.firebase.firestore.ListenerRegistration? {
        if (treeId.isBlank()) return null
        return db.collection("privacy").document(treeId)
            .addSnapshotListener { snap, error ->
                if (error != null) {
                    onError(error)
                    return@addSnapshotListener
                }
                if (snap != null) {
                    onUpdate(snapshotToPrivacySettings(snap, treeId))
                }
            }
    }

    fun getRecentCount(
        treeId: String,
        daysCutoff: Int = 7,
        onSuccess: (Int) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        val cutoffMs = System.currentTimeMillis() - daysCutoff.toLong() * 24 * 60 * 60 * 1000
        // Query by treeId only and filter createdAt client-side so Firestore never fails with FAILED_PRECONDITION (missing composite index)
        db.collection("persons")
            .whereEqualTo("treeId", treeId)
            .get()
            .addOnSuccessListener { result ->
                val recentCount = result.documents.count { doc ->
                    val createdAt = (doc.get("createdAt") as? Number)?.toLong() ?: 0L
                    createdAt > cutoffMs
                }
                onSuccess(recentCount)
            }
            .addOnFailureListener { onFailure(it) }
    }

    fun getBranchCount(
        userId: String,
        onSuccess: (Int) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        if (userId.isBlank()) {
            onSuccess(1)
            return
        }
        db.collection("trees")
            .whereEqualTo("ownerId", userId)
            .get()
            .addOnSuccessListener { ownerResult ->
                val ids = ownerResult.documents.map { it.id }.toMutableSet()
                db.collection("trees")
                    .whereEqualTo("createdBy", userId)
                    .get()
                    .addOnSuccessListener { createdResult ->
                        createdResult.documents.forEach { ids.add(it.id) }
                        onSuccess(if (ids.isEmpty()) 1 else ids.size)
                    }
                    .addOnFailureListener {
                        onSuccess(if (ids.isEmpty()) 1 else ids.size)
                    }
            }
            .addOnFailureListener { onSuccess(1) }
    }

    fun deletePerson(
        personId: String,
        onSuccess: () -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        val trimmedId = personId.trim()
        if (trimmedId.isBlank()) {
            onFailure(IllegalArgumentException("Member ID cannot be empty"))
            return
        }

        // 1. Fetch member document first to preserve complete soft-delete archive (including child & spouse links)
        db.collection("persons").document(trimmedId).get()
            .addOnSuccessListener { docSnapshot ->
                val person = documentToPerson(docSnapshot) ?: docSnapshot.toObject(Person::class.java)?.copy(id = trimmedId)
                val targetTreeId = person?.treeId.orEmpty().trim()
                val cachedTreeMembers = getCachedPersons(targetTreeId.ifBlank { null }).orEmpty()

                val performSoftDeleteAndCleanup: (String, List<Person>) -> Unit = { treeName, treeMembers ->
                    val currentUser = FirebaseAuth.getInstance().currentUser
                    val archivedRecord = buildArchivedMemberSnapshot(
                        person = person ?: Person(id = trimmedId),
                        treeMembers = treeMembers,
                        treeName = treeName,
                        deletedBy = currentUser?.email ?: "user",
                        deletedByName = currentUser?.displayName ?: "Editor"
                    )

                    // Write soft-delete archive into Firestore BEFORE deleting and clearing links
                    db.collection("archived_deleted_members").document(trimmedId)
                        .set(archivedRecord)
                        .addOnCompleteListener {
                            // Query ALL affected relatives BEFORE committing atomic delete + link cleanup
                            val fQuery = db.collection("persons").whereEqualTo("fatherId", trimmedId).get()
                            val mQuery = db.collection("persons").whereEqualTo("motherId", trimmedId).get()
                            val afQuery = db.collection("persons").whereEqualTo("adoptiveFatherId", trimmedId).get()
                            val amQuery = db.collection("persons").whereEqualTo("adoptiveMotherId", trimmedId).get()
                            val sQuery = db.collection("persons").whereEqualTo("spouseId", trimmedId).get()
                            val fsQuery = db.collection("persons").whereArrayContains("formerSpouseIds", trimmedId).get()

                            Tasks.whenAll(fQuery, mQuery, afQuery, amQuery, sQuery, fsQuery)
                                .addOnSuccessListener {
                                    val now = System.currentTimeMillis()
                                    val updatesByDocId = linkedMapOf<String, MutableMap<String, Any?>>()
                                    fun updatesFor(docId: String): MutableMap<String, Any?> =
                                        updatesByDocId.getOrPut(docId) { mutableMapOf("updatedAt" to now) }

                                    fQuery.result?.documents.orEmpty().forEach { doc ->
                                        if (doc.id != trimmedId) {
                                            updatesFor(doc.id).apply {
                                                put("fatherId", null)
                                                put("fatherRelationshipType", "")
                                                put("isVerifiedConsanguineousBirth", false)
                                            }
                                        }
                                    }
                                    mQuery.result?.documents.orEmpty().forEach { doc ->
                                        if (doc.id != trimmedId) {
                                            updatesFor(doc.id).apply {
                                                put("motherId", null)
                                                put("motherRelationshipType", "")
                                                put("isVerifiedConsanguineousBirth", false)
                                            }
                                        }
                                    }
                                    afQuery.result?.documents.orEmpty().forEach { doc ->
                                        if (doc.id != trimmedId) {
                                            updatesFor(doc.id)["adoptiveFatherId"] = null
                                        }
                                    }
                                    amQuery.result?.documents.orEmpty().forEach { doc ->
                                        if (doc.id != trimmedId) {
                                            updatesFor(doc.id)["adoptiveMotherId"] = null
                                        }
                                    }
                                    sQuery.result?.documents.orEmpty().forEach { doc ->
                                        if (doc.id != trimmedId) {
                                            updatesFor(doc.id).apply {
                                                put("spouseId", null)
                                                put("maritalStatus", "Single")
                                                put("marriageDate", "")
                                            }
                                        }
                                    }
                                    fsQuery.result?.documents.orEmpty().forEach { doc ->
                                        if (doc.id != trimmedId) {
                                            updatesFor(doc.id)["formerSpouseIds"] =
                                                com.google.firebase.firestore.FieldValue.arrayRemove(trimmedId)
                                        }
                                    }

                                    val writeOps = mutableListOf<(com.google.firebase.firestore.WriteBatch) -> Unit>()
                                    writeOps.add { batch ->
                                        batch.delete(db.collection("persons").document(trimmedId))
                                    }
                                    updatesByDocId.forEach { (relDocId, fields) ->
                                        writeOps.add { batch ->
                                            batch.set(
                                                db.collection("persons").document(relDocId),
                                                fields,
                                                SetOptions.merge()
                                            )
                                        }
                                    }

                                    commitBatchedWrites(
                                        writeActions = writeOps,
                                        chunkSize = 400,
                                        onSuccess = {
                                            applyDeletedMemberToCache(trimmedId)
                                            prunePersonFromCustomLayout(targetTreeId, trimmedId)
                                            if (targetTreeId.isNotBlank()) {
                                                val remainingCount = getCachedPersons(targetTreeId)?.size
                                                    ?: treeMembers.count {
                                                        !com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.id, trimmedId)
                                                    }
                                                reconcileTreeMemberCount(targetTreeId, remainingCount)
                                            }
                                            val memberName = "${person?.firstName.orEmpty()} ${person?.lastName.orEmpty()}".trim().ifBlank { "Family Member" }
                                            val activity = ActivityRecord(
                                                id = java.util.UUID.randomUUID().toString(),
                                                treeId = targetTreeId,
                                                userId = currentUser?.uid.orEmpty(),
                                                userName = currentUser?.displayName ?: currentUser?.email ?: "Editor",
                                                type = "MEMBER_DELETED",
                                                description = "Deleted $memberName from $treeName. Tap to restore or request recovery.",
                                                targetId = trimmedId,
                                                targetName = memberName,
                                                timestamp = now
                                            )
                                            logActivity(activity, onSuccess = {}, onFailure = {})
                                            val affectedSet = (archivedRecord.formerFatherChildIds +
                                                archivedRecord.formerMotherChildIds +
                                                listOfNotNull(archivedRecord.originalSpouseId) +
                                                updatesByDocId.keys).toSet()
                                            touchTreeUpdatedAt(targetTreeId, now)
                                            CentralTreeSynchronizer.getInstance().notifyMemberDeleted(
                                                deletedPersonId = trimmedId,
                                                treeId = targetTreeId,
                                                affectedRelatives = affectedSet,
                                                sourceScreen = "deletePerson"
                                            )
                                            logUserPlatformTrail(
                                                actionType = "MEMBER_DELETED",
                                                category = "MEMBERS",
                                                details = "User {user} deleted 1 member record (10s self-undo available)."
                                            )
                                            reconcileTreeConsanguineousBirthFlags(targetTreeId, sourceScreen = "deletePerson")
                                            onSuccess()
                                        },
                                        onFailure = { err -> onFailure(err) }
                                    )
                                }
                                .addOnFailureListener { err -> onFailure(err) }
                        }
                }

                val resolveTreeAndArchive: (List<Person>) -> Unit = { treeMembers ->
                    if (targetTreeId.isNotBlank()) {
                        getTree(targetTreeId, onSuccess = { tree ->
                            performSoftDeleteAndCleanup(tree?.name ?: "Family Tree", treeMembers)
                        }, onFailure = {
                            performSoftDeleteAndCleanup("Family Tree", treeMembers)
                        })
                    } else {
                        performSoftDeleteAndCleanup("Family Tree", treeMembers)
                    }
                }

                if (cachedTreeMembers.isNotEmpty()) {
                    resolveTreeAndArchive(cachedTreeMembers)
                } else if (targetTreeId.isNotBlank()) {
                    db.collection("persons").whereEqualTo("treeId", targetTreeId).get()
                        .addOnSuccessListener { snap ->
                            val members = snap.documents.mapNotNull { documentToPerson(it) }
                            resolveTreeAndArchive(members)
                        }
                        .addOnFailureListener {
                            resolveTreeAndArchive(emptyList())
                        }
                } else {
                    resolveTreeAndArchive(emptyList())
                }
            }
            .addOnFailureListener {
                // If initial fetch fails (e.g. offline/error), fallback to direct delete + cache/relative cleanup
                val fallbackTreeId = inMemoryPersonsCache
                    ?.find { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.id, trimmedId) }
                    ?.treeId
                    .orEmpty()
                db.collection("persons").document(trimmedId)
                    .delete()
                    .addOnSuccessListener {
                        cleanupRelativeReferences(trimmedId)
                        prunePersonFromCustomLayout(fallbackTreeId, trimmedId)
                        if (fallbackTreeId.isNotBlank()) {
                            getCachedPersons(fallbackTreeId)?.size?.let { remaining ->
                                reconcileTreeMemberCount(fallbackTreeId, remaining)
                            }
                        }
                        CentralTreeSynchronizer.getInstance().notifyMemberDeleted(
                            deletedPersonId = trimmedId,
                            treeId = fallbackTreeId,
                            affectedRelatives = emptySet(),
                            sourceScreen = "deletePerson"
                        )
                        onSuccess()
                    }
                    .addOnFailureListener { onFailure(it) }
            }
    }

    private fun applyDeletedMemberToCache(personId: String) {
        val trimmedId = personId.trim()
        removePersonFromCache(trimmedId)
        val now = System.currentTimeMillis()
        inMemoryPersonsCache = inMemoryPersonsCache?.map {
            var updated = it
            var touched = false
            if (com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.fatherId, trimmedId)) {
                updated = updated.copy(fatherId = null, fatherRelationshipType = "", isVerifiedConsanguineousBirth = false)
                touched = true
            }
            if (com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.motherId, trimmedId)) {
                updated = updated.copy(motherId = null, motherRelationshipType = "", isVerifiedConsanguineousBirth = false)
                touched = true
            }
            if (com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.adoptiveFatherId, trimmedId)) {
                updated = updated.copy(adoptiveFatherId = null)
                touched = true
            }
            if (com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.adoptiveMotherId, trimmedId)) {
                updated = updated.copy(adoptiveMotherId = null)
                touched = true
            }
            if (com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.spouseId, trimmedId)) {
                updated = updated.copy(spouseId = null, maritalStatus = "Single", marriageDate = "")
                touched = true
            }
            if (it.formerSpouseIds.any { fId -> com.example.btproject2.engine.FamilyLinkValidator.isSameId(fId, trimmedId) }) {
                updated = updated.copy(formerSpouseIds = it.formerSpouseIds.filterNot { fId -> com.example.btproject2.engine.FamilyLinkValidator.isSameId(fId, trimmedId) })
                touched = true
            }
            if (touched) updated.copy(updatedAt = now) else updated
        }
    }

    private fun cleanupRelativeReferences(personId: String) {
        val trimmedId = personId.trim()
        if (trimmedId.isBlank()) return
        applyDeletedMemberToCache(trimmedId)

        val now = System.currentTimeMillis()
        val fQuery = db.collection("persons").whereEqualTo("fatherId", trimmedId).get()
        val mQuery = db.collection("persons").whereEqualTo("motherId", trimmedId).get()
        val afQuery = db.collection("persons").whereEqualTo("adoptiveFatherId", trimmedId).get()
        val amQuery = db.collection("persons").whereEqualTo("adoptiveMotherId", trimmedId).get()
        val sQuery = db.collection("persons").whereEqualTo("spouseId", trimmedId).get()
        val fsQuery = db.collection("persons").whereArrayContains("formerSpouseIds", trimmedId).get()

        Tasks.whenAllComplete(fQuery, mQuery, afQuery, amQuery, sQuery, fsQuery).addOnCompleteListener {
            val writeOps = mutableListOf<(com.google.firebase.firestore.WriteBatch) -> Unit>()
            if (fQuery.isSuccessful) {
                fQuery.result?.documents.orEmpty().forEach { doc ->
                    writeOps.add { b ->
                        b.update(
                            doc.reference,
                            mapOf(
                                "fatherId" to null,
                                "fatherRelationshipType" to "",
                                "isVerifiedConsanguineousBirth" to false,
                                "updatedAt" to now
                            )
                        )
                    }
                }
            }
            if (mQuery.isSuccessful) {
                mQuery.result?.documents.orEmpty().forEach { doc ->
                    writeOps.add { b ->
                        b.update(
                            doc.reference,
                            mapOf(
                                "motherId" to null,
                                "motherRelationshipType" to "",
                                "isVerifiedConsanguineousBirth" to false,
                                "updatedAt" to now
                            )
                        )
                    }
                }
            }
            if (afQuery.isSuccessful) {
                afQuery.result?.documents.orEmpty().forEach { doc ->
                    writeOps.add { b ->
                        b.update(
                            doc.reference,
                            mapOf(
                                "adoptiveFatherId" to null,
                                "updatedAt" to now
                            )
                        )
                    }
                }
            }
            if (amQuery.isSuccessful) {
                amQuery.result?.documents.orEmpty().forEach { doc ->
                    writeOps.add { b ->
                        b.update(
                            doc.reference,
                            mapOf(
                                "adoptiveMotherId" to null,
                                "updatedAt" to now
                            )
                        )
                    }
                }
            }
            if (sQuery.isSuccessful) {
                sQuery.result?.documents.orEmpty().forEach { doc ->
                    writeOps.add { b ->
                        b.update(
                            doc.reference,
                            mapOf(
                                "spouseId" to null,
                                "maritalStatus" to "Single",
                                "marriageDate" to "",
                                "updatedAt" to now
                            )
                        )
                    }
                }
            }
            if (fsQuery.isSuccessful) {
                fsQuery.result?.documents.orEmpty().forEach { doc ->
                    writeOps.add { b ->
                        b.update(
                            doc.reference,
                            mapOf(
                                "formerSpouseIds" to com.google.firebase.firestore.FieldValue.arrayRemove(trimmedId),
                                "updatedAt" to now
                            )
                        )
                    }
                }
            }
            commitBatchedWrites(writeOps, chunkSize = 400, onSuccess = {}, onFailure = {})
        }
    }

    // ══════════════════════════════════════════════════════════════
    // USER PROFILE & ACCOUNT MANAGEMENT (Module 1)
    // ══════════════════════════════════════════════════════════════

    fun saveUserProfile(
        profile: UserProfile,
        onSuccess: () -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        db.collection("users").document(profile.id)
            .set(profile)
            .addOnSuccessListener { onSuccess() }
            .addOnFailureListener { onFailure(it) }
    }

    fun getUserProfile(
        userId: String,
        onSuccess: (UserProfile?) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        db.collection("users").document(userId).get()
            .addOnSuccessListener { doc ->
                onSuccess(doc.toObject(UserProfile::class.java))
            }
            .addOnFailureListener { onFailure(it) }
    }

    fun updateUserProfilePhoto(
        userId: String,
        photoUri: String,
        photoBase64: String,
        onSuccess: () -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        val updates = mapOf(
            "photoUri" to photoUri,
            "photoBase64" to photoBase64
        )
        db.collection("users").document(userId).update(updates)
            .addOnSuccessListener { onSuccess() }
            .addOnFailureListener {
                db.collection("users").document(userId).set(updates, com.google.firebase.firestore.SetOptions.merge())
                    .addOnSuccessListener { onSuccess() }
                    .addOnFailureListener { err -> onFailure(err) }
            }
    }

    /**
     * Executes the Clan Stewardship & Safe Account Deletion Pipeline:
     * 1. Erases the user's private profile in `users` collection.
     * 2. Checks each tree the user owns or belongs to:
     *    - If solo unshared tree (0 other collaborators, memberCount <= 1):
     *      safely purges the personal tree using deleteTree(treeId).
     *    - If collaborative / shared clan tree:
     *      - Detaches user from tree_members.
     *      - Updates tree creator to "Former Clan Contributor" if tree.createdBy == userId.
     *      - Removes userId from owners list if present.
     *      - Updates persons.createdBy to "Former Clan Contributor" so ancestral nodes
     *        remain intact without dangling user references.
     * 3. Clears local preferences and notifies CentralTreeSynchronizer.
     */
    fun deleteUserAccount(
        userId: String,
        context: Context? = null,
        onSuccess: () -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        if (userId.isBlank()) {
            onFailure(IllegalArgumentException("User ID cannot be empty"))
            return
        }

        // 1. Fetch all trees associated with the user
        getUserTrees(userId, onSuccess = { trees ->
            val proceedWithStewardshipAndDelete: (List<FamilyTree>, List<FamilyTree>) -> Unit = { soloTrees, sharedTrees ->
                // Purge confirmed solo trees
                for (solo in soloTrees) {
                    deleteTree(solo.id, context = context, onSuccess = {}, onFailure = {})
                }

                // Transition shared trees to Clan Stewardship
                for (shared in sharedTrees) {
                    if (shared.ownerId == userId) {
                        val nextOwner = shared.coOwnerIds.firstOrNull { it != userId } ?: "Former Clan Contributor"
                        val updatedCoOwners = shared.coOwnerIds.filter { it != nextOwner && it != userId }
                        val updates = mutableMapOf<String, Any>(
                            "ownerId" to nextOwner,
                            "ownerName" to if (nextOwner == "Former Clan Contributor") "Former Clan Contributor" else "Clan Co-Owner",
                            "coOwnerIds" to updatedCoOwners
                        )
                        db.collection("trees").document(shared.id).update(updates)
                    } else if (shared.coOwnerIds.contains(userId)) {
                        val updatedCoOwners = shared.coOwnerIds.filter { it != userId }
                        db.collection("trees").document(shared.id)
                            .update("coOwnerIds", updatedCoOwners)
                    }
                    // Detach from tree_members
                    db.collection("tree_members")
                        .whereEqualTo("treeId", shared.id)
                        .whereEqualTo("userId", userId)
                        .get()
                        .addOnSuccessListener { snaps ->
                            for (doc in snaps.documents) {
                                doc.reference.delete()
                            }
                        }
                    // Update person records created by this user in shared trees (keep all names/nodes intact)
                    db.collection("persons")
                        .whereEqualTo("treeId", shared.id)
                        .whereEqualTo("createdBy", userId)
                        .get()
                        .addOnSuccessListener { pSnaps ->
                            for (pDoc in pSnaps.documents) {
                                val pUpdates = mutableMapOf<String, Any>(
                                    "createdBy" to "Former Clan Contributor"
                                )
                                pDoc.reference.update(pUpdates)
                            }
                        }
                }

                // 2. Delete user profile record in 'users' collection
                db.collection("users").document(userId)
                    .delete()
                    .addOnSuccessListener {
                        logUserPlatformTrail(
                            actionType = "ACCOUNT_DELETED",
                            category = "ACCOUNTS",
                            details = "User {user} permanently deleted their account under Clan Stewardship."
                        )
                        if (context != null) {
                            TreePreferences.clear(context)
                        }
                        clearCache()
                        CentralTreeSynchronizer.getInstance().stopRealtimeListener()
                        CentralTreeSynchronizer.getInstance().resetForTesting()
                        onSuccess()
                    }
                    .addOnFailureListener { onFailure(it) }
            }

            val soloCandidates = trees.filter { t ->
                t.ownerId == userId && t.coOwnerIds.none { it != userId }
            }
            if (soloCandidates.isEmpty()) {
                proceedWithStewardshipAndDelete(emptyList(), trees)
            } else {
                val verifiedSoloIds = java.util.Collections.synchronizedSet(mutableSetOf<String>())
                val checkTasks = soloCandidates.map { candidate ->
                    db.collection("tree_members")
                        .whereEqualTo("treeId", candidate.id)
                        .get()
                        .continueWith { task ->
                            val hasOtherCollaborator = !task.isSuccessful || task.result?.documents?.any { d ->
                                val uid = d.getString("userId")?.trim().orEmpty()
                                uid.isNotEmpty() && uid != userId
                            } == true
                            if (!hasOtherCollaborator) {
                                verifiedSoloIds.add(candidate.id)
                            }
                        }
                }
                Tasks.whenAllComplete(checkTasks)
                    .addOnCompleteListener {
                        val soloTrees = trees.filter { it.id in verifiedSoloIds }
                        val sharedTrees = trees.filterNot { it.id in verifiedSoloIds }
                        proceedWithStewardshipAndDelete(soloTrees, sharedTrees)
                    }
            }

        }, onFailure = { err ->
            // If fetching trees fails, still delete the user profile document
            db.collection("users").document(userId)
                .delete()
                .addOnSuccessListener {
                    logUserPlatformTrail(
                        actionType = "ACCOUNT_DELETED",
                        category = "ACCOUNTS",
                        details = "User {user} permanently deleted their account under Clan Stewardship."
                    )
                    if (context != null) {
                        TreePreferences.clear(context)
                    }
                    clearCache()
                    onSuccess()
                }
                .addOnFailureListener { onFailure(err) }
        })
    }

    fun saveOnboardingState(
        userId: String,
        state: UserOnboardingState,
        onSuccess: () -> Unit = {},
        onFailure: (Exception) -> Unit = {}
    ) {
        if (userId.isEmpty()) return
        db.collection("users").document(userId)
            .set(mapOf("onboardingState" to state), SetOptions.merge())
            .addOnSuccessListener { onSuccess() }
            .addOnFailureListener { onFailure(it) }
    }

    fun getOnboardingState(
        userId: String,
        onSuccess: (UserOnboardingState?) -> Unit,
        onFailure: (Exception) -> Unit = {}
    ) {
        if (userId.isEmpty()) {
            onSuccess(null)
            return
        }
        db.collection("users").document(userId).get()
            .addOnSuccessListener { doc ->
                val state = doc.get("onboardingState", UserOnboardingState::class.java)
                onSuccess(state)
            }
            .addOnFailureListener { onFailure(it) }
    }

    // ══════════════════════════════════════════════════════════════
    // TREE OWNERSHIP & 6-CHARACTER INVITE CODE (Module 1, Fig 4 & 5)
    // ══════════════════════════════════════════════════════════════

    fun createTree(
        tree: FamilyTree,
        onSuccess: (FamilyTree) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        val docRef = if (tree.id.isNotEmpty()) db.collection("trees").document(tree.id)
                     else db.collection("trees").document()
        val inviteCode = if (tree.inviteCode.isNotBlank()) tree.inviteCode.replace(" ", "").trim().uppercase()
                         else generateInviteCode()
        val resolvedEmail = tree.ownerEmail.ifBlank { FirebaseAuth.getInstance().currentUser?.email.orEmpty() }
        val treeWithId = tree.copy(
            id = docRef.id,
            inviteCode = inviteCode,
            ownerEmail = resolvedEmail,
            memberQuota = tree.effectiveQuota
        )

        docRef.set(treeWithId)
            .addOnSuccessListener {
                // Ensure invite code is saved in dedicated inviteCodes collection
                val inviteRecord = InviteCodeRecord(
                    code = inviteCode,
                    treeId = treeWithId.id,
                    treeName = treeWithId.name,
                    createdBy = treeWithId.ownerId,
                    createdAt = System.currentTimeMillis(),
                    expiresAt = 0L,
                    usageLimit = 0,
                    usageCount = 0,
                    status = InviteCodeRecord.STATUS_ACTIVE
                )
                saveInviteCodeRecord(inviteRecord)

                // Automatically add creator as Owner
                val memberDoc = db.collection("tree_members").document()
                val ownerMember = TreeMember(
                    id = memberDoc.id,
                    treeId = treeWithId.id,
                    userId = treeWithId.ownerId,
                    userName = treeWithId.ownerName,
                    role = "Owner",
                    status = "Approved"
                )
                memberDoc.set(ownerMember)
                    .addOnSuccessListener { onSuccess(treeWithId) }
                    .addOnFailureListener { onSuccess(treeWithId) }
            }
            .addOnFailureListener { onFailure(it) }
    }

    fun getTree(
        treeId: String,
        onSuccess: (FamilyTree?) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        if (treeId.isBlank()) {
            onSuccess(null)
            return
        }
        db.collection("trees").document(treeId).get()
            .addOnSuccessListener { doc ->
                onSuccess(documentToFamilyTree(doc))
            }
            .addOnFailureListener { onFailure(it) }
    }


    fun saveCustomTreeLayout(
        layout: CustomTreeLayout,
        onSuccess: () -> Unit = {},
        onFailure: (Exception) -> Unit = {}
    ) {
        if (layout.treeId.isBlank()) {
            onSuccess()
            return
        }
        val cleanLayout = CustomTreeLayout.sanitize(layout)
        inMemoryLayoutCache[cleanLayout.treeId] = cleanLayout
        db.collection("trees").document(cleanLayout.treeId)
            .collection("layout_metadata").document("custom_layout")
            .set(cleanLayout.toFirestoreMap())
            .addOnSuccessListener {
                CentralTreeSynchronizer.getInstance().notifyTreeLayoutChanged(cleanLayout.treeId)
                onSuccess()
            }
            .addOnFailureListener { onFailure(it) }
    }

    fun getCustomTreeLayout(
        treeId: String,
        onSuccess: (CustomTreeLayout?) -> Unit,
        onFailure: (Exception) -> Unit = {}
    ) {
        if (treeId.isBlank()) {
            onSuccess(null)
            return
        }
        val cached = inMemoryLayoutCache[treeId]?.let { CustomTreeLayout.sanitize(it) }
        if (cached != null) {
            inMemoryLayoutCache[treeId] = cached
            onSuccess(cached)
        }
        db.collection("trees").document(treeId)
            .collection("layout_metadata").document("custom_layout")
            .get()
            .addOnSuccessListener { doc ->
                if (doc.exists()) {
                    val remote = CustomTreeLayout.fromFirestoreMap(treeId, doc.data)
                        ?: doc.toObject(CustomTreeLayout::class.java)?.let { CustomTreeLayout.sanitize(it) }
                    if (remote != null) {
                        inMemoryLayoutCache[treeId] = remote
                        onSuccess(remote)
                    } else if (cached == null) {
                        onSuccess(null)
                    }
                } else if (cached == null) {
                    onSuccess(null)
                }
            }
            .addOnFailureListener { onFailure(it) }
    }

    fun saveInviteCodeRecord(
        record: InviteCodeRecord,
        onSuccess: () -> Unit = {},
        onFailure: (Exception) -> Unit = {}
    ) {
        val normalizedCode = record.code.replace(" ", "").trim().uppercase()
        if (normalizedCode.isBlank()) return
        val recordToSave = record.copy(code = normalizedCode)
        db.collection("inviteCodes").document(normalizedCode)
            .set(recordToSave, SetOptions.merge())
            .addOnSuccessListener { onSuccess() }
            .addOnFailureListener { onFailure(it) }
    }

    fun getInviteCodeRecord(
        code: String,
        onSuccess: (InviteCodeRecord?) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        val normalizedCode = code.replace(" ", "").trim().uppercase()
        if (normalizedCode.isBlank()) {
            onSuccess(null)
            return
        }

        // 1. Direct document ID lookup in inviteCodes collection (O(1))
        db.collection("inviteCodes").document(normalizedCode).get()
            .addOnSuccessListener { doc ->
                if (doc.exists()) {
                    val record = doc.toObject(InviteCodeRecord::class.java)
                    if (record != null) {
                        onSuccess(record)
                        return@addOnSuccessListener
                    }
                }

                // 2. Query lookup by field "code"
                db.collection("inviteCodes")
                    .whereEqualTo("code", normalizedCode)
                    .get()
                    .addOnSuccessListener { querySnapshot ->
                        if (!querySnapshot.isEmpty) {
                            val record = querySnapshot.documents.first().toObject(InviteCodeRecord::class.java)
                            if (record != null) {
                                onSuccess(record)
                                return@addOnSuccessListener
                            }
                        }

                        // 3. Fallback: Search trees collection for legacy inviteCode
                        db.collection("trees")
                            .whereEqualTo("inviteCode", normalizedCode)
                            .get()
                            .addOnSuccessListener { treeSnapshot ->
                                if (!treeSnapshot.isEmpty) {
                                    val treeDoc = treeSnapshot.documents.first()
                                    val tree = documentToFamilyTree(treeDoc)
                                    if (tree != null) {
                                        val backfilled = InviteCodeRecord(
                                            code = normalizedCode,
                                            treeId = tree.id,
                                            treeName = tree.name,
                                            createdBy = tree.ownerId,
                                            createdAt = System.currentTimeMillis(),
                                            expiresAt = 0L,
                                            usageLimit = 0,
                                            usageCount = 0,
                                            status = InviteCodeRecord.STATUS_ACTIVE
                                        )
                                        saveInviteCodeRecord(backfilled)
                                        onSuccess(backfilled)
                                        return@addOnSuccessListener
                                    }
                                }

                                // 4. No unindexed full-table scan fallback; indexed lookup exhausted
                                onSuccess(null)
                            }
                            .addOnFailureListener {
                                onSuccess(null)
                            }
                    }
                    .addOnFailureListener {
                        onSuccess(null)
                    }
            }
            .addOnFailureListener { primaryEx ->
                android.util.Log.w("FirestoreHelper", "Direct inviteCodes lookup failed: ${primaryEx.message}")
                // Fallback attempt with query lookup in case client has cached query data or doc lookup was blocked
                db.collection("inviteCodes")
                    .whereEqualTo("code", normalizedCode)
                    .get()
                    .addOnSuccessListener { querySnapshot ->
                        if (!querySnapshot.isEmpty) {
                            val record = querySnapshot.documents.first().toObject(InviteCodeRecord::class.java)
                            if (record != null) {
                                onSuccess(record)
                                return@addOnSuccessListener
                            }
                        }
                        onFailure(primaryEx)
                    }
                    .addOnFailureListener {
                        onFailure(primaryEx)
                    }
            }
    }

    fun incrementInviteCodeUsage(
        code: String,
        currentUsage: Int,
        limit: Int,
        onSuccess: () -> Unit = {},
        onFailure: (Exception) -> Unit = {}
    ) {
        val normalizedCode = code.replace(" ", "").trim().uppercase()
        if (normalizedCode.isBlank()) return
        val newCount = currentUsage + 1
        val newStatus = if (limit > 0 && newCount >= limit) InviteCodeRecord.STATUS_USED else InviteCodeRecord.STATUS_ACTIVE
        val updates = mapOf(
            "usageCount" to newCount,
            "status" to newStatus
        )
        db.collection("inviteCodes").document(normalizedCode)
            .update(updates)
            .addOnSuccessListener { onSuccess() }
            .addOnFailureListener { onFailure(it) }
    }

    fun updateTreeInviteCode(
        treeId: String,
        inviteCode: String,
        treeName: String = "",
        createdBy: String = "",
        onSuccess: () -> Unit = {},
        onFailure: (Exception) -> Unit = {}
    ) {
        if (treeId.isBlank()) return
        val normalizedCode = inviteCode.replace(" ", "").trim().uppercase()
        val data = mapOf(
            "inviteCode" to normalizedCode,
            "id" to treeId
        )
        db.collection("trees").document(treeId)
            .set(data, SetOptions.merge())
            .addOnSuccessListener {
                val inviteRecord = InviteCodeRecord(
                    code = normalizedCode,
                    treeId = treeId,
                    treeName = treeName,
                    createdBy = createdBy,
                    createdAt = System.currentTimeMillis(),
                    expiresAt = 0L,
                    usageLimit = 0,
                    usageCount = 0,
                    status = InviteCodeRecord.STATUS_ACTIVE
                )
                saveInviteCodeRecord(inviteRecord, onSuccess = onSuccess, onFailure = onFailure)
            }
            .addOnFailureListener { onFailure(it) }
    }

    fun getTreeByInviteCode(
        inviteCode: String,
        onSuccess: (FamilyTree?) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        val normalizedCode = inviteCode.replace(" ", "").trim().uppercase()
        getInviteCodeRecord(normalizedCode,
            onSuccess = { record ->
                if (record != null && record.treeId.isNotBlank()) {
                    getTree(record.treeId,
                        onSuccess = { tree ->
                            if (tree != null) {
                                onSuccess(tree)
                            } else {
                                searchTreesByInviteCode(normalizedCode, onSuccess, onFailure)
                            }
                        },
                        onFailure = {
                            searchTreesByInviteCode(normalizedCode, onSuccess, onFailure)
                        }
                    )
                } else {
                    searchTreesByInviteCode(normalizedCode, onSuccess, onFailure)
                }
            },
            onFailure = {
                searchTreesByInviteCode(normalizedCode, onSuccess, onFailure)
            }
        )
    }

    private fun searchTreesByInviteCode(
        normalizedCode: String,
        onSuccess: (FamilyTree?) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        db.collection("trees")
            .whereEqualTo("inviteCode", normalizedCode)
            .get()
            .addOnSuccessListener { result ->
                if (!result.isEmpty) {
                    val firstDoc = result.documents.first()
                    onSuccess(documentToFamilyTree(firstDoc))
                } else {
                    onSuccess(null)
                }
            }
            .addOnFailureListener { onFailure(it) }
    }

    /**
     * Retrieves or generates an independent unique Clan Merge Code for the specified tree.
     * This code is exclusively authorized for non-destructive Master Tree C synthesis
     * and is completely isolated from general member join codes.
     */
    fun getOrCreateTreeMergeInviteCode(
        treeId: String,
        treeName: String,
        ownerId: String,
        ownerName: String = "Owner",
        onSuccess: (String) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        if (treeId.isBlank()) {
            onFailure(IllegalArgumentException("Tree ID cannot be blank"))
            return
        }
        getTree(treeId,
            onSuccess = { tree ->
                if (tree != null && tree.mergeInviteCode.isNotBlank()) {
                    val code = tree.mergeInviteCode.replace(" ", "").trim().uppercase()
                    val mergeDocRef = db.collection("mergeInviteCodes").document(code)
                    mergeDocRef.get().addOnSuccessListener { snap ->
                        if (!snap.exists()) {
                            val data = mapOf(
                                "code" to code,
                                "treeId" to tree.id,
                                "treeName" to tree.name,
                                "ownerId" to (tree.ownerId.ifBlank { ownerId }),
                                "ownerName" to (tree.ownerName.ifBlank { ownerName }),
                                "createdAt" to System.currentTimeMillis(),
                                "status" to "ACTIVE"
                            )
                            mergeDocRef.set(data)
                        }
                        onSuccess(code)
                    }.addOnFailureListener {
                        onSuccess(code)
                    }
                } else {
                    val generated = generateMergeInviteCode()
                    val treeRef = db.collection("trees").document(treeId)
                    val mergeDocRef = db.collection("mergeInviteCodes").document(generated)
                    val data = mapOf(
                        "code" to generated,
                        "treeId" to treeId,
                        "treeName" to (tree?.name?.ifBlank { treeName } ?: treeName),
                        "ownerId" to (tree?.ownerId?.ifBlank { ownerId } ?: ownerId),
                        "ownerName" to (tree?.ownerName?.ifBlank { ownerName } ?: ownerName),
                        "createdAt" to System.currentTimeMillis(),
                        "status" to "ACTIVE"
                    )
                    db.runBatch { batch ->
                        batch.update(treeRef, "mergeInviteCode", generated)
                        batch.set(mergeDocRef, data)
                    }.addOnSuccessListener {
                        onSuccess(generated)
                    }.addOnFailureListener {
                        treeRef.update("mergeInviteCode", generated)
                        mergeDocRef.set(data)
                            .addOnSuccessListener { onSuccess(generated) }
                            .addOnFailureListener { onFailure(it) }
                    }
                }
            },
            onFailure = { onFailure(it) }
        )
    }

    /**
     * Regenerates a fresh independent Clan Merge Code, invalidating any previous merge code.
     */
    fun regenerateTreeMergeInviteCode(
        treeId: String,
        treeName: String,
        ownerId: String,
        ownerName: String = "Owner",
        onSuccess: (String) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        if (treeId.isBlank()) {
            onFailure(IllegalArgumentException("Tree ID cannot be blank"))
            return
        }
        val newCode = generateMergeInviteCode()
        getTree(treeId,
            onSuccess = { tree ->
                val oldCode = tree?.mergeInviteCode?.trim()?.uppercase().orEmpty()
                val treeRef = db.collection("trees").document(treeId)
                val newDocRef = db.collection("mergeInviteCodes").document(newCode)
                val data = mapOf(
                    "code" to newCode,
                    "treeId" to treeId,
                    "treeName" to (tree?.name?.ifBlank { treeName } ?: treeName),
                    "ownerId" to (tree?.ownerId?.ifBlank { ownerId } ?: ownerId),
                    "ownerName" to (tree?.ownerName?.ifBlank { ownerName } ?: ownerName),
                    "createdAt" to System.currentTimeMillis(),
                    "status" to "ACTIVE"
                )
                db.runBatch { batch ->
                    if (oldCode.isNotBlank()) {
                        val oldDocRef = db.collection("mergeInviteCodes").document(oldCode)
                        batch.delete(oldDocRef)
                    }
                    batch.update(treeRef, "mergeInviteCode", newCode)
                    batch.set(newDocRef, data)
                }.addOnSuccessListener {
                    onSuccess(newCode)
                }.addOnFailureListener {
                    treeRef.update("mergeInviteCode", newCode)
                    newDocRef.set(data)
                        .addOnSuccessListener { onSuccess(newCode) }
                        .addOnFailureListener { onFailure(it) }
                }
            },
            onFailure = { onFailure(it) }
        )
    }

    /**
     * Looks up a Family Tree exclusively by its independent Clan Merge Code.
     * Searches the dedicated 'mergeInviteCodes' collection first, with fallback to 'trees.mergeInviteCode'.
     */
    fun findTreeByMergeInviteCode(
        code: String,
        onSuccess: (FamilyTree?) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        val normalizedCode = code.replace(" ", "").trim().uppercase()
        if (normalizedCode.isBlank()) {
            onSuccess(null)
            return
        }
        val dispatchWithLiveMemberCount: (FamilyTree?) -> Unit = { resolvedTree ->
            if (resolvedTree == null || resolvedTree.id.isBlank()) {
                onSuccess(resolvedTree)
            } else {
                getPrivacySettings(
                    resolvedTree.id,
                    onSuccess = { privacy ->
                        if (privacy.isTreeLocked) {
                            onFailure(IllegalStateException("This family tree is currently locked by its owner and cannot accept branch merges."))
                        } else {
                            db.collection("persons")
                                .whereEqualTo("treeId", resolvedTree.id)
                                .get()
                                .addOnSuccessListener { snap ->
                                    val liveDocs = snap.documents.mapNotNull { documentToPerson(it) }
                                    val dedupPlan = planTreeDeduplication(liveDocs)
                                    val liveUniqueCount = dedupPlan.uniqueCount
                                    val effectiveCount = if (liveUniqueCount > 0) liveUniqueCount else resolvedTree.memberCount
                                    onSuccess(resolvedTree.copy(memberCount = effectiveCount))
                                }
                                .addOnFailureListener {
                                    onSuccess(resolvedTree)
                                }
                        }
                    },
                    onFailure = { onFailure(it) }
                )
            }
        }
        db.collection("mergeInviteCodes").document(normalizedCode).get()
            .addOnSuccessListener { doc ->
                if (doc.exists() && doc.getString("status") == "ACTIVE") {
                    val targetTreeId = doc.getString("treeId").orEmpty()
                    if (targetTreeId.isNotBlank()) {
                        getTree(targetTreeId, onSuccess = dispatchWithLiveMemberCount, onFailure = onFailure)
                    } else {
                        onSuccess(null)
                    }
                } else {
                    db.collection("trees")
                        .whereEqualTo("mergeInviteCode", normalizedCode)
                        .get()
                        .addOnSuccessListener { res ->
                            if (!res.isEmpty) {
                                dispatchWithLiveMemberCount(documentToFamilyTree(res.documents.first()))
                            } else {
                                // Graceful backward fallback to general invite code if entered
                                getTreeByInviteCode(normalizedCode, onSuccess = dispatchWithLiveMemberCount, onFailure = onFailure)
                            }
                        }
                        .addOnFailureListener { onFailure(it) }
                }
            }
            .addOnFailureListener { onFailure(it) }
    }

    // ══════════════════════════════════════════════════════════════
    // CLAN MERGE REQUEST & APPROVAL PIPELINE
    // ══════════════════════════════════════════════════════════════

    /**
     * Creates a new pending clan merge request if an active pending one doesn't already exist.
     * Prevents duplicate pending requests and notifies target tree owner.
     */
    fun createClanMergeRequest(
        request: ClanMergeRequest,
        onSuccess: (ClanMergeRequest) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        if (request.requesterTreeId.isBlank() || request.targetTreeId.isBlank() || request.requesterOwnerId.isBlank()) {
            onFailure(IllegalArgumentException("Tree IDs and Requester ID cannot be blank"))
            return
        }

        // Check if an active pending request already exists for this pair
        db.collection("clan_merge_requests")
            .whereEqualTo("requesterTreeId", request.requesterTreeId)
            .whereEqualTo("targetTreeId", request.targetTreeId)
            .whereEqualTo("requesterOwnerId", request.requesterOwnerId)
            .whereEqualTo("status", ClanMergeRequest.STATUS_PENDING)
            .get()
            .addOnSuccessListener { snap ->
                val existing = snap.documents.mapNotNull { documentToClanMergeRequest(it) }
                    .firstOrNull { !it.isExpired() }

                if (existing != null) {
                    onSuccess(existing)
                    return@addOnSuccessListener
                }

                val docRef = db.collection("clan_merge_requests").document()
                val finalRequest = request.copy(
                    id = docRef.id,
                    createdAt = System.currentTimeMillis(),
                    updatedAt = System.currentTimeMillis(),
                    status = ClanMergeRequest.STATUS_PENDING
                )

                docRef.set(finalRequest)
                    .addOnSuccessListener {
                        // Dispatch notification to target tree owner AND co-owners
                        val dispatchMergeNotice: (FamilyTree?) -> Unit = { resolvedTargetTree ->
                            val recipientIds = linkedSetOf<String>().apply {
                                if (finalRequest.targetOwnerId.isNotBlank()) add(finalRequest.targetOwnerId)
                                resolvedTargetTree?.ownerId?.takeIf { it.isNotBlank() }?.let { add(it) }
                                resolvedTargetTree?.coOwnerIds?.filter { it.isNotBlank() }?.forEach { add(it) }
                            }
                            recipientIds.forEach { recipientUid ->
                                val notif = NotificationRecord(
                                    treeId = finalRequest.targetTreeId,
                                    userId = recipientUid,
                                    title = "Clan Merge Request Received",
                                    message = "${finalRequest.requesterOwnerName} requested to merge '${finalRequest.requesterTreeName}' with your tree '${finalRequest.targetTreeName}'.",
                                    type = "CLAN_MERGE_REQUEST",
                                    targetId = finalRequest.id,
                                    timestamp = System.currentTimeMillis()
                                )
                                addNotification(notif)
                            }
                        }
                        if (finalRequest.targetTreeId.isNotBlank()) {
                            getTree(
                                treeId = finalRequest.targetTreeId,
                                onSuccess = { tree -> dispatchMergeNotice(tree) },
                                onFailure = { dispatchMergeNotice(null) }
                            )
                        } else {
                            dispatchMergeNotice(null)
                        }
                        CentralTreeSynchronizer.getInstance().notifyClanMergeRequestUpdated(finalRequest)
                        onSuccess(finalRequest)
                    }
                    .addOnFailureListener { onFailure(it) }
            }
            .addOnFailureListener { onFailure(it) }
    }

    /**
     * Looks up any active (pending or approved but uncompleted) merge request for a requester and target tree.
     */
    fun findActiveClanMergeRequest(
        requesterOwnerId: String,
        requesterTreeId: String,
        targetTreeId: String,
        onSuccess: (ClanMergeRequest?) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        if (requesterOwnerId.isBlank() || requesterTreeId.isBlank() || targetTreeId.isBlank()) {
            onSuccess(null)
            return
        }

        db.collection("clan_merge_requests")
            .whereEqualTo("requesterOwnerId", requesterOwnerId)
            .whereEqualTo("requesterTreeId", requesterTreeId)
            .whereEqualTo("targetTreeId", targetTreeId)
            .get()
            .addOnSuccessListener { snap ->
                val requests = snap.documents.mapNotNull { documentToClanMergeRequest(it) }
                    .sortedByDescending { it.createdAt }

                // Prefer approved request if not yet completed/consumed, else pending if not expired
                val active = requests.firstOrNull { it.canUnlockSynthesis() }
                    ?: requests.firstOrNull { it.status == ClanMergeRequest.STATUS_PENDING && !it.isExpired() }
                    ?: requests.firstOrNull()

                onSuccess(active)
            }
            .addOnFailureListener { onFailure(it) }
    }

    /**
     * Real-time listener for pending clan merge requests targeted at this owner's trees.
     */
    fun listenToPendingClanMergeRequests(
        ownerId: String,
        onUpdate: (List<ClanMergeRequest>) -> Unit
    ): ListenerRegistration {
        return db.collection("clan_merge_requests")
            .whereEqualTo("targetOwnerId", ownerId)
            .whereEqualTo("status", ClanMergeRequest.STATUS_PENDING)
            .addSnapshotListener { snap, err ->
                if (err != null || snap == null) {
                    onUpdate(emptyList())
                    return@addSnapshotListener
                }
                val list = snap.documents.mapNotNull { documentToClanMergeRequest(it) }
                    .filter { !it.isExpired() }
                    .sortedByDescending { it.createdAt }
                onUpdate(list)
            }
    }

    /**
     * Fetches a single [ClanMergeRequest] document by ID (used for 1-tap notification jumps to Step 2).
     */
    fun getClanMergeRequestById(
        requestId: String,
        onSuccess: (ClanMergeRequest?) -> Unit,
        onFailure: (Exception) -> Unit = {}
    ) {
        if (requestId.isBlank()) {
            onSuccess(null)
            return
        }
        db.collection("clan_merge_requests").document(requestId)
            .get()
            .addOnSuccessListener { snap ->
                onSuccess(if (snap.exists()) documentToClanMergeRequest(snap) else null)
            }
            .addOnFailureListener { onFailure(it) }
    }

    /**
     * Resends a declined merge request safely:
     * - Checks if the target tree still exists and its Share Code was not rotated.
     * - Reuses [createClanMergeRequest] (which prevents duplicate pending requests).
     * - Calls [onCodeRotatedFallback] if the target owner regenerated their code so the UI can open Step 1.
     */
    fun resendDeclinedClanMergeRequest(
        previousRequest: ClanMergeRequest,
        onSuccess: (ClanMergeRequest) -> Unit,
        onCodeRotatedFallback: (String) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        if (previousRequest.targetTreeId.isBlank() || previousRequest.requesterTreeId.isBlank()) {
            onCodeRotatedFallback("Tree information is incomplete. Enter a fresh Share Code to send a new request.")
            return
        }
        getTree(
            treeId = previousRequest.targetTreeId,
            onSuccess = { targetTree ->
                if (targetTree == null || targetTree.isSoftDeleted) {
                    onCodeRotatedFallback("That family tree is no longer available. Try another Share Code.")
                    return@getTree
                }
                val liveCode = targetTree.mergeInviteCode.trim().uppercase()
                val oldCode = previousRequest.code.trim().uppercase()
                if (oldCode.isNotBlank() && liveCode.isNotBlank() && liveCode != oldCode) {
                    onCodeRotatedFallback("The owner regenerated their Share Code. Please enter the new 6-character code.")
                    return@getTree
                }
                val freshRequest = previousRequest.copy(
                    id = "",
                    code = liveCode.ifBlank { oldCode },
                    targetTreeName = targetTree.name.ifBlank { previousRequest.targetTreeName },
                    targetOwnerId = targetTree.ownerId.ifBlank { previousRequest.targetOwnerId },
                    targetOwnerName = targetTree.ownerName.ifBlank { previousRequest.targetOwnerName },
                    status = ClanMergeRequest.STATUS_PENDING,
                    createdAt = System.currentTimeMillis(),
                    expiresAt = ClanMergeRequest.NO_EXPIRY,
                    updatedAt = System.currentTimeMillis(),
                    createdMasterTreeId = ""
                )
                createClanMergeRequest(
                    request = freshRequest,
                    onSuccess = onSuccess,
                    onFailure = onFailure
                )
            },
            onFailure = onFailure
        )
    }

    /**
     * Real-time listener for actionable clan merge requests sent by [requesterOwnerId]:
     * keeps Pending, Approved (uncompleted & unexpired), and recent Declined (last 7 days) visible.
     */
    fun listenToSentClanMergeRequests(
        requesterOwnerId: String,
        onUpdate: (List<ClanMergeRequest>) -> Unit
    ): ListenerRegistration {
        val sevenDaysMs = 7L * 24L * 60L * 60L * 1000L
        return db.collection("clan_merge_requests")
            .whereEqualTo("requesterOwnerId", requesterOwnerId)
            .addSnapshotListener { snap, err ->
                if (err != null || snap == null) {
                    onUpdate(emptyList())
                    return@addSnapshotListener
                }
                val now = System.currentTimeMillis()
                val raw = snap.documents.mapNotNull { documentToClanMergeRequest(it) }
                val active = raw.filter { req ->
                    when {
                        req.canUnlockSynthesis() -> true
                        req.status == ClanMergeRequest.STATUS_PENDING && !req.isExpired() -> true
                        req.status == ClanMergeRequest.STATUS_REJECTED -> {
                            val ts = if (req.updatedAt > 0L) req.updatedAt else req.createdAt
                            (now - ts) <= sevenDaysMs
                        }
                        else -> false
                    }
                }
                // Deduplicate per targetTreeId when a newer PENDING/APPROVED request supersedes an older REJECTED one
                val activePairs = active
                    .filter { it.canUnlockSynthesis() || it.status == ClanMergeRequest.STATUS_PENDING }
                    .map { "${it.requesterTreeId.trim()}|${it.targetTreeId.trim()}" }
                    .toSet()
                val deduped = active.filter { req ->
                    if (req.status == ClanMergeRequest.STATUS_REJECTED) {
                        val key = "${req.requesterTreeId.trim()}|${req.targetTreeId.trim()}"
                        key !in activePairs
                    } else {
                        true
                    }
                }.sortedWith(
                    compareBy<ClanMergeRequest> {
                        when {
                            it.canUnlockSynthesis() -> 0
                            it.status == ClanMergeRequest.STATUS_PENDING -> 1
                            else -> 2
                        }
                    }.thenByDescending { maxOf(it.updatedAt, it.createdAt) }
                )
                onUpdate(deduped)
            }
    }

    /**
     * Real-time listener for a specific clan merge request.
     */
    fun listenToClanMergeRequest(
        requestId: String,
        onUpdate: (ClanMergeRequest?) -> Unit
    ): ListenerRegistration {
        return db.collection("clan_merge_requests").document(requestId)
            .addSnapshotListener { snap, err ->
                if (err != null || snap == null || !snap.exists()) {
                    onUpdate(null)
                    return@addSnapshotListener
                }
                onUpdate(documentToClanMergeRequest(snap))
            }
    }

    /**
     * Updates the status of a ClanMergeRequest (e.g. APPROVED, REJECTED, CANCELLED, COMPLETED, FAILED).
     * When completed, stores createdMasterTreeId to prevent duplicate execution.
     */
    fun updateClanMergeRequestStatus(
        requestId: String,
        newStatus: String,
        createdMasterTreeId: String = "",
        masterTreeId: String = "",
        onSuccess: () -> Unit = {},
        onFailure: (Exception) -> Unit = {}
    ) {
        if (requestId.isBlank()) {
            onFailure(IllegalArgumentException("Request ID cannot be blank"))
            return
        }

        val effectiveTreeId = if (masterTreeId.isNotBlank()) masterTreeId else createdMasterTreeId
        val docRef = db.collection("clan_merge_requests").document(requestId)
        docRef.get().addOnSuccessListener { snap ->
            val req = documentToClanMergeRequest(snap)
            val updates = mutableMapOf<String, Any>(
                "status" to newStatus,
                "updatedAt" to System.currentTimeMillis()
            )
            if (newStatus == ClanMergeRequest.STATUS_APPROVED) {
                updates["expiresAt"] = ClanMergeRequest.NO_EXPIRY
            }
            if (effectiveTreeId.isNotBlank()) {
                updates["createdMasterTreeId"] = effectiveTreeId
            }

            docRef.update(updates)
                .addOnSuccessListener {
                    if (req != null) {
                        val updatedReq = req.copy(
                            status = newStatus,
                            updatedAt = System.currentTimeMillis(),
                            createdMasterTreeId = if (effectiveTreeId.isNotBlank()) effectiveTreeId else req.createdMasterTreeId
                        )

                        // If approved, notify requester with 1-tap Step 2 jump prompt
                        if (newStatus == ClanMergeRequest.STATUS_APPROVED && req.requesterOwnerId.isNotBlank()) {
                            val approver = req.targetOwnerName.ifBlank { "The tree owner" }
                            val notif = NotificationRecord(
                                treeId = req.requesterTreeId,
                                userId = req.requesterOwnerId,
                                title = "Merge Request Approved!",
                                message = "$approver approved connecting '${req.requesterTreeName}' with '${req.targetTreeName}'. Tap to jump straight to Step 2 and set the bridge.",
                                type = "CLAN_MERGE_REQUEST",
                                targetId = requestId,
                                timestamp = System.currentTimeMillis()
                            )
                            addNotification(notif)
                        } else if (newStatus == ClanMergeRequest.STATUS_REJECTED && req.requesterOwnerId.isNotBlank()) {
                            val notif = NotificationRecord(
                                treeId = req.requesterTreeId,
                                userId = req.requesterOwnerId,
                                title = "Merge Request Declined",
                                message = "Your request to connect '${req.requesterTreeName}' with '${req.targetTreeName}' was declined by the tree owner. You can resend or try another Share Code.",
                                type = "CLAN_MERGE_REQUEST",
                                targetId = requestId,
                                timestamp = System.currentTimeMillis()
                            )
                            addNotification(notif)
                        }

                        CentralTreeSynchronizer.getInstance().notifyClanMergeRequestUpdated(updatedReq)
                    }
                    onSuccess()
                }
                .addOnFailureListener { onFailure(it) }
        }.addOnFailureListener { onFailure(it) }
    }

    fun addTreeMember(
        treeMember: TreeMember,
        onSuccess: () -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        val docRef = if (treeMember.id.isNotBlank()) {
            db.collection("tree_members").document(treeMember.id)
        } else {
            db.collection("tree_members").document()
        }
        val memberWithId = if (treeMember.id.isNotBlank()) treeMember else treeMember.copy(id = docRef.id)
        docRef.set(memberWithId)
            .addOnSuccessListener { onSuccess() }
            .addOnFailureListener { onFailure(it) }
    }

    fun getTreeMembers(
        treeId: String,
        onSuccess: (List<TreeMember>) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        db.collection("tree_members")
            .whereEqualTo("treeId", treeId)
            .get()
            .addOnSuccessListener { result ->
                val members = result.documents.mapNotNull { doc ->
                    val m = doc.toObject(TreeMember::class.java)
                    if (m != null && m.id.isBlank()) m.copy(id = doc.id) else m
                }
                onSuccess(members)
            }
            .addOnFailureListener { onFailure(it) }
    }

    fun listenToTreeMembers(
        treeId: String,
        onChanged: (List<TreeMember>) -> Unit
    ): com.google.firebase.firestore.ListenerRegistration? {
        if (treeId.isBlank()) return null
        return db.collection("tree_members")
            .whereEqualTo("treeId", treeId)
            .addSnapshotListener { snap, err ->
                if (err != null || snap == null) return@addSnapshotListener
                val members = snap.documents.mapNotNull { doc ->
                    val m = doc.toObject(TreeMember::class.java)
                    if (m != null && m.id.isBlank()) m.copy(id = doc.id) else m
                }
                onChanged(members)
            }
    }

    fun getUserPendingJoinRequests(
        userId: String,
        onSuccess: (List<TreeMember>) -> Unit,
        onFailure: (Exception) -> Unit = {}
    ) {
        if (userId.isBlank()) {
            onSuccess(emptyList())
            return
        }
        db.collection("tree_members")
            .whereEqualTo("userId", userId)
            .get()
            .addOnSuccessListener { result ->
                val pending = result.documents.mapNotNull { doc ->
                    val m = doc.toObject(TreeMember::class.java)
                    if (m != null && m.id.isBlank()) m.copy(id = doc.id) else m
                }.filter { m ->
                    m.status.equals("Pending", ignoreCase = true) ||
                        m.status.equals("Pending_Join", ignoreCase = true) ||
                        m.role.equals("Pending_Join", ignoreCase = true)
                }
                onSuccess(pending)
            }
            .addOnFailureListener { onFailure(it) }
    }

    fun listenToUserMemberships(
        userId: String,
        onChanged: (List<TreeMember>) -> Unit
    ): com.google.firebase.firestore.ListenerRegistration? {
        if (userId.isBlank()) return null
        return db.collection("tree_members")
            .whereEqualTo("userId", userId)
            .addSnapshotListener { snap, err ->
                if (err != null || snap == null) return@addSnapshotListener
                val list = snap.documents.mapNotNull { doc ->
                    val m = doc.toObject(TreeMember::class.java)
                    if (m != null && m.id.isBlank()) m.copy(id = doc.id) else m
                }
                onChanged(list)
            }
    }

    fun updateTreeMemberRole(
        memberId: String,
        role: String,
        status: String = "Approved",
        onSuccess: () -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        db.collection("tree_members").document(memberId)
            .update(mapOf("role" to role, "status" to status))
            .addOnSuccessListener { onSuccess() }
            .addOnFailureListener { onFailure(it) }
    }

    fun deleteTreeMember(
        memberId: String,
        onSuccess: () -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        db.collection("tree_members").document(memberId)
            .delete()
            .addOnSuccessListener { onSuccess() }
            .addOnFailureListener { onFailure(it) }
    }

    /**
     * Completely revokes a member's access to a family tree:
     * 1. Deletes every tree_members document matching memberId or (treeId, userId).
     * 2. If the removed user's UserProfile.currentTreeId was pointing to this tree, clears or resets it.
     */
    fun revokeTreeMemberAccess(
        member: TreeMember,
        treeId: String,
        onSuccess: () -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        val effectiveTreeId = treeId.ifBlank { member.treeId }
        val targetUserId = member.userId

        fun cleanupUserProfileAndFinish() {
            if (effectiveTreeId.isNotBlank() && targetUserId.isNotBlank()) {
                db.collection("trees").document(effectiveTreeId)
                    .update("coOwnerIds", com.google.firebase.firestore.FieldValue.arrayRemove(targetUserId))
                getPrivacySettings(
                    effectiveTreeId,
                    onSuccess = { privacy ->
                        if (privacy.backupStewardUserId == targetUserId) {
                            val updated = privacy.copy(
                                backupStewardUserId = "",
                                backupStewardName = "",
                                backupStewardEmail = "",
                                recoveryRequestedByUid = "",
                                recoveryRequestedByName = "",
                                recoveryRequestedAt = 0L,
                                recoveryExpiresAt = 0L
                            )
                            savePrivacySettings(updated, onSuccess = {}, onFailure = {})
                        }
                    },
                    onFailure = {}
                )
            }
            if (effectiveTreeId.isNotBlank()) {
                CentralTreeSynchronizer.getInstance().notifyMemberAccessChanged(
                    treeId = effectiveTreeId,
                    targetUserId = targetUserId,
                    action = "revoked"
                )
            }
            if (targetUserId.isBlank()) {
                onSuccess()
                return
            }
            getUserProfile(targetUserId,
                onSuccess = { profile ->
                    if (profile != null && profile.currentTreeId == effectiveTreeId) {
                        getUserTrees(targetUserId,
                            onSuccess = { remainingTrees ->
                                val nextTreeId = remainingTrees.firstOrNull { it.id != effectiveTreeId }?.id.orEmpty()
                                saveUserProfile(
                                    profile.copy(currentTreeId = nextTreeId),
                                    onSuccess = { onSuccess() },
                                    onFailure = { onSuccess() }
                                )
                            },
                            onFailure = {
                                saveUserProfile(
                                    profile.copy(currentTreeId = ""),
                                    onSuccess = { onSuccess() },
                                    onFailure = { onSuccess() }
                                )
                            }
                        )
                    } else {
                        onSuccess()
                    }
                },
                onFailure = { onSuccess() }
            )
        }

        if (targetUserId.isNotBlank() && effectiveTreeId.isNotBlank()) {
            db.collection("tree_members")
                .whereEqualTo("treeId", effectiveTreeId)
                .whereEqualTo("userId", targetUserId)
                .get()
                .addOnSuccessListener { snap ->
                    val batch = db.batch()
                    if (member.id.isNotBlank()) {
                        batch.delete(db.collection("tree_members").document(member.id))
                    }
                    for (doc in snap.documents) {
                        batch.delete(doc.reference)
                    }
                    batch.commit()
                        .addOnSuccessListener { cleanupUserProfileAndFinish() }
                        .addOnFailureListener { onFailure(it) }
                }
                .addOnFailureListener {
                    if (member.id.isNotBlank()) {
                        deleteTreeMember(member.id, onSuccess = { cleanupUserProfileAndFinish() }, onFailure = onFailure)
                    } else {
                        onFailure(it)
                    }
                }
        } else if (member.id.isNotBlank()) {
            deleteTreeMember(member.id, onSuccess = { cleanupUserProfileAndFinish() }, onFailure = onFailure)
        } else {
            onFailure(IllegalArgumentException("Member ID and User ID are both blank"))
        }
    }

    fun getUserMembership(
        userId: String,
        treeId: String,
        onSuccess: (TreeMember?) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        db.collection("tree_members")
            .whereEqualTo("userId", userId)
            .whereEqualTo("treeId", treeId)
            .get()
            .addOnSuccessListener { result ->
                if (!result.isEmpty) {
                    val doc = result.documents.first()
                    val m = doc.toObject(TreeMember::class.java)
                    onSuccess(if (m != null && m.id.isBlank()) m.copy(id = doc.id) else m)
                } else {
                    onSuccess(null)
                }
            }
            .addOnFailureListener { onFailure(it) }
    }

    fun getUserTrees(
        userId: String,
        includeMergedClan: Boolean = false,
        onSuccess: (List<FamilyTree>) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        if (userId.isBlank()) {
            onSuccess(emptyList())
            return
        }
        val currentUserEmail = try {
            FirebaseAuth.getInstance().currentUser?.email?.trim().orEmpty()
        } catch (_: Throwable) {
            ""
        }

        var cacheDispatched = false
        var cachedTreeIds: List<String> = emptyList()

        // 1. Fast local disk cache lookup (<10ms) so spotty/slow Wi-Fi never blocks tree resolution
        executeParallelUserTreesLookup(
            userId = userId,
            userEmail = currentUserEmail,
            source = Source.CACHE,
            includeMergedClan = includeMergedClan,
            onResult = { diskTrees, _ ->
                if (diskTrees.isNotEmpty() && !cacheDispatched) {
                    cacheDispatched = true
                    cachedTreeIds = diskTrees.map { it.id }
                    onSuccess(diskTrees)
                }
            }
        )

        // 2. Authoritative parallel server lookup (1 round-trip instead of 5 sequential round-trips)
        executeParallelUserTreesLookup(
            userId = userId,
            userEmail = currentUserEmail,
            source = Source.DEFAULT,
            includeMergedClan = includeMergedClan,
            onResult = { serverTrees, firstError ->
                if (serverTrees.isEmpty() && firstError != null) {
                    if (!cacheDispatched) {
                        onFailure(firstError)
                    }
                    return@executeParallelUserTreesLookup
                }
                val serverTreeIds = serverTrees.map { it.id }
                if (!cacheDispatched || serverTreeIds != cachedTreeIds) {
                    cacheDispatched = true
                    onSuccess(serverTrees)
                }
            }
        )
    }

    private fun executeParallelUserTreesLookup(
        userId: String,
        userEmail: String,
        source: Source,
        includeMergedClan: Boolean,
        onResult: (List<FamilyTree>, Exception?) -> Unit
    ) {
        val ownerIdTask = db.collection("trees").whereEqualTo("ownerId", userId).get(source)
        val createdByTask = db.collection("trees").whereEqualTo("createdBy", userId).get(source)
        val coOwnerTask = db.collection("trees").whereArrayContains("coOwnerIds", userId).get(source)
        val memberByUidTask = db.collection("tree_members").whereEqualTo("userId", userId).get(source)

        val allInitialTasks = mutableListOf(ownerIdTask, createdByTask, coOwnerTask, memberByUidTask)
        val ownerEmailTask = if (userEmail.isNotBlank()) {
            db.collection("trees").whereEqualTo("ownerEmail", userEmail).get(source).also { allInitialTasks.add(it) }
        } else null
        val memberByEmailTask = if (userEmail.isNotBlank()) {
            db.collection("tree_members").whereEqualTo("userEmail", userEmail).get(source).also { allInitialTasks.add(it) }
        } else null

        Tasks.whenAllComplete(allInitialTasks).addOnCompleteListener {
            val discoveredTrees = mutableListOf<FamilyTree>()
            var anyTaskSucceeded = false
            var firstError: Exception? = null

            fun collectTrees(task: com.google.android.gms.tasks.Task<com.google.firebase.firestore.QuerySnapshot>?) {
                if (task == null) return
                if (task.isSuccessful) {
                    anyTaskSucceeded = true
                    val docs = task.result?.documents.orEmpty()
                    for (doc in docs) {
                        val parsed = documentToFamilyTree(doc)
                        if (parsed != null && discoveredTrees.none { it.id == parsed.id }) {
                            discoveredTrees.add(parsed)
                        }
                    }
                } else if (firstError == null) {
                    firstError = task.exception
                }
            }

            collectTrees(ownerIdTask)
            collectTrees(createdByTask)
            collectTrees(coOwnerTask)
            collectTrees(ownerEmailTask)

            val memberDocs = mutableListOf<com.google.firebase.firestore.DocumentSnapshot>()
            if (memberByUidTask.isSuccessful) {
                anyTaskSucceeded = true
                memberDocs.addAll(memberByUidTask.result?.documents.orEmpty())
            } else if (firstError == null) {
                firstError = memberByUidTask.exception
            }
            if (memberByEmailTask != null) {
                if (memberByEmailTask.isSuccessful) {
                    anyTaskSucceeded = true
                    memberDocs.addAll(memberByEmailTask.result?.documents.orEmpty())
                }
            }

            val approvedMemberTreeIds = memberDocs
                .filter { doc ->
                    val status = doc.getString("status")?.trim().orEmpty()
                    val role = doc.getString("role")?.trim().orEmpty()
                    // Strictly block Pending join requests from loading the family tree before owner acceptance.
                    // Allow Approved members, legacy records with empty status, and approved Viewers with a pending role upgrade ("Role_Upgrade_Pending").
                    val isPendingJoin = status.equals("Pending", ignoreCase = true) ||
                        status.equals("Pending_Join", ignoreCase = true) ||
                        role.equals("Pending_Join", ignoreCase = true)
                    !isPendingJoin && (
                        status.equals("Approved", ignoreCase = true) ||
                            status.equals("Role_Upgrade_Pending", ignoreCase = true) ||
                            role.equals("Owner", ignoreCase = true) ||
                            role.equals("Editor", ignoreCase = true) ||
                            role.equals("Viewer", ignoreCase = true) ||
                            status.isEmpty()
                        )
                }
                .mapNotNull { it.getString("treeId")?.trim() }
                .filter { id -> id.isNotBlank() && discoveredTrees.none { t -> t.id == id } }
                .distinct()

            fun finalizeAndReturn(allTrees: List<FamilyTree>) {
                // Prioritize personal owned trees first so owner accounts default to their own tree while keeping joined trees in switcher
                val sorted = allTrees
                    .distinctBy { it.id }
                    .filter { !it.isSoftDeleted }
                    .sortedByDescending { tree ->
                        tree.ownerId == userId ||
                            (userEmail.isNotBlank() && tree.ownerEmail.equals(userEmail, ignoreCase = true))
                    }
                val filtered = if (includeMergedClan) {
                    sorted
                } else {
                    sorted.filter { it.treeType != FamilyTree.TREE_TYPE_MERGED_CLAN }
                }
                val reportedError = if (!anyTaskSucceeded && filtered.isEmpty()) firstError else null
                onResult(filtered, reportedError)
            }

            if (approvedMemberTreeIds.isEmpty()) {
                finalizeAndReturn(discoveredTrees)
            } else {
                val treeFetchTasks = approvedMemberTreeIds.map { mTreeId ->
                    db.collection("trees").document(mTreeId).get(source)
                }
                Tasks.whenAllComplete(treeFetchTasks).addOnCompleteListener {
                    for (tTask in treeFetchTasks) {
                        if (tTask.isSuccessful) {
                            val doc = tTask.result
                            if (doc != null && doc.exists()) {
                                val parsed = documentToFamilyTree(doc)
                                if (parsed != null && discoveredTrees.none { it.id == parsed.id }) {
                                    discoveredTrees.add(parsed)
                                }
                            }
                        }
                    }
                    finalizeAndReturn(discoveredTrees)
                }
            }
        }
    }

    /**
     * Backward-compatible overload for getUserTrees without includeMergedClan parameter.
     */
    fun getUserTrees(
        userId: String,
        onSuccess: (List<FamilyTree>) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        getUserTrees(userId, includeMergedClan = false, onSuccess = onSuccess, onFailure = onFailure)
    }

    /**
     * Retrieves all merged clan trees (Master Tree C) owned by or shared with the user.
     * Incorporates automatic auto-discovery and self-repair for existing clan trees.
     */
    fun getMergedClanTrees(
        userId: String,
        onSuccess: (List<FamilyTree>) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        getUserTrees(userId, includeMergedClan = true,
            onSuccess = { allTrees ->
                val clanTrees = allTrees.filter { it.treeType == FamilyTree.TREE_TYPE_MERGED_CLAN }.distinctBy { it.id }.toMutableList()

                // Auto-discovery & auto-repair pass:
                // Scan MERGED_CLAN trees in case an existing clan tree was synthesized before multi-owner
                // registration, or where this user's personal tree is one of the merged families.
                db.collection("trees")
                    .whereEqualTo("treeType", FamilyTree.TREE_TYPE_MERGED_CLAN)
                    .get()
                    .addOnSuccessListener { clanDocs ->
                        val potentialTrees = clanDocs.documents
                            .mapNotNull { documentToFamilyTree(it) }
                            .filter { !it.isSoftDeleted }
                        val personalTrees = allTrees.filter {
                            !it.isSoftDeleted && it.treeType != FamilyTree.TREE_TYPE_MERGED_CLAN
                        }
                        val personalTreeIds = personalTrees.map { it.id }.filter { it.isNotBlank() }.toSet()


                        for (pt in potentialTrees) {
                            if (clanTrees.none { it.id == pt.id }) {
                                val matchesSourceTree = pt.effectiveSourceTreeIds().any { it in personalTreeIds }
                                val matchesCoOwner = pt.coOwnerIds.contains(userId)

                                if (matchesSourceTree || matchesCoOwner) {
                                    clanTrees.add(pt)

                                    // Auto-repair Firestore co-ownership record in background
                                    if (userId.isNotBlank()) {
                                        db.collection("trees").document(pt.id)
                                            .update("coOwnerIds", com.google.firebase.firestore.FieldValue.arrayUnion(userId))

                                        db.collection("tree_members")
                                            .whereEqualTo("treeId", pt.id)
                                            .whereEqualTo("userId", userId)
                                            .get()
                                            .addOnSuccessListener { memSnap ->
                                                if (memSnap.isEmpty) {
                                                    val memDoc = db.collection("tree_members").document()
                                                    val repairMember = TreeMember(
                                                        id = memDoc.id,
                                                        treeId = pt.id,
                                                        userId = userId,
                                                        userName = "Owner",
                                                        role = "Owner",
                                                        status = "Approved"
                                                    )
                                                    memDoc.set(repairMember)
                                                }
                                            }
                                    }
                                }
                            }
                        }
                        onSuccess(clanTrees.distinctBy { it.id })
                    }
                    .addOnFailureListener {
                        onSuccess(clanTrees.distinctBy { it.id })
                    }
            },
            onFailure = onFailure
        )
    }

    /**
     * Synthesizes and saves a brand-new Master Clan Tree C along with its cloned members
     * in an atomic Firestore batch. Original trees are untouched and strictly read-only.
     * Dual ownership is granted to both tree owners, ensuring equal visibility and permissions.
     */
    fun saveMasterTreeAndMembers(
        masterTree: FamilyTree,
        members: List<Person>,
        partnerTreeOwnerId: String? = null,
        partnerTreeOwnerName: String? = null,
        onSuccess: (FamilyTree) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        val treeDocRef = if (masterTree.id.isNotEmpty()) db.collection("trees").document(masterTree.id)
                         else db.collection("trees").document()
        val inviteCode = if (masterTree.inviteCode.isNotBlank()) masterTree.inviteCode.replace(" ", "").trim().uppercase()
                         else generateInviteCode()
        val mergeCode = if (masterTree.mergeInviteCode.isNotBlank()) masterTree.mergeInviteCode.replace(" ", "").trim().uppercase()
                        else generateMergeInviteCode()

        val allCoOwners = (masterTree.coOwnerIds + listOfNotNull(masterTree.ownerId, partnerTreeOwnerId))
            .filter { it.isNotBlank() }
            .distinct()

        val resolvedQuota = maxOf(masterTree.effectiveQuota, members.size + 50, 250)

        val nowTs = System.currentTimeMillis()
        val combinedSources = (masterTree.connectedSourceTreeIds + listOf(masterTree.sourceTree1Id, masterTree.sourceTree2Id))
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
        val combinedHistory = if (masterTree.bridgeHistory.isNotEmpty()) {
            masterTree.bridgeHistory
        } else {
            listOfNotNull(masterTree.bridgeDescription.takeIf { it.isNotBlank() })
        }

        val finalTree = masterTree.copy(
            id = treeDocRef.id,
            inviteCode = inviteCode,
            memberCount = members.size,
            memberQuota = resolvedQuota,
            treeType = FamilyTree.TREE_TYPE_MERGED_CLAN,
            mergeInviteCode = mergeCode,
            coOwnerIds = allCoOwners,
            connectedSourceTreeIds = combinedSources,
            bridgeHistory = combinedHistory,
            updatedAt = if (masterTree.updatedAt > 0L) masterTree.updatedAt else nowTs,
            lastSyncedAt = if (masterTree.lastSyncedAt > 0L) masterTree.lastSyncedAt else nowTs
        )

        val batch = db.batch()
        batch.set(treeDocRef, finalTree)

        // Save merge code record in dedicated mergeInviteCodes collection
        val mergeDocRef = db.collection("mergeInviteCodes").document(mergeCode)
        val mergeData = mapOf(
            "code" to mergeCode,
            "treeId" to finalTree.id,
            "treeName" to finalTree.name,
            "ownerId" to finalTree.ownerId,
            "ownerName" to finalTree.ownerName,
            "createdAt" to System.currentTimeMillis(),
            "status" to "ACTIVE"
        )
        batch.set(mergeDocRef, mergeData)

        // Save invite code record in dedicated collection
        val inviteRecord = InviteCodeRecord(
            code = inviteCode,
            treeId = finalTree.id,
            treeName = finalTree.name,
            createdBy = finalTree.ownerId,
            createdAt = System.currentTimeMillis(),
            expiresAt = 0L,
            usageLimit = 0,
            usageCount = 0,
            status = InviteCodeRecord.STATUS_ACTIVE
        )
        val inviteDocRef = db.collection("inviteCodes").document(inviteCode)
        batch.set(inviteDocRef, inviteRecord)

        // Add creator as Owner in tree_members
        val memberDoc = db.collection("tree_members").document()
        val ownerMember = TreeMember(
            id = memberDoc.id,
            treeId = finalTree.id,
            userId = finalTree.ownerId,
            userName = finalTree.ownerName,
            role = "Owner",
            status = "Approved"
        )
        batch.set(memberDoc, ownerMember)

        // Add partner tree owner as Owner in tree_members
        if (!partnerTreeOwnerId.isNullOrBlank() && partnerTreeOwnerId != finalTree.ownerId) {
            val partnerMemberDoc = db.collection("tree_members").document()
            val partnerMember = TreeMember(
                id = partnerMemberDoc.id,
                treeId = finalTree.id,
                userId = partnerTreeOwnerId,
                userName = partnerTreeOwnerName?.ifBlank { "Co-Owner" } ?: "Co-Owner",
                role = "Owner",
                status = "Approved"
            )
            batch.set(partnerMemberDoc, partnerMember)
        }

        // Set all cloned persons in persons collection, encrypted via KinTraceCryptoEngine & chunked by 200
        val chunks = members.chunked(MergeRollbackSnapshot.MAX_FIRESTORE_BATCH_CHUNK)
        val firstChunk = chunks.firstOrNull().orEmpty()
        for (person in firstChunk) {
            val personDocRef = db.collection("persons").document(person.id)
            val encrypted = com.example.btproject2.utils.KinTraceCryptoEngine.encryptPersonForCloud(person.copy(treeId = finalTree.id))
            batch.set(personDocRef, encrypted)
        }

        batch.commit()
            .addOnSuccessListener {
                val notifyMergeCompleted: () -> Unit = {
                    com.example.btproject2.sync.CentralTreeSynchronizer.getInstance().notifyTreeCreated(finalTree)
                    logUserPlatformTrail(
                        actionType = "TREE_CREATED",
                        category = "MEMBERS",
                        details = "User {user} created a new family tree workspace."
                    )
                    if (finalTree.ownerId.isNotBlank()) {
                        val ownerNotif = com.example.btproject2.utils.NotificationHelper.createClanMergeCompletedNotification(
                            masterTreeId = finalTree.id,
                            masterTreeName = finalTree.name,
                            recipientUserId = finalTree.ownerId,
                            combinedMemberCount = finalTree.memberCount,
                            sourceTreeId = finalTree.sourceTree1Id.ifBlank { finalTree.id }
                        )
                        addNotification(ownerNotif)
                    }
                    if (!partnerTreeOwnerId.isNullOrBlank() && partnerTreeOwnerId != finalTree.ownerId) {
                        val partnerNotif = com.example.btproject2.utils.NotificationHelper.createClanMergeCompletedNotification(
                            masterTreeId = finalTree.id,
                            masterTreeName = finalTree.name,
                            recipientUserId = partnerTreeOwnerId,
                            combinedMemberCount = finalTree.memberCount,
                            sourceTreeId = finalTree.sourceTree2Id.ifBlank { finalTree.id }
                        )
                        addNotification(partnerNotif)
                    }
                    logActivity(
                        treeId = finalTree.id,
                        userId = finalTree.ownerId,
                        userName = finalTree.ownerName,
                        type = "CLAN_MERGED",
                        description = "Synthesized Master Clan Tree '${finalTree.name}' with ${finalTree.memberCount} combined members.",
                        targetId = finalTree.id,
                        targetName = finalTree.name
                    )
                    onSuccess(finalTree)
                }

                val remainingChunks = chunks.drop(1)
                if (remainingChunks.isEmpty()) {
                    notifyMergeCompleted()
                } else {
                    val extraTasks = remainingChunks.map { extraChunk ->
                        val extraBatch = db.batch()
                        for (person in extraChunk) {
                            val personDocRef = db.collection("persons").document(person.id)
                            val encrypted = com.example.btproject2.utils.KinTraceCryptoEngine.encryptPersonForCloud(person.copy(treeId = finalTree.id))
                            extraBatch.set(personDocRef, encrypted)
                        }
                        extraBatch.commit()
                    }
                    com.google.android.gms.tasks.Tasks.whenAll(extraTasks)
                        .addOnSuccessListener {
                            notifyMergeCompleted()
                        }
                        .addOnFailureListener { onFailure(it) }
                }
            }
            .addOnFailureListener { onFailure(it) }
    }

    /**
     * Backward-compatible overload for saveMasterTreeAndMembers without partner owner params.
     */
    fun saveMasterTreeAndMembers(
        masterTree: FamilyTree,
        members: List<Person>,
        onSuccess: (FamilyTree) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        saveMasterTreeAndMembers(masterTree, members, null, null, onSuccess, onFailure)
    }

    /**
     * Stamps `updatedAt` on a tree document in Cloud Firestore so cross-device auto-sync detects
     * edits made by co-owners or relatives in linked source trees.
     */
    fun touchTreeUpdatedAt(treeId: String, timestamp: Long = System.currentTimeMillis()) {
        val cleanId = treeId.trim()
        if (cleanId.isBlank()) return
        try {
            db.collection("trees").document(cleanId)
                .update("updatedAt", timestamp)
        } catch (_: Throwable) {
            // Best-effort timestamp stamp (safe in offline or unit-test contexts)
        }
    }

    data class SwitcherTreeEntry(
        val tree: FamilyTree,
        val roleLabel: String,
        val isPending: Boolean = false,
        val requestId: String = ""
    )

    data class SwitcherTreesSnapshot(
        val personalAndSharedTrees: List<SwitcherTreeEntry>,
        val mergedClanTrees: List<SwitcherTreeEntry>,
        val pendingTrees: List<SwitcherTreeEntry>
    ) {
        val activeTrees: List<FamilyTree>
            get() = (personalAndSharedTrees + mergedClanTrees).map { it.tree }

        val activeCount: Int
            get() = personalAndSharedTrees.size + mergedClanTrees.size

        val pendingCount: Int
            get() = pendingTrees.size
    }

    enum class InvitePreviewStatus {
        VALID,
        INVALID,
        ALREADY_MEMBER,
        ALREADY_PENDING
    }

    data class InvitePreviewResult(
        val status: InvitePreviewStatus,
        val tree: FamilyTree? = null,
        val message: String = ""
    )

    /**
     * Authoritative unified loader for the Concept 3 Family Tree Switcher across Home, Manage,
     * and Tree Hub. Fetches personal/shared trees, owned or partner-merged Master Clan trees,
     * and pending join requests in parallel while filtering out soft-deleted trees.
     */
    fun loadAllSwitcherTrees(
        userId: String,
        onResult: (SwitcherTreesSnapshot) -> Unit,
        onError: (Exception) -> Unit
    ) {
        if (userId.isBlank()) {
            onResult(SwitcherTreesSnapshot(emptyList(), emptyList(), emptyList()))
            return
        }

        val ownerTask = db.collection("trees")
            .whereEqualTo("ownerId", userId)
            .get()
        val coOwnerTask = db.collection("trees")
            .whereArrayContains("coOwnerIds", userId)
            .get()
        val mergedClanTask = db.collection("trees")
            .whereEqualTo("treeType", FamilyTree.TREE_TYPE_MERGED_CLAN)
            .get()
        val memberTask = db.collection("tree_members")
            .whereEqualTo("userId", userId)
            .get()

        Tasks.whenAllComplete(ownerTask, coOwnerTask, mergedClanTask, memberTask)
            .addOnSuccessListener {
                val baseTreesById = linkedMapOf<String, FamilyTree>()

                fun addDocsFrom(task: com.google.android.gms.tasks.Task<com.google.firebase.firestore.QuerySnapshot>) {
                    if (!task.isSuccessful) return
                    task.result?.documents?.forEach { doc ->
                        val t = documentToFamilyTree(doc) ?: return@forEach
                        if (!t.isSoftDeleted && t.id.isNotBlank()) {
                            baseTreesById[t.id] = t
                        }
                    }
                }

                addDocsFrom(ownerTask)
                addDocsFrom(coOwnerTask)

                val allMergedCandidates = mutableListOf<FamilyTree>()
                if (mergedClanTask.isSuccessful) {
                    mergedClanTask.result?.documents?.forEach { doc ->
                        val t = documentToFamilyTree(doc) ?: return@forEach
                        if (!t.isSoftDeleted && t.id.isNotBlank()) {
                            allMergedCandidates.add(t)
                        }
                    }
                }

                val approvedMemberships = linkedMapOf<String, TreeMember>()
                val pendingMemberships = linkedMapOf<String, TreeMember>()
                if (memberTask.isSuccessful) {
                    memberTask.result?.documents?.forEach { doc ->
                        val m = doc.toObject(TreeMember::class.java) ?: return@forEach
                        val withId = if (m.id.isBlank()) m.copy(id = doc.id) else m
                        val tId = withId.treeId.trim()
                        if (tId.isBlank()) return@forEach
                        val isPending = withId.status.equals("Pending", ignoreCase = true) ||
                            withId.status.equals("Pending_Join", ignoreCase = true) ||
                            withId.role.equals("Pending_Join", ignoreCase = true)
                        if (isPending) {
                            pendingMemberships[tId] = withId
                        } else {
                            approvedMemberships[tId] = withId
                        }
                    }
                }

                val extraTreeIdsToFetch = (approvedMemberships.keys + pendingMemberships.keys)
                    .filter { it !in baseTreesById.keys && allMergedCandidates.none { c -> c.id == it } }
                    .distinct()

                fun buildSnapshot(extraFetchedById: Map<String, FamilyTree>) {
                    val combinedById = linkedMapOf<String, FamilyTree>()
                    combinedById.putAll(baseTreesById)
                    combinedById.putAll(extraFetchedById)

                    // Include any personal trees where the user has an approved membership
                    approvedMemberships.keys.forEach { tid ->
                        allMergedCandidates.firstOrNull { it.id == tid }?.let { combinedById[tid] = it }
                    }

                    val personalIds = combinedById.values
                        .filter { !it.isSoftDeleted && !it.isMergedClan() }
                        .map { it.id }
                        .toSet()

                    val mergedClanMap = linkedMapOf<String, FamilyTree>()
                    combinedById.values.filter { !it.isSoftDeleted && it.isMergedClan() }.forEach {
                        mergedClanMap[it.id] = it
                    }
                    allMergedCandidates.forEach { candidate ->
                        if (candidate.isSoftDeleted) return@forEach
                        val isDirect = candidate.isOwnedBy(userId) || approvedMemberships.containsKey(candidate.id)
                        val linkedSource = candidate.effectiveSourceTreeIds().any { it in personalIds }
                        if (isDirect || linkedSource) {
                            mergedClanMap[candidate.id] = candidate
                        }
                    }

                    val personalAndShared = combinedById.values
                        .filter { !it.isSoftDeleted && !it.isMergedClan() }
                        .distinctBy { it.id }
                        .sortedWith(
                            compareByDescending<FamilyTree> { it.isStrictOwner(userId) }
                                .thenBy { it.name.lowercase() }
                        )
                        .map { tree ->
                            SwitcherTreeEntry(
                                tree = tree,
                                roleLabel = resolveRoleLabel(tree, userId, approvedMemberships[tree.id]?.role),
                                isPending = false
                            )
                        }

                    val mergedClans = mergedClanMap.values
                        .filter { !it.isSoftDeleted }
                        .distinctBy { it.id }
                        .sortedBy { it.name.lowercase() }
                        .map { tree ->
                            SwitcherTreeEntry(
                                tree = tree,
                                roleLabel = resolveRoleLabel(tree, userId, approvedMemberships[tree.id]?.role),
                                isPending = false
                            )
                        }

                    val activeIds = (personalAndShared + mergedClans).map { it.tree.id }.toSet()
                    val pendingEntries = pendingMemberships.values
                        .filter { it.treeId !in activeIds }
                        .mapNotNull { m ->
                            val tree = extraFetchedById[m.treeId]
                                ?: baseTreesById[m.treeId]
                                ?: allMergedCandidates.firstOrNull { it.id == m.treeId }
                            if (tree != null && !tree.isSoftDeleted) {
                                SwitcherTreeEntry(
                                    tree = tree,
                                    roleLabel = "Pending",
                                    isPending = true,
                                    requestId = m.id
                                )
                            } else {
                                null
                            }
                        }
                        .sortedBy { it.tree.name.lowercase() }

                    onResult(
                        SwitcherTreesSnapshot(
                            personalAndSharedTrees = personalAndShared,
                            mergedClanTrees = mergedClans,
                            pendingTrees = pendingEntries
                        )
                    )
                }

                if (extraTreeIdsToFetch.isEmpty()) {
                    buildSnapshot(emptyMap())
                } else {
                    val fetchTasks = extraTreeIdsToFetch.map { tid ->
                        db.collection("trees").document(tid).get()
                    }
                    Tasks.whenAllComplete(fetchTasks)
                        .addOnSuccessListener {
                            val extraMap = linkedMapOf<String, FamilyTree>()
                            fetchTasks.forEach { t ->
                                if (t.isSuccessful) {
                                    val tree = t.result?.let { doc -> documentToFamilyTree(doc) }
                                    if (tree != null && !tree.isSoftDeleted && tree.id.isNotBlank()) {
                                        extraMap[tree.id] = tree
                                    }
                                }
                            }
                            buildSnapshot(extraMap)
                        }
                        .addOnFailureListener {
                            buildSnapshot(emptyMap())
                        }
                }
            }
            .addOnFailureListener { e ->
                onError(e)
            }
    }

    /**
     * Renames a family tree in Firestore and notifies all screens via [CentralTreeSynchronizer].
     */
    fun renameFamilyTree(
        tree: FamilyTree,
        newName: String,
        onSuccess: (String) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        val cleanName = validateTreeRename(newName)
        if (tree.id.isBlank() || cleanName == null) {
            onFailure(IllegalArgumentException("Tree name must be between 2 and 60 characters."))
            return
        }
        val now = System.currentTimeMillis()
        val updates = mapOf(
            "name" to cleanName,
            "updatedAt" to now
        )
        db.collection("trees").document(tree.id)
            .set(updates, SetOptions.merge())
            .addOnSuccessListener {
                if (tree.inviteCode.isNotBlank()) {
                    db.collection("inviteCodes").document(normalizeInviteCode(tree.inviteCode))
                        .set(mapOf("treeName" to cleanName), SetOptions.merge())
                }
                CentralTreeSynchronizer.getInstance().notifyTreeRenamed(tree.id, cleanName, "Tree Switcher")
                onSuccess(cleanName)
            }
            .addOnFailureListener { onFailure(it) }
    }

    /**
     * Live-previews a 6-character invite code so JoinTreeActivity can show the discovered
     * family tree card (or membership/pending notice) before the user submits a join request.
     */
    fun previewInviteCode(
        rawCode: String,
        currentUserId: String,
        onResult: (InvitePreviewResult) -> Unit
    ) {
        val code = normalizeInviteCode(rawCode)
        if (code.length != 6) {
            onResult(InvitePreviewResult(InvitePreviewStatus.INVALID, null, "Enter all 6 characters of the invite code."))
            return
        }

        getInviteCodeRecord(
            code = code,
            onSuccess = { record ->
                if (record != null && !record.isValid()) {
                    val reason = when {
                        record.isRevoked() -> "This invite code has been revoked by the owner."
                        record.isExpired() -> "This invite code has expired. Ask the owner for a new code."
                        record.isUsageLimitReached() -> "This invite code has reached its member limit."
                        else -> "This invite code is no longer active."
                    }
                    onResult(InvitePreviewResult(InvitePreviewStatus.INVALID, null, reason))
                    return@getInviteCodeRecord
                }

                val handleFoundTree: (FamilyTree?) -> Unit = { tree ->
                    if (tree == null || tree.isSoftDeleted) {
                        onResult(
                            InvitePreviewResult(
                                InvitePreviewStatus.INVALID,
                                null,
                                "No active family tree matches code $code."
                            )
                        )
                    } else if (currentUserId.isNotBlank() && tree.isOwnedBy(currentUserId)) {
                        onResult(
                            InvitePreviewResult(
                                InvitePreviewStatus.ALREADY_MEMBER,
                                tree,
                                "You already have access to ${tree.name}."
                            )
                        )
                    } else {
                        getPrivacySettings(
                            treeId = tree.id,
                            onSuccess = { privacy ->
                                if (privacy.isTreeLocked) {
                                    onResult(
                                        InvitePreviewResult(
                                            InvitePreviewStatus.INVALID,
                                            tree,
                                            "This family tree is currently locked by its owner."
                                        )
                                    )
                                } else if (currentUserId.isBlank()) {
                                    onResult(InvitePreviewResult(InvitePreviewStatus.VALID, tree, "Family tree found!"))
                                } else {
                                    getUserMembership(
                                        userId = currentUserId,
                                        treeId = tree.id,
                                        onSuccess = { membership ->
                                            when {
                                                membership == null -> onResult(
                                                    InvitePreviewResult(
                                                        InvitePreviewStatus.VALID,
                                                        tree,
                                                        "Ready to send request to ${tree.name}."
                                                    )
                                                )
                                                membership.status.equals("Pending", ignoreCase = true) ||
                                                    membership.status.equals("Pending_Join", ignoreCase = true) ||
                                                    membership.role.equals("Pending_Join", ignoreCase = true) -> onResult(
                                                    InvitePreviewResult(
                                                        InvitePreviewStatus.ALREADY_PENDING,
                                                        tree,
                                                        "Your join request for ${tree.name} is already awaiting approval."
                                                    )
                                                )
                                                else -> onResult(
                                                    InvitePreviewResult(
                                                        InvitePreviewStatus.ALREADY_MEMBER,
                                                        tree,
                                                        "You already have access to ${tree.name}."
                                                    )
                                                )
                                            }
                                        },
                                        onFailure = {
                                            onResult(InvitePreviewResult(InvitePreviewStatus.VALID, tree, "Family tree found!"))
                                        }
                                    )
                                }
                            },
                            onFailure = {
                                if (currentUserId.isBlank()) {
                                    onResult(InvitePreviewResult(InvitePreviewStatus.VALID, tree, "Family tree found!"))
                                } else {
                                    onResult(
                                        InvitePreviewResult(
                                            InvitePreviewStatus.INVALID,
                                            null,
                                            "Could not verify privacy lock status for this tree. Please try again."
                                        )
                                    )
                                }
                            }
                        )
                    }
                }

                if (record != null && record.treeId.isNotBlank()) {
                    getTree(
                        treeId = record.treeId,
                        onSuccess = { tree ->
                            if (tree != null) handleFoundTree(tree)
                            else searchTreesByInviteCode(code, handleFoundTree) {
                                onResult(InvitePreviewResult(InvitePreviewStatus.INVALID, null, "No active family tree matches code $code."))
                            }
                        },
                        onFailure = {
                            searchTreesByInviteCode(code, handleFoundTree) {
                                onResult(InvitePreviewResult(InvitePreviewStatus.INVALID, null, "Unable to verify code $code right now."))
                            }
                        }
                    )
                } else {
                    searchTreesByInviteCode(code, handleFoundTree) {
                        onResult(InvitePreviewResult(InvitePreviewStatus.INVALID, null, "No active family tree matches code $code."))
                    }
                }
            },
            onFailure = {
                searchTreesByInviteCode(
                    normalizedCode = code,
                    onSuccess = { tree ->
                        if (tree == null || tree.isSoftDeleted) {
                            onResult(InvitePreviewResult(InvitePreviewStatus.INVALID, null, "Unable to verify code $code right now. Try again."))
                        } else {
                            onResult(InvitePreviewResult(InvitePreviewStatus.VALID, tree, "Ready to send request to ${tree.name}."))
                        }
                    },
                    onFailure = {
                        onResult(InvitePreviewResult(InvitePreviewStatus.INVALID, null, "Unable to verify code $code right now. Try again."))
                    }
                )
            }
        )
    }

    /**
     * Single-shot authoritative fetch of members inside [treeId] (fires [onSuccess] exactly once).
     */
    private fun fetchTreePersonsOnce(
        treeId: String,
        onSuccess: (List<Person>) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        val cleanId = treeId.trim()
        if (cleanId.isBlank()) {
            onSuccess(emptyList())
            return
        }
        db.collection("persons")
            .whereEqualTo("treeId", cleanId)
            .get()
            .addOnSuccessListener { snap ->
                onSuccess(snap.documents.mapNotNull { documentToPerson(it) })
            }
            .addOnFailureListener { err ->
                val cached = getCachedPersons(cleanId)
                if (cached != null) onSuccess(cached) else onFailure(err)
            }
    }

    /**
     * Atomically replaces the members collection of [clanTree] and updates its metadata in Firestore.
     */
    private fun replaceClanMembersAndMetadata(
        clanTree: FamilyTree,
        updatedMembers: List<Person>,
        onSuccess: (FamilyTree) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        val normalizedMembers = updatedMembers.map { it.copy(treeId = clanTree.id) }
        db.collection("persons")
            .whereEqualTo("treeId", clanTree.id)
            .get()
            .addOnSuccessListener { existingSnap ->
                val existingIds = existingSnap.documents.map { it.id }.toSet()
                val nextIds = normalizedMembers.map { it.id }.toSet()
                val writeActions = mutableListOf<(com.google.firebase.firestore.WriteBatch) -> Unit>()

                for (staleId in existingIds - nextIds) {
                    writeActions.add { batch ->
                        batch.delete(db.collection("persons").document(staleId))
                    }
                }
                for (member in normalizedMembers) {
                    val encrypted = com.example.btproject2.utils.KinTraceCryptoEngine.encryptPersonForCloud(member)
                    writeActions.add { batch ->
                        batch.set(db.collection("persons").document(member.id), encrypted)
                    }
                }
                writeActions.add { batch ->
                    batch.set(db.collection("trees").document(clanTree.id), clanTree)
                }

                commitBatchedWrites(
                    writeActions = writeActions,
                    chunkSize = MergeRollbackSnapshot.MAX_FIRESTORE_BATCH_CHUNK,
                    onSuccess = {
                        setCachedPersons(
                            normalizedMembers,
                            authoritativeTreeId = clanTree.id,
                            isAuthoritativeServerSnapshot = true
                        )
                        CentralTreeSynchronizer.getInstance().notifyTreeCreated(clanTree)
                        onSuccess(clanTree)
                    },
                    onFailure = onFailure
                )
            }
            .addOnFailureListener { onFailure(it) }
    }

    /**
     * Grows an existing Combined Clan hub in-place by appending [newSourceTree] without cloning a
     * separate duplicate Clan Tree. Records a reversible [MergeRollbackSnapshot] before writing.
     */
    fun appendFamilyToClanTree(
        existingClan: FamilyTree,
        newSourceTree: FamilyTree,
        newSourceMembers: List<Person>,
        bridgeMode: com.example.btproject2.engine.MergeBridgeValidator.BridgeMode,
        existingAnchorId: String,
        newAnchorId: String,
        parentIsNewTree: Boolean,
        currentUserId: String,
        onSuccess: (FamilyTree) -> Unit,
        onFailure: (Exception) -> Unit,
        isAdoptiveParent: Boolean = false,
        allowPedigreeCollapseConfirmed: Boolean = false,
        preferTreeBPrimary: Boolean = false,
        allowSharedRelativeReviewConfirmed: Boolean = false
    ) {
        if (existingClan.id.isBlank() || newSourceTree.id.isBlank()) {
            onFailure(IllegalArgumentException("Clan ID and new source tree ID are required."))
            return
        }
        fetchTreePersonsOnce(
            treeId = existingClan.id,
            onSuccess = { currentHubMembers ->
                if (currentHubMembers.isEmpty() || newSourceMembers.isEmpty()) {
                    onFailure(IllegalStateException("Both the existing clan and the added family must have members."))
                    return@fetchTreePersonsOnce
                }
                val engine = com.example.btproject2.engine.MergeSimulationEngine()
                val cfg = com.example.btproject2.engine.MergeSimulationEngine.BridgeConfig(
                    mode = bridgeMode,
                    personAId = existingAnchorId,
                    personBId = newAnchorId,
                    masterTreeId = existingClan.id,
                    currentUserId = currentUserId,
                    parentIsTreeB = parentIsNewTree,
                    isAdoptiveParent = isAdoptiveParent,
                    allowPedigreeCollapseConfirmed = allowPedigreeCollapseConfirmed,
                    sourceTreeAId = existingClan.sourceTree1Id.ifBlank { existingClan.id },
                    sourceTreeBId = newSourceTree.id,
                    preferTreeBPrimary = preferTreeBPrimary,
                    allowSharedRelativeReviewConfirmed = allowSharedRelativeReviewConfirmed
                )
                Thread {
                    val simResult = engine.simulate(currentHubMembers, newSourceMembers, cfg)
                    android.os.Handler(android.os.Looper.getMainLooper()).post {
                        if (!simResult.isSafe) {
                            onFailure(IllegalStateException(simResult.blockReason ?: "Incompatible branch connection."))
                            return@post
                        }

                        val nowTs = System.currentTimeMillis()
                        val updatedSources = (existingClan.effectiveSourceTreeIds() + newSourceTree.id).distinct()
                        val updatedNames = (existingClan.effectiveSourceNames() + newSourceTree.name.ifBlank { "Family Branch" }).distinct()
                        val updatedHistory = (existingClan.bridgeHistory + simResult.bridgeDescription).filter { it.isNotBlank() }.distinct()
                        val updatedCoOwners = (existingClan.coOwnerIds + listOf(newSourceTree.ownerId, currentUserId)).filter { it.isNotBlank() }.distinct()
                        val expandedQuota = maxOf(existingClan.effectiveQuota, simResult.simulatedMembers.size + 50, 250)

                        // Remap ALL prior bridge anchor IDs into the newly minted hub UUIDs so earlier bridges stay protected!
                        val remappedExistingBridges = existingClan.originalBridges.map { br ->
                            br.copy(
                                mergedPersonAId = simResult.remappedTreeAIds[br.mergedPersonAId] ?: br.mergedPersonAId,
                                mergedPersonBId = simResult.remappedTreeAIds[br.mergedPersonBId] ?: br.mergedPersonBId,
                                sharedFatherId = simResult.remappedTreeAIds[br.sharedFatherId] ?: br.sharedFatherId,
                                sharedMotherId = simResult.remappedTreeAIds[br.sharedMotherId] ?: br.sharedMotherId
                            )
                        }
                        val updatedBridges = remappedExistingBridges + listOfNotNull(simResult.createdBridgeRecord)

                        val updatedClan = existingClan.copy(
                            memberCount = simResult.simulatedMembers.size,
                            memberQuota = expandedQuota,
                            connectedSourceTreeIds = updatedSources,
                            connectedSourceNames = updatedNames,
                            bridgeHistory = updatedHistory,
                            originalBridges = updatedBridges,
                            bridgeDescription = simResult.bridgeDescription.ifBlank { existingClan.bridgeDescription },
                            coOwnerIds = updatedCoOwners,
                            updatedAt = nowTs,
                            lastSyncedAt = nowTs
                        )

                        val undoSnapshot = MergeRollbackSnapshot(
                            ownerId = currentUserId,
                            snapshotType = MergeRollbackSnapshot.TYPE_CLAN_APPEND,
                            titleSummary = "Added ${newSourceTree.name} to ${existingClan.name}",
                            synthesizedMasterTreeId = existingClan.id,
                            synthesizedMasterTreeName = existingClan.name,
                            sourceTree1Id = existingClan.sourceTree1Id,
                            sourceTree2Id = newSourceTree.id,
                            sourceTree2Name = newSourceTree.name,
                            combinedMemberCount = updatedClan.memberCount,
                            bridgeDescription = simResult.bridgeDescription,
                            previousMembers = currentHubMembers,
                            previousSourceTreeIds = existingClan.effectiveSourceTreeIds(),
                            previousSourceNames = existingClan.effectiveSourceNames(),
                            previousBridgeHistory = existingClan.bridgeHistory,
                            previousBridgeDescription = existingClan.bridgeDescription
                        )
                        saveMergeRollbackSnapshot(undoSnapshot)

                        replaceClanMembersAndMetadata(
                            clanTree = updatedClan,
                            updatedMembers = simResult.simulatedMembers,
                            onSuccess = { saved ->
                                for (ownerUid in listOfNotNull(newSourceTree.ownerId.takeIf { it.isNotBlank() && it != currentUserId })) {
                                    addNotification(
                                        com.example.btproject2.utils.NotificationHelper.createClanMergeCompletedNotification(
                                            masterTreeId = saved.id,
                                            masterTreeName = saved.name,
                                            recipientUserId = ownerUid,
                                            combinedMemberCount = saved.memberCount,
                                            sourceTreeId = newSourceTree.id
                                        )
                                    )
                                }
                                onSuccess(saved)
                            },
                            onFailure = onFailure
                        )
                    }
                }.start()
            },
            onFailure = onFailure
        )
    }

    /**
     * Automatically pulls changes from connected source trees into [clanTree] while keeping original
     * trees 100% read-only and preserving any saved bridge connection.
     */
    fun resyncMasterClanTree(
        clanTree: FamilyTree,
        onSuccess: (FamilyTree, Int) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        val sourceIds = clanTree.effectiveSourceTreeIds()
        if (clanTree.id.isBlank() || sourceIds.isEmpty()) {
            onSuccess(clanTree, 0)
            return
        }

        val hasExactBridgeAnchors = sourceIds.size <= 2 &&
            clanTree.sourceTree1Id.isNotBlank() &&
            clanTree.sourceTree2Id.isNotBlank() &&
            clanTree.bridgePersonAId.isNotBlank() &&
            clanTree.bridgePersonBId.isNotBlank()

        if (hasExactBridgeAnchors) {
            fetchTreePersonsOnce(clanTree.id, onSuccess = { existingClanMembers ->
                fetchTreePersonsOnce(clanTree.sourceTree1Id, onSuccess = { src1Members ->
                    fetchTreePersonsOnce(clanTree.sourceTree2Id, onSuccess = { src2Members ->
                        if (src1Members.isEmpty() || src2Members.isEmpty()) {
                            onSuccess(clanTree, 0)
                            return@fetchTreePersonsOnce
                        }
                        val mode = try {
                            com.example.btproject2.engine.MergeBridgeValidator.BridgeMode.valueOf(clanTree.bridgeMode)
                        } catch (_: Exception) {
                            com.example.btproject2.engine.MergeBridgeValidator.BridgeMode.SPOUSAL_UNION
                        }
                        val engine = com.example.btproject2.engine.MergeSimulationEngine()
                        val cfg = com.example.btproject2.engine.MergeSimulationEngine.BridgeConfig(
                            mode = mode,
                            personAId = clanTree.bridgePersonAId,
                            personBId = clanTree.bridgePersonBId,
                            masterTreeId = clanTree.id,
                            currentUserId = clanTree.ownerId,
                            parentIsTreeB = clanTree.bridgeParentIsTreeB,
                            isAdoptiveParent = clanTree.bridgeParentIsAdoptive,
                            allowPedigreeCollapseConfirmed = clanTree.bridgeAllowPedigreeCollapse,
                            sourceTreeAId = clanTree.sourceTree1Id,
                            sourceTreeBId = clanTree.sourceTree2Id,
                            preferTreeBPrimary = clanTree.bridgePreferTreeBPrimary,
                            allowSharedRelativeReviewConfirmed = clanTree.bridgeAllowSharedRelativeReview
                        )
                        Thread {
                            val simResult = engine.simulate(src1Members, src2Members, cfg)
                            val preserved = if (simResult.isSafe) {
                                engine.reconcileResyncPreservingClanNativeMembers(
                                    simulatedMembers = simResult.simulatedMembers,
                                    existingClanMembers = existingClanMembers,
                                    createdBridgeRecord = simResult.createdBridgeRecord,
                                    masterTreeId = clanTree.id,
                                    sourceTreeIds = sourceIds.toSet()
                                )
                            } else null
                            android.os.Handler(android.os.Looper.getMainLooper()).post {
                                if (!simResult.isSafe || preserved == null) {
                                    onFailure(IllegalStateException(simResult.blockReason ?: "Auto-sync skipped due to conflict"))
                                    return@post
                                }
                                val nowTs = System.currentTimeMillis()
                                val delta = preserved.mergedMembers.size - clanTree.memberCount
                                val updatedClan = clanTree.copy(
                                    memberCount = preserved.mergedMembers.size,
                                    memberQuota = maxOf(clanTree.effectiveQuota, preserved.mergedMembers.size + 50, 250),
                                    bridgeDescription = simResult.bridgeDescription.ifBlank { clanTree.bridgeDescription },
                                    originalBridges = listOfNotNull(preserved.updatedBridgeRecord),
                                    lastSyncedAt = nowTs,
                                    updatedAt = nowTs
                                )
                                replaceClanMembersAndMetadata(
                                    clanTree = updatedClan,
                                    updatedMembers = preserved.mergedMembers,
                                    onSuccess = { saved -> onSuccess(saved, delta) },
                                    onFailure = onFailure
                                )
                            }
                        }.start()
                    }, onFailure = onFailure)
                }, onFailure = onFailure)
            }, onFailure = onFailure)
            return
        }

        // Multi-family hub or legacy clan without saved bridge anchor IDs:
        // Propagate profile/vital updates and newly attached source members cleanly into existing hub.
        fetchTreePersonsOnce(clanTree.id, onSuccess = { hubMembers ->
            val fetchedBySource = java.util.Collections.synchronizedMap(mutableMapOf<String, List<Person>>())
            val remaining = java.util.concurrent.atomic.AtomicInteger(sourceIds.size)
            for (srcId in sourceIds) {
                fetchTreePersonsOnce(srcId, onSuccess = { list ->
                    fetchedBySource[srcId] = list
                    if (remaining.decrementAndGet() == 0) {
                        mergeIncrementalHubUpdates(clanTree, hubMembers, fetchedBySource.values.flatten(), onSuccess, onFailure)
                    }
                }, onFailure = {
                    if (remaining.decrementAndGet() == 0) {
                        mergeIncrementalHubUpdates(clanTree, hubMembers, fetchedBySource.values.flatten(), onSuccess, onFailure)
                    }
                })
            }
        }, onFailure = onFailure)
    }

    private fun mergeIncrementalHubUpdates(
        clanTree: FamilyTree,
        existingHubMembers: List<Person>,
        sourcePersons: List<Person>,
        onSuccess: (FamilyTree, Int) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        if (existingHubMembers.isEmpty() || sourcePersons.isEmpty()) {
            onSuccess(clanTree, 0)
            return
        }
        fun signature(p: Person): String {
            return "${p.firstName.trim().lowercase()}|${p.lastName.trim().lowercase()}|${p.birthDate.trim()}"
        }

        val hubMutable = existingHubMembers.toMutableList()
        val hubIndexBySig = mutableMapOf<String, Int>()
        hubMutable.forEachIndexed { idx, p -> hubIndexBySig.putIfAbsent(signature(p), idx) }

        val srcById = sourcePersons.associateBy { it.id.trim().lowercase() }
        var changed = false

        // 1. Update matching member profiles / vital status
        for (src in sourcePersons) {
            val idx = hubIndexBySig[signature(src)] ?: continue
            val existing = hubMutable[idx]
            val merged = existing.copy(
                middleName = src.middleName.ifBlank { existing.middleName },
                maidenName = src.maidenName.ifBlank { existing.maidenName },
                isLiving = src.isLiving,
                deathDate = src.deathDate.ifBlank { existing.deathDate },
                deathPlace = src.deathPlace.ifBlank { existing.deathPlace },
                biography = src.biography.ifBlank { existing.biography },
                maritalStatus = if (src.maritalStatus.isNotBlank()) src.maritalStatus else existing.maritalStatus,
                updatedAt = maxOf(existing.updatedAt, src.updatedAt)
            )
            if (merged != existing) {
                hubMutable[idx] = merged
                changed = true
            }
        }

        // 2. Append newly added relatives attached via parent or spouse to an already-present hub member
        var addedCount = 0
        for (src in sourcePersons) {
            val sig = signature(src)
            if (hubIndexBySig.containsKey(sig)) continue

            val mappedFather = src.fatherId?.trim()?.lowercase()?.let { srcById[it] }?.let { fSrc ->
                hubIndexBySig[signature(fSrc)]?.let { hubMutable[it].id }
            }
            val mappedMother = src.motherId?.trim()?.lowercase()?.let { srcById[it] }?.let { mSrc ->
                hubIndexBySig[signature(mSrc)]?.let { hubMutable[it].id }
            }
            val mappedAdoptFather = src.adoptiveFatherId?.trim()?.lowercase()?.let { srcById[it] }?.let { afSrc ->
                hubIndexBySig[signature(afSrc)]?.let { hubMutable[it].id }
            }
            val mappedAdoptMother = src.adoptiveMotherId?.trim()?.lowercase()?.let { srcById[it] }?.let { amSrc ->
                hubIndexBySig[signature(amSrc)]?.let { hubMutable[it].id }
            }
            val mappedSpouse = src.spouseId?.trim()?.lowercase()?.let { srcById[it] }?.let { sSrc ->
                hubIndexBySig[signature(sSrc)]?.let { hubMutable[it].id }
            }

            if (mappedFather != null || mappedMother != null || mappedAdoptFather != null || mappedAdoptMother != null || mappedSpouse != null) {
                val newId = java.util.UUID.randomUUID().toString()
                val cloned = src.copy(
                    id = newId,
                    treeId = clanTree.id,
                    fatherId = mappedFather,
                    motherId = mappedMother,
                    adoptiveFatherId = mappedAdoptFather,
                    adoptiveMotherId = mappedAdoptMother,
                    spouseId = mappedSpouse,
                    formerSpouseIds = emptyList(),
                    marriageRecords = if (mappedSpouse != null) {
                        listOf(com.example.btproject2.models.MarriageRecord(spouseId = mappedSpouse, status = "Married"))
                    } else emptyList()
                )
                hubMutable.add(cloned)
                hubIndexBySig[sig] = hubMutable.lastIndex
                if (mappedSpouse != null) {
                    val sIdx = hubMutable.indexOfFirst { it.id == mappedSpouse }
                    if (sIdx >= 0 && hubMutable[sIdx].spouseId.isNullOrBlank()) {
                        hubMutable[sIdx] = hubMutable[sIdx].withLinkedSpouse(newId, "Married")
                    }
                }
                addedCount++
                changed = true
            }
        }

        val nowTs = System.currentTimeMillis()
        if (!changed) {
            val stamped = clanTree.copy(lastSyncedAt = nowTs, updatedAt = nowTs)
            db.collection("trees").document(clanTree.id)
                .update(mapOf("lastSyncedAt" to nowTs, "updatedAt" to nowTs))
                .addOnCompleteListener { onSuccess(stamped, 0) }
            return
        }

        val updatedClan = clanTree.copy(
            memberCount = hubMutable.size,
            memberQuota = maxOf(clanTree.effectiveQuota, hubMutable.size + 50, 250),
            lastSyncedAt = nowTs,
            updatedAt = nowTs
        )
        replaceClanMembersAndMetadata(
            clanTree = updatedClan,
            updatedMembers = hubMutable,
            onSuccess = { saved -> onSuccess(saved, addedCount) },
            onFailure = onFailure
        )
    }

    // =========================================================================
    // PRE-MERGE SNAPSHOT & 1-TAP UNDO ROLLBACK ENGINE (PILLAR 2 - ITEM 7)
    // =========================================================================

    fun saveMergeRollbackSnapshot(
        snapshot: MergeRollbackSnapshot,
        onSuccess: (MergeRollbackSnapshot) -> Unit = {},
        onFailure: (Exception) -> Unit = {}
    ) {
        val docRef = if (snapshot.id.isNotBlank()) db.collection("merge_snapshots").document(snapshot.id)
                     else db.collection("merge_snapshots").document()
        val encA = snapshot.previousPersonA?.let { com.example.btproject2.utils.KinTraceCryptoEngine.encryptPersonForCloud(it) }
        val encB = snapshot.previousPersonB?.let { com.example.btproject2.utils.KinTraceCryptoEngine.encryptPersonForCloud(it) }
        val compactPrev = if (snapshot.previousMembers.size > 120) {
            snapshot.previousMembers.map { m ->
                com.example.btproject2.utils.KinTraceCryptoEngine.encryptPersonForCloud(
                    m.copy(photoBase64 = "", documents = emptyList(), voiceCapsules = emptyList())
                )
            }
        } else {
            snapshot.previousMembers.map {
                com.example.btproject2.utils.KinTraceCryptoEngine.encryptPersonForCloud(it)
            }
        }
        val finalSnapshot = snapshot.copy(
            id = docRef.id,
            previousPersonA = encA,
            previousPersonB = encB,
            previousMembers = compactPrev,
            rolledBack = false
        )
        lastActiveMergeSnapshot = snapshot.copy(id = docRef.id, rolledBack = false)
        docRef.set(finalSnapshot)
            .addOnSuccessListener { onSuccess(finalSnapshot) }
            .addOnFailureListener { onFailure(it) }
    }

    fun fetchLatestActiveMergeSnapshot(
        ownerId: String,
        onSuccess: (MergeRollbackSnapshot?) -> Unit,
        onFailure: (Exception) -> Unit = {}
    ) {
        val cached = lastActiveMergeSnapshot
        if (cached != null && !cached.rolledBack && (ownerId.isBlank() || cached.ownerId == ownerId)) {
            onSuccess(cached)
        }
        if (ownerId.isBlank()) {
            if (cached == null) onSuccess(null)
            return
        }
        db.collection("merge_snapshots")
            .whereEqualTo("ownerId", ownerId)
            .get()
            .addOnSuccessListener { querySnapshot ->
                val active = querySnapshot.documents
                    .mapNotNull { doc ->
                        val obj = doc.toObject(MergeRollbackSnapshot::class.java)
                        val rb = (doc.getBoolean("rolledBack")) ?: obj?.rolledBack ?: false
                        obj?.copy(
                            id = doc.id,
                            previousPersonA = obj.previousPersonA?.let { com.example.btproject2.utils.KinTraceCryptoEngine.decryptPersonFromCloud(it) },
                            previousPersonB = obj.previousPersonB?.let { com.example.btproject2.utils.KinTraceCryptoEngine.decryptPersonFromCloud(it) },
                            previousMembers = obj.previousMembers.map {
                                com.example.btproject2.utils.KinTraceCryptoEngine.decryptPersonFromCloud(it)
                            },
                            rolledBack = rb
                        )
                    }
                    .filter { !it.rolledBack }
                    .maxByOrNull { it.createdAt }
                lastActiveMergeSnapshot = active
                onSuccess(active)
            }
            .addOnFailureListener { err ->
                if (cached == null) onFailure(err)
            }
    }

    fun executeMergeRollback(
        snapshot: MergeRollbackSnapshot,
        context: Context? = null,
        onSuccess: () -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        fun markSnapshotRolledBackAndFinish() {
            val encA = snapshot.previousPersonA?.let { com.example.btproject2.utils.KinTraceCryptoEngine.encryptPersonForCloud(it) }
            val encB = snapshot.previousPersonB?.let { com.example.btproject2.utils.KinTraceCryptoEngine.encryptPersonForCloud(it) }
            val rolledBackCopy = snapshot.copy(
                previousPersonA = encA,
                previousPersonB = encB,
                previousMembers = emptyList(),
                rolledBack = true
            )
            if (lastActiveMergeSnapshot?.id == snapshot.id) {
                lastActiveMergeSnapshot = null
            }
            if (snapshot.id.isNotBlank()) {
                db.collection("merge_snapshots").document(snapshot.id)
                    .set(rolledBackCopy, SetOptions.merge())
                    .addOnCompleteListener { onSuccess() }
            } else {
                onSuccess()
            }
        }

        if (snapshot.snapshotType == MergeRollbackSnapshot.TYPE_CLAN_APPEND &&
            snapshot.synthesizedMasterTreeId.isNotBlank() &&
            snapshot.previousMembers.isNotEmpty()
        ) {
            getTree(
                treeId = snapshot.synthesizedMasterTreeId,
                onSuccess = { currentClan ->
                    if (currentClan == null) {
                        markSnapshotRolledBackAndFinish()
                        return@getTree
                    }
                    val restoredClan = currentClan.copy(
                        memberCount = snapshot.previousMembers.size,
                        connectedSourceTreeIds = snapshot.previousSourceTreeIds,
                        connectedSourceNames = snapshot.previousSourceNames,
                        bridgeHistory = snapshot.previousBridgeHistory,
                        bridgeDescription = snapshot.previousBridgeDescription.ifBlank { currentClan.bridgeDescription },
                        updatedAt = System.currentTimeMillis(),
                        lastSyncedAt = System.currentTimeMillis()
                    )
                    replaceClanMembersAndMetadata(
                        clanTree = restoredClan,
                        updatedMembers = snapshot.previousMembers,
                        onSuccess = { markSnapshotRolledBackAndFinish() },
                        onFailure = onFailure
                    )
                },
                onFailure = onFailure
            )
        } else if (snapshot.snapshotType == MergeRollbackSnapshot.TYPE_INTRA_BRANCH) {
            val prevA = snapshot.previousPersonA
            val prevB = snapshot.previousPersonB
            if (prevA != null && prevB != null) {
                updatePerson(prevA, onSuccess = {
                    updatePerson(prevB, onSuccess = {
                        CentralTreeSynchronizer.getInstance().notifyRelationshipCorrected(
                            primaryPerson = prevA,
                            affectedRelatives = setOf(prevB.id),
                            sourceScreen = "MergeRollbackEngine"
                        )
                        markSnapshotRolledBackAndFinish()
                    }, onFailure = onFailure)
                }, onFailure = onFailure)
            } else if (prevA != null) {
                updatePerson(prevA, onSuccess = {
                    CentralTreeSynchronizer.getInstance().notifyRelationshipCorrected(
                        primaryPerson = prevA,
                        sourceScreen = "MergeRollbackEngine"
                    )
                    markSnapshotRolledBackAndFinish()
                }, onFailure = onFailure)
            } else {
                markSnapshotRolledBackAndFinish()
            }
        } else {
            val targetTreeId = snapshot.synthesizedMasterTreeId
            if (targetTreeId.isNotBlank()) {
                deleteTree(
                    treeId = targetTreeId,
                    context = context,
                    onSuccess = { markSnapshotRolledBackAndFinish() },
                    onFailure = onFailure
                )
            } else {
                markSnapshotRolledBackAndFinish()
            }
        }
    }

    /**
     * Safely and comprehensively deletes a tree (e.g. a Merged Clan Tree or personal tree),
     * wiping all associated records atomically to prevent orphaned data.
     * Purges:
     * 1. trees/{treeId} document
     * 2. persons where treeId == treeId
     * 3. tree_members where treeId == treeId
     * 4. mergeInviteCodes where treeId == treeId
     * 5. inviteCodes where treeId == treeId
     * 6. inMemoryPersonsCache purge
     * 7. TreePreferences active_tree fallback
     * 8. CentralTreeSynchronizer event broadcast
     */
    fun deleteTree(
        treeId: String,
        context: Context? = null,
        onSuccess: () -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        if (treeId.isBlank()) {
            onSuccess()
            return
        }

        db.collection("trees").document(treeId).delete()
            .addOnSuccessListener {
                val pQuery = db.collection("persons").whereEqualTo("treeId", treeId).get()
                val mQuery = db.collection("tree_members").whereEqualTo("treeId", treeId).get()
                val mergeQuery = db.collection("mergeInviteCodes").whereEqualTo("treeId", treeId).get()
                val invQuery = db.collection("inviteCodes").whereEqualTo("treeId", treeId).get()
                val snapQuery = db.collection("merge_snapshots").whereEqualTo("synthesizedMasterTreeId", treeId).get()

                Tasks.whenAllComplete(pQuery, mQuery, mergeQuery, invQuery, snapQuery).addOnCompleteListener { taskList ->
                    val docsToDelete = mutableListOf<com.google.firebase.firestore.DocumentSnapshot>()
                    if (taskList.isSuccessful && taskList.result != null) {
                        for (t in taskList.result) {
                            if (t.isSuccessful) {
                                val snap = t.result as? com.google.firebase.firestore.QuerySnapshot
                                if (snap != null && !snap.isEmpty) {
                                    docsToDelete.addAll(snap.documents)
                                }
                            }
                        }
                    }

                    fun finalizeDeletion() {
                        // Purge deleted tree members and stale rollback snapshot cache immediately
                        inMemoryPersonsCache = inMemoryPersonsCache?.filter { it.treeId != treeId }
                        if (lastActiveMergeSnapshot?.synthesizedMasterTreeId == treeId) {
                            lastActiveMergeSnapshot = null
                        }

                        // Synchronously remove from remembered TreePreferences BEFORE firing TREE_DELETED
                        // so HomeActivity / Switcher never bounce back into the deleted Master Clan!
                        val currentUid = FirebaseAuth.getInstance().currentUser?.uid.orEmpty()
                        if (context != null) {
                            TreePreferences.removeRememberedTree(context, currentUid, treeId)
                            val activeAfterRemove = TreePreferences.getActiveTreeId(context)
                            if (currentUid.isNotBlank()) {
                                db.collection("users").document(currentUid)
                                    .update("currentTreeId", activeAfterRemove)
                            }
                            if (activeAfterRemove.isBlank() && currentUid.isNotBlank()) {
                                getUserTrees(currentUid, includeMergedClan = false,
                                    onSuccess = { personalTrees ->
                                        val fallback = personalTrees.firstOrNull()
                                        if (fallback != null) {
                                            TreePreferences.setActiveTree(context, fallback.id, fallback.name, currentUid)
                                            db.collection("users").document(currentUid)
                                                .update("currentTreeId", fallback.id)
                                        }
                                    },
                                    onFailure = { /* already cleared */ }
                                )
                            }
                        }

                        CentralTreeSynchronizer.getInstance().notifyTreeDeleted(treeId, sourceScreen = "FirestoreHelper.deleteTree")
                        onSuccess()
                    }

                    if (docsToDelete.isEmpty()) {
                        finalizeDeletion()
                    } else {
                        val chunks = docsToDelete.chunked(400)
                        val commitTasks = chunks.map { chunk ->
                            val batch = db.batch()
                            for (doc in chunk) {
                                batch.delete(doc.reference)
                            }
                            batch.commit()
                        }
                        Tasks.whenAll(commitTasks)
                            .addOnSuccessListener { finalizeDeletion() }
                            .addOnFailureListener { onFailure(it) }
                    }
                }
            }
            .addOnFailureListener { onFailure(it) }
    }

    /**
     * Backward-compatible overload for callers without context.
     */
    fun deleteTree(
        treeId: String,
        onSuccess: () -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        deleteTree(treeId, context = null, onSuccess = onSuccess, onFailure = onFailure)
    }

    // ══════════════════════════════════════════════════════════════
    // CLAN SECURITY PIN, 30-DAY RECOVERY VAULT & COLLABORATOR LEAVE
    // ══════════════════════════════════════════════════════════════

    /**
     * Merges hashed 4-digit Security PIN and encrypted secret recovery question/answer
     * onto the Owner's `users/{uid}` document without disturbing profile or onboarding fields.
     */
    fun saveUserVaultPin(
        userId: String,
        pinHash: String,
        pinSalt: String,
        recoveryQuestion: String,
        answerHash: String,
        answerSalt: String,
        onSuccess: () -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        if (userId.isBlank()) {
            onFailure(IllegalArgumentException("User ID is required."))
            return
        }
        val updates = mapOf(
            "vaultPinHash" to pinHash,
            "vaultPinSalt" to pinSalt,
            "vaultRecoveryQuestion" to recoveryQuestion.trim(),
            "vaultRecoveryAnswerHash" to answerHash,
            "vaultRecoveryAnswerSalt" to answerSalt,
            "vaultPinUpdatedAt" to System.currentTimeMillis()
        )
        db.collection("users").document(userId)
            .set(updates, com.google.firebase.firestore.SetOptions.merge())
            .addOnSuccessListener { onSuccess() }
            .addOnFailureListener { onFailure(it) }
    }

    /**
     * Owner-only soft deletion: moves a family tree to the locked 30-Day Recovery Vault,
     * sends security notifications to the Owner and all approved collaborators, purges caches,
     * clears/updates TreePreferences (sending solo owners back to the Empty Welcome Hub),
     * and broadcasts a global sync event.
     */
    fun softDeleteTreeToRecoveryVault(
        treeId: String,
        actorUserId: String,
        actorName: String,
        context: Context,
        onSuccess: (fallbackTree: FamilyTree?) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        if (treeId.isBlank() || actorUserId.isBlank()) {
            onFailure(IllegalArgumentException("Missing tree or user information."))
            return
        }

        getTree(treeId,
            onSuccess = { tree ->
                if (tree == null || !tree.isStrictOwner(actorUserId)) {
                    onFailure(SecurityException("Only the tree owner can delete this family tree."))
                    return@getTree
                }

                val now = System.currentTimeMillis()
                val purgeAfter = now + com.example.btproject2.utils.ClanVaultPinManager.RECOVERY_WINDOW_MS
                val displayActor = actorName.ifBlank { tree.ownerName.ifBlank { "Owner" } }

                val softDeleteUpdates = mapOf(
                    "isSoftDeleted" to true,
                    "deletedAt" to now,
                    "purgeAfter" to purgeAfter,
                    "deletedByUserId" to actorUserId,
                    "deletedByName" to displayActor,
                    "updatedAt" to now
                )

                db.collection("trees").document(treeId).update(softDeleteUpdates)
                    .addOnSuccessListener {
                        // Notify owner + every approved collaborator inside the tree
                        getTreeMembers(treeId,
                            onSuccess = { members ->
                                val recipientIds = (
                                    listOf(actorUserId, tree.ownerId) +
                                        tree.coOwnerIds +
                                        members.filter {
                                            it.status.equals("Approved", ignoreCase = true) ||
                                                it.status.equals("Role_Upgrade_Pending", ignoreCase = true)
                                        }.map { it.userId }
                                    ).filter { it.isNotBlank() }.distinct()

                                for (uid in recipientIds) {
                                    val isSharedRecipient = !tree.isStrictOwner(uid)
                                    val notif = com.example.btproject2.utils.NotificationHelper.createClanSoftDeletedNotification(
                                        treeId = treeId,
                                        treeName = tree.name,
                                        recipientUserId = uid,
                                        actorName = displayActor,
                                        isSharedMemberRecipient = isSharedRecipient
                                    )
                                    addNotification(notif)
                                }
                            },
                            onFailure = {
                                val ownerNotif = com.example.btproject2.utils.NotificationHelper.createClanSoftDeletedNotification(
                                    treeId = treeId,
                                    treeName = tree.name,
                                    recipientUserId = actorUserId,
                                    actorName = displayActor,
                                    isSharedMemberRecipient = false
                                )
                                addNotification(ownerNotif)
                            }
                        )

                        // RA 10173 metadata-only platform activity log
                        logUserPlatformTrail(
                            actionType = "TREE_DELETED",
                            category = "MEMBERS",
                            details = "User {user} moved 1 family tree to 30-day recovery."
                        )

                        // Purge local caches immediately so deleted tree never flashes on any screen
                        inMemoryPersonsCache = inMemoryPersonsCache?.filter { it.treeId != treeId }
                        TreePreferences.removeRememberedTree(context, actorUserId, treeId)

                        getUserTrees(actorUserId, includeMergedClan = false,
                            onSuccess = { remainingTrees ->
                                val fallback = remainingTrees.firstOrNull { it.id != treeId && !it.isSoftDeleted }
                                if (fallback != null) {
                                    TreePreferences.setActiveTree(context, fallback.id, fallback.name, actorUserId)
                                    db.collection("users").document(actorUserId)
                                        .set(mapOf("currentTreeId" to fallback.id), com.google.firebase.firestore.SetOptions.merge())
                                    CentralTreeSynchronizer.getInstance().startRealtimeListener(fallback.id)
                                } else {
                                    TreePreferences.clear(context)
                                    TreePreferences.clearUserRememberedTree(context, actorUserId)
                                    db.collection("users").document(actorUserId)
                                        .set(mapOf("currentTreeId" to ""), com.google.firebase.firestore.SetOptions.merge())
                                    CentralTreeSynchronizer.getInstance().stopRealtimeListener()
                                }
                                CentralTreeSynchronizer.getInstance().notifyTreeDeleted(
                                    deletedTreeId = treeId,
                                    sourceScreen = "FirestoreHelper.softDeleteTreeToRecoveryVault"
                                )
                                onSuccess(fallback)
                            },
                            onFailure = {
                                TreePreferences.clear(context)
                                TreePreferences.clearUserRememberedTree(context, actorUserId)
                                db.collection("users").document(actorUserId)
                                    .set(mapOf("currentTreeId" to ""), com.google.firebase.firestore.SetOptions.merge())
                                CentralTreeSynchronizer.getInstance().stopRealtimeListener()
                                CentralTreeSynchronizer.getInstance().notifyTreeDeleted(
                                    deletedTreeId = treeId,
                                    sourceScreen = "FirestoreHelper.softDeleteTreeToRecoveryVault"
                                )
                                onSuccess(null)
                            }
                        )
                    }
                    .addOnFailureListener { onFailure(it) }
            },
            onFailure = { onFailure(it) }
        )
    }

    /**
     * Fetches recoverable soft-deleted trees owned by [userId] without needing a Firestore
     * composite index, and automatically performs final cleanup on any item past Day 30.
     */
    fun getSoftDeletedTreesForOwner(
        userId: String,
        onSuccess: (List<FamilyTree>) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        if (userId.isBlank()) {
            onSuccess(emptyList())
            return
        }
        val ownerTask = db.collection("trees").whereEqualTo("ownerId", userId).get()
        val coOwnerTask = db.collection("trees").whereArrayContains("coOwnerIds", userId).get()

        Tasks.whenAllComplete(ownerTask, coOwnerTask).addOnCompleteListener {
            var anyOk = false
            var firstErr: Exception? = null
            val allOwned = mutableListOf<FamilyTree>()

            for (task in listOf(ownerTask, coOwnerTask)) {
                if (task.isSuccessful) {
                    anyOk = true
                    for (doc in task.result?.documents.orEmpty()) {
                        val parsed = documentToFamilyTree(doc)
                        if (parsed != null && allOwned.none { it.id == parsed.id }) {
                            allOwned.add(parsed)
                        }
                    }
                } else if (firstErr == null) {
                    firstErr = task.exception
                }
            }

            if (!anyOk && firstErr != null) {
                onFailure(firstErr)
                return@addOnCompleteListener
            }

            val softDeleted = allOwned.filter { it.isSoftDeleted }
            val now = System.currentTimeMillis()
            val recoverable = mutableListOf<FamilyTree>()

            for (tree in softDeleted) {
                val effectivePurge = if (tree.purgeAfter > 0L) tree.purgeAfter
                else if (tree.deletedAt > 0L) tree.deletedAt + com.example.btproject2.utils.ClanVaultPinManager.RECOVERY_WINDOW_MS
                else now + com.example.btproject2.utils.ClanVaultPinManager.RECOVERY_WINDOW_MS

                if (com.example.btproject2.utils.ClanVaultPinManager.isExpiredForPurge(effectivePurge, now)) {
                    deleteTree(tree.id, context = null, onSuccess = {}, onFailure = {})
                } else {
                    recoverable.add(tree.copy(purgeAfter = effectivePurge))
                }
            }

            onSuccess(recoverable.sortedByDescending { it.deletedAt })
        }
    }

    /**
     * Retrieves all active recoverable soft-deleted trees for the Super Admin Portal.
     */
    fun getAllSoftDeletedTrees(
        onSuccess: (List<FamilyTree>) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        db.collection("trees").whereEqualTo("isSoftDeleted", true).get()
            .addOnSuccessListener { snap ->
                val list = snap.documents.mapNotNull { documentToFamilyTree(it) }
                    .filter { it.isSoftDeleted }
                    .sortedByDescending { it.deletedAt }
                onSuccess(list)
            }
            .addOnFailureListener { onFailure(it) }
    }

    /**
     * Restores a soft-deleted family tree from the 30-Day Recovery Vault (Owner or Super Admin).
     */
    fun restoreSoftDeletedTree(
        treeId: String,
        actorUserId: String,
        actorName: String,
        isAdmin: Boolean = false,
        context: Context? = null,
        onSuccess: (FamilyTree) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        if (treeId.isBlank() || actorUserId.isBlank()) {
            onFailure(IllegalArgumentException("Missing tree or user information."))
            return
        }
        getTree(treeId,
            onSuccess = { tree ->
                if (tree == null) {
                    onFailure(IllegalStateException("Family tree no longer exists."))
                    return@getTree
                }
                if (!isAdmin && !tree.isStrictOwner(actorUserId)) {
                    onFailure(SecurityException("Only the tree owner can restore this family tree."))
                    return@getTree
                }

                val now = System.currentTimeMillis()
                val restoreUpdates = mapOf(
                    "isSoftDeleted" to false,
                    "deletedAt" to 0L,
                    "purgeAfter" to 0L,
                    "deletedByUserId" to "",
                    "deletedByName" to "",
                    "updatedAt" to now
                )
                db.collection("trees").document(treeId).update(restoreUpdates)
                    .addOnSuccessListener {
                        val restored = tree.copy(
                            isSoftDeleted = false,
                            deletedAt = 0L,
                            purgeAfter = 0L,
                            deletedByUserId = "",
                            deletedByName = "",
                            updatedAt = now
                        )
                        if (context != null) {
                            TreePreferences.setActiveTree(context, restored.id, restored.name, actorUserId)
                            db.collection("users").document(actorUserId)
                                .set(mapOf("currentTreeId" to restored.id), com.google.firebase.firestore.SetOptions.merge())
                        }
                        val notif = com.example.btproject2.utils.NotificationHelper.createClanRestoredNotification(
                            treeId = restored.id,
                            treeName = restored.name,
                            recipientUserId = restored.ownerId.ifBlank { actorUserId },
                            actorName = actorName.ifBlank { "Owner" }
                        )
                        addNotification(notif)
                        logUserPlatformTrail(
                            actionType = "TREE_RESTORED",
                            category = "MEMBERS",
                            details = "User {user} restored 1 deleted family tree."
                        )
                        CentralTreeSynchronizer.getInstance().startRealtimeListener(restored.id)
                        CentralTreeSynchronizer.getInstance().notifyTreeCreated(
                            tree = restored,
                            sourceScreen = "FirestoreHelper.restoreSoftDeletedTree"
                        )
                        onSuccess(restored)
                    }
                    .addOnFailureListener { onFailure(it) }
            },
            onFailure = { onFailure(it) }
        )
    }

    /**
     * Collaborator-only self-leave: removes ONLY the signed-in Editor or Viewer from `tree_members`
     * without touching any family member records or the Owner's tree.
     */
    fun leaveSharedTree(
        treeId: String,
        userId: String,
        userName: String,
        context: Context,
        onSuccess: (fallbackTree: FamilyTree?) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        if (treeId.isBlank() || userId.isBlank()) {
            onFailure(IllegalArgumentException("Missing tree or user information."))
            return
        }
        getTree(treeId,
            onSuccess = { tree ->
                if (tree != null && tree.isStrictOwner(userId)) {
                    onFailure(IllegalStateException("As the Owner, transfer ownership in Privacy & Access before leaving, or use Delete Family Tree."))
                    return@getTree
                }
                db.collection("tree_members")
                    .whereEqualTo("treeId", treeId)
                    .whereEqualTo("userId", userId)
                    .get()
                    .addOnSuccessListener { snap ->
                        val batch = db.batch()
                        for (doc in snap.documents) {
                            batch.delete(doc.reference)
                        }
                        batch.commit()
                            .addOnSuccessListener {
                                inMemoryPersonsCache = inMemoryPersonsCache?.filter { it.treeId != treeId }
                                TreePreferences.removeRememberedTree(context, userId, treeId)

                                val ownerId = tree?.ownerId.orEmpty()
                                if (ownerId.isNotBlank() && ownerId != userId) {
                                    addNotification(
                                        NotificationRecord(
                                            treeId = treeId,
                                            userId = ownerId,
                                            title = "Member Left Family Tree",
                                            message = "${userName.ifBlank { "A member" }} left '${tree?.name ?: "your family tree"}'.",
                                            type = com.example.btproject2.utils.NotificationHelper.CATEGORY_ACCESS,
                                            targetId = treeId,
                                            timestamp = System.currentTimeMillis()
                                        )
                                    )
                                }

                                getUserTrees(userId, includeMergedClan = false,
                                    onSuccess = { remaining ->
                                        val fallback = remaining.firstOrNull { it.id != treeId && !it.isSoftDeleted }
                                        if (fallback != null) {
                                            TreePreferences.setActiveTree(context, fallback.id, fallback.name, userId)
                                            db.collection("users").document(userId)
                                                .set(mapOf("currentTreeId" to fallback.id), com.google.firebase.firestore.SetOptions.merge())
                                            CentralTreeSynchronizer.getInstance().startRealtimeListener(fallback.id)
                                        } else {
                                            TreePreferences.clear(context)
                                            TreePreferences.clearUserRememberedTree(context, userId)
                                            db.collection("users").document(userId)
                                                .set(mapOf("currentTreeId" to ""), com.google.firebase.firestore.SetOptions.merge())
                                            CentralTreeSynchronizer.getInstance().stopRealtimeListener()
                                        }
                                        CentralTreeSynchronizer.getInstance().notifyTreeDeleted(
                                            deletedTreeId = treeId,
                                            sourceScreen = "FirestoreHelper.leaveSharedTree"
                                        )
                                        onSuccess(fallback)
                                    },
                                    onFailure = {
                                        TreePreferences.clear(context)
                                        TreePreferences.clearUserRememberedTree(context, userId)
                                        CentralTreeSynchronizer.getInstance().stopRealtimeListener()
                                        CentralTreeSynchronizer.getInstance().notifyTreeDeleted(
                                            deletedTreeId = treeId,
                                            sourceScreen = "FirestoreHelper.leaveSharedTree"
                                        )
                                        onSuccess(null)
                                    }
                                )
                            }
                            .addOnFailureListener { onFailure(it) }
                    }
                    .addOnFailureListener { onFailure(it) }
            },
            onFailure = { onFailure(it) }
        )
    }

    // ══════════════════════════════════════════════════════════════
    // NOTIFICATION RECORDS (DFD Store D7 per Capstone Manuscript)
    // ══════════════════════════════════════════════════════════════

    fun addNotification(
        notification: NotificationRecord,
        onSuccess: (String) -> Unit = {},
        onFailure: (Exception) -> Unit = {}
    ) {
        val docRef = db.collection("notifications").document()
        val record = notification.copy(id = docRef.id)
        docRef.set(record)
            .addOnSuccessListener { onSuccess(docRef.id) }
            .addOnFailureListener { onFailure(it) }
    }

    fun addNotification(
        treeId: String,
        userId: String,
        title: String,
        message: String,
        type: String,
        targetId: String = "",
        onSuccess: (String) -> Unit = {},
        onFailure: (Exception) -> Unit = {}
    ) {
        val record = NotificationRecord(
            treeId = treeId,
            userId = userId,
            title = title,
            message = message,
            type = type,
            targetId = targetId,
            timestamp = System.currentTimeMillis()
        )
        addNotification(record, onSuccess, onFailure)
    }

    /**
     * Resolves the user's current role ("Owner", "Editor", or "Viewer") in [treeId]
     * via [getUserMembership], defaulting safely to "Viewer" if not found.
     */
    fun getUserRole(
        treeId: String,
        userId: String,
        onResult: (String) -> Unit
    ) {
        if (treeId.isBlank() || userId.isBlank()) {
            onResult("Viewer")
            return
        }
        getUserMembership(
            userId = userId,
            treeId = treeId,
            onSuccess = { member ->
                onResult(member?.role?.takeIf { it.isNotBlank() } ?: "Viewer")
            },
            onFailure = {
                onResult("Viewer")
            }
        )
    }

    /**
     * Sends a Botanical Golden Leaf Role Upgrade Request notification directly to the Tree Owner's
     * notification center in Cloud Firestore.
     */
    fun sendRoleUpgradeRequestToOwner(
        treeId: String,
        treeName: String = "",
        ownerId: String = "",
        requesterId: String,
        requesterName: String,
        currentRole: String,
        requestedRole: String,
        featureName: String,
        requesterEmail: String = "",
        onComplete: (Boolean) -> Unit = {}
    ) {
        val cleanRequester = requesterName.ifBlank { "A family member" }
        val cleanFeature = featureName.ifBlank { "tree management features" }

        if (treeId.isBlank() || requesterId.isBlank()) {
            onComplete(false)
            return
        }

        val dispatchToOwners: (FamilyTree?) -> Unit = { resolvedTree ->
            val treeLabel = resolvedTree?.name?.ifBlank { treeName } ?: treeName.ifBlank { "your family tree" }
            val recipientIds = linkedSetOf<String>().apply {
                if (ownerId.isNotBlank()) add(ownerId)
                resolvedTree?.ownerId?.takeIf { it.isNotBlank() }?.let { add(it) }
                resolvedTree?.coOwnerIds?.filter { it.isNotBlank() }?.forEach { add(it) }
            }
            if (recipientIds.isEmpty()) {
                onComplete(false)
            } else {
                recipientIds.forEachIndexed { idx, targetOwnerUid ->
                    addNotification(
                        treeId = treeId,
                        userId = targetOwnerUid,
                        title = "Role Upgrade Request",
                        message = "$cleanRequester ($currentRole) requested an upgrade to $requestedRole in $treeLabel to access: $cleanFeature.",
                        type = "role_upgrade_request",
                        targetId = requesterId,
                        onSuccess = { if (idx == 0) onComplete(true) },
                        onFailure = { if (idx == 0) onComplete(false) }
                    )
                }
            }
        }

        getUserMembership(
            userId = requesterId,
            treeId = treeId,
            onSuccess = { existing ->
                if (existing == null || existing.status.equals("Pending_Join", ignoreCase = true)) {
                    // Fail-closed: only approved members can ask for a role upgrade
                    onComplete(false)
                    return@getUserMembership
                }
                val preservedRole = existing.role.ifBlank {
                    if (currentRole.equals("Editor", ignoreCase = true)) "Editor" else "Viewer"
                }
                val resolvedEmail = requesterEmail.ifBlank { existing.userEmail }
                val memberRecord = existing.copy(
                    role = preservedRole,
                    status = "Role_Upgrade_Pending",
                    userName = cleanRequester,
                    userEmail = resolvedEmail,
                    lastActiveAt = System.currentTimeMillis()
                )
                addTreeMember(
                    treeMember = memberRecord,
                    onSuccess = {
                        getTree(
                            treeId = treeId,
                            onSuccess = { tree -> dispatchToOwners(tree) },
                            onFailure = {
                                if (ownerId.isNotBlank()) dispatchToOwners(null) else onComplete(false)
                            }
                        )
                    },
                    onFailure = { onComplete(false) }
                )
            },
            onFailure = { onComplete(false) }
        )
    }

    private fun documentToNotificationRecord(doc: com.google.firebase.firestore.DocumentSnapshot): NotificationRecord? {
        val parsed = doc.toObject(NotificationRecord::class.java) ?: return null
        val isReadFlag = doc.getBoolean("isRead") ?: doc.getBoolean("read") ?: parsed.isRead
        val cleanTitle = com.example.btproject2.utils.NotificationHelper.sanitizeNotificationTitle(parsed.title)
        if (cleanTitle != parsed.title && doc.id.isNotBlank()) {
            doc.reference.update("title", cleanTitle)
        }
        return parsed.copy(id = doc.id, title = cleanTitle, isRead = isReadFlag)
    }

    fun getNotifications(
        treeId: String,
        userId: String,
        onSuccess: (List<NotificationRecord>) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        if (treeId.isEmpty()) {
            db.collection("notifications")
                .whereEqualTo("userId", userId)
                .get()
                .addOnSuccessListener { result ->
                    val list = result.mapNotNull { doc ->
                        documentToNotificationRecord(doc)
                    }.sortedByDescending { it.timestamp }
                    onSuccess(list)
                }
                .addOnFailureListener { onFailure(it) }
            return
        }

        db.collection("notifications")
            .whereEqualTo("treeId", treeId)
            .get()
            .addOnSuccessListener { treeResult ->
                val treeList = treeResult.mapNotNull { doc ->
                    documentToNotificationRecord(doc)
                }.filter { it.userId.isEmpty() || it.userId == userId }

                if (userId.isEmpty()) {
                    onSuccess(treeList.sortedByDescending { it.timestamp })
                    return@addOnSuccessListener
                }

                // Also fetch all user-directed notifications (including join requests, approvals, and account alerts)
                db.collection("notifications")
                    .whereEqualTo("userId", userId)
                    .get()
                    .addOnSuccessListener { userResult ->
                        val userList = userResult.mapNotNull { doc ->
                            documentToNotificationRecord(doc)
                        }
                        val combined = (treeList + userList).distinctBy { it.id }.sortedByDescending { it.timestamp }
                        onSuccess(combined)
                    }
                    .addOnFailureListener {
                        onSuccess(treeList.sortedByDescending { it.timestamp })
                    }
            }
            .addOnFailureListener { onFailure(it) }
    }

    fun listenToUserNotifications(
        userId: String,
        onChanged: (List<NotificationRecord>) -> Unit
    ): com.google.firebase.firestore.ListenerRegistration? {
        if (userId.isBlank()) return null
        return db.collection("notifications")
            .whereEqualTo("userId", userId)
            .addSnapshotListener { snap, err ->
                if (err != null || snap == null) return@addSnapshotListener
                val list = snap.documents.mapNotNull { doc ->
                    documentToNotificationRecord(doc)
                }.sortedByDescending { it.timestamp }
                onChanged(list)
            }
    }

    fun markNotificationAsRead(
        notificationId: String,
        onSuccess: () -> Unit = {},
        onFailure: (Exception) -> Unit = {}
    ) {
        if (notificationId.isBlank()) return
        db.collection("notifications").document(notificationId)
            .update(mapOf("isRead" to true, "read" to true))
            .addOnSuccessListener { onSuccess() }
            .addOnFailureListener { onFailure(it) }
    }

    fun getUnreadNotificationCount(
        treeId: String,
        userId: String,
        onSuccess: (Int) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        getNotifications(treeId, userId,
            onSuccess = { notifications ->
                val unreadCount = notifications.count { !it.isRead }
                onSuccess(unreadCount)
            },
            onFailure = { onFailure(it) }
        )
    }

    // ══════════════════════════════════════════════════════════════
    // ACTIVITY RECORDS (DFD Store D8 per Capstone Manuscript)
    // ══════════════════════════════════════════════════════════════

    fun logActivity(
        activity: ActivityRecord,
        onSuccess: (String) -> Unit = {},
        onFailure: (Exception) -> Unit = {}
    ) {
        val docRef = db.collection("activities").document()
        val record = activity.copy(id = docRef.id)
        docRef.set(record)
            .addOnSuccessListener { onSuccess(docRef.id) }
            .addOnFailureListener { onFailure(it) }
    }

    fun logActivity(
        treeId: String,
        userId: String,
        userName: String,
        type: String,
        description: String,
        targetId: String = "",
        targetName: String = "",
        onSuccess: (String) -> Unit = {},
        onFailure: (Exception) -> Unit = {}
    ) {
        val record = ActivityRecord(
            treeId = treeId,
            userId = userId,
            userName = userName,
            type = type,
            description = description,
            targetId = targetId,
            targetName = targetName,
            timestamp = System.currentTimeMillis()
        )
        logActivity(record, onSuccess, onFailure)
    }

    fun getRecentActivities(
        treeId: String,
        limit: Long = 10,
        onSuccess: (List<ActivityRecord>) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        // Query by treeId only and sort by timestamp client-side so Firestore never fails with FAILED_PRECONDITION
        db.collection("activities")
            .whereEqualTo("treeId", treeId)
            .get()
            .addOnSuccessListener { result ->
                val list = result.mapNotNull { doc ->
                    doc.toObject(ActivityRecord::class.java)?.copy(id = doc.id)
                }.sortedByDescending { it.timestamp }
                 .take(limit.toInt())
                onSuccess(list)
            }
            .addOnFailureListener { onFailure(it) }
    }

    /**
     * Executes atomic merge of duplicate member records (FR-08).
     * Updates keeperPerson, reparents affected children, deletes redundant record, updates spouse links,
     * and synchronizes inMemoryPersonsCache + CentralTreeSynchronizer.
     */
    fun mergePersons(
        treeId: String,
        mergedPerson: Person,
        deletedPersonId: String,
        affectedChildren: List<Person>,
        onSuccess: () -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        val batch = db.batch()

        // 1. Update the keeper person document (preserve cloud field-level encryption)
        val keeperRef = db.collection("persons").document(mergedPerson.id)
        batch.set(keeperRef, com.example.btproject2.utils.KinTraceCryptoEngine.encryptPersonForCloud(mergedPerson))

        // 2. Reparent all affected children
        for (child in affectedChildren) {
            val childRef = db.collection("persons").document(child.id)
            val updates = mutableMapOf<String, Any>()
            if (child.fatherId == deletedPersonId) {
                updates["fatherId"] = mergedPerson.id
            }
            if (child.motherId == deletedPersonId) {
                updates["motherId"] = mergedPerson.id
            }
            if (updates.isNotEmpty()) {
                batch.update(childRef, updates)
            }
        }

        // 3. Delete the redundant person document
        val deletedRef = db.collection("persons").document(deletedPersonId)
        batch.delete(deletedRef)

        // 4. If spouse was pointing to deletedPersonId, re-link to mergedPerson.id
        if (!mergedPerson.spouseId.isNullOrEmpty()) {
            val spouseRef = db.collection("persons").document(mergedPerson.spouseId!!)
            batch.update(spouseRef, "spouseId", mergedPerson.id)
        }

        batch.commit()
            .addOnSuccessListener {
                applyMergePersonsToCache(mergedPerson, deletedPersonId, affectedChildren)
                onSuccess()
            }
            .addOnFailureListener { onFailure(it) }
    }

    /**
     * Connects two disconnected branch members via marriage or parentage (FR-08).
     */
    fun connectBranchMembers(
        treeId: String,
        personAId: String,
        personBId: String,
        connectionType: String, // "SPOUSE", "PARENT_OF", "CHILD_OF"
        personAGender: String,
        personBGender: String,
        onSuccess: () -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        when (connectionType) {
            "SPOUSE" -> {
                updateSpouse(personAId, personBId, "Married", onSuccess = onSuccess, onFailure = onFailure)
            }
            "PARENT_OF" -> {
                setChildParent(childId = personBId, parentId = personAId, parentGender = personAGender, onSuccess = onSuccess, onFailure = onFailure)
            }
            "CHILD_OF" -> {
                setChildParent(childId = personAId, parentId = personBId, parentGender = personBGender, onSuccess = onSuccess, onFailure = onFailure)
            }
            else -> {
                onFailure(IllegalArgumentException("Unsupported connection type: $connectionType"))
            }
        }
    }

    data class BulkImportReport(
        val totalProcessed: Int,
        val savedPersonsCount: Int,
        val excludedSpouseCount: Int,
        val importErrorReports: List<String>,
        val auditReport: com.example.btproject2.service.FamilyRelationshipService.TreeAuditReport
    )

    /**
     * Authoritative bulk import of family records.
     * 1. Checks every spouse relationship before saving it.
     * 2. If a relationship is invalid, does NOT save it and includes it in an import error report with the reason.
     * 3. Validates the sanitized tree using FamilyRelationshipService.auditFamilyTree().
     * 4. Persists the clean records atomically.
     */
    fun importFamilyData(
        treeId: String,
        persons: List<Person>,
        onSuccess: (BulkImportReport) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        val treeMap = persons.associateBy { it.id }.toMutableMap()
        val importErrorReports = mutableListOf<String>()
        val invalidSpousePairs = mutableSetOf<String>()

        // 1. Check every spouse relationship before saving it
        for (person in persons) {
            val sId = person.spouseId?.trim()
            if (!sId.isNullOrEmpty()) {
                val pairKey = if (person.id < sId) "${person.id}__$sId" else "${sId}__${person.id}"
                if (pairKey in invalidSpousePairs) continue

                val spouseCandidate = treeMap[sId] ?: Person(id = sId)
                val sValidation = centralFamilyService.checkProposedRelationship(
                    type = ProposedRelationshipType.SPOUSE,
                    primaryPersonId = person.id,
                    secondaryPersonId = sId,
                    tree = treeMap
                )

                if (!sValidation.isAllowed) {
                    invalidSpousePairs.add(pairKey)
                    val errorMsg = com.example.btproject2.utils.SpouseValidationMessageHelper.formatErrorMessage(person, spouseCandidate, sValidation)
                    importErrorReports.add("Excluded invalid spouse connection for ${person.firstName} ${person.lastName} & ${spouseCandidate.firstName} ${spouseCandidate.lastName}:\n$errorMsg")
                }
            }
        }

        // 2. If a relationship is invalid, do NOT save it: strip the invalid spouse link
        val sanitizedPersons = persons.map { p ->
            val sId = p.spouseId?.trim()
            if (!sId.isNullOrEmpty()) {
                val pairKey = if (p.id < sId) "${p.id}__$sId" else "${sId}__${p.id}"
                if (pairKey in invalidSpousePairs) {
                    val cleanedRecs = p.marriageRecords.filterNot { rec ->
                        com.example.btproject2.engine.FamilyLinkValidator.isSameId(rec.spouseId, sId)
                    }
                    p.copy(
                        spouseId = null,
                        maritalStatus = if (p.maritalStatus.equals("Married", ignoreCase = true)) "Single" else p.maritalStatus,
                        marriageDate = if (p.formerSpouseIds.isEmpty()) "" else p.marriageDate,
                        marriageRecords = cleanedRecs
                    )
                } else p
            } else p
        }

        val sanitizedTreeMap = sanitizedPersons.associateBy { it.id }
        val auditReport = centralFamilyService.auditFamilyTree(sanitizedTreeMap)
        if (!auditReport.isValid) {
            val firstIssue = auditReport.criticalErrors.firstOrNull()?.description ?: "Illegal relationships detected."
            onFailure(IllegalArgumentException("Bulk import rejected: ${auditReport.criticalErrorCount} critical violations found. First issue: $firstIssue"))
            return
        }

        val now = System.currentTimeMillis()
        val finalImportedPersons = sanitizedPersons.map { p -> p.copy(treeId = treeId, updatedAt = now) }
        val writeOps = finalImportedPersons.map { p ->
            val ref = db.collection("persons").document(p.id)
            val encrypted = com.example.btproject2.utils.KinTraceCryptoEngine.encryptPersonForCloud(p)
            val op: (com.google.firebase.firestore.WriteBatch) -> Unit = { batch ->
                batch.set(ref, encrypted, SetOptions.merge())
            }
            op
        }
        commitBatchedWrites(
            writeActions = writeOps,
            chunkSize = 400,
            onSuccess = {
                val updatedCache = (inMemoryPersonsCache.orEmpty() + finalImportedPersons).distinctBy { it.id }
                setCachedPersons(updatedCache)
                val bulkReport = BulkImportReport(
                    totalProcessed = persons.size,
                    savedPersonsCount = finalImportedPersons.size,
                    excludedSpouseCount = invalidSpousePairs.size,
                    importErrorReports = importErrorReports,
                    auditReport = auditReport
                )
                onSuccess(bulkReport)
            },
            onFailure = { onFailure(it) }
        )
    }

    // =========================================================================
    // SYSTEM ADMIN PORTAL & MAINTENANCE ENGINE (FR-11)
    // =========================================================================

    fun publishSystemAnnouncement(
        announcement: SystemAnnouncement,
        onSuccess: () -> Unit = {},
        onFailure: (Exception) -> Unit = {}
    ) {
        db.collection("system_announcements")
            .document("active_broadcast")
            .set(announcement)
            .addOnSuccessListener { onSuccess() }
            .addOnFailureListener { onFailure(it) }
    }

    fun retractSystemAnnouncement(
        onSuccess: () -> Unit = {},
        onFailure: (Exception) -> Unit = {}
    ) {
        val retracted = SystemAnnouncement(
            id = "active_broadcast",
            isActive = false,
            title = "",
            message = ""
        )
        db.collection("system_announcements")
            .document("active_broadcast")
            .set(retracted)
            .addOnSuccessListener { onSuccess() }
            .addOnFailureListener { onFailure(it) }
    }

    fun listenToActiveSystemAnnouncement(
        onUpdate: (SystemAnnouncement?) -> Unit
    ): ListenerRegistration {
        return db.collection("system_announcements")
            .document("active_broadcast")
            .addSnapshotListener { snapshot, error ->
                if (error != null || snapshot == null || !snapshot.exists()) {
                    onUpdate(null)
                    return@addSnapshotListener
                }
                val parsed = snapshot.toObject(SystemAnnouncement::class.java)
                val activeFlag = snapshot.getBoolean("isActive") ?: snapshot.getBoolean("active") ?: parsed?.isActive ?: false
                val announcement = parsed?.copy(isActive = activeFlag)
                if (announcement != null && announcement.isActive) {
                    onUpdate(announcement)
                } else {
                    onUpdate(null)
                }
            }
    }

    fun logAdminAuditAction(
        log: AdminAuditLog,
        onSuccess: () -> Unit = {},
        onFailure: (Exception) -> Unit = {}
    ) {
        val docId = if (log.id.isNotBlank()) log.id else "AUDIT_${System.currentTimeMillis()}"
        val record = log.copy(id = docId)
        db.collection("admin_audit_logs")
            .document(docId)
            .set(record)
            .addOnSuccessListener { onSuccess() }
            .addOnFailureListener { onFailure(it) }
    }

    /**
     * Logs a strictly RA 10173 metadata-only user platform action to the Immutable Activity Trail.
     * Masks user email (e.g. ren***@gmail.com), signs with SHA-256, and NEVER stores private
     * family member names, birthdates, photos, or bloodline relationships.
     */
    fun logUserPlatformTrail(
        actionType: String,
        category: String,
        details: String,
        actorEmail: String? = null
    ) {
        val rawEmail = actorEmail?.takeIf { it.isNotBlank() }
            ?: FirebaseAuth.getInstance().currentUser?.email
        val masked = maskEmailForPrivacy(rawEmail)
        val now = System.currentTimeMillis()
        val payload = "$actionType|$category|$masked|$details|$now"
        val hash = computeSha256Short(payload)
        val docId = "USER_${now}_${(100..999).random()}"
        val record = AdminAuditLog(
            id = docId,
            adminEmail = masked,
            actionType = actionType,
            targetId = "metadata_only",
            details = details.replace("{user}", masked),
            checkHash = hash,
            timestamp = now,
            actorType = "USER",
            category = category
        )
        db.collection("admin_audit_logs").document(docId).set(record)
    }

    private fun maskEmailForPrivacy(email: String?): String {
        val clean = email?.trim().orEmpty()
        if (clean.isBlank() || !clean.contains("@")) return "user@kintrace.ph"
        val parts = clean.split("@", limit = 2)
        val local = parts[0]
        val domain = parts[1]
        val prefix = local.take(3.coerceAtMost(local.length))
        return "$prefix***@$domain"
    }

    private fun computeSha256Short(input: String): String {
        return try {
            val md = java.security.MessageDigest.getInstance("SHA-256")
            val hex = md.digest(input.toByteArray()).joinToString("") { "%02x".format(it) }
            "SHA256:${hex.take(10)}...${hex.takeLast(4)}"
        } catch (_: Exception) {
            "SHA256:${input.hashCode().toUInt().toString(16)}"
        }
    }

    fun fetchAdminAuditLogs(
        limit: Int? = null,
        onSuccess: (List<AdminAuditLog>) -> Unit,
        onFailure: (Exception) -> Unit = {}
    ) {
        db.collection("admin_audit_logs")
            .get()
            .addOnSuccessListener { snap ->
                val sorted = snap.documents.mapNotNull { doc ->
                    doc.toObject(AdminAuditLog::class.java)?.copy(id = doc.id)
                }.sortedByDescending { it.timestamp }
                val result = if (limit != null && limit > 0) sorted.take(limit) else sorted
                onSuccess(result)
            }
            .addOnFailureListener { onFailure(it) }
    }

    /**
     * Reads real historical user registration timestamps directly from Firestore `users` documents
     * (strictly raw `createdAt` / `tosAcceptedAt` fields — NEVER synthesizing "now" when absent).
     * Masks emails under RA 10173 and skips the Super Admin account.
     */
    fun fetchHistoricalUserRegistrationTrails(
        onSuccess: (List<AdminAuditLog>) -> Unit,
        onFailure: (Exception) -> Unit = {}
    ) {
        db.collection("users")
            .get()
            .addOnSuccessListener { snap ->
                val records = snap.documents.mapNotNull { doc ->
                    val rawEmail = doc.getString("email")?.trim().orEmpty()
                    if (rawEmail.isBlank() || rawEmail.equals("admin@kintrace.ph", ignoreCase = true)) {
                        return@mapNotNull null
                    }
                    val rawCreated = doc.getLong("createdAt")?.takeIf { it > 0L }
                    val rawTos = doc.getLong("tosAcceptedAt")?.takeIf { it > 0L }
                    val ts = rawCreated ?: rawTos ?: 0L
                    val masked = maskEmailForPrivacy(rawEmail)
                    val hash = computeSha256Short("HIST|${doc.id}|$masked|$ts")
                    AdminAuditLog(
                        id = "HIST_USER_${doc.id}",
                        adminEmail = masked,
                        actionType = "USER_REGISTERED",
                        targetId = com.example.btproject2.utils.AdminActivityLogFormatter.TARGET_PROFILE_HISTORY,
                        details = "Verified account created ($masked) — synced from Firestore user profile.",
                        checkHash = hash,
                        timestamp = ts,
                        actorType = "USER",
                        category = "ACCOUNTS"
                    )
                }.sortedByDescending { it.timestamp }
                onSuccess(records)
            }
            .addOnFailureListener { onFailure(it) }
    }

    /**
     * Subscribes in real time to the complete `admin_audit_logs` collection so newly recorded
     * user or administrator trails stream straight into Super Admin without dropping older logs.
     * Callers must detach the returned ListenerRegistration in onDestroy().
     */
    fun listenAdminAuditLogs(
        onUpdate: (List<AdminAuditLog>) -> Unit,
        onFailure: (Exception) -> Unit = {}
    ): ListenerRegistration {
        return db.collection("admin_audit_logs")
            .addSnapshotListener { snap, error ->
                if (error != null) {
                    onFailure(error)
                    return@addSnapshotListener
                }
                if (snap == null) return@addSnapshotListener
                val sorted = snap.documents.mapNotNull { doc ->
                    doc.toObject(AdminAuditLog::class.java)?.copy(id = doc.id)
                }.sortedByDescending { it.timestamp }
                onUpdate(sorted)
            }
    }

    fun measureFirestoreLatencyMs(
        onResult: (Long, Boolean) -> Unit
    ) {
        val startNs = System.nanoTime()
        db.collection("system_config").document("app_version")
            .get(Source.SERVER)
            .addOnSuccessListener {
                val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                onResult(elapsedMs, true)
            }
            .addOnFailureListener {
                val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                onResult(elapsedMs, false)
            }
    }

    data class PlatformTelemetry(
        val totalAccounts: Long = 0,
        val totalClans: Long = 0,
        val totalNodes: Long = 0,
        val isOnline: Boolean = true
    )

    fun fetchLivePlatformTelemetry(
        onResult: (PlatformTelemetry) -> Unit
    ) {
        val usersTask = db.collection("users").count().get(com.google.firebase.firestore.AggregateSource.SERVER)
        val treesTask = db.collection("trees").count().get(com.google.firebase.firestore.AggregateSource.SERVER)
        val personsTask = db.collection("persons").count().get(com.google.firebase.firestore.AggregateSource.SERVER)

        Tasks.whenAllComplete(usersTask, treesTask, personsTask).addOnCompleteListener {
            val accountsCount = if (usersTask.isSuccessful) usersTask.result?.count ?: 0L else 0L
            val clansCount = if (treesTask.isSuccessful) treesTask.result?.count ?: 0L else 0L
            val nodesCount = if (personsTask.isSuccessful) personsTask.result?.count ?: 0L else 0L
            val isOnline = usersTask.isSuccessful || treesTask.isSuccessful || personsTask.isSuccessful

            onResult(
                PlatformTelemetry(
                    totalAccounts = accountsCount,
                    totalClans = clansCount,
                    totalNodes = nodesCount,
                    isOnline = isOnline
                )
            )
        }
    }

    fun fetchLatestAppVersion(
        onSuccess: (com.example.btproject2.models.AppVersionConfig?) -> Unit,
        onFailure: (Exception) -> Unit = {}
    ) {
        db.collection("system_config")
            .document("app_version")
            .get()
            .addOnSuccessListener { doc ->
                if (doc != null && doc.exists()) {
                    val config = doc.toObject(com.example.btproject2.models.AppVersionConfig::class.java)
                    onSuccess(config)
                } else {
                    onSuccess(null)
                }
            }
            .addOnFailureListener { onFailure(it) }
    }

    fun publishAppVersion(
        config: com.example.btproject2.models.AppVersionConfig,
        onSuccess: () -> Unit = {},
        onFailure: (Exception) -> Unit = {}
    ) {
        db.collection("system_config")
            .document("app_version")
            .set(config)
            .addOnSuccessListener { onSuccess() }
            .addOnFailureListener { onFailure(it) }
    }

    // ══════════════════════════════════════════════════════════════
    // SOFT-DELETE RECOVERY CONSOLE & OPS GOVERNANCE (Global)
    // ══════════════════════════════════════════════════════════════

    fun getArchivedDeletedMembers(
        onSuccess: (List<ArchivedMemberRecord>) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        db.collection("archived_deleted_members")
            .get()
            .addOnSuccessListener { snapshot ->
                if (snapshot.isEmpty) {
                    onSuccess(emptyList())
                } else {
                    val unRestored = snapshot.documents.mapNotNull { doc ->
                        val record = doc.toObject(ArchivedMemberRecord::class.java)?.copy(id = doc.id)
                        val docRestored = doc.getBoolean("isRestored") == true || doc.getBoolean("restored") == true || record?.isRestored == true
                        val reqFlag = doc.getBoolean("restorationRequested") == true || record?.restorationRequested == true
                        if (record != null && !docRestored) {
                            record.copy(restorationRequested = reqFlag)
                        } else null
                    }.sortedWith(
                        compareByDescending<ArchivedMemberRecord> { it.restorationRequested }
                            .thenByDescending { it.requestedAt }
                            .thenByDescending { it.deletedAt }
                    )
                    onSuccess(unRestored)
                }
            }
            .addOnFailureListener { onFailure(it) }
    }

    /**
     * Fetches recently deleted (unrestored) members belonging to a specific family tree
     * so Tree Owners and authorized Editors can self-restore accidental deletes directly
     * without sending restoration requests to Super Admin.
     */
    fun getArchivedDeletedMembersForTree(
        treeId: String,
        onSuccess: (List<ArchivedMemberRecord>) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        val cleanTreeId = treeId.trim()
        if (cleanTreeId.isBlank()) {
            onSuccess(emptyList())
            return
        }
        db.collection("archived_deleted_members")
            .whereEqualTo("treeId", cleanTreeId)
            .get()
            .addOnSuccessListener { snapshot ->
                if (snapshot.isEmpty) {
                    onSuccess(emptyList())
                } else {
                    val unRestored = snapshot.documents.mapNotNull { doc ->
                        val record = doc.toObject(ArchivedMemberRecord::class.java)?.copy(id = doc.id)
                        val docRestored = doc.getBoolean("isRestored") == true ||
                            doc.getBoolean("restored") == true ||
                            record?.isRestored == true
                        if (record != null && !docRestored) record else null
                    }.sortedByDescending { it.deletedAt }
                    onSuccess(unRestored)
                }
            }
            .addOnFailureListener { onFailure(it) }
    }

    fun requestMemberRestoration(
        recordId: String,
        onSuccess: () -> Unit = {},
        onFailure: (Exception) -> Unit = {}
    ) {
        if (recordId.isBlank()) {
            onFailure(IllegalArgumentException("Record ID cannot be empty"))
            return
        }

        val currentUser = FirebaseAuth.getInstance().currentUser
        val updates = mapOf(
            "restorationRequested" to true,
            "requestedBy" to (currentUser?.email ?: "user"),
            "requestedByName" to (currentUser?.displayName ?: currentUser?.email ?: "Family Member"),
            "requestedAt" to System.currentTimeMillis()
        )

        db.collection("archived_deleted_members")
            .document(recordId)
            .set(updates, SetOptions.merge())
            .addOnSuccessListener {
                onSuccess()
            }
            .addOnFailureListener { err ->
                onFailure(err)
            }
    }

    fun getArchivedMember(
        recordId: String,
        onSuccess: (ArchivedMemberRecord?) -> Unit,
        onFailure: (Exception) -> Unit = {}
    ) {
        if (recordId.isBlank()) {
            onSuccess(null)
            return
        }

        db.collection("archived_deleted_members").document(recordId).get()
            .addOnSuccessListener { doc ->
                if (doc != null && doc.exists()) {
                    val record = doc.toObject(ArchivedMemberRecord::class.java)?.copy(id = doc.id)
                    val reqFlag = doc.getBoolean("restorationRequested") == true || record?.restorationRequested == true
                    onSuccess(record?.copy(restorationRequested = reqFlag))
                } else {
                    onSuccess(null)
                }
            }
            .addOnFailureListener { onFailure(it) }
    }

    fun restoreArchivedMember(
        recordId: String,
        onSuccess: (Person) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        if (recordId.isBlank()) {
            onFailure(IllegalArgumentException("Record ID cannot be empty"))
            return
        }

        db.collection("archived_deleted_members").document(recordId).get()
            .addOnSuccessListener { doc ->
                val archive = doc.toObject(ArchivedMemberRecord::class.java)
                if (archive == null) {
                    onFailure(IllegalStateException("Archived record not found"))
                    return@addOnSuccessListener
                }

                val archiveTreeId = archive.treeId.ifBlank { archive.person.treeId }.trim()
                val restoredPersonId = archive.id.ifBlank { archive.person.id }.trim()
                val rawFormerSpouses = archive.originalFormerSpouseIds
                    .ifEmpty { archive.person.formerSpouseIds }
                    .mapNotNull { it.trim().ifEmpty { null } }
                    .distinct()

                val relatedIdsToVerify = linkedSetOf<String>()
                archive.originalFatherId?.trim()?.takeIf { it.isNotEmpty() && !com.example.btproject2.engine.FamilyLinkValidator.isSameId(it, restoredPersonId) }?.let { relatedIdsToVerify.add(it) }
                archive.originalMotherId?.trim()?.takeIf { it.isNotEmpty() && !com.example.btproject2.engine.FamilyLinkValidator.isSameId(it, restoredPersonId) }?.let { relatedIdsToVerify.add(it) }
                archive.originalAdoptiveFatherId?.trim()?.takeIf { it.isNotEmpty() && !com.example.btproject2.engine.FamilyLinkValidator.isSameId(it, restoredPersonId) }?.let { relatedIdsToVerify.add(it) }
                archive.originalAdoptiveMotherId?.trim()?.takeIf { it.isNotEmpty() && !com.example.btproject2.engine.FamilyLinkValidator.isSameId(it, restoredPersonId) }?.let { relatedIdsToVerify.add(it) }
                archive.originalSpouseId?.trim()?.takeIf { it.isNotEmpty() && !com.example.btproject2.engine.FamilyLinkValidator.isSameId(it, restoredPersonId) }?.let { relatedIdsToVerify.add(it) }
                archive.formerFatherChildIds.mapNotNull { it.trim().ifEmpty { null } }.filterNot { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it, restoredPersonId) }.forEach { relatedIdsToVerify.add(it) }
                archive.formerMotherChildIds.mapNotNull { it.trim().ifEmpty { null } }.filterNot { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it, restoredPersonId) }.forEach { relatedIdsToVerify.add(it) }
                archive.formerAdoptiveFatherChildIds.mapNotNull { it.trim().ifEmpty { null } }.filterNot { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it, restoredPersonId) }.forEach { relatedIdsToVerify.add(it) }
                archive.formerAdoptiveMotherChildIds.mapNotNull { it.trim().ifEmpty { null } }.filterNot { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it, restoredPersonId) }.forEach { relatedIdsToVerify.add(it) }
                rawFormerSpouses.filterNot { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it, restoredPersonId) }.forEach { relatedIdsToVerify.add(it) }

                val liveRelatives = java.util.Collections.synchronizedMap(mutableMapOf<String, Person>())
                val fetchTasks = relatedIdsToVerify.map { relId ->
                    db.collection("persons").document(relId).get().continueWith { task ->
                        if (task.isSuccessful && task.result != null && task.result!!.exists()) {
                            documentToPerson(task.result!!)?.let { parsed ->
                                if (isSameTreeOrUnscoped(archiveTreeId, parsed.treeId)) {
                                    liveRelatives[parsed.id] = parsed
                                }
                            }
                        }
                    }
                }

                val executeRestoreWrites: () -> Unit = {
                    fun findLiveRelative(id: String?): Person? {
                        val clean = id?.trim()?.takeIf { it.isNotEmpty() } ?: return null
                        return liveRelatives.values.find { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.id, clean) }
                    }

                    val validFatherId = findLiveRelative(archive.originalFatherId)?.id
                    val validMotherId = findLiveRelative(archive.originalMotherId)?.id
                    val validAdoptiveFatherId = findLiveRelative(archive.originalAdoptiveFatherId)?.id
                        ?.takeIf { !com.example.btproject2.engine.FamilyLinkValidator.isSameId(it, validFatherId) && !com.example.btproject2.engine.FamilyLinkValidator.isSameId(it, validMotherId) }
                    val validAdoptiveMotherId = findLiveRelative(archive.originalAdoptiveMotherId)?.id
                        ?.takeIf { !com.example.btproject2.engine.FamilyLinkValidator.isSameId(it, validFatherId) && !com.example.btproject2.engine.FamilyLinkValidator.isSameId(it, validMotherId) && !com.example.btproject2.engine.FamilyLinkValidator.isSameId(it, validAdoptiveFatherId) }
                    val liveSpouse = findLiveRelative(archive.originalSpouseId)

                    val spouseAlreadyRemarried = liveSpouse != null &&
                        !liveSpouse.spouseId.isNullOrBlank() &&
                        !com.example.btproject2.engine.FamilyLinkValidator.isSameId(liveSpouse.spouseId, restoredPersonId)

                    val validActiveSpouseId = if (liveSpouse != null && !spouseAlreadyRemarried) liveSpouse.id else null
                    val validFormerSpouses = rawFormerSpouses
                        .mapNotNull { findLiveRelative(it)?.id }
                        .let { list ->
                            if (spouseAlreadyRemarried && liveSpouse != null) list + liveSpouse.id else list
                        }
                        .filterNot { id ->
                            com.example.btproject2.engine.FamilyLinkValidator.isSameId(id, restoredPersonId) ||
                                (validActiveSpouseId != null && com.example.btproject2.engine.FamilyLinkValidator.isSameId(id, validActiveSpouseId))
                        }
                        .distinct()

                    val validFatherChildren = archive.formerFatherChildIds
                        .mapNotNull { findLiveRelative(it) }
                        .filter { it.fatherId.isNullOrBlank() }
                        .map { it.id }
                    val validMotherChildren = archive.formerMotherChildIds
                        .mapNotNull { findLiveRelative(it) }
                        .filter { it.motherId.isNullOrBlank() }
                        .map { it.id }
                    val validAdoptFatherChildren = archive.formerAdoptiveFatherChildIds
                        .mapNotNull { findLiveRelative(it) }
                        .filter { it.adoptiveFatherId.isNullOrBlank() && !com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.fatherId, restoredPersonId) }
                        .map { it.id }
                    val validAdoptMotherChildren = archive.formerAdoptiveMotherChildIds
                        .mapNotNull { findLiveRelative(it) }
                        .filter { it.adoptiveMotherId.isNullOrBlank() && !com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.motherId, restoredPersonId) }
                        .map { it.id }

                    val restoredTimestamp = System.currentTimeMillis()
                    val personToRestore = archive.person.copy(
                        id = restoredPersonId,
                        treeId = archiveTreeId,
                        fatherId = validFatherId,
                        motherId = validMotherId,
                        adoptiveFatherId = validAdoptiveFatherId,
                        adoptiveMotherId = validAdoptiveMotherId,
                        spouseId = validActiveSpouseId,
                        formerSpouseIds = validFormerSpouses,
                        maritalStatus = if (validActiveSpouseId != null) {
                            if (liveSpouse != null && !liveSpouse.isLiving && archive.person.isLiving) "Widowed" else "Married"
                        } else if (spouseAlreadyRemarried || liveSpouse == null) {
                            if (archive.person.maritalStatus.equals("Married", ignoreCase = true)) "Single" else archive.person.maritalStatus
                        } else {
                            archive.person.maritalStatus
                        },
                        updatedAt = restoredTimestamp
                    )
                    val encryptedForCloud = com.example.btproject2.utils.KinTraceCryptoEngine.encryptPersonForCloud(personToRestore)

                    val writeOps = mutableListOf<(com.google.firebase.firestore.WriteBatch) -> Unit>()
                    // 1. Put back into active persons collection (encrypted)
                    writeOps.add { b ->
                        b.set(db.collection("persons").document(personToRestore.id), encryptedForCloud)
                    }

                    // 2. Restore former children's fatherId / motherId / adoptive links only when the child still exists and slot is empty
                    validFatherChildren.forEach { childId ->
                        writeOps.add { b ->
                            b.set(
                                db.collection("persons").document(childId),
                                mapOf("fatherId" to personToRestore.id, "updatedAt" to restoredTimestamp),
                                SetOptions.merge()
                            )
                        }
                    }
                    validMotherChildren.forEach { childId ->
                        writeOps.add { b ->
                            b.set(
                                db.collection("persons").document(childId),
                                mapOf("motherId" to personToRestore.id, "updatedAt" to restoredTimestamp),
                                SetOptions.merge()
                            )
                        }
                    }
                    validAdoptFatherChildren.forEach { childId ->
                        writeOps.add { b ->
                            b.set(
                                db.collection("persons").document(childId),
                                mapOf("adoptiveFatherId" to personToRestore.id, "updatedAt" to restoredTimestamp),
                                SetOptions.merge()
                            )
                        }
                    }
                    validAdoptMotherChildren.forEach { childId ->
                        writeOps.add { b ->
                            b.set(
                                db.collection("persons").document(childId),
                                mapOf("adoptiveMotherId" to personToRestore.id, "updatedAt" to restoredTimestamp),
                                SetOptions.merge()
                            )
                        }
                    }

                    // 3. Restore spouse's reciprocal spouseId or formerSpouseIds safely without bigamy
                    if (liveSpouse != null) {
                        if (spouseAlreadyRemarried) {
                            writeOps.add { b ->
                                b.update(
                                    db.collection("persons").document(liveSpouse.id),
                                    mapOf(
                                        "formerSpouseIds" to com.google.firebase.firestore.FieldValue.arrayUnion(personToRestore.id),
                                        "updatedAt" to restoredTimestamp
                                    )
                                )
                            }
                        } else {
                            writeOps.add { b ->
                                b.set(
                                    db.collection("persons").document(liveSpouse.id),
                                    mapOf(
                                        "spouseId" to personToRestore.id,
                                        "maritalStatus" to if (!personToRestore.isLiving && liveSpouse.isLiving) "Widowed" else "Married",
                                        "updatedAt" to restoredTimestamp
                                    ),
                                    SetOptions.merge()
                                )
                            }
                        }
                    }
                    validFormerSpouses.forEach { fSpId ->
                        writeOps.add { b ->
                            b.update(
                                db.collection("persons").document(fSpId),
                                mapOf(
                                    "formerSpouseIds" to com.google.firebase.firestore.FieldValue.arrayUnion(personToRestore.id),
                                    "updatedAt" to restoredTimestamp
                                )
                            )
                        }
                    }

                    // 4. Mark restored in archive
                    val currentAdmin = FirebaseAuth.getInstance().currentUser
                    val restoredByAdmin = currentAdmin?.displayName?.takeIf { it.isNotBlank() }
                        ?: currentAdmin?.email
                        ?: "Admin"
                    writeOps.add { b ->
                        b.update(
                            db.collection("archived_deleted_members").document(recordId),
                            mapOf<String, Any>(
                                "isRestored" to true,
                                "restored" to true,
                                "restorationRequested" to false,
                                "restoredAt" to restoredTimestamp,
                                "restoredBy" to restoredByAdmin
                            )
                        )
                    }

                    val filteredArchive = archive.copy(
                        id = restoredPersonId,
                        treeId = archiveTreeId,
                        person = personToRestore,
                        originalFatherId = validFatherId,
                        originalMotherId = validMotherId,
                        originalSpouseId = validActiveSpouseId,
                        originalFormerSpouseIds = validFormerSpouses,
                        formerFatherChildIds = validFatherChildren,
                        formerMotherChildIds = validMotherChildren
                    )

                    commitBatchedWrites(
                        writeActions = writeOps,
                        chunkSize = 400,
                        onSuccess = {
                            val restored = applyRestoreArchivedMemberToCache(filteredArchive)
                            if (archiveTreeId.isNotBlank()) {
                                getCachedPersons(archiveTreeId)?.size?.let { count ->
                                    reconcileTreeMemberCount(archiveTreeId, count)
                                }
                            }
                            CentralTreeSynchronizer.getInstance().notifyMemberAdded(
                                newPerson = restored,
                                sourceScreen = "MemberSelfRestore"
                            )
                            logUserPlatformTrail(
                                actionType = "MEMBER_SELF_RESTORED",
                                category = "MEMBERS",
                                details = "User {user} self-restored 1 deleted member record."
                            )
                            val currentUser = FirebaseAuth.getInstance().currentUser
                            val activity = ActivityRecord(
                                id = java.util.UUID.randomUUID().toString(),
                                treeId = restored.treeId,
                                userId = currentUser?.uid.orEmpty(),
                                userName = currentUser?.displayName ?: currentUser?.email ?: "Admin",
                                type = "MEMBER_RESTORED",
                                description = "Restored ${restored.firstName} ${restored.lastName} to ${archive.treeName} via Ops & Recovery Console.",
                                targetId = restored.id,
                                targetName = "${restored.firstName} ${restored.lastName}".trim(),
                                timestamp = restoredTimestamp
                            )
                            logActivity(activity, onSuccess = {}, onFailure = {})
                            onSuccess(restored)
                        },
                        onFailure = { onFailure(it) }
                    )
                }

                if (fetchTasks.isEmpty()) {
                    executeRestoreWrites()
                } else {
                    Tasks.whenAllComplete(fetchTasks).addOnCompleteListener {
                        executeRestoreWrites()
                    }
                }
            }
            .addOnFailureListener { onFailure(it) }
    }

    fun getRestoredMembersHistory(
        onSuccess: (List<ArchivedMemberRecord>) -> Unit,
        onFailure: (Exception) -> Unit = {}
    ) {
        db.collection("archived_deleted_members")
            .get()
            .addOnSuccessListener { snapshot ->
                if (snapshot.isEmpty) {
                    onSuccess(emptyList())
                } else {
                    val restoredList = snapshot.documents.mapNotNull { doc ->
                        val record = doc.toObject(ArchivedMemberRecord::class.java)?.copy(id = doc.id)
                        val docRestored = doc.getBoolean("isRestored") == true || doc.getBoolean("restored") == true || record?.isRestored == true
                        val restoredTime = doc.getLong("restoredAt") ?: record?.restoredAt ?: 0L
                        val restoredByStr = doc.getString("restoredBy") ?: record?.restoredBy.orEmpty()
                        if (record != null && docRestored) {
                            record.copy(
                                isRestored = true,
                                restoredAt = if (restoredTime > 0L) restoredTime else record.deletedAt,
                                restoredBy = restoredByStr.ifBlank { "System Admin" }
                            )
                        } else null
                    }.sortedByDescending { it.restoredAt }
                    onSuccess(restoredList)
                }
            }
            .addOnFailureListener { onFailure(it) }
    }

    fun purgeArchivedMember(
        recordId: String,
        onSuccess: () -> Unit = {},
        onFailure: (Exception) -> Unit = {}
    ) {
        if (recordId.isBlank()) {
            onFailure(IllegalArgumentException("Record ID cannot be empty"))
            return
        }
        db.collection("archived_deleted_members")
            .document(recordId)
            .delete()
            .addOnSuccessListener { onSuccess() }
            .addOnFailureListener { onFailure(it) }
    }

    // ══════════════════════════════════════════════════════════════
    // MERGE COLLISION ESCALATION DESK (Global)
    // ══════════════════════════════════════════════════════════════

    fun saveMergeCollision(
        collision: MergeCollisionRecord,
        onSuccess: (String) -> Unit = {},
        onFailure: (Exception) -> Unit = {}
    ) {
        val docId = collision.id.ifBlank { MergeCollisionRecord.buildDeterministicDocId(collision) }
        val docRef = db.collection("merge_collisions").document(docId)

        docRef.get()
            .addOnSuccessListener { existingSnap ->
                val existing = existingSnap.toObject(MergeCollisionRecord::class.java)
                val nextCount = if (existingSnap.exists() && existing != null) {
                    existing.occurrenceCount.coerceAtLeast(1) + 1
                } else {
                    collision.occurrenceCount.coerceAtLeast(1)
                }
                val record = collision.copy(
                    id = docId,
                    status = MergeCollisionRecord.STATUS_OPEN,
                    resolvedAt = 0L,
                    resolvedBy = "",
                    createdAt = System.currentTimeMillis(),
                    occurrenceCount = nextCount
                )

                docRef.set(record)
                    .addOnSuccessListener {
                        val currentUser = FirebaseAuth.getInstance().currentUser
                        val activity = ActivityRecord(
                            id = java.util.UUID.randomUUID().toString(),
                            treeId = record.sourceTree1Id,
                            userId = currentUser?.uid.orEmpty(),
                            userName = currentUser?.displayName ?: currentUser?.email ?: "Tree Owner",
                            type = "MERGE_COLLISION_BLOCKED",
                            description = "Merge Collision Blocked: ${record.conflictSummary}. Escalated to System Admin Citadel.",
                            targetId = record.id,
                            targetName = "Escalation #${record.id.takeLast(4)}",
                            timestamp = System.currentTimeMillis()
                        )
                        logActivity(activity, onSuccess = {}, onFailure = {})
                        onSuccess(record.id)
                    }
                    .addOnFailureListener { onFailure(it) }
            }
            .addOnFailureListener {
                // Fallback direct write with deterministic ID if read fails
                val record = collision.copy(id = docId, occurrenceCount = collision.occurrenceCount.coerceAtLeast(1))
                docRef.set(record)
                    .addOnSuccessListener { onSuccess(record.id) }
                    .addOnFailureListener { err -> onFailure(err) }
            }
    }

    fun getOpenMergeCollisions(
        onSuccess: (List<MergeCollisionRecord>) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        getAllMergeCollisions(
            onSuccess = { openList, _ -> onSuccess(openList) },
            onFailure = onFailure
        )
    }

    fun getAllMergeCollisions(
        onSuccess: (openList: List<MergeCollisionRecord>, resolvedList: List<MergeCollisionRecord>) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        db.collection("merge_collisions")
            .get()
            .addOnSuccessListener { snapshot ->
                if (snapshot.isEmpty) {
                    onSuccess(emptyList(), emptyList())
                } else {
                    val allRecords = snapshot.documents.mapNotNull { doc ->
                        doc.toObject(MergeCollisionRecord::class.java)?.copy(id = doc.id)
                    }
                    val openList = allRecords
                        .filter { it.status != MergeCollisionRecord.STATUS_RESOLVED }
                        .sortedByDescending { it.createdAt }
                    val resolvedList = allRecords
                        .filter { it.status == MergeCollisionRecord.STATUS_RESOLVED }
                        .sortedByDescending { if (it.resolvedAt > 0L) it.resolvedAt else it.createdAt }
                    onSuccess(openList, resolvedList)
                }
            }
            .addOnFailureListener { onFailure(it) }
    }

    fun resolveMergeCollision(
        collisionId: String,
        resolutionNote: String,
        resolvedBy: String,
        onSuccess: () -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        resolveMergeCollisionsBatch(
            collisionIds = listOf(collisionId),
            resolutionNote = resolutionNote,
            resolvedBy = resolvedBy,
            onSuccess = onSuccess,
            onFailure = onFailure
        )
    }

    fun resolveMergeCollisionsBatch(
        collisionIds: List<String>,
        resolutionNote: String,
        resolvedBy: String,
        onSuccess: () -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        val distinctIds = collisionIds.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        if (distinctIds.isEmpty()) {
            onSuccess()
            return
        }
        val now = System.currentTimeMillis()
        val payload = mapOf(
            "status" to MergeCollisionRecord.STATUS_RESOLVED,
            "resolvedAt" to now,
            "resolvedBy" to resolvedBy,
            "suggestedResolution" to resolutionNote
        )
        val chunks = distinctIds.chunked(450)
        fun commitChunk(index: Int) {
            if (index >= chunks.size) {
                onSuccess()
                return
            }
            val batch = db.batch()
            for (id in chunks[index]) {
                val docRef = db.collection("merge_collisions").document(id)
                batch.set(docRef, payload, com.google.firebase.firestore.SetOptions.merge())
            }
            batch.commit()
                .addOnSuccessListener { commitChunk(index + 1) }
                .addOnFailureListener { onFailure(it) }
        }
        commitChunk(0)
    }

    // ══════════════════════════════════════════════════════════════
    // ADMIN CITADEL REAL GOVERNANCE OPERATIONS (Global)
    // ══════════════════════════════════════════════════════════════

    /**
     * Queries Firestore for family trees that have 0 member records in `persons`
     * and deletes those unpopulated ghost trees from `trees`.
     */
    fun pruneDormantTrees(
        onSuccess: (Int, List<String>) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        db.collection("trees").get()
            .addOnSuccessListener { treeSnap ->
                db.collection("persons").get()
                    .addOnSuccessListener { personSnap ->
                        val populatedTreeIds = personSnap.documents.mapNotNull {
                            it.getString("treeId")?.trim()
                        }.filter { it.isNotEmpty() }.toSet()

                        val dormantDocs = treeSnap.documents.filter { doc ->
                            val tId = doc.id.trim()
                            tId.isNotEmpty() && !populatedTreeIds.contains(tId)
                        }

                        if (dormantDocs.isEmpty()) {
                            onSuccess(0, emptyList())
                            return@addOnSuccessListener
                        }

                        val prunedNames = dormantDocs.map { doc ->
                            doc.getString("name")?.takeIf { it.isNotBlank() } ?: doc.id
                        }
                        val writeOps = dormantDocs.map { doc ->
                            val op: (com.google.firebase.firestore.WriteBatch) -> Unit = { batch ->
                                batch.delete(doc.reference)
                            }
                            op
                        }
                        commitBatchedWrites(
                            writeActions = writeOps,
                            chunkSize = 400,
                            onSuccess = { onSuccess(dormantDocs.size, prunedNames) },
                            onFailure = { onFailure(it) }
                        )
                    }
                    .addOnFailureListener { onFailure(it) }
            }
            .addOnFailureListener { onFailure(it) }
    }

    data class TreeQuotaStatus(
        val tree: FamilyTree,
        val liveMemberCount: Int,
        val resolvedOwnerDisplay: String = "",
        val ownerEmail: String = resolvedOwnerDisplay.ifBlank { tree.ownerEmail }
    ) {
        val effectiveQuota: Int
            get() = tree.effectiveQuota

        val quota: Int
            get() = tree.effectiveQuota

        val nextQuota: Int
            get() = tree.nextExpandedQuota()

        val isCapped: Boolean
            get() = tree.isCapped(liveMemberCount)

        val isNearCap: Boolean
            get() = tree.isNearCap(liveMemberCount)

        val isExpandedTier: Boolean
            get() = effectiveQuota > FamilyTree.DEFAULT_FREEMIUM_QUOTA

        val badgeLabel: String
            get() = when {
                isCapped -> "🛑 $liveMemberCount/$quota Capped"
                tree.quotaExpansionRequested -> "🔔 $liveMemberCount/$quota Requested"
                isNearCap -> "⚠️ $liveMemberCount/$quota Near Cap"
                else -> "✅ $liveMemberCount/$quota Active"
            }

        val metaSummary: String
            get() {
                val ownerLabel = resolvedOwnerDisplay.ifBlank {
                    ownerEmail.ifBlank { tree.ownerName.ifBlank { "Clan Owner" } }
                }
                val tierNum = if (nextQuota <= 200) 2 else 3
                val actionLabel = when {
                    isCapped || tree.quotaExpansionRequested -> "Request: Tier $tierNum ($nextQuota Members)"
                    isNearCap -> "Approaching cap limit (Tier $tierNum → $nextQuota)"
                    else -> "Active Tier Capacity ($quota Members)"
                }
                return "Owner: $ownerLabel • $actionLabel"
            }
    }

    /**
     * Submits a live Clan Expansion request for [treeId] so it surfaces immediately
     * in the System Admin Citadel Quota & Passes queue for any user/tree.
     */
    fun requestTreeQuotaExpansion(
        treeId: String,
        requesterEmail: String = "",
        onSuccess: () -> Unit = {},
        onFailure: (Exception) -> Unit = {}
    ) {
        if (treeId.isBlank()) {
            onFailure(IllegalArgumentException("Tree ID cannot be blank"))
            return
        }
        val currentUser = FirebaseAuth.getInstance().currentUser
        val emailToSave = requesterEmail.ifBlank { currentUser?.email.orEmpty() }
        val updates = mutableMapOf<String, Any>(
            "quotaExpansionRequested" to true,
            "quotaRequestedAt" to System.currentTimeMillis()
        )
        if (emailToSave.isNotBlank()) {
            updates["ownerEmail"] = emailToSave
        }
        db.collection("trees").document(treeId)
            .set(updates, com.google.firebase.firestore.SetOptions.merge())
            .addOnSuccessListener {
                val activity = ActivityRecord(
                    id = java.util.UUID.randomUUID().toString(),
                    treeId = treeId,
                    userId = currentUser?.uid.orEmpty(),
                    userName = currentUser?.displayName ?: emailToSave.ifBlank { "Clan Owner" },
                    type = "QUOTA_EXPANSION_REQUESTED",
                    description = "Requested Clan Capacity Expansion (+${FamilyTree.EXPANSION_STEP} member cap) for Admin Citadel review.",
                    targetId = treeId,
                    targetName = "Tier Expansion (+${FamilyTree.EXPANSION_STEP})",
                    timestamp = System.currentTimeMillis()
                )
                logActivity(activity, onSuccess = {}, onFailure = {})
                onSuccess()
            }
            .addOnFailureListener { onFailure(it) }
    }

    /**
     * Dynamically queries all registered clan trees, live member counts in `persons`,
     * and owner profiles in `users` to populate the Admin Citadel Freemium Quota Queue
     * with zero hardcoded accounts or tree IDs.
     */
    fun fetchQuotaQueueTrees(
        includeAllForInspection: Boolean = false,
        onSuccess: (List<TreeQuotaStatus>) -> Unit,
        onFailure: (Exception) -> Unit = {}
    ) {
        val treesTask = db.collection("trees").get()
        val personsTask = db.collection("persons").get()
        val usersTask = db.collection("users").get()

        Tasks.whenAllComplete(treesTask, personsTask, usersTask).addOnCompleteListener {
            if (!treesTask.isSuccessful) {
                val err = treesTask.exception ?: IllegalStateException("Failed to query trees")
                onFailure(err)
                return@addOnCompleteListener
            }

            val treeDocs = treesTask.result?.documents.orEmpty()
            val personDocs = if (personsTask.isSuccessful) personsTask.result?.documents.orEmpty() else emptyList()
            val userDocs = if (usersTask.isSuccessful) usersTask.result?.documents.orEmpty() else emptyList()

            // Count live members per treeId
            val memberCountByTree = mutableMapOf<String, Int>()
            personDocs.forEach { pDoc ->
                val tId = pDoc.getString("treeId")?.trim().orEmpty()
                if (tId.isNotEmpty()) {
                    memberCountByTree[tId] = (memberCountByTree[tId] ?: 0) + 1
                }
            }

            // Map userId -> email / displayName
            val userEmailByUid = mutableMapOf<String, String>()
            userDocs.forEach { uDoc ->
                val email = uDoc.getString("email")?.trim().orEmpty()
                val name = uDoc.getString("displayName")?.trim()
                    ?: uDoc.getString("fullName")?.trim()
                    ?: uDoc.getString("name")?.trim()
                    .orEmpty()
                val label = when {
                    email.isNotEmpty() && name.isNotEmpty() -> "$email ($name)"
                    email.isNotEmpty() -> email
                    name.isNotEmpty() -> name
                    else -> ""
                }
                if (label.isNotEmpty()) {
                    userEmailByUid[uDoc.id] = label
                }
            }

            val allStatuses = treeDocs.mapNotNull { doc ->
                val tree = documentToFamilyTree(doc) ?: return@mapNotNull null
                val liveCount = memberCountByTree[tree.id] ?: tree.memberCount.coerceAtLeast(0)
                val ownerDisplay = when {
                    tree.ownerEmail.isNotBlank() && tree.ownerName.isNotBlank() && !tree.ownerName.equals("Owner", true) ->
                        "${tree.ownerEmail} (${tree.ownerName})"
                    tree.ownerEmail.isNotBlank() -> tree.ownerEmail
                    userEmailByUid[tree.ownerId] != null -> userEmailByUid[tree.ownerId]!!
                    tree.ownerName.isNotBlank() -> tree.ownerName
                    else -> "Clan Owner"
                }
                TreeQuotaStatus(
                    tree = tree,
                    liveMemberCount = liveCount,
                    resolvedOwnerDisplay = ownerDisplay
                )
            }

            // Include any tree that:
            // 1. Explicitly requested an expansion, OR
            // 2. Reached or exceeded its quota (Capped), OR
            // 3. Is approaching its quota (>= 85%), OR
            // 4. Was previously expanded / approved (isExpandedTier or quotaApprovedAt > 0), OR
            // 5. Has >= 50 members
            val filtered = allStatuses.filter { status ->
                status.tree.quotaExpansionRequested ||
                    status.isCapped ||
                    status.isNearCap ||
                    status.isExpandedTier ||
                    status.tree.quotaApprovedAt > 0L ||
                    status.liveMemberCount >= FamilyTree.DEFAULT_FREEMIUM_QUOTA
            }.sortedWith(
                compareByDescending<TreeQuotaStatus> { it.isCapped }
                    .thenByDescending { it.tree.quotaExpansionRequested }
                    .thenByDescending { it.liveMemberCount }
            )

            // Fallback: if no tree has reached 43+ members yet, surface the top 3 largest real trees in Firestore
            // so the Admin can proactively inspect and expand any real user's clan tree.
            val finalQueue = if (filtered.isNotEmpty()) {
                filtered
            } else {
                allStatuses.sortedByDescending { it.liveMemberCount }.take(3)
            }

            onSuccess(finalQueue)
        }
    }

    /**
     * Persists an expanded member quota cap for a specific clan tree in Firestore
     * and clears any pending expansion request flag, recording approval timestamp and admin identity.
     */
    fun expandTreeMemberQuota(
        treeId: String,
        treeName: String,
        newQuota: Int,
        previousQuota: Int = FamilyTree.DEFAULT_FREEMIUM_QUOTA,
        onSuccess: () -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        val currentAdmin = FirebaseAuth.getInstance().currentUser
        val approvedByAdmin = currentAdmin?.displayName?.takeIf { it.isNotBlank() }
            ?: currentAdmin?.email
            ?: "System Admin"
        val data = mapOf(
            "memberQuota" to newQuota,
            "previousMemberQuota" to previousQuota,
            "quotaExpansionRequested" to false,
            "quotaApprovedAt" to System.currentTimeMillis(),
            "quotaApprovedBy" to approvedByAdmin,
            "name" to treeName
        )
        db.collection("trees").document(treeId)
            .set(data, com.google.firebase.firestore.SetOptions.merge())
            .addOnSuccessListener {
                db.collection("trees").document(treeId).get().addOnSuccessListener { tDoc ->
                    val ownerId = tDoc.getString("ownerId").orEmpty()
                    if (ownerId.isNotBlank()) {
                        addNotification(
                            treeId = treeId,
                            userId = ownerId,
                            title = "Clan Capacity Expanded ($newQuota Cap)",
                            message = "System Admin approved your clan expansion for '$treeName'. You can now record up to $newQuota family members.",
                            type = "SYSTEM",
                            targetId = treeId
                        )
                    }
                }
                onSuccess()
            }
            .addOnFailureListener { onFailure(it) }
    }

    /**
     * Attaches an Oral History Voice Capsule to a family member document in Cloud Firestore.
     */
    fun attachVoiceCapsule(
        personId: String,
        capsule: com.example.btproject2.models.VoiceCapsule,
        onSuccess: () -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        db.collection("persons").document(personId).get()
            .addOnSuccessListener { doc ->
                if (!doc.exists()) {
                    onFailure(Exception("Person document not found"))
                    return@addOnSuccessListener
                }
                val person = documentToPerson(doc)
                val currentCapsules = person?.voiceCapsules.orEmpty().filterNot { it.id == capsule.id }
                val updatedCapsules = currentCapsules + capsule

                doc.reference.update("voiceCapsules", updatedCapsules)
                    .addOnSuccessListener {
                        if (person != null) {
                            updatePersonInCache(person.copy(voiceCapsules = updatedCapsules))
                        }
                        onSuccess()
                    }
                    .addOnFailureListener { onFailure(it) }
            }
            .addOnFailureListener { onFailure(it) }
    }

    /**
     * Removes an Oral History Voice Capsule from a family member document in Cloud Firestore.
     */
    fun removeVoiceCapsule(
        personId: String,
        capsuleId: String,
        onSuccess: () -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        db.collection("persons").document(personId).get()
            .addOnSuccessListener { doc ->
                if (!doc.exists()) {
                    onFailure(Exception("Person document not found"))
                    return@addOnSuccessListener
                }
                val person = documentToPerson(doc)
                val updatedCapsules = person?.voiceCapsules.orEmpty().filterNot { it.id == capsuleId }

                doc.reference.update("voiceCapsules", updatedCapsules)
                    .addOnSuccessListener {
                        if (person != null) {
                            updatePersonInCache(person.copy(voiceCapsules = updatedCapsules))
                        }
                        onSuccess()
                    }
                    .addOnFailureListener { onFailure(it) }
            }
            .addOnFailureListener { onFailure(it) }
    }

    /**
     * Saved Heritage Pass / Clan Booster GCash receipt metadata for display on the Heritage Pass sheet.
     */
    data class HeritageReceipt(
        val orderId: String = "",
        val invoiceId: String = "",
        val amount: Double = 0.0,
        val orderType: String = "HERITAGE_PASS_99",
        val createdAt: Long = 0L,
        val expandedQuotaGranted: Int = 0
    )

    private fun isAuthorizedTreeSteward(
        treeSnap: com.google.firebase.firestore.DocumentSnapshot,
        userId: String
    ): Boolean {
        if (userId.isBlank()) return false
        val ownerId = treeSnap.getString("ownerId").orEmpty()
        if (ownerId.isBlank() || ownerId == userId) return true
        val coOwners = (treeSnap.get("coOwnerIds") as? List<*>)
            ?.mapNotNull { it as? String }
            .orEmpty()
        return coOwners.contains(userId)
    }

    /**
     * Fetches the most recent verified GCash receipt for [treeId] without requiring a composite Firestore index.
     */
    fun getLatestHeritageReceipt(
        treeId: String,
        onSuccess: (HeritageReceipt?) -> Unit,
        onFailure: (Exception) -> Unit = {}
    ) {
        if (treeId.isBlank()) {
            onSuccess(null)
            return
        }
        db.collection("heritage_orders")
            .whereEqualTo("treeId", treeId)
            .get()
            .addOnSuccessListener { snapshot ->
                val latest = snapshot.documents
                    .map { doc ->
                        HeritageReceipt(
                            orderId = doc.getString("orderId") ?: doc.id,
                            invoiceId = doc.getString("invoiceId").orEmpty(),
                            amount = doc.getDouble("amount") ?: 0.0,
                            orderType = doc.getString("orderType") ?: "HERITAGE_PASS_99",
                            createdAt = doc.getLong("createdAt") ?: 0L,
                            expandedQuotaGranted = doc.getLong("expandedQuotaGranted")?.toInt() ?: 0
                        )
                    }
                    .maxByOrNull { it.createdAt }
                onSuccess(latest)
            }
            .addOnFailureListener { err ->
                onFailure(err)
            }
    }

    /**
     * Unlocks the Heritage Pass via GCash (powered by Xendit) inside a single Firestore transaction.
     * - Verifies Owner/Co-Owner stewardship before mutating quotas.
     * - Checks heritage_orders/{externalId} atomically so every paid invoice can only be redeemed once.
     * - Broadcasts TREE_QUOTA_UPGRADED via CentralTreeSynchronizer so all open screens update live.
     */
    fun unlockHeritagePassWithGcash(
        treeId: String,
        treeName: String,
        invoiceId: String,
        externalId: String,
        amount: Double = 99.0,
        onSuccess: (newQuota: Int) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        if (treeId.isBlank() || externalId.isBlank()) {
            onFailure(IllegalArgumentException("Tree ID or order reference is blank"))
            return
        }

        val currentUser = FirebaseAuth.getInstance().currentUser
        val userId = currentUser?.uid.orEmpty()
        val userEmail = currentUser?.email.orEmpty()
        val now = System.currentTimeMillis()

        val treeRef = db.collection("trees").document(treeId)
        val orderRef = db.collection("heritage_orders").document(externalId)

        db.runTransaction { transaction ->
            val orderSnap = transaction.get(orderRef)
            val treeSnap = transaction.get(treeRef)

            if (!isAuthorizedTreeSteward(treeSnap, userId)) {
                throw SecurityException("Only the tree Owner or Co-Owner can activate a Heritage Pass.")
            }

            val currentQuota = (treeSnap.getLong("memberQuota")?.toInt() ?: 0)
                .takeIf { it > 0 } ?: FamilyTree.DEFAULT_FREEMIUM_QUOTA
            val currentMomentQuota = (treeSnap.getLong("momentQuota")?.toInt() ?: 0)
                .coerceAtLeast(FamilyTree.FREE_MOMENTS_CAP)
            val ownerId = treeSnap.getString("ownerId").orEmpty().ifBlank { userId }

            // One-time redemption lock: if this invoice was already redeemed, return existing quota idempotently
            if (orderSnap.exists()) {
                val granted = orderSnap.getLong("expandedQuotaGranted")?.toInt()?.takeIf { it > 0 } ?: currentQuota
                return@runTransaction mapOf(
                    "newQuota" to granted,
                    "newMomentQuota" to maxOf(currentMomentQuota, FamilyTree.HERITAGE_PASS_MOMENTS_CAP),
                    "ownerId" to ownerId,
                    "alreadyRedeemed" to true
                )
            }

            val newQuota = when {
                currentQuota < 200 -> 200
                currentQuota < 500 -> 500
                else -> currentQuota + FamilyTree.EXPANSION_STEP
            }
            val newMomentQuota = maxOf(currentMomentQuota, FamilyTree.HERITAGE_PASS_MOMENTS_CAP)

            val treeUpdates = mapOf(
                "memberQuota" to newQuota,
                "momentQuota" to newMomentQuota,
                "previousMemberQuota" to currentQuota,
                "quotaExpansionRequested" to false,
                "quotaApprovedAt" to now,
                "quotaApprovedBy" to "GCASH_XENDIT ($externalId)",
                "isPremium" to true,
                "heritagePassInvoiceId" to invoiceId,
                "heritagePassExternalId" to externalId,
                "heritagePassPurchasedAt" to now
            )

            val orderDoc = mapOf(
                "orderId" to externalId,
                "invoiceId" to invoiceId,
                "treeId" to treeId,
                "treeName" to treeName,
                "userId" to userId,
                "userEmail" to userEmail,
                "amount" to amount,
                "currency" to "PHP",
                "paymentMethod" to "GCASH",
                "orderType" to "HERITAGE_PASS_99",
                "gateway" to "XENDIT",
                "status" to "PAID",
                "expandedQuotaGranted" to newQuota,
                "createdAt" to now
            )

            transaction.set(treeRef, treeUpdates, com.google.firebase.firestore.SetOptions.merge())
            transaction.set(orderRef, orderDoc, com.google.firebase.firestore.SetOptions.merge())

            mapOf(
                "newQuota" to newQuota,
                "newMomentQuota" to newMomentQuota,
                "ownerId" to ownerId,
                "alreadyRedeemed" to false
            )
        }.addOnSuccessListener { result ->
            val finalQuota = (result["newQuota"] as? Int) ?: 200
            val finalMomentQuota = (result["newMomentQuota"] as? Int) ?: FamilyTree.HERITAGE_PASS_MOMENTS_CAP
            val ownerId = (result["ownerId"] as? String).orEmpty()
            val alreadyRedeemed = (result["alreadyRedeemed"] as? Boolean) ?: false

            if (!alreadyRedeemed && ownerId.isNotBlank()) {
                addNotification(
                    treeId = treeId,
                    userId = ownerId,
                    title = "Heritage Pass Activated (+150 Members)",
                    message = "Your GCash payment (Ref: $externalId) was confirmed. Tree capacity is now $finalQuota members, unlimited audio stories, and $finalMomentQuota Family Moments.",
                    type = "PAYMENT",
                    targetId = treeId
                )
            }

            com.example.btproject2.sync.CentralTreeSynchronizer.getInstance().notifyTreeQuotaUpgraded(
                treeId = treeId,
                newMemberQuota = finalQuota,
                newMomentQuota = finalMomentQuota,
                isPremium = true,
                sourceScreen = "Heritage Pass"
            )

            onSuccess(finalQuota)
        }.addOnFailureListener { err ->
            onFailure(err)
        }
    }

    /**
     * Purchases a +150 Clan Capacity Expansion Booster for ₱50 via GCash inside a locked Firestore transaction.
     * Guaranteed to preserve existing Heritage Pass privileges and prevent duplicate redemption.
     */
    fun purchaseClanExpansionBooster(
        treeId: String,
        treeName: String,
        invoiceId: String,
        externalId: String,
        amount: Double = FamilyTree.EXPANSION_BOOSTER_PRICE_PHP,
        onSuccess: (Int) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        if (treeId.isBlank() || externalId.isBlank()) {
            onFailure(IllegalArgumentException("Tree ID or order reference is blank"))
            return
        }

        val auth = FirebaseAuth.getInstance()
        val userId = auth.currentUser?.uid.orEmpty()
        val userEmail = auth.currentUser?.email.orEmpty()
        val now = System.currentTimeMillis()

        val treeRef = db.collection("trees").document(treeId)
        val orderRef = db.collection("heritage_orders").document(externalId)

        db.runTransaction { transaction ->
            val orderSnap = transaction.get(orderRef)
            val treeSnap = transaction.get(treeRef)

            if (!isAuthorizedTreeSteward(treeSnap, userId)) {
                throw SecurityException("Only the tree Owner or Co-Owner can expand this clan's capacity.")
            }

            val currentQuota = (treeSnap.getLong("memberQuota")?.toInt() ?: 0)
                .takeIf { it > 0 } ?: 200
            val currentMomentQuota = (treeSnap.getLong("momentQuota")?.toInt() ?: 0)
                .coerceAtLeast(FamilyTree.HERITAGE_PASS_MOMENTS_CAP)
            val ownerId = treeSnap.getString("ownerId").orEmpty().ifBlank { userId }

            // One-time redemption lock
            if (orderSnap.exists()) {
                val granted = orderSnap.getLong("expandedQuotaGranted")?.toInt()?.takeIf { it > 0 } ?: currentQuota
                return@runTransaction mapOf(
                    "newQuota" to granted,
                    "newMomentQuota" to currentMomentQuota,
                    "ownerId" to ownerId,
                    "alreadyRedeemed" to true
                )
            }

            val newQuota = currentQuota + FamilyTree.EXPANSION_STEP
            val newMomentQuota = currentMomentQuota + FamilyTree.BOOSTER_MOMENTS_STEP

            val treeUpdates = mapOf(
                "memberQuota" to newQuota,
                "momentQuota" to newMomentQuota,
                "previousMemberQuota" to currentQuota,
                "quotaExpansionRequested" to false,
                "quotaApprovedAt" to now,
                "quotaApprovedBy" to "GCASH_BOOSTER ($externalId)",
                "isPremium" to true,
                "lastBoosterInvoiceId" to invoiceId,
                "lastBoosterExternalId" to externalId,
                "lastBoosterPurchasedAt" to now
            )

            val orderDoc = mapOf(
                "orderId" to externalId,
                "invoiceId" to invoiceId,
                "treeId" to treeId,
                "treeName" to treeName,
                "userId" to userId,
                "userEmail" to userEmail,
                "amount" to amount,
                "currency" to "PHP",
                "paymentMethod" to "GCASH",
                "orderType" to "CLAN_BOOSTER_50",
                "gateway" to "XENDIT",
                "status" to "PAID",
                "expandedQuotaGranted" to newQuota,
                "createdAt" to now
            )

            transaction.set(treeRef, treeUpdates, com.google.firebase.firestore.SetOptions.merge())
            transaction.set(orderRef, orderDoc, com.google.firebase.firestore.SetOptions.merge())

            mapOf(
                "newQuota" to newQuota,
                "newMomentQuota" to newMomentQuota,
                "ownerId" to ownerId,
                "alreadyRedeemed" to false
            )
        }.addOnSuccessListener { result ->
            val finalQuota = (result["newQuota"] as? Int) ?: 350
            val finalMomentQuota = (result["newMomentQuota"] as? Int) ?: (FamilyTree.HERITAGE_PASS_MOMENTS_CAP + FamilyTree.BOOSTER_MOMENTS_STEP)
            val ownerId = (result["ownerId"] as? String).orEmpty()
            val alreadyRedeemed = (result["alreadyRedeemed"] as? Boolean) ?: false

            if (!alreadyRedeemed && ownerId.isNotBlank()) {
                addNotification(
                    treeId = treeId,
                    userId = ownerId,
                    title = "Clan Capacity Boosted (+150 Members)",
                    message = "Your ₱50 GCash payment (Ref: $externalId) was confirmed. Tree capacity is now $finalQuota members and $finalMomentQuota Family Moments.",
                    type = "PAYMENT",
                    targetId = treeId
                )
            }

            com.example.btproject2.sync.CentralTreeSynchronizer.getInstance().notifyTreeQuotaUpgraded(
                treeId = treeId,
                newMemberQuota = finalQuota,
                newMomentQuota = finalMomentQuota,
                isPremium = true,
                sourceScreen = "Heritage Pass"
            )

            onSuccess(finalQuota)
        }.addOnFailureListener { err ->
            onFailure(err)
        }
    }

    /**
     * Explicitly seeds an isolated `[DEMO] Heritage Sandbox Clan` tree into Firestore
     * only when manually requested by the System Admin in the Citadel Ops Desk.
     */
    fun seedDemoSandboxClan(
        onSuccess: (Int) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        val demoTreeId = "tree_demo_sandbox"
        val now = System.currentTimeMillis()
        val demoTree = FamilyTree(
            id = demoTreeId,
            name = "[DEMO] Heritage Sandbox Clan",
            bridgeDescription = "Isolated 4-generation demonstration clan seeded via Citadel Ops Desk.",
            ownerId = FirebaseAuth.getInstance().currentUser?.uid ?: "system_admin",
            ownerName = "System Admin",
            inviteCode = "DEMO26",
            memberCount = 8,
            createdAt = now,
            isPrivate = false
        )

        val demoMembers = listOf(
            Person(id = "demo_gen1_pat", treeId = demoTreeId, firstName = "Mateo", lastName = "Delgado", gender = "Male", birthDate = "1935-03-12", birthPlace = "Vigan, Ilocos Sur", isLiving = false, deathDate = "2012-08-19", spouseId = "demo_gen1_mat", maritalStatus = "Married", lineageRole = "PATRIARCH", updatedAt = now),
            Person(id = "demo_gen1_mat", treeId = demoTreeId, firstName = "Consuelo", lastName = "Delgado", gender = "Female", birthDate = "1938-07-24", birthPlace = "Vigan, Ilocos Sur", isLiving = false, deathDate = "2018-01-05", spouseId = "demo_gen1_pat", maritalStatus = "Married", lineageRole = "MATRIARCH", updatedAt = now),
            Person(id = "demo_gen2_son1", treeId = demoTreeId, firstName = "Ricardo", lastName = "Delgado", gender = "Male", birthDate = "1962-05-14", birthPlace = "Manila", fatherId = "demo_gen1_pat", motherId = "demo_gen1_mat", spouseId = "demo_gen2_sp1", maritalStatus = "Married", updatedAt = now),
            Person(id = "demo_gen2_sp1", treeId = demoTreeId, firstName = "Elena", lastName = "Delgado", gender = "Female", birthDate = "1964-11-02", birthPlace = "Quezon City", spouseId = "demo_gen2_son1", maritalStatus = "Married", updatedAt = now),
            Person(id = "demo_gen2_dau1", treeId = demoTreeId, firstName = "Teresa", lastName = "Delgado", gender = "Female", birthDate = "1966-09-20", birthPlace = "Manila", fatherId = "demo_gen1_pat", motherId = "demo_gen1_mat", updatedAt = now),
            Person(id = "demo_gen3_son1", treeId = demoTreeId, firstName = "Marco", lastName = "Delgado", gender = "Male", birthDate = "1990-02-18", birthPlace = "Makati", fatherId = "demo_gen2_son1", motherId = "demo_gen2_sp1", spouseId = "demo_gen3_sp1", maritalStatus = "Married", updatedAt = now),
            Person(id = "demo_gen3_sp1", treeId = demoTreeId, firstName = "Sofia", lastName = "Delgado", gender = "Female", birthDate = "1992-06-30", birthPlace = "Cebu City", spouseId = "demo_gen3_son1", maritalStatus = "Married", updatedAt = now),
            Person(id = "demo_gen4_ch1", treeId = demoTreeId, firstName = "Lucas", lastName = "Delgado", gender = "Male", birthDate = "2018-10-11", birthPlace = "Taguig", fatherId = "demo_gen3_son1", motherId = "demo_gen3_sp1", updatedAt = now)
        )

        val batch = db.batch()
        batch.set(db.collection("trees").document(demoTreeId), demoTree)
        demoMembers.forEach { member ->
            batch.set(db.collection("persons").document(member.id), member)
        }
        batch.commit()
            .addOnSuccessListener { onSuccess(demoMembers.size) }
            .addOnFailureListener { onFailure(it) }
    }

    /**
     * Injects a clean 4-member floating nuclear family into the specified family tree (e.g., Malone Family).
     * The 4 members are linked to each other as a family (Father Danilo 💍 Mother Cynthia, with Son Gabriel & Sister Andrea),
     * but have ZERO links to the existing clan members, creating a floating disconnected branch ready for live manual linking.
     */
    fun addFloating4MemberFamilyToTree(
        treeId: String,
        onSuccess: (List<Person>) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        val now = System.currentTimeMillis()
        val fatherId = "floating_morales_father"
        val motherId = "floating_morales_mother"
        val sonId = "floating_morales_son"
        val sisterId = "floating_morales_sister"

        val floatingMembers = listOf(
            Person(
                id = fatherId,
                treeId = treeId,
                firstName = "Danilo",
                lastName = "Morales",
                gender = "Male",
                birthDate = "1968-04-15",
                birthPlace = "Vigan, Ilocos Sur",
                isLiving = true,
                spouseId = motherId,
                maritalStatus = "Married",
                fatherId = null,
                motherId = null,
                lineageRole = "PATRIARCH",
                updatedAt = now
            ),
            Person(
                id = motherId,
                treeId = treeId,
                firstName = "Cynthia",
                lastName = "Ramos",
                gender = "Female",
                birthDate = "1970-08-22",
                birthPlace = "Laoag, Ilocos Norte",
                isLiving = true,
                spouseId = fatherId,
                maritalStatus = "Married",
                fatherId = null,
                motherId = null,
                lineageRole = "MATRIARCH",
                updatedAt = now
            ),
            Person(
                id = sonId,
                treeId = treeId,
                firstName = "Gabriel",
                lastName = "Morales",
                gender = "Male",
                birthDate = "1996-11-05",
                birthPlace = "Quezon City",
                isLiving = true,
                spouseId = null,
                maritalStatus = "Single",
                fatherId = fatherId,
                motherId = motherId,
                updatedAt = now
            ),
            Person(
                id = sisterId,
                treeId = treeId,
                firstName = "Andrea",
                lastName = "Morales",
                gender = "Female",
                birthDate = "2000-02-14",
                birthPlace = "Quezon City",
                isLiving = true,
                spouseId = null,
                maritalStatus = "Single",
                fatherId = fatherId,
                motherId = motherId,
                updatedAt = now
            )
        )

        val batch = db.batch()
        floatingMembers.forEach { member ->
            batch.set(db.collection("persons").document(member.id), member)
        }
        val treeRef = db.collection("trees").document(treeId)
        batch.update(treeRef, "memberCount", com.google.firebase.firestore.FieldValue.increment(4L))

        batch.commit()
            .addOnSuccessListener { onSuccess(floatingMembers) }
            .addOnFailureListener { onFailure(it) }
    }

    /**
     * Flushes the isolated `[DEMO] Heritage Sandbox Clan` and any legacy seeded demo documents
     * (`member_elias_malone`, `member_juan_delacruz`, `escalation_402`) from Firestore.
     */
    fun flushDemoSandboxClan(
        onSuccess: (Int) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        val demoTreeId = "tree_demo_sandbox"
        db.collection("persons").whereEqualTo("treeId", demoTreeId).get()
            .addOnSuccessListener { personSnap ->
                val batch = db.batch()
                var deletedCount = 0
                personSnap.documents.forEach { doc ->
                    batch.delete(doc.reference)
                    deletedCount++
                }
                batch.delete(db.collection("trees").document(demoTreeId))
                batch.delete(db.collection("archived_deleted_members").document("member_elias_malone"))
                batch.delete(db.collection("archived_deleted_members").document("member_juan_delacruz"))
                batch.delete(db.collection("merge_collisions").document("escalation_402"))

                batch.commit()
                    .addOnSuccessListener {
                        inMemoryPersonsCache = inMemoryPersonsCache?.filterNot { it.treeId == demoTreeId }
                        onSuccess(deletedCount)
                    }
                    .addOnFailureListener { onFailure(it) }
            }
            .addOnFailureListener { onFailure(it) }
    }

    /**
     * Seeds the authentic 5-generation Bugarin Heritage Clan (200 Members) into Cloud Firestore.
     * Fully compliant with production validation rules, zero bypasses, and verified complex
     * kinship scenarios (Double First Cousins, Aunt Younger than Niece, Blended Half-Siblings).
     */
    fun seedBugarinAuthenticClan(
        onSuccess: (Int) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        val treeId = com.example.btproject2.models.BugarinClanData.TREE_ID
        val now = System.currentTimeMillis()
        val currentUid = FirebaseAuth.getInstance().currentUser?.uid ?: "eyvZ4rq9cZZtu6EcqP9fXI8L3812"
        val bugarinTree = com.example.btproject2.models.BugarinClanData.createTree(now).copy(
            ownerId = currentUid,
            ownerName = FirebaseAuth.getInstance().currentUser?.displayName?.ifBlank { "Renzy Bugarin" } ?: "Renzy Bugarin"
        )
        val bugarinMembers = com.example.btproject2.models.BugarinClanData.createMembers(now)

        db.collection("persons").whereEqualTo("treeId", treeId).get()
            .addOnSuccessListener { oldSnap ->
                val batch = db.batch()
                oldSnap.documents.forEach { doc ->
                    batch.delete(doc.reference)
                }
                batch.set(db.collection("trees").document(treeId), bugarinTree)
                bugarinMembers.forEach { member ->
                    batch.set(db.collection("persons").document(member.id), member)
                }

                batch.commit()
                    .addOnSuccessListener {
                        inMemoryPersonsCache = null
                        CentralTreeSynchronizer.getInstance().notifyTreeCreated(bugarinTree)
                        onSuccess(bugarinMembers.size)
                    }
                    .addOnFailureListener { onFailure(it) }
            }
            .addOnFailureListener {
                val batch = db.batch()
                batch.set(db.collection("trees").document(treeId), bugarinTree)
                bugarinMembers.forEach { member ->
                    batch.set(db.collection("persons").document(member.id), member)
                }
                batch.commit()
                    .addOnSuccessListener {
                        inMemoryPersonsCache = null
                        CentralTreeSynchronizer.getInstance().notifyTreeCreated(bugarinTree)
                        onSuccess(bugarinMembers.size)
                    }
                    .addOnFailureListener { err -> onFailure(err) }
            }
    }

    /**
     * Flushes the authentic Bugarin Heritage Clan from Cloud Firestore and clears local memory cache.
     */
    fun flushBugarinAuthenticClan(
        onSuccess: (Int) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        val treeId = com.example.btproject2.models.BugarinClanData.TREE_ID
        db.collection("persons").whereEqualTo("treeId", treeId).get()
            .addOnSuccessListener { personSnap ->
                val batch = db.batch()
                var deletedCount = 0
                personSnap.documents.forEach { doc ->
                    batch.delete(doc.reference)
                    deletedCount++
                }
                batch.delete(db.collection("trees").document(treeId))

                batch.commit()
                    .addOnSuccessListener {
                        inMemoryPersonsCache = inMemoryPersonsCache?.filterNot { it.treeId == treeId }
                        CentralTreeSynchronizer.getInstance().notifyTreeDeleted(treeId, sourceScreen = "AdminPortal.flushBugarin")
                        onSuccess(deletedCount)
                    }
                    .addOnFailureListener { onFailure(it) }
            }
            .addOnFailureListener { onFailure(it) }
    }

    // ══════════════════════════════════════════════════════════════
    // GUIDED FAMILY HELPER: STEP-BY-STEP & ONE-TAP AUTO-REPAIR (Global)
    // ══════════════════════════════════════════════════════════════

    /**
     * Repairs a single tree relationship conflict in Firestore, updates the in-memory cache,
     * and broadcasts a real-time sync event via CentralTreeSynchronizer.
     */
    /**
     * Executes an explicit, user-selected ResolutionOption on a relationship conflict.
     * Handles setting adoptive parentage (RA 8552), reciprocating marriage links,
     * syncing marital status, or clearing invalid foreign keys, atomically updating Firestore
     * and broadcasting to CentralTreeSynchronizer for real-time UI synchronization.
     */
    fun executeResolutionAction(
        conflict: com.example.btproject2.engine.ConflictScanner.Conflict,
        option: com.example.btproject2.engine.ConflictScanner.ResolutionOption,
        allPersons: List<Person>,
        onSuccess: (Person?) -> Unit = {},
        onFailure: (Exception) -> Unit = {}
    ) {
        val person = allPersons.find { it.id == conflict.personId }
        if (person == null) {
            onFailure(IllegalArgumentException("Member not found in tree"))
            return
        }

        val now = System.currentTimeMillis()
        val updates = mutableMapOf<String, Any?>("updatedAt" to now)
        var updatedPerson = person.copy(updatedAt = now)

        when (option.actionType) {
            com.example.btproject2.engine.ConflictScanner.ResolutionActionType.SET_ADOPTIVE -> {
                val fieldToUpdate = if (option.targetField.isNotBlank()) {
                    option.targetField
                } else if (conflict.field == "fatherId") {
                    "fatherRelationshipType"
                } else {
                    "motherRelationshipType"
                }
                val value = option.targetValue.ifBlank { "Adoptive" }
                updates[fieldToUpdate] = value
                updatedPerson = if (fieldToUpdate == "fatherRelationshipType") {
                    updatedPerson.copy(fatherRelationshipType = value)
                } else {
                    updatedPerson.copy(motherRelationshipType = value)
                }
            }
            com.example.btproject2.engine.ConflictScanner.ResolutionActionType.CONFIRM_PEDIGREE_COLLAPSE -> {
                val note = option.targetValue.ifBlank {
                    "Legally unacceptable biological union confirmed without marriage"
                }
                updates["isVerifiedConsanguineousBirth"] = true
                updates["consanguineousParentageNote"] = note
                updatedPerson = updatedPerson.copy(
                    isVerifiedConsanguineousBirth = true,
                    consanguineousParentageNote = note
                )
            }
            com.example.btproject2.engine.ConflictScanner.ResolutionActionType.RECIPROCATE_MARRIAGE -> {
                val targetSpouseId = option.targetValue.ifBlank { conflict.relatedPersonId }
                updateSpouse(
                    personId = person.id,
                    spouseId = targetSpouseId,
                    maritalStatus = "Married",
                    onSuccess = {
                        val updated = getCachedPersons(person.treeId.ifBlank { null })?.find { it.id == person.id } ?: person
                        onSuccess(updated)
                    },
                    onFailure = onFailure
                )
                return
            }
            com.example.btproject2.engine.ConflictScanner.ResolutionActionType.SYNC_STATUS -> {
                val targetStatus = option.targetValue.ifBlank {
                    if (person.spouseId.isNullOrBlank()) "Single" else "Married"
                }
                updates["maritalStatus"] = targetStatus
                updatedPerson = updatedPerson.copy(maritalStatus = targetStatus)
            }
            com.example.btproject2.engine.ConflictScanner.ResolutionActionType.CLEAR_MARRIAGE_DATE -> {
                val targetSpouseId = conflict.relatedPersonId.ifBlank { person.spouseId.orEmpty() }
                val cleanedRecords = person.marriageRecords.map { rec ->
                    if (targetSpouseId.isBlank() || com.example.btproject2.engine.FamilyLinkValidator.isSameId(rec.spouseId, targetSpouseId)) {
                        rec.copy(startDate = "")
                    } else rec
                }
                updates["marriageDate"] = ""
                updates["marriageRecords"] = cleanedRecords
                updatedPerson = updatedPerson.copy(
                    marriageDate = "",
                    marriageRecords = cleanedRecords
                )
                if (targetSpouseId.isNotBlank()) {
                    val partner = allPersons.find { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.id, targetSpouseId) }
                    if (partner != null) {
                        val cleanedPartnerRecs = partner.marriageRecords.map { rec ->
                            if (com.example.btproject2.engine.FamilyLinkValidator.isSameId(rec.spouseId, person.id)) {
                                rec.copy(startDate = "")
                            } else rec
                        }
                        val clearPartnerTopDate = com.example.btproject2.engine.FamilyLinkValidator.isSameId(partner.spouseId, person.id) ||
                            partner.spouseId.isNullOrBlank()
                        val newPartnerDate = if (clearPartnerTopDate) "" else partner.marriageDate
                        val updatedPartner = partner.copy(
                            marriageDate = newPartnerDate,
                            marriageRecords = cleanedPartnerRecs,
                            updatedAt = now
                        )
                        updatePersonInCache(updatedPartner, allowBlankOverwrite = true)
                        db.collection("persons").document(partner.id)
                            .set(
                                mapOf(
                                    "marriageDate" to newPartnerDate,
                                    "marriageRecords" to cleanedPartnerRecs,
                                    "updatedAt" to now
                                ),
                                SetOptions.merge()
                            )
                            .addOnSuccessListener {
                                updatePersonInCache(updatedPartner, allowBlankOverwrite = true)
                                CentralTreeSynchronizer.getInstance().notifyRelationshipMetadataChanged(
                                    personA = updatedPartner,
                                    personB = updatedPerson,
                                    metadataFields = setOf("marriageDate"),
                                    sourceScreen = "GuidedFamilyHelper"
                                )
                            }
                    }
                }
            }
            com.example.btproject2.engine.ConflictScanner.ResolutionActionType.UNLINK,
            com.example.btproject2.engine.ConflictScanner.ResolutionActionType.BREAK_LOOP -> {
                val targetField = if (option.targetField.isNotBlank()) option.targetField else conflict.field
                when (targetField) {
                    "fatherId" -> {
                        updates["fatherId"] = null
                        updates["fatherRelationshipType"] = ""
                        updates["isVerifiedConsanguineousBirth"] = false
                        updatedPerson = updatedPerson.copy(
                            fatherId = null,
                            fatherRelationshipType = "",
                            isVerifiedConsanguineousBirth = false
                        )
                    }
                    "motherId" -> {
                        updates["motherId"] = null
                        updates["motherRelationshipType"] = ""
                        updates["isVerifiedConsanguineousBirth"] = false
                        updatedPerson = updatedPerson.copy(
                            motherId = null,
                            motherRelationshipType = "",
                            isVerifiedConsanguineousBirth = false
                        )
                    }
                    "formerSpouseIds" -> {
                        val targetSpouseId = conflict.relatedPersonId.trim()
                        val cleanedFormer = if (targetSpouseId.isNotBlank()) {
                            person.formerSpouseIds.filterNot {
                                com.example.btproject2.engine.FamilyLinkValidator.isSameId(it, targetSpouseId)
                            }
                        } else {
                            person.formerSpouseIds.filter {
                                it.isNotBlank() && !com.example.btproject2.engine.FamilyLinkValidator.isSameId(it, person.id)
                            }
                        }
                        val cleanedRecords = if (targetSpouseId.isNotBlank()) {
                            person.marriageRecords.filterNot {
                                com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.spouseId, targetSpouseId)
                            }
                        } else {
                            person.marriageRecords.filterNot {
                                com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.spouseId, person.id)
                            }
                        }
                        updates["formerSpouseIds"] = cleanedFormer
                        updates["marriageRecords"] = cleanedRecords
                        updatedPerson = updatedPerson.copy(
                            formerSpouseIds = cleanedFormer,
                            marriageRecords = cleanedRecords
                        )
                    }
                    "spouseId" -> {
                        val targetSpouseId = conflict.relatedPersonId.ifBlank { person.spouseId.orEmpty() }
                        val oldSpouse = allPersons.find { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.id, targetSpouseId) }
                        val cleanedFormer = person.formerSpouseIds.filterNot { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it, targetSpouseId) }
                        val cleanedRecords = person.marriageRecords.filterNot { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.spouseId, targetSpouseId) }
                        val newActiveSpouseId = if (com.example.btproject2.engine.FamilyLinkValidator.isSameId(person.spouseId, targetSpouseId)) null else person.spouseId
                        val newMaritalStatus = if (newActiveSpouseId == null) "Single" else person.maritalStatus
                        val newMarriageDate = if (newActiveSpouseId == null) "" else person.marriageDate
                        updates["spouseId"] = newActiveSpouseId
                        updates["formerSpouseIds"] = cleanedFormer
                        updates["marriageRecords"] = cleanedRecords
                        updates["maritalStatus"] = newMaritalStatus
                        updates["marriageDate"] = newMarriageDate
                        updatedPerson = updatedPerson.copy(
                            spouseId = newActiveSpouseId,
                            formerSpouseIds = cleanedFormer,
                            marriageRecords = cleanedRecords,
                            maritalStatus = newMaritalStatus,
                            marriageDate = newMarriageDate
                        )

                        val otherHasAnyMaritalLink = oldSpouse != null && (
                            oldSpouse.hasSpouseId(person.id) ||
                                oldSpouse.marriageRecords.any { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.spouseId, person.id) } ||
                                (com.example.btproject2.engine.FamilyLinkValidator.isOrphanSinglePerson(oldSpouse) && oldSpouse.marriageDate.isNotBlank())
                            )
                        if (otherHasAnyMaritalLink && oldSpouse != null) {
                            val cleanedOtherFormer = oldSpouse.formerSpouseIds.filterNot { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it, person.id) }
                            val cleanedOtherRecords = oldSpouse.marriageRecords.filterNot { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.spouseId, person.id) }
                            val newOtherSpouseId = if (com.example.btproject2.engine.FamilyLinkValidator.isSameId(oldSpouse.spouseId, person.id)) null else oldSpouse.spouseId
                            val newOtherStatus = if (newOtherSpouseId == null) "Single" else oldSpouse.maritalStatus
                            val newOtherMarriageDate = if (newOtherSpouseId == null) "" else oldSpouse.marriageDate
                            val updatedSpouse = oldSpouse.copy(
                                spouseId = newOtherSpouseId,
                                formerSpouseIds = cleanedOtherFormer,
                                marriageRecords = cleanedOtherRecords,
                                maritalStatus = newOtherStatus,
                                marriageDate = newOtherMarriageDate,
                                updatedAt = now
                            )
                            updatePersonInCache(updatedSpouse)
                            db.collection("persons").document(oldSpouse.id)
                                .set(mapOf(
                                    "spouseId" to newOtherSpouseId,
                                    "formerSpouseIds" to cleanedOtherFormer,
                                    "marriageRecords" to cleanedOtherRecords,
                                    "maritalStatus" to newOtherStatus,
                                    "marriageDate" to newOtherMarriageDate,
                                    "updatedAt" to now
                                ), SetOptions.merge())
                                .addOnSuccessListener {
                                    updatePersonInCache(updatedSpouse)
                                    CentralTreeSynchronizer.getInstance().notifyProfileEdited(
                                        updatedPerson = updatedSpouse,
                                        previousPerson = oldSpouse,
                                        sourceScreen = "GuidedFamilyHelper"
                                    )
                                }
                        }
                    }
                    else -> {
                        updates[targetField] = null
                    }
                }
            }
            com.example.btproject2.engine.ConflictScanner.ResolutionActionType.EDIT_PROFILE,
            com.example.btproject2.engine.ConflictScanner.ResolutionActionType.INSPECT_PATH -> {
                onSuccess(person)
                return
            }
        }

        updatePersonInCache(updatedPerson)
        db.collection("persons").document(person.id)
            .set(updates, SetOptions.merge())
            .addOnSuccessListener {
                updatePersonInCache(updatedPerson)
                CentralTreeSynchronizer.getInstance().notifyProfileEdited(
                    updatedPerson = updatedPerson,
                    previousPerson = person,
                    sourceScreen = "GuidedFamilyHelper"
                )
                reconcileTreeConsanguineousBirthFlags(updatedPerson.treeId, sourceScreen = "GuidedFamilyHelper")
                onSuccess(updatedPerson)
            }
            .addOnFailureListener { err ->
                updatePersonInCache(person)
                onFailure(err)
            }
    }

    fun autoRepairConflict(
        conflict: com.example.btproject2.engine.ConflictScanner.Conflict,
        allPersons: List<Person>,
        onSuccess: (Person?) -> Unit = {},
        onFailure: (Exception) -> Unit = {}
    ) {
        val defaultOpt = conflict.options.firstOrNull {
            it.actionType != com.example.btproject2.engine.ConflictScanner.ResolutionActionType.EDIT_PROFILE &&
                it.actionType != com.example.btproject2.engine.ConflictScanner.ResolutionActionType.INSPECT_PATH
        }
            ?: com.example.btproject2.engine.ConflictScanner.ResolutionOption(
                id = "default_safe_fix",
                title = conflict.primaryActionLabel,
                tag = "Safe Fix",
                tagType = "safe",
                description = conflict.simpleExplanation,
                actionType = com.example.btproject2.engine.ConflictScanner.ResolutionActionType.UNLINK,
                targetField = conflict.field
            )
        executeResolutionAction(
            conflict = conflict,
            option = defaultOpt,
            allPersons = allPersons,
            onSuccess = onSuccess,
            onFailure = onFailure
        )
    }

    /**
     * Atomically repairs all auto-fixable relationship conflicts in the tree in a single
     * Firestore batch and notifies CentralTreeSynchronizer for real-time UI updates.
     */
    fun autoRepairAllConflicts(
        conflicts: List<com.example.btproject2.engine.ConflictScanner.Conflict>,
        allPersons: List<Person>,
        onSuccess: (Int) -> Unit = {},
        onFailure: (Exception) -> Unit = {}
    ) {
        val personById = allPersons.associateBy { it.id }.toMutableMap()
        val now = System.currentTimeMillis()
        val modifiedPersons = mutableMapOf<String, Pair<Person, Person>>() // id -> (old, new)
        val pendingFieldsByDocId = linkedMapOf<String, MutableMap<String, Any?>>()
        var repairedCount = 0

        fun queueDocUpdate(docId: String, fields: Map<String, Any?>) {
            val map = pendingFieldsByDocId.getOrPut(docId) { mutableMapOf("updatedAt" to now) }
            map.putAll(fields)
            map["updatedAt"] = now
        }

        for (conflict in conflicts) {
            val current = modifiedPersons[conflict.personId]?.second ?: personById[conflict.personId] ?: continue

            when {
                conflict.type == "non_reciprocal" && conflict.relatedPersonId.isNotBlank() -> {
                    val spouse = modifiedPersons[conflict.relatedPersonId]?.second ?: personById[conflict.relatedPersonId]
                    val liveTreeMap = (personById + modifiedPersons.mapValues { it.value.second }).toMutableMap()
                    val baseCanReciprocateSlot = spouse != null &&
                        isSameTreeOrUnscoped(current.treeId, spouse.treeId) &&
                        (spouse.spouseId.isNullOrBlank() ||
                            com.example.btproject2.engine.FamilyLinkValidator.isSameId(spouse.spouseId, current.id))
                    val directAllowed = baseCanReciprocateSlot && spouse != null &&
                        centralFamilyService.checkProposedRelationship(
                            type = ProposedRelationshipType.SPOUSE,
                            primaryPersonId = current.id,
                            secondaryPersonId = spouse.id,
                            tree = liveTreeMap
                        ).isAllowed
                    val dateClearedAllowed = !directAllowed && baseCanReciprocateSlot && spouse != null && run {
                        val cleanedMap = liveTreeMap.toMutableMap().apply {
                            put(current.id, com.example.btproject2.engine.FamilyLinkValidator.sanitizePersonForFreshSpouseProposal(current, spouse.id, ""))
                            put(spouse.id, com.example.btproject2.engine.FamilyLinkValidator.sanitizePersonForFreshSpouseProposal(spouse, current.id, ""))
                        }
                        centralFamilyService.checkProposedRelationship(
                            type = ProposedRelationshipType.SPOUSE,
                            primaryPersonId = current.id,
                            secondaryPersonId = spouse.id,
                            tree = cleanedMap
                        ).isAllowed
                    }

                    if ((directAllowed || dateClearedAllowed) && spouse != null) {
                        val targetStatus = if (!current.isLiving && spouse.isLiving) "Widowed" else "Married"
                        if (dateClearedAllowed) {
                            // Reciprocate the adult couple while clearing only the conflicting wedding date so they are never falsely unlinked!
                            val cleanedCurrentRecs = current.marriageRecords.map { rec ->
                                if (com.example.btproject2.engine.FamilyLinkValidator.isSameId(rec.spouseId, spouse.id)) rec.copy(startDate = "") else rec
                            }
                            val cleanedSpouseRecs = spouse.marriageRecords.map { rec ->
                                if (com.example.btproject2.engine.FamilyLinkValidator.isSameId(rec.spouseId, current.id)) rec.copy(startDate = "") else rec
                            }
                            queueDocUpdate(current.id, mapOf("marriageDate" to "", "marriageRecords" to cleanedCurrentRecs))
                            queueDocUpdate(spouse.id, mapOf("spouseId" to current.id, "maritalStatus" to targetStatus, "marriageDate" to "", "marriageRecords" to cleanedSpouseRecs))
                            modifiedPersons[current.id] = (personById[current.id] ?: current) to current.copy(marriageDate = "", marriageRecords = cleanedCurrentRecs, updatedAt = now)
                            modifiedPersons[spouse.id] = (personById[spouse.id] ?: spouse) to spouse.copy(spouseId = current.id, maritalStatus = targetStatus, marriageDate = "", marriageRecords = cleanedSpouseRecs, updatedAt = now)
                        } else {
                            queueDocUpdate(spouse.id, mapOf("spouseId" to current.id, "maritalStatus" to targetStatus))
                            val updatedSpouse = spouse.copy(spouseId = current.id, maritalStatus = targetStatus, updatedAt = now)
                            modifiedPersons[spouse.id] = (personById[spouse.id] ?: spouse) to updatedSpouse
                        }
                        repairedCount++
                    } else {
                        val cleanedRecs = current.marriageRecords.filterNot {
                            com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.spouseId, conflict.relatedPersonId)
                        }
                        queueDocUpdate(current.id, mapOf("spouseId" to null, "maritalStatus" to "Single", "marriageDate" to "", "marriageRecords" to cleanedRecs))
                        val updated = current.copy(spouseId = null, maritalStatus = "Single", marriageDate = "", marriageRecords = cleanedRecs, updatedAt = now)
                        modifiedPersons[current.id] = (personById[current.id] ?: current) to updated
                        if (spouse != null && com.example.btproject2.engine.FamilyLinkValidator.isOrphanSinglePerson(spouse) &&
                            (spouse.marriageDate.isNotBlank() || spouse.marriageRecords.any { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.spouseId, current.id) })
                        ) {
                            val cleanedOtherRecs = spouse.marriageRecords.filterNot {
                                com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.spouseId, current.id)
                            }
                            queueDocUpdate(spouse.id, mapOf("marriageDate" to "", "marriageRecords" to cleanedOtherRecs))
                            modifiedPersons[spouse.id] = (personById[spouse.id] ?: spouse) to spouse.copy(marriageDate = "", marriageRecords = cleanedOtherRecs, updatedAt = now)
                        }
                        repairedCount++
                    }
                }
                conflict.field == "fatherId" -> {
                    queueDocUpdate(
                        current.id,
                        mapOf(
                            "fatherId" to null,
                            "fatherRelationshipType" to "",
                            "isVerifiedConsanguineousBirth" to false
                        )
                    )
                    val updated = current.copy(
                        fatherId = null,
                        fatherRelationshipType = "",
                        isVerifiedConsanguineousBirth = false,
                        updatedAt = now
                    )
                    modifiedPersons[current.id] = (personById[current.id] ?: current) to updated
                    repairedCount++
                }
                conflict.field == "motherId" -> {
                    queueDocUpdate(
                        current.id,
                        mapOf(
                            "motherId" to null,
                            "motherRelationshipType" to "",
                            "isVerifiedConsanguineousBirth" to false
                        )
                    )
                    val updated = current.copy(
                        motherId = null,
                        motherRelationshipType = "",
                        isVerifiedConsanguineousBirth = false,
                        updatedAt = now
                    )
                    modifiedPersons[current.id] = (personById[current.id] ?: current) to updated
                    repairedCount++
                }
                conflict.field == "formerSpouseIds" -> {
                    val badSpouseId = conflict.relatedPersonId.trim()
                    val cleanedFormer = if (badSpouseId.isNotBlank()) {
                        current.formerSpouseIds.filterNot {
                            com.example.btproject2.engine.FamilyLinkValidator.isSameId(it, badSpouseId)
                        }
                    } else {
                        current.formerSpouseIds.filter {
                            it.isNotBlank() && !com.example.btproject2.engine.FamilyLinkValidator.isSameId(it, current.id)
                        }
                    }
                    val cleanedRecs = if (badSpouseId.isNotBlank()) {
                        current.marriageRecords.filterNot {
                            com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.spouseId, badSpouseId)
                        }
                    } else {
                        current.marriageRecords.filterNot {
                            com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.spouseId, current.id)
                        }
                    }
                    queueDocUpdate(current.id, mapOf("formerSpouseIds" to cleanedFormer, "marriageRecords" to cleanedRecs))
                    val updated = current.copy(formerSpouseIds = cleanedFormer, marriageRecords = cleanedRecs, updatedAt = now)
                    modifiedPersons[current.id] = (personById[current.id] ?: current) to updated
                    repairedCount++
                }
                conflict.field == "spouseId" -> {
                    val oldSpouseId = conflict.relatedPersonId.ifBlank { current.spouseId.orEmpty() }
                    val cleanedFormer = if (oldSpouseId.isNotBlank()) {
                        current.formerSpouseIds.filterNot { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it, oldSpouseId) }
                    } else current.formerSpouseIds
                    val cleanedRecs = if (oldSpouseId.isNotBlank()) {
                        current.marriageRecords.filterNot { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.spouseId, oldSpouseId) }
                    } else current.marriageRecords
                    queueDocUpdate(
                        current.id,
                        mapOf(
                            "spouseId" to null,
                            "formerSpouseIds" to cleanedFormer,
                            "marriageRecords" to cleanedRecs,
                            "maritalStatus" to "Single",
                            "marriageDate" to ""
                        )
                    )
                    val updated = current.copy(
                        spouseId = null,
                        formerSpouseIds = cleanedFormer,
                        marriageRecords = cleanedRecs,
                        maritalStatus = "Single",
                        marriageDate = "",
                        updatedAt = now
                    )
                    modifiedPersons[current.id] = (personById[current.id] ?: current) to updated
                    if (oldSpouseId.isNotBlank()) {
                        val other = modifiedPersons[oldSpouseId]?.second ?: personById[oldSpouseId]
                        val otherLinked = other != null && (
                            other.hasSpouseId(current.id) ||
                                other.marriageRecords.any { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.spouseId, current.id) } ||
                                (com.example.btproject2.engine.FamilyLinkValidator.isOrphanSinglePerson(other) && other.marriageDate.isNotBlank())
                            )
                        if (otherLinked && other != null) {
                            val cleanedOtherFormer = other.formerSpouseIds.filterNot { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it, current.id) }
                            val cleanedOtherRecs = other.marriageRecords.filterNot { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.spouseId, current.id) }
                            val newOtherSpouseId = if (com.example.btproject2.engine.FamilyLinkValidator.isSameId(other.spouseId, current.id)) null else other.spouseId
                            val newOtherStatus = if (newOtherSpouseId == null) "Single" else other.maritalStatus
                            val newOtherDate = if (newOtherSpouseId == null) "" else other.marriageDate
                            queueDocUpdate(
                                other.id,
                                mapOf(
                                    "spouseId" to newOtherSpouseId,
                                    "formerSpouseIds" to cleanedOtherFormer,
                                    "marriageRecords" to cleanedOtherRecs,
                                    "maritalStatus" to newOtherStatus,
                                    "marriageDate" to newOtherDate
                                )
                            )
                            val updatedOther = other.copy(
                                spouseId = newOtherSpouseId,
                                formerSpouseIds = cleanedOtherFormer,
                                marriageRecords = cleanedOtherRecs,
                                maritalStatus = newOtherStatus,
                                marriageDate = newOtherDate,
                                updatedAt = now
                            )
                            modifiedPersons[other.id] = (personById[other.id] ?: other) to updatedOther
                        }
                    }
                    repairedCount++
                }
                conflict.field == "maritalStatus" || conflict.type == "status_mismatch" -> {
                    val newStatus = if (current.spouseId.isNullOrBlank()) "Single" else "Married"
                    queueDocUpdate(current.id, mapOf("maritalStatus" to newStatus))
                    val updated = current.copy(maritalStatus = newStatus, updatedAt = now)
                    modifiedPersons[current.id] = (personById[current.id] ?: current) to updated
                    repairedCount++
                }
            }
        }

        if (repairedCount == 0 || pendingFieldsByDocId.isEmpty()) {
            onSuccess(0)
            return
        }

        modifiedPersons.values.forEach { (_, updated) -> updatePersonInCache(updated) }
        val writeOps = pendingFieldsByDocId.map { (docId, fields) ->
            val ref = db.collection("persons").document(docId)
            val op: (com.google.firebase.firestore.WriteBatch) -> Unit = { batch ->
                batch.set(ref, fields, SetOptions.merge())
            }
            op
        }

        commitBatchedWrites(
            writeActions = writeOps,
            chunkSize = 400,
            onSuccess = {
                modifiedPersons.values.forEach { (oldPerson, updatedPerson) ->
                    updatePersonInCache(updatedPerson)
                    CentralTreeSynchronizer.getInstance().notifyProfileEdited(
                        updatedPerson = updatedPerson,
                        previousPerson = oldPerson,
                        sourceScreen = "GuidedFamilyHelperBatch"
                    )
                }
                val batchTreeId = modifiedPersons.values.firstOrNull()?.second?.treeId
                reconcileTreeConsanguineousBirthFlags(batchTreeId, sourceScreen = "GuidedFamilyHelperBatch")
                onSuccess(repairedCount)
            },
            onFailure = { err ->
                modifiedPersons.values.forEach { (oldPerson, _) -> updatePersonInCache(oldPerson) }
                onFailure(err)
            }
        )
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // DUAL-MODE ACCOUNT VAULT CLOUD SYNCHRONIZATION (3D Flip-Safe & Binder Tabs)
    // ═══════════════════════════════════════════════════════════════════════════

    fun syncVaultFolderToCloud(folder: com.example.btproject2.models.VaultFolder) {
        try {
            val payload = mapOf(
                "id" to folder.id,
                "name" to folder.name,
                "iconEmoji" to folder.iconEmoji,
                "vaultMode" to folder.vaultMode.storageKey,
                "createdAt" to folder.createdAt
            )
            db.collection("vault_folders").document(folder.id).set(payload, SetOptions.merge())
        } catch (_: Exception) {
        }
    }

    fun deleteVaultFolderFromCloud(folderId: String) {
        try {
            db.collection("vault_folders").document(folderId).delete()
        } catch (_: Exception) {
        }
    }

    fun syncVaultAccountToCloud(account: com.example.btproject2.models.DemoAccount) {
        try {
            val encryptedPass = com.example.btproject2.utils.KinTraceCryptoEngine.encryptField(
                account.password,
                "kintrace_dual_mode_vault_2026"
            )
            val payload = mapOf(
                "id" to account.id,
                "name" to account.name,
                "roleTitle" to account.roleTitle,
                "roleBadge" to account.roleBadge,
                "email" to account.email,
                "password" to encryptedPass,
                "treeSummary" to account.treeSummary,
                "emojiIcon" to account.emojiIcon,
                "vaultMode" to account.vaultMode.storageKey,
                "folderId" to account.folderId,
                "folderName" to account.folderName
            )
            db.collection("vault_accounts").document(account.id).set(payload, SetOptions.merge())
        } catch (_: Exception) {
        }
    }

    fun deleteVaultAccountFromCloud(accountId: String) {
        try {
            db.collection("vault_accounts").document(accountId).delete()
        } catch (_: Exception) {
        }
    }

    fun fetchCloudVaultFolders(
        onSuccess: (List<com.example.btproject2.models.VaultFolder>) -> Unit,
        onFailure: (Exception) -> Unit = {}
    ) {
        db.collection("vault_folders")
            .get()
            .addOnSuccessListener { snap ->
                val folders = snap.documents.mapNotNull { doc ->
                    val id = doc.getString("id") ?: doc.id
                    val name = doc.getString("name") ?: return@mapNotNull null
                    val icon = doc.getString("iconEmoji") ?: "📁"
                    val mode = com.example.btproject2.models.VaultMode.fromKey(doc.getString("vaultMode"))
                    val createdAt = doc.getLong("createdAt") ?: System.currentTimeMillis()
                    com.example.btproject2.models.VaultFolder(
                        id = id,
                        name = name,
                        iconEmoji = icon,
                        vaultMode = mode,
                        isSystemFolder = false,
                        createdAt = createdAt
                    )
                }
                onSuccess(folders)
            }
            .addOnFailureListener { onFailure(it) }
    }

    fun fetchCloudVaultAccounts(
        onSuccess: (List<com.example.btproject2.models.DemoAccount>) -> Unit,
        onFailure: (Exception) -> Unit = {}
    ) {
        db.collection("vault_accounts")
            .get()
            .addOnSuccessListener { snap ->
                val accounts = snap.documents.mapNotNull { doc ->
                    val id = doc.getString("id") ?: doc.id
                    val name = doc.getString("name") ?: return@mapNotNull null
                    val email = doc.getString("email") ?: return@mapNotNull null
                    val roleBadge = doc.getString("roleBadge") ?: "MEMBER"
                    val roleTitle = doc.getString("roleTitle") ?: roleBadge
                    val encPass = doc.getString("password") ?: ""
                    val plainPass = com.example.btproject2.utils.KinTraceCryptoEngine.decryptField(
                        encPass,
                        "kintrace_dual_mode_vault_2026"
                    )
                    val summary = doc.getString("treeSummary") ?: "Verified Account"
                    val icon = doc.getString("emojiIcon") ?: "👤"
                    val mode = com.example.btproject2.models.VaultMode.fromKey(doc.getString("vaultMode"))
                    val folderId = doc.getString("folderId") ?: "user_personal"
                    val folderName = doc.getString("folderName") ?: "Personal Accounts"
                    com.example.btproject2.models.DemoAccount(
                        id = id,
                        name = name,
                        roleTitle = roleTitle,
                        roleBadge = roleBadge,
                        email = email,
                        password = plainPass,
                        treeSummary = summary,
                        emojiIcon = icon,
                        badgeColorRes = com.example.btproject2.R.color.gold_accent,
                        vaultMode = mode,
                        folderId = folderId,
                        folderName = folderName,
                        isCustomAccount = true
                    )
                }
                onSuccess(accounts)
            }
            .addOnFailureListener { onFailure(it) }
    }

    fun listenToCloudVault(
        onFoldersUpdate: (List<com.example.btproject2.models.VaultFolder>) -> Unit,
        onAccountsUpdate: (List<com.example.btproject2.models.DemoAccount>) -> Unit
    ): Pair<ListenerRegistration, ListenerRegistration> {
        val folderReg = db.collection("vault_folders")
            .addSnapshotListener { snap, _ ->
                if (snap != null) {
                    val folders = snap.documents.mapNotNull { doc ->
                        val id = doc.getString("id") ?: doc.id
                        val name = doc.getString("name") ?: return@mapNotNull null
                        val icon = doc.getString("iconEmoji") ?: "📁"
                        val mode = com.example.btproject2.models.VaultMode.fromKey(doc.getString("vaultMode"))
                        val createdAt = doc.getLong("createdAt") ?: System.currentTimeMillis()
                        com.example.btproject2.models.VaultFolder(
                            id = id,
                            name = name,
                            iconEmoji = icon,
                            vaultMode = mode,
                            isSystemFolder = false,
                            createdAt = createdAt
                        )
                    }
                    onFoldersUpdate(folders)
                }
            }

        val accountReg = db.collection("vault_accounts")
            .addSnapshotListener { snap, _ ->
                if (snap != null) {
                    val accounts = snap.documents.mapNotNull { doc ->
                        val id = doc.getString("id") ?: doc.id
                        val name = doc.getString("name") ?: return@mapNotNull null
                        val email = doc.getString("email") ?: return@mapNotNull null
                        val roleBadge = doc.getString("roleBadge") ?: "MEMBER"
                        val roleTitle = doc.getString("roleTitle") ?: roleBadge
                        val encPass = doc.getString("password") ?: ""
                        val plainPass = com.example.btproject2.utils.KinTraceCryptoEngine.decryptField(
                            encPass,
                            "kintrace_dual_mode_vault_2026"
                        )
                        val summary = doc.getString("treeSummary") ?: "Verified Account"
                        val icon = doc.getString("emojiIcon") ?: "👤"
                        val mode = com.example.btproject2.models.VaultMode.fromKey(doc.getString("vaultMode"))
                        val folderId = doc.getString("folderId") ?: "user_personal"
                        val folderName = doc.getString("folderName") ?: "Personal Accounts"
                        com.example.btproject2.models.DemoAccount(
                            id = id,
                            name = name,
                            roleTitle = roleTitle,
                            roleBadge = roleBadge,
                            email = email,
                            password = plainPass,
                            treeSummary = summary,
                            emojiIcon = icon,
                            badgeColorRes = com.example.btproject2.R.color.gold_accent,
                            vaultMode = mode,
                            folderId = folderId,
                            folderName = folderName,
                            isCustomAccount = true
                        )
                    }
                    onAccountsUpdate(accounts)
                }
            }

        return folderReg to accountReg
    }

    // ══════════════════════════════════════════════════════════════
    // PRIVACY & ACCESS VAULT (SMART INVITE KEYS, SECURITY LOG, BACKUP STEWARD & ADMIN RECOVERY)
    // ══════════════════════════════════════════════════════════════

    /**
     * Reads the active InviteCodeRecord for [tree] WITHOUT resetting its expiry, usage limit,
     * usage count, or paused/revoked status. Only generates a new record if none exists yet.
     */
    fun ensureInviteCodeExistsWithoutReset(
        tree: FamilyTree,
        actorUid: String,
        onSuccess: (InviteCodeRecord) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        if (tree.id.isBlank()) {
            onFailure(IllegalArgumentException("Tree ID cannot be blank"))
            return
        }
        val existingCode = normalizeInviteCode(tree.inviteCode)
        if (existingCode.length == 6) {
            db.collection("inviteCodes").document(existingCode).get()
                .addOnSuccessListener { doc ->
                    val record = doc.toObject(InviteCodeRecord::class.java)
                    if (record != null) {
                        onSuccess(record)
                    } else {
                        val backfilled = InviteCodeRecord(
                            code = existingCode,
                            treeId = tree.id,
                            treeName = tree.name,
                            createdBy = tree.ownerId.ifBlank { actorUid },
                            createdAt = System.currentTimeMillis(),
                            expiresAt = 0L,
                            usageLimit = 0,
                            usageCount = 0,
                            status = InviteCodeRecord.STATUS_ACTIVE
                        )
                        saveInviteCodeRecord(
                            record = backfilled,
                            onSuccess = { onSuccess(backfilled) },
                            onFailure = onFailure
                        )
                    }
                }
                .addOnFailureListener(onFailure)
            return
        }

        val freshCode = normalizeInviteCode(generateInviteCode())
        val freshRecord = InviteCodeRecord(
            code = freshCode,
            treeId = tree.id,
            treeName = tree.name,
            createdBy = tree.ownerId.ifBlank { actorUid },
            createdAt = System.currentTimeMillis(),
            expiresAt = 0L,
            usageLimit = 0,
            usageCount = 0,
            status = InviteCodeRecord.STATUS_ACTIVE
        )
        updateTreeInviteCode(tree.id, freshCode, tree.name, freshRecord.createdBy)
        saveInviteCodeRecord(
            record = freshRecord,
            onSuccess = { onSuccess(freshRecord) },
            onFailure = onFailure
        )
    }

    /**
     * Updates expiry, usage limit, or active/paused status on an existing invite key.
     */
    fun updateInviteCodePolicy(
        record: InviteCodeRecord,
        onSuccess: (InviteCodeRecord) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        val cleanCode = normalizeInviteCode(record.code)
        if (cleanCode.length != 6) {
            onFailure(IllegalArgumentException("Invite code must be 6 characters"))
            return
        }
        val updated = record.copy(code = cleanCode)
        db.collection("inviteCodes").document(cleanCode)
            .set(updated, SetOptions.merge())
            .addOnSuccessListener { onSuccess(updated) }
            .addOnFailureListener(onFailure)
    }

    /**
     * Marks any old invite code for [tree] as revoked and mints a fresh 6-character code,
     * preserving the chosen expiry & max-uses policy.
     */
    fun regenerateTreeInviteCode(
        tree: FamilyTree,
        actorUid: String,
        expiresAt: Long,
        usageLimit: Int,
        onSuccess: (InviteCodeRecord) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        val oldCode = normalizeInviteCode(tree.inviteCode)
        if (oldCode.isNotBlank()) {
            db.collection("inviteCodes").document(oldCode)
                .set(mapOf("status" to InviteCodeRecord.STATUS_REVOKED), SetOptions.merge())
        }
        val newCode = normalizeInviteCode(generateInviteCode())
        val newRecord = InviteCodeRecord(
            code = newCode,
            treeId = tree.id,
            treeName = tree.name,
            createdBy = actorUid.ifBlank { tree.ownerId },
            createdAt = System.currentTimeMillis(),
            expiresAt = expiresAt,
            usageLimit = usageLimit.coerceAtLeast(0),
            usageCount = 0,
            status = InviteCodeRecord.STATUS_ACTIVE
        )
        db.collection("trees").document(tree.id)
            .set(mapOf("inviteCode" to newCode, "updatedAt" to System.currentTimeMillis()), SetOptions.merge())
            .addOnSuccessListener {
                saveInviteCodeRecord(
                    record = newRecord,
                    onSuccess = { onSuccess(newRecord) },
                    onFailure = onFailure
                )
            }
            .addOnFailureListener(onFailure)
    }

    /**
     * Records a plain-English security or access activity event for [treeId].
     */
    fun logSecurityEvent(
        treeId: String,
        actorUid: String,
        actorName: String,
        action: String,
        detail: String,
        severity: String = "info"
    ) {
        if (treeId.isBlank()) return
        val docRef = db.collection("tree_security_logs").document()
        val entry = TreeSecurityLogEntry(
            id = docRef.id,
            treeId = treeId,
            actorUid = actorUid,
            actorName = actorName.ifBlank { "Family Member" },
            action = action,
            detail = detail,
            severity = severity,
            timestamp = System.currentTimeMillis()
        )
        docRef.set(entry)
    }

    fun getSecurityLogs(
        treeId: String,
        limitCount: Long = 50L,
        onSuccess: (List<TreeSecurityLogEntry>) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        if (treeId.isBlank()) {
            onSuccess(emptyList())
            return
        }
        db.collection("tree_security_logs")
            .whereEqualTo("treeId", treeId)
            .get()
            .addOnSuccessListener { snap ->
                val list = snap.documents
                    .mapNotNull { doc ->
                        doc.toObject(TreeSecurityLogEntry::class.java)?.copy(id = doc.id)
                    }
                    .sortedByDescending { it.timestamp }
                    .take(limitCount.toInt())
                onSuccess(list)
            }
            .addOnFailureListener(onFailure)
    }

    fun appointBackupSteward(
        privacy: PrivacySettings,
        steward: TreeMember,
        actorUid: String,
        actorName: String,
        onSuccess: (PrivacySettings) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        val updated = privacy.copy(
            backupStewardUserId = steward.userId,
            backupStewardName = steward.userName.ifBlank { steward.userEmail },
            backupStewardEmail = steward.userEmail,
            recoveryRequestedByUid = "",
            recoveryRequestedByName = "",
            recoveryRequestedAt = 0L,
            recoveryExpiresAt = 0L
        )
        savePrivacySettings(
            updated,
            onSuccess = {
                logSecurityEvent(
                    treeId = privacy.treeId,
                    actorUid = actorUid,
                    actorName = actorName,
                    action = "Backup Steward Appointed",
                    detail = "${updated.backupStewardName} was chosen as trusted Backup Steward.",
                    severity = "warn"
                )
                onSuccess(updated)
            },
            onFailure = onFailure
        )
    }

    fun clearBackupSteward(
        privacy: PrivacySettings,
        actorUid: String,
        actorName: String,
        onSuccess: (PrivacySettings) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        val previousName = privacy.backupStewardName
        val updated = privacy.copy(
            backupStewardUserId = "",
            backupStewardName = "",
            backupStewardEmail = "",
            recoveryRequestedByUid = "",
            recoveryRequestedByName = "",
            recoveryRequestedAt = 0L,
            recoveryExpiresAt = 0L
        )
        savePrivacySettings(
            updated,
            onSuccess = {
                logSecurityEvent(
                    treeId = privacy.treeId,
                    actorUid = actorUid,
                    actorName = actorName,
                    action = "Backup Steward Removed",
                    detail = if (previousName.isNotBlank()) "$previousName removed as Backup Steward." else "Backup Steward cleared.",
                    severity = "info"
                )
                onSuccess(updated)
            },
            onFailure = onFailure
        )
    }

    fun requestStewardshipRecovery(
        tree: FamilyTree,
        privacy: PrivacySettings,
        requesterUid: String,
        requesterName: String,
        onSuccess: (PrivacySettings) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        if (privacy.backupStewardUserId != requesterUid || requesterUid.isBlank()) {
            onFailure(IllegalStateException("Only the appointed Backup Steward can request stewardship recovery."))
            return
        }
        val now = System.currentTimeMillis()
        val expiresAt = now + com.example.btproject2.utils.TreePrivacyPolicyEngine.STEWARDSHIP_COOLDOWN_MS
        val updated = privacy.copy(
            recoveryRequestedByUid = requesterUid,
            recoveryRequestedByName = requesterName.ifBlank { privacy.backupStewardName },
            recoveryRequestedAt = now,
            recoveryExpiresAt = expiresAt
        )
        savePrivacySettings(
            updated,
            onSuccess = {
                logSecurityEvent(
                    treeId = tree.id,
                    actorUid = requesterUid,
                    actorName = updated.recoveryRequestedByName,
                    action = "7-Day Stewardship Recovery Started",
                    detail = "${updated.recoveryRequestedByName} requested lost-owner stewardship recovery. Owner has 7 days to cancel with PIN.",
                    severity = "urgent"
                )
                // Blast urgent high-priority alert to primary Owner and all Co-Owners
                val recipients = linkedSetOf<String>().apply {
                    if (tree.ownerId.isNotBlank()) add(tree.ownerId)
                    tree.coOwnerIds.filter { it.isNotBlank() }.forEach { add(it) }
                }
                recipients.forEach { targetOwnerUid ->
                    addNotification(
                        treeId = tree.id,
                        userId = targetOwnerUid,
                        title = "Urgent: 7-Day Recovery Requested",
                        message = "${updated.recoveryRequestedByName} started a 7-day stewardship recovery on ${tree.name}. If your account is still safe, open Privacy & Access and cancel with your Security PIN.",
                        type = "stewardship_recovery_urgent",
                        targetId = requesterUid,
                        onSuccess = {},
                        onFailure = {}
                    )
                }
                onSuccess(updated)
            },
            onFailure = onFailure
        )
    }

    fun cancelStewardshipRecovery(
        tree: FamilyTree,
        privacy: PrivacySettings,
        actorUid: String,
        actorName: String,
        onSuccess: (PrivacySettings) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        val requesterName = privacy.recoveryRequestedByName
        val updated = privacy.copy(
            recoveryRequestedByUid = "",
            recoveryRequestedByName = "",
            recoveryRequestedAt = 0L,
            recoveryExpiresAt = 0L
        )
        savePrivacySettings(
            updated,
            onSuccess = {
                logSecurityEvent(
                    treeId = tree.id,
                    actorUid = actorUid,
                    actorName = actorName,
                    action = "Recovery Cancelled by Owner",
                    detail = "Owner verified Security PIN and stopped stewardship recovery" +
                        if (requesterName.isNotBlank()) " from $requesterName." else ".",
                    severity = "warn"
                )
                onSuccess(updated)
            },
            onFailure = onFailure
        )
    }

    fun completeStewardshipRecoveryIfElapsed(
        tree: FamilyTree,
        privacy: PrivacySettings,
        stewardUid: String,
        stewardName: String,
        onSuccess: () -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        if (!com.example.btproject2.utils.TreePrivacyPolicyEngine.isRecoveryReadyToComplete(privacy) ||
            privacy.backupStewardUserId != stewardUid
        ) {
            onFailure(IllegalStateException("The 7-day safety waiting period has not elapsed yet."))
            return
        }
        val oldOwnerId = tree.ownerId
        val newCoOwners = (tree.coOwnerIds - stewardUid).distinct()
        db.collection("trees").document(tree.id)
            .set(
                mapOf(
                    "ownerId" to stewardUid,
                    "coOwnerIds" to newCoOwners,
                    "updatedAt" to System.currentTimeMillis()
                ),
                SetOptions.merge()
            )
            .addOnSuccessListener {
                // Demote lost/old owner membership record if present, promote steward to Owner
                db.collection("tree_members")
                    .whereEqualTo("treeId", tree.id)
                    .get()
                    .addOnSuccessListener { snap ->
                        val batch = db.batch()
                        for (doc in snap.documents) {
                            val uid = doc.getString("userId").orEmpty()
                            if (uid == stewardUid) {
                                batch.set(doc.reference, mapOf("role" to "Owner", "status" to "Approved"), SetOptions.merge())
                            } else if (uid == oldOwnerId && oldOwnerId.isNotBlank()) {
                                batch.set(doc.reference, mapOf("role" to "Viewer", "status" to "Approved"), SetOptions.merge())
                            }
                        }
                        batch.commit()
                    }
                val clearedPrivacy = privacy.copy(
                    backupStewardUserId = "",
                    backupStewardName = "",
                    backupStewardEmail = "",
                    recoveryRequestedByUid = "",
                    recoveryRequestedByName = "",
                    recoveryRequestedAt = 0L,
                    recoveryExpiresAt = 0L
                )
                savePrivacySettings(clearedPrivacy, onSuccess = {}, onFailure = {})
                logSecurityEvent(
                    treeId = tree.id,
                    actorUid = stewardUid,
                    actorName = stewardName,
                    action = "Stewardship Recovery Completed",
                    detail = "$stewardName completed the 7-day safety countdown and became primary Owner.",
                    severity = "urgent"
                )
                CentralTreeSynchronizer.getInstance().notifyMemberAccessChanged(tree.id, stewardUid, "ownership_recovered")
                onSuccess()
            }
            .addOnFailureListener(onFailure)
    }

    fun transferTreeOwnership(
        tree: FamilyTree,
        privacy: PrivacySettings,
        newOwner: TreeMember,
        oldOwnerUid: String,
        oldOwnerName: String,
        onSuccess: () -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        if (tree.id.isBlank() || newOwner.userId.isBlank()) {
            onFailure(IllegalArgumentException("Select a valid family member to transfer ownership."))
            return
        }
        val updatedCoOwners = (tree.coOwnerIds - newOwner.userId).distinct()
        db.collection("trees").document(tree.id)
            .set(
                mapOf(
                    "ownerId" to newOwner.userId,
                    "coOwnerIds" to updatedCoOwners,
                    "updatedAt" to System.currentTimeMillis()
                ),
                SetOptions.merge()
            )
            .addOnSuccessListener {
                db.collection("tree_members")
                    .whereEqualTo("treeId", tree.id)
                    .get()
                    .addOnSuccessListener { snap ->
                        val batch = db.batch()
                        var oldOwnerMemberExists = false
                        for (doc in snap.documents) {
                            val uid = doc.getString("userId").orEmpty()
                            if (uid == newOwner.userId) {
                                batch.set(doc.reference, mapOf("role" to "Owner", "status" to "Approved"), SetOptions.merge())
                            } else if (uid == oldOwnerUid) {
                                oldOwnerMemberExists = true
                                batch.set(doc.reference, mapOf("role" to "Editor", "status" to "Approved"), SetOptions.merge())
                            }
                        }
                        if (!oldOwnerMemberExists && oldOwnerUid.isNotBlank()) {
                            val ref = db.collection("tree_members").document("${tree.id}_$oldOwnerUid")
                            batch.set(
                                ref,
                                TreeMember(
                                    id = "${tree.id}_$oldOwnerUid",
                                    treeId = tree.id,
                                    userId = oldOwnerUid,
                                    userName = oldOwnerName.ifBlank { "Former Owner" },
                                    userEmail = "",
                                    role = "Editor",
                                    status = "Approved"
                                )
                            )
                        }
                        batch.commit()
                            .addOnSuccessListener {
                                val nextPrivacy = if (privacy.backupStewardUserId == newOwner.userId) {
                                    privacy.copy(
                                        backupStewardUserId = "",
                                        backupStewardName = "",
                                        backupStewardEmail = "",
                                        recoveryRequestedByUid = "",
                                        recoveryRequestedByName = "",
                                        recoveryRequestedAt = 0L,
                                        recoveryExpiresAt = 0L
                                    )
                                } else {
                                    privacy.copy(
                                        recoveryRequestedByUid = "",
                                        recoveryRequestedByName = "",
                                        recoveryRequestedAt = 0L,
                                        recoveryExpiresAt = 0L
                                    )
                                }
                                savePrivacySettings(nextPrivacy, onSuccess = {}, onFailure = {})
                                logSecurityEvent(
                                    treeId = tree.id,
                                    actorUid = oldOwnerUid,
                                    actorName = oldOwnerName,
                                    action = "Ownership Transferred",
                                    detail = "Primary ownership handed over to ${newOwner.userName.ifBlank { newOwner.userEmail }}.",
                                    severity = "warn"
                                )
                                CentralTreeSynchronizer.getInstance().notifyMemberAccessChanged(
                                    treeId = tree.id,
                                    targetUserId = newOwner.userId,
                                    action = "ownership_transferred"
                                )
                                onSuccess()
                            }
                            .addOnFailureListener(onFailure)
                    }
                    .addOnFailureListener(onFailure)
            }
            .addOnFailureListener(onFailure)
    }

    /**
     * Real-time listener for tree members (approved + pending requests) for live green indicator badges.
     */
    fun listenToTreeMembersLive(
        treeId: String,
        onUpdate: (List<TreeMember>) -> Unit,
        onError: (Exception) -> Unit = {}
    ): com.google.firebase.firestore.ListenerRegistration? {
        if (treeId.isBlank()) return null
        return db.collection("tree_members")
            .whereEqualTo("treeId", treeId)
            .addSnapshotListener { snap, err ->
                if (err != null) {
                    onError(err)
                    return@addSnapshotListener
                }
                if (snap != null) {
                    val list = snap.documents.mapNotNull { doc ->
                        doc.toObject(TreeMember::class.java)?.let { m ->
                            if (m.id.isBlank()) m.copy(id = doc.id) else m
                        }
                    }
                    onUpdate(list)
                }
            }
    }

    /**
     * Submits a Lost / Hacked Owner Recovery ticket for System Admin review when no Backup Steward
     * is available or able to recover the account cleanly.
     */
    fun submitLostOwnerAdminTicket(
        ticket: OwnershipRecoveryTicket,
        onSuccess: (OwnershipRecoveryTicket) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        if (ticket.treeId.isBlank() || ticket.requesterUid.isBlank()) {
            onFailure(IllegalArgumentException("Tree ID and requester are required."))
            return
        }
        val docRef = db.collection("ownership_recovery_tickets").document()
        val finalized = ticket.copy(
            id = docRef.id,
            status = "Pending",
            createdAt = System.currentTimeMillis()
        )
        docRef.set(finalized)
            .addOnSuccessListener {
                logSecurityEvent(
                    treeId = finalized.treeId,
                    actorUid = finalized.requesterUid,
                    actorName = finalized.requesterName,
                    action = "Admin Recovery Ticket Submitted",
                    detail = "${finalized.requesterName} submitted an account-recovery ticket for Admin verification.",
                    severity = "urgent"
                )
                onSuccess(finalized)
            }
            .addOnFailureListener(onFailure)
    }

    fun getPendingOwnershipRecoveryTickets(
        onSuccess: (List<OwnershipRecoveryTicket>) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        db.collection("ownership_recovery_tickets")
            .whereEqualTo("status", "Pending")
            .get()
            .addOnSuccessListener { snap ->
                val list = snap.documents
                    .mapNotNull { doc ->
                        doc.toObject(OwnershipRecoveryTicket::class.java)?.copy(id = doc.id)
                    }
                    .sortedByDescending { it.createdAt }
                onSuccess(list)
            }
            .addOnFailureListener(onFailure)
    }

    fun resolveOwnershipRecoveryTicket(
        ticket: OwnershipRecoveryTicket,
        approve: Boolean,
        adminEmail: String,
        onSuccess: () -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        val now = System.currentTimeMillis()
        val newStatus = if (approve) "Approved" else "Rejected"
        if (!approve) {
            db.collection("ownership_recovery_tickets").document(ticket.id)
                .set(
                    mapOf("status" to newStatus, "reviewedAt" to now, "reviewedBy" to adminEmail),
                    SetOptions.merge()
                )
                .addOnSuccessListener {
                    logSecurityEvent(
                        treeId = ticket.treeId,
                        actorUid = adminEmail,
                        actorName = "System Admin",
                        action = "Recovery Ticket Declined",
                        detail = "Recovery request from ${ticket.requesterName} was declined by Admin.",
                        severity = "info"
                    )
                    onSuccess()
                }
                .addOnFailureListener(onFailure)
            return
        }

        getTree(
            treeId = ticket.treeId,
            onSuccess = { tree ->
                if (tree == null) {
                    onFailure(IllegalStateException("Target family tree could not be found."))
                    return@getTree
                }
                getPrivacySettings(
                    treeId = ticket.treeId,
                    onSuccess = { privacy ->
                        val targetMember = TreeMember(
                            id = "${ticket.treeId}_${ticket.requesterUid}",
                            treeId = ticket.treeId,
                            userId = ticket.requesterUid,
                            userName = ticket.requesterName,
                            userEmail = ticket.requesterEmail,
                            role = "Owner",
                            status = "Approved"
                        )
                        transferTreeOwnership(
                            tree = tree,
                            privacy = privacy,
                            newOwner = targetMember,
                            oldOwnerUid = tree.ownerId,
                            oldOwnerName = "Previous Owner",
                            onSuccess = {
                                db.collection("ownership_recovery_tickets").document(ticket.id)
                                    .set(
                                        mapOf("status" to "Approved", "reviewedAt" to now, "reviewedBy" to adminEmail),
                                        SetOptions.merge()
                                    )
                                    .addOnSuccessListener { onSuccess() }
                                    .addOnFailureListener { onSuccess() }
                            },
                            onFailure = onFailure
                        )
                    },
                    onFailure = onFailure
                )
            },
            onFailure = onFailure
        )
    }

    // ══════════════════════════════════════════════════════════════
    // FAMILY MOMENTS PRIVATE JOURNAL (trees/{treeId}/moments)
    // ══════════════════════════════════════════════════════════════

    private fun momentsCollection(treeId: String) =
        db.collection("trees").document(treeId).collection("moments")

    private fun documentToFamilyMoment(doc: com.google.firebase.firestore.DocumentSnapshot): FamilyMoment? {
        if (!doc.exists()) return null
        val data = doc.data ?: return null

        val photosRaw = data["photos"] as? List<*> ?: emptyList<Any>()
        val photos = photosRaw.mapNotNull { item ->
            val m = item as? Map<*, *> ?: return@mapNotNull null
            MomentPhoto(
                id = (m["id"] as? String).orEmpty(),
                photoUrl = (m["photoUrl"] as? String).orEmpty(),
                photoBase64 = (m["photoBase64"] as? String).orEmpty(),
                width = (m["width"] as? Number)?.toInt() ?: 0,
                height = (m["height"] as? Number)?.toInt() ?: 0,
                sizeKb = (m["sizeKb"] as? Number)?.toInt() ?: 0
            )
        }

        val commentsRaw = data["comments"] as? List<*> ?: emptyList<Any>()
        val comments = commentsRaw.mapNotNull { item ->
            val m = item as? Map<*, *> ?: return@mapNotNull null
            MomentComment(
                id = (m["id"] as? String).orEmpty(),
                authorUserId = (m["authorUserId"] as? String).orEmpty(),
                authorPersonId = (m["authorPersonId"] as? String).orEmpty(),
                authorName = (m["authorName"] as? String).orEmpty(),
                text = (m["text"] as? String).orEmpty(),
                createdAt = (m["createdAt"] as? Number)?.toLong() ?: 0L
            )
        }

        val reactionsRaw = data["reactions"] as? Map<*, *> ?: emptyMap<Any, Any>()
        val reactions = reactionsRaw.entries.mapNotNull { (k, v) ->
            val ks = k as? String ?: return@mapNotNull null
            val vs = v as? String ?: return@mapNotNull null
            ks to vs
        }.toMap()

        val namesRaw = data["reactionNames"] as? Map<*, *> ?: emptyMap<Any, Any>()
        val reactionNames = namesRaw.entries.mapNotNull { (k, v) ->
            val ks = k as? String ?: return@mapNotNull null
            val vs = v as? String ?: return@mapNotNull null
            ks to vs
        }.toMap()

        val taggedPersonIds = (data["taggedPersonIds"] as? List<*>)
            ?.filterIsInstance<String>()
            ?.filter { it.isNotBlank() }
            ?: emptyList()

        return FamilyMoment(
            id = doc.id,
            treeId = (data["treeId"] as? String).orEmpty(),
            authorUserId = (data["authorUserId"] as? String).orEmpty(),
            authorPersonId = (data["authorPersonId"] as? String).orEmpty(),
            authorName = (data["authorName"] as? String).orEmpty(),
            authorRole = (data["authorRole"] as? String)?.ifBlank { "Member" } ?: "Member",
            occasion = (data["occasion"] as? String)?.ifBlank { FamilyMoment.OCCASION_REUNION } ?: FamilyMoment.OCCASION_REUNION,
            caption = (data["caption"] as? String).orEmpty(),
            place = (data["place"] as? String).orEmpty(),
            momentDateLabel = (data["momentDateLabel"] as? String).orEmpty(),
            createdAt = (data["createdAt"] as? Number)?.toLong() ?: 0L,
            photos = photos,
            taggedPersonIds = taggedPersonIds,
            reactions = reactions,
            reactionNames = reactionNames,
            comments = comments
        )
    }

    private fun familyMomentToMap(moment: FamilyMoment, savedId: String): HashMap<String, Any> {
        val photoMaps = moment.photos.map { p ->
            hashMapOf<String, Any>(
                "id" to p.id,
                "photoUrl" to p.photoUrl,
                "photoBase64" to p.photoBase64,
                "width" to p.width,
                "height" to p.height,
                "sizeKb" to p.sizeKb
            )
        }
        val commentMaps = moment.comments.map { c ->
            hashMapOf<String, Any>(
                "id" to c.id,
                "authorUserId" to c.authorUserId,
                "authorPersonId" to c.authorPersonId,
                "authorName" to c.authorName,
                "text" to c.text,
                "createdAt" to c.createdAt
            )
        }
        return hashMapOf(
            "id" to savedId,
            "treeId" to moment.treeId,
            "authorUserId" to moment.authorUserId,
            "authorPersonId" to moment.authorPersonId,
            "authorName" to moment.authorName,
            "authorRole" to moment.authorRole,
            "occasion" to moment.occasion,
            "caption" to moment.caption,
            "place" to moment.place,
            "momentDateLabel" to moment.momentDateLabel,
            "createdAt" to moment.createdAt,
            "photos" to photoMaps,
            "taggedPersonIds" to moment.taggedPersonIds.distinct(),
            "reactions" to moment.reactions,
            "reactionNames" to moment.reactionNames,
            "comments" to commentMaps
        )
    }

    fun listenToTreeMoments(
        treeId: String,
        limit: Int = 15,
        onUpdate: (List<FamilyMoment>) -> Unit,
        onError: (Exception) -> Unit = {}
    ): ListenerRegistration? {
        if (treeId.isBlank()) {
            onUpdate(emptyList())
            return null
        }
        return momentsCollection(treeId)
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .limit(limit.toLong())
            .addSnapshotListener { snap, err ->
                if (err != null) {
                    onError(err)
                    return@addSnapshotListener
                }
                val list = snap?.documents?.mapNotNull { documentToFamilyMoment(it) } ?: emptyList()
                onUpdate(list)
            }
    }

    fun loadOlderTreeMoments(
        treeId: String,
        beforeTimestamp: Long,
        limit: Int = 15,
        onSuccess: (List<FamilyMoment>) -> Unit,
        onFailure: (Exception) -> Unit = {}
    ) {
        if (treeId.isBlank()) {
            onSuccess(emptyList())
            return
        }
        momentsCollection(treeId)
            .whereLessThan("createdAt", beforeTimestamp)
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .limit(limit.toLong())
            .get()
            .addOnSuccessListener { snap ->
                val list = snap.documents.mapNotNull { documentToFamilyMoment(it) }
                onSuccess(list)
            }
            .addOnFailureListener { onFailure(it) }
    }

    fun getTreeMomentsCount(
        treeId: String,
        onSuccess: (Int) -> Unit,
        onFailure: (Exception) -> Unit = {}
    ) {
        if (treeId.isBlank()) {
            onSuccess(0)
            return
        }
        momentsCollection(treeId)
            .get()
            .addOnSuccessListener { snap -> onSuccess(snap.size()) }
            .addOnFailureListener { onFailure(it) }
    }

    fun getMomentsForPerson(
        treeId: String,
        personId: String,
        limit: Int = 20,
        onSuccess: (List<FamilyMoment>) -> Unit,
        onFailure: (Exception) -> Unit = {}
    ) {
        if (treeId.isBlank() || personId.isBlank()) {
            onSuccess(emptyList())
            return
        }
        // Single-field arrayContains avoids requiring a Firestore composite index; sorted cleanly in Kotlin.
        momentsCollection(treeId)
            .whereArrayContains("taggedPersonIds", personId)
            .get()
            .addOnSuccessListener { snap ->
                val sorted = snap.documents
                    .mapNotNull { documentToFamilyMoment(it) }
                    .sortedByDescending { it.createdAt }
                    .take(limit)
                onSuccess(sorted)
            }
            .addOnFailureListener { onFailure(it) }
    }

    fun createFamilyMoment(
        moment: FamilyMoment,
        treeName: String = "",
        onSuccess: (String) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        if (moment.treeId.isBlank()) {
            onFailure(IllegalArgumentException("Active tree ID is missing."))
            return
        }
        if (!com.example.btproject2.utils.FamilyMomentPolicy.isPayloadWithinCloudSafetyCap(moment.photos)) {
            onFailure(IllegalArgumentException("Selected photos exceed the cloud document size cap. Try fewer or smaller photos."))
            return
        }

        val docRef = momentsCollection(moment.treeId).document()
        val savedMoment = moment.copy(
            id = docRef.id,
            createdAt = if (moment.createdAt > 0L) moment.createdAt else System.currentTimeMillis()
        )
        val payload = familyMomentToMap(savedMoment, docRef.id)

        docRef.set(payload)
            .addOnSuccessListener {
                val photoWord = "${savedMoment.photos.size} photo${if (savedMoment.photos.size == 1) "" else "s"}"
                val displayAuthor = savedMoment.authorName.ifBlank { "A family member" }
                val summaryPlace = if (savedMoment.place.isNotBlank()) " in ${savedMoment.place}" else ""

                logActivity(
                    treeId = savedMoment.treeId,
                    userId = savedMoment.authorUserId,
                    userName = displayAuthor,
                    type = "MOMENT_SHARED",
                    description = "Shared a ${savedMoment.occasion} Family Moment$summaryPlace ($photoWord)",
                    targetId = docRef.id,
                    targetName = savedMoment.occasion
                )

                fanOutMomentNotification(
                    treeId = savedMoment.treeId,
                    treeName = treeName,
                    moment = savedMoment,
                    senderUserId = savedMoment.authorUserId,
                    title = "📸 New ${savedMoment.occasion} Moment in ${treeName.ifBlank { "your clan" }}",
                    message = "$displayAuthor shared $photoWord${if (savedMoment.caption.isNotBlank()) ": \"${savedMoment.caption.take(100)}\"" else ""}"
                )

                CentralTreeSynchronizer.getInstance().notifyMomentChanged(
                    treeId = savedMoment.treeId,
                    momentId = docRef.id,
                    taggedPersonIds = savedMoment.taggedPersonIds,
                    sourceScreen = "FamilyMoments"
                )
                onSuccess(docRef.id)
            }
            .addOnFailureListener { onFailure(it) }
    }

    fun toggleMomentReaction(
        treeId: String,
        momentId: String,
        userId: String,
        displayFirstName: String,
        reactionType: String,
        onSuccess: (FamilyMoment) -> Unit = {},
        onFailure: (Exception) -> Unit = {}
    ) {
        if (treeId.isBlank() || momentId.isBlank() || userId.isBlank()) return
        val docRef = momentsCollection(treeId).document(momentId)
        db.runTransaction { tx ->
            val snap = tx.get(docRef)
            val current = documentToFamilyMoment(snap)
                ?: throw IllegalStateException("Moment no longer exists.")
            val (nextReactions, nextNames) = com.example.btproject2.utils.FamilyMomentPolicy.applyReactionToggle(
                currentReactions = current.reactions,
                currentNames = current.reactionNames,
                userId = userId,
                displayFirstName = displayFirstName,
                reactionType = reactionType
            )
            tx.update(
                docRef,
                mapOf(
                    "reactions" to nextReactions,
                    "reactionNames" to nextNames
                )
            )
            current.copy(reactions = nextReactions, reactionNames = nextNames)
        }.addOnSuccessListener { updated ->
            CentralTreeSynchronizer.getInstance().notifyMomentChanged(
                treeId = treeId,
                momentId = momentId,
                taggedPersonIds = updated.taggedPersonIds,
                sourceScreen = "FamilyMomentsReaction"
            )
            onSuccess(updated)
        }.addOnFailureListener { onFailure(it) }
    }

    fun addMomentComment(
        treeId: String,
        momentId: String,
        comment: MomentComment,
        onSuccess: (FamilyMoment) -> Unit = {},
        onFailure: (Exception) -> Unit = {}
    ) {
        if (treeId.isBlank() || momentId.isBlank() || comment.text.isBlank()) return
        val cleanComment = comment.copy(
            id = comment.id.ifBlank { "mc_${System.currentTimeMillis()}" },
            text = comment.text.trim().take(com.example.btproject2.utils.FamilyMomentPolicy.MAX_COMMENT_LENGTH),
            createdAt = if (comment.createdAt > 0L) comment.createdAt else System.currentTimeMillis()
        )
        val docRef = momentsCollection(treeId).document(momentId)
        db.runTransaction { tx ->
            val snap = tx.get(docRef)
            val current = documentToFamilyMoment(snap)
                ?: throw IllegalStateException("Moment no longer exists.")
            val nextComments = current.comments + cleanComment
            val serialized = nextComments.map { c ->
                hashMapOf<String, Any>(
                    "id" to c.id,
                    "authorUserId" to c.authorUserId,
                    "authorPersonId" to c.authorPersonId,
                    "authorName" to c.authorName,
                    "text" to c.text,
                    "createdAt" to c.createdAt
                )
            }
            tx.update(docRef, "comments", serialized)
            current.copy(comments = nextComments)
        }.addOnSuccessListener { updated ->
            if (updated.authorUserId.isNotBlank() && updated.authorUserId != cleanComment.authorUserId) {
                addNotification(
                    treeId = treeId,
                    userId = updated.authorUserId,
                    title = "💬 ${cleanComment.authorName.ifBlank { "A relative" }} commented on your Moment",
                    message = "\"${cleanComment.text.take(120)}\"",
                    type = com.example.btproject2.utils.NotificationHelper.CATEGORY_MOMENTS,
                    targetId = momentId
                )
            }
            CentralTreeSynchronizer.getInstance().notifyMomentChanged(
                treeId = treeId,
                momentId = momentId,
                taggedPersonIds = updated.taggedPersonIds,
                sourceScreen = "FamilyMomentsComment"
            )
            onSuccess(updated)
        }.addOnFailureListener { onFailure(it) }
    }

    fun deleteFamilyMoment(
        treeId: String,
        momentId: String,
        taggedPersonIds: List<String> = emptyList(),
        onSuccess: () -> Unit = {},
        onFailure: (Exception) -> Unit = {}
    ) {
        if (treeId.isBlank() || momentId.isBlank()) return
        momentsCollection(treeId).document(momentId)
            .delete()
            .addOnSuccessListener {
                CentralTreeSynchronizer.getInstance().notifyMomentChanged(
                    treeId = treeId,
                    momentId = momentId,
                    taggedPersonIds = taggedPersonIds,
                    sourceScreen = "FamilyMomentsDelete"
                )
                onSuccess()
            }
            .addOnFailureListener { onFailure(it) }
    }

    private fun fanOutMomentNotification(
        treeId: String,
        treeName: String,
        moment: FamilyMoment,
        senderUserId: String,
        title: String,
        message: String
    ) {
        getTree(treeId, onSuccess = { tree ->
            val recipientIds = mutableSetOf<String>()
            tree?.ownerId?.takeIf { it.isNotBlank() }?.let { recipientIds.add(it) }
            tree?.coOwnerIds?.filter { it.isNotBlank() }?.let { recipientIds.addAll(it) }

            getTreeMembers(treeId, onSuccess = { members ->
                members.filter {
                    it.status.equals("Approved", ignoreCase = true) ||
                        it.status.equals("Role_Upgrade_Pending", ignoreCase = true)
                }.forEach { m ->
                    if (m.userId.isNotBlank()) recipientIds.add(m.userId)
                }
                recipientIds.remove(senderUserId)
                recipientIds.take(40).forEach { uid ->
                    addNotification(
                        treeId = treeId,
                        userId = uid,
                        title = title,
                        message = message,
                        type = com.example.btproject2.utils.NotificationHelper.CATEGORY_MOMENTS,
                        targetId = moment.id
                    )
                }
            }, onFailure = {
                recipientIds.remove(senderUserId)
                recipientIds.forEach { uid ->
                    addNotification(
                        treeId = treeId,
                        userId = uid,
                        title = title,
                        message = message,
                        type = com.example.btproject2.utils.NotificationHelper.CATEGORY_MOMENTS,
                        targetId = moment.id
                    )
                }
            })
        }, onFailure = {})
    }
}


