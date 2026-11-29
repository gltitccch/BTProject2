package com.example.btproject2

import com.example.btproject2.engine.BloodlineFlowGraphBuilder
import com.example.btproject2.engine.BloodlineTracer
import com.example.btproject2.engine.FlowEdgeKind
import com.example.btproject2.models.CustomNodePosition
import com.example.btproject2.models.CustomTreeLayout
import com.example.btproject2.models.Person
import com.example.btproject2.sync.AffectedScreen
import com.example.btproject2.sync.SyncScopeResolver
import org.junit.Assert.*
import org.junit.Test

class BloodlineFlowGraphBuilderTest {

    private val tracer = BloodlineTracer()

    @Test
    fun `1_marriageBridge_recoversAllBiologicalAncestorRoutes_andHaltsAtWeddingRing`() {
        val clara = Person(id = "clara", firstName = "Clara", lastName = "Hayes", gender = "Female", spouseId = "walter")
        val walter = Person(id = "walter", firstName = "Walter", lastName = "Bennett", gender = "Male", spouseId = "clara")
        val henry = Person(id = "henry", firstName = "Henry", lastName = "Bennett", gender = "Male", fatherId = "walter", motherId = "clara")
        val margaret = Person(id = "margaret", firstName = "Margaret", lastName = "Bennett", gender = "Female", fatherId = "walter", motherId = "clara", spouseId = "george")
        val george = Person(id = "george", firstName = "George", lastName = "Russell", gender = "Male", spouseId = "margaret")
        val beatrice = Person(id = "beatrice", firstName = "Beatrice", lastName = "Russell", gender = "Female", fatherId = "george", motherId = "margaret", spouseId = "david")
        val david = Person(id = "david", firstName = "David", lastName = "Palmer", gender = "Male", spouseId = "beatrice")

        val map = listOf(clara, walter, henry, margaret, george, beatrice, david).associateBy { it.id }
        val result = tracer.trace("henry", "david", map)
        val model = BloodlineFlowGraphBuilder.build(result, map)

        assertFalse(model.isBiologicalBloodRelated)
        val nodeIds = model.primaryNodes.map { it.id }.toSet()
        // Must recover BOTH Clara and Walter biological streams before Beatrice -> David ring bridge!
        assertTrue(nodeIds.containsAll(setOf("henry", "clara", "walter", "margaret", "beatrice", "david")))
        assertTrue(model.edges.any { it.fromId == "henry" && it.toId == "clara" && it.kind == FlowEdgeKind.BIOLOGICAL_BLOOD })
        assertTrue(model.edges.any { it.fromId == "henry" && it.toId == "walter" && it.kind == FlowEdgeKind.BIOLOGICAL_BLOOD })
        assertTrue(model.edges.any { it.fromId == "beatrice" && it.toId == "david" && it.kind == FlowEdgeKind.MARRIAGE_BRIDGE })

        // Final stage blood drops cleanly to 0% at the wedding ring bridge
        assertEquals(0.0, model.stages.last().bloodPercentage, 0.001)
        assertEquals("bridge", model.stages.last().badgeTone)

        // Generation 1 ancestors at top, Generation 2 siblings below them, Generation 3 at bottom
        val nodesById = model.primaryNodes.associateBy { it.id }
        assertEquals(1, nodesById["clara"]!!.generationNumber)
        assertEquals(1, nodesById["walter"]!!.generationNumber)
        assertEquals(2, nodesById["henry"]!!.generationNumber)
        assertEquals(2, nodesById["margaret"]!!.generationNumber)
        assertEquals(3, nodesById["beatrice"]!!.generationNumber)
        assertEquals(3, nodesById["david"]!!.generationNumber)
        assertNoOverlappingEdgePills(model)
        assertNoBioAbbreviation(model)
    }

    @Test
    fun `2_doubleFirstCousins_4ParallelStreams_total25Percent_structuredGenerations`() {
        val pGF = Person(id = "pGF", firstName = "Arthur", lastName = "Russell", gender = "Male", spouseId = "pGM")
        val pGM = Person(id = "pGM", firstName = "Eleanor", lastName = "Vance", gender = "Female", spouseId = "pGF")
        val mGF = Person(id = "mGF", firstName = "Thomas", lastName = "Hayes", gender = "Male", spouseId = "mGM")
        val mGM = Person(id = "mGM", firstName = "Helen", lastName = "Lopez", gender = "Female", spouseId = "mGF")

        val bro1 = Person(id = "bro1", firstName = "Augustine", gender = "Male", fatherId = "pGF", motherId = "pGM", spouseId = "sis1")
        val sis1 = Person(id = "sis1", firstName = "Victoria", gender = "Female", fatherId = "mGF", motherId = "mGM", spouseId = "bro1")
        val bro2 = Person(id = "bro2", firstName = "Nathan", gender = "Male", fatherId = "pGF", motherId = "pGM", spouseId = "sis2")
        val sis2 = Person(id = "sis2", firstName = "Maya", gender = "Female", fatherId = "mGF", motherId = "mGM", spouseId = "bro2")

        val leo = Person(id = "leo", firstName = "Leo", lastName = "Russell", gender = "Male", fatherId = "bro1", motherId = "sis1")
        val lucas = Person(id = "lucas", firstName = "Lucas", lastName = "Hayes", gender = "Male", fatherId = "bro2", motherId = "sis2")

        val map = listOf(pGF, pGM, mGF, mGM, bro1, sis1, bro2, sis2, leo, lucas).associateBy { it.id }
        val result = tracer.trace("leo", "lucas", map)
        val model = BloodlineFlowGraphBuilder.build(result, map)

        assertTrue(model.isBiologicalBloodRelated)
        assertEquals(25.0, model.stages.last().bloodPercentage, 0.01)
        val ids = model.primaryNodes.map { it.id }.toSet()
        assertTrue(ids.containsAll(setOf("pGF", "pGM", "mGF", "mGM", "leo", "lucas")))
        val byId = model.primaryNodes.associateBy { it.id }
        assertEquals(1, byId["pGF"]!!.generationNumber)
        assertEquals(1, byId["mGM"]!!.generationNumber)
        assertEquals(2, byId["bro1"]!!.generationNumber)
        assertEquals(3, byId["leo"]!!.generationNumber)
        assertEquals(3, byId["lucas"]!!.generationNumber)
        assertNoOverlappingEdgePills(model)
        assertNoBioAbbreviation(model)
    }

    @Test
    fun `3_missingParent_spawnsGhostSlot_andLiveMotherAdditionUpdatesSignatureAnd50Percent`() {
        val ramon = Person(id = "ramon", firstName = "Ramon", lastName = "Reyes", gender = "Male")
        val elena = Person(id = "elena", firstName = "Elena", lastName = "Reyes", gender = "Female", fatherId = "ramon")
        val marco = Person(id = "marco", firstName = "Marco", lastName = "Reyes", gender = "Male", fatherId = "ramon")

        val mapBefore = listOf(ramon, elena, marco).associateBy { it.id }
        val resultBefore = tracer.trace("elena", "marco", mapBefore)
        val modelBefore = BloodlineFlowGraphBuilder.build(resultBefore, mapBefore)

        assertTrue(modelBefore.contextNodes.any { it.isMissingParentGhost })
        assertTrue(modelBefore.stages.last().confidenceBadgeText.contains("75%"))
        assertEquals(25.0, modelBefore.stages.last().bloodPercentage, 0.01)

        // Collaborator adds mother Maria live on another phone!
        val maria = Person(id = "maria", firstName = "Maria", lastName = "Reyes", gender = "Female")
        val elenaAfter = elena.copy(motherId = "maria")
        val marcoAfter = marco.copy(motherId = "maria")
        val mapAfter = listOf(ramon, maria, elenaAfter, marcoAfter).associateBy { it.id }
        val resultAfter = tracer.trace("elena", "marco", mapAfter)
        val modelAfter = BloodlineFlowGraphBuilder.build(resultAfter, mapAfter)

        assertNotEquals(modelBefore.signature, modelAfter.signature)
        assertFalse(modelAfter.contextNodes.any { it.isMissingParentGhost })
        assertEquals(50.0, modelAfter.stages.last().bloodPercentage, 0.01)
        assertTrue(modelAfter.stages.last().confidenceBadgeText.contains("100%"))
        assertNoBioAbbreviation(modelAfter)
    }

    @Test
    fun `4_policy1CompoundBloodline_3SeparateGenerations_zeroMarriageBridge_warningActive`() {
        val father = Person(id = "f1", firstName = "Mateo", lastName = "Cruz", gender = "Male", birthDate = "1960-01-01")
        val daughter = Person(
            id = "d1", firstName = "Sofia", lastName = "Cruz", gender = "Female", birthDate = "1985-01-01",
            fatherId = "f1", fatherRelationshipType = "Biological"
        )
        val child = Person(
            id = "c1", firstName = "Clara", lastName = "Cruz", gender = "Female", birthDate = "2008-01-01",
            fatherId = "f1", fatherRelationshipType = "Biological",
            motherId = "d1", motherRelationshipType = "Biological",
            isVerifiedConsanguineousBirth = true,
            consanguineousParentageNote = "Verified real biological child without marriage"
        )
        val map = listOf(father, daughter, child).associateBy { it.id }
        val result = tracer.trace("f1", "c1", map)
        val model = BloodlineFlowGraphBuilder.build(result, map)

        assertTrue(model.hasConsanguineousWarning)
        assertEquals(75.0, model.stages.last().bloodPercentage, 0.01)
        assertFalse(model.edges.any { it.kind == FlowEdgeKind.MARRIAGE_BRIDGE })
        assertTrue(model.edges.any { it.kind == FlowEdgeKind.POLICY_WARNING_BLOOD })
        val byId = model.primaryNodes.associateBy { it.id }
        assertEquals(1, byId["f1"]!!.generationNumber)
        assertEquals(2, byId["d1"]!!.generationNumber)
        assertEquals(3, byId["c1"]!!.generationNumber)
        assertNoBioAbbreviation(model)
    }

    @Test
    fun `5_unmarriedCoParents_and_disconnectedBranch_and_legacyAdoptive0Percent`() {
        val dad = Person(id = "dad", firstName = "Noel", gender = "Male")
        val mom = Person(id = "mom", firstName = "Rosa", gender = "Female")
        val kid = Person(id = "kid", firstName = "Sam", gender = "Male", fatherId = "dad", motherId = "mom")
        val outsider = Person(id = "out", firstName = "Lorna", gender = "Female")
        val adoptee = Person(id = "adp", firstName = "Miguel", gender = "Male", fatherId = "dad", fatherRelationshipType = "Adoptive")
        val map = listOf(dad, mom, kid, outsider, adoptee).associateBy { it.id }

        // Unmarried Co-Parents -> no marriage bridge, both connect down to shared child
        val coResult = tracer.trace("dad", "mom", map)
        val coModel = BloodlineFlowGraphBuilder.build(coResult, map)
        assertFalse(coModel.edges.any { it.kind == FlowEdgeKind.MARRIAGE_BRIDGE })
        assertTrue(coModel.primaryNodes.any { it.id == "kid" })
        assertEquals(2, coModel.edges.size)

        // Disconnected Branch -> separated flag true, zero edges
        val discResult = tracer.trace("dad", "out", map)
        val discModel = BloodlineFlowGraphBuilder.build(discResult, map)
        assertTrue(discModel.isDisconnectedBranch)
        assertTrue(discModel.edges.isEmpty())

        // Legacy Adoptive -> strictly LEGACY_NON_BLOOD at 0%, never BIOLOGICAL_BLOOD
        val adpResult = tracer.trace("dad", "adp", map)
        val adpModel = BloodlineFlowGraphBuilder.build(adpResult, map)
        assertFalse(adpModel.isBiologicalBloodRelated)
        assertTrue(adpModel.edges.any { it.kind == FlowEdgeKind.LEGACY_NON_BLOOD })
        assertFalse(adpModel.edges.any { it.kind == FlowEdgeKind.BIOLOGICAL_BLOOD })
        assertEquals(0.0, adpModel.stages.last().bloodPercentage, 0.001)
    }

    @Test
    fun `6_deep6Generations_produces6SequentialBandsWithIncreasingY_andRespectsCustomOrder`() {
        val g1 = Person(id = "p1", firstName = "Root", gender = "Male")
        val g2 = Person(id = "p2", firstName = "GenTwo", gender = "Female", fatherId = "p1")
        val g3 = Person(id = "p3", firstName = "GenThree", gender = "Male", motherId = "p2")
        val g4 = Person(id = "p4", firstName = "GenFour", gender = "Female", fatherId = "p3")
        val g5 = Person(id = "p5", firstName = "GenFive", gender = "Male", motherId = "p4")
        val g6 = Person(id = "p6", firstName = "GenSix", gender = "Female", fatherId = "p5")
        val map = listOf(g1, g2, g3, g4, g5, g6).associateBy { it.id }

        val customLayout = CustomTreeLayout(
            treeId = "t6",
            nodePositions = mapOf("p1" to CustomNodePosition(200f, 100f))
        )
        val result = tracer.trace("p1", "p6", map)
        val model = BloodlineFlowGraphBuilder.build(result, map, customLayout)

        assertEquals(6, model.generationBands.size)
        for (i in 0 until 5) {
            assertEquals("GEN ${i + 1}", model.generationBands[i].label)
            assertTrue(model.generationBands[i + 1].centerY > model.generationBands[i].centerY)
        }
        assertTrue(model.worldHeight > 850f)
        assertNoBioAbbreviation(model)
    }

    @Test
    fun `7_syncScopeResolver_notifiesRelationshipPathAcrossMutations`() {
        val p1 = Person(id = "p1", firstName = "A", treeId = "t1")
        val p2 = Person(id = "p2", firstName = "A2", treeId = "t1")

        assertTrue(SyncScopeResolver.resolveMemberAdded(p1).isScreenAffected(AffectedScreen.RELATIONSHIP_PATH))
        assertTrue(SyncScopeResolver.resolveProfileEdited(p2, p1).isScreenAffected(AffectedScreen.RELATIONSHIP_PATH))
        assertTrue(SyncScopeResolver.resolveRelationshipCorrected(p1).isScreenAffected(AffectedScreen.RELATIONSHIP_PATH))
        assertTrue(SyncScopeResolver.resolveTreeLayoutChanged("t1").isScreenAffected(AffectedScreen.RELATIONSHIP_PATH))
    }

    @Test
    fun `8_twentyGenerationTrace_outputsHumanKinshipTitles_andCoupleUnionsWithGender`() {
        val persons = mutableListOf<Person>()
        var prevId: String? = null
        for (gen in 1..20) {
            val id = "p$gen"
            persons.add(
                Person(
                    id = id,
                    firstName = "Ancestor$gen",
                    lastName = "Reyes",
                    gender = if (gen % 2 == 1) "Male" else "Female",
                    fatherId = if (prevId != null && (gen - 1) % 2 == 1) prevId else null,
                    motherId = if (prevId != null && (gen - 1) % 2 == 0) prevId else null
                )
            )
            prevId = id
        }
        val map = persons.associateBy { it.id }
        val result = tracer.trace("p20", "p1", map)

        assertTrue(result.isRelated)
        assertTrue(result.isBiologicalBloodRelated)
        assertEquals(19, result.degreeOfConsanguinity)
        assertFalse(result.inspectedNodes.any { it.kinshipToPersonA.contains("Direct Ancestor") || it.kinshipToPersonA.contains("Collateral Branch") })
        assertTrue(result.inspectedNodes.any { it.kinshipToPersonA.contains("Great-Grand", ignoreCase = true) })

        val model = BloodlineFlowGraphBuilder.build(result, map)
        assertEquals(20, model.primaryNodes.size)
        assertEquals(19, model.edges.size)
        assertTrue(model.primaryNodes.all { it.gender == "Male" || it.gender == "Female" })
        assertNoBioAbbreviation(model)
    }

    @Test
    fun `9_dualBiologicalAndLegalAdoption_addsAdoptionOverlay_andPreservesCoupleUnions`() {
        val ferd = Person(id = "ferd", firstName = "Ferdinand", lastName = "Cremen", gender = "Male", spouseId = "imelda")
        val imelda = Person(id = "imelda", firstName = "Imelda", lastName = "Cremen", gender = "Female", spouseId = "ferd")
        val kevin = Person(id = "kevin", firstName = "Kevin", lastName = "Cremen", gender = "Male", fatherId = "ferd", motherId = "imelda", spouseId = "dom")
        val dom = Person(id = "dom", firstName = "Dominique", lastName = "Cremen", gender = "Female", spouseId = "kevin")
        val maraiah = Person(
            id = "maraiah",
            firstName = "Maraiah",
            lastName = "Cremen",
            gender = "Female",
            fatherId = "kevin",
            motherId = "dom",
            adoptiveFatherId = "ferd"
        )
        val map = listOf(ferd, imelda, kevin, dom, maraiah).associateBy { it.id }
        val result = tracer.trace("maraiah", "ferd", map)
        val model = BloodlineFlowGraphBuilder.build(result, map)

        assertTrue(result.isBiologicalBloodRelated)
        assertEquals(25.0, result.sharedBloodPercentage, 0.01)
        assertTrue(model.edges.any { it.kind == FlowEdgeKind.LEGAL_ADOPTION_OVERLAY })
        assertTrue(model.coupleUnions.isNotEmpty())
        assertEquals("Female", model.primaryNodes.first { it.id == "maraiah" }.gender)
        assertEquals("Male", model.primaryNodes.first { it.id == "ferd" }.gender)
        assertNoOverlappingEdgePills(model)
        assertNoBioAbbreviation(model)
    }

    @Test
    fun `10_downwardLineal3GenerationTrace_labelsIntermediateAsSonNotNegativeCousin`() {
        val grandparent = Person(id = "gp", firstName = "Rosario", lastName = "Bugarin", gender = "Female")
        val son = Person(id = "son", firstName = "Antonio", lastName = "Bugarin", gender = "Male", motherId = "gp")
        val grandson = Person(id = "gs", firstName = "Renzy", lastName = "Bugarin", gender = "Male", fatherId = "son")
        val map = listOf(grandparent, son, grandson).associateBy { it.id }

        val result = tracer.trace("gp", "gs", map)
        val model = BloodlineFlowGraphBuilder.build(result, map)

        val sonNode = model.primaryNodes.first { it.id == "son" }
        assertEquals("Son", sonNode.roleLabel)
        assertFalse(sonNode.kinshipToA.contains("-1"))
        assertFalse(sonNode.kinshipToA.contains("Cousin", ignoreCase = true))
        assertNoBioAbbreviation(model)
    }

    private fun assertNoOverlappingEdgePills(model: com.example.btproject2.engine.FlowGraphModel) {
        val labeled = model.edges.filter { it.pillLabel.isNotBlank() }
        for (i in labeled.indices) {
            for (j in i + 1 until labeled.size) {
                val a = labeled[i]
                val b = labeled[j]
                val separated = kotlin.math.abs(a.labelX - b.labelX) >= 44f ||
                    kotlin.math.abs(a.labelY - b.labelY) >= 20f
                assertTrue(
                    "Edge pills overlapped: '${a.fromId}->${a.toId}' (${a.pillLabel} at ${a.labelX},${a.labelY}) vs " +
                        "'${b.fromId}->${b.toId}' (${b.pillLabel} at ${b.labelX},${b.labelY})",
                    separated
                )
            }
        }
    }

    private fun assertNoBioAbbreviation(model: com.example.btproject2.engine.FlowGraphModel) {
        val bioRegex = Regex("\\b(Bio|BIO)\\b")
        val allStrings = buildList {
            add(model.pairTitle)
            add(model.headlineTitle)
            model.primaryNodes.forEach { n ->
                add(n.roleLabel); add(n.kinshipToA); add(n.shareLabel); add(n.popCallout); add(n.evidenceText)
            }
            model.contextNodes.forEach { n ->
                add(n.roleLabel); add(n.kinshipToA); add(n.shareLabel); add(n.popCallout); add(n.evidenceText); add(n.shortName)
            }
            model.edges.forEach { add(it.pillLabel) }
            model.stages.forEach { s ->
                add(s.shortLabel); add(s.bloodBadgeText); add(s.degreeBadgeText); add(s.confidenceBadgeText); add(s.narrationText)
            }
        }
        for (text in allStrings) {
            assertFalse("Found forbidden 'Bio' abbreviation in: '$text'", bioRegex.containsMatchIn(text))
        }
    }
}
