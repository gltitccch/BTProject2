package com.example.btproject2

import com.example.btproject2.engine.ClanBridgeMatcher
import com.example.btproject2.engine.MergeBridgeValidator
import com.example.btproject2.models.FamilyTree
import com.example.btproject2.models.Person
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClanBridgeMatcherTest {

    @Test
    fun findTopSuggestions_prefersExactSharedRelativeMatch() {
        val treeA = listOf(
            Person(id = "a1", firstName = "Rosa", lastName = "Santos", gender = "Female", birthDate = "1945-04-12", treeId = "tA"),
            Person(id = "a2", firstName = "Marco", lastName = "Santos", gender = "Male", birthDate = "1972-02-01", motherId = "a1", treeId = "tA")
        )
        val treeB = listOf(
            Person(id = "b1", firstName = "Rosa", lastName = "Santos", gender = "Female", birthDate = "1945-08-20", treeId = "tB"),
            Person(id = "b2", firstName = "Elena", lastName = "Reyes", gender = "Female", birthDate = "1974-09-10", motherId = "b1", treeId = "tB")
        )

        val suggestions = ClanBridgeMatcher.findTopSuggestions(treeA, treeB)
        assertTrue(suggestions.isNotEmpty())
        val top = suggestions.first()
        assertEquals(MergeBridgeValidator.BridgeMode.SHARED_ANCESTOR, top.mode)
        assertEquals("a1", top.personA.id)
        assertEquals("b1", top.personB.id)
    }

    @Test
    fun findTopSuggestions_detectsSpouseCandidateUsingMaidenNameHint() {
        val treeA = listOf(
            Person(id = "a1", firstName = "Juan", lastName = "Santos", gender = "Male", birthDate = "1990-01-01", maritalStatus = "Single", treeId = "tA")
        )
        val treeB = listOf(
            Person(id = "b1", firstName = "Maria", lastName = "Santos", maidenName = "Reyes", gender = "Female", birthDate = "1992-05-05", maritalStatus = "Single", treeId = "tB")
        )

        val suggestions = ClanBridgeMatcher.findTopSuggestions(treeA, treeB)
        assertEquals(1, suggestions.size)
        assertEquals(MergeBridgeValidator.BridgeMode.SPOUSAL_UNION, suggestions.first().mode)
    }

    @Test
    fun findTopSuggestions_detectsParentChildAndSkipsAlreadyMarriedBigamy() {
        val treeA = listOf(
            Person(id = "a_father", firstName = "Carlos", lastName = "Delgado", gender = "Male", birthDate = "1960-03-01", spouseId = "a_spouse", maritalStatus = "Married", treeId = "tA"),
            Person(id = "a_spouse", firstName = "Luisa", lastName = "Delgado", gender = "Female", birthDate = "1962-03-01", spouseId = "a_father", maritalStatus = "Married", treeId = "tA")
        )
        val treeB = listOf(
            Person(id = "b_child", firstName = "Mateo", lastName = "Delgado", gender = "Male", birthDate = "1992-07-11", treeId = "tB")
        )

        val suggestions = ClanBridgeMatcher.findTopSuggestions(treeA, treeB)
        assertTrue(suggestions.any { it.mode == MergeBridgeValidator.BridgeMode.PARENT_CHILD && it.personA.id == "a_father" })
        assertTrue(suggestions.none { it.mode == MergeBridgeValidator.BridgeMode.SPOUSAL_UNION })
    }

    @Test
    fun findDuplicateMergedClan_catchesReorderedPairAndMultiFamilyHubs() {
        val hub = FamilyTree(
            id = "hub1",
            name = "Santos Extended Clan",
            treeType = FamilyTree.TREE_TYPE_MERGED_CLAN,
            sourceTree1Id = "t_santos",
            sourceTree2Id = "t_reyes",
            connectedSourceTreeIds = listOf("t_santos", "t_reyes", "t_cruz", "t_mendoza")
        )

        val matchDirect = ClanBridgeMatcher.findDuplicateMergedClan("t_santos", "t_reyes", listOf(hub))
        val matchReversed = ClanBridgeMatcher.findDuplicateMergedClan("t_cruz", "t_santos", listOf(hub))
        val nonMatch = ClanBridgeMatcher.findDuplicateMergedClan("t_santos", "t_villanueva", listOf(hub))

        assertNotNull(matchDirect)
        assertEquals("hub1", matchDirect?.id)
        assertNotNull(matchReversed)
        assertEquals("hub1", matchReversed?.id)
        assertNull(nonMatch)
    }

    @Test
    fun findFloatingClusters_isolatesDisconnectedGroupsOutsideMainTree() {
        val main = listOf(
            Person(id = "m1", firstName = "Grandpa", lastName = "Santos", spouseId = "m2"),
            Person(id = "m2", firstName = "Grandma", lastName = "Santos", spouseId = "m1"),
            Person(id = "m3", firstName = "Dad", lastName = "Santos", fatherId = "m1", motherId = "m2"),
            Person(id = "m4", firstName = "Child", lastName = "Santos", fatherId = "m3")
        )
        val floatingBranch = listOf(
            Person(id = "f1", firstName = "Roberto", lastName = "Santos", birthDate = "1968-01-01"),
            Person(id = "f2", firstName = "Clara", lastName = "Santos", birthDate = "1996-02-02", fatherId = "f1"),
            Person(id = "f3", firstName = "Miguel", lastName = "Santos", birthDate = "1999-03-03", fatherId = "f1")
        )
        val stray = Person(id = "s1", firstName = "Lina", lastName = "Cruz", birthDate = "2002-04-04")

        val clusters = ClanBridgeMatcher.findFloatingClusters(main + floatingBranch + stray)
        assertEquals(2, clusters.size)
        assertEquals(3, clusters[0].members.size)
        assertEquals("Roberto Santos + 2 relatives", clusters[0].summaryTitle)
        assertEquals(1, clusters[1].members.size)
        assertEquals("Lina Cruz", clusters[1].summaryTitle)

        // Connected-only check
        assertTrue(ClanBridgeMatcher.findFloatingClusters(main).isEmpty())
    }
}
