package com.example.btproject2

import com.example.btproject2.firebase.FirestoreHelper
import com.example.btproject2.models.FamilyTree
import com.example.btproject2.sync.AffectedScreen
import com.example.btproject2.sync.CentralTreeSynchronizer
import com.example.btproject2.sync.SyncChangeType
import com.example.btproject2.sync.SyncEventListener
import com.example.btproject2.sync.TreeSyncEvent
import com.example.btproject2.ui.activities.CreateTreeActivity
import com.example.btproject2.ui.activities.JoinTreeActivity
import com.example.btproject2.ui.dialogs.FamilyTreeSwitcherBottomSheet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FamilyTreeSwitcherAndJoinFlowTest {

    @Test
    fun filterActiveTrees_dropsSoftDeletedPersonalAndMergedTrees() {
        val personalActive = FamilyTree(id = "t1", name = "Cruz", isSoftDeleted = false)
        val personalDeleted = FamilyTree(id = "t2", name = "Old Tree", isSoftDeleted = true)
        val mergedActive = FamilyTree(
            id = "m1",
            name = "Cruz-Santos Clan",
            treeType = FamilyTree.TREE_TYPE_MERGED_CLAN,
            isSoftDeleted = false
        )
        val mergedDeleted = FamilyTree(
            id = "m2",
            name = "Archived Merge",
            treeType = FamilyTree.TREE_TYPE_MERGED_CLAN,
            isSoftDeleted = true
        )

        val result = FirestoreHelper.filterActiveTrees(
            listOf(personalActive, personalDeleted, mergedActive, mergedDeleted)
        )

        assertEquals(listOf("t1", "m1"), result.map { it.id })
    }

    @Test
    fun validateTreeRename_enforcesLengthAndNormalizesWhitespace() {
        assertNull(FirestoreHelper.validateTreeRename(""))
        assertNull(FirestoreHelper.validateTreeRename("   "))
        assertNull(FirestoreHelper.validateTreeRename("A"))
        assertNull(FirestoreHelper.validateTreeRename("X".repeat(61)))

        assertEquals("Cruz Family", FirestoreHelper.validateTreeRename("  Cruz   Family  "))
        assertEquals("AB", FirestoreHelper.validateTreeRename("AB"))
        assertEquals("Y".repeat(60), FirestoreHelper.validateTreeRename("Y".repeat(60)))
    }

    @Test
    fun normalizeInviteCode_stripsPunctuationUppercasesAndCapsAt6() {
        assertEquals("DC2488", FirestoreHelper.normalizeInviteCode(" dc-24 88 "))
        assertEquals("CS882M", FirestoreHelper.normalizeInviteCode("cs882mExtra"))
        assertEquals("", FirestoreHelper.normalizeInviteCode("---"))
        assertEquals("A1B", FirestoreHelper.normalizeInviteCode("a!1@b"))
    }

    @Test
    fun resolveRoleLabel_distinguishesOwnerCoOwnerEditorAndViewer() {
        val personalOwned = FamilyTree(id = "t1", name = "Cruz", ownerId = "u1")
        val mergedTree = FamilyTree(
            id = "m1",
            name = "Cruz-Santos Clan",
            ownerId = "partner",
            treeType = FamilyTree.TREE_TYPE_MERGED_CLAN,
            coOwnerIds = listOf("u1")
        )
        val sharedTree = FamilyTree(id = "s1", name = "Santos Family", ownerId = "partner")

        assertEquals("Owner", FirestoreHelper.resolveRoleLabel(personalOwned, "u1", null))
        assertEquals("Co-Owner", FirestoreHelper.resolveRoleLabel(mergedTree, "u1", null))
        assertEquals("Editor", FirestoreHelper.resolveRoleLabel(sharedTree, "u1", "Editor"))
        assertEquals("Viewer", FirestoreHelper.resolveRoleLabel(sharedTree, "u1", "Viewer"))
        assertEquals("Viewer", FirestoreHelper.resolveRoleLabel(sharedTree, "u1", null))
    }

    @Test
    fun switcherComputeInitials_formatsSingleAndMultiWordNames() {
        assertEquals("C", FamilyTreeSwitcherBottomSheet.computeInitials("Cruz"))
        assertEquals("SF", FamilyTreeSwitcherBottomSheet.computeInitials("Santos Family"))
        assertEquals("F", FamilyTreeSwitcherBottomSheet.computeInitials("   "))
    }

    @Test
    fun centralTreeSynchronizer_dispatchesActiveTreeSwitchAcrossAllSubscribers() {
        val sync = CentralTreeSynchronizer.getInstance()
        var receivedSwitch: TreeSyncEvent? = null
        var receivedRename: TreeSyncEvent? = null

        val listener = object : SyncEventListener {
            override val subscriberKey: String = "TestSwitcherListener"
            override val screenType: AffectedScreen = AffectedScreen.HOME_OVERVIEW
            override val interestedTreeId: String = "old_tree_id"

            override fun onSyncEvent(event: TreeSyncEvent) {
                if (event.changeType == SyncChangeType.ACTIVE_TREE_SWITCHED) {
                    receivedSwitch = event
                } else if (event.changeType == SyncChangeType.TREE_RENAMED) {
                    receivedRename = event
                }
            }
        }

        sync.registerListener(listener)
        try {
            sync.notifyActiveTreeSwitched("new_tree_id", "UnitTest")
            assertEquals("new_tree_id", receivedSwitch?.treeId)
            assertTrue(receivedSwitch?.isConfirmedSave == true)

            sync.notifyTreeRenamed("old_tree_id", "Cruz Heritage", "UnitTest")
            assertEquals("Cruz Heritage", receivedRename?.relationshipChange?.newValue)
        } finally {
            sync.unregisterListener(listener)
        }
    }

    @Test
    fun joinAndCreateRouteExtras_haveStableExpectedKeys() {
        assertFalse(JoinTreeActivity.EXTRA_FORCE_JOIN_FORM.isBlank())
        assertEquals("PENDING_TREE_ID", JoinTreeActivity.EXTRA_PENDING_TREE_ID)
        assertFalse(CreateTreeActivity.EXTRA_RETURN_TO_HOME.isBlank())
    }
}
