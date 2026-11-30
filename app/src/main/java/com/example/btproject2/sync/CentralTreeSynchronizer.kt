package com.example.btproject2.sync

import android.os.Handler
import android.os.Looper
import com.example.btproject2.firebase.FirestoreHelper
import com.example.btproject2.models.ClanMergeRequest
import com.example.btproject2.models.FamilyTree
import com.example.btproject2.models.Person
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The Central Synchronization Process for the Philippine family tree application (KinTrace).
 *
 * Architectural Mandates:
 * 1. Single Source of Truth:
 *    "The saved information must be the single source of truth. The back end should validate
 *    and store the final saved information. The front end should update the display only after
 *    the save is confirmed."
 *
 * 2. Targeted & Fine-Grained Propagation:
 *    "The central process should identify which member, relationship, and screens are affected
 *    by the change. It should then update only the affected parts instead of reloading everything
 *    unnecessarily."
 *
 * 3. Unsaved Work Protection:
 *    "Do not overwrite a user’s unsaved work without warning. If another screen has unsaved
 *    changes for the same member or relationship, inform the user that the information has
 *    changed and let them choose whether to review, refresh, or keep editing."
 *
 * 4. Global Scope:
 *    Applies across all current & future users, family trees, members, relationships, and screens.
 */
class CentralTreeSynchronizer private constructor() {

    companion object {
        @Volatile
        private var instance: CentralTreeSynchronizer? = null

        @JvmStatic
        fun getInstance(): CentralTreeSynchronizer {
            return instance ?: synchronized(this) {
                instance ?: CentralTreeSynchronizer().also { instance = it }
            }
        }
    }

    /**
     * Unsaved work registry preventing accidental overwrites across concurrent screens.
     */
    val unsavedWorkTracker = UnsavedWorkTracker()

    /**
     * Thread-safe list of active screen subscribers.
     */
    private val subscribers = CopyOnWriteArrayList<SyncEventListener>()

    /**
     * Recent sync event log (bounded for diagnostics and audits).
     */
    private val recentEvents = CopyOnWriteArrayList<TreeSyncEvent>()
    private val maxEventHistory = 50

    // ══════════════════════════════════════════════════════════════
    // SUBSCRIBER MANAGEMENT
    // ══════════════════════════════════════════════════════════════

    /**
     * Subscribes a screen or component to receive targeted family-tree sync events.
     */
    fun registerListener(listener: SyncEventListener) {
        // Remove existing listener with same subscriberKey to prevent duplicates
        subscribers.removeIf { it.subscriberKey == listener.subscriberKey }
        subscribers.add(listener)
    }

    /**
     * Unsubscribes a listener (typically in onStop or onDestroy).
     */
    fun unregisterListener(listener: SyncEventListener) {
        subscribers.removeIf { it.subscriberKey == listener.subscriberKey }
    }

    /**
     * Unsubscribes a listener by subscriber key.
     */
    fun unregisterListenerByKey(subscriberKey: String) {
        subscribers.removeIf { it.subscriberKey == subscriberKey }
    }

    /**
     * Clears all registered subscribers.
     */
    fun clearListeners() {
        subscribers.clear()
    }

    /**
     * Returns count of active subscribers.
     */
    val subscriberCount: Int get() = subscribers.size

    /**
     * Returns an unmodifiable snapshot of recent confirmed sync events.
     */
    fun getRecentEvents(): List<TreeSyncEvent> = recentEvents.toList()

    // ══════════════════════════════════════════════════════════════
    // UNSAVED WORK PASS-THROUGH
    // ══════════════════════════════════════════════════════════════

    fun registerUnsavedWork(
        screenKey: String,
        personId: String,
        treeId: String = "",
        description: String = "Editing profile",
        draftSnapshot: Person? = null
    ) {
        unsavedWorkTracker.registerUnsavedWork(screenKey, personId, treeId, description, draftSnapshot)
    }

    fun unregisterUnsavedWork(screenKey: String, personId: String) {
        unsavedWorkTracker.unregisterUnsavedWork(screenKey, personId)
    }

    fun clearScreenWork(screenKey: String) {
        unsavedWorkTracker.clearScreenWork(screenKey)
    }

    fun hasUnsavedWork(personId: String): Boolean = unsavedWorkTracker.hasUnsavedWork(personId)

    // ══════════════════════════════════════════════════════════════
    // CORE PUBLISHING PIPELINE (8 REQUIRED TRIGGERS)
    // ══════════════════════════════════════════════════════════════

    /**
     * 1. A user edits a family member's profile information.
     */
    fun notifyProfileEdited(
        updatedPerson: Person,
        previousPerson: Person? = null,
        sourceScreen: String = ""
    ) {
        val allPersons = FirestoreHelper.getCachedPersons(updatedPerson.treeId.ifBlank { null }).orEmpty()
        val scope = SyncScopeResolver.resolveProfileEdited(updatedPerson, previousPerson, allPersons)
        val event = TreeSyncEvent(
            changeType = SyncChangeType.PROFILE_EDITED,
            treeId = updatedPerson.treeId,
            scope = scope,
            primaryPerson = updatedPerson,
            affectedPersons = listOf(updatedPerson),
            sourceScreenDescription = sourceScreen,
            isConfirmedSave = true
        )
        publishConfirmedEvent(event)
    }

    /**
     * 2. A user adds a new family member.
     */
    fun notifyMemberAdded(
        newPerson: Person,
        sourceScreen: String = ""
    ) {
        val allPersons = FirestoreHelper.getCachedPersons(newPerson.treeId.ifBlank { null }).orEmpty()
        val scope = SyncScopeResolver.resolveMemberAdded(newPerson, allPersons)
        val event = TreeSyncEvent(
            changeType = SyncChangeType.MEMBER_ADDED,
            treeId = newPerson.treeId,
            scope = scope,
            primaryPerson = newPerson,
            affectedPersons = listOf(newPerson),
            sourceScreenDescription = sourceScreen,
            isConfirmedSave = true
        )
        publishConfirmedEvent(event)
    }

    /**
     * 3. A user adds, edits, or removes a spouse relationship.
     */
    fun notifySpouseChanged(
        personA: Person,
        personB: Person?,
        isRemoval: Boolean = false,
        extraAffectedRelatives: Set<String> = emptySet(),
        sourceScreen: String = ""
    ) {
        val scope = SyncScopeResolver.resolveSpouseChanged(personA, personB, isRemoval, extraAffectedRelatives)
        val detail = RelationshipChangeDetail(
            relationshipKind = "Spouse",
            primaryPersonId = personA.id,
            secondaryPersonId = personB?.id,
            previousValue = if (isRemoval) personB?.id else null,
            newValue = if (!isRemoval) personB?.id else null,
            isRemoval = isRemoval
        )
        val affected = listOfNotNull(personA, personB)
        val event = TreeSyncEvent(
            changeType = SyncChangeType.SPOUSE_RELATIONSHIP_CHANGED,
            treeId = personA.treeId,
            scope = scope,
            primaryPerson = personA,
            affectedPersons = affected,
            relationshipChange = detail,
            sourceScreenDescription = sourceScreen,
            isConfirmedSave = true
        )
        publishConfirmedEvent(event)
    }

    /**
     * 4. A user adds, edits, or removes a biological parent-child relationship.
     */
    fun notifyParentChildChanged(
        child: Person,
        parent: Person?,
        role: String = "parent",
        isRemoval: Boolean = false,
        extraAffectedRelatives: Set<String> = emptySet(),
        sourceScreen: String = ""
    ) {
        val scope = SyncScopeResolver.resolveParentChildChanged(
            child = child,
            parent = parent,
            role = role,
            isAdoptive = false,
            isRemoval = isRemoval,
            extraAffectedRelatives = extraAffectedRelatives
        )
        val detail = RelationshipChangeDetail(
            relationshipKind = "BiologicalParent",
            primaryPersonId = child.id,
            secondaryPersonId = parent?.id,
            previousValue = if (isRemoval) parent?.id else null,
            newValue = if (!isRemoval) parent?.id else null,
            isRemoval = isRemoval
        )
        val affected = listOfNotNull(child, parent)
        val event = TreeSyncEvent(
            changeType = SyncChangeType.PARENT_CHILD_RELATIONSHIP_CHANGED,
            treeId = child.treeId,
            scope = scope,
            primaryPerson = child,
            affectedPersons = affected,
            relationshipChange = detail,
            sourceScreenDescription = sourceScreen,
            isConfirmedSave = true
        )
        publishConfirmedEvent(event)
    }

    /**
     * 5. A user adds, edits, or removes an adoptive relationship.
     */
    fun notifyAdoptiveChanged(
        child: Person,
        parent: Person?,
        role: String = "parent",
        isRemoval: Boolean = false,
        extraAffectedRelatives: Set<String> = emptySet(),
        sourceScreen: String = ""
    ) {
        val scope = SyncScopeResolver.resolveParentChildChanged(
            child = child,
            parent = parent,
            role = role,
            isAdoptive = true,
            isRemoval = isRemoval,
            extraAffectedRelatives = extraAffectedRelatives
        )
        val detail = RelationshipChangeDetail(
            relationshipKind = "AdoptiveParent",
            primaryPersonId = child.id,
            secondaryPersonId = parent?.id,
            previousValue = if (isRemoval) parent?.id else null,
            newValue = if (!isRemoval) parent?.id else null,
            isRemoval = isRemoval
        )
        val affected = listOfNotNull(child, parent)
        val event = TreeSyncEvent(
            changeType = SyncChangeType.ADOPTIVE_RELATIONSHIP_CHANGED,
            treeId = child.treeId,
            scope = scope,
            primaryPerson = child,
            affectedPersons = affected,
            relationshipChange = detail,
            sourceScreenDescription = sourceScreen,
            isConfirmedSave = true
        )
        publishConfirmedEvent(event)
    }

    /**
     * 6. A user changes a relationship status or relationship date.
     */
    fun notifyRelationshipMetadataChanged(
        personA: Person,
        personB: Person? = null,
        metadataFields: Set<String> = setOf("maritalStatus", "marriageDate"),
        sourceScreen: String = ""
    ) {
        val scope = SyncScopeResolver.resolveRelationshipMetadataChanged(personA, personB, metadataFields)
        val detail = RelationshipChangeDetail(
            relationshipKind = "RelationshipMetadata",
            primaryPersonId = personA.id,
            secondaryPersonId = personB?.id,
            newValue = personA.maritalStatus,
            isRemoval = false
        )
        val affected = listOfNotNull(personA, personB)
        val event = TreeSyncEvent(
            changeType = SyncChangeType.RELATIONSHIP_METADATA_CHANGED,
            treeId = personA.treeId,
            scope = scope,
            primaryPerson = personA,
            affectedPersons = affected,
            relationshipChange = detail,
            sourceScreenDescription = sourceScreen,
            isConfirmedSave = true
        )
        publishConfirmedEvent(event)
    }

    /**
     * 7. A user deletes a family member.
     */
    fun notifyMemberDeleted(
        deletedPersonId: String,
        treeId: String,
        affectedRelatives: Set<String> = emptySet(),
        sourceScreen: String = ""
    ) {
        val scope = SyncScopeResolver.resolveMemberDeleted(deletedPersonId, treeId, affectedRelatives)
        val event = TreeSyncEvent(
            changeType = SyncChangeType.MEMBER_DELETED,
            treeId = treeId,
            scope = scope,
            primaryPerson = null,
            affectedPersons = emptyList(),
            deletedPersonId = deletedPersonId,
            sourceScreenDescription = sourceScreen,
            isConfirmedSave = true
        )
        publishConfirmedEvent(event)
    }

    /**
     * 8. A user corrects or removes an invalid family relationship.
     */
    fun notifyRelationshipCorrected(
        primaryPerson: Person,
        affectedRelatives: Set<String> = emptySet(),
        issueDescription: String = "",
        sourceScreen: String = ""
    ) {
        val scope = SyncScopeResolver.resolveRelationshipCorrected(primaryPerson, affectedRelatives)
        val detail = RelationshipChangeDetail(
            relationshipKind = "GraphCorrection",
            primaryPersonId = primaryPerson.id,
            newValue = issueDescription,
            isRemoval = true
        )
        val event = TreeSyncEvent(
            changeType = SyncChangeType.RELATIONSHIP_CORRECTED,
            treeId = primaryPerson.treeId,
            scope = scope,
            primaryPerson = primaryPerson,
            affectedPersons = listOf(primaryPerson),
            relationshipChange = detail,
            sourceScreenDescription = sourceScreen,
            isConfirmedSave = true
        )
        publishConfirmedEvent(event)
    }

    /**
     * 9. A family tree is deleted (e.g. Master Clan Tree C or personal tree).
     */
    fun notifyTreeDeleted(
        deletedTreeId: String,
        sourceScreen: String = ""
    ) {
        if (currentActiveTreeId == deletedTreeId) {
            stopRealtimeListener()
        }
        val scope = SyncScopeResolver.resolveTreeDeleted(deletedTreeId)
        val event = TreeSyncEvent(
            changeType = SyncChangeType.TREE_DELETED,
            treeId = deletedTreeId,
            scope = scope,
            primaryPerson = null,
            affectedPersons = emptyList(),
            sourceScreenDescription = sourceScreen,
            isConfirmedSave = true
        )
        publishConfirmedEvent(event)
    }

    /**
     * 10. A family tree is created (e.g. Master Clan Tree C synthesized or personal tree created).
     */
    fun notifyTreeCreated(
        tree: FamilyTree,
        sourceScreen: String = ""
    ) {
        val scope = SyncScopeResolver.resolveTreeCreated(tree.id)
        val event = TreeSyncEvent(
            changeType = SyncChangeType.TREE_CREATED,
            treeId = tree.id,
            scope = scope,
            primaryPerson = null,
            affectedPersons = emptyList(),
            sourceScreenDescription = sourceScreen,
            isConfirmedSave = true
        )
        publishConfirmedEvent(event)
    }

    /**
     * 11. A clan merge request was updated (created, approved, rejected, cancelled, completed, failed).
     */
    fun notifyClanMergeRequestUpdated(
        request: ClanMergeRequest,
        sourceScreen: String = ""
    ) {
        val scope = SyncScopeResolver.resolveClanMergeRequestUpdated(request.targetTreeId)
        val event = TreeSyncEvent(
            changeType = SyncChangeType.CLAN_MERGE_REQUEST_UPDATED,
            treeId = request.targetTreeId,
            scope = scope,
            primaryPerson = null,
            affectedPersons = emptyList(),
            sourceScreenDescription = sourceScreen,
            isConfirmedSave = true
        )
        publishConfirmedEvent(event)
    }

    
    /**
     * 12. A user custom-routes or organizes node positions and connector line bends.
     */
    fun notifyTreeLayoutChanged(
        treeId: String,
        sourceScreen: String = "Interactive Tree"
    ) {
        val scope = SyncScopeResolver.resolveTreeLayoutChanged(treeId)
        val event = TreeSyncEvent(
            changeType = SyncChangeType.TREE_LAYOUT_CHANGED,
            treeId = treeId,
            scope = scope,
            primaryPerson = null,
            affectedPersons = emptyList(),
            sourceScreenDescription = sourceScreen,
            isConfirmedSave = true
        )
        publishConfirmedEvent(event)
    }

    /**
     * 17. A Family Moment post, reaction, or comment was added, updated, or removed.
     */
    fun notifyMomentChanged(
        treeId: String,
        momentId: String,
        taggedPersonIds: List<String> = emptyList(),
        sourceScreen: String = "FamilyMoments"
    ) {
        val scope = SyncScopeResolver.resolveMomentChanged(
            treeId = treeId,
            momentId = momentId,
            taggedPersonIds = taggedPersonIds.toSet()
        )
        val event = TreeSyncEvent(
            changeType = SyncChangeType.MOMENT_CHANGED,
            treeId = treeId,
            scope = scope,
            primaryPerson = null,
            affectedPersons = emptyList(),
            sourceScreenDescription = sourceScreen,
            isConfirmedSave = true
        )
        publishConfirmedEvent(event)
    }

    /**
     * 13. The user switched the active family tree (Home, Manage, or Tree Hub).
     */
    fun notifyActiveTreeSwitched(
        newTreeId: String,
        sourceScreen: String = "Tree Switcher"
    ) {
        val scope = SyncScopeResolver.resolveActiveTreeSwitched(newTreeId)
        val event = TreeSyncEvent(
            changeType = SyncChangeType.ACTIVE_TREE_SWITCHED,
            treeId = newTreeId,
            scope = scope,
            primaryPerson = null,
            affectedPersons = emptyList(),
            sourceScreenDescription = sourceScreen,
            isConfirmedSave = true
        )
        publishConfirmedEvent(event)
    }

    /**
     * 14. An owner renamed a family tree.
     */
    fun notifyTreeRenamed(
        treeId: String,
        newName: String,
        sourceScreen: String = "Tree Switcher"
    ) {
        val scope = SyncScopeResolver.resolveTreeRenamed(treeId)
        val event = TreeSyncEvent(
            changeType = SyncChangeType.TREE_RENAMED,
            treeId = treeId,
            scope = scope,
            primaryPerson = null,
            affectedPersons = emptyList(),
            relationshipChange = RelationshipChangeDetail(
                relationshipKind = "TreeRename",
                primaryPersonId = treeId,
                newValue = newName
            ),
            sourceScreenDescription = sourceScreen,
            isConfirmedSave = true
        )
        publishConfirmedEvent(event)
    }

    /**
     * 15. An owner changed tree privacy settings or tree lock state.
     */
    fun notifyPrivacySettingsChanged(
        treeId: String,
        sourceScreen: String = "Privacy & Access"
    ) {
        val scope = SyncScopeResolver.resolvePrivacySettingsChanged(treeId)
        val event = TreeSyncEvent(
            changeType = SyncChangeType.PRIVACY_SETTINGS_CHANGED,
            treeId = treeId,
            scope = scope,
            primaryPerson = null,
            affectedPersons = emptyList(),
            sourceScreenDescription = sourceScreen,
            isConfirmedSave = true
        )
        publishConfirmedEvent(event)
    }

    /**
     * 16. A member's role, join approval, ownership, or access removal changed.
     */
    fun notifyMemberAccessChanged(
        treeId: String,
        targetUserId: String = "",
        action: String = "",
        sourceScreen: String = "Privacy & Access"
    ) {
        val scope = SyncScopeResolver.resolveMemberAccessChanged(treeId, targetUserId)
        val event = TreeSyncEvent(
            changeType = SyncChangeType.MEMBER_ACCESS_CHANGED,
            treeId = treeId,
            scope = scope,
            primaryPerson = null,
            affectedPersons = emptyList(),
            relationshipChange = RelationshipChangeDetail(
                relationshipKind = "MemberAccess",
                primaryPersonId = targetUserId,
                newValue = action
            ),
            sourceScreenDescription = sourceScreen,
            isConfirmedSave = true
        )
        publishConfirmedEvent(event)
    }

    /**
     * 18. A tree's Heritage Pass or Clan Expansion Booster upgraded its capacity & VIP status.
     */
    fun notifyTreeQuotaUpgraded(
        treeId: String,
        newMemberQuota: Int,
        newMomentQuota: Int = 0,
        isPremium: Boolean = true,
        sourceScreen: String = "Heritage Pass"
    ) {
        val scope = SyncScopeResolver.resolveTreeQuotaUpgraded(treeId)
        val event = TreeSyncEvent(
            changeType = SyncChangeType.TREE_QUOTA_UPGRADED,
            treeId = treeId,
            scope = scope,
            primaryPerson = null,
            affectedPersons = emptyList(),
            relationshipChange = RelationshipChangeDetail(
                relationshipKind = "TreeQuotaUpgraded",
                primaryPersonId = treeId,
                newValue = "$newMemberQuota:$newMomentQuota:$isPremium"
            ),
            sourceScreenDescription = sourceScreen,
            isConfirmedSave = true
        )
        publishConfirmedEvent(event)
    }

    // ══════════════════════════════════════════════════════════════
    // EVENT BROADCAST & CONFLICT DISPATCH ENGINE
    // ══════════════════════════════════════════════════════════════

    /**
     * Authoritatively publishes a confirmed sync event to all subscribers.
     * Enforces in-memory cache coherence, detects unsaved work conflicts,
     * and dispatches updates targeted to affected screens.
     */
    fun publishConfirmedEvent(event: TreeSyncEvent) {
        // Enforce save confirmation rule
        if (!event.isConfirmedSave) {
            return
        }

        // 1. Maintain in-memory cache coherence with authoritative saved state
        syncMemoryCacheWithConfirmedEvent(event)

        // 2. Track event history
        recentEvents.add(0, event)
        while (recentEvents.size > maxEventHistory) {
            recentEvents.removeAt(recentEvents.size - 1)
        }

        // 3. Detect unsaved work conflicts
        val conflicts = unsavedWorkTracker.detectConflicts(event)
        val conflictingScreenKeys = conflicts.map { it.screenKey }.toSet()

        // 4. Dispatch to subscribers
        dispatchOnMain {
            for (subscriber in subscribers) {
                // Check tree scope filtering
                val treeMatch = event.changeType == SyncChangeType.ACTIVE_TREE_SWITCHED ||
                        subscriber.interestedTreeId.isNullOrBlank() ||
                        event.treeId.isBlank() ||
                        subscriber.interestedTreeId.equals(event.treeId, ignoreCase = true) ||
                        (subscriber.interestedTreeId == "default_tree" && (event.treeId.isBlank() || event.treeId == "default_tree"))

                // Check screen scope filtering
                val screenMatch = event.scope.isScreenAffected(subscriber.screenType)

                if (!treeMatch) continue
                if (!screenMatch) continue

                // Check unsaved work conflict for this specific subscriber
                if (conflictingScreenKeys.contains(subscriber.subscriberKey)) {
                    val matchingConflict = conflicts.find { it.screenKey == subscriber.subscriberKey }
                    if (matchingConflict != null) {
                        subscriber.onConflictDetected(matchingConflict) { choice ->
                            when (choice) {
                                ConflictChoice.REVIEW -> {
                                    // Subscriber displays diff review dialog
                                }
                                ConflictChoice.REFRESH -> {
                                    // Subscriber discards local draft and receives authoritative event
                                    unsavedWorkTracker.unregisterUnsavedWork(matchingConflict.screenKey, matchingConflict.personId)
                                    subscriber.onSyncEvent(event)
                                }
                                ConflictChoice.KEEP_EDITING -> {
                                    // Subscriber retains unsaved draft; authoritative event is not forced
                                }
                            }
                        }
                        continue
                    }
                }

                // If no conflict on this screen, directly update affected components
                try {
                    subscriber.onSyncEvent(event)
                } catch (e: Exception) {
                    android.util.Log.e("CentralTreeSynchronizer", "Error dispatching sync event to ${subscriber.subscriberKey}", e)
                }
            }
        }
    }

    /**
     * Synchronizes FirestoreHelper in-memory cache with the authoritative event
     * so that any immediate read sees the saved data immediately.
     */
    private fun syncMemoryCacheWithConfirmedEvent(event: TreeSyncEvent) {
        try {
            when (event.changeType) {
                SyncChangeType.MEMBER_DELETED -> {
                    event.deletedPersonId?.let { FirestoreHelper.removePersonFromCache(it) }
                }
                SyncChangeType.MEMBER_ADDED -> {
                    event.primaryPerson?.let { FirestoreHelper.addPersonToCache(it) }
                }
                else -> {
                    for (person in event.affectedPersons) {
                        FirestoreHelper.updatePersonInCache(person)
                    }
                    if (event.primaryPerson != null && event.affectedPersons.none { it.id == event.primaryPerson.id }) {
                        FirestoreHelper.updatePersonInCache(event.primaryPerson)
                    }
                }
            }
        } catch (_: Exception) {
            // Memory sync failsafe
        }
    }

    /**
     * Safely executes an action on the UI/Main Thread, falling back to direct execution
     * when Looper is unavailable (such as in local JVM unit tests).
     */
    private fun dispatchOnMain(action: () -> Unit) {
        try {
            val looper = Looper.getMainLooper()
            if (looper != null && Looper.myLooper() == looper) {
                action()
            } else if (looper != null) {
                Handler(looper).post(action)
            } else {
                action()
            }
        } catch (_: Exception) {
            action()
        }
    }

    private var realtimeListenerRegistration: com.google.firebase.firestore.ListenerRegistration? = null
    private var currentActiveTreeId: String? = null

    /**
     * Starts the global active real-time Firestore snapshot listener for [treeId].
     * Continuously observes the active family tree collection in Cloud Firestore
     * and broadcasts confirmed TreeSyncEvents to all registered screen subscribers in real time.
     */
    fun startRealtimeListener(treeId: String = "") {
        if (treeId.isBlank()) {
            stopRealtimeListener()
            return
        }
        if (realtimeListenerRegistration != null && currentActiveTreeId == treeId) {
            return
        }
        stopRealtimeListener()
        currentActiveTreeId = treeId

        try {
            realtimeListenerRegistration = FirestoreHelper().listenToTreePersons(
                treeId = treeId,
                onUpdate = { updatedPersons ->
                    processRealtimeSnapshotUpdate(treeId, updatedPersons)
                },
                onError = {
                    // Real-time snapshot listener error
                }
            )
        } catch (_: Throwable) {
            // Environment failsafe (e.g. unit tests without Firebase initialized)
        }
    }

    /**
     * Diffs [updatedPersons] against the current cached list for [treeId] BEFORE overwriting
     * the cache, then updates the cache authoritatively and broadcasts added/edited/deleted events.
     */
    fun processRealtimeSnapshotUpdate(treeId: String, updatedPersons: List<Person>) {
        val activeTree = currentActiveTreeId
        if (!activeTree.isNullOrBlank() && activeTree != treeId) return

        val oldList = FirestoreHelper.getCachedPersons(treeId).orEmpty()
        FirestoreHelper.setCachedPersons(
            updatedPersons,
            authoritativeTreeId = treeId,
            isAuthoritativeServerSnapshot = true
        )
        val normalizedNewList = FirestoreHelper.getCachedPersons(treeId).orEmpty().ifEmpty { updatedPersons }

        val oldMap = oldList.associateBy { it.id }
        val newMap = normalizedNewList.associateBy { it.id }

        // Avoid event storm when an entire tree is loaded for the first time
        if (oldList.isEmpty() && normalizedNewList.size > 1) {
            val focal = normalizedNewList.firstOrNull()
            if (focal != null) {
                notifyMemberAdded(focal, sourceScreen = "RealtimeListenerInitialLoad")
            }
            return
        }

        val addedPersons = mutableListOf<Person>()
        val modifiedPairs = mutableListOf<Pair<Person, Person>>()

        // Collect additions and meaningful content modifications (ignoring createdAt/updatedAt noise)
        for (person in normalizedNewList) {
            val prev = oldMap[person.id]
            if (prev == null) {
                addedPersons.add(person)
            } else if (FirestoreHelper.hasPersonDiverged(prev, person)) {
                modifiedPairs.add(person to prev)
            }
        }

        if (addedPersons.size > 3) {
            // Coalesce bulk additions into a single event with affectedPersons
            val primary = addedPersons.first()
            val scope = SyncScopeResolver.resolveMemberAdded(primary, normalizedNewList)
            publishConfirmedEvent(
                TreeSyncEvent(
                    changeType = SyncChangeType.MEMBER_ADDED,
                    treeId = primary.treeId.ifBlank { treeId },
                    scope = scope,
                    primaryPerson = primary,
                    affectedPersons = addedPersons,
                    sourceScreenDescription = "RealtimeListenerBulkAdd",
                    isConfirmedSave = true
                )
            )
        } else {
            for (person in addedPersons) {
                notifyMemberAdded(person, sourceScreen = "RealtimeListener")
            }
        }

        fun idChanged(oldId: String?, newId: String?): Boolean {
            val a = oldId?.trim()?.takeIf { it.isNotEmpty() }
            val b = newId?.trim()?.takeIf { it.isNotEmpty() }
            if (a == null && b == null) return false
            if (a == null || b == null) return true
            return !a.equals(b, ignoreCase = true)
        }

        fun hasParentDiff(person: Person, prev: Person): Boolean {
            return idChanged(prev.fatherId, person.fatherId) ||
                idChanged(prev.motherId, person.motherId) ||
                idChanged(prev.adoptiveFatherId, person.adoptiveFatherId) ||
                idChanged(prev.adoptiveMotherId, person.adoptiveMotherId) ||
                prev.fatherRelationshipType.trim() != person.fatherRelationshipType.trim() ||
                prev.motherRelationshipType.trim() != person.motherRelationshipType.trim()
        }

        fun hasSpouseDiff(person: Person, prev: Person): Boolean {
            val oldFormer = prev.formerSpouseIds.mapNotNull { it.trim().takeIf { s -> s.isNotEmpty() }?.lowercase() }
            val newFormer = person.formerSpouseIds.mapNotNull { it.trim().takeIf { s -> s.isNotEmpty() }?.lowercase() }
            return idChanged(prev.spouseId, person.spouseId) || oldFormer != newFormer
        }

        if (modifiedPairs.size > 3) {
            val structuralPair = modifiedPairs.firstOrNull { (person, prev) ->
                hasParentDiff(person, prev) || hasSpouseDiff(person, prev)
            }
            if (structuralPair != null) {
                val (primary, prevPrimary) = structuralPair
                val role = if (idChanged(prevPrimary.fatherId, primary.fatherId) ||
                    prevPrimary.fatherRelationshipType.trim() != primary.fatherRelationshipType.trim()
                ) "father" else "mother"
                val parentId = if (role == "father") {
                    primary.fatherId ?: prevPrimary.fatherId
                } else {
                    primary.motherId ?: prevPrimary.motherId
                }
                val parentObj = parentId?.let { pid -> newMap[pid] ?: oldMap[pid] }
                val scope = SyncScopeResolver.resolveParentChildChanged(
                    child = primary,
                    parent = parentObj,
                    role = role,
                    isAdoptive = false,
                    isRemoval = false
                )
                publishConfirmedEvent(
                    TreeSyncEvent(
                        changeType = SyncChangeType.PARENT_CHILD_RELATIONSHIP_CHANGED,
                        treeId = primary.treeId.ifBlank { treeId },
                        scope = scope,
                        primaryPerson = primary,
                        affectedPersons = modifiedPairs.map { it.first },
                        sourceScreenDescription = "RealtimeListenerBulkLinkEdit",
                        isConfirmedSave = true
                    )
                )
            } else {
                // Coalesce bulk profile-only edits into a single event to prevent O(N^2) UI relayout storms
                val (primary, prevPrimary) = modifiedPairs.first()
                val scope = SyncScopeResolver.resolveProfileEdited(primary, prevPrimary, normalizedNewList)
                publishConfirmedEvent(
                    TreeSyncEvent(
                        changeType = SyncChangeType.PROFILE_EDITED,
                        treeId = primary.treeId.ifBlank { treeId },
                        scope = scope,
                        primaryPerson = primary,
                        affectedPersons = modifiedPairs.map { it.first },
                        sourceScreenDescription = "RealtimeListenerBulkEdit",
                        isConfirmedSave = true
                    )
                )
            }
        } else {
            for ((person, prev) in modifiedPairs) {
                val fatherChanged = idChanged(prev.fatherId, person.fatherId) ||
                    prev.fatherRelationshipType.trim() != person.fatherRelationshipType.trim()
                val motherChanged = idChanged(prev.motherId, person.motherId) ||
                    prev.motherRelationshipType.trim() != person.motherRelationshipType.trim()
                val adoptFatherChanged = idChanged(prev.adoptiveFatherId, person.adoptiveFatherId)
                val adoptMotherChanged = idChanged(prev.adoptiveMotherId, person.adoptiveMotherId)
                val spouseChanged = hasSpouseDiff(person, prev)

                if (fatherChanged) {
                    val fatherObj = (person.fatherId ?: prev.fatherId)?.let { fid -> newMap[fid] ?: oldMap[fid] }
                    notifyParentChildChanged(
                        child = person,
                        parent = fatherObj,
                        role = "father",
                        isRemoval = person.fatherId.isNullOrBlank(),
                        sourceScreen = "RealtimeListener"
                    )
                }
                if (motherChanged) {
                    val motherObj = (person.motherId ?: prev.motherId)?.let { mid -> newMap[mid] ?: oldMap[mid] }
                    notifyParentChildChanged(
                        child = person,
                        parent = motherObj,
                        role = "mother",
                        isRemoval = person.motherId.isNullOrBlank(),
                        sourceScreen = "RealtimeListener"
                    )
                }
                if (adoptFatherChanged) {
                    val adoptFatherObj = (person.adoptiveFatherId ?: prev.adoptiveFatherId)?.let { fid -> newMap[fid] ?: oldMap[fid] }
                    notifyAdoptiveChanged(
                        child = person,
                        parent = adoptFatherObj,
                        role = "adoptive_father",
                        isRemoval = person.adoptiveFatherId.isNullOrBlank(),
                        sourceScreen = "RealtimeListener"
                    )
                }
                if (adoptMotherChanged) {
                    val adoptMotherObj = (person.adoptiveMotherId ?: prev.adoptiveMotherId)?.let { mid -> newMap[mid] ?: oldMap[mid] }
                    notifyAdoptiveChanged(
                        child = person,
                        parent = adoptMotherObj,
                        role = "adoptive_mother",
                        isRemoval = person.adoptiveMotherId.isNullOrBlank(),
                        sourceScreen = "RealtimeListener"
                    )
                }
                if (spouseChanged) {
                    val spouseObj = (person.spouseId ?: prev.spouseId)?.let { sid -> newMap[sid] ?: oldMap[sid] }
                    notifySpouseChanged(
                        personA = person,
                        personB = spouseObj,
                        isRemoval = person.spouseId.isNullOrBlank(),
                        sourceScreen = "RealtimeListener"
                    )
                }
                if (!fatherChanged && !motherChanged && !adoptFatherChanged && !adoptMotherChanged && !spouseChanged) {
                    notifyProfileEdited(person, previousPerson = prev, sourceScreen = "RealtimeListener")
                }
            }
        }

        // Broadcast deletions
        for (oldPerson in oldList) {
            if (!newMap.containsKey(oldPerson.id)) {
                notifyMemberDeleted(deletedPersonId = oldPerson.id, treeId = oldPerson.treeId, sourceScreen = "RealtimeListener")
            }
        }
    }

    /**
     * Safely detaches the active real-time Firestore listener.
     */
    fun stopRealtimeListener() {
        try {
            realtimeListenerRegistration?.remove()
        } catch (_: Throwable) {}
        realtimeListenerRegistration = null
        currentActiveTreeId = null
    }

    /**
     * Resets the synchronizer state (used for automated tests).
     */
    fun resetForTesting() {
        stopRealtimeListener()
        subscribers.clear()
        recentEvents.clear()
        unsavedWorkTracker.clearAll()
    }
}
