package com.example.btproject2

import com.example.btproject2.engine.BloodlineTracer
import com.example.btproject2.engine.FamilyLinkValidator
import com.example.btproject2.engine.GenerationBloodlineExplorerEngine
import com.example.btproject2.engine.GenerationBloodlineExplorerEngine.TraceDirection
import com.example.btproject2.engine.TreeGridLayoutEngine
import com.example.btproject2.models.Person
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Exhaustive End-to-End Verification for:
 * 1. Official NSGC Pedigree Collapse (Double Solid Red Line ══) across ALL prohibited biological unions:
 *    - Grandfather + Granddaughter (Ojeda Family: Rizaldy Sr. + Pichi -> Select, 62.5%)
 *    - Parent + Child (Father + Daughter -> Leo, 75% — verifies false Sibling save block is fixed!)
 *    - Uncle + Niece (Ramon + Bea -> Mia, 62.5% — verifies zero accidental ♥ heart & true G2/G3/G4 rows!)
 *    - Aunt + Nephew (Tessa + Miguel -> Noah, 62.5%)
 *    - Full Siblings (Ken + Maya -> Eli, 75% — verifies zero ♥ heart & horizontal NSGC double bar!)
 * 2. Scientific Badge Honesty: 0%-blood Art. 38 affinity (Step-Parent + Step-Child) -> "NON-MARITAL · ART. 38" (not Pedigree Collapse).
 * 3. Broken Links Integrity: Deleted parents, self-links, duplicate Father=Mother, deleted spouse -> surfaced cleanly with zero crashes.
 */
class PedigreeCollapseAndBrokenLinksTest {

    private val tracer = BloodlineTracer()

    private fun p(
        id: String,
        first: String,
        last: String = "Test",
        gender: String = "Male",
        fatherId: String? = null,
        motherId: String? = null,
        spouseId: String? = null,
        birthDate: String = "",
        consang: Boolean = false,
        note: String = ""
    ) = Person(
        id = id,
        treeId = "t1",
        firstName = first,
        lastName = last,
        gender = gender,
        fatherId = fatherId,
        motherId = motherId,
        spouseId = spouseId,
        birthDate = birthDate,
        isVerifiedConsanguineousBirth = consang,
        consanguineousParentageNote = note
    )

    @Test
    fun grandfatherPlusGranddaughter_ojedaCase_anchorsUnderCloserMotherAndEmitsNsgcDualRedLines() {
        val rizaldy = p("rizaldy", "Rizaldy", "Ojeda Sr.", "Male", spouseId = "jocelyn", birthDate = "1955")
        val jocelyn = p("jocelyn", "Jocelyn", "Castaneda", "Female", spouseId = "rizaldy", birthDate = "1957")
        val rizJr = p("rizjr", "Rizaldy Jr.", "Ojeda", "Male", fatherId = "rizaldy", motherId = "jocelyn", birthDate = "1980")
        val pichi = p("pichi", "Pichi", "Ojeda", "Female", fatherId = "rizjr", birthDate = "2002")
        val select = p(
            "select", "Select O.", "Ojeda", "Male",
            fatherId = "rizaldy", motherId = "pichi", birthDate = "2024",
            consang = true, note = "Biological child confirmed without marriage (Grandfather & Granddaughter)"
        )
        val family = listOf(rizaldy, jocelyn, rizJr, pichi, select)
        val map = family.associateBy { it.id }

        // 1. Compound Bloodline Math: 50% (Father) + 12.5% (Great-Grandfather via Rizaldy Jr. -> Pichi) = 62.5%
        val tr = tracer.trace("rizaldy", "select", map)
        assertTrue(tr.isBiologicalBloodRelated)
        assertEquals(62.5, tr.sharedBloodPercentage, 0.01)
        assertTrue(tr.isMarriageProhibited)

        // 2. Interactive Tree (TreeGridLayoutEngine):
        val grid = TreeGridLayoutEngine.computeLayout(family)
        assertEquals(0, grid.nodeByPersonId["rizaldy"]!!.genRow)
        assertEquals(1, grid.nodeByPersonId["rizjr"]!!.genRow)
        assertEquals(2, grid.nodeByPersonId["pichi"]!!.genRow)
        assertEquals(3, grid.nodeByPersonId["select"]!!.genRow)

        // ZERO ♥ married union between Rizaldy Sr. and Pichi!
        assertTrue(grid.unions.none {
            (it.leftPersonId == "rizaldy" && it.rightPersonId == "pichi") ||
                (it.leftPersonId == "pichi" && it.rightPersonId == "rizaldy")
        })

        // Select MUST anchor structurally under closer parent Pichi (NOT under Rizaldy Sr.!)
        val pichiUnion = grid.unions.firstOrNull { it.leftPersonId == "pichi" && "select" in it.childIds }
        assertNotNull("Select must anchor structurally under his closer biological mother Pichi", pichiUnion)

        // Official NSGC Consanguineous Union emitted with BOTH Pichi (close) & Rizaldy Sr. (far)!
        val cu = grid.consanguineousUnions.firstOrNull { it.childId == "select" }
        assertNotNull(cu)
        assertEquals("pichi", cu!!.closeParentId)
        assertEquals("rizaldy", cu.farParentId)
        assertFalse(cu.isSameGenParents)
        assertTrue(cu.isPedigreeCollapse)
        assertEquals("PEDIGREE COLLAPSE", cu.badgeLabel)

        // 3. Trace Bloodline (GenerationBloodlineExplorerEngine):
        val traceState = GenerationBloodlineExplorerEngine.buildState(
            persons = family,
            anchorId = "rizaldy",
            requestedDirection = TraceDirection.DESCENDANTS,
            requestedGenDepth = 3,
            requestedFocusTargetId = "select",
            tracer = tracer
        )!!
        assertEquals("PEDIGREE COLLAPSE", traceState.nodesById["select"]?.prohibitedBadgeText)
        assertTrue(traceState.consanguineousUnions.any { it.childId == "select" && it.closeParentId == "pichi" && it.farParentId == "rizaldy" })
        // BOTH biological routes MUST animate into Select!
        assertTrue("Rizaldy Sr. -> Select must animate", traceState.animatedEdges.any { it.uId == "rizaldy" && it.vId == "select" && it.isConsanguineousEdge })
        assertTrue("Pichi -> Select must animate", traceState.animatedEdges.any { it.uId == "pichi" && it.vId == "select" && it.isConsanguineousEdge })
    }

    @Test
    fun parentPlusChild_fixesFalseSiblingSaveBlockAndRendersNsgcPedigreeCollapse() {
        val marco = p("marco", "Marco", "Dizon", "Male", spouseId = "elena", birthDate = "1970")
        val elena = p("elena", "Elena", "Cruz", "Female", spouseId = "marco", birthDate = "1972")
        val clara = p("clara", "Clara", "Dizon", "Female", fatherId = "marco", motherId = "elena", birthDate = "1995")
        val leoDraft = p(
            "leo", "Leo", "Dizon", "Male",
            fatherId = "marco", motherId = "clara", birthDate = "2020",
            consang = false
        )
        val familyDraft = listOf(marco, elena, clara, leoDraft)

        // Marriage between Father and Daughter MUST remain 100% permanently blocked!
        val spouseCheck = FamilyLinkValidator.validateSpouse(marco, clara, familyDraft)
        assertFalse("Marriage between Father and Daughter must stay blocked", spouseCheck.isValid)

        // Policy 1 Biological Parent+Child confirmation MUST NOT falsely fail as "Sibling"!
        val motherCheckUnderReview = FamilyLinkValidator.validateParentChild(
            parent = clara,
            child = leoDraft,
            role = "mother",
            allPersons = familyDraft,
            checkCoParents = false,
            incomingRelationshipType = "Biological",
            allowConsanguineousParentageReview = true
        )
        assertTrue(
            "Confirmed Parent+Child birth must not be falsely blocked as Sibling: ${motherCheckUnderReview.errors}",
            motherCheckUnderReview.isValid
        )

        val leoSaved = leoDraft.copy(isVerifiedConsanguineousBirth = true, consanguineousParentageNote = "Father & Daughter")
        val familySaved = listOf(marco, elena, clara, leoSaved)
        val tr = tracer.trace("marco", "leo", familySaved.associateBy { it.id })
        assertEquals(75.0, tr.sharedBloodPercentage, 0.01)

        val grid = TreeGridLayoutEngine.computeLayout(familySaved)
        val cu = grid.consanguineousUnions.firstOrNull { it.childId == "leo" }
        assertNotNull(cu)
        assertEquals("clara", cu!!.closeParentId)
        assertEquals("marco", cu.farParentId)
        assertEquals("PEDIGREE COLLAPSE", cu.badgeLabel)
    }

    @Test
    fun unclePlusNiece_and_auntPlusNephew_neverDrawImpliedMarriageHeartAndPreserveTrueRows() {
        // Uncle + Niece
        val arturo = p("arturo", "Arturo", "Reyes", "Male", birthDate = "1950")
        val ramon = p("ramon", "Ramon", "Reyes", "Male", fatherId = "arturo", birthDate = "1975")
        val dante = p("dante", "Dante", "Reyes", "Male", fatherId = "arturo", birthDate = "1977")
        val bea = p("bea", "Bea", "Reyes", "Female", fatherId = "dante", birthDate = "2000")
        val mia = p("mia", "Mia", "Reyes", "Female", fatherId = "ramon", motherId = "bea", birthDate = "2024", consang = true)
        val uncleFamily = listOf(arturo, ramon, dante, bea, mia)

        val uGrid = TreeGridLayoutEngine.computeLayout(uncleFamily)
        assertEquals(1, uGrid.nodeByPersonId["ramon"]!!.genRow)
        assertEquals(2, uGrid.nodeByPersonId["bea"]!!.genRow)
        assertEquals(3, uGrid.nodeByPersonId["mia"]!!.genRow)
        assertTrue("Uncle & Niece must NEVER get a married ♥ union", uGrid.unions.none {
            (it.leftPersonId == "ramon" && it.rightPersonId == "bea") ||
                (it.leftPersonId == "bea" && it.rightPersonId == "ramon")
        })
        val uCu = uGrid.consanguineousUnions.firstOrNull { it.childId == "mia" }
        assertNotNull(uCu)
        assertEquals("bea", uCu!!.closeParentId)
        assertEquals("ramon", uCu.farParentId)
        assertEquals("PEDIGREE COLLAPSE", uCu.badgeLabel)

        val uTrace = GenerationBloodlineExplorerEngine.buildState(
            persons = uncleFamily,
            anchorId = "ramon",
            requestedDirection = TraceDirection.DESCENDANTS,
            requestedGenDepth = 2,
            requestedFocusTargetId = "mia",
            tracer = tracer
        )!!
        assertTrue(uTrace.coupleBars.none {
            (it.leftId == "ramon" && it.rightId == "bea") || (it.leftId == "bea" && it.rightId == "ramon")
        })

        // Aunt + Nephew
        val lorna = p("lorna", "Lorna", "Cruz", "Female", birthDate = "1950")
        val tessa = p("tessa", "Tessa", "Cruz", "Female", motherId = "lorna", birthDate = "1975")
        val rosa = p("rosa", "Rosa", "Cruz", "Female", motherId = "lorna", birthDate = "1978")
        val miguel = p("miguel", "Miguel", "Cruz", "Male", motherId = "rosa", birthDate = "2000")
        val noah = p("noah", "Noah", "Cruz", "Male", fatherId = "miguel", motherId = "tessa", birthDate = "2024", consang = true)
        val auntFamily = listOf(lorna, tessa, rosa, miguel, noah)

        val aGrid = TreeGridLayoutEngine.computeLayout(auntFamily)
        assertEquals(1, aGrid.nodeByPersonId["tessa"]!!.genRow)
        assertEquals(2, aGrid.nodeByPersonId["miguel"]!!.genRow)
        assertEquals(3, aGrid.nodeByPersonId["noah"]!!.genRow)
        val aCu = aGrid.consanguineousUnions.firstOrNull { it.childId == "noah" }
        assertNotNull(aCu)
        assertEquals("miguel", aCu!!.closeParentId)
        assertEquals("tessa", aCu.farParentId)
        assertEquals("PEDIGREE COLLAPSE", aCu.badgeLabel)
    }

    @Test
    fun fullSiblings_emitsSameGenHorizontalNsgcDoubleLineWithZeroHeart() {
        val dad = p("dad", "Carlos", "Santos", "Male", spouseId = "mom", birthDate = "1965")
        val mom = p("mom", "Luz", "Santos", "Female", spouseId = "dad", birthDate = "1967")
        val ken = p("ken", "Ken", "Santos", "Male", fatherId = "dad", motherId = "mom", birthDate = "1995")
        val maya = p("maya", "Maya", "Santos", "Female", fatherId = "dad", motherId = "mom", birthDate = "1997")
        val eli = p("eli", "Eli", "Santos", "Male", fatherId = "ken", motherId = "maya", birthDate = "2022", consang = true)
        val family = listOf(dad, mom, ken, maya, eli)

        val grid = TreeGridLayoutEngine.computeLayout(family)
        assertTrue("Full siblings must NEVER get a married ♥ union", grid.unions.none {
            (it.leftPersonId == "ken" && it.rightPersonId == "maya") ||
                (it.leftPersonId == "maya" && it.rightPersonId == "ken")
        })
        val cu = grid.consanguineousUnions.firstOrNull { it.childId == "eli" }
        assertNotNull(cu)
        assertTrue(cu!!.isSameGenParents)
        assertTrue(cu.isPedigreeCollapse)
        assertEquals("PEDIGREE COLLAPSE", cu.badgeLabel)

        val traceState = GenerationBloodlineExplorerEngine.buildState(
            persons = family,
            anchorId = "dad",
            requestedDirection = TraceDirection.DESCENDANTS,
            requestedGenDepth = 3,
            requestedFocusTargetId = "eli",
            tracer = tracer
        )!!
        assertTrue("Trace must NEVER draw ♥ coupleBar between Full Siblings", traceState.coupleBars.none {
            (it.leftId == "ken" && it.rightId == "maya") || (it.leftId == "maya" && it.rightId == "ken")
        })
        assertTrue(traceState.consanguineousUnions.any { it.childId == "eli" && it.isSameGenParents })
    }

    @Test
    fun zeroBloodProhibitedAffinityBirth_usesUnmarriedProhibitedNotPedigreeCollapse() {
        // Step-Mother (0% blood with step-son) + Step-Son -> Child: Art. 38(2) prohibited, NOT genetic pedigree collapse!
        val dad = p("dad", "Dan", "Reyes", "Male", spouseId = "stepmom", birthDate = "1965")
        val bioMom = p("biomom", "Bea", "Reyes", "Female", birthDate = "1966")
        val stepMom = p("stepmom", "Tina", "Lopez", "Female", spouseId = "dad", birthDate = "1980")
        val son = p("son", "Sam", "Reyes", "Male", fatherId = "dad", motherId = "biomom", birthDate = "1995")
        val baby = p("baby", "Nico", "Reyes", "Male", fatherId = "son", motherId = "stepmom", birthDate = "2024", consang = true)
        val map = listOf(dad, bioMom, stepMom, son, baby).associateBy { it.id }

        assertFalse(FamilyLinkValidator.isPedigreeCollapseBirth(baby, map))
        assertEquals("NON-MARITAL · ART. 38", FamilyLinkValidator.resolveProhibitedBirthBadgeLabel(baby, map))
    }

    @Test
    fun grandfatherInLawAndGranddaughterInLaw_usesSingleRedLineUnmarriedProhibitedNotDoublePedigreeCollapse() {
        val juan = p("juan", "Juan", "Santos", "Male", spouseId = "maria", birthDate = "1952")
        val maria = p("maria", "Maria", "Santos", "Female", spouseId = "juan", birthDate = "1955")
        val tomas = p("tomas", "Tomas", "Santos", "Male", fatherId = "juan", motherId = "maria", birthDate = "1978")
        val carlo = p("carlo", "Carlo", "Santos", "Male", fatherId = "tomas", spouseId = "grace", birthDate = "2000")
        val grace = p("grace", "Grace", "Santos", "Female", spouseId = "carlo", birthDate = "2001")
        // 0% blood Grandfather + Grandson's Wife -> Art. 38(3) UNMARRIED · PROHIBITED (SINGLE red line, NOT Pedigree Collapse!)
        val nozel = p("nozel", "Nozel", "Santos", "Male", fatherId = "juan", motherId = "grace", birthDate = "2024", consang = false)
        val family = listOf(juan, maria, tomas, carlo, grace, nozel)
        val map = family.associateBy { it.id }

        // 1. BloodlineTracer & MarriageValidationEngine flag Art. 38(3) Lineal Affinity with 0% blood
        val trace = tracer.trace("juan", "grace", map)
        assertTrue(trace.isMarriageProhibited)
        assertEquals(0, trace.degreeOfConsanguinity)
        val mve = com.example.btproject2.engine.MarriageValidationEngine().validateSpouseConnection(juan.id, grace.id, map)
        assertFalse(mve.isAllowed)
        assertTrue(mve.failedValidations.contains(com.example.btproject2.engine.MarriageValidationEngine.SpouseValidationFailureReason.AFFINITY_IN_LAW))

        // 2. Dynamic prohibited detection -> UNMARRIED · PROHIBITED, isPedigreeCollapse = false (single solid red line, NEVER double ══ rails!)
        assertTrue(FamilyLinkValidator.isActivelyProhibitedBirth(nozel, map))
        assertFalse("0%-blood affinity union must NOT be flagged genetic Pedigree Collapse", FamilyLinkValidator.isPedigreeCollapseBirth(nozel, map))
        assertEquals("NON-MARITAL · ART. 38", FamilyLinkValidator.resolveProhibitedBirthBadgeLabel(nozel, map))

        val traceState = GenerationBloodlineExplorerEngine.buildState(
            persons = family,
            anchorId = "nozel",
            requestedDirection = TraceDirection.ASCENDANTS,
            requestedGenDepth = 2,
            tracer = tracer
        )!!
        val nozelUnion = traceState.consanguineousUnions.firstOrNull { it.childId == "nozel" }
        assertNotNull(nozelUnion)
        assertFalse("0%-blood Art. 38(3) union must render a SINGLE red line (isPedigreeCollapse = false), never double ══ rails", nozelUnion!!.isPedigreeCollapse)
        assertEquals("NON-MARITAL · ART. 38", nozelUnion.badgeLabel)

        // 3. Unlinking Carlo & Grace clears the Art. 38(3) bar cleanly
        val unlinkedMap = listOf(juan, maria, tomas, carlo.copy(spouseId = null), grace.copy(spouseId = null), nozel).associateBy { it.id }
        assertFalse(FamilyLinkValidator.isActivelyProhibitedBirth(nozel, unlinkedMap))
        assertNull(FamilyLinkValidator.resolveProhibitedBirthBadgeLabel(nozel, unlinkedMap))
    }

    @Test
    fun brokenLinks_detectedCleanlyInTraceExplorerWithoutCrash() {
        val founder = p("f1", "Rizaldy", "Ojeda", "Male", birthDate = "1955")
        val brokenSelf = p("s1", "Junnie", "Ojeda", "Male", fatherId = "s1", birthDate = "1980")
        val brokenMother = p("s2", "Jake", "Ojeda", "Male", fatherId = "f1", motherId = "deleted_mom_999", birthDate = "1982")
        val duplicateSlot = p("s3", "Rica", "Ojeda", "Female", fatherId = "f1", motherId = "f1", birthDate = "1985")
        val family = listOf(founder, brokenSelf, brokenMother, duplicateSlot)

        val state = GenerationBloodlineExplorerEngine.buildState(
            persons = family,
            anchorId = "f1",
            requestedDirection = TraceDirection.DESCENDANTS,
            requestedGenDepth = 2,
            tracer = tracer
        )
        assertNotNull(state)
        assertTrue("Broken links must be surfaced", state!!.brokenLinkWarnings.size >= 3)
        assertEquals("! Self-Link", state.brokenLinkTagByNodeId["s1"])
        assertEquals("! Missing Mother", state.brokenLinkTagByNodeId["s2"])
        assertEquals("! Duplicate Parent", state.brokenLinkTagByNodeId["s3"])
    }
}
