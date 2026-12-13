package com.example.btproject2.engine

import com.example.btproject2.models.FamilyTree
import com.example.btproject2.models.Person
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * End-to-end verification suite for the global Same Relative (SHARED_ANCESTOR) overhaul:
 * - Strict filtering (blocks Ana vs Bea false short-name matches, upward <12yr parent gap, conflicting father surnames/years, >15yr generation gap)
 * - Smart 3-tier Amber PROFILE_REVIEW (Living vs Deceased, 6..15yr guessed birth years, Filipino Ma./Maria, Dela Cruz/De La Cruz, Liza/Lisa)
 * - Maiden vs married spouse recognition (no false Bigamy block)
 * - Ghost-free family folding (Main Anchor + Matching Spouse + Matching Parents + Shared Children -> 0 ghosts, 0 orphans, 0 duplicates)
 * - Primary Tree A vs Tree B profile selection & FamilyTree auto-sync flag persistence
 * - Auto-Detected Shared Relative Bridge branch naming (e.g. Pedro's branch & Calungsod's branch)
 */
class SameRelativeMergeIntegrityTest {

    private lateinit var validator: MergeBridgeValidator
    private lateinit var simEngine: MergeSimulationEngine

    @Before
    fun setUp() {
        validator = MergeBridgeValidator()
        simEngine = MergeSimulationEngine(bridgeValidator = validator)
    }

    @Test
    fun strictFiltering_blocksUnrelatedShortFemaleNamesLikeAnaVsBea() {
        val ana = Person(id = "a1", firstName = "Ana", lastName = "Cruz", gender = "Female", birthDate = "1995-03-11")
        val bea = Person(id = "b1", firstName = "Bea", lastName = "Santos", gender = "Female", birthDate = "1995-05-02")
        val mia = Person(id = "b2", firstName = "Mia", lastName = "Reyes", gender = "Female", birthDate = "1995-08-01")
        val map = listOf(ana, bea, mia).associateBy { it.id }

        val resBea = validator.validateSharedAncestor(ana, bea, map)
        assertFalse("Ana Cruz must NEVER match Bea Santos", resBea.isAllowed)
        assertFalse("Unrelated people must NOT enter Amber review", resBea.requiresProfileReviewConfirmation)

        val resMia = validator.validateSharedAncestor(ana, mia, map)
        assertFalse("Ana Cruz must NEVER match Mia Reyes", resMia.isAllowed)
        assertFalse(resMia.requiresProfileReviewConfirmation)
    }

    @Test
    fun filipinoNormalization_recognizesMaMariaLizaLisaAndDelaCruzSpacing() {
        val lizaA = Person(id = "a1", firstName = "Ma. Liza", lastName = "Dela Cruz", gender = "Female", birthDate = "1954")
        val lisaB = Person(id = "b1", firstName = "Maria Lisa", lastName = "De La Cruz", gender = "Female", birthDate = "1954-07-04")
        val map = mapOf(lizaA.id to lizaA, lisaB.id to lisaB)

        val unconfirmed = validator.validateSharedAncestor(lizaA, lisaB, map)
        assertTrue(
            "Ma. Liza Dela Cruz vs Maria Lisa De La Cruz must be selectable (Clean or Amber Review), never hard-blocked",
            unconfirmed.isAllowed || unconfirmed.requiresProfileReviewConfirmation
        )

        val confirmed = validator.validateSharedAncestor(lizaA, lisaB, map, allowProfileReviewConfirmed = true)
        assertTrue("Confirmed Filipino spelling variant must be allowed: ${confirmed.reason}", confirmed.isAllowed)
    }

    @Test
    fun upwardBiologicalParentAgeGap_blocksInvalidPostMergeGap() {
        val carloA = Person(id = "a_carlo", firstName = "Carlo", lastName = "Lopez", gender = "Male", birthDate = "1992-01-12")
        val youngDadB = Person(id = "b_dad", firstName = "Ramon", lastName = "Lopez", gender = "Male", birthDate = "1986")
        val carloB = Person(id = "b_carlo", firstName = "Carlo", lastName = "Lopez", gender = "Male", birthDate = "", fatherId = "b_dad")
        val map = listOf(carloA, youngDadB, carloB).associateBy { it.id }

        val res = validator.validateSharedAncestor(carloA, carloB, map)
        assertFalse("Father born 1986 (<12 yrs older than 1992) must be hard-blocked", res.isAllowed)
        assertFalse("Hard biological age-gap violation must NOT offer Amber review", res.requiresProfileReviewConfirmation)
        assertTrue(res.shortReason.contains("12 yrs", ignoreCase = true) || res.reason.contains("12 years", ignoreCase = true))
    }

    @Test
    fun conflictingBiologicalFathers_checksSurnameAndBirthYearNotJustFirstName() {
        val dadA = Person(id = "fa", firstName = "Jose", lastName = "Reyes", gender = "Male", birthDate = "1950")
        val markA = Person(id = "ma", firstName = "Mark", lastName = "Lim", gender = "Male", birthDate = "1988", fatherId = "fa")
        val dadB = Person(id = "fb", firstName = "Jose", lastName = "Villanueva", gender = "Male", birthDate = "1964")
        val markB = Person(id = "mb", firstName = "Mark", lastName = "Lim", gender = "Male", birthDate = "1988", fatherId = "fb")
        val map = listOf(dadA, markA, dadB, markB).associateBy { it.id }

        val res = validator.validateSharedAncestor(markA, markB, map)
        assertFalse("Different father surnames (Jose Reyes vs Jose Villanueva) must be blocked", res.isAllowed)
        assertFalse(res.requiresProfileReviewConfirmation)
        assertTrue(res.shortReason.contains("Conflicting fathers", ignoreCase = true))
    }

    @Test
    fun livingVsDeceasedAndGuessedBirthYear_enterAmberProfileReviewAndHonorTreeBPrimary() {
        val juanA = Person(
            id = "a_j", firstName = "Juan", lastName = "Santos", gender = "Male",
            birthDate = "1950", birthPlace = "Manila", isLiving = true, deathDate = ""
        )
        val juanB = Person(
            id = "b_j", firstName = "Juan", middleName = "Reyes", lastName = "Santos", gender = "Male",
            birthDate = "1957-03-21", birthPlace = "Marikina", isLiving = false, deathDate = "2018-09-10"
        )
        val map = mapOf(juanA.id to juanA, juanB.id to juanB)

        val unconfirmed = validator.validateSharedAncestor(juanA, juanB, map, allowProfileReviewConfirmed = false)
        assertFalse(unconfirmed.isAllowed)
        assertTrue("7-yr guessed birth year + Living vs Deceased must offer Amber PROFILE_REVIEW", unconfirmed.requiresProfileReviewConfirmation)
        assertTrue(unconfirmed.reviewNotes.size >= 2)

        // Partition puts Juan B in Tier 2 review (PROFILE_REVIEW), not hidden
        val partB = validator.partitionBridgeCandidates(
            sideMembers = listOf(juanB),
            oppositeMembers = listOf(juanA),
            isSideA = false,
            mode = MergeBridgeValidator.BridgeMode.SHARED_ANCESTOR,
            otherSelected = juanA
        )
        assertEquals(0, partB.eligible.size)
        assertEquals(1, partB.review.size)
        assertEquals(MergeBridgeValidator.CandidateTier.PROFILE_REVIEW, partB.review.first().tier)

        // Simulate WITH confirmation + preferTreeBPrimary = true -> Deceased (2018-09-10) & 1957-03-21 win!
        val sim = simEngine.simulate(
            tree1Members = listOf(juanA),
            tree2Members = listOf(juanB),
            config = MergeSimulationEngine.BridgeConfig(
                mode = MergeBridgeValidator.BridgeMode.SHARED_ANCESTOR,
                personAId = juanA.id,
                personBId = juanB.id,
                preferTreeBPrimary = true,
                allowSharedRelativeReviewConfirmed = true
            )
        )
        assertTrue(sim.blockReason ?: "", sim.isSafe)
        assertEquals(1, sim.simulatedMembers.size)
        val merged = sim.simulatedMembers.first()
        assertFalse("Tree B primary Deceased status must win", merged.isLiving)
        assertEquals("2018-09-10", merged.deathDate)
        assertEquals("1957-03-21", merged.birthDate)
        assertEquals("Reyes", merged.middleName)
        assertEquals("Marikina", merged.birthPlace)
    }

    @Test
    fun overlappingFamilyFolding_eliminatesGhostSpouseFloatingParentAndDuplicateChild() {
        // Tree A: Father Arturo -> Juan ♥ Maria Cruz (maiden) -> Roberto -> Pedro
        val arturoA = Person(id = "a_art", firstName = "Arturo", middleName = "Ramos", lastName = "Santos", gender = "Male", birthDate = "1930-02-14", isLiving = false, deathDate = "2008")
        val juanA = Person(id = "a_juan", firstName = "Juan", lastName = "Santos", gender = "Male", birthDate = "1955", fatherId = "a_art", spouseId = "a_maria", maritalStatus = "Married")
        val mariaA = Person(id = "a_maria", firstName = "Maria", middleName = "Diaz", lastName = "Cruz", maidenName = "Cruz", gender = "Female", birthDate = "1957-06-10", spouseId = "a_juan", maritalStatus = "Married")
        val robertoA = Person(id = "a_rob", firstName = "Roberto", middleName = "Cruz", lastName = "Santos", gender = "Male", birthDate = "1980-09-05", fatherId = "a_juan", motherId = "a_maria")
        val pedroA = Person(id = "a_pedro", firstName = "Pedro", lastName = "Santos", gender = "Male", birthDate = "2004-05-18", fatherId = "a_rob")

        // Tree B: Father Arturo (no date) -> Juan Reyes ♥ Maria Santos (married) -> Roberto (no date) + Elena -> Calungsod
        val arturoB = Person(id = "b_art", firstName = "Arturo", lastName = "Santos", gender = "Male", birthDate = "", isLiving = false, deathDate = "2008")
        val juanB = Person(id = "b_juan", firstName = "Juan", middleName = "Reyes", lastName = "Santos", gender = "Male", birthDate = "1955-04-12", fatherId = "b_art", spouseId = "b_maria", maritalStatus = "Married")
        val mariaB = Person(id = "b_maria", firstName = "Maria", lastName = "Santos", maidenName = "Cruz", gender = "Female", birthDate = "1957", spouseId = "b_juan", maritalStatus = "Married")
        val robertoB = Person(id = "b_rob", firstName = "Roberto", lastName = "Santos", gender = "Male", birthDate = "", fatherId = "b_juan", motherId = "b_maria")
        val elenaB = Person(id = "b_elena", firstName = "Elena", lastName = "Santos", gender = "Female", birthDate = "1983-11-22", fatherId = "b_juan", motherId = "b_maria")
        val calungsodB = Person(id = "b_cal", firstName = "Calungsod", lastName = "Santos", gender = "Male", birthDate = "2006-08-09", motherId = "b_elena")

        val treeA = listOf(arturoA, juanA, mariaA, robertoA, pedroA)
        val treeB = listOf(arturoB, juanB, mariaB, robertoB, elenaB, calungsodB)

        // 1. Auto-detect bridge finds Juan Santos uniting Pedro's branch & Calungsod's branch!
        val rec = ClanBridgeMatcher.findBestSharedRelativeBridge(treeA, treeB, validator)
        assertNotNull(rec)
        assertEquals("a_juan", rec!!.personA.id)
        assertEquals("b_juan", rec.personB.id)
        assertTrue("Expected Pedro's branch, got: ${rec.branchALabel}", rec.branchALabel.contains("Pedro"))
        assertTrue("Expected Calungsod's branch, got: ${rec.branchBLabel}", rec.branchBLabel.contains("Calungsod"))
        assertEquals(3, rec.estimatedExtraFoldedCount)

        // 2. Live simulation folds ALL 4 overlapping relatives cleanly (11 raw -> 7 unique, 0 ghosts!)
        val sim = simEngine.simulate(
            tree1Members = treeA,
            tree2Members = treeB,
            config = MergeSimulationEngine.BridgeConfig(
                mode = MergeBridgeValidator.BridgeMode.SHARED_ANCESTOR,
                personAId = juanA.id,
                personBId = juanB.id,
                sourceTreeAId = "tree_a",
                sourceTreeBId = "tree_b"
            )
        )
        assertTrue(sim.blockReason ?: "", sim.isSafe)
        assertEquals("11 raw members - 4 folded overlapping relatives = 7 unique members", 7, sim.simulatedMembers.size)
        assertEquals(4, sim.foldedRelatives.size)
        assertTrue("Zero critical conflicts allowed", sim.criticalConflicts.isEmpty())

        // Verify 0 ghost Single Marias, 0 orphan Arturos, 0 duplicate Robertos!
        val marias = sim.simulatedMembers.filter { it.firstName == "Maria" }
        val arturos = sim.simulatedMembers.filter { it.firstName == "Arturo" }
        val robertos = sim.simulatedMembers.filter { it.firstName == "Roberto" }
        assertEquals("Exactly 1 Maria (zero ghost Single spouse)", 1, marias.size)
        assertEquals("Exactly 1 Arturo (zero floating orphan parent)", 1, arturos.size)
        assertEquals("Exactly 1 Roberto (zero duplicate child)", 1, robertos.size)

        val simJuan = sim.simulatedMembers.first { it.firstName == "Juan" }
        val simMaria = marias.first()
        val simArturo = arturos.first()
        val simRoberto = robertos.first()
        val simElena = sim.simulatedMembers.first { it.firstName == "Elena" }

        assertEquals("Juan's fuller birthdate from Tree B preserved", "1955-04-12", simJuan.birthDate)
        assertEquals("Juan's middle name from Tree B preserved", "Reyes", simJuan.middleName)
        assertEquals("Juan stays married to single folded Maria", simMaria.id, simJuan.spouseId)
        assertEquals("Maria stays reciprocally married to Juan", simJuan.id, simMaria.spouseId)
        assertEquals("Married", simMaria.maritalStatus)
        assertEquals("Juan stays linked to single folded Arturo", simArturo.id, simJuan.fatherId)

        // Full siblings Roberto & Elena share the EXACT same father & mother!
        assertEquals(simJuan.id, simRoberto.fatherId)
        assertEquals(simMaria.id, simRoberto.motherId)
        assertEquals(simJuan.id, simElena.fatherId)
        assertEquals(simMaria.id, simElena.motherId)
    }

    @Test
    fun familyTree_persistsSharedRelativeAutoSyncFlags() {
        val clan = FamilyTree(
            id = "clan_shared_1",
            name = "Santos Extended Clan",
            treeType = FamilyTree.TREE_TYPE_MERGED_CLAN,
            bridgeMode = MergeBridgeValidator.BridgeMode.SHARED_ANCESTOR.name,
            bridgePreferTreeBPrimary = true,
            bridgeAllowSharedRelativeReview = true
        )
        assertTrue(clan.bridgePreferTreeBPrimary)
        assertTrue(clan.bridgeAllowSharedRelativeReview)
    }
}
