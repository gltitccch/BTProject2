package com.example.btproject2

import com.example.btproject2.models.FamilyTree
import com.example.btproject2.models.Person
import com.example.btproject2.sync.CentralTreeSynchronizer
import com.example.btproject2.sync.MergedClanAutoSyncCoordinator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MergedClanAutoSyncCoordinatorTest {

    private class RecordingDelegate(private val deltaPerSync: Int = 1) : MergedClanAutoSyncCoordinator.ClanResyncDelegate {
        val touchedTreeIds = mutableListOf<Pair<String, Long>>()
        val resyncedClanIds = mutableListOf<String>()

        override fun touchSourceTreeUpdatedAt(treeId: String, timestamp: Long) {
            touchedTreeIds.add(treeId to timestamp)
        }

        override fun resyncClanTree(
            clanTree: FamilyTree,
            onResult: (Result<Pair<FamilyTree, Int>>) -> Unit
        ) {
            resyncedClanIds.add(clanTree.id)
            val updated = clanTree.copy(
                memberCount = clanTree.memberCount + deltaPerSync,
                lastSyncedAt = 5000L
            )
            onResult(Result.success(updated to deltaPerSync))
        }
    }

    private class ManualScheduler : MergedClanAutoSyncCoordinator.DelayScheduler {
        val cancelledKeys = mutableListOf<String>()
        val scheduled = linkedMapOf<String, () -> Unit>()

        override fun schedule(key: String, delayMs: Long, action: () -> Unit) {
            scheduled[key] = action
        }

        override fun cancel(key: String) {
            if (scheduled.remove(key) != null) cancelledKeys.add(key)
        }

        fun flushAll() {
            val actions = scheduled.values.toList()
            scheduled.clear()
            actions.forEach { it.invoke() }
        }
    }

    @Test
    fun sourceTreeEdit_debouncesAndAutoSyncsOnlyLinkedClans() {
        val delegate = RecordingDelegate(deltaPerSync = 2)
        val scheduler = ManualScheduler()
        var clock = 1000L
        val coordinator = MergedClanAutoSyncCoordinator(
            delegate = delegate,
            scheduler = scheduler,
            debounceMs = 1500L,
            timeProvider = { clock }
        )

        val linkedClan = FamilyTree(
            id = "clan_sr",
            name = "Santos - Reyes",
            treeType = FamilyTree.TREE_TYPE_MERGED_CLAN,
            sourceTree1Id = "tree_santos",
            sourceTree2Id = "tree_reyes",
            memberCount = 50,
            lastSyncedAt = 500L
        )
        val unrelatedClan = FamilyTree(
            id = "clan_cd",
            name = "Cruz - Diaz",
            treeType = FamilyTree.TREE_TYPE_MERGED_CLAN,
            sourceTree1Id = "tree_cruz",
            sourceTree2Id = "tree_diaz",
            memberCount = 30,
            lastSyncedAt = 500L
        )
        coordinator.updateTrackedClanTrees(listOf(linkedClan, unrelatedClan))

        val statuses = mutableListOf<MergedClanAutoSyncCoordinator.AutoSyncStatus>()
        coordinator.addStatusListener(object : MergedClanAutoSyncCoordinator.AutoSyncStatusListener {
            override fun onClanAutoSyncStatus(status: MergedClanAutoSyncCoordinator.AutoSyncStatus) {
                statuses.add(status)
            }
        })

        // Connect to a fresh event emission via CentralTreeSynchronizer
        val sync = CentralTreeSynchronizer.getInstance()
        coordinator.attachToSynchronizer(sync)

        val newBaby = Person(id = "p_baby", firstName = "Mateo", lastName = "Reyes", treeId = "tree_reyes")
        sync.notifyMemberAdded(newBaby, sourceScreen = "TestScreen")
        clock = 1200L
        val editedBaby = newBaby.copy(middleName = "Santos")
        sync.notifyProfileEdited(editedBaby, previousPerson = newBaby, sourceScreen = "TestScreen")

        // Rapid consecutive edits must cancel first debounce timer and execute once
        assertTrue(scheduler.cancelledKeys.contains("resync_clan_sr"))
        assertEquals(0, delegate.resyncedClanIds.size)

        scheduler.flushAll()

        assertEquals(listOf("clan_sr"), delegate.resyncedClanIds)
        assertEquals(2, statuses.size)
        assertEquals(MergedClanAutoSyncCoordinator.SyncPhase.SYNCING, statuses[0].phase)
        assertEquals(MergedClanAutoSyncCoordinator.SyncPhase.SYNCED, statuses[1].phase)
        assertEquals(2, statuses[1].memberDelta)

        // Feedback guard: publishing an event for the merged clan itself must NOT queue resync
        val beforeTouchCount = delegate.touchedTreeIds.size
        sync.notifyMemberAdded(
            newPerson = Person(id = "clan_clone", firstName = "Mateo", lastName = "Reyes", treeId = "clan_sr"),
            sourceScreen = "Sync completion"
        )
        assertEquals(beforeTouchCount, delegate.touchedTreeIds.size)
        assertTrue(scheduler.scheduled.isEmpty())
    }

    @Test
    fun checkAndAutoSyncStaleClans_onlySyncsWhenSourceUpdatedAtExceedsLastSyncedAt() {
        val delegate = RecordingDelegate(deltaPerSync = 1)
        val coordinator = MergedClanAutoSyncCoordinator(
            delegate = delegate,
            scheduler = ManualScheduler(),
            timeProvider = { 5000L }
        )

        val staleClan = FamilyTree(
            id = "clan_stale",
            name = "Stale Hub",
            treeType = FamilyTree.TREE_TYPE_MERGED_CLAN,
            connectedSourceTreeIds = listOf("t1", "t2"),
            lastSyncedAt = 1000L
        )
        val freshClan = FamilyTree(
            id = "clan_fresh",
            name = "Fresh Hub",
            treeType = FamilyTree.TREE_TYPE_MERGED_CLAN,
            connectedSourceTreeIds = listOf("t3", "t4"),
            lastSyncedAt = 4000L
        )

        val sourceTrees = mapOf(
            "t1" to FamilyTree(id = "t1", name = "Santos", updatedAt = 800L),
            "t2" to FamilyTree(id = "t2", name = "Reyes", updatedAt = 2500L),
            "t3" to FamilyTree(id = "t3", name = "Cruz", updatedAt = 3900L),
            "t4" to FamilyTree(id = "t4", name = "Diaz", updatedAt = 4000L)
        )

        coordinator.checkAndAutoSyncStaleClans(listOf(staleClan, freshClan), sourceTrees)

        assertEquals(listOf("clan_stale"), delegate.resyncedClanIds)
    }
}
