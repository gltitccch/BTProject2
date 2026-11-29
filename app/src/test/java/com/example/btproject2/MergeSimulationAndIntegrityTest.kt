package com.example.btproject2

import com.example.btproject2.engine.MergeBridgeValidator
import com.example.btproject2.engine.MergeSimulationEngine
import com.example.btproject2.firebase.FirestoreHelper
import com.example.btproject2.models.AttachedDocument
import com.example.btproject2.models.MarriageRecord
import com.example.btproject2.models.Person
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MergeSimulationAndIntegrityTest {

    private val engine = MergeSimulationEngine()

    @Test
    fun perTreeUuidIsolation_collidingOriginalIdsNeverOverwriteOrDropLinks() {
        val t1Parent = Person(id = "p1", firstName = "Arthur", lastName = "Russell", gender = "Male", birthDate = "1940-01-01")
        val t1Child = Person(id = "c1", firstName = "George", lastName = "Russell", gender = "Male", birthDate = "1970-01-01", fatherId = "p1")

        // Tree 2 reuses identical IDs ("p1", "c1")
        val t2Parent = Person(id = "p1", firstName = "Walter", lastName = "Hayes", gender = "Male", birthDate = "1942-01-01")
        val t2Child = Person(id = "c1", firstName = "Victoria", lastName = "Hayes", gender = "Female", birthDate = "1972-01-01", fatherId = "p1")

        val result = engine.simulate(
            tree1Members = listOf(t1Parent, t1Child),
            tree2Members = listOf(t2Parent, t2Child),
            config = MergeSimulationEngine.BridgeConfig(
                mode = MergeBridgeValidator.BridgeMode.SPOUSAL_UNION,
                personAId = "c1",
                personBId = "c1"
            )
        )

        assertTrue("Expected safe simulation despite colliding original IDs: ${result.blockReason}", result.isSafe)
        assertEquals(4, result.simulatedMembers.size)
        assertEquals(4, result.simulatedMembers.map { it.id }.toSet().size)

        val simGeorge = result.simulatedMembers.first { it.firstName == "George" }
        val simArthur = result.simulatedMembers.first { it.firstName == "Arthur" }
        val simVictoria = result.simulatedMembers.first { it.firstName == "Victoria" }
        val simWalter = result.simulatedMembers.first { it.firstName == "Walter" }

        assertEquals(simArthur.id, simGeorge.fatherId)
        assertEquals(simWalter.id, simVictoria.fatherId)
        assertEquals(simVictoria.id, simGeorge.spouseId)
        assertEquals(simGeorge.id, simVictoria.spouseId)
    }

    @Test
    fun marriageRecordsRemappedAndCreatedOnSpousalUnion() {
        val spousePast = Person(id = "ex1", firstName = "Lina", lastName = "Santos", gender = "Female", birthDate = "1968-01-01", maritalStatus = "Divorced")
        val steve = Person(
            id = "st1",
            firstName = "Steve",
            lastName = "Russell",
            gender = "Male",
            birthDate = "1965-01-01",
            maritalStatus = "Divorced",
            formerSpouseIds = listOf("ex1"),
            marriageRecords = listOf(MarriageRecord(spouseId = "ex1", startDate = "1990-01-01", status = "Divorced"))
        )
        val arham = Person(id = "ar1", firstName = "Arham", lastName = "Patel", gender = "Female", birthDate = "1970-01-01", maritalStatus = "Single")

        val result = engine.simulate(
            tree1Members = listOf(spousePast, steve),
            tree2Members = listOf(arham),
            config = MergeSimulationEngine.BridgeConfig(
                mode = MergeBridgeValidator.BridgeMode.SPOUSAL_UNION,
                personAId = "st1",
                personBId = "ar1"
            )
        )

        assertTrue(result.blockReason ?: "", result.isSafe)
        val clonedLina = result.simulatedMembers.first { it.firstName == "Lina" }
        val clonedSteve = result.simulatedMembers.first { it.firstName == "Steve" }
        val clonedArham = result.simulatedMembers.first { it.firstName == "Arham" }

        assertNotEquals("ex1", clonedSteve.marriageRecords.first().spouseId)
        assertNotNull(clonedSteve.marriageRecordFor(clonedLina.id))
        assertNotNull(clonedSteve.marriageRecordFor(clonedArham.id))
        assertNotNull(clonedArham.marriageRecordFor(clonedSteve.id))
    }

    @Test
    fun parentChildSwapAndBlankGenderRejection() {
        val childInTreeA = Person(id = "a1", firstName = "Leo", lastName = "Cruz", gender = "Male", birthDate = "2000-01-01")
        val motherInTreeB = Person(id = "b1", firstName = "Elena", lastName = "Cruz", gender = "Female", birthDate = "1970-01-01")
        val unspecifiedParent = Person(id = "u1", firstName = "Alex", lastName = "NoGender", gender = "", birthDate = "1970-01-01")

        // Swapped direction: Tree B (Elena) is Parent of Tree A (Leo)
        val swappedRes = engine.simulate(
            tree1Members = listOf(childInTreeA),
            tree2Members = listOf(motherInTreeB),
            config = MergeSimulationEngine.BridgeConfig(
                mode = MergeBridgeValidator.BridgeMode.PARENT_CHILD,
                personAId = "a1",
                personBId = "b1",
                parentIsTreeB = true
            )
        )
        assertTrue(swappedRes.blockReason ?: "", swappedRes.isSafe)
        val simLeo = swappedRes.simulatedMembers.first { it.firstName == "Leo" }
        val simElena = swappedRes.simulatedMembers.first { it.firstName == "Elena" }
        assertEquals(simElena.id, simLeo.motherId)
        assertEquals("Biological", simLeo.motherRelationshipType)

        // Blank parent gender must be rejected rather than silently defaulted to Father
        val invalidRes = engine.simulate(
            tree1Members = listOf(childInTreeA),
            tree2Members = listOf(unspecifiedParent),
            config = MergeSimulationEngine.BridgeConfig(
                mode = MergeBridgeValidator.BridgeMode.PARENT_CHILD,
                personAId = "a1",
                personBId = "u1",
                parentIsTreeB = true
            )
        )
        assertFalse(invalidRes.isSafe)
        assertTrue(invalidRes.blockReason?.contains("gender", ignoreCase = true) == true)
    }

    @Test
    fun sharedAncestor_preservesProfileFieldsAndAvoidsLivingSpouseDuplication() {
        val wifeA = Person(id = "wa", firstName = "Clara", lastName = "Hayes", gender = "Female", birthDate = "1955-01-01", spouseId = "ha")
        val hubA = Person(id = "ha", firstName = "Walter", lastName = "Hayes", gender = "Male", birthDate = "1950-01-01", spouseId = "wa", maritalStatus = "Married")

        val wifeB = Person(id = "wb", firstName = "Clara", lastName = "Hayes", gender = "Female", birthDate = "1955-01-01", spouseId = "hb")
        val hubB = Person(
            id = "hb",
            firstName = "Walter",
            lastName = "Hayes",
            gender = "Male",
            birthDate = "1950-01-01",
            birthPlace = "Cebu City",
            biography = "Family historian",
            spouseId = "wb",
            maritalStatus = "Married",
            documents = listOf(AttachedDocument(id = "doc1", name = "Birth Certificate"))
        )

        val res = engine.simulate(
            tree1Members = listOf(wifeA, hubA),
            tree2Members = listOf(wifeB, hubB),
            config = MergeSimulationEngine.BridgeConfig(
                mode = MergeBridgeValidator.BridgeMode.SHARED_ANCESTOR,
                personAId = "ha",
                personBId = "hb"
            )
        )

        assertTrue(res.blockReason ?: "", res.isSafe)
        val mergedWalter = res.simulatedMembers.first { it.firstName == "Walter" }
        assertEquals("Cebu City", mergedWalter.birthPlace)
        assertEquals("Family historian", mergedWalter.biography)
        assertEquals(1, mergedWalter.documents.size)
        assertFalse("Shared living spouse Clara must not be moved into formerSpouseIds", mergedWalter.formerSpouseIds.any())
    }

    @Test
    fun siblingLineage_neverOverwritesExistingParents() {
        val fatherA = Person(id = "fa", firstName = "Mario", lastName = "Reyes", gender = "Male", birthDate = "1945-01-01")
        val sibA = Person(id = "sa", firstName = "Carlo", lastName = "Reyes", gender = "Male", birthDate = "1972-01-01", fatherId = "fa")
        val fatherB = Person(id = "fb", firstName = "Ramon", lastName = "Cruz", gender = "Male", birthDate = "1947-01-01")
        val sibB = Person(id = "sb", firstName = "Elena", lastName = "Cruz", gender = "Female", birthDate = "1975-01-01", fatherId = "fb")

        val res = engine.simulate(
            tree1Members = listOf(fatherA, sibA),
            tree2Members = listOf(fatherB, sibB),
            config = MergeSimulationEngine.BridgeConfig(
                mode = MergeBridgeValidator.BridgeMode.SIBLING_LINEAGE,
                personAId = "sa",
                personBId = "sb"
            )
        )

        val simCarlo = res.simulatedMembers.first { it.firstName == "Carlo" }
        val simElena = res.simulatedMembers.first { it.firstName == "Elena" }
        val simMario = res.simulatedMembers.first { it.firstName == "Mario" }
        val simRamon = res.simulatedMembers.first { it.firstName == "Ramon" }

        assertEquals(simMario.id, simCarlo.fatherId)
        assertEquals(simRamon.id, simElena.fatherId)
    }

    @Test
    fun twoPassDeduplication_mergesUndatedChildrenAfterParentsDeduplicate() {
        val father1 = Person(id = "f1", firstName = "Walter", lastName = "Hayes", gender = "Male", birthDate = "1950-01-01")
        val father2 = Person(id = "f2", firstName = "Walter", lastName = "Hayes", gender = "Male", birthDate = "1950-01-01")
        // Undated child duplicates whose parents (f1 vs f2) deduplicate during Pass 1
        val child1 = Person(id = "c1", firstName = "Marvin", lastName = "Hayes", gender = "Male", birthDate = "", fatherId = "f1")
        val child2 = Person(id = "c2", firstName = "Marvin", lastName = "Hayes", gender = "Male", birthDate = "", fatherId = "f2")

        val plan = FirestoreHelper.planTreeDeduplication(listOf(father1, father2, child1, child2))
        assertEquals(2, plan.cleanedMembers.size)
        assertEquals(2, plan.duplicateIdsToDelete.size)
    }
}
