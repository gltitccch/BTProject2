package com.example.btproject2

import com.example.btproject2.engine.TreeGridLayoutEngine
import com.example.btproject2.firebase.FirestoreHelper
import com.example.btproject2.models.MarriageRecord
import com.example.btproject2.models.Person
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class RepeatedLinkUnlinkStabilityTest {

    @Before
    fun setUp() {
        FirestoreHelper.invalidateCache()
    }

    @After
    fun tearDown() {
        FirestoreHelper.invalidateCache()
    }

    @Test
    fun setCachedPersons_tenRapidBiologicalAndAdoptiveLinkUnlinkCycles_neverRevertsToStaleServerSnapshot() {
        val treeId = "tree_stress_links"
        val dad = Person(id = "dad", treeId = treeId, firstName = "Pedro", lastName = "Santos", gender = "Male", updatedAt = 1000L)
        val mom = Person(id = "mom", treeId = treeId, firstName = "Maria", lastName = "Reyes", gender = "Female", updatedAt = 1000L)
        val adoptDad = Person(id = "adad", treeId = treeId, firstName = "Ramon", lastName = "Cruz", gender = "Male", updatedAt = 1000L)
        val childBase = Person(id = "kid", treeId = treeId, firstName = "Carlo", lastName = "Santos", gender = "Male", updatedAt = 1000L)

        FirestoreHelper.setCachedPersons(listOf(dad, mom, adoptDad, childBase), authoritativeTreeId = treeId, isAuthoritativeServerSnapshot = true)

        var ts = 2000L
        for (cycle in 1..10) {
            // Link biological father, mother, and adoptive father
            ts += 100L
            val linkedKid = childBase.copy(
                fatherId = dad.id,
                fatherRelationshipType = "Biological",
                motherId = mom.id,
                motherRelationshipType = "Biological",
                adoptiveFatherId = adoptDad.id,
                updatedAt = ts
            )
            FirestoreHelper.updatePersonInCache(linkedKid, allowBlankOverwrite = true)

            // Simulate a stale server snapshot from an earlier unlink arriving late
            val staleUnlinkedServer = childBase.copy(
                fatherId = null,
                motherId = null,
                adoptiveFatherId = null,
                updatedAt = ts - 50L
            )
            FirestoreHelper.setCachedPersons(
                listOf(dad, mom, adoptDad, staleUnlinkedServer),
                authoritativeTreeId = treeId,
                isAuthoritativeServerSnapshot = true
            )
            val afterStaleOnLink = FirestoreHelper.getCachedPersons(treeId)!!.first { it.id == "kid" }
            assertEquals("Cycle $cycle: stale server snapshot must not erase new father link", dad.id, afterStaleOnLink.fatherId)
            assertEquals("Cycle $cycle: stale server snapshot must not erase new mother link", mom.id, afterStaleOnLink.motherId)
            assertEquals("Cycle $cycle: stale server snapshot must not erase new adoptive link", adoptDad.id, afterStaleOnLink.adoptiveFatherId)
            assertEquals("Cycle $cycle: updatedAt must never rewind", ts, afterStaleOnLink.updatedAt)

            // Now UNLINK all three slots
            ts += 100L
            val unlinkedKid = linkedKid.copy(
                fatherId = null,
                fatherRelationshipType = "",
                motherId = null,
                motherRelationshipType = "",
                adoptiveFatherId = null,
                updatedAt = ts
            )
            FirestoreHelper.updatePersonInCache(unlinkedKid, allowBlankOverwrite = true)

            // Simulate a stale server snapshot from the previous LINK arriving late!
            FirestoreHelper.setCachedPersons(
                listOf(dad, mom, adoptDad, linkedKid),
                authoritativeTreeId = treeId,
                isAuthoritativeServerSnapshot = true
            )
            val afterStaleOnUnlink = FirestoreHelper.getCachedPersons(treeId)!!.first { it.id == "kid" }
            assertNull("Cycle $cycle: stale server snapshot must NOT restore unlinked father", afterStaleOnUnlink.fatherId)
            assertNull("Cycle $cycle: stale server snapshot must NOT restore unlinked mother", afterStaleOnUnlink.motherId)
            assertNull("Cycle $cycle: stale server snapshot must NOT restore unlinked adoptive father", afterStaleOnUnlink.adoptiveFatherId)
            assertEquals("Cycle $cycle: updatedAt must stay at newest unlink timestamp", ts, afterStaleOnUnlink.updatedAt)
        }
    }

    @Test
    fun setCachedPersons_tenRapidMarriageLinkUnlinkCycles_neverSticksMarriedOrRewinds() {
        val treeId = "tree_stress_marriage"
        val personA = Person(id = "a", treeId = treeId, firstName = "Juan", lastName = "Dela Cruz", gender = "Male", maritalStatus = "Single", updatedAt = 1000L)
        val personB = Person(id = "b", treeId = treeId, firstName = "Elena", lastName = "Santos", gender = "Female", maritalStatus = "Single", updatedAt = 1000L)

        FirestoreHelper.setCachedPersons(listOf(personA, personB), authoritativeTreeId = treeId, isAuthoritativeServerSnapshot = true)

        var ts = 3000L
        for (cycle in 1..10) {
            ts += 100L
            val marriedA = personA.copy(
                spouseId = "b",
                maritalStatus = "Married",
                marriageRecords = listOf(MarriageRecord(spouseId = "b", status = "Active")),
                updatedAt = ts
            )
            val marriedB = personB.copy(
                spouseId = "a",
                maritalStatus = "Married",
                marriageRecords = listOf(MarriageRecord(spouseId = "a", status = "Active")),
                updatedAt = ts
            )
            FirestoreHelper.updatePersonInCache(marriedA, allowBlankOverwrite = true)
            FirestoreHelper.updatePersonInCache(marriedB, allowBlankOverwrite = true)

            ts += 100L
            val unlinkedA = marriedA.copy(spouseId = null, maritalStatus = "Single", marriageRecords = emptyList(), updatedAt = ts)
            val unlinkedB = marriedB.copy(spouseId = null, maritalStatus = "Single", marriageRecords = emptyList(), updatedAt = ts)
            FirestoreHelper.updatePersonInCache(unlinkedA, allowBlankOverwrite = true)
            FirestoreHelper.updatePersonInCache(unlinkedB, allowBlankOverwrite = true)

            // Stale married server snapshot arrives late
            FirestoreHelper.setCachedPersons(listOf(marriedA, marriedB), authoritativeTreeId = treeId, isAuthoritativeServerSnapshot = true)
            val cachedA = FirestoreHelper.getCachedPersons(treeId)!!.first { it.id == "a" }
            val cachedB = FirestoreHelper.getCachedPersons(treeId)!!.first { it.id == "b" }
            assertNull("Cycle $cycle: stale married snapshot must NOT re-marry A", cachedA.spouseId)
            assertNull("Cycle $cycle: stale married snapshot must NOT re-marry B", cachedB.spouseId)
            assertEquals("Single", cachedA.maritalStatus)
            assertEquals("Single", cachedB.maritalStatus)
        }
    }

    @Test
    fun treeGridLayout_activeMarriedCoupleWithStaleAnnulledRecord_rendersHeartNotX_andPreservesHistoricalFormerSpouse() {
        val treeId = "tree_heart_vs_x"
        // Case 1: Person A and Person B are actively Married, even if an old stale Annulled record lingered
        val a = Person(
            id = "a", treeId = treeId, firstName = "Juan", lastName = "Santos", gender = "Male",
            spouseId = "b", maritalStatus = "Married",
            marriageRecords = listOf(MarriageRecord(spouseId = "b", status = "Annulled"))
        )
        val b = Person(
            id = "b", treeId = treeId, firstName = "Maria", lastName = "Reyes", gender = "Female",
            spouseId = "a", maritalStatus = "Married"
        )
        val layout1 = TreeGridLayoutEngine.computeLayout(listOf(a, b))
        val activeUnion = layout1.unions.firstOrNull {
            (it.leftPersonId == "a" && it.rightPersonId == "b") || (it.leftPersonId == "b" && it.rightPersonId == "a")
        }
        assertTrue("Active married couple must appear as a union", activeUnion != null)
        assertEquals("Active married couple MUST render MARRIED (heart), never ENDED (X)", TreeGridLayoutEngine.UnionKind.MARRIED, activeUnion!!.kind)

        // Case 2: Person A has Late Spouse B (deceased/Widowed) + New Spouse C (Married)
        val lateB = Person(
            id = "b", treeId = treeId, firstName = "Elena", lastName = "Cruz", gender = "Female",
            isLiving = false, deathDate = "2010-05-01", spouseId = "a", maritalStatus = "Married"
        )
        val newC = Person(
            id = "c", treeId = treeId, firstName = "Clara", lastName = "Lopez", gender = "Female",
            isLiving = true, spouseId = "a", maritalStatus = "Married",
            marriageRecords = listOf(MarriageRecord(spouseId = "a", status = "Active"))
        )
        val remarriedA = Person(
            id = "a", treeId = treeId, firstName = "Juan", lastName = "Santos", gender = "Male",
            isLiving = true, spouseId = "c", maritalStatus = "Married",
            formerSpouseIds = listOf("b"),
            marriageRecords = listOf(
                MarriageRecord(spouseId = "b", endDate = "2010-05-01", status = "Widowed"),
                MarriageRecord(spouseId = "c", status = "Active")
            )
        )
        val layout2 = TreeGridLayoutEngine.computeLayout(listOf(remarriedA, lateB, newC), collapseFormerSpouseWings = true)
        val newUnion = layout2.unions.firstOrNull {
            (it.leftPersonId == "a" && it.rightPersonId == "c") || (it.leftPersonId == "c" && it.rightPersonId == "a")
        }
        assertTrue("New spouse union must be present", newUnion != null)
        assertEquals("New active marriage must render MARRIED (heart)", TreeGridLayoutEngine.UnionKind.MARRIED, newUnion!!.kind)
        val formerWing = layout2.formerSpouseWings.firstOrNull { it.hubPersonId == "a" }
        assertTrue("Historical Late Spouse B must remain safely in A's outer wing", formerWing != null && formerWing.entries.any { it.person.id == "b" && it.unionKind == TreeGridLayoutEngine.UnionKind.WIDOWED })
    }

    @Test
    fun enqueueLinkMutation_twentyRapidOperations_executeStrictlyInFifoOrderEvenAfterException() {
        val executionOrder = mutableListOf<Int>()
        for (i in 1..20) {
            FirestoreHelper.enqueueLinkMutation { done ->
                executionOrder.add(i)
                if (i == 7) {
                    throw RuntimeException("Simulated transient failure")
                }
                done()
            }
        }
        assertEquals((1..20).toList(), executionOrder)
    }
}
