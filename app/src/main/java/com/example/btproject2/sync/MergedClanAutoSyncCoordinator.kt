package com.example.btproject2.sync

import android.os.Handler
import android.os.Looper
import com.example.btproject2.firebase.FirestoreHelper
import com.example.btproject2.models.FamilyTree
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/**
 * Automatic background synchronization coordinator for Merged Clan Trees.
 *
 * Responsibilities:
 * 1. Observes confirmed personal-tree mutations on [CentralTreeSynchronizer], stamps the source
 *    tree's `updatedAt`, debounces rapid edits, and silently re-syncs any Combined Clan linked
 *    to that source tree.
 * 2. When Merged Clan Space or a Combined Clan opens, compares connected source tree `updatedAt`
 *    timestamps against each clan's `lastSyncedAt` to automatically pull relatives' cloud edits
 *    without requiring a manual "Check Sync" button.
 */
class MergedClanAutoSyncCoordinator(
    private val delegate: ClanResyncDelegate? = null,
    private val scheduler: DelayScheduler = DefaultMainScheduler(),
    private val debounceMs: Long = DEFAULT_DEBOUNCE_MS,
    private val timeProvider: () -> Long = { System.currentTimeMillis() }
) {

    enum class SyncPhase {
        IDLE,
        SYNCING,
        SYNCED,
        ERROR
    }

    data class AutoSyncStatus(
        val clanTreeId: String,
        val phase: SyncPhase,
        val memberDelta: Int = 0,
        val sourceHint: String = "",
        val syncedAt: Long = 0L,
        val errorMessage: String = ""
    )

    interface AutoSyncStatusListener {
        fun onClanAutoSyncStatus(status: AutoSyncStatus)
    }

    interface ClanResyncDelegate {
        fun touchSourceTreeUpdatedAt(treeId: String, timestamp: Long)
        fun resyncClanTree(clanTree: FamilyTree, onResult: (Result<Pair<FamilyTree, Int>>) -> Unit)
    }

    interface DelayScheduler {
        fun schedule(key: String, delayMs: Long, action: () -> Unit)
        fun cancel(key: String)
    }

    private val statusListeners = CopyOnWriteArrayList<AutoSyncStatusListener>()
    private val trackedClansById = ConcurrentHashMap<String, FamilyTree>()
    private val lastStatusByClanId = ConcurrentHashMap<String, AutoSyncStatus>()
    private val inFlightClanIds = ConcurrentHashMap.newKeySet<String>()

    @Volatile
    private var attachedSynchronizer: CentralTreeSynchronizer? = null

    private val syncListener = object : SyncEventListener {
        override val subscriberKey: String = "MergedClanAutoSyncCoordinator@${System.identityHashCode(this)}"
        override val interestedTreeId: String? = null

        override fun onSyncEvent(event: TreeSyncEvent) {
            if (!event.isConfirmedSave) return
            val sourceTreeId = event.treeId.trim()
            if (sourceTreeId.isEmpty()) return

            // Prevent feedback loops from resync emissions updating a merged clan itself
            val isMergedTarget = trackedClansById[sourceTreeId]?.isMergedClan() == true
            if (isMergedTarget) return

            val shouldPropagate = when (event.changeType) {
                SyncChangeType.MEMBER_ADDED,
                SyncChangeType.PROFILE_EDITED,
                SyncChangeType.MEMBER_DELETED,
                SyncChangeType.SPOUSE_RELATIONSHIP_CHANGED,
                SyncChangeType.PARENT_CHILD_RELATIONSHIP_CHANGED,
                SyncChangeType.ADOPTIVE_RELATIONSHIP_CHANGED,
                SyncChangeType.RELATIONSHIP_CORRECTED -> true
                else -> false
            }
            if (!shouldPropagate) return

            val now = timeProvider()
            activeDelegate().touchSourceTreeUpdatedAt(sourceTreeId, now)

            val sourceHint = event.primaryPerson?.let {
                val full = "${it.firstName} ${it.lastName}".trim()
                if (full.isNotEmpty()) full else "source tree"
            } ?: "source tree"

            val affectedClans = trackedClansById.values.filter { clan ->
                clan.isMergedClan() && clan.effectiveSourceTreeIds().contains(sourceTreeId)
            }
            for (clan in affectedClans) {
                val debouncedKey = "resync_${clan.id}"
                scheduler.cancel(debouncedKey)
                scheduler.schedule(debouncedKey, debounceMs) {
                    val latestClan = trackedClansById[clan.id] ?: clan
                    performResync(latestClan, sourceHint)
                }
            }
        }
    }

    private fun activeDelegate(): ClanResyncDelegate {
        return delegate ?: DefaultFirestoreResyncDelegate
    }

    fun attachToSynchronizer(synchronizer: CentralTreeSynchronizer) {
        if (attachedSynchronizer === synchronizer) {
            synchronizer.registerListener(syncListener)
            return
        }
        attachedSynchronizer = synchronizer
        synchronizer.registerListener(syncListener)
    }

    fun addStatusListener(listener: AutoSyncStatusListener) {
        if (!statusListeners.contains(listener)) {
            statusListeners.add(listener)
        }
    }

    fun removeStatusListener(listener: AutoSyncStatusListener) {
        statusListeners.remove(listener)
    }

    fun updateTrackedClanTrees(clans: List<FamilyTree>) {
        val valid = clans.filter { it.id.isNotBlank() && it.isMergedClan() }
        val activeIds = valid.map { it.id }.toSet()
        for (existingId in trackedClansById.keys.toList()) {
            if (!activeIds.contains(existingId)) {
                trackedClansById.remove(existingId)
            }
        }
        for (clan in valid) {
            trackedClansById[clan.id] = clan
        }
    }

    fun getLastStatus(clanTreeId: String): AutoSyncStatus? = lastStatusByClanId[clanTreeId]

    /**
     * Checks each combined clan against [sourceTreesById] timestamps and immediately triggers an
     * automatic sync for any clan whose connected source tree has newer edits.
     */
    fun checkAndAutoSyncStaleClans(
        clanTrees: List<FamilyTree>,
        sourceTreesById: Map<String, FamilyTree>
    ) {
        updateTrackedClanTrees(clanTrees)
        for (clan in clanTrees) {
            if (!clan.isMergedClan() || clan.id.isBlank()) continue
            val newerSource = clan.effectiveSourceTreeIds()
                .mapNotNull { sourceTreesById[it] }
                .firstOrNull { src -> src.updatedAt > 0L && src.updatedAt > clan.lastSyncedAt }

            if (newerSource != null) {
                performResync(clan, newerSource.name.ifBlank { "source family" })
            }
        }
    }

    /**
     * Cloud helper used by UI screens when displaying Merged Clan Space or launching a Combined Clan:
     * fetches source tree timestamps once and auto-syncs any stale combined clans silently.
     */
    fun refreshStaleClansFromCloud(
        clanTrees: List<FamilyTree>,
        firestoreHelper: FirestoreHelper = FirestoreHelper()
    ) {
        updateTrackedClanTrees(clanTrees)
        val sourceIds = clanTrees
            .filter { it.isMergedClan() && it.id.isNotBlank() }
            .flatMap { it.effectiveSourceTreeIds() }
            .distinct()
        if (sourceIds.isEmpty()) return

        val resolvedSources = ConcurrentHashMap<String, FamilyTree>()
        val remaining = AtomicInteger(sourceIds.size)
        for (srcId in sourceIds) {
            firestoreHelper.getTree(
                treeId = srcId,
                onSuccess = { tree ->
                    if (tree != null && tree.id.isNotBlank()) {
                        resolvedSources[tree.id] = tree
                    }
                    if (remaining.decrementAndGet() == 0) {
                        checkAndAutoSyncStaleClans(clanTrees, resolvedSources)
                    }
                },
                onFailure = {
                    if (remaining.decrementAndGet() == 0) {
                        checkAndAutoSyncStaleClans(clanTrees, resolvedSources)
                    }
                }
            )
        }
    }

    private fun performResync(clanTree: FamilyTree, sourceHint: String) {
        if (!inFlightClanIds.add(clanTree.id)) return

        emitStatus(
            AutoSyncStatus(
                clanTreeId = clanTree.id,
                phase = SyncPhase.SYNCING,
                sourceHint = sourceHint
            )
        )

        activeDelegate().resyncClanTree(clanTree) { result ->
            inFlightClanIds.remove(clanTree.id)
            result.fold(
                onSuccess = { (updatedClan, delta) ->
                    trackedClansById[updatedClan.id] = updatedClan
                    emitStatus(
                        AutoSyncStatus(
                            clanTreeId = updatedClan.id,
                            phase = SyncPhase.SYNCED,
                            memberDelta = delta,
                            sourceHint = sourceHint,
                            syncedAt = updatedClan.lastSyncedAt.takeIf { it > 0L } ?: timeProvider()
                        )
                    )
                },
                onFailure = { err ->
                    emitStatus(
                        AutoSyncStatus(
                            clanTreeId = clanTree.id,
                            phase = SyncPhase.ERROR,
                            sourceHint = sourceHint,
                            errorMessage = err.message ?: "Automatic sync deferred"
                        )
                    )
                }
            )
        }
    }

    private fun emitStatus(status: AutoSyncStatus) {
        lastStatusByClanId[status.clanTreeId] = status
        for (listener in statusListeners) {
            try {
                listener.onClanAutoSyncStatus(status)
            } catch (_: Throwable) {
                // Keep broadcasting to remaining listeners
            }
        }
    }

    private object DefaultFirestoreResyncDelegate : ClanResyncDelegate {
        private val helper by lazy { FirestoreHelper() }

        override fun touchSourceTreeUpdatedAt(treeId: String, timestamp: Long) {
            helper.touchTreeUpdatedAt(treeId, timestamp)
        }

        override fun resyncClanTree(
            clanTree: FamilyTree,
            onResult: (Result<Pair<FamilyTree, Int>>) -> Unit
        ) {
            helper.resyncMasterClanTree(
                clanTree = clanTree,
                onSuccess = { updated, delta -> onResult(Result.success(updated to delta)) },
                onFailure = { err -> onResult(Result.failure(err)) }
            )
        }
    }

    private class DefaultMainScheduler : DelayScheduler {
        private val pending = ConcurrentHashMap<String, Runnable>()
        private val handler: Handler? = try {
            Looper.getMainLooper()?.let { Handler(it) }
        } catch (_: Throwable) {
            null
        }

        override fun schedule(key: String, delayMs: Long, action: () -> Unit) {
            cancel(key)
            val h = handler
            if (h == null || delayMs <= 0L) {
                action()
                return
            }
            val r = Runnable {
                pending.remove(key)
                action()
            }
            pending[key] = r
            h.postDelayed(r, delayMs)
        }

        override fun cancel(key: String) {
            val existing = pending.remove(key) ?: return
            handler?.removeCallbacks(existing)
        }
    }

    companion object {
        const val DEFAULT_DEBOUNCE_MS = 1500L

        @Volatile
        private var instance: MergedClanAutoSyncCoordinator? = null

        @JvmStatic
        fun getInstance(): MergedClanAutoSyncCoordinator {
            return instance ?: synchronized(this) {
                instance ?: MergedClanAutoSyncCoordinator().also { instance = it }
            }
        }
    }
}
