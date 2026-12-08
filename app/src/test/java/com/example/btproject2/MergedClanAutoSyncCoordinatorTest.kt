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

    @Test
    fun reconcileResyncPreservingClanNativeMembers_keepsBridgeChildrenSpousesAndAttachmentsIntact() {
        val engine = com.example.btproject2.engine.MergeSimulationEngine()
        val treeSantosId = "tree_santos"
        val treeCremenId = "tree_cremen"
        val masterClanId = "clan_santos_cremen"

        val juan = Person(id = "src_juan", treeId = treeSantosId, firstName = "Juan", lastName = "Santos", gender = "Male", birthDate = "1952-04-12")
        val carmella = Person(id = "src_carmella", treeId = treeSantosId, firstName = "Carmella", lastName = "Santos", gender = "Female", birthDate = "1998-05-01", fatherId = "src_juan")
        val pedro = Person(id = "src_pedro", treeId = treeSantosId, firstName = "Pedro", lastName = "Santos", gender = "Male", birthDate = "1990-02-02", fatherId = "src_juan")
        val removedUncle = Person(id = "src_old_uncle", treeId = treeSantosId, firstName = "OldUncle", lastName = "Santos", gender = "Male", birthDate = "1985-01-01", fatherId = "src_juan")

        val juanito = Person(id = "src_juanito", treeId = treeCremenId, firstName = "Juanito", lastName = "Cremen", gender = "Male", birthDate = "1950-03-10")
        val leon = Person(id = "src_leon", treeId = treeCremenId, firstName = "Leon", lastName = "Cremen", gender = "Male", birthDate = "1995-07-18", fatherId = "src_juanito")

        val config = com.example.btproject2.engine.MergeSimulationEngine.BridgeConfig(
            mode = com.example.btproject2.engine.MergeBridgeValidator.BridgeMode.SPOUSAL_UNION,
            personAId = carmella.id,
            personBId = leon.id,
            masterTreeId = masterClanId,
            sourceTreeAId = treeSantosId,
            sourceTreeBId = treeCremenId
        )

        val initialSim = engine.simulate(
            listOf(juan, carmella, pedro, removedUncle),
            listOf(juanito, leon),
            config
        )
        assertTrue(initialSim.isSafe)
        val existCarmella = initialSim.simulatedMembers.first { it.firstName == "Carmella" }
        val existLeon = initialSim.simulatedMembers.first { it.firstName == "Leon" }
        val existPedro = initialSim.simulatedMembers.first { it.firstName == "Pedro" }

        // User adds Louiss (son of Leon ♥ Carmella), grandchild Mia, clan-native spouse Elena, and photo/bio inside Merged Clan!
        val louiss = Person(
            id = "clan_louiss",
            treeId = masterClanId,
            firstName = "Louiss",
            middleName = "Santos",
            lastName = "Cremen",
            gender = "Male",
            birthDate = "2024-06-15",
            fatherId = existLeon.id,
            motherId = existCarmella.id,
            mergedOriginTreeId = ""
        )
        val babyMia = Person(
            id = "clan_mia",
            treeId = masterClanId,
            firstName = "Mia",
            lastName = "Cremen",
            gender = "Female",
            birthDate = "2045-01-01",
            fatherId = louiss.id,
            mergedOriginTreeId = ""
        )
        val elena = Person(
            id = "clan_elena",
            treeId = masterClanId,
            firstName = "Elena",
            lastName = "Diaz",
            gender = "Female",
            birthDate = "1991-09-09",
            spouseId = existPedro.id,
            maritalStatus = "Married",
            mergedOriginTreeId = ""
        )
        val existingClanMembers = initialSim.simulatedMembers.map { m ->
            when (m.id) {
                existCarmella.id -> m.copy(photoBase64 = "BASE64_CLAN_PHOTO", biography = "Merged clan bio")
                existPedro.id -> m.withLinkedSpouse(elena.id, "Married")
                else -> m
            }
        } + listOf(louiss, babyMia, elena)

        // Standalone Santos Family updates (removes OldUncle, adds NewCousin) -> triggers auto-resync!
        val newCousin = Person(id = "src_new_cousin", treeId = treeSantosId, firstName = "NewCousin", lastName = "Santos", gender = "Female", birthDate = "2010-08-08", fatherId = "src_pedro")
        val freshSim = engine.simulate(
            listOf(juan, carmella, pedro, newCousin),
            listOf(juanito, leon),
            config
        )
        assertTrue(freshSim.isSafe)

        val preserved = engine.reconcileResyncPreservingClanNativeMembers(
            simulatedMembers = freshSim.simulatedMembers,
            existingClanMembers = existingClanMembers,
            createdBridgeRecord = freshSim.createdBridgeRecord,
            masterTreeId = masterClanId,
            sourceTreeIds = setOf(treeSantosId, treeCremenId)
        )

        val byId = preserved.mergedMembers.associateBy { it.id }
        val byFirst = preserved.mergedMembers.associateBy { it.firstName }

        assertEquals("3 clan-native members (Louiss, Mia, Elena) must be preserved", 3, preserved.preservedClanNativeCount)
        assertTrue("Louiss S. Cremen MUST survive auto-resync!", byId.containsKey("clan_louiss"))
        assertEquals("Louiss fatherId must stay linked to stable Leon ID", existLeon.id, byId["clan_louiss"]!!.fatherId)
        assertEquals("Louiss motherId must stay linked to stable Carmella ID", existCarmella.id, byId["clan_louiss"]!!.motherId)

        assertTrue("Grandchild Mia MUST survive auto-resync!", byId.containsKey("clan_mia"))
        assertEquals("Mia fatherId must stay linked to Louiss", "clan_louiss", byId["clan_mia"]!!.fatherId)

        assertTrue("Clan-native spouse Elena MUST survive auto-resync!", byId.containsKey("clan_elena"))
        assertEquals("Elena stays married to stable Pedro ID", existPedro.id, byId["clan_elena"]!!.spouseId)
        assertEquals("Pedro retains reciprocal marriage link to Elena", "clan_elena", byId[existPedro.id]!!.spouseId)

        assertEquals(existCarmella.id, preserved.updatedBridgeRecord!!.mergedPersonAId)
        assertEquals(existLeon.id, preserved.updatedBridgeRecord!!.mergedPersonBId)
        assertEquals("BASE64_CLAN_PHOTO", byId[existCarmella.id]!!.photoBase64)
        assertEquals("Merged clan bio", byId[existCarmella.id]!!.biography)

        assertTrue("NewCousin from Santos Family synced into Merged Clan", byFirst.containsKey("NewCousin"))
        assertEquals("NewCousin fatherId remapped cleanly to stable Pedro ID", existPedro.id, byFirst["NewCousin"]!!.fatherId)
        assertTrue("Intentionally deleted source member OldUncle is cleanly removed", !byFirst.containsKey("OldUncle"))
    }
}
