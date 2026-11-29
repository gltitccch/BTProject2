package com.example.btproject2

import com.example.btproject2.engine.BloodRelationshipEngine
import com.example.btproject2.engine.BloodlineFlowGraphBuilder
import com.example.btproject2.engine.BloodlineStateEngine
import com.example.btproject2.engine.BloodlineTracer
import com.example.btproject2.engine.FlowEdgeKind
import com.example.btproject2.engine.GenerationHierarchyEngine
import com.example.btproject2.models.Person
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Comprehensive verification suite for KinTrace's Global Link Integrity & Multi-User Shield.
 * Covers Phase 1 (Tracing, Generations & Flow Safety) and expands across subsequent phases.
 */
class LinkIntegrityShieldTest {

    private val tracer = BloodlineTracer()
    private val bloodEngine = BloodRelationshipEngine()

    @Test
    fun `phase1_danglingDeletedParent_dropsConfidenceAndSurfacesBrokenLinkWarning`() {
        val dad = Person(id = "dad", firstName = "Tomas", lastName = "Santos", gender = "Male")
        // Both siblings share dad, while bro1's mother points to a deleted person ID
        val bro1 = Person(
            id = "b1", firstName = "Marco", lastName = "Santos", gender = "Male",
            fatherId = "dad", motherId = "deleted_mom_999"
        )
        val bro2 = Person(
            id = "b2", firstName = "Paolo", lastName = "Santos", gender = "Male",
            fatherId = "dad", motherId = null
        )
        val map = listOf(dad, bro1, bro2).associateBy { it.id }

        val res = tracer.trace("b1", "b2", map)
        assertTrue(res.isBiologicalBloodRelated)
        assertTrue("Deleted mother must drop confidence below 100", res.confidenceScore <= 75)
        assertTrue("Broken link warnings must clearly name broken mother link", res.brokenLinkWarnings.any { it.contains("mother", ignoreCase = true) })
        assertTrue("Missing parent hints must alert user to broken mother slot", res.missingParentHints.any { it.contains("mother", ignoreCase = true) })
    }

    @Test
    fun `phase1_selfParentAndDanglingBlankIds_neverTriggerFalseAdoptiveSiblings`() {
        val alice = Person(
            id = "a", firstName = "Alice", gender = "Female",
            fatherId = "", fatherRelationshipType = "Adoptive",
            motherId = "deleted_adopter", motherRelationshipType = "Adoptive"
        )
        val bob = Person(
            id = "b", firstName = "Bob", gender = "Male",
            fatherId = "   ", fatherRelationshipType = "Adoptive",
            motherId = "deleted_adopter", motherRelationshipType = "Adoptive"
        )
        val selfLink = Person(
            id = "c", firstName = "Carl", gender = "Male",
            fatherId = "c", fatherRelationshipType = "Adoptive"
        )
        val map = listOf(alice, bob, selfLink).associateBy { it.id }

        val abRes = tracer.trace("a", "b", map)
        assertFalse("Blank/deleted parent IDs must NEVER falsely prohibit marriage as Adoptive Siblings", abRes.isMarriageProhibited)
        assertFalse(abRes.relationshipType.contains("Adoptive", ignoreCase = true))
        assertTrue("Broken link warning must still surface for deleted_adopter", abRes.brokenLinkWarnings.isNotEmpty())

        val acRes = tracer.trace("a", "c", map)
        assertFalse(acRes.isMarriageProhibited)
        assertTrue(acRes.brokenLinkWarnings.any { it.contains("own father", ignoreCase = true) })
    }

    @Test
    fun `phase1_whitespacePaddedAdoptiveAndStepTypes_preserveLegalImpediments`() {
        val adopter = Person(id = "p1", firstName = "Jose", gender = "Male")
        val child = Person(
            id = "c1", firstName = "Ana", gender = "Female",
            fatherId = "p1", fatherRelationshipType = " Adoptive "
        )
        val bioSon = Person(
            id = "s1", firstName = "Juan", gender = "Male",
            fatherId = "p1", fatherRelationshipType = " Biological "
        )
        val stepDaughter = Person(
            id = "sd1", firstName = "Rosa", gender = "Female",
            fatherId = "p1", fatherRelationshipType = "  Step "
        )
        val map = listOf(adopter, child, bioSon, stepDaughter).associateBy { it.id }

        val adoptRes = tracer.trace("p1", "c1", map)
        assertEquals("Adopting Parent", adoptRes.relationshipType)
        assertTrue(adoptRes.isMarriageProhibited)

        val adoptSibRes = tracer.trace("c1", "s1", map)
        assertEquals("Adoptive Siblings", adoptSibRes.relationshipType)
        assertTrue(adoptSibRes.isMarriageProhibited)

        val stepRes = tracer.trace("p1", "sd1", map)
        assertEquals("Step-Parent", stepRes.relationshipType)
        assertTrue(stepRes.isMarriageProhibited)
    }

    @Test
    fun `phase1_parentChildCycle_noBloodDoubleCountingAndNoGenerationExplosion`() {
        val a = Person(id = "a", firstName = "Elena", gender = "Female", motherId = "b")
        val b = Person(id = "b", firstName = "Clara", gender = "Female", motherId = "a")
        val child = Person(id = "c", firstName = "Dina", gender = "Female", motherId = "b")
        val map = listOf(a, b, child).associateBy { it.id }

        val cycleTrace = tracer.trace("a", "b", map)
        assertTrue(cycleTrace.isBiologicalBloodRelated)
        assertTrue("Direct cycle must not inflate shared blood above 50%, was ${cycleTrace.sharedBloodPercentage}", cycleTrace.sharedBloodPercentage <= 50.0)
        assertTrue("Cycle must surface a broken-link loop warning", cycleTrace.brokenLinkWarnings.any { it.contains("loop", ignoreCase = true) })
        assertTrue("Must not emit contradictory parent+child compound roles", cycleTrace.compoundRoles.isEmpty())

        val gens = GenerationHierarchyEngine.computeGenerations1Based(map.values.toList())
        assertEquals(1, gens.values.minOrNull())
        assertTrue("Generation span must stay small even with a cycle, was ${gens.values.maxOrNull()}", (gens.values.maxOrNull() ?: 99) <= 4)

        val depth = GenerationHierarchyEngine.computeUpwardAncestorDepth(a, map)
        assertEquals(1, depth)
        val countWithin4 = GenerationHierarchyEngine.countUpwardAncestorsWithin4Degrees(a, map)
        assertEquals("Cycle ancestor count must exclude self and not double count", 1, countWithin4)
    }

    @Test
    fun `phase1_sameFatherAndMotherId_nonBioFatherDoesNotSeverBiologicalMother`() {
        val mom = Person(id = "m", firstName = "Maria", gender = "Female")
        val gm = Person(id = "gm", firstName = "Luz", gender = "Female")
        val momWithGm = mom.copy(motherId = "gm")
        val child = Person(
            id = "c", firstName = "Marco", gender = "Male",
            fatherId = "m", fatherRelationshipType = "Step",
            motherId = "m", motherRelationshipType = "Biological"
        )
        val map = listOf(gm, momWithGm, child).associateBy { it.id }

        val traceToGm = tracer.trace("c", "gm", map)
        assertTrue("Non-bio father with same ID must not block bio mother path", traceToGm.isBiologicalBloodRelated)
        assertEquals(25.0, traceToGm.sharedBloodPercentage, 0.01)
        assertTrue("Duplicate father/mother ID must surface warning", traceToGm.brokenLinkWarnings.any { it.contains("same relative", ignoreCase = true) })

        val snap = BloodlineStateEngine.BloodlineGraphSnapshot.fromPersonMap(map)
        assertEquals("bioChildrenByParentId must not duplicate child ID", 1, snap.bioChildrenByParentId["m"]?.size)
    }

    @Test
    fun `phase1_missingTracedMember_returnsSafeFallbackAndNonBloodFlowDoesNotSay50Percent`() {
        val p1 = Person(id = "p1", firstName = "Adopter", gender = "Male")
        val p2 = Person(id = "p2", firstName = "Adopted", gender = "Male", fatherId = "p1", fatherRelationshipType = "Adoptive")
        val p3 = Person(id = "p3", firstName = "BioChild", gender = "Female", fatherId = "p1", fatherRelationshipType = "Biological")
        val partialMap = mapOf("p1" to p1) // p2 missing

        val missingRes = tracer.trace("p1", "p2", partialMap)
        assertFalse(missingRes.isRelated)
        assertEquals("Member Unavailable", missingRes.relationshipType)
        assertTrue(missingRes.brokenLinkWarnings.isNotEmpty())

        val fullMap = listOf(p1, p2, p3).associateBy { it.id }
        val adoptSibTrace = tracer.trace("p2", "p3", fullMap)
        val flowModel = BloodlineFlowGraphBuilder.build(adoptSibTrace, fullMap)
        assertTrue(flowModel.edges.isNotEmpty())
        val adoptiveEdge = flowModel.edges.first { it.fromId == "p2" || it.toId == "p2" }
        assertEquals(FlowEdgeKind.LEGACY_NON_BLOOD, adoptiveEdge.kind)
        assertEquals("0% Legacy", adoptiveEdge.pillLabel)

        val p4 = Person(id = "p4", firstName = "AdoptedGirl", gender = "Female", fatherId = "p1", fatherRelationshipType = "Adoptive")
        val twoAdoptedMap = listOf(p1, p2, p4).associateBy { it.id }
        val twoAdoptedTrace = tracer.trace("p2", "p4", twoAdoptedMap)
        val twoAdoptedFlow = BloodlineFlowGraphBuilder.build(twoAdoptedTrace, twoAdoptedMap)
        assertTrue(twoAdoptedFlow.edges.isNotEmpty())
        assertTrue(twoAdoptedFlow.edges.all { it.kind == FlowEdgeKind.LEGACY_NON_BLOOD })
        assertTrue(twoAdoptedFlow.edges.none { it.kind == FlowEdgeKind.BIOLOGICAL_BLOOD || it.pillLabel == "50%" })

        // BloodRelationshipEngine must also reject self-links gracefully
        assertTrue(bloodEngine.findSiblings("p1", fullMap).isEmpty())
    }

    @Test
    fun `phase2_strictGenderToSlot_and_sameParentEvenWhenPolicy1Flagged_and_danglingValidation`() {
        val maria = Person(id = "m1", firstName = "Maria", gender = "Female", birthDate = "1970-01-01")
        val jose = Person(id = "f1", firstName = "Jose", gender = "Male", birthDate = "1970-01-01")
        val child = Person(id = "c1", firstName = "Marco", gender = "Male", birthDate = "1998-01-01")
        val list = listOf(maria, jose, child)

        val femaleAsFather = com.example.btproject2.engine.FamilyLinkValidator.validateParentChild(maria, child, "father", list)
        assertFalse("Female member must be blocked from Father slot", femaleAsFather.isValid)
        assertTrue(femaleAsFather.errors.any { it.title.contains("Wrong Parent Slot", ignoreCase = true) })

        val maleAsMother = com.example.btproject2.engine.FamilyLinkValidator.validateParentChild(jose, child, "mother", list)
        assertFalse("Male member must be blocked from Mother slot", maleAsMother.isValid)
        assertTrue(maleAsMother.errors.any { it.title.contains("Wrong Parent Slot", ignoreCase = true) })

        // Even with isVerifiedConsanguineousBirth = true, same ID in both Father & Mother slots must be rejected
        val sameBoth = child.copy(
            fatherId = "f1",
            motherId = "f1",
            isVerifiedConsanguineousBirth = true,
            formerSpouseIds = listOf("ghost_ex_1")
        )
        val compCheck = com.example.btproject2.engine.FamilyLinkValidator.validatePersonComprehensive(sameBoth, list)
        assertFalse(compCheck.isValid)
        assertTrue(compCheck.errors.any { it.title.contains("Duplicate Parent Link", ignoreCase = true) })
        assertTrue(compCheck.errors.any { it.field == "formerSpouseIds" })
    }

    @Test
    fun `phase2_adoptiveSpouseAsParentBlocked_and_mergeDropsDanglingIds_and_scannerOmitsImpossibleAdoptive`() {
        val husband = Person(id = "h", firstName = "Leo", gender = "Male", birthDate = "1980-01-01", spouseId = "w")
        val wife = Person(id = "w", firstName = "Rosa", gender = "Female", birthDate = "1995-01-01", spouseId = "h")
        val service = com.example.btproject2.service.FamilyRelationshipService()
        val spouseAdoptRes = service.checkProposedRelationship(
            type = com.example.btproject2.service.FamilyRelationshipService.ProposedRelationshipType.ADOPTIVE_PARENT,
            primaryPersonId = wife.id,
            secondaryPersonId = husband.id,
            tree = mapOf(husband.id to husband, wife.id to wife),
            role = com.example.btproject2.service.FamilyRelationshipService.ParentRole.FATHER
        )
        assertFalse("Current spouse cannot be adopted as child", spouseAdoptRes.isAllowed)

        // MergeSimulationEngine must drop dangling/unmapped foreign parent & formerSpouse IDs
        val t1a = Person(id = "t1_a", firstName = "Ana", gender = "Female", treeId = "t1", fatherId = "dangling_foreign_dad", formerSpouseIds = listOf("dangling_ex"))
        val t2b = Person(id = "t2_b", firstName = "Ben", gender = "Male", treeId = "t2")
        val simEngine = com.example.btproject2.engine.MergeSimulationEngine()
        val sim = simEngine.simulate(
            tree1Members = listOf(t1a),
            tree2Members = listOf(t2b),
            config = com.example.btproject2.engine.MergeSimulationEngine.BridgeConfig(
                mode = com.example.btproject2.engine.MergeBridgeValidator.BridgeMode.SPOUSAL_UNION,
                personAId = "t1_a",
                personBId = "t2_b",
                masterTreeId = "master_1",
                currentUserId = "u1"
            )
        )
        assertTrue(sim.isSafe)
        val clonedAna = sim.simulatedMembers.first { it.firstName == "Ana" }
        assertEquals(null, clonedAna.fatherId)
        assertTrue(clonedAna.formerSpouseIds.isEmpty())

        // ConflictScanner omits SET_ADOPTIVE for negative age gaps and scans broken formerSpouseIds
        val youngerDad = Person(id = "yd", firstName = "Young", gender = "Male", birthDate = "2000-01-01")
        val olderChild = Person(id = "oc", firstName = "Old", gender = "Male", birthDate = "1990-01-01", fatherId = "yd", formerSpouseIds = listOf("deleted_ex"))
        val conflicts = com.example.btproject2.engine.ConflictScanner().scanAll(listOf(youngerDad, olderChild))
        val ageConflict = conflicts.first { it.type == "age_conflict" }
        assertTrue(
            "Negative age gap must NOT offer SET_ADOPTIVE",
            ageConflict.options.none { it.actionType == com.example.btproject2.engine.ConflictScanner.ResolutionActionType.SET_ADOPTIVE }
        )
        assertTrue(
            "Broken formerSpouseIds must be flagged by ConflictScanner",
            conflicts.any { it.type == "broken_link" && it.field == "formerSpouseIds" }
        )
    }

    @Test
    fun phase3_sanitizeTreeRecordsPreservesPolicy1ConsanguineousBirthWithoutWriting() {
        val father = Person(id = "f1", firstName = "Dad", gender = "Male")
        val daughter = Person(id = "d1", firstName = "Daughter", gender = "Female", fatherId = "f1")
        val verifiedChild = Person(
            id = "c1", firstName = "VerifiedChild", gender = "Male",
            fatherId = "f1", motherId = "d1",
            isVerifiedConsanguineousBirth = true,
            consanguineousParentageNote = "Verified"
        )
        val selfLoop = Person(id = "s1", firstName = "SelfLoop", gender = "Male", fatherId = "s1")

        val sanitized = com.example.btproject2.firebase.FirestoreHelper
            .sanitizeTreeRecords(listOf(father, daughter, verifiedChild, selfLoop))
            .associateBy { it.id }

        assertEquals("f1", sanitized["c1"]?.fatherId)
        assertEquals("d1", sanitized["c1"]?.motherId)
        assertNull("Self-parent loop must still be cleared in memory", sanitized["s1"]?.fatherId)
    }

    @Test
    fun phase3_clearCacheResetsPersonsAndLayouts() {
        val p = Person(id = "p1", firstName = "Alice", gender = "Female", treeId = "tree_clear_test")
        com.example.btproject2.firebase.FirestoreHelper.setCachedPersons(listOf(p), "tree_clear_test", isAuthoritativeServerSnapshot = true)
        assertEquals(1, com.example.btproject2.firebase.FirestoreHelper.getCachedPersons("tree_clear_test")?.size)

        com.example.btproject2.firebase.FirestoreHelper.clearCache()
        assertNull(com.example.btproject2.firebase.FirestoreHelper.getCachedPersons("tree_clear_test"))
        assertNull(com.example.btproject2.firebase.FirestoreHelper.getCachedCustomLayout("tree_clear_test"))
    }

    @Test
    fun phase3_realtimeSnapshotClassifiesRemoteParentSpouseAndProfileEdits() {
        com.example.btproject2.firebase.FirestoreHelper.clearCache()
        val sync = com.example.btproject2.sync.CentralTreeSynchronizer.getInstance()
        try {
            val treeId = "tree_sync_classification"
            val dad = Person(id = "dad", firstName = "Dad", gender = "Male", treeId = treeId)
            val mom = Person(id = "mom", firstName = "Mom", gender = "Female", treeId = treeId)
            val child = Person(id = "child", firstName = "Child", gender = "Male", treeId = treeId)

            // 1. Remote parent link edit
            sync.resetForTesting()
            com.example.btproject2.firebase.FirestoreHelper.setCachedPersons(listOf(dad, mom, child), treeId, isAuthoritativeServerSnapshot = true)
            sync.processRealtimeSnapshotUpdate(treeId, listOf(dad, mom, child.copy(fatherId = "dad")))
            assertTrue(
                "Remote parent link change must emit PARENT_CHILD_RELATIONSHIP_CHANGED",
                sync.getRecentEvents().any { it.changeType == com.example.btproject2.sync.SyncChangeType.PARENT_CHILD_RELATIONSHIP_CHANGED }
            )

            // 2. Remote spouse link edit
            sync.resetForTesting()
            val linkedChild = child.copy(fatherId = "dad")
            com.example.btproject2.firebase.FirestoreHelper.setCachedPersons(listOf(dad, mom, linkedChild), treeId, isAuthoritativeServerSnapshot = true)
            sync.processRealtimeSnapshotUpdate(
                treeId,
                listOf(dad.copy(spouseId = "mom", maritalStatus = "Married"), mom.copy(spouseId = "dad", maritalStatus = "Married"), linkedChild)
            )
            assertTrue(
                "Remote spouse link change must emit SPOUSE_RELATIONSHIP_CHANGED",
                sync.getRecentEvents().any { it.changeType == com.example.btproject2.sync.SyncChangeType.SPOUSE_RELATIONSHIP_CHANGED }
            )

            // 3. Remote pure profile edit
            sync.resetForTesting()
            val dMarried = dad.copy(spouseId = "mom", maritalStatus = "Married")
            val mMarried = mom.copy(spouseId = "dad", maritalStatus = "Married")
            com.example.btproject2.firebase.FirestoreHelper.setCachedPersons(listOf(dMarried, mMarried, linkedChild), treeId, isAuthoritativeServerSnapshot = true)
            sync.processRealtimeSnapshotUpdate(
                treeId,
                listOf(dMarried, mMarried, linkedChild.copy(birthPlace = "Manila"))
            )
            assertTrue(
                "Pure profile edit must emit PROFILE_EDITED",
                sync.getRecentEvents().any { it.changeType == com.example.btproject2.sync.SyncChangeType.PROFILE_EDITED }
            )
        } finally {
            sync.resetForTesting()
            com.example.btproject2.firebase.FirestoreHelper.clearCache()
        }
    }
}
